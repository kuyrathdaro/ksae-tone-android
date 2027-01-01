package com.ksaetone.app.tuner

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.util.lerp
import com.ksaetone.app.ui.theme.Ink
import com.ksaetone.app.ui.theme.OffTuneRed
import kotlin.math.cos
import kotlin.math.sin

/**
 * Runs from 0 to 1 again and again, once for each half turn of the peg. It starts half way, where
 * it stays when animations are turned off.
 */
@Composable
internal fun rememberTurn(): () -> Float {
    val progress = rememberInfiniteTransition(label = "turn").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1500, easing = LinearEasing)),
        label = "turn",
    )
    return { (progress.value + 0.5f) % 1f }
}

/** The middle line of the arrow, as an oval around the peg, and how far it goes up and down. */
private const val RADIUS_X = 18f
private const val RADIUS_Y = 22f
private const val TAIL_ANGLE = -1.35f
private const val HEAD_ANGLE = 0.95f
private const val TIP_ANGLE = 0.6f
private const val STEPS = 24

/**
 * Draws a curved arrow around the outside of a peg with its middle at [peg], in the direction that
 * the peg should turn, up or down. Its head runs around first and its tail follows. [turn] is how
 * far they have come, from 0 to 1, with the whole arrow showing half way.
 */
internal fun DrawScope.drawTurnArrow(
    peg: Offset,
    isOnLeft: Boolean,
    isUp: Boolean,
    turn: Float,
    path: Path = Path(),
) {
    val outward = if (isOnLeft) -1 else 1
    val direction = if (isUp) -1 else 1
    val size = minOf(1f, turn / 0.1f, (1 - turn) / 0.1f)
    val head = lerp(TAIL_ANGLE, HEAD_ANGLE, ease(turn / 0.45f))
    val tail = lerp(TAIL_ANGLE, HEAD_ANGLE, ease((turn - 0.6f) / 0.4f))

    /** A point at [angle], 0 being furthest from the headstock, and [aside] of the middle line. */
    fun pointAt(angle: Float, aside: Float = 0f) = peg + Offset(
        outward * ((RADIUS_X + aside) * cos(angle) - 3f),
        direction * (RADIUS_Y + aside) * sin(angle),
    )

    path.reset()
    fun to(point: Offset) = path.lineTo(point.x, point.y)
    val start = pointAt(tail)
    path.moveTo(start.x, start.y)
    // Out along one side, which gets wider towards the head, and back along the other.
    for (step in 1..STEPS) {
        val part = step / STEPS.toFloat()
        to(pointAt(lerp(tail, head, part), 3.2f * part * size))
    }
    to(pointAt(head, 7.5f * size))
    to(pointAt(head + TIP_ANGLE * size))
    to(pointAt(head, -7.5f * size))
    for (step in STEPS downTo 1) {
        val part = step / STEPS.toFloat()
        to(pointAt(lerp(tail, head, part), -3.2f * part * size))
    }
    path.close()
    // The wide strokes round the corners. The dark one sets the arrow off from the white peg.
    drawPath(path, Ink, style = Stroke(5.5f * size, join = StrokeJoin.Round))
    drawPath(path, OffTuneRed, style = Stroke(2f * size, join = StrokeJoin.Round))
    drawPath(path, OffTuneRed)
}

/** Speeds up and slows down like a hand, from 0 to 1. */
internal fun ease(progress: Float): Float {
    val part = progress.coerceIn(0f, 1f)
    return part * part * (3 - 2 * part)
}
