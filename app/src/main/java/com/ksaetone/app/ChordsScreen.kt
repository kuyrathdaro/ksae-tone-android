package com.ksaetone.app

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresPermission
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ksaetone.app.audio.MICROPHONE_SAMPLE_RATE
import com.ksaetone.app.audio.microphoneFrames
import com.ksaetone.app.audio.playStrum
import com.ksaetone.app.chords.ChordCheck
import com.ksaetone.app.chords.ChordKind
import com.ksaetone.app.chords.ChordLevel
import com.ksaetone.app.chords.ChordShape
import com.ksaetone.app.chords.FRETBOARD_RATIO
import com.ksaetone.app.chords.Fretboard
import com.ksaetone.app.chords.GuitarChord
import com.ksaetone.app.chords.MUTED
import com.ksaetone.app.chords.NOTE_NAMES
import com.ksaetone.app.chords.NoteDetector
import com.ksaetone.app.chords.StringResult
import com.ksaetone.app.chords.StrumListener
import com.ksaetone.app.chords.checkChord
import com.ksaetone.app.chords.couldBeChord
import com.ksaetone.app.chords.findChord
import com.ksaetone.app.chords.shapes
import com.ksaetone.app.tuner.SettingsButton
import com.ksaetone.app.tuner.noteFrequency
import com.ksaetone.app.ui.theme.InTuneGreen
import com.ksaetone.app.ui.theme.Ink
import com.ksaetone.app.ui.theme.OffTuneRed
import com.ksaetone.app.ui.theme.TunerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch

/**
 * Shows how to finger a chord, plays it, and listens whether the user plays it right.
 *
 * [onSound] is called before the app plays or listens, and [canAskAgain] tells, after the user
 * refused the microphone, whether Android would show its question once more.
 */
@Composable
fun ChordsScreen(
    settings: GuitarSettings,
    canAskAgain: () -> Boolean,
    onSound: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var root by rememberSaveable { mutableIntStateOf(0) }
    var kind by rememberSaveable { mutableStateOf(ChordKind.Major) }
    val chord = GuitarChord(root, kind)
    val shapes = remember(chord) { chord.shapes() }
    // Another chord starts at its easiest shape again.
    val pager = key(chord) { rememberPagerState { shapes.size } }

    var isChecking by rememberSaveable { mutableStateOf(false) }
    var strum by remember { mutableStateOf<Strum?>(null) }
    val scope = rememberCoroutineScope()
    var sound by remember { mutableStateOf<Job?>(null) }
    val shown by rememberUpdatedState(chord to shapes[pager.currentPage])
    val microphone = if (isChecking) {
        LaunchedEffect(Unit) { onSound() }
        @SuppressLint("MissingPermission") // rememberMicrophone checks it.
        rememberMicrophone {
            listen(settings.a4) { notes ->
                // The microphone also hears the app's own sounds.
                if (sound?.isActive != true) strum = Strum(shown.first, shown.second, notes)
            }
        }
    } else {
        null
    }
    val stop = {
        isChecking = false
        strum = null
    }

    BackHandler(enabled = isChecking, onBack = stop)
    when (microphone?.access) {
        null, MicrophoneAccess.Unknown, MicrophoneAccess.Granted -> ChordsContent(
            chord = chord,
            onChordChange = {
                root = it.root
                kind = it.kind
            },
            level = settings.chordLevel,
            onLevelChange = { level ->
                settings.chordLevel = level
                val nearest = level.nearest(chord)
                root = nearest.root
                kind = nearest.kind
            },
            shapes = shapes,
            pager = pager,
            isChecking = isChecking,
            check = strum?.takeIf { it.chord to it.shape == shown }?.check,
            onHear = {
                onSound()
                sound?.cancel()
                strum = null
                val notes = shown.second.notes().filterNotNull()
                sound = scope.launch { playStrum(notes.map { noteFrequency(it, settings.a4) }) }
            },
            onCheckingChange = { if (it) isChecking = true else stop() },
            onSettingsClick = onSettingsClick,
            // Checking takes both hands, so the screen should not go dark.
            modifier = if (isChecking) modifier.keepScreenOn() else modifier,
        )

        else -> {
            Column(modifier) {
                IconButton(stop, Modifier.padding(4.dp)) {
                    Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                }
                MicrophoneNotice(microphone, R.string.chords_need_microphone, canAskAgain)
            }
        }
    }
}

/** How strong the twelve notes were in a strum, and which [shape] was on the screen for it. */
private class Strum(val chord: GuitarChord, val shape: ChordShape, notes: DoubleArray) {
    val check = checkChord(chord, shape, notes)
}

/** Calls [onStrum] with the notes of each strum until cancelled. */
@RequiresPermission(Manifest.permission.RECORD_AUDIO)
private suspend fun listen(a4: Int, onStrum: (DoubleArray) -> Unit) {
    val listener = StrumListener(MICROPHONE_SAMPLE_RATE, a4)
    microphoneFrames(NoteDetector.FRAME_SIZE, listener.hop)
        .mapNotNull { listener.add(it) }
        .flowOn(Dispatchers.Default)
        .collect { onStrum(it) }
}

