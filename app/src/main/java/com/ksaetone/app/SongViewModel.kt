package com.ksaetone.app

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.ksaetone.app.chords.createChordDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    val speed: Float get() = speedState
    val capo: Int get() = capoState

    private val decoder = SongDecoder(application)
    private val detectorLazy = lazy { createChordDetector(application) }
    private val detector get() = detectorLazy.value
    private var analysis: Job? = null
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
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        Log.w(TAG, "Could not play the song", error)
                        analysis?.cancel()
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
        if (playerLazy.isInitialized()) player.stop()
        analysis = viewModelScope.launch {
            state = SongState.Analyzing("")
            // Serialize analyses so two full-song buffers and ONNX runs never overlap.
            analysisMutex.withLock {
                state = try {
                    val title = withContext(Dispatchers.IO) { titleOf(uri) }
                    state = SongState.Analyzing(title)
                    val ready = withContext(Dispatchers.Default) {
                        val audio = decoder.decode(uri, detector.sampleRate)
                        SongState.Ready(
                            title = title,
                            seconds = audio.size.toDouble() / detector.sampleRate,
                            chords = detector.detect(audio),
                            isSample = detector.isSample,
                        )
                    }
                    player.setMediaItem(MediaItem.fromUri(uri))
                    speedState = 1f
                    capoState = 0
                    player.setPlaybackSpeed(1f)
                    player.prepare()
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

    fun togglePlay() {
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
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
    }

    fun setCapo(newCapo: Int) {
        capoState = newCapo.coerceIn(0, MAX_CAPO)
    }

    override fun onCleared() {
        if (playerLazy.isInitialized()) player.release()
        if (detectorLazy.isInitialized()) detector.close()
    }

    private fun titleOf(uri: Uri): String {
        val name = getApplication<Application>().contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        return (name ?: uri.lastPathSegment.orEmpty()).substringBeforeLast('.')
    }

    private companion object {
        const val TAG = "SongViewModel"
    }
}
