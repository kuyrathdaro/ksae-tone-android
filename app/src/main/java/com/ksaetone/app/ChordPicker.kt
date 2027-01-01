package com.ksaetone.app

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ksaetone.app.chords.ALL_CHORDS
import com.ksaetone.app.chords.ChordKind
import com.ksaetone.app.chords.ChordLevel
import com.ksaetone.app.chords.GuitarChord
import com.ksaetone.app.chords.NOTE_NAMES
import com.ksaetone.app.chords.couldBeChord
import com.ksaetone.app.chords.findChord
import com.ksaetone.app.chords.shapes
import com.ksaetone.app.tuner.drawTunerGrid
import com.ksaetone.app.ui.theme.InTuneGreen
import com.ksaetone.app.ui.theme.OffTuneRed

/**
 * The top of a page about one chord: its [title], and rows to choose the [chord] from. The filter
 * icon opens the search and the levels, which limit what the rows offer.
 */
@Composable
internal fun ChordPicker(
    title: String,
    chord: GuitarChord,
    onChordChange: (GuitarChord) -> Unit,
    level: ChordLevel,
    onLevelChange: (ChordLevel) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFiltering by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = isFiltering) { isFiltering = false }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        PageHeader(title, onBack) {
            FilterButton(isFiltering, level) { isFiltering = !isFiltering }
        }
        if (isFiltering) {
            ChordSearch(
                chord,
                onChordChange,
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
            )
            LevelRow(level, onLevelChange)
        }
        // Without this, chords that the level hides would seem to be missing from the app.
        if (level != ChordLevel.Advanced) {
            Text(
                stringResource(
                    R.string.chords_level_count,
                    stringResource(levelLabel(level)),
                    level.chords.size,
                    ALL_CHORDS.size,
                ),
                Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable(
                        onClickLabel = stringResource(R.string.chords_filter),
                        role = Role.Button,
                        onClick = { isFiltering = true },
                    )
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        ChordWheels(chord, onChordChange, level)
        ChordTitle(chord)
    }
}

/**
 * A slider for the root and one for the kind of chord. They stand on the line and in the circle
 * that the tuner shows its notes in.
 */
@Composable
private fun ChordWheels(
    chord: GuitarChord,
    onChordChange: (GuitarChord) -> Unit,
    level: ChordLevel,
) {
    // Sliding from D minor past C to E should end at E minor, also where C minor is not offered.
    var wantedKind by rememberSaveable { mutableStateOf(chord.kind) }
    var reached by remember { mutableStateOf(chord) }
    // A search or another level chose this chord.
    LaunchedEffect(chord) { if (chord != reached) wantedKind = chord.kind }
    val roots = level.roots(chord)
    val kinds = level.kinds(chord)
    val kindLabels = kinds.map { kindLabel(it) }
    val colors = MaterialTheme.colorScheme
    val line = colors.outline
    val pill = colors.surfaceVariant
    val fill = colors.background
    Column(
        Modifier.drawBehind {
            drawTunerGrid(colors.outlineVariant, size.height)
            val rootY = ROOT_HEIGHT.toPx() / 2
            val kindY = (ROOT_HEIGHT + KIND_HEIGHT / 2).toPx()
            val width = 1.5.dp.toPx()
            drawLine(line, Offset(center.x, 0f), Offset(center.x, size.height), width)
            drawCircle(fill, RING.toPx(), Offset(center.x, rootY))
            drawCircle(line, RING.toPx(), Offset(center.x, rootY), style = Stroke(2.dp.toPx()))
            val pillSize = Size(KIND_WIDTH.toPx(), 36.dp.toPx())
            drawRoundRect(
                pill,
                Offset(center.x - pillSize.width / 2, kindY - pillSize.height / 2),
                pillSize,
                CornerRadius(pillSize.height / 2),
            )
        },
    ) {
        Wheel(
            roots.map { NOTE_NAMES[it] },
            NOTE_NAMES[chord.root],
            onSelect = {
                val root = NOTE_NAMES.indexOf(it)
                reached = level.nearest(GuitarChord(root, wantedKind))
                onChordChange(reached)
            },
            itemWidth = 72.dp,
            height = ROOT_HEIGHT,
            style = MaterialTheme.typography.headlineMedium,
        )
        Wheel(
            kindLabels,
            kindLabel(chord.kind),
            onSelect = {
                val kind = kinds[kindLabels.indexOf(it)]
                wantedKind = kind
                onChordChange(chord.copy(kind = kind))
            },
            itemWidth = KIND_WIDTH,
            height = KIND_HEIGHT,
            style = MaterialTheme.typography.titleLarge,
        )
    }
}

