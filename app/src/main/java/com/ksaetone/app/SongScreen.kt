package com.ksaetone.app

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ksaetone.app.audio.MAX_SONG_MINUTES
import com.ksaetone.app.chords.AnalysisMode
import com.ksaetone.app.chords.ChordSegment
import com.ksaetone.app.chords.ChordShape
import com.ksaetone.app.chords.FRETBOARD_RATIO
import com.ksaetone.app.chords.Fretboard
import com.ksaetone.app.chords.MAX_CAPO
import com.ksaetone.app.chords.NO_CHORD
import com.ksaetone.app.chords.RecentSong
import com.ksaetone.app.chords.SongLoop
import com.ksaetone.app.chords.Spelling
import com.ksaetone.app.chords.chordForCapo
import com.ksaetone.app.chords.indexAt
import com.ksaetone.app.chords.nextChordIndex
import com.ksaetone.app.chords.shapes
import com.ksaetone.app.chords.suggestCapo
import com.ksaetone.app.chords.transposeChordLabel
import com.ksaetone.app.tuner.AnalysisModeDialog
import com.ksaetone.app.tuner.SettingsButton
import com.ksaetone.app.ui.theme.KsaeToneTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun SongScreen(
    state: SongState,
    isPlaying: Boolean,
    speed: Float,
    capo: Int,
    loop: SongLoop,
    recentSongs: List<RecentSong>,
    currentUri: String?,
    spelling: Spelling,
    analysisMode: AnalysisMode,
    position: () -> Double,
    onChooseSong: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Double) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onCapoChange: (Int) -> Unit,
    onToggleLoop: () -> Unit,
    onClearLoop: () -> Unit,
    onOpenRecent: (RecentSong) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onAnalysisModeChange: (AnalysisMode) -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showRecentsDialog by remember { mutableStateOf(false) }
    var isChoosingMode by rememberSaveable { mutableStateOf(false) }
    val rootModifier = if (isPlaying) modifier.keepScreenOn() else modifier
    Column(
        modifier = rootModifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Keep the gear lined up with the other tabs, with the analysis mode chip on the left.
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnalysisModeChip(analysisMode, onClick = { isChoosingMode = true })
            Spacer(Modifier.weight(1f))
            SettingsButton(onSettingsClick, Modifier.offset(x = 12.dp))
        }
        when (state) {
            SongState.Empty -> if (recentSongs.isEmpty()) {
                Message(stringResource(R.string.intro), Modifier.weight(1f))
            } else {
                RecentSongsSection(
                    songs = recentSongs,
                    currentUri = null,
                    onOpen = onOpenRecent,
                    onRemove = onRemoveRecent,
                    modifier = Modifier.weight(1f),
                )
            }

            is SongState.Analyzing -> {
                val analyzingRes = if (state.isOnline) R.string.analyzing_online else R.string.analyzing
                Message(stringResource(analyzingRes, state.title), Modifier.weight(1f))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            is SongState.Failed -> {
                val errorText = if (state.message == R.string.error_too_long) {
                    stringResource(state.message, MAX_SONG_MINUTES)
                } else {
                    stringResource(state.message)
                }
                Message(errorText, Modifier.weight(1f))
            }

            is SongState.Ready -> Song(
                song = state,
                isPlaying = isPlaying,
                speed = speed,
                capo = capo,
                loop = loop,
                spelling = spelling,
                position = position,
                onTogglePlay = onTogglePlay,
                onSeek = onSeek,
                onSpeedChange = onSpeedChange,
                onCapoChange = onCapoChange,
                onToggleLoop = onToggleLoop,
                onClearLoop = onClearLoop,
                modifier = Modifier.weight(1f),
            )
        }
        val showRecentButton = state !is SongState.Empty &&
            ((state is SongState.Failed && recentSongs.isNotEmpty()) || recentSongs.size > 1)
        if (showRecentButton) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = { showRecentsDialog = true }) {
                    Text(stringResource(R.string.song_recent_button))
                }
                OutlinedButton(onClick = onChooseSong) {
                    Text(stringResource(R.string.choose_song))
                }
            }
        } else {
            OutlinedButton(onClick = onChooseSong) { Text(stringResource(R.string.choose_song)) }
        }
    }

    if (showRecentsDialog && recentSongs.isNotEmpty()) {
        RecentSongsDialog(
            songs = recentSongs,
            currentUri = currentUri,
            onOpen = { song ->
                showRecentsDialog = false
                onOpenRecent(song)
            },
            onRemove = onRemoveRecent,
            onDismiss = { showRecentsDialog = false },
        )
    }
    if (isChoosingMode) {
        AnalysisModeDialog(
            selected = analysisMode,
            onSelect = { choice ->
                isChoosingMode = false
                onAnalysisModeChange(choice)
            },
            onDismiss = { isChoosingMode = false },
        )
    }
}

