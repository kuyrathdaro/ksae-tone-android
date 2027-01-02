package com.ksaetone.app.chords

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.annotation.StringRes
import com.ksaetone.app.BuildConfig
import com.ksaetone.app.R
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** How the app chooses between the `ksae-tone-ai` API and the on-device ONNX model. */
enum class AnalysisMode(
    @param:StringRes val label: Int,
    @param:StringRes val description: Int,
) {
    Auto(R.string.analysis_mode_auto, R.string.analysis_mode_auto_help),
    Offline(R.string.analysis_mode_offline, R.string.analysis_mode_offline_help),
    Online(R.string.analysis_mode_online, R.string.analysis_mode_online_help);

    companion object {
        fun fromSavedName(name: String?): AnalysisMode =
            entries.find { it.name == name } ?: Auto
    }
}

enum class RemoteError {
    FileTooLarge,
    QuotaExceeded,
    ServiceUnavailable,
    ServerError,
}

class RemoteAnalysisException(
    val error: RemoteError,
    message: String,
) : IOException(message)

data class RemoteAnalysisResult(
    val durationSeconds: Double,
    val chords: List<ChordSegment>,
)

/** Picks the API base URL, honoring a custom override only in builds that allow it (`debug`). */
fun effectiveApiBaseUrl(
    customUrl: String,
    defaultUrl: String = BuildConfig.API_BASE_URL,
    allowCustomUrl: Boolean = BuildConfig.ALLOW_CUSTOM_API_URL,
): String {
    val chosen = if (allowCustomUrl && customUrl.isNotBlank()) customUrl else defaultUrl
    return chosen.trim().trimEnd('/')
}

/** Validates and normalizes an API base URL without trailing slashes, or null if disallowed. */
fun normalizeBaseUrl(
    raw: String,
    allowCleartext: Boolean = BuildConfig.ALLOW_CUSTOM_API_URL,
): String? {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) return null
    val uri = try {
        URI(trimmed)
    } catch (_: Exception) {
        return null
    }
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    val schemeAllowed = scheme == "https" || (allowCleartext && scheme == "http")
    if (!schemeAllowed || uri.host.isNullOrBlank()) return null
    return trimmed
}

internal fun resolveUploadFilename(displayName: String?, mimeType: String?): String {
    val cleanName = displayName
        ?.substringAfterLast('/')
        ?.substringAfterLast('\\')
        ?.replace(UNSAFE_FILENAME_CHARS, "_")
        ?.trim()
        .orEmpty()
    val lastDot = cleanName.lastIndexOf('.')
    if (lastDot > 0 && cleanName.substring(lastDot + 1).matches(EXTENSION_REGEX)) {
        return cleanName
    }
    val base = cleanName.ifBlank { "song" }
    val normalizedMime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val ext = MIME_EXTENSIONS[normalizedMime]
        ?: runCatching { MimeTypeMap.getSingleton()?.getExtensionFromMimeType(normalizedMime) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        ?: "mp3"
    return "$base.$ext"
}

internal fun parseHealthReady(json: String): Boolean = try {
    val obj = JSONObject(json)
    obj.optString("status") == "ok" &&
        obj.optBoolean("model_loaded", false) &&
        !obj.optBoolean("maintenance_mode", false)
} catch (_: JSONException) {
    false
}

internal fun parseAnalyzeResponse(json: String): RemoteAnalysisResult {
    val root = JSONObject(json)
    val chordsArray = root.getJSONArray("chords")
    val segments = ArrayList<ChordSegment>(chordsArray.length())
    for (i in 0 until chordsArray.length()) {
        val obj = chordsArray.getJSONObject(i)
        val rawBasic = if (obj.isNull("basic")) "" else obj.optString("basic")
        val fallbackChord = if (obj.isNull("chord")) NO_CHORD else obj.optString("chord", NO_CHORD)
        val basic = rawBasic.ifBlank { fallbackChord }
        val rawRich = if (obj.isNull("rich")) "" else obj.optString("rich")
        val rich = rawRich.ifBlank { basic }
        segments += ChordSegment(
            startSeconds = obj.getDouble("start"),
            endSeconds = obj.getDouble("end"),
            chord = basic,
            richChord = rich,
        )
    }
    val rawDuration = root.optDouble("duration", 0.0)
    val duration = if (rawDuration <= 0.0 || rawDuration.isNaN()) {
        segments.lastOrNull()?.endSeconds ?: 0.0
    } else {
        rawDuration
    }
    if (segments.isEmpty() || duration <= 0.0) {
        throw IOException("Remote analysis returned no chords")
    }
    return RemoteAnalysisResult(durationSeconds = duration, chords = segments)
}

/**
 * Checks whether the device has a usable network connection. In `debug` builds, Wi-Fi and Ethernet
 * without internet validation still count so local PC servers on the LAN remain reachable.
 */
fun hasInternetConnection(
    context: Context,
    allowLocalNetwork: Boolean = BuildConfig.ALLOW_CUSTOM_API_URL,
): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val network = manager.activeNetwork ?: return false
    val caps = manager.getNetworkCapabilities(network) ?: return false
    val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    return if (allowLocalNetwork) {
        hasInternet ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    } else {
        hasInternet && validated
    }
}

