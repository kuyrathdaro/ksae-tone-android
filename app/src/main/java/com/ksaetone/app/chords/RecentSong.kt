package com.ksaetone.app.chords

import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/** Maximum number of recently opened songs kept with cached chords and practice settings. */
const val MAX_RECENT_SONGS = 12

private const val MIN_SAVED_SPEED = 0.5f
private const val MAX_SAVED_SPEED = 1.5f

/** Cached metadata, chord timeline, and practice settings for a previously opened song. */
data class RecentSong(
    val uri: String,
    val title: String,
    val seconds: Double,
    val chords: List<ChordSegment>,
    val isSample: Boolean,
    val capo: Int = 0,
    val speed: Float = 1f,
    val openedAtMillis: Long = 0L,
    val isOnline: Boolean = false,
    val keyLabel: String? = null,
    val bpm: Double? = null,
    val musicStartSeconds: Double? = null,
    val waveform: List<Float> = emptyList(),
) {
    /**
     * Reuses cached chords only when non-empty and compatible with the active detector/mode
     * (real online chords are always reused; older sample entries refresh when online or when a
     * trained ONNX model is bundled).
     */
    fun canReuseChords(
        detectorIsSample: Boolean,
        mode: AnalysisMode = AnalysisMode.Offline,
        onlineAvailable: Boolean = false,
    ): Boolean {
        if (chords.isEmpty()) return false
        if (isOnline) return true
        if (isSample) {
            return mode != AnalysisMode.Online && !onlineAvailable && detectorIsSample
        }
        return mode != AnalysisMode.Online && !detectorIsSample
    }
}

/** Places [song] at the front of the list, deduplicating by URI and capping at [maxItems]. */
fun List<RecentSong>.upsertRecent(
    song: RecentSong,
    maxItems: Int = MAX_RECENT_SONGS,
): List<RecentSong> = (listOf(song) + filterNot { it.uri == song.uri }).take(maxItems.coerceAtLeast(0))

/** Updates saved capo and playback speed for [uri] without changing list order. */
fun List<RecentSong>.updatePractice(uri: String, capo: Int, speed: Float): List<RecentSong> {
    val safeCapo = capo.coerceIn(0, MAX_CAPO)
    val safeSpeed = speed.coerceIn(MIN_SAVED_SPEED, MAX_SAVED_SPEED)
    return map { if (it.uri == uri) it.copy(capo = safeCapo, speed = safeSpeed) else it }
}

/** Removes the entry matching [uri] (called only after explicit user action). */
fun List<RecentSong>.removeRecent(uri: String): List<RecentSong> = filterNot { it.uri == uri }

/** Serializes [songs] as compact JSON for `SharedPreferences`. */
fun encodeRecentSongs(songs: List<RecentSong>): String {
    val root = JSONArray()
    for (song in songs) {
        val chordsArray = JSONArray()
        for (segment in song.chords) {
            val tuple = JSONArray()
                .put(segment.startSeconds)
                .put(segment.endSeconds)
                .put(segment.chord)
            if (segment.richChord != segment.chord) tuple.put(segment.richChord)
            chordsArray.put(tuple)
        }
        val item = JSONObject()
            .put("uri", song.uri)
            .put("title", song.title)
            .put("seconds", song.seconds)
            .put("isSample", song.isSample)
            .put("isOnline", song.isOnline)
            .put("capo", song.capo.coerceIn(0, MAX_CAPO))
            .put("speed", song.speed.coerceIn(MIN_SAVED_SPEED, MAX_SAVED_SPEED).toDouble())
            .put("openedAtMillis", song.openedAtMillis)
            .put("chords", chordsArray)
        song.keyLabel?.takeIf { it.isNotBlank() }?.let { item.put("keyLabel", it) }
        song.bpm?.takeIf { it.isFinite() && it > 0.0 }?.let { item.put("bpm", it) }
        song.musicStartSeconds?.takeIf { it.isFinite() && it >= 0.0 }?.let {
            item.put("musicStartSeconds", it)
        }
        if (song.waveform.isNotEmpty()) {
            val waveArray = JSONArray()
            for (value in song.waveform.take(MAX_WAVEFORM_BINS)) {
                val clamped = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
                waveArray.put((clamped * 1000f).roundToInt() / 1000.0)
            }
            item.put("waveform", waveArray)
        }
        root.put(item)
    }
    return root.toString()
}

