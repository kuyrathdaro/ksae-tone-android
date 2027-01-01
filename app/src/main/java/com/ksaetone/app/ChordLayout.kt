package com.ksaetone.app

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ksaetone.app.chords.ChordCheck
import com.ksaetone.app.chords.ChordShape
import com.ksaetone.app.chords.FRETBOARD_RATIO
import com.ksaetone.app.chords.Fretboard
import com.ksaetone.app.chords.GuitarChord
import com.ksaetone.app.chords.MUTED
import com.ksaetone.app.chords.StringResult
import com.ksaetone.app.chords.shapes

/** The [shapes] of one chord to swipe through, and the page that is open. */
internal class ShapePages(val shapes: List<ChordShape>, val pager: PagerState) {
    val current: ChordShape get() = shapes[pager.currentPage]
}

/** Another [chord] starts at its easiest shape again. */
@Composable
internal fun rememberShapePages(chord: GuitarChord): ShapePages = key(chord) {
    val shapes = remember { chord.shapes() }
    val pager = rememberPagerState { shapes.size }
    remember { ShapePages(shapes, pager) }
}

/**
 * Lays out a page about one chord: [picker] above the neck, and [bottom] below it. The neck gets
 * all the space that is left.
 */
@Composable
internal fun ChordLayout(
    pages: ShapePages,
    check: ChordCheck?,
    modifier: Modifier = Modifier,
    picker: @Composable () -> Unit,
    bottom: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) {
            Row {
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    picker()
                    bottom()
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Necks(pages, check, Modifier.weight(1f).fillMaxWidth())
                    ShapeDots(pages)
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
                picker()
                val neckHeight = if (isShort) Modifier.height(260.dp) else Modifier.weight(1f)
                Necks(pages, check, neckHeight.fillMaxWidth())
                ShapeDots(pages)
                bottom()
            }
        }
    }
}

private val SHORT_SCREEN = 490.dp

@Composable
private fun Necks(pages: ShapePages, check: ChordCheck?, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val sideSpace = maxWidth * SIDE_SPACE
        // Otherwise the old pager would look for a shape that the new chord may not have.
        key(pages) {
            HorizontalPager(pages.pager, Modifier.fillMaxSize()) { page ->
                val shape = pages.shapes[page]
                val description = shapeDescription(shape)
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Fretboard(
                        shape,
                        stringResults(shape, check?.takeIf { it.shape == shape }),
                        Modifier
                            // Leaves the same space on both sides, however wide the screen is.
                            .padding(horizontal = sideSpace)
                            .aspectRatio(FRETBOARD_RATIO)
                            .semantics { contentDescription = description },
                    )
                }
            }
        }
    }
}

/** The part of the width that stays empty on each side of the neck. */
private const val SIDE_SPACE = 0.16f

/** A dot for every shape. Screen readers say where on the neck the one on the screen is. */
@Composable
private fun ShapeDots(pages: ShapePages) {
    val shape = pages.current
    val place = if (shape.hasOpenStrings) {
        stringResource(R.string.chords_open)
    } else {
        stringResource(ordinalFret(shape.position), shape.position)
    }
    val description = if (pages.shapes.size == 1) {
        place
    } else {
        stringResource(
            R.string.chords_place, place, pages.pager.currentPage + 1, pages.shapes.size,
        )
    }
    val colors = MaterialTheme.colorScheme
    Row(
        // As high without dots, so that the neck stays the same size.
        Modifier.fillMaxWidth().height(24.dp).semantics {
            contentDescription = description
            liveRegion = LiveRegionMode.Polite
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pages.shapes.size > 1) for (other in pages.shapes) {
            val color = if (other == shape) colors.primary else colors.outlineVariant
            Box(Modifier.size(8.dp).background(color, CircleShape))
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

internal fun stringResults(shape: ChordShape, check: ChordCheck?): List<StringResult?> =
    shape.notes().map { note ->
        when {
            check == null || note == null -> null
            note % 12 in check.missing -> StringResult.NotHeard
            else -> StringResult.Heard
        }
    }

/** Reads the diagram out for people who cannot see it. */
@Composable
internal fun shapeDescription(shape: ChordShape): String {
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
