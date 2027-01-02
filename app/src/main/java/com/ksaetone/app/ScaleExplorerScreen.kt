package com.ksaetone.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ksaetone.app.audio.playReferenceTone
import com.ksaetone.app.audio.playScale
import com.ksaetone.app.chords.ChordShape
import com.ksaetone.app.chords.EXPLORER_FRET_COUNT
import com.ksaetone.app.chords.FretLabelMode
import com.ksaetone.app.chords.FretNote
import com.ksaetone.app.chords.GuitarScale
import com.ksaetone.app.chords.ScaleKind
import com.ksaetone.app.chords.Spelling
import com.ksaetone.app.chords.hitTestFretboard
import com.ksaetone.app.tuner.STANDARD_A4
import com.ksaetone.app.tuner.Tuning
import com.ksaetone.app.tuner.noteFrequency
import com.ksaetone.app.ui.theme.Ink
import com.ksaetone.app.ui.theme.KsaeToneTheme
import com.ksaetone.app.ui.theme.Pearl
import kotlin.random.Random
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Matches the wood, ivory, steel, brass, and shell palette used by ChordDiagram.kt.
private val ScaleWoodEdge = Color(0xFF241815)
private val ScaleWoodMiddle = Color(0xFF46312A)
private val ScaleWoodGrain = Color(0xFF1A100E)
private val ScaleIvory = Color(0xFFE9E2CC)
private val ScaleIvoryShade = Color(0xFFB6AD92)
private val ScaleSteel = Color(0xFFD9DEE3)
private val ScaleSteelShade = Color(0xFF70777E)
private val ScaleBrass = Color(0xFFD9AE62)
private val ScaleBrassShade = Color(0xFF7A5A28)
private val ScaleShell = Color(0xFFD7DCE0)
private val SCALE_DOTTED_FRETS = setOf(3, 5, 7, 9, 12)

private val OPEN_WIDTH = 50.dp
private val FRET_WIDTH = 56.dp
private val RIGHT_PAD = 16.dp
private val TOP_PAD = 10.dp
private val FRET_LABELS_HEIGHT = 24.dp

/**
 * Interactive horizontal fretboard explorer for common guitar scales across any key and tuning.
 * Tapping any fret highlights and plays its note; "Hear scale" plays one ascending octave.
 */
@Composable
fun ScaleExplorerScreen(
    settings: GuitarSettings,
    root: Int,
    onRootChange: (Int) -> Unit,
    kind: ScaleKind,
    onKindChange: (ScaleKind) -> Unit,
    labelMode: FretLabelMode,
    onLabelModeChange: (FretLabelMode) -> Unit,
    onSound: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var sound by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) { onDispose { sound?.cancel() } }

    ScaleExplorerContent(
        tuning = settings.tuning,
        spelling = settings.spelling,
        a4 = settings.a4,
        root = root,
        kind = kind,
        labelMode = labelMode,
        onRootChange = {
            sound?.cancel()
            onRootChange(it)
        },
        onKindChange = {
            sound?.cancel()
            onKindChange(it)
        },
        onLabelModeChange = onLabelModeChange,
        onSpellingChange = { settings.spelling = it },
        onPlayNote = { midi ->
            onSound()
            sound?.cancel()
            val frequency = noteFrequency(midi, settings.a4)
            sound = scope.launch { playReferenceTone(frequency, settings.type) }
        },
        onPlayScale = { frequencies ->
            onSound()
            sound?.cancel()
            sound = scope.launch { playScale(frequencies, settings.type) }
        },
        onBack = {
            sound?.cancel()
            onBack()
        },
        modifier = modifier,
    )
}

