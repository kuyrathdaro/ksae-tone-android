package com.ksaetone.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.ksaetone.app.audio.SongDecoder
import com.ksaetone.app.audio.SongTooLongException
import com.ksaetone.app.chords.ChordSegment
import com.ksaetone.app.chords.MAX_CAPO
import com.ksaetone.app.chords.RecentSong
import com.ksaetone.app.chords.SongLoop
import com.ksaetone.app.chords.createChordDetector
import com.ksaetone.app.chords.decodeRecentSongs
import com.ksaetone.app.chords.encodeRecentSongs
import com.ksaetone.app.chords.hasChordModel
import com.ksaetone.app.chords.removeRecent
import com.ksaetone.app.chords.updatePractice
import com.ksaetone.app.chords.upsertRecent
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SongState {
    data object Empty : SongState
    data class Analyzing(val title: String) : SongState
    data class Failed(@param:StringRes val message: Int) : SongState
    data class Ready(
        val title: String,
        val seconds: Double,
        val chords: List<ChordSegment>,
        val isSample: Boolean,
    ) : SongState
}

/** Playback speed presets offered on the song screen, slowest to normal. */
val PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 0.85f, 1.0f)

class SongViewModel(application: Application) : AndroidViewModel(application) {
    var state by mutableStateOf<SongState>(SongState.Empty)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    private var speedState by mutableFloatStateOf(1f)
    private var capoState by mutableIntStateOf(0)
    private var loopState by mutableStateOf(SongLoop())
    private var recentSongsState by mutableStateOf<List<RecentSong>>(emptyList())
    private var currentUriState by mutableStateOf<String?>(null)

    val speed: Float get() = speedState
    val capo: Int get() = capoState
    val loop: SongLoop get() = loopState
    val recentSongs: List<RecentSong> get() = recentSongsState
    val currentUri: String? get() = currentUriState

    private val songPrefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val recentsSaveMutex = Mutex()
    private val recentsLoaded: Job = viewModelScope.launch {
        val loaded = withContext(Dispatchers.IO) {
            decodeRecentSongs(songPrefs.getString(RECENT_SONGS_KEY, "").orEmpty())
        }
        recentSongsState = loaded
    }

    private val decoder = SongDecoder(application)
    private val detectorLazy = lazy { createChordDetector(application) }
    private val detector get() = detectorLazy.value
    private var analysis: Job? = null
    private var loopWatcher: Job? = null
    private val analysisMutex = Mutex()