@Composable
private fun ChordsContent(
    chord: GuitarChord,
    onChordChange: (GuitarChord) -> Unit,
    level: ChordLevel,
    onLevelChange: (ChordLevel) -> Unit,
    shapes: List<ChordShape>,
    pager: PagerState,
    isChecking: Boolean,
    check: ChordCheck?,
    onHear: () -> Unit,
    onCheckingChange: (Boolean) -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val choices = @Composable {
        // The result of a check takes their place.
        if (!isChecking) {
            Row(
                Modifier.padding(start = 16.dp, top = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChordSearch(chord, onChordChange, Modifier.weight(1f))
                SettingsButton(onSettingsClick)
            }
            LevelRow(level, onLevelChange)
        }
        val roots = level.roots(chord)
        ChoiceRow(roots.map { NOTE_NAMES[it] }, roots.indexOf(chord.root)) { index ->
            val wanted = chord.copy(root = roots[index])
            // A beginner who goes from D minor to C gets C major, as C minor is not on the level.
            onChordChange(if (wanted.root == chord.root) wanted else level.nearest(wanted))
        }
        val kinds = level.kinds(chord)
        ChoiceRow(kinds.map { kindLabel(it) }, kinds.indexOf(chord.kind)) {
            onChordChange(chord.copy(kind = kinds[it]))
        }
        ChordTitle(chord)
    }
    val neck = @Composable { neckModifier: Modifier ->
        // Otherwise the old pager would look for a shape that the new chord may not have.
        key(chord) {
            HorizontalPager(pager, neckModifier, key = { shapes[it].frets }) { page ->
                val shape = shapes[page]
                val description = shapeDescription(shape)
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Fretboard(
                        shape,
                        stringResults(shape, check?.takeIf { it.shape == shape }),
                        Modifier
                            .aspectRatio(FRETBOARD_RATIO)
                            .semantics { contentDescription = description },
                    )
                }
            }
        }
    }
    val scope = rememberCoroutineScope()
    val shapeRow = @Composable {
        if (!isChecking) {
            ShapeChoice(shapes, pager.currentPage) {
                scope.launch { pager.animateScrollToPage(it) }
            }
        }
    }
    val panel = @Composable {
        CheckPanel(chord, shapes[pager.currentPage], isChecking, check, onHear, onCheckingChange)
    }

    // The rows would otherwise take up most of a small screen.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
        BoxWithConstraints(modifier.fillMaxSize()) {
            if (maxWidth > maxHeight) {
                Row {
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        choices()
                        panel()
                    }
                    Column(
                        Modifier.weight(1f).fillMaxHeight().padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        neck(Modifier.weight(1f).fillMaxWidth())
                        shapeRow()
                    }
                }
            } else {
                // Nothing should have to be scrolled while both hands are on the guitar, unless the
                // screen is too short for the neck.
                val isShort = maxHeight < SHORT_SCREEN * LocalDensity.current.fontScale
                Column(
                    if (isShort) Modifier.verticalScroll(rememberScrollState()) else Modifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    choices()
                    val neckHeight = if (isShort) Modifier.height(260.dp) else Modifier.weight(1f)
                    neck(neckHeight.fillMaxWidth())
                    shapeRow()
                    panel()
                }
            }
        }
    }
}

private val SHORT_SCREEN = 490.dp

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

