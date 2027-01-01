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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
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
import com.plengchords.app.tuner.HEADSTOCK_TOP
import com.plengchords.app.tuner.Headstock
import com.plengchords.app.tuner.PitchDetector
import com.plengchords.app.tuner.PitchDisplay
import com.plengchords.app.tuner.STANDARD_A4
import com.plengchords.app.tuner.TRAIL_LENGTH
import com.plengchords.app.tuner.Tuner
import com.plengchords.app.tuner.TunerReading
import com.plengchords.app.tuner.centsBetween
import com.plengchords.app.tuner.headstockUnit
import com.plengchords.app.ui.theme.TunerTheme
import java.io.IOException
import kotlin.math.abs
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
                            val newest = reading?.let { trailPoint(it, pitch) }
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

/** The pitch before it is steadied, so that the trail trembles with the string. */
private fun trailPoint(reading: TunerReading, pitch: Double?): Float {
    val heard = pitch?.let { centsBetween(reading.target, it) }
    // A stray pitch would draw a spike.
    return (heard?.takeIf { abs(it - reading.cents) < 20 } ?: reading.cents).toFloat()
}

private const val A4_SETTING = "a4"

/** Covers the tunings in common use, such as 432 and 442 Hz. */
private val A4_RANGE = 430..450

/** Shorter screens scroll, so that the pegs stay large enough to tap. */
private val SHORT_SCREEN = 540.dp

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
    val headstock = @Composable { headstockModifier: Modifier ->
        Headstock(type, reading, locked, tuned, onPegClick, headstockModifier)
    }
    val display = @Composable { height: Dp, displayModifier: Modifier ->
        PitchDisplay(
            reading,
            trail,
            target = reading?.string ?: locked,
            hint = if (locked == null) stringResource(R.string.tuner_auto_hint) else null,
            height,
            displayModifier,
        )
    }
    val header = @Composable {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TypeChoice(type, onTypeChange, Modifier.weight(1f))
            AutoSwitch(locked == null, onAutoChange)
        }
    }
    val heard = reading?.frequency
    val target = reading?.target ?: locked?.frequency(a4)

    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) {
            Row {
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                ) {
                    header()
                    display(150.dp, Modifier.fillMaxWidth().height(150.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Frequency(heard, target)
                        ReferencePitch(a4, onA4Change)
                    }
                }
                headstock(Modifier.weight(1f).fillMaxHeight().padding(top = 8.dp))
            }
        } else {
            val isShort = maxHeight < SHORT_SCREEN
            Column(if (isShort) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
                header()
                // The neck runs out of the screen, which leaves room for the numbers beside it.
                BoxWithConstraints(
                    (if (isShort) Modifier.height(460.dp) else Modifier.weight(1f)).fillMaxWidth()
                ) {
                    val top = if (isShort) 110.dp else 140.dp
                    val unit = headstockUnit(maxWidth, maxHeight - top)
                    headstock(Modifier.fillMaxSize().padding(top = top))
                    display(top + unit * HEADSTOCK_TOP, Modifier.fillMaxSize())
                    Frequency(heard, target, Modifier.align(Alignment.BottomStart).padding(16.dp))
                    ReferencePitch(a4, onA4Change, Modifier.align(Alignment.BottomEnd))
                }
            }
        }
    }
}

/** The [heard] pitch above the [target], both in Hz. */
@Composable
private fun Frequency(heard: Double?, target: Double?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            heard?.let { stringResource(R.string.tuner_heard, it) }.orEmpty(),
            style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr),
        )
        Text(
            target?.let { stringResource(R.string.tuner_target, it) }.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AutoSwitch(isAuto: Boolean, onAutoChange: (Boolean) -> Unit) {
    Row(
        Modifier.toggleable(isAuto, role = Role.Switch, onValueChange = onAutoChange),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.tuner_auto))
        Switch(checked = isAuto, onCheckedChange = null)
    }
}

@Composable
private fun ReferencePitch(a4: Int, onA4Change: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.tuner_reference, a4),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row {
            PitchStep("\u2212", R.string.tuner_reference_lower, a4 - 1, onA4Change)
            PitchStep("+", R.string.tuner_reference_raise, a4 + 1, onA4Change)
        }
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
private fun TypeChoice(
    type: GuitarType,
    onTypeChange: (GuitarType) -> Unit,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(modifier) {
        GuitarType.entries.forEachIndexed { index, choice ->
            SegmentedButton(
                selected = choice == type,
                onClick = { onTypeChange(choice) },
                shape = SegmentedButtonDefaults.itemShape(index, GuitarType.entries.size),
            ) {
                Text(stringResource(choice.label), maxLines = 1, softWrap = false)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TunerAcousticPreview() {
    TunerTheme {
        Surface {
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
}

@Preview(showBackground = true)
@Composable
private fun TunerElectricPreview() {
    TunerTheme {
        Surface {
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
}
