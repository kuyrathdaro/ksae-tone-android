package com.ksaetone.app.chords

import android.content.Context
import androidx.core.content.edit
import com.ksaetone.app.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** Manifest returned by `ksae-tone-ai` `GET /latest.json` for in-app offline ONNX model updates. */
data class OtaModelManifest(
    val version: String,
    val name: String,
    val engineType: String,
    val modelUrl: String,
    val configUrl: String,
    val sha256: String,
    val notes: String,
)

internal fun parseLatestManifest(json: String): OtaModelManifest? = try {
    val obj = JSONObject(json)
    val version = if (obj.isNull("version")) "" else obj.optString("version", "").trim()
    val modelUrl = if (obj.isNull("model_url")) "" else obj.optString("model_url", "").trim()
    val configUrl = if (obj.isNull("config_url")) "" else obj.optString("config_url", "").trim()
    val engineType = if (obj.isNull("engine_type")) "onnx" else obj.optString("engine_type", "onnx").trim()
    if (version.isBlank() ||
        modelUrl.isBlank() ||
        configUrl.isBlank() ||
        !engineType.equals("onnx", ignoreCase = true)
    ) {
        null
    } else {
        OtaModelManifest(
            version = version,
            name = if (obj.isNull("name")) version else obj.optString("name", version).ifBlank { version },
            engineType = engineType,
            modelUrl = modelUrl,
            configUrl = configUrl,
            sha256 = if (obj.isNull("sha256")) "" else obj.optString("sha256", "").trim().lowercase(Locale.ROOT),
            notes = if (obj.isNull("notes")) "" else obj.optString("notes", "").trim(),
        )
    }
} catch (_: JSONException) {
    null
}

/** Resolves an absolute or relative manifest URL against [baseUrl], enforcing HTTPS unless [allowCleartext]. */
internal fun resolveManifestUrl(
    rawUrl: String,
    baseUrl: String,
    allowCleartext: Boolean = BuildConfig.ALLOW_CUSTOM_API_URL,
): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    val parsed = try {
        URI(trimmed)
    } catch (_: Exception) {
        return null
    }
    if (parsed.scheme != null) {
        val scheme = parsed.scheme.lowercase(Locale.ROOT)
        val allowed = scheme == "https" || (allowCleartext && scheme == "http")
        return if (allowed && !parsed.host.isNullOrBlank()) trimmed else null
    }
    val normalizedBase = normalizeBaseUrl(baseUrl, allowCleartext) ?: return null
    val resolved = try {
        val anchor = if (trimmed.startsWith("/")) URI(normalizedBase) else URI("$normalizedBase/")
        anchor.resolve(trimmed).toString()
    } catch (_: Exception) {
        return null
    }
    val resolvedUri = try {
        URI(resolved)
    } catch (_: Exception) {
        return null
    }
    val scheme = resolvedUri.scheme?.lowercase(Locale.ROOT) ?: return null
    val allowed = scheme == "https" || (allowCleartext && scheme == "http")
    return if (allowed && !resolvedUri.host.isNullOrBlank()) resolved else null
}

internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).toHexLower()

internal fun sanitizeVersionDirName(version: String): String {
    val cleaned = version.trim()
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
        .replace(Regex("\\.{2,}"), "_")
        .trim('.', '_')
    return cleaned.ifBlank { "model" }
}

private fun ByteArray.toHexLower(): String {
    val chars = CharArray(size * 2)
    val hex = "0123456789abcdef"
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        chars[i * 2] = hex[v ushr 4]
        chars[i * 2 + 1] = hex[v and 0x0F]
    }
    return String(chars)
}

