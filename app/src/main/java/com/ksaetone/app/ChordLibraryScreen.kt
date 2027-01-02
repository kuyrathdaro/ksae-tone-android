package com.ksaetone.app

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ksaetone.app.audio.MICROPHONE_SAMPLE_RATE
import com.ksaetone.app.audio.microphoneFrames
import com.ksaetone.app.audio.playStrum
import com.ksaetone.app.chords.ChordCheck
import com.ksaetone.app.chords.ChordShape
import com.ksaetone.app.chords.GuitarChord
import com.ksaetone.app.chords.NoteDetector
import com.ksaetone.app.chords.Spelling
import com.ksaetone.app.chords.StrumListener
import com.ksaetone.app.chords.checkChord
import com.ksaetone.app.chords.shapes
import com.ksaetone.app.tuner.noteFrequency
import com.ksaetone.app.ui.theme.InTuneGreen
import com.ksaetone.app.ui.theme.Ink
import com.ksaetone.app.ui.theme.OffTuneRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch

/**
 * Shows how to finger a chord, plays it, and listens whether the user plays it right.
 *
 * [onSound] is called before the app plays or listens, and [canAskAgain] tells, after the user
 * refused the microphone, whether Android would show its question once more.
 */
@Composable
fun ChordLibraryScreen(
    settings: GuitarSettings,
    chord: GuitarChord,
    onChordChange: (GuitarChord) -> Unit,
    canAskAgain: () -> Boolean,
    onSound: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pages = rememberShapePages(chord)
    val scope = rememberCoroutineScope()
    var sound by remember { mutableStateOf<Job?>(null) }
    // Not saved, so that the microphone stays off when the user comes back from another tab.
    var isListening by remember { mutableStateOf(false) }
    var strum by remember { mutableStateOf<Strum?>(null) }
    val shown by rememberUpdatedState(chord to pages.current)
    // The shapes do not fit if only some strings are moved, so they count as standard.
    val shift by rememberUpdatedState(settings.tuning.shift ?: 0)
    val microphone = if (isListening) {
        LaunchedEffect(Unit) { onSound() }
        @SuppressLint("MissingPermission") // rememberMicrophone checks it.
        rememberMicrophone {
            listenForStrums(settings.a4) { notes ->
                // The shapes name the notes as if the guitar was in standard tuning.
                val named = DoubleArray(12) { notes[Math.floorMod(it + shift, 12)] }
                strum = Strum(shown.first, shown.second, named)
            }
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
                        // The result takes the place of the sliders, so the chord stays the same.
                        PageHeader(stringResource(R.string.chords_library), onBack = stop)
                        Text(
                            settings.spelling.nameOf(chord),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.headlineLarge,
                        )
                        TuningNotice(settings.tuning)
                    } else {
                        ChordPicker(
                            stringResource(R.string.chords_library),
                            chord,
                            onChordChange,
                            settings.tuning,
                            settings.chordLevel,
                            onLevelChange = {
                                settings.chordLevel = it
                                onChordChange(it.nearest(chord))
                            },
                            settings.spelling,
                            onSpellingChange = { settings.spelling = it },
                            onBack,
                        )
                    }
                },
            ) {
                Column(
                    Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (isListening) {
                        CheckResult(chord, pages.current, check, settings.spelling)
                        StopButton(microphone?.access == MicrophoneAccess.Granted, stop)
                    } else {
                        ChordButtons(
                            onHear = {
                                onSound()
                                sound?.cancel()
                                val notes = pages.current.notes().filterNotNull()
                                    .map { noteFrequency(it + shift, settings.a4) }
                                sound = scope.launch { playStrum(notes, settings.type) }
                            },
                            onCheck = {
                                // The microphone would hear it.
                                sound?.cancel()
                                isListening = true
                            },
                        )
                    }
                }
            }
        }

        else -> Column(modifier) {
            PageHeader(stringResource(R.string.chords_library), onBack = stop)
            MicrophoneNotice(microphone, R.string.chords_need_microphone, canAskAgain)
        }
    }
}

/** How strong the twelve notes were in a strum, and which [shape] was on the screen for it. */
private class Strum(val chord: GuitarChord, val shape: ChordShape, notes: DoubleArray) {
    val check = checkChord(chord, shape, notes)
}

/** Calls [onStrum] with the notes of each strum until cancelled, ignoring audio while [isMuted]. */
@RequiresPermission(Manifest.permission.RECORD_AUDIO)
internal suspend fun listenForStrums(
    a4: Int,
    isMuted: () -> Boolean = { false },
    onStrum: (DoubleArray) -> Unit,
) {
    val listener = StrumListener(MICROPHONE_SAMPLE_RATE, a4)
    microphoneFrames(NoteDetector.FRAME_SIZE, listener.hop)
        .transform { frame ->
            if (isMuted()) {
                listener.reset()
            } else {
                listener.add(frame)?.let { emit(it) }
            }
        }
        .flowOn(Dispatchers.Default)
        .collect { onStrum(it) }
}

@Composable
private fun ChordButtons(onHear: () -> Unit, onCheck: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(onHear, Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_speaker), stringResource(R.string.chords_hear))
        }
        FilledTonalIconButton(onCheck, Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_microphone), stringResource(R.string.chords_check))
        }
    }
}

/** The microphone button while it is on. */
@Composable
private fun StopButton(isOn: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(onClick, Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_microphone), stringResource(R.string.chords_stop))
        }
        Text(
            if (isOn) stringResource(R.string.chords_listening) else "",
            Modifier.padding(top = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun CheckResult(
    chord: GuitarChord,
    shape: ChordShape,
    check: ChordCheck?,
    spelling: Spelling,
) {
    Column(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            when {
                check == null -> stringResource(R.string.chords_strum)
                check.isRight -> stringResource(R.string.chords_right, spelling.nameOf(chord))
                else -> stringResource(R.string.chords_wrong, spelling.nameOf(chord))
            },
            color = if (check?.isRight == false) OffTuneRed else Color.Unspecified,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        if (check != null) HeardNotes(chord, check, spelling)
        Text(
            when {
                check == null -> stringResource(R.string.chords_strum_help)
                check.isRight -> stringResource(R.string.chords_strum_again)
                check.missing.isNotEmpty() -> missingHint(check, shape, spelling)
                else -> stringResource(
                    R.string.chords_extra_hint,
                    check.extra.joinToString(" ") { spelling.nameOf(it) },
                )
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** Every note of the shape in green or red, and then the ones that do not belong to the chord. */
@Composable
internal fun HeardNotes(chord: GuitarChord, check: ChordCheck, spelling: Spelling) {
    val played = check.shape.notes().filterNotNull().map { it % 12 }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (note in chord.notes.filter { it in played }) {
            val name = spelling.nameOf(note)
            if (note in check.missing) {
                NoteLabel(stringResource(R.string.chords_note_missing, name), OffTuneRed, Ink)
            } else {
                val label = stringResource(R.string.chords_note_heard, name)
                NoteLabel(label, InTuneGreen, Color.White)
            }
        }
        for (note in check.extra.sorted()) {
            val label = stringResource(R.string.chords_note_extra, spelling.nameOf(note))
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
internal fun missingHint(check: ChordCheck, shape: ChordShape, spelling: Spelling): String {
    val strings = shape.notes().mapIndexedNotNull { index, note ->
        (ChordShape.STRING_COUNT - index).takeIf { note != null && note % 12 in check.missing }
    }
    return stringResource(
        R.string.chords_missing_hint,
        check.missing.joinToString(" ") { spelling.nameOf(it) },
        strings.joinToString(),
    )
}
