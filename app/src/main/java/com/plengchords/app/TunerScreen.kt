package com.plengchords.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresPermission
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.plengchords.app.audio.MICROPHONE_SAMPLE_RATE
import com.plengchords.app.audio.microphoneFrames
import com.plengchords.app.audio.playChime
import com.plengchords.app.audio.playReferenceTone
import com.plengchords.app.tuner.GuitarString
import com.plengchords.app.tuner.GuitarType
import com.plengchords.app.tuner.Headstock
import com.plengchords.app.tuner.PitchDetector
import com.plengchords.app.tuner.PitchDisplay
import com.plengchords.app.tuner.STANDARD_A4
import com.plengchords.app.tuner.TRAIL_LENGTH
import com.plengchords.app.tuner.Tuner
import com.plengchords.app.tuner.TunerReading
import com.plengchords.app.ui.theme.PlengChordsTheme
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private enum class MicrophoneAccess { Unknown, Granted, Needed, Blocked }

/**
 * Asks for the microphone, then listens and shows how far the played string is from its note.
 *
 * [canAskAgain] tells, after a refusal, whether Android would show its question once more.
 */
@Composable
fun TunerScreen(canAskAgain: () -> Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var access by remember { mutableStateOf(MicrophoneAccess.Unknown) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        access = when {
            granted -> MicrophoneAccess.Granted
            // Android no longer shows its question once the user has refused for good.
            canAskAgain() -> MicrophoneAccess.Needed
            else -> MicrophoneAccess.Blocked
        }
    }

    val tuner = remember { Tuner() }
    var locked by rememberSaveable { mutableStateOf<GuitarString?>(null) }
    var type by rememberSaveable { mutableStateOf(GuitarType.Acoustic) }
    var tuned by rememberSaveable { mutableStateOf(emptySet<GuitarString>()) }
    var reading by remember { mutableStateOf<TunerReading?>(null) }
    var trail by remember { mutableStateOf(emptyList<Float?>()) }

    val settings = remember { context.getSharedPreferences("tuner", Context.MODE_PRIVATE) }
    var a4 by remember { mutableIntStateOf(settings.getInt(A4_SETTING, STANDARD_A4)) }
    val scope = rememberCoroutineScope()
    var sound by remember { mutableStateOf<Job?>(null) }
    fun choose(string: GuitarString?) {
        locked = string
        tuner.lockedString = string
        reading = null
        trail = emptyList()
        sound?.cancel()
    }

    LaunchedEffect(lifecycle, attempt) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Checked on every return, because the user may come back from the settings.
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                access = MicrophoneAccess.Granted
                failed = false
                tuner.lockedString = locked
                tuner.a4 = a4
                tuner.tuned = tuned
                try {
                    listen { pitch ->
                        // The microphone also hears the app's own sounds.
                        if (sound?.isActive != true) {
                            reading = tuner.add(pitch)
                            val newest = reading?.cents?.toFloat()
                            // Once the old trail has run out there is nothing left to move.
                            if (newest != null || trail.any { it != null }) {
                                trail = (listOf(newest) + trail).take(TRAIL_LENGTH)
                            }
                            if ((tuner.tuned - tuned).isNotEmpty()) {
                                sound = scope.launch { playChime() }
                            }
                            tuned = tuner.tuned
                        }
                    }
                } catch (e: IOException) {
                    Log.w("TunerScreen", "Could not listen", e)
                    failed = true
                } finally {
                    reading = null
                    trail = emptyList()
                }
            } else if (access != MicrophoneAccess.Blocked) {
                access = MicrophoneAccess.Needed
            }
        }
    }

    when {
        access == MicrophoneAccess.Unknown -> Unit

        access == MicrophoneAccess.Needed -> Notice(
            text = R.string.tuner_needs_microphone,
            button = R.string.tuner_allow_microphone,
            onClick = { permission.launch(Manifest.permission.RECORD_AUDIO) },
            modifier = modifier,
        )

        access == MicrophoneAccess.Blocked -> Notice(
            text = R.string.tuner_microphone_blocked,
            button = R.string.tuner_open_settings,
            onClick = {
                val app = Uri.fromParts("package", context.packageName, null)
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
            },
            modifier = modifier,
        )

        failed -> Notice(
            text = R.string.tuner_microphone_failed,
            button = R.string.tuner_try_again,
            onClick = { attempt++ },
            modifier = modifier,
        )

        else -> TunerContent(
            reading = reading,
            trail = trail,
            locked = locked,
            tuned = tuned,
            type = type,
            a4 = a4,
            onPegClick = { string ->
                choose(string)
                sound = scope.launch { playReferenceTone(string.frequency(a4)) }
            },
            onAutoChange = { auto ->
                choose(if (auto) null else reading?.string ?: GuitarString.LowE)
            },
            onA4Change = {
                a4 = it
                tuner.a4 = it
                tuned = emptySet()
                reading = null
                trail = emptyList()
                settings.edit { putInt(A4_SETTING, it) }
            },
            onTypeChange = {
                // Another headstock means another guitar.
                if (it != type) {
                    tuned = emptySet()
                    tuner.tuned = tuned
                }
                type = it
            },
            // Tuning takes both hands, so the screen should not go dark.
            modifier = modifier.keepScreenOn(),
        )
    }
}

private const val A4_SETTING = "a4"

/** Covers the tunings in common use, such as 432 and 442 Hz. */
private val A4_RANGE = 430..450

/** Shorter screens scroll, so that the pegs stay large enough to tap. */
private val SHORT_SCREEN = 560.dp