/** Downloads, verifies (config + optional SHA-256), and tracks OTA offline ONNX models. */
class OtaModelManager(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun installedVersion(): String? =
        if (installedModelFiles() != null) prefs.getString(KEY_INSTALLED_VERSION, null) else null

    /** Returns `(model.onnx, config.json)` when an OTA model is installed and non-empty. */
    fun installedModelFiles(): Pair<File, File>? {
        val dirPath = prefs.getString(KEY_INSTALLED_DIR, null)?.takeIf { it.isNotBlank() }
            ?: return null
        val dir = File(dirPath)
        val modelFile = File(dir, MODEL_FILE)
        val configFile = File(dir, CONFIG_FILE)
        return if (modelFile.isFile && modelFile.length() > 0L &&
            configFile.isFile && configFile.length() > 0L
        ) {
            modelFile to configFile
        } else {
            null
        }
    }

    suspend fun fetchLatest(baseUrl: String): OtaModelManifest? = withContext(Dispatchers.IO) {
        val normalized = normalizeBaseUrl(baseUrl) ?: return@withContext null
        var conn: HttpURLConnection? = null
        var cancelHandle: DisposableHandle? = null
        try {
            val connection = URI("$normalized/latest.json").toURL()
                .openConnection() as HttpURLConnection
            conn = connection
            cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) runCatching { connection.disconnect() }
            }
            connection.requestMethod = "GET"
            connection.connectTimeout = MANIFEST_TIMEOUT_MS
            connection.readTimeout = MANIFEST_TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode !in 200..299) return@withContext null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseLatestManifest(body)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            cancelHandle?.dispose()
            conn?.disconnect()
        }
    }

    suspend fun downloadModel(
        manifest: OtaModelManifest,
        baseUrl: String,
        allowCleartext: Boolean = BuildConfig.ALLOW_CUSTOM_API_URL,
        onProgress: (Float) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        val configUrl = resolveManifestUrl(manifest.configUrl, baseUrl, allowCleartext)
            ?: throw IOException("Invalid config URL")
        val modelUrl = resolveManifestUrl(manifest.modelUrl, baseUrl, allowCleartext)
            ?: throw IOException("Invalid model URL")

        val configText = downloadText(configUrl)
        // Validate config schema before downloading the larger ONNX weights.
        ModelConfig.parse(configText)

        val versionDir = File(
            context.filesDir,
            "$OTA_ROOT_FOLDER/${sanitizeVersionDirName(manifest.version)}",
        )
        if (!versionDir.exists() && !versionDir.mkdirs()) {
            throw IOException("Could not create model directory")
        }

        val partFile = File(versionDir, "$MODEL_FILE.part")
        val modelFile = File(versionDir, MODEL_FILE)
        val configFile = File(versionDir, CONFIG_FILE)

        val digest = MessageDigest.getInstance("SHA-256")
        var conn: HttpURLConnection? = null
        var cancelHandle: DisposableHandle? = null
        try {
            val connection = URI(modelUrl).toURL().openConnection() as HttpURLConnection
            conn = connection
            cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) runCatching { connection.disconnect() }
            }
            connection.requestMethod = "GET"
            connection.connectTimeout = DOWNLOAD_CONNECT_TIMEOUT_MS
            connection.readTimeout = DOWNLOAD_READ_TIMEOUT_MS
            if (connection.responseCode !in 200..299) {
                throw IOException("Model download failed (HTTP ${connection.responseCode})")
            }
            val totalLength = connection.contentLengthLong
            var downloaded = 0L
            onProgress(if (totalLength > 0L) 0f else -1f)
            connection.inputStream.use { input ->
                FileOutputStream(partFile, false).use { out ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read > 0) {
                            out.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            if (totalLength > 0L) {
                                onProgress((downloaded.toFloat() / totalLength).coerceIn(0f, 1f))
                            }
                        }
                    }
                    out.flush()
                }
            }
            if (downloaded == 0L) throw IOException("Downloaded model is empty")
        } finally {
            cancelHandle?.dispose()
            conn?.disconnect()
        }

        if (manifest.sha256.isNotBlank()) {
            val actualHash = digest.digest().toHexLower()
            if (!actualHash.equals(manifest.sha256, ignoreCase = true)) {
                throw IOException("Checksum mismatch")
            }
        }

        if (!partFile.renameTo(modelFile)) {
            partFile.inputStream().use { input ->
                FileOutputStream(modelFile, false).use { output -> input.copyTo(output) }
            }
        }
        FileOutputStream(configFile, false).use { out ->
            out.write(configText.toByteArray(Charsets.UTF_8))
            out.flush()
        }
        prefs.edit(commit = true) {
            putString(KEY_INSTALLED_VERSION, manifest.version)
            putString(KEY_INSTALLED_DIR, versionDir.absolutePath)
        }
        onProgress(1f)
    }

    private suspend fun downloadText(url: String): String {
        var conn: HttpURLConnection? = null
        var cancelHandle: DisposableHandle? = null
        return try {
            val connection = URI(url).toURL().openConnection() as HttpURLConnection
            conn = connection
            cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) runCatching { connection.disconnect() }
            }
            connection.requestMethod = "GET"
            connection.connectTimeout = DOWNLOAD_CONNECT_TIMEOUT_MS
            connection.readTimeout = MANIFEST_TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode !in 200..299) {
                throw IOException("Config download failed (HTTP ${connection.responseCode})")
            }
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            cancelHandle?.dispose()
            conn?.disconnect()
        }
    }

    private companion object {
        const val PREFS_NAME = "ota_model"
        const val KEY_INSTALLED_VERSION = "installed_version"
        const val KEY_INSTALLED_DIR = "installed_dir"
        const val OTA_ROOT_FOLDER = "chord_model_ota"
        const val MODEL_FILE = "model.onnx"
        const val CONFIG_FILE = "config.json"
        const val MANIFEST_TIMEOUT_MS = 5_000
        const val DOWNLOAD_CONNECT_TIMEOUT_MS = 10_000
        const val DOWNLOAD_READ_TIMEOUT_MS = 120_000
        const val DOWNLOAD_BUFFER_BYTES = 32 * 1024
    }
}
