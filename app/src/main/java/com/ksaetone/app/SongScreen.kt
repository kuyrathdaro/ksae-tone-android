package com.ksaetone.app

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Button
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ksaetone.app.audio.MAX_SONG_MINUTES
import com.ksaetone.app.chords.ChordSegment
import com.ksaetone.app.chords.NO_CHORD
import com.ksaetone.app.chords.indexAt
import com.ksaetone.app.tuner.SettingsButton
import com.ksaetone.app.ui.theme.KsaeToneTheme
import kotlinx.coroutines.delay

@Composable
fun SongScreen(
    state: SongState,
    isPlaying: Boolean,
    position: () -> Double,
    onChooseSong: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Double) -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Lines up with the gear of the other tabs, closer to the edge than the rest.
        SettingsButton(
            onSettingsClick,
            Modifier.align(Alignment.End).padding(top = 8.dp).offset(x = 12.dp),
        )
        when (state) {
            SongState.Empty -> Message(stringResource(R.string.intro), Modifier.weight(1f))

            is SongState.Analyzing -> {
                Message(stringResource(R.string.analyzing, state.title), Modifier.weight(1f))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            is SongState.Failed ->
                Message(stringResource(state.message, MAX_SONG_MINUTES), Modifier.weight(1f))

            is SongState.Ready ->
                Song(state, isPlaying, position, onTogglePlay, onSeek, Modifier.weight(1f))
        }
        OutlinedButton(onClick = onChooseSong) { Text(stringResource(R.string.choose_song)) }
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
    position: () -> Double,
    onTogglePlay: () -> Unit,
    onSeek: (Double) -> Unit,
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

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            song.title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (song.isSample) SampleNotice()
        Text(
            song.chords.getOrNull(current)?.let { chordName(it.chord) }.orEmpty(),
            style = MaterialTheme.typography.displayLarge,
        )
        ChordGrid(song.chords, current, seek, Modifier.weight(1f))
        PlaybackSlider(
            value = { (dragged ?: seconds.toFloat()).coerceIn(0f, duration) },
            duration = duration,
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let { seek(it.toDouble()) }
                dragged = null
            },
        )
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
                    Text(chordName(segment.chord), style = MaterialTheme.typography.titleMedium)
                    Text(time(segment.startSeconds), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun chordName(chord: String) =
    if (chord == NO_CHORD) stringResource(R.string.no_chord) else chord

private fun time(seconds: Double): String = DateUtils.formatElapsedTime(seconds.toLong())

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
            position = { 2.5 },
            onChooseSong = {},
            onTogglePlay = {},
            onSeek = {},
            onSettingsClick = {},
        )
    }
}
