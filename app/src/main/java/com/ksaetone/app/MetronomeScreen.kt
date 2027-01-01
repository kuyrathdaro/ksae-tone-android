package com.ksaetone.app

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ksaetone.app.audio.DEFAULT_BPM
import com.ksaetone.app.audio.DIAL_MARKS
import com.ksaetone.app.audio.DIAL_START_DEG
import com.ksaetone.app.audio.DIAL_SWEEP_DEG
import com.ksaetone.app.audio.MAX_BPM
import com.ksaetone.app.audio.MIN_BPM
import com.ksaetone.app.audio.TapTempo
import com.ksaetone.app.audio.TimeSignature
import com.ksaetone.app.audio.bpmToDialAngle
import com.ksaetone.app.audio.dialOffsetToBpm
import com.ksaetone.app.audio.metronomeBeats
import com.ksaetone.app.ui.theme.KsaeToneTheme
import kotlin.math.cos
import kotlin.math.sin

private const val DIAL_TICK_COUNT = 120

/**
 * Plays a steady synthesized click with an accented beat 1 using a circular tempo dial, tap tempo,
 * beat dots, and a time-signature selector. Stops automatically on pause or leaving the tool.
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
    var showSignatureDialog by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        MetronomeHeader(onBack = onBack)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth > maxHeight) {
                val dialSize = minOf(maxHeight - 16.dp, 252.dp).coerceAtLeast(200.dp)
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TempoDial(
                        bpm = bpm,
                        isPlaying = isPlaying,
                        dialSize = dialSize,
                        onBpmChange = onBpmChange,
                        onTogglePlay = onTogglePlay,
                        onTap = onTap,
                    )
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BpmStepper(bpm = bpm, onBpmChange = onBpmChange)
                        BeatRow(beats = timeSignature.beats, currentBeat = currentBeat)
                        TimeSignaturePill(
                            timeSignature = timeSignature,
                            onClick = { showSignatureDialog = true },
                        )
                    }
                }
            } else {
                val isShort = maxHeight < 520.dp
                val dialSize = minOf(maxWidth - 24.dp, maxHeight - 250.dp, 296.dp)
                    .coerceAtLeast(210.dp)
                val dialAndBeats = @Composable {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        TempoDial(
                            bpm = bpm,
                            isPlaying = isPlaying,
                            dialSize = dialSize,
                            onBpmChange = onBpmChange,
                            onTogglePlay = onTogglePlay,
                            onTap = onTap,
                        )
                        BeatRow(beats = timeSignature.beats, currentBeat = currentBeat)
                    }
                }
                if (isShort) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BpmStepper(bpm = bpm, onBpmChange = onBpmChange)
                        dialAndBeats()
                        TimeSignaturePill(
                            timeSignature = timeSignature,
                            onClick = { showSignatureDialog = true },
                        )
                        Spacer(Modifier.size(8.dp))
                    }
                } else {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BpmStepper(bpm = bpm, onBpmChange = onBpmChange)
                        Spacer(Modifier.weight(1f))
                        dialAndBeats()
                        Spacer(Modifier.weight(1f))
                        TimeSignaturePill(
                            timeSignature = timeSignature,
                            onClick = { showSignatureDialog = true },
                        )
                        Spacer(Modifier.size(16.dp))
                    }
                }
            }
        }
    }

    if (showSignatureDialog) {
        TimeSignatureDialog(
            selected = timeSignature,
            onSelect = { choice ->
                onTimeSignatureChange(choice)
                showSignatureDialog = false
            },
            onDismiss = { showSignatureDialog = false },
        )
    }
}

@Composable
private fun MetronomeHeader(onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onBack) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
        }
        Text(
            stringResource(R.string.metronome),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(48.dp))
    }
}

@Composable
private fun BpmStepper(bpm: Int, onBpmChange: (Int) -> Unit) {
    val slowerLabel = stringResource(R.string.metronome_slower)
    val fasterLabel = stringResource(R.string.metronome_faster)
    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleStepButton(
            symbol = "\u2212",
            contentDescription = slowerLabel,
            enabled = bpm > MIN_BPM,
            onClick = { onBpmChange(bpm - 1) },
        )
        Column(
            Modifier.widthIn(min = 128.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "$bpm",
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(R.string.metronome_beats_per_min),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        CircleStepButton(
            symbol = "+",
            contentDescription = fasterLabel,
            enabled = bpm < MAX_BPM,
            onClick = { onBpmChange(bpm + 1) },
        )
    }
}

@Composable
private fun CircleStepButton(
    symbol: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.35f)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.5.dp, tint),
        modifier = Modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                symbol,
                color = tint,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.clearAndSetSemantics {
                    this.contentDescription = contentDescription
                },
            )
        }
    }
}

@Composable
private fun TempoDial(
    bpm: Int,
    isPlaying: Boolean,
    dialSize: Dp,
    onBpmChange: (Int) -> Unit,
    onTogglePlay: () -> Unit,
    onTap: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val latestOnBpmChange by rememberUpdatedState(onBpmChange)
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val labelLayouts = remember(measurer, labelStyle) {
        DIAL_MARKS.map { mark -> mark to measurer.measure("$mark", labelStyle) }
    }
    val currentAngle = bpmToDialAngle(bpm)
    val activeTickColor = colors.onSurfaceVariant.copy(alpha = 0.7f)
    val inactiveTickColor = colors.onSurfaceVariant.copy(alpha = 0.3f)

    Box(Modifier.size(dialSize), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx0 = down.position.x - cx
                        val dy0 = down.position.y - cy
                        val minRadius = size.width * 0.27f
                        if (dx0 * dx0 + dy0 * dy0 < minRadius * minRadius) {
                            return@awaitEachGesture
                        }
                        down.consume()
                        latestOnBpmChange(dialOffsetToBpm(dx0, dy0))
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            latestOnBpmChange(
                                dialOffsetToBpm(change.position.x - cx, change.position.y - cy)
                            )
                        }
                    }
                }
        ) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val rInner = radius * 0.80f
            val rOuter = radius * 0.96f
            val rLabel = radius * 0.67f
            val tickWidth = 1.6.dp.toPx()

            for (i in 0..DIAL_TICK_COUNT) {
                val deg = DIAL_START_DEG + DIAL_SWEEP_DEG * i / DIAL_TICK_COUNT
                val rad = Math.toRadians(deg.toDouble())
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                drawLine(
                    color = if (deg <= currentAngle) activeTickColor else inactiveTickColor,
                    start = Offset(center.x + rInner * cosA, center.y + rInner * sinA),
                    end = Offset(center.x + rOuter * cosA, center.y + rOuter * sinA),
                    strokeWidth = tickWidth,
                    cap = StrokeCap.Round,
                )
            }

            for ((mark, layout) in labelLayouts) {
                val rad = Math.toRadians(bpmToDialAngle(mark).toDouble())
                val lx = center.x + rLabel * cos(rad).toFloat() - layout.size.width / 2f
                val ly = center.y + rLabel * sin(rad).toFloat() - layout.size.height / 2f
                drawText(layout, topLeft = Offset(lx, ly))
            }

            val rThumb = (rInner + rOuter) / 2f
            val thumbRad = Math.toRadians(currentAngle.toDouble())
            val thumbCenter = Offset(
                center.x + rThumb * cos(thumbRad).toFloat(),
                center.y + rThumb * sin(thumbRad).toFloat(),
            )
            val thumbRadius = radius * 0.115f
            drawCircle(color = colors.background, radius = thumbRadius, center = thumbCenter)
            drawCircle(
                color = colors.primary,
                radius = thumbRadius,
                center = thumbCenter,
                style = Stroke(width = 2.5.dp.toPx()),
            )
        }

        Column(
            Modifier.size(dialSize * 0.48f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .clickable(role = Role.Button, onClick = onTogglePlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (isPlaying) R.drawable.ic_stop else R.drawable.ic_play),
                    contentDescription = stringResource(
                        if (isPlaying) R.string.metronome_stop else R.string.metronome_start
                    ),
                    modifier = Modifier.size(34.dp),
                    tint = colors.primary,
                )
            }
            HorizontalDivider(color = colors.outlineVariant)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                    .clickable(role = Role.Button, onClick = onTap),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_tap_tempo),
                    contentDescription = stringResource(R.string.metronome_tap),
                    modifier = Modifier.size(30.dp),
                    tint = colors.primary,
                )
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
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (beat in 0 until beats) {
            val isAccent = beat == 0
            val isActive = beat == currentBeat
            val dotSize = if (isAccent) 18.dp else 14.dp
            val dotColor = if (isActive) {
                colors.primary
            } else {
                colors.onSurfaceVariant.copy(alpha = 0.55f)
            }
            Box(
                Modifier
                    .size(30.dp)
                    .then(
                        if (isActive) {
                            Modifier.background(colors.primary.copy(alpha = 0.24f), CircleShape)
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(dotSize).background(dotColor, CircleShape))
            }
        }
    }
}

@Composable
private fun TimeSignaturePill(timeSignature: TimeSignature, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(1.5.dp, colors.onSurface),
        ) {
            Text(
                stringResource(timeSignature.label),
                Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
        }
        Text(
            stringResource(R.string.metronome_time_signature),
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun TimeSignatureDialog(
    selected: TimeSignature,
    onSelect: (TimeSignature) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.tuner_done)) }
        },
        title = { Text(stringResource(R.string.metronome_time_signature)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (choice in TimeSignature.entries) {
                    val isSelected = choice == selected
                    Surface(
                        selected = isSelected,
                        onClick = { onSelect(choice) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (isSelected) colors.primaryContainer else colors.surfaceVariant,
                        contentColor = colors.onSurface,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Box(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                stringResource(choice.label),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }
            }
        },
        containerColor = colors.surfaceContainer,
    )
}

@Preview(showBackground = true)
@Composable
private fun MetronomeScreenPreview() {
    KsaeToneTheme {
        Surface {
            MetronomeContent(
                bpm = DEFAULT_BPM,
                timeSignature = TimeSignature.FourFour,
                isPlaying = false,
                currentBeat = -1,
                onBpmChange = {},
                onTimeSignatureChange = {},
                onTap = {},
                onTogglePlay = {},
                onBack = {},
            )
        }
    }
}