/** A row of buttons, of which one is selected. Scrolls to it when it is out of sight. */
@Composable
private fun ChoiceRow(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(selected) {
        val layout = list.layoutInfo
        val item = layout.visibleItemsInfo.find { it.index == selected }
        val isInSight = item != null && item.offset >= 0 &&
            item.offset + item.size <= layout.viewportEndOffset
        if (!isInSight) list.animateScrollToItem(selected)
    }
    LazyRow(
        Modifier.fillMaxWidth().selectableGroup(),
        list,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(labels) { index, label ->
            FilterChip(
                selected = index == selected,
                onClick = { onSelect(index) },
                label = { Text(label, style = MaterialTheme.typography.titleMedium) },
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
private fun ChordTitle(chord: GuitarChord) {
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
            style = MaterialTheme.typography.headlineMedium,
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

/** Names every shape by where on the neck it is. */
@Composable
private fun ShapeChoice(shapes: List<ChordShape>, selected: Int, onSelect: (Int) -> Unit) {
    val places = shapes.map { shape ->
        if (shape.hasOpenStrings) {
            stringResource(R.string.chords_open)
        } else {
            stringResource(ordinalFret(shape.position), shape.position)
        }
    }
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        shapes.forEachIndexed { index, shape ->
            val place = places[index]
            val label = if (places.count { it == place } == 1) {
                place
            } else {
                val strings = shape.frets.count { it != MUTED }
                stringResource(R.string.chords_place_strings, place, strings)
            }
            FilterChip(
                selected = index == selected,
                onClick = { onSelect(index) },
                label = { Text(label) },
            )
        }
    }
}

@StringRes
private fun ordinalFret(fret: Int): Int = when (fret) {
    1 -> R.string.chords_fret_1
    2 -> R.string.chords_fret_2
    3 -> R.string.chords_fret_3
    else -> R.string.chords_fret_n
}

private fun stringResults(shape: ChordShape, check: ChordCheck?): List<StringResult?> =
    shape.notes().map { note ->
        when {
            check == null || note == null -> null
            note % 12 in check.missing -> StringResult.NotHeard
            else -> StringResult.Heard
        }
    }

/** The buttons to hear and to check the chord, and what the last strum sounded like. */
@Composable
private fun CheckPanel(
    chord: GuitarChord,
    shape: ChordShape,
    isChecking: Boolean,
    check: ChordCheck?,
    onHear: () -> Unit,
    onCheckingChange: (Boolean) -> Unit,
) {
    Column(
        Modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (isChecking) CheckResult(chord, shape, check)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onHear, Modifier.weight(1f)) {
                Text(stringResource(R.string.chords_hear))
            }
            if (isChecking) {
                OutlinedButton({ onCheckingChange(false) }, Modifier.weight(1f)) {
                    Text(stringResource(R.string.chords_stop))
                }
            } else {
                Button({ onCheckingChange(true) }, Modifier.weight(1f)) {
                    Text(stringResource(R.string.chords_check))
                }
            }
        }
    }
}

@Composable
private fun CheckResult(chord: GuitarChord, shape: ChordShape, check: ChordCheck?) {
    Column(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            when {
                check == null -> stringResource(R.string.chords_strum)
                check.isRight -> stringResource(R.string.chords_right, chord.name)
                else -> stringResource(R.string.chords_wrong, chord.name)
            },
            color = if (check?.isRight == false) OffTuneRed else Color.Unspecified,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        if (check != null) HeardNotes(chord, check)
        Text(
            when {
                check == null -> stringResource(R.string.chords_strum_help)
                check.isRight -> stringResource(R.string.chords_strum_again)
                check.missing.isNotEmpty() -> missingHint(check, shape)
                else -> stringResource(R.string.chords_extra_hint, noteNames(check.extra))
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** Every note of the shape in green or red, and then the ones that do not belong to the chord. */
@Composable
private fun HeardNotes(chord: GuitarChord, check: ChordCheck) {
    val played = check.shape.notes().filterNotNull().map { it % 12 }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (note in chord.notes.filter { it in played }) {
            val name = NOTE_NAMES[note]
            if (note in check.missing) {
                NoteLabel(stringResource(R.string.chords_note_missing, name), OffTuneRed, Ink)
            } else {
                val label = stringResource(R.string.chords_note_heard, name)
                NoteLabel(label, InTuneGreen, Color.White)
            }
        }
        for (note in check.extra.sorted()) {
            val label = stringResource(R.string.chords_note_extra, NOTE_NAMES[note])
            NoteLabel(label, MaterialTheme.colorScheme.surfaceVariant, OffTuneRed)
        }
    }
}

@Composable
private fun NoteLabel(text: String, color: Color, contentColor: Color) {
    Surface(shape = MaterialTheme.shapes.small, color = color, contentColor = contentColor) {
        Text(
            text,
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun missingHint(check: ChordCheck, shape: ChordShape): String {
    val strings = shape.notes().mapIndexedNotNull { index, note ->
        (ChordShape.STRING_COUNT - index).takeIf { note != null && note % 12 in check.missing }
    }
    return stringResource(
        R.string.chords_missing_hint,
        noteNames(check.missing),
        strings.joinToString(),
    )
}

private fun noteNames(notes: Collection<Int>): String =
    notes.joinToString(" ") { NOTE_NAMES[it] }

/** Reads the diagram out for people who cannot see it. */
@Composable
private fun shapeDescription(shape: ChordShape): String {
    val strings = shape.frets.mapIndexed { index, fret ->
        val number = ChordShape.STRING_COUNT - index
        when (fret) {
            MUTED -> stringResource(R.string.chords_string_muted, number)
            0 -> stringResource(R.string.chords_string_open, number)
            else -> stringResource(R.string.chords_string_fret, number, fret, shape.fingers[index])
        }
    }
    return strings.joinToString()
}

@Preview(showBackground = true)
@Composable
private fun ChordsPreview() {
    val chord = GuitarChord(0, ChordKind.Major)
    val shapes = chord.shapes()
    TunerTheme {
        Surface {
            ChordsContent(
                chord = chord,
                onChordChange = {},
                level = ChordLevel.Beginner,
                onLevelChange = {},
                shapes = shapes,
                pager = rememberPagerState { shapes.size },
                isChecking = true,
                check = ChordCheck(shapes.first(), missing = setOf(4), extra = setOf(5)),
                onHear = {},
                onCheckingChange = {},
                onSettingsClick = {},
            )
        }
    }
}