/** Parses JSON written by [encodeRecentSongs], skipping malformed entries safely. */
fun decodeRecentSongs(json: String): List<RecentSong> {
    if (json.isBlank()) return emptyList()
    val array = try {
        JSONArray(json)
    } catch (_: Exception) {
        return emptyList()
    }
    val result = mutableListOf<RecentSong>()
    for (i in 0 until array.length()) {
        val item = try {
            val obj = array.getJSONObject(i)
            val uri = obj.getString("uri")
            val title = obj.getString("title")
            val seconds = obj.getDouble("seconds")
            if (uri.isBlank() || title.isBlank() || !seconds.isFinite() || seconds < 0.0) {
                continue
            }
            val isSample = obj.optBoolean("isSample", true)
            val isOnline = obj.optBoolean("isOnline", false)
            val capo = obj.optInt("capo", 0).coerceIn(0, MAX_CAPO)
            val speedRaw = obj.optDouble("speed", 1.0)
            val speed = if (speedRaw.isFinite()) {
                speedRaw.toFloat().coerceIn(MIN_SAVED_SPEED, MAX_SAVED_SPEED)
            } else {
                1f
            }
            val openedAtMillis = obj.optLong("openedAtMillis", 0L).coerceAtLeast(0L)
            val chords = decodeSegments(obj.optJSONArray("chords"))
            val keyLabel = if (obj.isNull("keyLabel")) {
                null
            } else {
                obj.optString("keyLabel", "").takeIf { it.isNotBlank() }
            }
            val bpm = if (obj.isNull("bpm")) {
                null
            } else {
                obj.optDouble("bpm", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
            }
            val musicStartSeconds = if (obj.isNull("musicStartSeconds")) {
                null
            } else {
                obj.optDouble("musicStartSeconds", Double.NaN).takeIf { it.isFinite() && it >= 0.0 }
            }
            val waveform = decodeWaveform(obj.optJSONArray("waveform"))
            RecentSong(
                uri = uri,
                title = title,
                seconds = seconds,
                chords = chords,
                isSample = isSample,
                capo = capo,
                speed = speed,
                openedAtMillis = openedAtMillis,
                isOnline = isOnline,
                keyLabel = keyLabel,
                bpm = bpm,
                musicStartSeconds = musicStartSeconds,
                waveform = waveform,
            )
        } catch (_: Exception) {
            null
        }
        if (item != null) result += item
    }
    return result
}

private fun decodeWaveform(array: JSONArray?): List<Float> {
    if (array == null) return emptyList()
    val count = minOf(array.length(), MAX_WAVEFORM_BINS)
    val result = ArrayList<Float>(count)
    for (i in 0 until count) {
        val raw = array.optDouble(i, Double.NaN)
        if (raw.isFinite()) result += raw.toFloat().coerceIn(0f, 1f)
    }
    return result
}

private fun decodeSegments(array: JSONArray?): List<ChordSegment> {
    if (array == null) return emptyList()
    val segments = ArrayList<ChordSegment>(array.length())
    for (i in 0 until array.length()) {
        val tuple = array.optJSONArray(i) ?: continue
        if (tuple.length() < 3) continue
        val start = tuple.optDouble(0, Double.NaN)
        val end = tuple.optDouble(1, Double.NaN)
        val chord = tuple.optString(2, "")
        if (!start.isFinite() || !end.isFinite() || start < 0.0 || end < start || chord.isEmpty()) {
            continue
        }
        val richChord = if (tuple.length() >= 4 && !tuple.isNull(3)) {
            tuple.optString(3, "").ifEmpty { chord }
        } else {
            chord
        }
        segments += ChordSegment(start, end, chord, richChord)
    }
    return segments
}
