package com.ksaetone.app.chords

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class QuotaBucket(
    val limit: Int,
    val used: Int,
    val remaining: Int,
    val resetsAt: String,
)

data class ApiQuota(
    val unlimited: Boolean,
    val analyze: QuotaBucket,
    val wish: QuotaBucket,
)

data class SongWish(
    val id: Int,
    val songTitle: String,
    val artist: String,
    val sourceUrl: String,
    val notes: String,
    val language: String,
    val requesterName: String,
    val status: String,
    val moderatorNote: String,
    val createdAt: String,
)

internal fun parseQuotaResponse(json: String): ApiQuota {
    val obj = JSONObject(json)
    return ApiQuota(
        unlimited = obj.optBoolean("unlimited", false),
        analyze = parseQuotaBucket(obj.optJSONObject("analyze")),
        wish = parseQuotaBucket(obj.optJSONObject("wish")),
    )
}

internal fun parseQuotaBucket(obj: JSONObject?): QuotaBucket {
    if (obj == null) return QuotaBucket(limit = 0, used = 0, remaining = 0, resetsAt = "")
    return QuotaBucket(
        limit = obj.optInt("limit", 0).coerceAtLeast(0),
        used = obj.optInt("used", 0).coerceAtLeast(0),
        remaining = obj.optInt("remaining", 0).coerceAtLeast(0),
        resetsAt = if (obj.isNull("resets_at")) "" else obj.optString("resets_at", ""),
    )
}

internal fun parsePublicWishesResponse(json: String): List<SongWish> {
    val root = JSONObject(json)
    val array = root.optJSONArray("wishes") ?: return emptyList()
    val result = ArrayList<SongWish>(array.length())
    for (i in 0 until array.length()) {
        val obj = array.optJSONObject(i) ?: continue
        result += parseWish(obj)
    }
    return result
}

internal fun parseCreatedWishResponse(json: String): Pair<SongWish, QuotaBucket?> {
    val root = JSONObject(json)
    val wish = parseWish(root.getJSONObject("wish"))
    val quotaObj = root.optJSONObject("quota")
    val bucket = if (quotaObj != null && !quotaObj.optBoolean("unlimited", false)) {
        parseQuotaBucket(quotaObj)
    } else {
        null
    }
    return wish to bucket
}

private fun parseWish(obj: JSONObject): SongWish = SongWish(
    id = obj.optInt("id", 0),
    songTitle = obj.optString("song_title", "").trim(),
    artist = if (obj.isNull("artist")) "" else obj.optString("artist", "").trim(),
    sourceUrl = if (obj.isNull("source_url")) "" else obj.optString("source_url", "").trim(),
    notes = if (obj.isNull("notes")) "" else obj.optString("notes", "").trim(),
    language = if (obj.isNull("language")) "km" else obj.optString("language", "km"),
    requesterName = if (obj.isNull("requester_name")) "" else obj.optString("requester_name", "").trim(),
    status = if (obj.isNull("status")) "pending" else obj.optString("status", "pending"),
    moderatorNote = if (obj.isNull("moderator_note")) "" else obj.optString("moderator_note", "").trim(),
    createdAt = if (obj.isNull("created_at")) "" else obj.optString("created_at", ""),
)

internal fun buildWishRequestBody(
    songTitle: String,
    artist: String,
    sourceUrl: String,
    notes: String,
    language: String,
    requesterName: String,
): String {
    val normalizedLang = if (language.lowercase().startsWith("en")) "en" else "km"
    return JSONObject()
        .put("song_title", songTitle.trim())
        .put("artist", artist.trim())
        .put("source_url", sourceUrl.trim())
        .put("notes", notes.trim())
        .put("language", normalizedLang)
        .put("requester_name", requesterName.trim())
        .toString()
}

/** Client for `ksae-tone-ai` `/api/quota`, `/api/wishes/public`, and `POST /api/wishes`. */
class SongRequestClient {

    suspend fun fetchQuota(baseUrl: String, clientId: String): ApiQuota =
        withContext(Dispatchers.IO) {
            val body = getJson("$baseUrl/api/quota", clientId)
            parseQuotaResponse(body)
        }

    suspend fun fetchPublicWishes(baseUrl: String): List<SongWish> =
        withContext(Dispatchers.IO) {
            val body = getJson("$baseUrl/api/wishes/public", clientId = "")
            parsePublicWishesResponse(body)
        }

    suspend fun submitWish(
        baseUrl: String,
        clientId: String,
        songTitle: String,
        artist: String,
        sourceUrl: String,
        notes: String,
        language: String,
        requesterName: String,
    ): Pair<SongWish, QuotaBucket?> = withContext(Dispatchers.IO) {
        val payload = buildWishRequestBody(
            songTitle = songTitle,
            artist = artist,
            sourceUrl = sourceUrl,
            notes = notes,
            language = language,
            requesterName = requesterName,
        )
        var conn: HttpURLConnection? = null
        var cancelHandle: DisposableHandle? = null
        try {
            val connection = URI("$baseUrl/api/wishes").toURL()
                .openConnection() as HttpURLConnection
            conn = connection
            cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) runCatching { connection.disconnect() }
            }
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.useCaches = false
            connection.connectTimeout = REQUEST_TIMEOUT_MS
            connection.readTimeout = REQUEST_TIMEOUT_MS
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connection.setRequestProperty("Accept", "application/json")
            if (clientId.isNotBlank()) connection.setRequestProperty("X-Client-Id", clientId)
            connection.outputStream.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = connection.responseCode
            if (code in 200..299) {
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                parseCreatedWishResponse(body)
            } else {
                val errText = connection.errorStream
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                val kind = when (code) {
                    HTTP_TOO_MANY_REQUESTS -> RemoteError.QuotaExceeded
                    HttpURLConnection.HTTP_UNAVAILABLE -> RemoteError.ServiceUnavailable
                    else -> RemoteError.ServerError
                }
                throw RemoteAnalysisException(kind, "Wish request failed (HTTP $code): $errText")
            }
        } finally {
            cancelHandle?.dispose()
            conn?.disconnect()
        }
    }

    private suspend fun getJson(url: String, clientId: String): String {
        var conn: HttpURLConnection? = null
        var cancelHandle: DisposableHandle? = null
        return try {
            val connection = URI(url).toURL().openConnection() as HttpURLConnection
            conn = connection
            cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) runCatching { connection.disconnect() }
            }
            connection.requestMethod = "GET"
            connection.connectTimeout = REQUEST_TIMEOUT_MS
            connection.readTimeout = REQUEST_TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            if (clientId.isNotBlank()) connection.setRequestProperty("X-Client-Id", clientId)
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("Request failed (HTTP $code)")
            }
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            cancelHandle?.dispose()
            conn?.disconnect()
        }
    }

    private companion object {
        const val REQUEST_TIMEOUT_MS = 10_000
        const val HTTP_TOO_MANY_REQUESTS = 429
    }
}
