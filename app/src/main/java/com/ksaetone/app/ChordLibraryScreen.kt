package com.ksaetone.app

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ksaetone.app.audio.playStrum
import com.ksaetone.app.chords.GuitarChord
import com.ksaetone.app.tuner.noteFrequency
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Shows how to finger a chord, and plays it. [onSound] is called before the app plays. */
@Composable
fun ChordLibraryScreen(
    settings: GuitarSettings,
    chord: GuitarChord,
    onChordChange: (GuitarChord) -> Unit,
    onSound: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pages = rememberShapePages(chord)
    val scope = rememberCoroutineScope()
    var sound by remember { mutableStateOf<Job?>(null) }
    ChordLayout(
        pages,
        check = null,
        modifier,
        picker = {
            ChordPicker(
                stringResource(R.string.chords_library),
                chord,
                onChordChange,
                settings.chordLevel,
                onLevelChange = {
                    settings.chordLevel = it
                    onChordChange(it.nearest(chord))
                },
                onBack,
            )
        },
    ) {
        FilledIconButton(
            onClick = {
                onSound()
                sound?.cancel()
                val notes = pages.current.notes().filterNotNull()
                sound = scope.launch { playStrum(notes.map { noteFrequency(it, settings.a4) }) }
            },
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp).size(56.dp),
        ) {
            Icon(painterResource(R.drawable.ic_speaker), stringResource(R.string.chords_hear))
        }
    }
}
