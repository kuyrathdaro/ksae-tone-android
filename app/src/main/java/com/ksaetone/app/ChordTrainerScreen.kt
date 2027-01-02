package com.ksaetone.app

import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ksaetone.app.audio.playChime
import com.ksaetone.app.audio.playStrum
import com.ksaetone.app.chords.ChordLevel
import com.ksaetone.app.chords.ChordProgression
import com.ksaetone.app.chords.FRETBOARD_RATIO
import com.ksaetone.app.chords.Fretboard
import com.ksaetone.app.chords.Spelling
import com.ksaetone.app.chords.TrainerSession
import com.ksaetone.app.chords.checkChord
import com.ksaetone.app.chords.progressionsFor
import com.ksaetone.app.tuner.noteFrequency
import com.ksaetone.app.ui.theme.InTuneGreen
import com.ksaetone.app.ui.theme.OffTuneRed
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ADVANCE_DELAY_MILLIS = 650L
private val SHORT_TRAINER_SCREEN = 490.dp

/**
 * Hands-free chord progression drill that listens to each strum, shows per-string feedback, and
 * advances automatically when the chord rings cleanly.
 */
@Composable
fun ChordTrainerScreen(
    settings: GuitarSettings,
    progressionId: String,
    onProgressionChange: (String) -> Unit,
    canAskAgain: () -> Boolean,
    onSound: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val available = remember(settings.chordLevel) { progressionsFor(settings.chordLevel) }
    val progression = available.find { it.id == progressionId } ?: available.first()
    var session by remember(progression.id) { mutableStateOf(TrainerSession(progression)) }
    // Not saved, so the microphone stays off when returning from another tab.
    var isPracticing by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    var sound by remember { mutableStateOf<Job?>(null) }
    var advanceJob by remember { mutableStateOf<Job?>(null) }
    val activeSounds = remember { AtomicInteger(0) }
    val isAdvancing = remember { AtomicBoolean(false) }
    val latestSession by rememberUpdatedState(session)
    val shift by rememberUpdatedState(settings.tuning.shift ?: 0)

    fun playSound(block: suspend () -> Unit) {
        sound?.cancel()
        activeSounds.incrementAndGet()
        val job = scope.launch { block() }
        job.invokeOnCompletion { activeSounds.decrementAndGet() }
        sound = job
    }

    val stop = {
        sound?.cancel()
        advanceJob?.cancel()
        isAdvancing.set(false)
        isPracticing = false
        session = session.copy(lastCheck = null)
    }

    val skip = {
        sound?.cancel()
        advanceJob?.cancel()
        isAdvancing.set(false)
        session = session.skip()
    }

    val hearChord = {
        onSound()
        val notes = latestSession.currentShape.notes().filterNotNull()
            .map { noteFrequency(it + shift, settings.a4) }
        playSound { playStrum(notes, settings.type) }
    }

    val microphone = if (isPracticing) {
        LaunchedEffect(Unit) { onSound() }
        @SuppressLint("MissingPermission") // rememberMicrophone checks it.
        rememberMicrophone {
            try {
                listenForStrums(
                    a4 = settings.a4,
                    isMuted = { activeSounds.get() > 0 || isAdvancing.get() },
                ) { notes ->
                    if (isAdvancing.get() || activeSounds.get() > 0) return@listenForStrums
                    val named = DoubleArray(12) { notes[Math.floorMod(it + shift, 12)] }
                    val active = latestSession
                    val check = checkChord(active.currentChord, active.currentShape, named)
                    session = active.onCheck(check)
                    if (check.isRight) {
                        isAdvancing.set(true)
                        if (settings.hasChime) playSound { playChime() }
                        advanceJob?.cancel()
                        advanceJob = scope.launch {
                            try {
                                delay(ADVANCE_DELAY_MILLIS)
                                session = session.advance()
                            } finally {
                                isAdvancing.set(false)
                            }
                        }
                    }
                }
            } finally {
                sound?.cancel()
                advanceJob?.cancel()
                isAdvancing.set(false)
            }
        }
    } else {
        null
    }

    BackHandler(enabled = isPracticing, onBack = stop)

    when (microphone?.access) {
        null, MicrophoneAccess.Unknown, MicrophoneAccess.Granted -> {
            val rootModifier = if (isPracticing) modifier.keepScreenOn() else modifier
            val currentShape = remember(session.currentChord) { session.currentShape }
            val topSection = @Composable {
                if (isPracticing) {
                    PageHeader(stringResource(R.string.trainer_title), onBack = stop)
                    ProgressionStrip(
                        session = session,
                        spelling = settings.spelling,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    Text(
                        stringResource(R.string.trainer_stats, session.completed, session.streak),
                        Modifier.padding(top = 4.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    PageHeader(stringResource(R.string.trainer_title), onBack = onBack)
                    TrainerLevelRow(settings.chordLevel) { choice ->
                        settings.chordLevel = choice
                        onProgressionChange(progressionsFor(choice).first().id)
                    }
                    ProgressionRow(
                        progressions = available,
                        selectedId = progression.id,
                        spelling = settings.spelling,
                        onSelect = onProgressionChange,
                    )
                }
                TuningNotice(settings.tuning)
            }
            val diagram = @Composable { diagramModifier: Modifier ->
                val check = session.lastCheck.takeIf { isPracticing }
                val description = shapeDescription(currentShape)
                BoxWithConstraints(diagramModifier, contentAlignment = Alignment.Center) {
                    val sideSpace = maxWidth * 0.16f
                    Fretboard(
                        currentShape,
                        stringResults(currentShape, check),
                        Modifier
                            .padding(horizontal = sideSpace)
                            .aspectRatio(FRETBOARD_RATIO)
                            .semantics { contentDescription = description },
                    )
                }
            }
            val bottomSection = @Composable {
                Column(
                    Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (isPracticing) {
                        TrainerFeedback(session, settings.spelling)
                        PracticeButtons(
                            isListening = microphone?.access == MicrophoneAccess.Granted,
                            onHear = hearChord,
                            onStop = stop,
                            onSkip = skip,
                        )
                    } else {
                        IdleButtons(
                            onHear = hearChord,
                            onStart = {
                                sound?.cancel()
                                isPracticing = true
                            },
                        )
                    }
                }
            }

            BoxWithConstraints(rootModifier.fillMaxSize()) {
                if (maxWidth > maxHeight) {
                    Row(Modifier.fillMaxSize()) {
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            topSection()
                            bottomSection()
                        }
                        Box(
                            Modifier.weight(1f).fillMaxHeight().padding(8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            diagram(Modifier.fillMaxSize())
                        }
                    }
                } else {
                    val isShort = maxHeight < SHORT_TRAINER_SCREEN * LocalDensity.current.fontScale
                    Column(
                        if (isShort) {
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        } else {
                            Modifier.fillMaxSize()
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        topSection()
                        val neckModifier = if (isShort) {
                            Modifier.height(230.dp)
                        } else {
                            Modifier.weight(1f)
                        }
                        diagram(neckModifier.fillMaxWidth())
                        bottomSection()
                    }
                }
            }
        }

        else -> Column(modifier) {
            PageHeader(stringResource(R.string.trainer_title), onBack = stop)
            MicrophoneNotice(microphone, R.string.trainer_need_microphone, canAskAgain)
        }
    }
}

@Composable
private fun TrainerLevelRow(level: ChordLevel, onSelect: (ChordLevel) -> Unit) {
    SingleChoiceSegmentedButtonRow(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 8.dp)
    ) {
        for (choice in ChordLevel.entries) {
            SegmentedButton(
                selected = choice == level,
                onClick = { onSelect(choice) },
                shape = SegmentedButtonDefaults.itemShape(choice.ordinal, ChordLevel.entries.size),
                modifier = Modifier.height(36.dp),
                contentPadding = PaddingValues(horizontal = 4.dp),
                icon = {},
                label = { Text(stringResource(trainerLevelLabel(choice)), maxLines = 1) },
            )
        }
    }
}

@StringRes
private fun trainerLevelLabel(level: ChordLevel): Int = when (level) {
    ChordLevel.Beginner -> R.string.chords_beginner
    ChordLevel.Intermediate -> R.string.chords_intermediate
    ChordLevel.Advanced -> R.string.chords_advanced
}

@Composable
private fun ProgressionRow(
    progressions: List<ChordProgression>,
    selectedId: String,
    spelling: Spelling,
    onSelect: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    LazyRow(
        Modifier.fillMaxWidth().padding(bottom = 4.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(progressions, key = { it.id }) { item ->
            val isSelected = item.id == selectedId
            Surface(
                selected = isSelected,
                onClick = { onSelect(item.id) },
                shape = MaterialTheme.shapes.medium,
                color = if (isSelected) colors.primaryContainer else colors.surfaceVariant,
                contentColor = colors.onSurface,
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        stringResource(item.name),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        item.chords.joinToString(" · ") { spelling.nameOf(it) },
                        color = if (isSelected) {
                            colors.onPrimaryContainer
                        } else {
                            colors.onSurfaceVariant
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgressionStrip(
    session: TrainerSession,
    spelling: Spelling,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val isRight = session.lastCheck?.isRight == true
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        session.progression.chords.forEachIndexed { index, chord ->
            val isCurrent = index == session.index
            val background = when {
                isCurrent && isRight -> InTuneGreen
                isCurrent -> colors.primaryContainer
                else -> colors.surfaceVariant
            }
            val contentColor = if (isCurrent) Color.White else colors.onSurface
            Surface(
                shape = MaterialTheme.shapes.small,
                color = background,
                contentColor = contentColor,
            ) {
                Text(
                    spelling.nameOf(chord),
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TrainerFeedback(session: TrainerSession, spelling: Spelling) {
    val chord = session.currentChord
    val check = session.lastCheck
    val chordName = spelling.nameOf(chord)
    Column(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            when {
                check == null -> stringResource(R.string.trainer_strum, chordName)
                check.isRight -> stringResource(R.string.chords_right, chordName)
                else -> stringResource(R.string.chords_wrong, chordName)
            },
            color = if (check?.isRight == false) OffTuneRed else Color.Unspecified,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        if (check != null) HeardNotes(chord, check, spelling)
        if (check == null || !check.isRight) {
            Text(
                when {
                    check == null -> stringResource(R.string.chords_strum_help)
                    check.missing.isNotEmpty() -> missingHint(check, session.currentShape, spelling)
                    else -> stringResource(
                        R.string.chords_extra_hint,
                        check.extra.joinToString(" ") { spelling.nameOf(it) },
                    )
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun IdleButtons(onHear: () -> Unit, onStart: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(onHear, Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_speaker), stringResource(R.string.chords_hear))
        }
        Button(onClick = onStart) {
            Text(stringResource(R.string.trainer_start))
        }
    }
}

@Composable
private fun PracticeButtons(
    isListening: Boolean,
    onHear: () -> Unit,
    onStop: () -> Unit,
    onSkip: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(onHear, Modifier.size(48.dp)) {
                Icon(painterResource(R.drawable.ic_speaker), stringResource(R.string.chords_hear))
            }
            FilledIconButton(onStop, Modifier.size(48.dp)) {
                Icon(
                    painterResource(R.drawable.ic_microphone),
                    stringResource(R.string.chords_stop),
                )
            }
            FilledTonalIconButton(onSkip, Modifier.size(48.dp)) {
                Icon(
                    painterResource(R.drawable.ic_skip_next),
                    stringResource(R.string.trainer_skip),
                )
            }
        }
        Text(
            if (isListening) stringResource(R.string.chords_listening) else "",
            Modifier.padding(top = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
