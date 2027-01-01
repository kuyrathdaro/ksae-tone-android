package com.ksaetone.app.tuner

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.ksaetone.app.R
import com.ksaetone.app.ui.theme.InTuneGreen
import com.ksaetone.app.ui.theme.OffTuneRed
import kotlin.math.roundToInt

/** The bubble stops half a semitone away from the note. */
private const val EDGE_CENTS = 50f

/** How many past readings the trail shows, which is about three seconds. */
const val TRAIL_LENGTH = 60

/** The time between two readings. */
private const val STEP_MILLIS = 50

/**
 * Shows how far a string is from its note, above a headstock that it is drawn over.
 *
 * A bubble with the distance in cents slides left when the string is flat and right when it is
 * sharp. The line in the middle is the note, and turns green with the bubble. A trail of the last
 * readings hangs from the bubble, so that the player sees where the pitch is heading. [trail]
 * holds them in cents, newest first, with null where nothing was heard.
 *
 * Everything ends at [height], where the headstock starts. A circle on the line names the string
 * to reach, which is [target], by its note in [tuning]. [hint] shows below the invitation to play.
 */
@Composable
fun PitchDisplay(
    reading: TunerReading?,
    trail: List<Float?>,
    target: GuitarString?,
    tuning: Tuning,
    hint: String?,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val isInTune = reading?.isInTune == true
    // In tune, the bubble rests on the line instead of trembling next to it.
    val cents by animateFloatAsState(
        reading?.cents?.toFloat()?.takeUnless { isInTune } ?: 0f,
        label = "bubble",
    )
    // Moves the trail evenly from one reading to the next.
    val flow = remember { Animatable(1f) }
    LaunchedEffect(trail) {
        flow.snapTo(0f)
        flow.animateTo(1f, tween(STEP_MILLIS, easing = LinearEasing))
    }

    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val numberStyle = MaterialTheme.typography.titleMedium.copy(
        fontWeight = FontWeight.Bold,
        // Keeps the sign in front of the number in every language.
        textDirection = TextDirection.Ltr,
    )
    val number = reading?.let { measurer.measure(signed(it.cents), numberStyle) }
    val label = stringResource(
        when {
            reading == null -> R.string.tuner_play_a_string
            isInTune -> R.string.tuner_in_tune
            reading.cents < 0 -> R.string.tuner_tune_up
            else -> R.string.tuner_tune_down
        }
    )
    val description = when {
        reading == null || isInTune -> label
        reading.cents < 0 -> stringResource(R.string.tuner_too_low)
        else -> stringResource(R.string.tuner_too_high)
    }
    val labelText = measurer.measure(label, MaterialTheme.typography.labelLarge)
    val flat = measurer.measure("\u266D", MaterialTheme.typography.titleLarge)
    val sharp = measurer.measure("\u266F", MaterialTheme.typography.titleLarge)
    val noteText = target?.let { measurer.measure(noteName(it, tuning), numberStyle) }
    val hintText = hint?.let { measurer.measure(it, MaterialTheme.typography.bodyMedium) }
    val color = if (isInTune) InTuneGreen else OffTuneRed

    Canvas(
        modifier.semantics {
            contentDescription = description
            liveRegion = LiveRegionMode.Polite
        }
    ) {
        val radius = 24.dp.toPx()
        val bubbleY = 44.dp.toPx()
        val end = height.toPx()
        val reach = size.width / 2 - radius - 12.dp.toPx()

        fun xOf(cents: Float) =
            center.x + cents.coerceIn(-EDGE_CENTS, EDGE_CENTS) / EDGE_CENTS * reach

        drawGrid(colors.outlineVariant, end)
        val signInset = 24.dp.toPx()
        drawCentered(flat, colors.onSurfaceVariant, Offset(signInset, signInset))
        drawCentered(sharp, colors.onSurfaceVariant, Offset(size.width - signInset, signInset))

        val line = if (isInTune) InTuneGreen else colors.outline
        drawLine(
            line,
            Offset(center.x, 0f),
            Offset(center.x, end),
            strokeWidth = (if (isInTune) 3.dp else 1.5.dp).toPx(),
        )

        val x = xOf(cents)
        val step = (end - bubbleY) / (TRAIL_LENGTH - 1)
        drawPath(
            trailPath(trail, Offset(x, bubbleY), step, flow.value, ::xOf),
            Brush.verticalGradient(
                0.6f to color,
                1f to color.copy(alpha = 0f),
                startY = bubbleY,
                endY = end,
            ),
            style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        if (noteText != null) {
            val noteRadius = 22.dp.toPx()
            val middle = Offset(center.x, end - noteRadius - 10.dp.toPx())
            drawCircle(colors.background, noteRadius, middle)
            drawCircle(line, noteRadius, middle, style = Stroke(2.dp.toPx()))
            drawCentered(noteText, colors.onSurface, middle)
        }

        if (reading == null || number == null) {
            drawLabel(labelText, colors.surfaceVariant, colors.onSurface, center.x, bubbleY)
            if (hintText != null) {
                val y = bubbleY + 32.dp.toPx()
                // Interrupts the line, which would run through the words.
                drawLabel(hintText, colors.background, colors.onSurfaceVariant, center.x, y)
            }
            return@Canvas
        }
        val bubble = Offset(x, bubbleY)
        val space = radius + 10.dp.toPx() + labelText.size.width / 2 + LABEL_PADDING.toPx()
        // On the outer side, so that it does not cover the line, unless there is no room.
        val outward = if (x < center.x) -1 else 1
        val hasRoom = x + outward * (space + labelText.size.width / 2 + LABEL_PADDING.toPx()) in
            0f..size.width
        drawLabel(
            labelText,
            colors.surfaceVariant,
            colors.onSurface,
            x + (if (hasRoom) outward else -outward) * space,
            bubbleY,
        )
        if (isInTune) {
            drawCircle(InTuneGreen, radius, bubble)
            drawCheck(bubble, radius * 0.85f, Color.White)
        } else {
            val pointer = Path().apply {
                moveTo(x - 6.dp.toPx(), bubbleY + radius)
                lineTo(x + 6.dp.toPx(), bubbleY + radius)
                lineTo(x, bubbleY + radius + 8.dp.toPx())
                close()
            }
            drawPath(pointer, OffTuneRed)
            drawCircle(colors.background, radius, bubble)
            drawCircle(OffTuneRed, radius, bubble, style = Stroke(3.dp.toPx()))
            drawCentered(number, colors.onSurface, bubble)
        }
    }
}

private val LABEL_PADDING = 10.dp

/** A curve from [start] through the older readings, each one [step] further down. */
private fun trailPath(
    trail: List<Float?>,
    start: Offset,
    step: Float,
    flow: Float,
    xOf: (Float) -> Float,
) = Path().apply {
    var previous: Offset? = null
    trail.forEachIndexed { index, cents ->
        val point = when {
            cents == null -> null
            index == 0 -> start
            else -> Offset(xOf(cents), start.y + (index - 1 + flow) * step)
        }
        val from = previous
        if (point != null && from == null) {
            moveTo(point.x, point.y)
        } else if (point != null && from != null) {
            val middle = (from + point) / 2f
            quadraticTo(from.x, from.y, middle.x, middle.y)
        }
        previous = point
    }
}

/** Squares that grow fainter towards [height]. */
private fun DrawScope.drawGrid(color: Color, height: Float) {
    val cell = 24.dp.toPx()
    val fade = Brush.verticalGradient(
        0f to color.copy(alpha = 0.55f),
        0.6f to color.copy(alpha = 0.4f),
        1f to color.copy(alpha = 0f),
        endY = height,
    )
    val columns = (center.x / cell).toInt()
    for (column in -columns..columns) {
        val x = center.x + column * cell
        drawLine(fade, Offset(x, 0f), Offset(x, height))
    }
    for (row in 1..(height / cell).toInt()) {
        drawLine(fade, Offset(0f, row * cell), Offset(size.width, row * cell))
    }
}

private fun DrawScope.drawLabel(
    text: TextLayoutResult,
    background: Color,
    color: Color,
    x: Float,
    y: Float,
) {
    val box = Size(text.size.width + 2 * LABEL_PADDING.toPx(), text.size.height + 10.dp.toPx())
    drawRoundRect(
        background,
        Offset(x - box.width / 2, y - box.height / 2),
        box,
        CornerRadius(box.height / 2),
    )
    drawCentered(text, color, Offset(x, y))
}

/** The letter with its octave raised, such as E with a small 4. */
private fun noteName(string: GuitarString, tuning: Tuning) = buildAnnotatedString {
    append(tuning.letter(string))
    withStyle(SpanStyle(fontSize = 0.7.em, baselineShift = BaselineShift.Superscript)) {
        append("${tuning.octave(string)}")
    }
}

private fun signed(cents: Double): String {
    val rounded = cents.roundToInt()
    return if (rounded > 0) "+$rounded" else "$rounded"
}

private fun DrawScope.drawCentered(text: TextLayoutResult, color: Color, middle: Offset) =
    drawText(text, color, middle - Offset(text.size.width / 2f, text.size.height / 2f))

/** A check mark that fits in a circle of [radius] around [middle]. */
internal fun DrawScope.drawCheck(middle: Offset, radius: Float, color: Color) {
    val check = Path().apply {
        moveTo(middle.x - radius * 0.48f, middle.y + radius * 0.02f)
        lineTo(middle.x - radius * 0.12f, middle.y + radius * 0.4f)
        lineTo(middle.x + radius * 0.5f, middle.y - radius * 0.36f)
    }
    drawPath(
        check,
        color,
        style = Stroke(radius * 0.26f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}