@Composable
private fun ScaleExplorerContent(
    tuning: Tuning,
    spelling: Spelling,
    a4: Int,
    root: Int,
    kind: ScaleKind,
    labelMode: FretLabelMode,
    onRootChange: (Int) -> Unit,
    onKindChange: (ScaleKind) -> Unit,
    onLabelModeChange: (FretLabelMode) -> Unit,
    onSpellingChange: (Spelling) -> Unit,
    onPlayNote: (Int) -> Unit,
    onPlayScale: (List<Double>) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scale = remember(root, kind) { GuitarScale(root, kind) }
    val grid = remember(scale, tuning) { scale.fretboard(tuning, EXPLORER_FRET_COUNT) }
    var tappedCoord by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val tappedNote = tappedCoord?.let { (stringIndex, fret) ->
        grid.getOrNull(stringIndex)?.getOrNull(fret)
    }

    Column(modifier.fillMaxSize()) {
        PageHeader(stringResource(R.string.scales_title), onBack = onBack) {
            val isSharp = spelling == Spelling.Sharps
            IconButton({ onSpellingChange(if (isSharp) Spelling.Flats else Spelling.Sharps) }) {
                Icon(
                    painterResource(if (isSharp) R.drawable.ic_sharp else R.drawable.ic_flat),
                    stringResource(if (isSharp) R.string.chords_sharps else R.string.chords_flats),
                )
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val isCompact = maxWidth > maxHeight || maxHeight < 480.dp
            val boardHeight = if (isCompact) 196.dp else 236.dp
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (isCompact) 10.dp else 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RootPickerRow(root = root, spelling = spelling, onSelect = onRootChange)
                ScaleKindRow(kind = kind, onSelect = onKindChange)
                ScaleSummaryRow(
                    scale = scale,
                    tuning = tuning,
                    spelling = spelling,
                    labelMode = labelMode,
                    onLabelModeChange = onLabelModeChange,
                )
                ScaleFretboard(
                    grid = grid,
                    tuning = tuning,
                    scale = scale,
                    spelling = spelling,
                    labelMode = labelMode,
                    tappedCoord = tappedCoord,
                    boardHeight = boardHeight,
                    onTapFret = { stringIndex, fret ->
                        tappedCoord = stringIndex to fret
                        grid.getOrNull(stringIndex)?.getOrNull(fret)?.let { note ->
                            onPlayNote(note.midiNote)
                        }
                    },
                )
                TappedNoteBar(
                    note = tappedNote,
                    spelling = spelling,
                    onHearScale = {
                        val frequencies = scale.ascendingMidiNotes(tuning)
                            .map { noteFrequency(it, a4) }
                        onPlayScale(frequencies)
                    },
                )
            }
        }
    }
}