/** Calls [onPitch] about twenty times a second until cancelled. */
@RequiresPermission(Manifest.permission.RECORD_AUDIO)
private suspend fun listen(onPitch: (Double?) -> Unit) {
    val detector = PitchDetector(MICROPHONE_SAMPLE_RATE)
    microphoneFrames(detector.frameSize, hop = MICROPHONE_SAMPLE_RATE / 20)
        .map { detector.detect(it) }
        .flowOn(Dispatchers.IO)
        .conflate()
        .collect { onPitch(it) }
}

@Composable
private fun Notice(
    @StringRes text: Int,
    @StringRes button: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(text),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onClick) { Text(stringResource(button)) }
    }
}

@Composable
fun TunerContent(
    reading: TunerReading?,
    trail: List<Float?>,
    locked: GuitarString?,
    tuned: Set<GuitarString>,
    type: GuitarType,
    a4: Int,
    onPegClick: (GuitarString) -> Unit,
    onAutoChange: (Boolean) -> Unit,
    onA4Change: (Int) -> Unit,
    onTypeChange: (GuitarType) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize().padding(16.dp)) {
        val height = maxHeight
        val target = reading?.target ?: locked?.frequency(a4)
        if (maxWidth > height) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Reading(reading, trail, target, Modifier.height(110.dp))
                    Hint(locked)
                    ModeAndPitch(locked == null, a4, onAutoChange, onA4Change)
                    TypeChoice(type, onTypeChange)
                }
                Headstock(
                    type,
                    reading,
                    locked,
                    tuned,
                    onPegClick,
                    Modifier.weight(1f).fillMaxHeight(),
                )
            }
        } else {
            val isShort = height < SHORT_SCREEN
            Column(
                if (isShort) Modifier.verticalScroll(rememberScrollState()) else Modifier,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Reading(reading, trail, target, Modifier.height(if (isShort) 110.dp else 150.dp))
                Headstock(
                    type,
                    reading,
                    locked,
                    tuned,
                    onPegClick,
                    (if (isShort) Modifier.height(280.dp) else Modifier.weight(1f)).fillMaxWidth(),
                )
                Hint(locked)
                ModeAndPitch(locked == null, a4, onAutoChange, onA4Change)
                TypeChoice(type, onTypeChange)
            }
        }
    }
}

@Composable
private fun Reading(
    reading: TunerReading?,
    trail: List<Float?>,
    target: Double?,
    displayModifier: Modifier,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PitchDisplay(reading, trail, displayModifier.widthIn(max = 480.dp).fillMaxWidth())
        Text(
            stringResource(
                when {
                    reading == null -> R.string.tuner_play_a_string
                    reading.isInTune -> R.string.tuner_in_tune
                    reading.cents < 0 -> R.string.tuner_too_low
                    else -> R.string.tuner_too_high
                }
            ),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        // Kept while empty, so that the headstock does not jump.
        Text(
            when {
                reading != null ->
                    stringResource(R.string.tuner_heard, reading.frequency, reading.target)

                target != null -> stringResource(R.string.tuner_target, target)
                else -> ""
            },
            style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr),
        )
    }
}

@Composable
private fun Hint(locked: GuitarString?) {
    Text(
        if (locked == null) {
            stringResource(R.string.tuner_auto_hint)
        } else {
            stringResource(R.string.tuner_manual_hint, locked.number, locked.letter)
        },
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun ModeAndPitch(
    isAuto: Boolean,
    a4: Int,
    onAutoChange: (Boolean) -> Unit,
    onA4Change: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.toggleable(isAuto, role = Role.Switch, onValueChange = onAutoChange),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.tuner_auto))
            Switch(checked = isAuto, onCheckedChange = null)
        }
        Spacer(Modifier.width(16.dp))
        PitchStep("\u2212", R.string.tuner_reference_lower, a4 - 1, onA4Change)
        Text(stringResource(R.string.tuner_reference, a4))
        PitchStep("+", R.string.tuner_reference_raise, a4 + 1, onA4Change)
    }
}

@Composable
private fun PitchStep(
    sign: String,
    @StringRes label: Int,
    newA4: Int,
    onA4Change: (Int) -> Unit,
) {
    val description = stringResource(label)
    IconButton(onClick = { onA4Change(newA4) }, enabled = newA4 in A4_RANGE) {
        Text(
            sign,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        )
    }
}

@Composable
private fun TypeChoice(type: GuitarType, onTypeChange: (GuitarType) -> Unit) {
    SingleChoiceSegmentedButtonRow {
        GuitarType.entries.forEachIndexed { index, choice ->
            SegmentedButton(
                selected = choice == type,
                onClick = { onTypeChange(choice) },
                shape = SegmentedButtonDefaults.itemShape(index, GuitarType.entries.size),
            ) {
                Text(stringResource(choice.label))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TunerAcousticPreview() {
    PlengChordsTheme {
        TunerContent(
            reading = TunerReading(GuitarString.A, 108.9, 110.0),
            trail = List(TRAIL_LENGTH) { -18f - it / 3f },
            locked = GuitarString.A,
            tuned = setOf(GuitarString.LowE),
            type = GuitarType.Acoustic,
            a4 = STANDARD_A4,
            onPegClick = {},
            onAutoChange = {},
            onA4Change = {},
            onTypeChange = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun TunerElectricPreview() {
    PlengChordsTheme {
        TunerContent(
            reading = TunerReading(GuitarString.G, 196.1, 196.0),
            trail = emptyList(),
            locked = null,
            tuned = setOf(GuitarString.G),
            type = GuitarType.Electric,
            a4 = STANDARD_A4,
            onPegClick = {},
            onAutoChange = {},
            onA4Change = {},
            onTypeChange = {},
        )
    }
}