@Composable
private fun AnalysisModeChip(mode: AnalysisMode, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(mode.label)
    val description = stringResource(R.string.analysis_mode_action, label)
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (mode == AnalysisMode.Online) colors.primaryContainer else colors.surfaceVariant,
        contentColor = colors.onSurface,
    ) {
        Box(
            Modifier.heightIn(min = 36.dp).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                Modifier.clearAndSetSemantics { contentDescription = description },
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Message(text: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Song(
    song: SongState.Ready,
    isPlaying: Boolean,
    speed: Float,
    capo: Int,
    loop: SongLoop,
    spelling: Spelling,
    position: () -> Double,
    onTogglePlay: () -> Unit,
    onSeek: (Double) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onCapoChange: (Int) -> Unit,
    onToggleLoop: () -> Unit,
    onClearLoop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var seconds by remember(song) { mutableDoubleStateOf(position()) }
    var dragged by remember(song) { mutableStateOf<Float?>(null) }
    LaunchedEffect(song, isPlaying) {
        do {
            seconds = position()
            if (isPlaying) delay(50L)
        } while (isPlaying)
    }
    val seek = remember(song, onSeek) {
        { target: Double ->
            onSeek(target)
            seconds = target
        }
    }
    val current by remember(song) {
        derivedStateOf { song.chords.indexAt(dragged?.toDouble() ?: seconds) }
    }
    val elapsedSeconds by remember(song) {
        derivedStateOf { (dragged?.toDouble() ?: seconds).toLong() }
    }
    val duration = song.seconds.toFloat()
    val suggestedCapo = remember(song) { suggestCapo(song.chords) }
    val hasRichChords = remember(song) { song.chords.any { it.richChord != it.chord } }
    var showRich by rememberSaveable(song.title) { mutableStateOf(true) }
    val useRich = hasRichChords && showRich
    val currentSegment = song.chords.getOrNull(current)
    val currentLabel = currentSegment?.label(useRich)
    val currentChord = remember(currentSegment, currentLabel, capo) {
        currentLabel?.let { chordForCapo(it, capo) }
            ?: currentSegment?.chord?.let { chordForCapo(it, capo) }
    }
    val currentShape = remember(currentChord) { currentChord?.shapes()?.firstOrNull() }
    val nextIndex = remember(song, current, useRich) { nextChordIndex(song.chords, current, useRich) }
    val nextLabel = song.chords.getOrNull(nextIndex)?.label(useRich)

    val slider = @Composable {
        Column(Modifier.fillMaxWidth()) {
            if (song.waveform.isNotEmpty() && duration > 0f) {
                WaveformStrip(
                    waveform = song.waveform,
                    progress = { ((dragged ?: seconds.toFloat()) / duration).coerceIn(0f, 1f) },
                )
            }
            PlaybackSlider(
                value = { (dragged ?: seconds.toFloat()).coerceIn(0f, duration) },
                duration = duration,
                onValueChange = { dragged = it },
                onValueChangeFinished = {
                    dragged?.let { seek(it.toDouble()) }
                    dragged = null
                },
            )
            if (loop.startSeconds != null && duration > 0f) {
                LoopTimelineBar(loop = loop, duration = duration)
            }
        }
    }
    val playbackRow = @Composable {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(DateUtils.formatElapsedTime(elapsedSeconds))
            Spacer(Modifier.weight(1f))
            Button(onClick = onTogglePlay) {
                Text(stringResource(if (isPlaying) R.string.pause else R.string.play))
            }
            Spacer(Modifier.weight(1f))
            Text(time(song.seconds))
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SongTitle(song.title)
                    if (song.isSample) SampleNotice() else SongMetadataCaption(song, capo, spelling)
                    CurrentChordHero(
                        currentLabel = currentLabel,
                        nextLabel = nextLabel,
                        currentShape = currentShape,
                        capo = capo,
                        spelling = spelling,
                        diagramHeight = 104.dp,
                    )
                    PracticeControls(
                        speed = speed,
                        capo = capo,
                        suggestedCapo = suggestedCapo,
                        loop = loop,
                        hasRichChords = hasRichChords,
                        showRich = useRich,
                        musicStartSeconds = song.musicStartSeconds,
                        onSkipIntro = { song.musicStartSeconds?.let(seek) },
                        onSpeedChange = onSpeedChange,
                        onCapoChange = onCapoChange,
                        onToggleLoop = onToggleLoop,
                        onClearLoop = onClearLoop,
                        onToggleRich = { showRich = !showRich },
                    )
                    slider()
                    playbackRow()
                }
                ChordGrid(
                    chords = song.chords,
                    current = current,
                    capo = capo,
                    loop = loop,
                    spelling = spelling,
                    showRich = useRich,
                    onSeek = seek,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        } else {
            val isShort = maxHeight < SHORT_SONG_HEIGHT
            val columnModifier = if (isShort) {
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            } else {
                Modifier.fillMaxSize()
            }
            Column(
                columnModifier,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SongTitle(song.title)
                if (song.isSample) SampleNotice() else SongMetadataCaption(song, capo, spelling)
                CurrentChordHero(
                    currentLabel = currentLabel,
                    nextLabel = nextLabel,
                    currentShape = currentShape,
                    capo = capo,
                    spelling = spelling,
                    diagramHeight = if (isShort) 96.dp else 116.dp,
                )
                PracticeControls(
                    speed = speed,
                    capo = capo,
                    suggestedCapo = suggestedCapo,
                    loop = loop,
                    hasRichChords = hasRichChords,
                    showRich = useRich,
                    musicStartSeconds = song.musicStartSeconds,
                    onSkipIntro = { song.musicStartSeconds?.let(seek) },
                    onSpeedChange = onSpeedChange,
                    onCapoChange = onCapoChange,
                    onToggleLoop = onToggleLoop,
                    onClearLoop = onClearLoop,
                    onToggleRich = { showRich = !showRich },
                )
                val gridModifier = if (isShort) Modifier.height(156.dp) else Modifier.weight(1f)
                ChordGrid(song.chords, current, capo, loop, spelling, useRich, seek, gridModifier)
                slider()
                playbackRow()
            }
        }
    }
}

private val SHORT_SONG_HEIGHT = 420.dp

@Composable
private fun SongTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Shows the current chord name, the upcoming chord, and the matching open fretboard diagram. */
@Composable
private fun CurrentChordHero(
    currentLabel: String?,
    nextLabel: String?,
    currentShape: ChordShape?,
    capo: Int,
    spelling: Spelling,
    diagramHeight: Dp,
) {
    // Keep Fretboard directly on the screen background so its bottom fade blends cleanly.
    Row(
        Modifier.fillMaxWidth().heightIn(min = diagramHeight),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f),
            horizontalAlignment = if (currentShape == null) {
                Alignment.CenterHorizontally
            } else {
                Alignment.Start
            },
        ) {
            Text(
                currentLabel?.let { displayChordName(it, capo, spelling) }.orEmpty(),
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (nextLabel != null) {
                Text(
                    stringResource(
                        R.string.song_next_chord,
                        displayChordName(nextLabel, capo, spelling),
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (currentShape != null) {
            val description = shapeDescription(currentShape)
            Fretboard(
                currentShape,
                emptyList(),
                Modifier
                    .height(diagramHeight)
                    .aspectRatio(FRETBOARD_RATIO)
                    .semantics { contentDescription = description },
            )
        }
    }
}

@Composable
private fun PracticeControls(
    speed: Float,
    capo: Int,
    suggestedCapo: Int,
    loop: SongLoop,
    hasRichChords: Boolean,
    showRich: Boolean,
    musicStartSeconds: Double?,
    onSkipIntro: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onCapoChange: (Int) -> Unit,
    onToggleLoop: () -> Unit,
    onClearLoop: () -> Unit,
    onToggleRich: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val speedText = formatSpeed(speed)
    val speedLabel = stringResource(R.string.song_speed_value, speedText)
    val speedDescription = stringResource(R.string.song_speed_action, speedText)
    val isSlowed = abs(speed - 1f) > 0.01f

    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            onClick = { onSpeedChange(nextSpeed(speed)) },
            shape = CircleShape,
            color = if (isSlowed) colors.primaryContainer else colors.surfaceVariant,
            contentColor = colors.onSurface,
        ) {
            Box(
                Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    speedLabel,
                    Modifier.clearAndSetSemantics { contentDescription = speedDescription },
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
        CapoStepper(capo, onCapoChange)
        LoopControl(loop, onToggleLoop, onClearLoop)
        if (hasRichChords) {
            val modeLabel = stringResource(
                if (showRich) R.string.song_chords_rich else R.string.song_chords_basic,
            )
            val modeDescription = stringResource(R.string.song_chords_mode_action, modeLabel)
            Surface(
                onClick = onToggleRich,
                shape = CircleShape,
                color = if (showRich) colors.primaryContainer else colors.surfaceVariant,
                contentColor = colors.onSurface,
            ) {
                Box(
                    Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        modeLabel,
                        Modifier.clearAndSetSemantics { contentDescription = modeDescription },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }
        }
        if (musicStartSeconds != null && musicStartSeconds >= 2.0) {
            Surface(
                onClick = onSkipIntro,
                shape = CircleShape,
                border = BorderStroke(1.dp, colors.primary),
                color = colors.surface,
                contentColor = colors.onSurface,
            ) {
                Box(
                    Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.song_skip_intro),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }
        }
        if (suggestedCapo > 0 && capo != suggestedCapo) {
            Surface(
                onClick = { onCapoChange(suggestedCapo) },
                shape = CircleShape,
                border = BorderStroke(1.dp, colors.primary),
                color = colors.surface,
                contentColor = colors.onSurface,
            ) {
                Box(
                    Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.song_capo_try, suggestedCapo),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun LoopControl(loop: SongLoop, onToggleLoop: () -> Unit, onClearLoop: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val start = loop.startSeconds
    val end = loop.endSeconds
    when {
        start == null -> Surface(
            onClick = onToggleLoop,
            shape = CircleShape,
            color = colors.surfaceVariant,
            contentColor = colors.onSurface,
        ) {
            Box(
                Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.song_loop_off),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }

        end == null -> Surface(
            shape = CircleShape,
            border = BorderStroke(1.dp, colors.primary),
            color = colors.surface,
            contentColor = colors.onSurface,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .heightIn(min = 40.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onToggleLoop)
                        .padding(start = 12.dp, end = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.song_loop_set_b, time(start)),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
                IconButton(onClick = onClearLoop, modifier = Modifier.size(40.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_clear),
                        stringResource(R.string.song_loop_clear),
                        Modifier.size(18.dp),
                    )
                }
            }
        }

        else -> Surface(
            shape = CircleShape,
            color = colors.primaryContainer,
            contentColor = colors.onSurface,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .heightIn(min = 40.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onToggleLoop)
                        .padding(start = 12.dp, end = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.song_loop_range, time(start), time(end)),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
                IconButton(onClick = onClearLoop, modifier = Modifier.size(40.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_clear),
                        stringResource(R.string.song_loop_clear),
                        Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LoopTimelineBar(loop: SongLoop, duration: Float) {
    val start = loop.startSeconds ?: return
    val end = loop.endSeconds
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(10.dp).padding(horizontal = 10.dp)) {
        val cy = size.height / 2f
        drawLine(
            color = colors.outlineVariant,
            start = Offset(0f, cy),
            end = Offset(size.width, cy),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
        val startX = (start.toFloat() / duration).coerceIn(0f, 1f) * size.width
        if (end != null && loop.isActive) {
            val endX = (end.toFloat() / duration).coerceIn(0f, 1f) * size.width
            drawLine(
                color = colors.primary,
                start = Offset(startX, cy),
                end = Offset(endX, cy),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(color = colors.primary, radius = 4.dp.toPx(), center = Offset(endX, cy))
        }
        drawCircle(color = colors.primary, radius = 4.dp.toPx(), center = Offset(startX, cy))
    }
}

@Composable
private fun CapoStepper(capo: Int, onCapoChange: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val lowerLabel = stringResource(R.string.song_capo_lower)
    val raiseLabel = stringResource(R.string.song_capo_raise)
    Surface(
        shape = CircleShape,
        color = if (capo > 0) colors.primaryContainer else colors.surfaceVariant,
        contentColor = colors.onSurface,
    ) {
        Row(
            Modifier.heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { onCapoChange(capo - 1) },
                enabled = capo > 0,
                modifier = Modifier.size(40.dp),
            ) {
                Text(
                    "\u2212",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = lowerLabel },
                )
            }
            Text(
                if (capo == 0) {
                    stringResource(R.string.song_capo_off)
                } else {
                    stringResource(R.string.song_capo_fret, capo)
                },
                Modifier.padding(horizontal = 2.dp),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
            IconButton(
                onClick = { onCapoChange(capo + 1) },
                enabled = capo < MAX_CAPO,
                modifier = Modifier.size(40.dp),
            ) {
                Text(
                    "+",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = raiseLabel },
                )
            }
        }
    }
}

@Composable
private fun PlaybackSlider(
    value: () -> Float,
    duration: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Slider(
        value = value(),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = 0f..duration,
    )
}

@Composable
private fun SampleNotice() {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.sample_notice), Modifier.padding(12.dp))
    }
}

@Composable
private fun RecentSongsSection(
    songs: List<RecentSong>,
    currentUri: String?,
    onOpen: (RecentSong) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.intro),
            Modifier.fillMaxWidth(),
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.song_recent_heading),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(songs, key = { it.uri }) { song ->
                RecentSongRow(
                    song = song,
                    isCurrent = song.uri == currentUri,
                    onOpen = onOpen,
                    onRemove = onRemove,
                )
            }
        }
    }
}

@Composable
private fun RecentSongsDialog(
    songs: List<RecentSong>,
    currentUri: String?,
    onOpen: (RecentSong) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.tuner_done)) }
        },
        title = { Text(stringResource(R.string.song_recent_heading)) },
        text = {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(songs, key = { it.uri }) { song ->
                    RecentSongRow(
                        song = song,
                        isCurrent = song.uri == currentUri,
                        onOpen = onOpen,
                        onRemove = onRemove,
                    )
                }
            }
        },
        containerColor = colors.surfaceContainer,
    )
}