@Composable
private fun RootPickerRow(root: Int, spelling: Spelling, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items((0 until 12).toList(), key = { it }) { pitch ->
            val selected = pitch == root
            Surface(
                selected = selected,
                onClick = { onSelect(pitch) },
                shape = CircleShape,
                color = if (selected) colors.primaryContainer else colors.surfaceVariant,
                border = if (selected) BorderStroke(1.5.dp, colors.primary) else null,
                contentColor = colors.onSurface,
            ) {
                Box(
                    Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        spelling.nameOf(pitch),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScaleKindRow(kind: ScaleKind, onSelect: (ScaleKind) -> Unit) {
    val colors = MaterialTheme.colorScheme
    LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(ScaleKind.entries, key = { it.name }) { choice ->
            val selected = choice == kind
            Surface(
                selected = selected,
                onClick = { onSelect(choice) },
                shape = MaterialTheme.shapes.medium,
                color = if (selected) colors.primaryContainer else colors.surfaceVariant,
                contentColor = colors.onSurface,
            ) {
                Box(
                    Modifier.heightIn(min = 38.dp).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(choice.label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScaleSummaryRow(
    scale: GuitarScale,
    tuning: Tuning,
    spelling: Spelling,
    labelMode: FretLabelMode,
    onLabelModeChange: (FretLabelMode) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val notesText = scale.notes.joinToString(" · ") { spelling.nameOf(it) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                notesText,
                Modifier.weight(1f).padding(end = 8.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (tuning != Tuning.Standard) {
                Text(
                    stringResource(tuning.label),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
            }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val modes = FretLabelMode.entries
            for (mode in modes) {
                val label = when (mode) {
                    FretLabelMode.Notes -> R.string.scales_notes
                    FretLabelMode.Degrees -> R.string.scales_intervals
                }
                SegmentedButton(
                    selected = mode == labelMode,
                    onClick = { onLabelModeChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(mode.ordinal, modes.size),
                    modifier = Modifier.height(36.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    icon = {},
                    label = { Text(stringResource(label), maxLines = 1) },
                )
            }
        }
    }
}

@Composable
private fun ScaleFretboard(
    grid: List<List<FretNote>>,
    tuning: Tuning,
    scale: GuitarScale,
    spelling: Spelling,
    labelMode: FretLabelMode,
    tappedCoord: Pair<Int, Int>?,
    boardHeight: Dp,
    onTapFret: (Int, Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val latestOnTap by rememberUpdatedState(onTapFret)
    val measurer = rememberTextMeasurer()
    val dotStyle = MaterialTheme.typography.labelSmall.copy(
        color = Ink,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
    )
    val openStyle = MaterialTheme.typography.labelSmall.copy(
        color = colors.onSurfaceVariant,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val fretStyle = MaterialTheme.typography.labelSmall.copy(
        color = colors.onSurfaceVariant,
        fontSize = 11.sp,
    )

    val noteLayouts = remember(measurer, spelling, dotStyle) {
        (0 until 12).associateWith { pitch -> measurer.measure(spelling.nameOf(pitch), dotStyle) }
    }
    val degreeLayouts = remember(measurer, scale.kind, dotStyle) {
        scale.kind.degreeLabels.associateWith { degree -> measurer.measure(degree, dotStyle) }
    }
    val openStringLayouts = remember(measurer, tuning, spelling, openStyle) {
        tuning.notes.map { midi ->
            measurer.measure(spelling.nameOf(Math.floorMod(midi, 12)), openStyle)
        }
    }
    val fretLayouts = remember(measurer, fretStyle) {
        (0..EXPLORER_FRET_COUNT).map { fret -> measurer.measure("$fret", fretStyle) }
    }

    val totalWidth = OPEN_WIDTH + FRET_WIDTH * EXPLORER_FRET_COUNT + RIGHT_PAD
    val description = stringResource(R.string.scales_fretboard_description, stringResource(tuning.label))
    val scrollState = rememberScrollState()

    Box(Modifier.fillMaxWidth().horizontalScroll(scrollState)) {
        Canvas(
            Modifier
                .width(totalWidth)
                .height(boardHeight)
                .semantics { contentDescription = description }
                .pointerInput(tuning, scale) {
                    detectTapGestures { offset ->
                        val openPx = OPEN_WIDTH.toPx()
                        val topPx = TOP_PAD.toPx()
                        val neckW = FRET_WIDTH.toPx() * EXPLORER_FRET_COUNT
                        val neckH = (size.height - topPx - FRET_LABELS_HEIGHT.toPx())
                            .coerceAtLeast(0f)
                        hitTestFretboard(
                            x = offset.x,
                            y = offset.y,
                            neckLeft = openPx,
                            neckTop = topPx,
                            neckWidth = neckW,
                            neckHeight = neckH,
                            openWidth = openPx,
                        )?.let { (stringIndex, fret) -> latestOnTap(stringIndex, fret) }
                    }
                }
        ) {
            val openPx = OPEN_WIDTH.toPx()
            val topPx = TOP_PAD.toPx()
            val fretLabelsPx = FRET_LABELS_HEIGHT.toPx()
            val neckW = FRET_WIDTH.toPx() * EXPLORER_FRET_COUNT
            val neckH = (size.height - topPx - fretLabelsPx).coerceAtLeast(0f)
            val fretPx = FRET_WIDTH.toPx()
            val rowH = neckH / ChordShape.STRING_COUNT

            inset(left = openPx, top = topPx, right = RIGHT_PAD.toPx(), bottom = fretLabelsPx) {
                drawHorizontalNeck(fretPx)
            }

            // Open string labels on the left of the nut.
            for (stringIndex in 0 until ChordShape.STRING_COUNT) {
                val y = stringCenterY(stringIndex, topPx, rowH)
                val layout = openStringLayouts[stringIndex]
                drawText(
                    layout,
                    topLeft = Offset(
                        (openPx - layout.size.width) * 0.42f,
                        y - layout.size.height / 2f,
                    ),
                )
            }

            // Fret numbers 0..12 below the neck.
            val labelY = topPx + neckH + fretLabelsPx * 0.55f
            for (fret in 0..EXPLORER_FRET_COUNT) {
                val x = if (fret == 0) openPx * 0.42f else openPx + (fret - 0.5f) * fretPx
                val layout = fretLayouts[fret]
                drawText(
                    layout,
                    topLeft = Offset(x - layout.size.width / 2f, labelY - layout.size.height / 2f),
                )
            }

            // Scale notes and tapped marker.
            val dotRadius = (minOf(rowH, fretPx) * 0.37f).coerceAtLeast(10.dp.toPx())
            for (stringIndex in 0 until ChordShape.STRING_COUNT) {
                val y = stringCenterY(stringIndex, topPx, rowH)
                val stringNotes = grid[stringIndex]
                for (fret in 0..EXPLORER_FRET_COUNT) {
                    val note = stringNotes[fret]
                    val isTapped = tappedCoord == (stringIndex to fret)
                    if (!note.inScale && !isTapped) continue
                    val x = if (fret == 0) openPx * 0.42f else openPx + (fret - 0.5f) * fretPx
                    val center = Offset(x, y)

                    if (isTapped) {
                        drawCircle(
                            color = colors.primary.copy(alpha = 0.28f),
                            radius = dotRadius * 1.32f,
                            center = center,
                        )
                    }

                    if (note.inScale) {
                        val fill = if (note.isRoot) colors.primary else Pearl
                        drawCircle(
                            Color.Black.copy(alpha = 0.35f),
                            radius = dotRadius,
                            center = center + Offset(0f, 1.5.dp.toPx()),
                        )
                        drawCircle(color = fill, radius = dotRadius, center = center)
                        if (isTapped) {
                            drawCircle(
                                color = colors.onSurface,
                                radius = dotRadius,
                                center = center,
                                style = Stroke(width = 2.dp.toPx()),
                            )
                        }
                        val layout = when (labelMode) {
                            FretLabelMode.Notes -> noteLayouts[note.pitchClass]
                            FretLabelMode.Degrees -> note.degree?.let { degreeLayouts[it] }
                        }
                        if (layout != null) {
                            drawText(
                                layout,
                                topLeft = Offset(
                                    x - layout.size.width / 2f,
                                    y - layout.size.height / 2f,
                                ),
                            )
                        }
                    } else {
                        // Out-of-scale tapped fret gets a subtle amber ring and label.
                        drawCircle(
                            color = colors.surfaceVariant,
                            radius = dotRadius * 0.92f,
                            center = center,
                        )
                        drawCircle(
                            color = colors.primary,
                            radius = dotRadius * 0.92f,
                            center = center,
                            style = Stroke(width = 1.8.dp.toPx()),
                        )
                    }
                }
            }
        }
    }
}

private fun stringCenterY(stringIndex: Int, neckTop: Float, rowHeight: Float): Float {
    val row = ChordShape.STRING_COUNT - 1 - stringIndex
    return neckTop + (row + 0.5f) * rowHeight
}

private fun DrawScope.drawHorizontalNeck(fretWidth: Float) = clipRect {
    val rowH = size.height / ChordShape.STRING_COUNT
    drawRect(
        Brush.verticalGradient(
            0f to ScaleWoodEdge,
            0.2f to ScaleWoodMiddle,
            0.8f to ScaleWoodMiddle,
            1f to ScaleWoodEdge,
        )
    )
    val random = Random(11)
    repeat(60) {
        val x = random.nextFloat() * size.width
        val y = random.nextFloat() * size.height
        drawLine(
            ScaleWoodGrain.copy(alpha = 0.14f + 0.30f * random.nextFloat()),
            Offset(x, y),
            Offset(
                x + size.width * (0.04f + 0.12f * random.nextFloat()),
                y + random.nextFloat() * 3f,
            ),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }

    // Ivory top & bottom binding edges.
    val bindingH = (size.height * 0.025f).coerceAtLeast(2.dp.toPx())
    drawRect(
        Brush.verticalGradient(listOf(ScaleIvory, ScaleIvoryShade), 0f, bindingH),
        Offset(0f, 0f),
        Size(size.width, bindingH),
    )
    drawRect(
        Brush.verticalGradient(
            listOf(ScaleIvoryShade, ScaleIvory),
            size.height - bindingH,
            size.height,
        ),
        Offset(0f, size.height - bindingH),
        Size(size.width, bindingH),
    )

    // Inlay dots centered between frets.
    for (fret in 1..EXPLORER_FRET_COUNT) {
        if (fret in SCALE_DOTTED_FRETS) {
            val cx = (fret - 0.5f) * fretWidth
            val ys = if (fret == 12) listOf(0.28f, 0.72f) else listOf(0.5f)
            val radius = (minOf(rowH, fretWidth) * 0.19f).coerceAtLeast(4.dp.toPx())
            for (yf in ys) {
                val middle = Offset(cx, size.height * yf)
                drawCircle(Color.Black.copy(alpha = 0.45f), radius * 1.1f, middle)
                drawCircle(
                    Brush.linearGradient(
                        listOf(ScaleShell, lerp(ScaleShell, ScaleIvoryShade, 0.7f), ScaleShell),
                        middle - Offset(radius, radius),
                        middle + Offset(radius, radius),
                    ),
                    radius,
                    middle,
                    alpha = 0.7f,
                )
            }
        }
        val fx = fret * fretWidth
        val wireW = 2.4.dp.toPx()
        drawRect(
            Color.Black.copy(alpha = 0.4f),
            Offset(fx + wireW * 0.25f, 0f),
            Size(wireW, size.height),
        )
        drawRect(
            Brush.horizontalGradient(
                listOf(ScaleSteelShade, ScaleSteel, ScaleSteelShade),
                fx - wireW / 2f,
                fx + wireW / 2f,
            ),
            Offset(fx - wireW / 2f, 0f),
            Size(wireW, size.height),
        )
    }

    // Ivory nut on the left edge.
    val nutW = 5.dp.toPx()
    drawRect(Color.Black.copy(alpha = 0.45f), Offset(nutW, 0f), Size(nutW * 0.4f, size.height))
    drawRect(
        Brush.horizontalGradient(listOf(ScaleIvory, ScaleIvory, ScaleIvoryShade), 0f, nutW),
        size = Size(nutW, size.height),
    )

    // Six horizontal strings: high E (index 5) on top, low E (index 0) on bottom.
    for (stringIndex in 0 until ChordShape.STRING_COUNT) {
        val y = stringCenterY(stringIndex, 0f, rowH)
        val width = (3.4f - 0.38f * stringIndex).dp.toPx()
        val isWound = stringIndex < 3
        val light = if (isWound) ScaleBrass else ScaleSteel
        val shade = if (isWound) ScaleBrassShade else ScaleSteelShade
        drawLine(
            Color.Black.copy(alpha = 0.4f),
            Offset(0f, y + width * 0.65f),
            Offset(size.width, y + width * 0.65f),
            width,
        )
        drawLine(
            Brush.verticalGradient(listOf(shade, light, shade), y - width / 2f, y + width / 2f),
            Offset(0f, y),
            Offset(size.width, y),
            width,
        )
        if (isWound) {
            val turns = PathEffect.dashPathEffect(floatArrayOf(width * 0.4f, width * 0.4f))
            drawLine(shade.copy(alpha = 0.55f), Offset(0f, y), Offset(size.width, y), width, pathEffect = turns)
        }
    }
}

@Composable
private fun TappedNoteBar(
    note: FretNote?,
    spelling: Spelling,
    onHearScale: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val readout = when {
            note == null -> stringResource(R.string.scales_tap_hint)
            note.isRoot -> stringResource(
                R.string.scales_note_root,
                spelling.nameOf(note.pitchClass),
                note.octave,
            )
            note.inScale -> stringResource(
                R.string.scales_note_in_scale,
                spelling.nameOf(note.pitchClass),
                note.octave,
                note.degree.orEmpty(),
            )
            else -> stringResource(
                R.string.scales_note_outside,
                spelling.nameOf(note.pitchClass),
                note.octave,
            )
        }
        Text(
            readout,
            color = if (note?.isRoot == true) colors.primary else colors.onSurfaceVariant,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (note?.isRoot == true) FontWeight.SemiBold else FontWeight.Normal,
        )
        Button(onClick = onHearScale) {
            Icon(
                painterResource(R.drawable.ic_speaker),
                contentDescription = null,
                Modifier.padding(end = 8.dp).size(18.dp),
            )
            Text(stringResource(R.string.scales_hear))
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ScaleExplorerPreview() {
    KsaeToneTheme {
        Surface {
            ScaleExplorerContent(
                tuning = Tuning.Standard,
                spelling = Spelling.Sharps,
                a4 = STANDARD_A4,
                root = 9,
                kind = ScaleKind.MinorPentatonic,
                labelMode = FretLabelMode.Notes,
                onRootChange = {},
                onKindChange = {},
                onLabelModeChange = {},
                onSpellingChange = {},
                onPlayNote = {},
                onPlayScale = {},
                onBack = {},
            )
        }
    }
}
