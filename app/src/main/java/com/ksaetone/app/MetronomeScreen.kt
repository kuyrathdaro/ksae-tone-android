package com.ksaetone.app

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ksaetone.app.audio.DEFAULT_BPM
import com.ksaetone.app.audio.MAX_BPM
import com.ksaetone.app.audio.MIN_BPM
import com.ksaetone.app.audio.TapTempo
import com.ksaetone.app.audio.TimeSignature
import com.ksaetone.app.audio.metronomeBeats
import com.ksaetone.app.ui.theme.KsaeToneTheme
import kotlin.math.roundToInt

/**
 * Plays a steady synthesized click with an accented beat 1, tempo controls, tap tempo, and time
 * signatures. Stops automatically when the app pauses or the user leaves the tool.
 */
@Composable
fun MetronomeScreen(
    bpm: Int,
    onBpmChange: (Int) -> Unit,
    timeSignature: TimeSignature,
    onTimeSignatureChange: (TimeSignature) -> Unit,
    onSound: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Not saved, so returning to the app never restarts clicks on its own.
    var isPlaying by remember { mutableStateOf(false) }
    var currentBeat by remember { mutableIntStateOf(-1) }
    val tapTempo = remember { TapTempo() }
    val latestBpm by rememberUpdatedState(bpm)
    val latestBeats by rememberUpdatedState(timeSignature.beats)
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) isPlaying = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) {
            currentBeat = -1
            return@LaunchedEffect
        }
        onSound()
        try {
            metronomeBeats(
                bpm = { latestBpm },
                beatsPerMeasure = { latestBeats },
            ).collect { beat -> currentBeat = beat }
        } finally {
            currentBeat = -1
        }
    }

    val rootModifier = if (isPlaying) modifier.keepScreenOn() else modifier
    MetronomeContent(
        bpm = bpm,
        timeSignature = timeSignature,
        isPlaying = isPlaying,
        currentBeat = currentBeat,
        onBpmChange = { onBpmChange(it.coerceIn(MIN_BPM, MAX_BPM)) },
        onTimeSignatureChange = onTimeSignatureChange,
        onTap = {
            tapTempo.tap(SystemClock.elapsedRealtime())?.let(onBpmChange)
        },
        onTogglePlay = { isPlaying = !isPlaying },
        onBack = onBack,
        modifier = rootModifier,
    )
}

@Composable
private fun MetronomeContent(
    bpm: Int,
    timeSignature: TimeSignature,
    isPlaying: Boolean,
    currentBeat: Int,
    onBpmChange: (Int) -> Unit,
    onTimeSignatureChange: (TimeSignature) -> Unit,
    onTap: () -> Unit,
    onTogglePlay: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bpmReadout = @Composable {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "$bpm",
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.metronome_bpm),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
    val bpmControls = @Composable {
        val slowerLabel = stringResource(R.string.metronome_slower)
        val fasterLabel = stringResource(R.string.metronome_faster)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(
                onClick = { onBpmChange(bpm - 1) },
                enabled = bpm > MIN_BPM,
            ) {
                Text(
                    "\u2212",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = slowerLabel },
                )
            }
            Slider(
                value = bpm.toFloat(),
                onValueChange = { onBpmChange(it.roundToInt()) },
                valueRange = MIN_BPM.toFloat()..MAX_BPM.toFloat(),
                modifier = Modifier.weight(1f),
            )
            FilledTonalIconButton(
                onClick = { onBpmChange(bpm + 1) },
                enabled = bpm < MAX_BPM,
            ) {
                Text(
                    "+",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = fasterLabel },
                )
            }
        }
    }
    val signatureRow = @Composable {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            for (choice in TimeSignature.entries) {
                SegmentedButton(
                    selected = choice == timeSignature,
                    onClick = { onTimeSignatureChange(choice) },
                    shape = SegmentedButtonDefaults.itemShape(
                        choice.ordinal,
                        TimeSignature.entries.size,
                    ),
                    modifier = Modifier.height(40.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    icon = {},
                    label = { Text(stringResource(choice.label), maxLines = 1) },
                )
            }
        }
    }
    val actionsRow = @Composable {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onTap) {
                Text(stringResource(R.string.metronome_tap))
            }
            Button(onClick = onTogglePlay) {
                Text(
                    stringResource(
                        if (isPlaying) R.string.metronome_stop else R.string.metronome_start
                    )
                )
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        PageHeader(stringResource(R.string.metronome), onBack = onBack)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth > maxHeight) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BeatRow(timeSignature.beats, currentBeat)
                        bpmReadout()
                    }
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        bpmControls()
                        signatureRow()
                        actionsRow()
                    }
                }
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BeatRow(timeSignature.beats, currentBeat)
                    bpmReadout()
                    bpmControls()
                    signatureRow()
                    actionsRow()
                }
            }
        }
    }
}

@Composable
private fun BeatRow(beats: Int, currentBeat: Int) {
    val colors = MaterialTheme.colorScheme
    val description = if (currentBeat in 0 until beats) {
        stringResource(R.string.metronome_beat, currentBeat + 1, beats)
    } else {
        null
    }
    Row(
        Modifier.semantics {
            if (description != null) contentDescription = description
        },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (beat in 0 until beats) {
            val isAccent = beat == 0
            val isActive = beat == currentBeat
            val dotSize = if (isAccent) 26.dp else 20.dp
            val dotModifier = if (isActive) {
                Modifier.size(dotSize).background(colors.primary, CircleShape)
            } else if (isAccent) {
                Modifier
                    .size(dotSize)
                    .background(colors.surfaceVariant, CircleShape)
                    .border(1.5.dp, colors.outline, CircleShape)
            } else {
                Modifier.size(dotSize).background(colors.surfaceVariant, CircleShape)
            }
            Box(
                Modifier
                    .size(38.dp)
                    .then(
                        if (isActive) {
                            Modifier.background(colors.primary.copy(alpha = 0.22f), CircleShape)
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(dotModifier)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun MetronomeScreenPreview() {
    KsaeToneTheme {
        Surface {
            MetronomeContent(
                bpm = DEFAULT_BPM,
                timeSignature = TimeSignature.FourFour,
                isPlaying = true,
                currentBeat = 0,
                onBpmChange = {},
                onTimeSignatureChange = {},
                onTap = {},
                onTogglePlay = {},
                onBack = {},
            )
        }
    }
}
