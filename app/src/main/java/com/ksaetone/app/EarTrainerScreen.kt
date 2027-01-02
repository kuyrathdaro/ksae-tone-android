package com.ksaetone.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ksaetone.app.audio.playScale
import com.ksaetone.app.audio.playStrum
import com.ksaetone.app.chords.ChordLevel
import com.ksaetone.app.chords.ChordShape
import com.ksaetone.app.chords.EarInterval
import com.ksaetone.app.chords.EarMode
import com.ksaetone.app.chords.EarScore
import com.ksaetone.app.chords.FRETBOARD_RATIO
import com.ksaetone.app.chords.Fretboard
import com.ksaetone.app.chords.GuitarChord
import com.ksaetone.app.chords.nextEarChordQuestion
import com.ksaetone.app.chords.nextEarIntervalQuestion
import com.ksaetone.app.chords.shapes
import com.ksaetone.app.tuner.noteFrequency
import com.ksaetone.app.ui.theme.InTuneGreen
import com.ksaetone.app.ui.theme.Ink
import com.ksaetone.app.ui.theme.OffTuneRed
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Interactive ear-training tool for recognizing guitar chords and ascending intervals by ear. */
@Composable
fun EarTrainerScreen(
    settings: GuitarSettings,
    mode: EarMode,
    onModeChange: (EarMode) -> Unit,
    onSound: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var soundJob by remember { mutableStateOf<Job?>(null) }
    var score by remember { mutableStateOf(EarScore()) }
    var chordQuestion by remember(settings.chordLevel) {
        mutableStateOf(nextEarChordQuestion(settings.chordLevel))
    }
    var intervalQuestion by remember { mutableStateOf(nextEarIntervalQuestion()) }
    var selectedChord by remember(chordQuestion) { mutableStateOf<GuitarChord?>(null) }
    var selectedInterval by remember(intervalQuestion) { mutableStateOf<EarInterval?>(null) }

    fun stopSound() {
        soundJob?.cancel()
        soundJob = null
    }

    suspend fun playActivePrompt() {
        onSound()
        when (mode) {
            EarMode.Chords -> {
                val shape = chordQuestion.target.shapes().first()
                val frequencies = shape.notes().filterNotNull().map { noteFrequency(it, settings.a4) }
                playStrum(frequencies, settings.type)
            }

            EarMode.Intervals -> {
                val rootFreq = noteFrequency(intervalQuestion.rootMidi, settings.a4)
                val upperFreq = noteFrequency(
                    intervalQuestion.rootMidi + intervalQuestion.target.semitones,
                    settings.a4,
                )
                playScale(listOf(rootFreq, upperFreq), settings.type)
            }
        }
    }

    fun replay() {
        stopSound()
        soundJob = scope.launch { playActivePrompt() }
    }

    LaunchedEffect(mode, chordQuestion, intervalQuestion) {
        replay()
    }

    DisposableEffect(Unit) {
        onDispose { stopSound() }
    }

    val isAnswered = when (mode) {
        EarMode.Chords -> selectedChord != null
        EarMode.Intervals -> selectedInterval != null
    }
    val isCorrect = when (mode) {
        EarMode.Chords -> selectedChord == chordQuestion.target
        EarMode.Intervals -> selectedInterval == intervalQuestion.target
    }
    val answerLabel = when (mode) {
        EarMode.Chords -> settings.spelling.nameOf(chordQuestion.target)
        EarMode.Intervals -> stringResource(intervalQuestion.target.label)
    }

    Column(modifier.fillMaxSize()) {
        EarHeader(
            onBack = {
                stopSound()
                onBack()
            }
        )
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                EarMode.entries.forEachIndexed { index, entry ->
                    val label = when (entry) {
                        EarMode.Chords -> R.string.ear_mode_chords
                        EarMode.Intervals -> R.string.ear_mode_intervals
                    }
                    SegmentedButton(
                        selected = mode == entry,
                        onClick = {
                            if (mode != entry) {
                                stopSound()
                                onModeChange(entry)
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, EarMode.entries.size),
                    ) {
                        Text(stringResource(label))
                    }
                }
            }

            if (mode == EarMode.Chords) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ChordLevel.entries.forEachIndexed { index, choice ->
                        SegmentedButton(
                            selected = settings.chordLevel == choice,
                            onClick = {
                                if (settings.chordLevel != choice) {
                                    stopSound()
                                    settings.chordLevel = choice
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index, ChordLevel.entries.size),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            icon = {},
                        ) {
                            Text(stringResource(earChordLevelLabel(choice)), maxLines = 1)
                        }
                    }
                }
            }

            Text(
                stringResource(R.string.ear_score_summary, score.correct, score.total, score.streak),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )

            Text(
                stringResource(
                    if (mode == EarMode.Chords) {
                        R.string.ear_prompt_chord
                    } else {
                        R.string.ear_prompt_interval
                    }
                ),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )

            FilledTonalButton(onClick = ::replay) {
                Icon(
                    painterResource(R.drawable.ic_speaker),
                    contentDescription = null,
                    Modifier.size(20.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.ear_play_again))
            }

            when (mode) {
                EarMode.Chords -> EarChoiceGrid(
                    choices = chordQuestion.choices.map { it to settings.spelling.nameOf(it) },
                    selected = selectedChord,
                    correct = chordQuestion.target,
                    onPick = { picked ->
                        if (selectedChord == null) {
                            selectedChord = picked
                            score = score.record(picked == chordQuestion.target)
                        }
                    },
                )

                EarMode.Intervals -> EarChoiceGrid(
                    choices = intervalQuestion.choices.map { it to stringResource(it.label) },
                    selected = selectedInterval,
                    correct = intervalQuestion.target,
                    onPick = { picked ->
                        if (selectedInterval == null) {
                            selectedInterval = picked
                            score = score.record(picked == intervalQuestion.target)
                        }
                    },
                )
            }

            if (isAnswered) {
                Text(
                    if (isCorrect) {
                        stringResource(R.string.ear_correct)
                    } else {
                        stringResource(R.string.ear_wrong, answerLabel)
                    },
                    color = if (isCorrect) InTuneGreen else OffTuneRed,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )

                if (mode == EarMode.Chords) {
                    Fretboard(
                        shape = chordQuestion.target.shapes().first(),
                        results = List(ChordShape.STRING_COUNT) { null },
                        modifier = Modifier
                            .height(170.dp)
                            .aspectRatio(FRETBOARD_RATIO),
                    )
                }

                Button(
                    onClick = {
                        stopSound()
                        when (mode) {
                            EarMode.Chords -> {
                                chordQuestion = nextEarChordQuestion(
                                    level = settings.chordLevel,
                                    previous = chordQuestion.target,
                                )
                            }

                            EarMode.Intervals -> {
                                intervalQuestion = nextEarIntervalQuestion(
                                    previous = intervalQuestion.target,
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(0.7f),
                ) {
                    Text(stringResource(R.string.ear_next))
                }
            }
        }
    }
}

@Composable
private fun EarHeader(onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onBack) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
        }
        Text(
            stringResource(R.string.ear_title),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(48.dp))
    }
}

