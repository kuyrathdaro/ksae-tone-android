package com.ksaetone.app

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import kotlinx.coroutines.delay

@Composable
fun SongScreen(
    state: SongState,
    isPlaying: Boolean,
    speed: Float,
    capo: Int,
    spelling: Spelling,
    analysisMode: AnalysisMode,
    position: () -> Double,
    onChooseSong: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Double) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onCapoChange: (Int) -> Unit,
    onAnalysisModeChange: (AnalysisMode) -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
            SongState.Empty -> Message(stringResource(R.string.intro), Modifier.weight(1f))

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
                spelling = spelling,
                position = position,
                onTogglePlay = onTogglePlay,
                onSeek = onSeek,
                onSpeedChange = onSpeedChange,
                onCapoChange = onCapoChange,
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedButton(onClick = onChooseSong) { Text(stringResource(R.string.choose_song)) }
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
    spelling: Spelling,
    position: () -> Double,
    onTogglePlay: () -> Unit,
    onSeek: (Double) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onCapoChange: (Int) -> Unit,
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
        PlaybackSlider(
            value = { (dragged ?: seconds.toFloat()).coerceIn(0f, duration) },
            duration = duration,
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let { seek(it.toDouble()) }
                dragged = null
            },
        )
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
                    if (song.isSample) SampleNotice() else ChordSourceCaption(song.source)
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
                        hasRichChords = hasRichChords,
                        showRich = useRich,
                        onSpeedChange = onSpeedChange,
                        onCapoChange = onCapoChange,
                        onToggleRich = { showRich = !showRich },
                    )
                    slider()
                    playbackRow()
                }
                ChordGrid(
                    song.chords,
                    current,
                    capo,
                    spelling,
                    useRich,
                    seek,
                    Modifier.weight(1f).fillMaxHeight(),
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
                if (song.isSample) SampleNotice() else ChordSourceCaption(song.source)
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
                    hasRichChords = hasRichChords,
                    showRich = useRich,
                    onSpeedChange = onSpeedChange,
                    onCapoChange = onCapoChange,
                    onToggleRich = { showRich = !showRich },
                )
                val gridModifier = if (isShort) Modifier.height(156.dp) else Modifier.weight(1f)
                ChordGrid(song.chords, current, capo, spelling, useRich, seek, gridModifier)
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
    hasRichChords: Boolean,
    showRich: Boolean,
    onSpeedChange: (Float) -> Unit,
    onCapoChange: (Int) -> Unit,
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
private fun ChordGrid(
    chords: List<ChordSegment>,
    current: Int,
    capo: Int,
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
    LazyVerticalGrid(
        columns = GridCells.Adaptive(76.dp),
        state = grid,
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(chords, key = { index, _ -> index }) { index, segment ->
            Surface(
                selected = index == current,
                onClick = { onSeek(segment.startSeconds) },
                shape = MaterialTheme.shapes.small,
                color = with(MaterialTheme.colorScheme) {
                    if (index == current) primaryContainer else surfaceVariant
                },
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
private fun ChordSourceCaption(source: ChordSource) {
    val label = when (source) {
        ChordSource.Online -> R.string.song_source_online
        ChordSource.OnDevice -> R.string.song_source_on_device
        ChordSource.Sample -> return
    }
    Text(
        stringResource(label),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
    )
}

@Preview(showBackground = true)
@Composable
private fun SongScreenPreview() {
    KsaeToneTheme {
        SongScreen(
            state = SongState.Ready(
                title = "Preview song",
                seconds = 8.0,
                chords = listOf("C", "G", "Am", NO_CHORD).mapIndexed { i, chord ->
                    ChordSegment(i * 2.0, i * 2.0 + 2, chord)
                },
                isSample = true,
            ),
            isPlaying = false,
            speed = 0.85f,
            capo = 0,
            spelling = Spelling.Sharps,
            analysisMode = AnalysisMode.Auto,
            position = { 2.5 },
            onChooseSong = {},
            onTogglePlay = {},
            onSeek = {},
            onSpeedChange = {},
            onCapoChange = {},
            onAnalysisModeChange = {},
            onSettingsClick = {},
        )
    }
}
