package com.ksaetone.app.tuner

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.graphics.graphicsLayer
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
    val centsState = animateFloatAsState(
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
    val typography = MaterialTheme.typography
    val measurer = rememberTextMeasurer()
    val numberStyle = remember(typography.titleMedium) {
        typography.titleMedium.copy(
            fontWeight = FontWeight.Bold,
            // Keeps the sign in front of the number in every language.
            textDirection = TextDirection.Ltr,
        )
    }
    val roundedCents = reading?.cents?.roundToInt()
    val number = remember(measurer, roundedCents, numberStyle) {
        roundedCents?.let { measurer.measure(signed(it), numberStyle) }
    }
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
    val labelText = remember(measurer, label, typography.labelLarge) {
        measurer.measure(label, typography.labelLarge)
    }
    val flat = remember(measurer, typography.titleLarge) {
        measurer.measure("\u266D", typography.titleLarge)
    }
    val sharp = remember(measurer, typography.titleLarge) {
        measurer.measure("\u266F", typography.titleLarge)
    }
    val noteText = remember(measurer, target, tuning, numberStyle) {
        target?.let { measurer.measure(noteName(it, tuning), numberStyle) }
    }
    val hintText = remember(measurer, hint, typography.bodyMedium) {
        hint?.let { measurer.measure(it, typography.bodyMedium) }
    }

    val currentReading = rememberUpdatedState(reading)
    val currentTrail = rememberUpdatedState(trail)
    val currentIsInTune = rememberUpdatedState(isInTune)
    val currentNumber = rememberUpdatedState(number)
    val currentLabel = rememberUpdatedState(labelText)
    val currentFlat = rememberUpdatedState(flat)
    val currentSharp = rememberUpdatedState(sharp)
    val currentNote = rememberUpdatedState(noteText)
    val currentHint = rememberUpdatedState(hintText)

    val trailPath = remember { Path() }
    val pointerPath = remember { Path() }
    val checkPath = remember { Path() }

    Spacer(
        modifier
            .semantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            }
            .graphicsLayer()
            .drawWithCache {
                val centerX = size.width / 2f
                val radius = 24.dp.toPx()
                val bubbleY = 44.dp.toPx()
                val end = height.toPx()
                val reach = centerX - radius - 12.dp.toPx()
                val signInset = 24.dp.toPx()
                val step = (end - bubbleY) / (TRAIL_LENGTH - 1)
                val noteRadius = 22.dp.toPx()
                val noteCenter = Offset(centerX, end - noteRadius - 10.dp.toPx())
                val hintY = bubbleY + 32.dp.toPx()
                val labelPadding = LABEL_PADDING.toPx()
                val labelVerticalPadding = 10.dp.toPx()
                val labelGap = 10.dp.toPx()
                val pointerHalfWidth = 6.dp.toPx()
                val pointerLength = 8.dp.toPx()

                val cell = 24.dp.toPx()
                val gridPath = Path().apply {
                    val columns = (centerX / cell).toInt()
                    for (column in -columns..columns) {
                        val x = centerX + column * cell
                        moveTo(x, 0f)
                        lineTo(x, end)
                    }
                    for (row in 1..(end / cell).toInt()) {
                        val y = row * cell
                        moveTo(0f, y)
                        lineTo(size.width, y)
                    }
                }
                val gridColor = colors.outlineVariant
                val gridBrush = Brush.verticalGradient(
                    0f to gridColor.copy(alpha = 0.55f),
                    0.6f to gridColor.copy(alpha = 0.4f),
                    1f to gridColor.copy(alpha = 0f),
                    endY = end,
                )
                val gridStroke = Stroke(width = Stroke.HairlineWidth)
                val redTrailBrush = Brush.verticalGradient(
                    0.6f to OffTuneRed,
                    1f to OffTuneRed.copy(alpha = 0f),
                    startY = bubbleY,
                    endY = end,
                )
                val greenTrailBrush = Brush.verticalGradient(
                    0.6f to InTuneGreen,
                    1f to InTuneGreen.copy(alpha = 0f),
                    startY = bubbleY,
                    endY = end,
                )
                val trailStroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val inTuneLineWidth = 3.dp.toPx()
                val offTuneLineWidth = 1.5.dp.toPx()
                val noteStroke = Stroke(2.dp.toPx())
                val bubbleStroke = Stroke(3.dp.toPx())

                fun xOf(cents: Float) =
                    centerX + cents.coerceIn(-EDGE_CENTS, EDGE_CENTS) / EDGE_CENTS * reach

                onDrawBehind {
                    val activeReading = currentReading.value
                    val activeTrail = currentTrail.value
                    val activeInTune = currentIsInTune.value
                    val activeNumber = currentNumber.value
                    val activeLabel = currentLabel.value
                    val activeNote = currentNote.value
                    val activeHint = currentHint.value

                    drawPath(gridPath, gridBrush, style = gridStroke)
                    drawCentered(currentFlat.value, colors.onSurfaceVariant, Offset(signInset, signInset))
                    drawCentered(
                        currentSharp.value,
                        colors.onSurfaceVariant,
                        Offset(size.width - signInset, signInset),
                    )

                    val line = if (activeInTune) InTuneGreen else colors.outline
                    drawLine(
                        line,
                        Offset(centerX, 0f),
                        Offset(centerX, end),
                        strokeWidth = if (activeInTune) inTuneLineWidth else offTuneLineWidth,
                    )

                    val x = xOf(centsState.value)
                    buildTrailPath(trailPath, activeTrail, Offset(x, bubbleY), step, flow.value, ::xOf)
                    drawPath(
                        trailPath,
                        if (activeInTune) greenTrailBrush else redTrailBrush,
                        style = trailStroke,
                    )

                    if (activeNote != null) {
                        drawCircle(colors.background, noteRadius, noteCenter)
                        drawCircle(line, noteRadius, noteCenter, style = noteStroke)
                        drawCentered(activeNote, colors.onSurface, noteCenter)
                    }

                    if (activeReading == null || activeNumber == null) {
                        drawLabel(
                            activeLabel,
                            colors.surfaceVariant,
                            colors.onSurface,
                            centerX,
                            bubbleY,
                            labelPadding,
                            labelVerticalPadding,
                        )
                        if (activeHint != null) {
                            // Interrupts the line, which would run through the words.
                            drawLabel(
                                activeHint,
                                colors.background,
                                colors.onSurfaceVariant,
                                centerX,
                                hintY,
                                labelPadding,
                                labelVerticalPadding,
                            )
                        }
                        return@onDrawBehind
                    }
                    val bubble = Offset(x, bubbleY)
                    val space = radius + labelGap + activeLabel.size.width / 2 + labelPadding
                    // On the outer side, so that it does not cover the line, unless there is no room.
                    val outward = if (x < centerX) -1 else 1
                    val hasRoom = x + outward * (space + activeLabel.size.width / 2 + labelPadding) in
                        0f..size.width
                    drawLabel(
                        activeLabel,
                        colors.surfaceVariant,
                        colors.onSurface,
                        x + (if (hasRoom) outward else -outward) * space,
                        bubbleY,
                        labelPadding,
                        labelVerticalPadding,
                    )
                    if (activeInTune) {
                        drawCircle(InTuneGreen, radius, bubble)
                        drawCheck(bubble, radius * 0.85f, Color.White, checkPath)
                    } else {
                        pointerPath.reset()
                        pointerPath.moveTo(x - pointerHalfWidth, bubbleY + radius)
                        pointerPath.lineTo(x + pointerHalfWidth, bubbleY + radius)
                        pointerPath.lineTo(x, bubbleY + radius + pointerLength)
                        pointerPath.close()
                        drawPath(pointerPath, OffTuneRed)
                        drawCircle(colors.background, radius, bubble)
                        drawCircle(OffTuneRed, radius, bubble, style = bubbleStroke)
                        drawCentered(activeNumber, colors.onSurface, bubble)
                    }
                }
            }
    )
}