    private val playerLazy = lazy {
        ExoPlayer.Builder(application)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                setPlaybackSpeed(speed)
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        this@SongViewModel.isPlaying = isPlaying
                        syncLoopWatcher()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        val activeLoop = loopState
                        val start = activeLoop.startSeconds
                        if (playbackState == Player.STATE_ENDED &&
                            activeLoop.isActive &&
                            start != null
                        ) {
                            player.seekTo((start * 1000).toLong())
                            player.play()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        Log.w(TAG, "Could not play the song", error)
                        analysis?.cancel()
                        loopWatcher?.cancel()
                        loopState = SongLoop()
                        state = SongState.Failed(R.string.error_cannot_read)
                    }
                })
            }
    }
    private val player get() = playerLazy.value

    val positionSeconds: Double
        get() = if (playerLazy.isInitialized()) player.currentPosition / 1000.0 else 0.0

    fun open(uri: Uri) {
        analysis?.cancel()
        loopWatcher?.cancel()
        loopState = SongLoop()
        if (playerLazy.isInitialized()) player.stop()
        val uriString = uri.toString()
        currentUriState = uriString
        try {
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
            // Some document providers only grant temporary read access for the current session.
        }
        analysis = viewModelScope.launch {
            state = SongState.Analyzing("")
            // Serialize analyses so two full-song buffers and ONNX runs never overlap.
            analysisMutex.withLock {
                state = try {
                    recentsLoaded.join()
                    val existing = recentSongsState.find { it.uri == uriString }
                    val restoredCapo = (existing?.capo ?: 0).coerceIn(0, MAX_CAPO)
                    val restoredSpeed = (existing?.speed ?: 1f).coerceIn(0.5f, 1.5f)
                    val expectsSample = !hasChordModel(getApplication())

                    val ready = if (existing != null && existing.canReuseChords(expectsSample)) {
                        val readable = withContext(Dispatchers.IO) { canReadUri(uri) }
                        if (!readable) throw IOException("Song file is no longer accessible")
                        val title = withContext(Dispatchers.IO) {
                            titleOf(uri).ifBlank { existing.title }
                        }
                        SongState.Ready(
                            title = title,
                            seconds = existing.seconds,
                            chords = existing.chords,
                            isSample = existing.isSample,
                        )
                    } else {
                        val title = withContext(Dispatchers.IO) { titleOf(uri) }
                        state = SongState.Analyzing(title)
                        withContext(Dispatchers.Default) {
                            val audio = decoder.decode(uri, detector.sampleRate)
                            SongState.Ready(
                                title = title,
                                seconds = audio.size.toDouble() / detector.sampleRate,
                                chords = detector.detect(audio),
                                isSample = detector.isSample,
                            )
                        }
                    }

                    player.setMediaItem(MediaItem.fromUri(uri))
                    speedState = restoredSpeed
                    capoState = restoredCapo
                    player.setPlaybackSpeed(restoredSpeed)
                    player.prepare()
                    recentSongsState = recentSongsState.upsertRecent(
                        RecentSong(
                            uri = uriString,
                            title = ready.title,
                            seconds = ready.seconds,
                            chords = ready.chords,
                            isSample = ready.isSample,
                            capo = restoredCapo,
                            speed = restoredSpeed,
                            openedAtMillis = System.currentTimeMillis(),
                        )
                    )
                    persistRecentSongs()
                    ready
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SongTooLongException) {
                    SongState.Failed(R.string.error_too_long)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not analyze the song", e)
                    SongState.Failed(R.string.error_cannot_read)
                }
            }
        }
    }

    fun openRecent(song: RecentSong) = open(Uri.parse(song.uri))

    fun removeRecent(uri: String) {
        recentSongsState = recentSongsState.removeRecent(uri)
        persistRecentSongs()
    }

    fun togglePlay() {
        if (player.isPlaying) {
            player.pause()
        } else {
            val activeLoop = loopState
            val start = activeLoop.startSeconds
            if (activeLoop.isActive &&
                start != null &&
                (player.playbackState == Player.STATE_ENDED ||
                    activeLoop.shouldWrap(positionSeconds))
            ) {
                player.seekTo((start * 1000).toLong())
            } else if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0)
            }
            player.play()
        }
    }

    fun pause() {
        if (playerLazy.isInitialized()) player.pause()
    }

    fun seekTo(seconds: Double) = player.seekTo((seconds * 1000).toLong())

    fun setSpeed(newSpeed: Float) {
        val clamped = newSpeed.coerceIn(0.5f, 1.5f)
        speedState = clamped
        if (playerLazy.isInitialized()) player.setPlaybackSpeed(clamped)
        persistCurrentPractice()
    }

    fun setCapo(newCapo: Int) {
        capoState = newCapo.coerceIn(0, MAX_CAPO)
        persistCurrentPractice()
    }

    fun toggleLoop() {
        val ready = state as? SongState.Ready ?: return
        val nextLoop = loopState.toggleAt(positionSeconds, ready.seconds)
        loopState = nextLoop
        val start = nextLoop.startSeconds
        val end = nextLoop.endSeconds
        if (nextLoop.isActive && start != null && end != null && playerLazy.isInitialized()) {
            val pos = positionSeconds
            if (pos >= end || pos < start) {
                player.seekTo((start * 1000).toLong())
            }
        }
        syncLoopWatcher()
    }

    fun clearLoop() {
        loopState = SongLoop()
        syncLoopWatcher()
    }

    override fun onCleared() {
        loopWatcher?.cancel()
        if (playerLazy.isInitialized()) player.release()
        if (detectorLazy.isInitialized()) detector.close()
    }

    private fun syncLoopWatcher() {
        loopWatcher?.cancel()
        val activeLoop = loopState
        val start = activeLoop.startSeconds
        val end = activeLoop.endSeconds
        if (!isPlaying || !activeLoop.isActive || start == null || end == null) return
        val startMs = (start * 1000).toLong()
        loopWatcher = viewModelScope.launch {
            while (true) {
                if (playerLazy.isInitialized() && activeLoop.shouldWrap(positionSeconds)) {
                    player.seekTo(startMs)
                }
                delay(LOOP_POLL_MILLIS)
            }
        }
    }

    private fun persistCurrentPractice() {
        val uri = currentUriState ?: return
        recentSongsState = recentSongsState.updatePractice(uri, capoState, speedState)
        persistRecentSongs()
    }

    private fun persistRecentSongs() {
        viewModelScope.launch {
            recentsSaveMutex.withLock {
                val snapshot = recentSongsState
                withContext(Dispatchers.IO) {
                    songPrefs.edit(commit = true) {
                        putString(RECENT_SONGS_KEY, encodeRecentSongs(snapshot))
                    }
                }
            }
        }
    }

    private fun canReadUri(uri: Uri): Boolean = try {
        getApplication<Application>().contentResolver.openAssetFileDescriptor(uri, "r")?.use {
            true
        } ?: false
    } catch (_: Exception) {
        false
    }

    private fun titleOf(uri: Uri): String {
        val name = getApplication<Application>().contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        return (name ?: uri.lastPathSegment.orEmpty()).substringBeforeLast('.')
    }

    private companion object {
        const val TAG = "SongViewModel"
        const val PREFS_NAME = "songs"
        const val RECENT_SONGS_KEY = "recent_songs"
        const val LOOP_POLL_MILLIS = 40L
    }
}
