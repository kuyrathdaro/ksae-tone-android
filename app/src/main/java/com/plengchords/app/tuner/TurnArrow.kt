package com.plengchords.app.tuner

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
import com.plengchords.app.ui.theme.Ink
import com.plengchords.app.ui.theme.OffTuneRed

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

/**
 * Draws a straight arrow that slides over the [peg] the way its front should move, up or down.
 * [turn] is how far it has come, from 0 to 1. It grows at the start and shrinks away at the end.
 */
internal fun DrawScope.drawTurnArrow(peg: Offset, isUp: Boolean, turn: Float) {
    val grown = minOf(1f, turn / 0.15f, (1 - turn) / 0.15f)
    val eased = turn * turn * (3 - 2 * turn)
    val direction = if (isUp) -1 else 1
    val middle = peg + Offset(0f, direction * (eased - 0.5f) * 12f)

    fun Path.to(across: Float, along: Float) =
        lineTo(middle.x + across * grown, middle.y + direction * along * grown)

    val arrow = Path().apply {
        moveTo(middle.x, middle.y + direction * 20f * grown)
        to(10f, 7f)
        to(3f, 7f)
        to(3f, -18f)
        to(-3f, -18f)
        to(-3f, 7f)
        to(-10f, 7f)
        close()
    }
    // The wide strokes round the corners. The dark one sets the arrow off from the white peg.
    drawPath(arrow, Ink, style = Stroke(9f * grown, join = StrokeJoin.Round))
    drawPath(arrow, OffTuneRed, style = Stroke(5f * grown, join = StrokeJoin.Round))
    drawPath(arrow, OffTuneRed)
}
