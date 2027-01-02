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
import com.ksaetone.app.chords.AnalysisMode
import com.ksaetone.app.chords.ChordSegment
import com.ksaetone.app.chords.MAX_CAPO
import com.ksaetone.app.chords.RemoteAnalysisException
import com.ksaetone.app.chords.RemoteChordAnalyzer
import com.ksaetone.app.chords.RemoteError
import com.ksaetone.app.chords.createChordDetector
import com.ksaetone.app.chords.hasInternetConnection
import com.ksaetone.app.chords.normalizeBaseUrl
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    private val remoteAnalyzer = RemoteChordAnalyzer(application)
    private val detectorLazy = lazy { createChordDetector(application) }
    private val detector get() = detectorLazy.value
    private var analysis: Job? = null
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

    fun open(
        uri: Uri,
        mode: AnalysisMode = AnalysisMode.Auto,
        apiBaseUrl: String = "",
        clientId: String = "",
    ) {
        lastUri = uri
        analysis?.cancel()
        if (playerLazy.isInitialized()) player.stop()
        analysis = viewModelScope.launch {
            state = SongState.Analyzing("")
            // Serialize analyses so two full-song buffers and ONNX runs never overlap.
            analysisMutex.withLock {
                val result = try {
                    val meta = withContext(Dispatchers.IO) { metadataOf(uri) }
                    state = SongState.Analyzing(meta.title)
                    val normalizedUrl = normalizeBaseUrl(apiBaseUrl)
                    when (mode) {
                        AnalysisMode.Offline -> analyzeOnDevice(uri, meta.title)

                        AnalysisMode.Online -> {
                            when {
                                normalizedUrl == null ->
                                    SongState.Failed(R.string.error_server_not_configured)

                                !hasInternetConnection(getApplication()) ->
                                    SongState.Failed(R.string.error_offline)

                                else -> analyzeOnline(uri, meta, normalizedUrl, clientId)
                            }
                        }

                        AnalysisMode.Auto -> {
                            var remoteReady: SongState.Ready? = null
                            if (normalizedUrl != null &&
                                hasInternetConnection(getApplication()) &&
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
                    speedState = 1f
                    capoState = 0
                    player.setPlaybackSpeed(1f)
                    player.prepare()
                }
                state = result
            }
        }
    }

    fun reanalyzeIfLoaded(mode: AnalysisMode, apiBaseUrl: String, clientId: String) {
        val uri = lastUri ?: return
        if (state is SongState.Ready || state is SongState.Failed) {
            open(uri, mode, apiBaseUrl, clientId)
        }
    }

    private suspend fun analyzeOnDevice(uri: Uri, title: String): SongState.Ready =
        withContext(Dispatchers.Default) {
            val audio = decoder.decode(uri, detector.sampleRate)
            SongState.Ready(
                title = title,
                seconds = audio.size.toDouble() / detector.sampleRate,
                chords = detector.detect(audio),
                isSample = detector.isSample,
                source = if (detector.isSample) ChordSource.Sample else ChordSource.OnDevice,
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
    }
}