@Composable
private fun RecentSongRow(
    song: RecentSong,
    isCurrent: Boolean,
    onOpen: (RecentSong) -> Unit,
    onRemove: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val details = buildList {
        add(time(song.seconds))
        if (song.capo > 0) add(stringResource(R.string.song_capo_fret, song.capo))
        if (abs(song.speed - 1f) > 0.01f) {
            add(stringResource(R.string.song_speed_value, formatSpeed(song.speed)))
        }
        if (song.isSample) add(stringResource(R.string.song_recent_sample))
    }.joinToString(" · ")
    Surface(
        selected = isCurrent,
        onClick = { onOpen(song) },
        shape = MaterialTheme.shapes.medium,
        color = if (isCurrent) colors.primaryContainer else colors.surfaceVariant,
        contentColor = colors.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 14.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    song.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    details,
                    color = if (isCurrent) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { onRemove(song.uri) }) {
                Icon(
                    painterResource(R.drawable.ic_clear),
                    stringResource(R.string.song_recent_remove, song.title),
                )
            }
        }
    }
}

@Composable
private fun ChordGrid(
    chords: List<ChordSegment>,
    current: Int,
    capo: Int,
    loop: SongLoop,
    spelling: Spelling,
    showRich: Boolean,
    onSeek: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val grid = rememberLazyGridState()
    LaunchedEffect(current) {
        val visible = grid.layoutInfo.visibleItemsInfo
        val inner = visible.filter {
            it.offset.y >= 0 && it.offset.y + it.size.height <= grid.layoutInfo.viewportEndOffset
        }
        if (current >= 0 && inner.none { it.index == current }) grid.animateScrollToItem(current)
    }
    val loopBorder = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(76.dp),
        state = grid,
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(chords, key = { index, _ -> index }) { index, segment ->
            val pointA = loop.startSeconds
            val inLoop = loop.containsSegment(segment)
            val hasPendingA = !loop.isActive &&
                pointA != null &&
                pointA >= segment.startSeconds &&
                pointA < segment.endSeconds
            Surface(
                selected = index == current,
                onClick = { onSeek(segment.startSeconds) },
                shape = MaterialTheme.shapes.small,
                color = with(MaterialTheme.colorScheme) {
                    if (index == current) primaryContainer else surfaceVariant
                },
                border = if (inLoop || hasPendingA) loopBorder else null,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.height(64.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        displayChordName(segment.label(showRich), capo, spelling),
                        Modifier.padding(horizontal = 4.dp),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(time(segment.startSeconds), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun ChordSegment.label(rich: Boolean): String = if (rich) richChord else chord

@Composable
private fun displayChordName(chord: String, capo: Int, spelling: Spelling): String =
    if (chord == NO_CHORD) {
        stringResource(R.string.no_chord)
    } else {
        transposeChordLabel(chord, capo, spelling)
    }

private fun nextSpeed(current: Float): Float {
    val index = PLAYBACK_SPEEDS.indexOfFirst { abs(it - current) < 0.01f }
    return if (index <= 0) PLAYBACK_SPEEDS.last() else PLAYBACK_SPEEDS[index - 1]
}

private fun formatSpeed(speed: Float): String = when {
    abs(speed - 1f) < 0.01f -> "1"
    abs(speed - 0.5f) < 0.01f -> "0.5"
    abs(speed - 0.75f) < 0.01f -> "0.75"
    abs(speed - 0.85f) < 0.01f -> "0.85"
    else -> String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
}

private fun time(seconds: Double): String = DateUtils.formatElapsedTime(seconds.toLong())

@Composable
private fun WaveformStrip(waveform: List<Float>, progress: () -> Float) {
    val colors = MaterialTheme.colorScheme
    val playedColor = colors.primary
    val idleColor = colors.onSurfaceVariant.copy(alpha = 0.35f)
    Canvas(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 10.dp)) {
        val count = waveform.size
        if (count == 0) return@Canvas
        val slotWidth = size.width / count
        val barWidth = (slotWidth * 0.62f).coerceIn(1.5.dp.toPx(), 4.dp.toPx())
        val cy = size.height / 2f
        val minHalf = 1.5.dp.toPx()
        val maxHalf = size.height / 2f
        val playedCount = (progress().coerceIn(0f, 1f) * count).toInt()
        for (i in 0 until count) {
            val amp = waveform[i].coerceIn(0f, 1f)
            val half = maxOf(minHalf, amp * maxHalf)
            val x = (i + 0.5f) * slotWidth
            drawLine(
                color = if (i <= playedCount) playedColor else idleColor,
                start = Offset(x, cy - half),
                end = Offset(x, cy + half),
                strokeWidth = barWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun SongMetadataCaption(song: SongState.Ready, capo: Int, spelling: Spelling) {
    val parts = buildList {
        when (song.source) {
            ChordSource.Online -> add(stringResource(R.string.song_source_online))
            ChordSource.OnDevice -> add(stringResource(R.string.song_source_on_device))
            ChordSource.Sample -> Unit
        }
        song.keyLabel?.takeIf { it.isNotBlank() }?.let { rawKey ->
            add(stringResource(R.string.song_meta_key, transposeChordLabel(rawKey, capo, spelling)))
        }
        song.bpm?.takeIf { it.isFinite() && it > 0.0 }?.let { bpm ->
            add(stringResource(R.string.song_meta_bpm, bpm.roundToInt()))
        }
    }
    if (parts.isEmpty()) return
    Text(
        parts.joinToString(" · "),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Preview(showBackground = true)
@Composable
private fun SongScreenPreview() {
    val chords = listOf("C", "G", "Am", NO_CHORD).mapIndexed { i, chord ->
        ChordSegment(i * 2.0, i * 2.0 + 2, chord)
    }
    KsaeToneTheme {
        SongScreen(
            state = SongState.Ready(
                title = "Preview song",
                seconds = 8.0,
                chords = chords,
                isSample = true,
            ),
            isPlaying = false,
            speed = 0.85f,
            capo = 0,
            loop = SongLoop(startSeconds = 2.0, endSeconds = 6.0),
            recentSongs = listOf(
                RecentSong(
                    uri = "content://preview/song",
                    title = "Preview song",
                    seconds = 8.0,
                    chords = chords,
                    isSample = true,
                    capo = 2,
                    speed = 0.85f,
                ),
            ),
            currentUri = "content://preview/song",
            spelling = Spelling.Sharps,
            analysisMode = AnalysisMode.Auto,
            position = { 2.5 },
            onChooseSong = {},
            onTogglePlay = {},
            onSeek = {},
            onSpeedChange = {},
            onCapoChange = {},
            onToggleLoop = {},
            onClearLoop = {},
            onOpenRecent = {},
            onRemoveRecent = {},
            onAnalysisModeChange = {},
            onSettingsClick = {},
        )
    }
}