@Composable
private fun <T> EarChoiceGrid(
    choices: List<Pair<T, String>>,
    selected: T?,
    correct: T,
    onPick: (T) -> Unit,
) {
    val isAnswered = selected != null
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (rowItems in choices.chunked(2)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for ((choice, label) in rowItems) {
                    val containerColor = when {
                        !isAnswered -> colors.surfaceVariant
                        choice == correct -> InTuneGreen
                        choice == selected -> OffTuneRed
                        else -> colors.surfaceVariant.copy(alpha = 0.5f)
                    }
                    val contentColor = when {
                        !isAnswered -> colors.onSurface
                        choice == correct -> Color.White
                        choice == selected -> Ink
                        else -> colors.onSurfaceVariant
                    }
                    val border = if (!isAnswered) {
                        BorderStroke(1.dp, colors.outlineVariant)
                    } else {
                        null
                    }
                    Surface(
                        onClick = { if (!isAnswered) onPick(choice) },
                        shape = MaterialTheme.shapes.large,
                        color = containerColor,
                        contentColor = contentColor,
                        border = border,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 60.dp),
                    ) {
                        Box(
                            Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun earChordLevelLabel(level: ChordLevel): Int = when (level) {
    ChordLevel.Beginner -> R.string.chords_beginner
    ChordLevel.Intermediate -> R.string.chords_intermediate
    ChordLevel.Advanced -> R.string.chords_advanced
}
