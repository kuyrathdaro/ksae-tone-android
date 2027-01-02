package com.ksaetone.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import com.ksaetone.app.chords.AnalysisMode
import com.ksaetone.app.chords.ChordLevel
import com.ksaetone.app.chords.Spelling
import com.ksaetone.app.tuner.GuitarType
import com.ksaetone.app.tuner.STANDARD_A4
import com.ksaetone.app.tuner.Tuning
import java.util.UUID

/** What the user has set about their guitar, kept until they change it. All tabs share it. */
class GuitarSettings(private val saved: SharedPreferences) {
    private var typeState by mutableStateOf(
        GuitarType.entries.find { it.name == saved.getString(TYPE, null) } ?: GuitarType.Acoustic
    )
    private var tuningState by mutableStateOf(
        Tuning.entries.find { it.name == saved.getString(TUNING, null) } ?: Tuning.Standard
    )
    private var a4State by mutableIntStateOf(saved.getInt(A4, STANDARD_A4))
    private var chordLevelState by mutableStateOf(
        ChordLevel.entries.find { it.name == saved.getString(CHORD_LEVEL, null) }
            ?: ChordLevel.Beginner
    )
    private var spellingState by mutableStateOf(
        Spelling.entries.find { it.name == saved.getString(SPELLING, null) } ?: Spelling.Sharps
    )
    private var chimeState by mutableStateOf(saved.getBoolean(CHIME, true))
    private var analysisModeState by mutableStateOf(
        AnalysisMode.fromSavedName(saved.getString(ANALYSIS_MODE, null))
    )
    private var customApiUrlState by mutableStateOf(
        saved.getString(CUSTOM_API_URL, "").orEmpty()
    )

    /** Stable random client ID for API daily quota tracking. */
    val clientId: String = saved.getString(CLIENT_ID, null)?.takeIf { it.isNotBlank() }
        ?: UUID.randomUUID().toString().also { id -> saved.edit { putString(CLIENT_ID, id) } }

    /** Which headstock the tuner shows. */
    var type: GuitarType
        get() = typeState
        set(value) {
            typeState = value
            saved.edit { putString(TYPE, value.name) }
        }

    /** The notes of the strings. */
    var tuning: Tuning
        get() = tuningState
        set(value) {
            tuningState = value
            saved.edit { putString(TUNING, value.name) }
        }

    /** The pitch, in Hz, of the A above middle C. */
    var a4: Int
        get() = a4State
        set(value) {
            a4State = value
            saved.edit { putInt(A4, value) }
        }

    /** Which chords the tools offer. */
    var chordLevel: ChordLevel
        get() = chordLevelState
        set(value) {
            chordLevelState = value
            saved.edit { putString(CHORD_LEVEL, value.name) }
        }

    /** How the tools write notes that have two names. */
    var spelling: Spelling
        get() = spellingState
        set(value) {
            spellingState = value
            saved.edit { putString(SPELLING, value.name) }
        }

    /** Whether the tuner plays a sound when a string is in tune. */
    var hasChime: Boolean
        get() = chimeState
        set(value) {
            chimeState = value
            saved.edit { putBoolean(CHIME, value) }
        }

    /** How songs are analyzed (Auto, Offline, or Online). */
    var analysisMode: AnalysisMode
        get() = analysisModeState
        set(value) {
            analysisModeState = value
            saved.edit { putString(ANALYSIS_MODE, value.name) }
        }

    /** Optional server URL override (read only in `debug` builds). */
    var customApiUrl: String
        get() = customApiUrlState
        set(value) {
            val trimmed = value.trim()
            customApiUrlState = trimmed
            saved.edit { putString(CUSTOM_API_URL, trimmed) }
        }

    private companion object {
        const val TYPE = "guitar"
        const val TUNING = "tuning"
        const val A4 = "a4"
        const val CHORD_LEVEL = "chord_level"
        const val SPELLING = "spelling"
        const val CHIME = "chime"
        const val ANALYSIS_MODE = "analysis_mode"
        const val CUSTOM_API_URL = "custom_api_url"
        const val CLIENT_ID = "client_id"
    }
}

@Composable
fun rememberGuitarSettings(): GuitarSettings {
    val context = LocalContext.current
    return remember { GuitarSettings(context.getSharedPreferences("tuner", Context.MODE_PRIVATE)) }
}
