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
import com.ksaetone.app.audio.StrumPattern
import com.ksaetone.app.audio.TapTempo
import com.ksaetone.app.audio.TimeSignature
import com.ksaetone.app.audio.bpmToDialAngle
import com.ksaetone.app.audio.dialOffsetToBpm
import com.ksaetone.app.audio.metronomeSteps
import com.ksaetone.app.ui.theme.KsaeToneTheme
import kotlin.math.cos
import kotlin.math.sin

private const val DIAL_TICK_COUNT = 120

/**
 * Plays a steady synthesized click with an accented beat 1 (or an optional guitar strumming groove)
 * using a circular tempo dial, tap tempo, beat dots, and time-signature / pattern selectors.
 * Stops automatically on pause or leaving the tool.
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
    strumPattern: StrumPattern = StrumPattern.None,
    onStrumPatternChange: (StrumPattern) -> Unit = {},
) {
    // Not saved, so returning to the app never restarts clicks on its own.
    var isPlaying by remember { mutableStateOf(false) }
    var currentStep by remember { mutableIntStateOf(-1) }
    val tapTempo = remember { TapTempo() }
    val latestBpm by rememberUpdatedState(bpm)
    val latestBeats by rememberUpdatedState(timeSignature.beats)
    val latestPattern by rememberUpdatedState(strumPattern)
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
            currentStep = -1
            return@LaunchedEffect
        }
        onSound()
        try {
            metronomeSteps(
                bpm = { latestBpm },
                beatsPerMeasure = { latestBeats },
                pattern = { latestPattern },
            ).collect { step -> currentStep = step }
        } finally {
            currentStep = -1
        }
    }

    val currentBeat = when {
        currentStep < 0 -> -1
        strumPattern == StrumPattern.None -> currentStep
        else -> (currentStep / strumPattern.subdivisionsPerBeat) % timeSignature.beats
    }

    val rootModifier = if (isPlaying) modifier.keepScreenOn() else modifier
    MetronomeContent(
        bpm = bpm,
        timeSignature = timeSignature,
        strumPattern = strumPattern,
        isPlaying = isPlaying,
        currentBeat = currentBeat,
        currentStep = currentStep,
        onBpmChange = { onBpmChange(it.coerceIn(MIN_BPM, MAX_BPM)) },
        onTimeSignatureChange = { choice ->
            if (strumPattern.timeSignature != null && strumPattern.timeSignature != choice) {
                onStrumPatternChange(StrumPattern.None)
            }
            onTimeSignatureChange(choice)
        },
        onStrumPatternChange = { choice ->
            choice.timeSignature?.let(onTimeSignatureChange)
            onStrumPatternChange(choice)
        },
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
    strumPattern: StrumPattern,
    isPlaying: Boolean,
    currentBeat: Int,
    currentStep: Int,
    onBpmChange: (Int) -> Unit,
    onTimeSignatureChange: (TimeSignature) -> Unit,
    onStrumPatternChange: (StrumPattern) -> Unit,
    onTap: () -> Unit,
    onTogglePlay: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showSignatureDialog by remember { mutableStateOf(false) }
    var showPatternDialog by remember { mutableStateOf(false) }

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
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BpmStepper(bpm = bpm, onBpmChange = onBpmChange)
                        BeatRow(beats = timeSignature.beats, currentBeat = currentBeat)
                        if (strumPattern != StrumPattern.None) {
                            StrumPatternRow(pattern = strumPattern, currentStep = currentStep)
                        }
                        MetronomeSelectorRow(
                            timeSignature = timeSignature,
                            strumPattern = strumPattern,
                            onSignatureClick = { showSignatureDialog = true },
                            onPatternClick = { showPatternDialog = true },
                        )
                    }
                }
            } else {
                val isShort = maxHeight < 520.dp
                val dialSize = minOf(maxWidth - 24.dp, maxHeight - 250.dp, 296.dp)
                    .coerceAtLeast(210.dp)
                val dialAndBeats = @Composable {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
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
                        if (strumPattern != StrumPattern.None) {
                            StrumPatternRow(pattern = strumPattern, currentStep = currentStep)
                        }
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
                        MetronomeSelectorRow(
                            timeSignature = timeSignature,
                            strumPattern = strumPattern,
                            onSignatureClick = { showSignatureDialog = true },
                            onPatternClick = { showPatternDialog = true },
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
                        MetronomeSelectorRow(
                            timeSignature = timeSignature,
                            strumPattern = strumPattern,
                            onSignatureClick = { showSignatureDialog = true },
                            onPatternClick = { showPatternDialog = true },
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

    if (showPatternDialog) {
        StrumPatternDialog(
            selected = strumPattern,
            onSelect = { choice ->
                onStrumPatternChange(choice)
                showPatternDialog = false
            },
            onDismiss = { showPatternDialog = false },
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
private fun StrumPatternRow(pattern: StrumPattern, currentStep: Int) {
    val colors = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        pattern.strokes.forEachIndexed { index, stroke ->
            val isActive = index == currentStep
            val bg = if (isActive) colors.primary else colors.surfaceVariant
            val fg = if (isActive) colors.onPrimary else colors.onSurface
            Box(
                Modifier
                    .size(30.dp)
                    .background(bg, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stroke.symbol,
                    color = fg,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun MetronomeSelectorRow(
    timeSignature: TimeSignature,
    strumPattern: StrumPattern,
    onSignatureClick: () -> Unit,
    onPatternClick: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Top,
    ) {
        TimeSignaturePill(timeSignature = timeSignature, onClick = onSignatureClick)
        StrumPatternPill(pattern = strumPattern, onClick = onPatternClick)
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
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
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
private fun StrumPatternPill(pattern: StrumPattern, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val isActive = pattern != StrumPattern.None
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = if (isActive) colors.primaryContainer else Color.Transparent,
            border = BorderStroke(1.5.dp, if (isActive) colors.primary else colors.onSurface),
        ) {
            Text(
                stringResource(pattern.label),
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
        Text(
            stringResource(R.string.metronome_strum_pattern),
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

@Composable
private fun StrumPatternDialog(
    selected: StrumPattern,
    onSelect: (StrumPattern) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.tuner_done)) }
        },
        title = { Text(stringResource(R.string.metronome_strum_pattern)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (choice in StrumPattern.entries) {
                    val isSelected = choice == selected
                    Surface(
                        selected = isSelected,
                        onClick = { onSelect(choice) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (isSelected) colors.primaryContainer else colors.surfaceVariant,
                        contentColor = colors.onSurface,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(choice.label),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                choice.timeSignature?.let { sig ->
                                    Text(
                                        stringResource(sig.label),
                                        color = colors.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            if (choice.strokes.isNotEmpty()) {
                                Text(
                                    choice.strokes.joinToString(" ") { it.symbol },
                                    color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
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
                strumPattern = StrumPattern.Campfire,
                isPlaying = false,
                currentBeat = -1,
                currentStep = -1,
                onBpmChange = {},
                onTimeSignatureChange = {},
                onStrumPatternChange = {},
                onTap = {},
                onTogglePlay = {},
                onBack = {},
            )
        }
    }
}
