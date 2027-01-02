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
import com.ksaetone.app.chords.AnalysisMode
import com.ksaetone.app.chords.ChordSegment
import com.ksaetone.app.chords.MAX_CAPO
import com.ksaetone.app.chords.RecentSong
import com.ksaetone.app.chords.RemoteAnalysisException
import com.ksaetone.app.chords.RemoteChordAnalyzer
import com.ksaetone.app.chords.RemoteError
import com.ksaetone.app.chords.SongLoop
import com.ksaetone.app.chords.createChordDetector
import com.ksaetone.app.chords.decodeRecentSongs
import com.ksaetone.app.chords.encodeRecentSongs
import com.ksaetone.app.chords.hasChordModel
import com.ksaetone.app.chords.hasInternetConnection
import com.ksaetone.app.chords.normalizeBaseUrl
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

enum class ChordSource { Online, OnDevice, Sample }

sealed interface SongState {
    data object Empty : SongState
    data class Analyzing(val title: String, val isOnline: Boolean = false) : SongState
    data class Failed(@param:StringRes val message: Int) : SongState
    data class Ready(
        val title: String,
        val seconds: Double,
        val chords: List<ChordSegment>,
        val isSample: Boolean,
        val source: ChordSource = if (isSample) ChordSource.Sample else ChordSource.OnDevice,
        val keyLabel: String? = null,
        val bpm: Double? = null,
        val musicStartSeconds: Double? = null,
        val waveform: List<Float> = emptyList(),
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
    private val remoteAnalyzer = RemoteChordAnalyzer(application)
    private val detectorLock = Any()
    private var activeDetector: com.ksaetone.app.chords.ChordDetector? = null
    private fun getOrCreateDetector(): com.ksaetone.app.chords.ChordDetector =
        synchronized(detectorLock) {
            activeDetector ?: createChordDetector(getApplication()).also { activeDetector = it }
        }
    private var analysis: Job? = null
    private var loopWatcher: Job? = null
    private val analysisMutex = Mutex()
    private var lastUri: Uri? = null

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

    fun open(
        uri: Uri,
        mode: AnalysisMode = AnalysisMode.Auto,
        apiBaseUrl: String = "",
        clientId: String = "",
        forceReanalyze: Boolean = false,
    ) {
        lastUri = uri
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
                var restoredCapo = 0
                var restoredSpeed = 1f
                val result = try {
                    recentsLoaded.join()
                    val existing = recentSongsState.find { it.uri == uriString }
                    restoredCapo = (existing?.capo ?: 0).coerceIn(0, MAX_CAPO)
                    restoredSpeed = (existing?.speed ?: 1f).coerceIn(0.5f, 1.5f)
                    val expectsSample = !hasChordModel(getApplication())
                    val normalizedUrl = normalizeBaseUrl(apiBaseUrl)
                    val onlineAvailable =
                        normalizedUrl != null && hasInternetConnection(getApplication())

                    if (!forceReanalyze &&
                        existing != null &&
                        existing.canReuseChords(expectsSample, mode, onlineAvailable)
                    ) {
                        val readable = withContext(Dispatchers.IO) { canReadUri(uri) }
                        if (!readable) throw IOException("Song file is no longer accessible")
                        val meta = withContext(Dispatchers.IO) { metadataOf(uri) }
                        SongState.Ready(
                            title = meta.title.ifBlank { existing.title },
                            seconds = existing.seconds,
                            chords = existing.chords,
                            isSample = existing.isSample,
                            source = when {
                                existing.isSample -> ChordSource.Sample
                                existing.isOnline -> ChordSource.Online
                                else -> ChordSource.OnDevice
                            },
                            keyLabel = existing.keyLabel,
                            bpm = existing.bpm,
                            musicStartSeconds = existing.musicStartSeconds,
                            waveform = existing.waveform,
                        )
                    } else {
                        val meta = withContext(Dispatchers.IO) { metadataOf(uri) }
                        state = SongState.Analyzing(meta.title)
                        when (mode) {
                            AnalysisMode.Offline -> analyzeOnDevice(uri, meta.title)

                            AnalysisMode.Online -> {
                                when {
                                    normalizedUrl == null ->
                                        SongState.Failed(R.string.error_server_not_configured)

                                    !onlineAvailable ->
                                        SongState.Failed(R.string.error_offline)

                                    else -> analyzeOnline(uri, meta, normalizedUrl, clientId)
                                }
                            }

                            AnalysisMode.Auto -> {
                                var remoteReady: SongState.Ready? = null
                                if (onlineAvailable &&
                                    normalizedUrl != null &&
                                    remoteAnalyzer.isServerReady(normalizedUrl)
                                ) {
                                    state = SongState.Analyzing(meta.title, isOnline = true)
                                    remoteReady = try {
                                        val remote = remoteAnalyzer.analyze(
                                            baseUrl = normalizedUrl,
                                            uri = uri,
                                            displayName = meta.displayName,
                                            mimeType = meta.mimeType,
                                            title = meta.title,
                                            clientId = clientId,
                                        )
                                        SongState.Ready(
                                            title = meta.title,
                                            seconds = remote.durationSeconds,
                                            chords = remote.chords,
                                            isSample = false,
                                            source = ChordSource.Online,
                                            keyLabel = remote.keyLabel,
                                            bpm = remote.bpm,
                                            musicStartSeconds = remote.musicStartSeconds
                                                ?: com.ksaetone.app.chords.detectMusicStart(remote.chords),
                                            waveform = remote.waveform,
                                        )
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Online analysis failed; falling back to device", e)
                                        null
                                    }
                                }
                                if (remoteReady != null) {
                                    remoteReady
                                } else {
                                    state = SongState.Analyzing(meta.title, isOnline = false)
                                    analyzeOnDevice(uri, meta.title)
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SongTooLongException) {
                    SongState.Failed(R.string.error_too_long)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not analyze the song", e)
                    SongState.Failed(R.string.error_cannot_read)
                }
                if (result is SongState.Ready) {
                    player.setMediaItem(MediaItem.fromUri(uri))
                    speedState = restoredSpeed
                    capoState = restoredCapo
                    player.setPlaybackSpeed(restoredSpeed)
                    player.prepare()
                    recentSongsState = recentSongsState.upsertRecent(
                        RecentSong(
                            uri = uriString,
                            title = result.title,
                            seconds = result.seconds,
                            chords = result.chords,
                            isSample = result.isSample,
                            capo = restoredCapo,
                            speed = restoredSpeed,
                            openedAtMillis = System.currentTimeMillis(),
                            isOnline = result.source == ChordSource.Online,
                            keyLabel = result.keyLabel,
                            bpm = result.bpm,
                            musicStartSeconds = result.musicStartSeconds,
                            waveform = result.waveform,
                        )
                    )
                    persistRecentSongs()
                }
                state = result
            }
        }
    }

    fun openRecent(
        song: RecentSong,
        mode: AnalysisMode = AnalysisMode.Auto,
        apiBaseUrl: String = "",
        clientId: String = "",
    ) = open(Uri.parse(song.uri), mode, apiBaseUrl, clientId)

    fun removeRecent(uri: String) {
        recentSongsState = recentSongsState.removeRecent(uri)
        persistRecentSongs()
    }

    fun reanalyzeIfLoaded(mode: AnalysisMode, apiBaseUrl: String, clientId: String) {
        val uri = lastUri ?: return
        if (state is SongState.Ready || state is SongState.Failed) {
            open(uri, mode, apiBaseUrl, clientId, forceReanalyze = true)
        }
    }

    private suspend fun analyzeOnDevice(uri: Uri, title: String): SongState.Ready =
        withContext(Dispatchers.Default) {
            val detector = getOrCreateDetector()
            val audio = decoder.decode(uri, detector.sampleRate)
            val chords = detector.detect(audio)
            SongState.Ready(
                title = title,
                seconds = audio.size.toDouble() / detector.sampleRate,
                chords = chords,
                isSample = detector.isSample,
                source = if (detector.isSample) ChordSource.Sample else ChordSource.OnDevice,
                musicStartSeconds = com.ksaetone.app.chords.detectMusicStart(chords),
                waveform = com.ksaetone.app.chords.extractWaveform(audio, bins = 96),
            )
        }

    private suspend fun analyzeOnline(
        uri: Uri,
        meta: SongMetadata,
        baseUrl: String,
        clientId: String,
    ): SongState {
        state = SongState.Analyzing(meta.title, isOnline = true)
        return try {
            val remote = remoteAnalyzer.analyze(
                baseUrl = baseUrl,
                uri = uri,
                displayName = meta.displayName,
                mimeType = meta.mimeType,
                title = meta.title,
                clientId = clientId,
            )
            SongState.Ready(
                title = meta.title,
                seconds = remote.durationSeconds,
                chords = remote.chords,
                isSample = false,
                source = ChordSource.Online,
                keyLabel = remote.keyLabel,
                bpm = remote.bpm,
                musicStartSeconds = remote.musicStartSeconds
                    ?: com.ksaetone.app.chords.detectMusicStart(remote.chords),
                waveform = remote.waveform,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: RemoteAnalysisException) {
            Log.w(TAG, "Online analysis error: ${e.error}", e)
            val message = when (e.error) {
                RemoteError.FileTooLarge -> R.string.error_file_too_large
                RemoteError.QuotaExceeded -> R.string.error_daily_limit
                RemoteError.ServiceUnavailable,
                RemoteError.ServerError,
                -> R.string.error_server_unavailable
            }
            SongState.Failed(message)
        } catch (e: IOException) {
            Log.w(TAG, "Online analysis unreachable", e)
            SongState.Failed(R.string.error_server_unavailable)
        }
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

    fun reloadDetector() {
        viewModelScope.launch {
            analysisMutex.withLock { closeDetectorNow() }
        }
    }

    private fun closeDetectorNow() {
        val old = synchronized(detectorLock) {
            activeDetector.also { activeDetector = null }
        }
        old?.close()
    }

    override fun onCleared() {
        loopWatcher?.cancel()
        if (playerLazy.isInitialized()) player.release()
        closeDetectorNow()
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

    private fun metadataOf(uri: Uri): SongMetadata {
        val resolver = getApplication<Application>().contentResolver
        val displayName = resolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        val mimeType = resolver.getType(uri)
        val title = (displayName ?: uri.lastPathSegment.orEmpty()).substringBeforeLast('.')
        return SongMetadata(title = title, displayName = displayName, mimeType = mimeType)
    }

    private data class SongMetadata(
        val title: String,
        val displayName: String?,
        val mimeType: String?,
    )

    private companion object {
        const val TAG = "SongViewModel"
        const val PREFS_NAME = "songs"
        const val RECENT_SONGS_KEY = "recent_songs"
        const val LOOP_POLL_MILLIS = 40L
    }
}