/** Calls `ksae-tone-ai` PR #5's FastAPI `GET /health` and `POST /analyze` endpoints. */
class RemoteChordAnalyzer(private val context: Context) {

    suspend fun isServerReady(baseUrl: String): Boolean = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        var cancelHandle: kotlinx.coroutines.DisposableHandle? = null
        try {
            val connection = URI("$baseUrl/health").toURL().openConnection() as HttpURLConnection
            conn = connection
            cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) runCatching { connection.disconnect() }
            }
            connection.requestMethod = "GET"
            connection.connectTimeout = HEALTH_TIMEOUT_MS
            connection.readTimeout = HEALTH_TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode !in 200..299) return@withContext false
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseHealthReady(body)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        } finally {
            cancelHandle?.dispose()
            conn?.disconnect()
        }
    }

    suspend fun analyze(
        baseUrl: String,
        uri: Uri,
        displayName: String?,
        mimeType: String?,
        title: String,
        clientId: String,
    ): RemoteAnalysisResult = withContext(Dispatchers.IO) {
        val encodedTitle = URLEncoder.encode(title.ifBlank { "song" }, "UTF-8")
        val conn = URI("$baseUrl/analyze?title=$encodedTitle").toURL()
            .openConnection() as HttpURLConnection
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) runCatching { conn.disconnect() }
        }
        try {
            val boundary = "----KsaeToneBoundary${UUID.randomUUID().toString().replace("-", "")}"
            val filename = resolveUploadFilename(displayName, mimeType)
            val partMime = mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream"

            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.useCaches = false
            conn.connectTimeout = ANALYZE_CONNECT_TIMEOUT_MS
            conn.readTimeout = ANALYZE_READ_TIMEOUT_MS
            conn.setChunkedStreamingMode(CHUNK_BYTES)
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            conn.setRequestProperty("Accept", "application/json")
            if (clientId.isNotBlank()) conn.setRequestProperty("X-Client-Id", clientId)

            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Could not open selected file")
            input.use { stream ->
                conn.outputStream.use { out ->
                    val header = buildString {
                        append("--").append(boundary).append("\r\n")
                        append("Content-Disposition: form-data; name=\"file\"; filename=\"")
                        append(filename).append("\"\r\n")
                        append("Content-Type: ").append(partMime).append("\r\n\r\n")
                    }
                    out.write(header.toByteArray(Charsets.UTF_8))

                    val buffer = ByteArray(CHUNK_BYTES)
                    var totalBytes = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = stream.read(buffer)
                        if (read < 0) break
                        if (read > 0) {
                            out.write(buffer, 0, read)
                            totalBytes += read
                        }
                    }
                    if (totalBytes == 0L) throw IOException("Uploaded file is empty")

                    out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }

            val code = conn.responseCode
            if (code in 200..299) {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                parseAnalyzeResponse(body)
            } else {
                val errorText = conn.errorStream
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                val kind = when (code) {
                    HttpURLConnection.HTTP_ENTITY_TOO_LARGE -> RemoteError.FileTooLarge
                    HTTP_TOO_MANY_REQUESTS -> RemoteError.QuotaExceeded
                    HttpURLConnection.HTTP_UNAVAILABLE -> RemoteError.ServiceUnavailable
                    else -> RemoteError.ServerError
                }
                throw RemoteAnalysisException(kind, "Remote analysis failed (HTTP $code): $errorText")
            }
        } finally {
            cancelHandle?.dispose()
            conn.disconnect()
        }
    }
}

private const val HEALTH_TIMEOUT_MS = 2_500
private const val ANALYZE_CONNECT_TIMEOUT_MS = 10_000
private const val ANALYZE_READ_TIMEOUT_MS = 120_000
private const val CHUNK_BYTES = 64 * 1024
private const val HTTP_TOO_MANY_REQUESTS = 429

private val UNSAFE_FILENAME_CHARS = Regex("[\\r\\n\"\\\\]")
private val EXTENSION_REGEX = Regex("^[A-Za-z0-9]{1,6}$")
private val MIME_EXTENSIONS = mapOf(
    "audio/mpeg" to "mp3",
    "audio/mp3" to "mp3",
    "audio/mp4" to "m4a",
    "audio/x-m4a" to "m4a",
    "audio/wav" to "wav",
    "audio/x-wav" to "wav",
    "audio/ogg" to "ogg",
    "audio/flac" to "flac",
    "video/mp4" to "mp4",
    "video/webm" to "webm",
    "video/x-matroska" to "mkv",
)