private val LABEL_PADDING = 10.dp

/** A curve from [start] through the older readings, each one [step] further down. */
private fun buildTrailPath(
    path: Path,
    trail: List<Float?>,
    start: Offset,
    step: Float,
    flow: Float,
    xOf: (Float) -> Float,
) {
    path.reset()
    var previous: Offset? = null
    trail.forEachIndexed { index, cents ->
        val point = when {
            cents == null -> null
            index == 0 -> start
            else -> Offset(xOf(cents), start.y + (index - 1 + flow) * step)
        }
        val from = previous
        if (point != null && from == null) {
            path.moveTo(point.x, point.y)
        } else if (point != null && from != null) {
            val middle = (from + point) / 2f
            path.quadraticTo(from.x, from.y, middle.x, middle.y)
        }
        previous = point
    }
}

private fun DrawScope.drawLabel(
    text: TextLayoutResult,
    background: Color,
    color: Color,
    x: Float,
    y: Float,
    horizontalPadding: Float,
    verticalPadding: Float,
) {
    val box = Size(text.size.width + 2 * horizontalPadding, text.size.height + verticalPadding)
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

private fun signed(cents: Int): String = if (cents > 0) "+$cents" else "$cents"

private fun DrawScope.drawCentered(text: TextLayoutResult, color: Color, middle: Offset) =
    drawText(text, color, middle - Offset(text.size.width / 2f, text.size.height / 2f))

/** A check mark that fits in a circle of [radius] around [middle]. */
internal fun DrawScope.drawCheck(
    middle: Offset,
    radius: Float,
    color: Color,
    path: Path = Path(),
) {
    path.reset()
    path.moveTo(middle.x - radius * 0.48f, middle.y + radius * 0.02f)
    path.lineTo(middle.x - radius * 0.12f, middle.y + radius * 0.4f)
    path.lineTo(middle.x + radius * 0.5f, middle.y - radius * 0.36f)
    drawPath(
        path,
        color,
        style = Stroke(radius * 0.26f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}
