package com.ksaetone.app

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ksaetone.app.audio.MICROPHONE_SAMPLE_RATE
import com.ksaetone.app.audio.microphoneFrames
import com.ksaetone.app.chords.ChordCheck
import com.ksaetone.app.chords.ChordShape
import com.ksaetone.app.chords.GuitarChord
import com.ksaetone.app.chords.NOTE_NAMES
import com.ksaetone.app.chords.NoteDetector
import com.ksaetone.app.chords.StrumListener
import com.ksaetone.app.chords.checkChord
import com.ksaetone.app.chords.shapes
import com.ksaetone.app.ui.theme.InTuneGreen
import com.ksaetone.app.ui.theme.Ink
import com.ksaetone.app.ui.theme.OffTuneRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull

/**
 * Lets the user choose a chord, and then listens whether they play it right.
 *
 * [onListen] is called before the app listens, and [canAskAgain] tells, after the user refused the
 * microphone, whether Android would show its question once more.
 */
@Composable
fun ChordCheckScreen(
    settings: GuitarSettings,
    chord: GuitarChord,
    onChordChange: (GuitarChord) -> Unit,
    canAskAgain: () -> Boolean,
    onListen: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pages = rememberShapePages(chord)
    var isListening by rememberSaveable { mutableStateOf(false) }
    var strum by remember { mutableStateOf<Strum?>(null) }
    val shown by rememberUpdatedState(chord to pages.current)
    val microphone = if (isListening) {
        LaunchedEffect(Unit) { onListen() }
        @SuppressLint("MissingPermission") // rememberMicrophone checks it.
        rememberMicrophone {
            listen(settings.a4) { strum = Strum(shown.first, shown.second, it) }
        }
    } else {
        null
    }
    val stop = {
        isListening = false
        strum = null
    }
    BackHandler(enabled = isListening, onBack = stop)

    when (microphone?.access) {
        null, MicrophoneAccess.Unknown, MicrophoneAccess.Granted -> {
            val check = strum?.takeIf { it.chord to it.shape == shown }?.check
            ChordLayout(
                pages,
                check,
                // Playing takes both hands, so the screen should not go dark.
                if (isListening) modifier.keepScreenOn() else modifier,
                picker = {
                    if (isListening) {
                        // The result takes the place of the choices.
                        PageHeader(stringResource(R.string.chords_check), onBack = stop)
                        ChordTitle(chord)
                    } else {
                        ChordPicker(
                            stringResource(R.string.chords_check),
                            chord,
                            onChordChange,
                            settings.chordLevel,
                            onLevelChange = {
                                settings.chordLevel = it
                                onChordChange(it.nearest(chord))
                            },
                            onBack,
                        )
                    }
                },
            ) {
                CheckPanel(
                    chord, pages.current, isListening, check,
                    onStart = { isListening = true },
                    onStop = stop,
                )
            }
        }

        else -> Column(modifier) {
            PageHeader(stringResource(R.string.chords_check), onBack = stop)
            MicrophoneNotice(microphone, R.string.chords_need_microphone, canAskAgain)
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

/** The button to start or stop, and what the last strum sounded like. */
@Composable
private fun CheckPanel(
    chord: GuitarChord,
    shape: ChordShape,
    isListening: Boolean,
    check: ChordCheck?,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    Column(
        Modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (isListening) {
            CheckResult(chord, shape, check)
            OutlinedButton(onStop) { Text(stringResource(R.string.chords_stop)) }
        } else {
            Button(onStart, Modifier.height(48.dp)) {
                Icon(
                    painterResource(R.drawable.ic_microphone),
                    contentDescription = null,
                    Modifier.padding(end = 8.dp),
                )
                Text(stringResource(R.string.chords_start))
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