private val ROOT_HEIGHT = 72.dp
private val KIND_HEIGHT = 48.dp
private val KIND_WIDTH = 92.dp
private val RING = 32.dp

/** The way back, the name of the page, and what [end] adds on the other side. */
@Composable
internal fun PageHeader(title: String, onBack: () -> Unit, end: @Composable () -> Unit = {}) {
    Row(
        Modifier.padding(start = 4.dp, top = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onBack) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
        }
        Text(
            title,
            Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        end()
    }
}

/** Has a dot while the [level] hides some chords. */
@Composable
private fun FilterButton(isOpen: Boolean, level: ChordLevel, onClick: () -> Unit) {
    IconButton(onClick) {
        BadgedBox(
            badge = { if (level != ChordLevel.Advanced) Badge(containerColor = InTuneGreen) }
        ) {
            Icon(
                painterResource(if (isOpen) R.drawable.ic_clear else R.drawable.ic_filter),
                stringResource(
                    if (isOpen) R.string.chords_close_filter else R.string.chords_filter
                ),
            )
        }
    }
}

@Composable
private fun LevelRow(level: ChordLevel, onSelect: (ChordLevel) -> Unit) {
    SingleChoiceSegmentedButtonRow(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 2.dp)
    ) {
        for (choice in ChordLevel.entries) {
            SegmentedButton(
                selected = choice == level,
                onClick = { onSelect(choice) },
                shape = SegmentedButtonDefaults.itemShape(choice.ordinal, ChordLevel.entries.size),
                modifier = Modifier.height(36.dp),
                contentPadding = PaddingValues(horizontal = 4.dp),
                icon = {},
                label = { Text(stringResource(levelLabel(choice)), maxLines = 1) },
            )
        }
    }
}

@StringRes
private fun levelLabel(level: ChordLevel): Int = when (level) {
    ChordLevel.Beginner -> R.string.chords_beginner
    ChordLevel.Intermediate -> R.string.chords_intermediate
    ChordLevel.Advanced -> R.string.chords_advanced
}

/** A box that finds a chord by its name while the user types. */
@Composable
private fun ChordSearch(
    chord: GuitarChord,
    onFound: (GuitarChord) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    var text by rememberSaveable { mutableStateOf("") }
    // Once the user has tapped another chord, the old search no longer says what is shown.
    val isCurrent = findChord(text).let { it == null || it == chord }
    LaunchedEffect(isCurrent) { if (!isCurrent) text = "" }
    val isWrong = !couldBeChord(text)
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        BasicTextField(
            value = if (isCurrent) text else "",
            onValueChange = {
                text = it
                findChord(it)?.let(onFound)
            },
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            singleLine = true,
        ) { field ->
            Surface(shape = CircleShape, color = colors.surfaceVariant) {
                Row(
                    Modifier.heightIn(min = 44.dp).padding(start = 12.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_search),
                        contentDescription = null,
                        Modifier.padding(end = 8.dp),
                        tint = colors.onSurfaceVariant,
                    )
                    Box(Modifier.weight(1f)) {
                        if (text.isEmpty()) {
                            Text(
                                stringResource(R.string.chords_search),
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        field()
                    }
                    if (text.isNotEmpty()) {
                        IconButton({ text = "" }) {
                            Icon(
                                painterResource(R.drawable.ic_clear),
                                stringResource(R.string.chords_clear_search),
                            )
                        }
                    }
                }
            }
        }
        if (isWrong) {
            Text(
                stringResource(R.string.chords_not_found),
                Modifier.padding(start = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = OffTuneRed,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun kindLabel(kind: ChordKind): String = when (kind) {
    ChordKind.Major -> stringResource(R.string.chords_major)
    ChordKind.Minor -> stringResource(R.string.chords_minor)
    else -> kind.suffix
}

/** The name as it is written in songs, and then in words with its notes. */
@Composable
internal fun ChordTitle(chord: GuitarChord) {
    FlowRow(
        Modifier.padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val otherName = chord.otherName
        Text(
            if (otherName == null) {
                chord.name
            } else {
                stringResource(R.string.chords_two_names, chord.name, otherName)
            },
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        val notes = noteNames(chord.notes)
        val root = NOTE_NAMES[chord.root]
        Text(
            when (chord.kind) {
                ChordKind.Major -> stringResource(R.string.chords_major_notes, root, notes)
                ChordKind.Minor -> stringResource(R.string.chords_minor_notes, root, notes)
                else -> stringResource(R.string.chords_notes, notes)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun noteNames(notes: Collection<Int>): String =
    notes.joinToString(" ") { NOTE_NAMES[it] }
