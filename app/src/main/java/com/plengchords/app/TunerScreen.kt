package com.plengchords.app

import android.Manifest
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.plengchords.app.audio.MICROPHONE_SAMPLE_RATE
import com.plengchords.app.audio.microphoneFrames
import com.plengchords.app.tuner.GuitarString
import com.plengchords.app.tuner.GuitarType
import com.plengchords.app.tuner.Headstock
import com.plengchords.app.tuner.PitchDetector
import com.plengchords.app.tuner.Tuner
import com.plengchords.app.tuner.TunerReading
import com.plengchords.app.tuner.TuningGauge
import com.plengchords.app.ui.theme.PlengChordsTheme
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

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
    var reading by remember { mutableStateOf<TunerReading?>(null) }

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
                try {
                    listen { pitch -> reading = tuner.add(pitch) }
                } catch (e: IOException) {
                    Log.w("TunerScreen", "Could not listen", e)
                    failed = true
                } finally {
                    reading = null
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
            locked = locked,
            type = type,
            onPegClick = { string ->
                locked = if (locked == string) null else string
                tuner.lockedString = locked
                reading = null
            },
            onTypeChange = { type = it },
            // Tuning takes both hands, so the screen should not go dark.
            modifier = modifier.keepScreenOn(),
        )
    }
}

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
    locked: GuitarString?,
    type: GuitarType,
    onPegClick: (GuitarString) -> Unit,
    onTypeChange: (GuitarType) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize().padding(16.dp)) {
        val height = maxHeight
        if (maxWidth > height) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Reading(reading, Modifier.widthIn(max = 220.dp))
                    TypeChoice(type, onTypeChange)
                    Hint(locked)
                }
                Headstock(type, reading, locked, onPegClick, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Leaves most of a small screen to the headstock, whose pegs have to be easy to tap.
                Reading(reading, Modifier.widthIn(max = minOf(280.dp, height * 0.4f)))
                Headstock(
                    type,
                    reading,
                    locked,
                    onPegClick,
                    Modifier.weight(1f).fillMaxWidth(),
                )
                Hint(locked)
                TypeChoice(type, onTypeChange)
            }
        }
    }
}

@Composable
private fun Reading(reading: TunerReading?, gaugeModifier: Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        TuningGauge(reading, gaugeModifier)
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
            reading?.let { stringResource(R.string.tuner_cents, it.cents.roundToInt()) }.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun Hint(locked: GuitarString?) {
    Text(
        if (locked == null) {
            stringResource(R.string.tuner_hint)
        } else {
            stringResource(R.string.tuner_locked, locked.number, locked.letter)
        },
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        minLines = 2,
    )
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
            reading = TunerReading(GuitarString.A, -18.0),
            locked = GuitarString.A,
            type = GuitarType.Acoustic,
            onPegClick = {},
            onTypeChange = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun TunerElectricPreview() {
    PlengChordsTheme {
        TunerContent(
            reading = TunerReading(GuitarString.G, 1.0),
            locked = null,
            type = GuitarType.Electric,
            onPegClick = {},
            onTypeChange = {},
        )
    }
}
