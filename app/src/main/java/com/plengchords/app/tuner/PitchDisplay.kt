package com.plengchords.app.tuner

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.plengchords.app.R
import com.plengchords.app.ui.theme.InTuneGreen
import kotlin.math.abs
import kotlin.math.roundToInt

/** The display ends half a semitone away from the note. */
private const val EDGE_CENTS = 50f

/** How many past readings the trail shows, which is about three seconds. */
const val TRAIL_LENGTH = 60

/**
 * A needle that moves left when the string is flat and right when it is sharp, with the distance
 * in cents on top. Below it runs a trail of the last readings, so that the player sees where the
 * pitch is heading. [trail] holds them in cents, newest first, with null where nothing was heard.
 */
@Composable
fun PitchDisplay(reading: TunerReading?, trail: List<Float?>, modifier: Modifier = Modifier) {
    val cents by animateFloatAsState(reading?.cents?.toFloat() ?: 0f, label = "needle")
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.titleMedium.copy(
        fontWeight = FontWeight.Bold,
        // Keeps the sign in front of the number in every language.
        textDirection = TextDirection.Ltr,
    )
    val number = reading?.let { measurer.measure(signed(it.cents), style) }
    val flat = measurer.measure("\u266D", style)
    val sharp = measurer.measure("\u266F", style)
    val description =
        reading?.let { stringResource(R.string.tuner_cents, it.cents.roundToInt()) }.orEmpty()
    val needle = when {
        reading == null -> colors.outlineVariant
        reading.isInTune -> InTuneGreen
        else -> colors.primary
    }

    Canvas(modifier.semantics { contentDescription = description }) {
        val bubble = 36.dp.toPx()
        val needleEnd = size.height * 0.55f
        // Room for the bubble at both ends.
        val reach = size.width / 2 - bubble

        fun xOf(cents: Float) =
            center.x + cents.coerceIn(-EDGE_CENTS, EDGE_CENTS) / EDGE_CENTS * reach

        val zone = xOf(TunerReading.IN_TUNE_CENTS.toFloat()) - center.x
        drawRoundRect(
            colors.surfaceVariant.copy(alpha = 0.5f),
            cornerRadius = CornerRadius(bubble / 2),
        )
        drawRect(
            InTuneGreen.copy(alpha = 0.25f),
            Offset(center.x - zone, 0f),
            Size(2 * zone, size.height),
        )
        for (tick in -50..50 step 10) {
            drawLine(
                if (tick == 0) InTuneGreen else colors.outlineVariant,
                Offset(xOf(tick.toFloat()), bubble),
                Offset(xOf(tick.toFloat()), size.height),
                strokeWidth = (if (tick == 0) 2.dp else 1.dp).toPx(),
            )
        }
        for ((sign, x) in listOf(flat to bubble / 2, sharp to size.width - bubble / 2)) {
            drawCentered(sign, colors.onSurfaceVariant, Offset(x, size.height - bubble / 2))
        }

        clipRect {
            val step = (size.height - needleEnd) / (TRAIL_LENGTH - 1)
            trail.zipWithNext().forEachIndexed { index, (newer, older) ->
                if (newer == null || older == null) return@forEachIndexed
                val isInTune = abs(newer) <= TunerReading.IN_TUNE_CENTS
                drawLine(
                    (if (isInTune) InTuneGreen else colors.primary)
                        .copy(alpha = 1 - index.toFloat() / TRAIL_LENGTH),
                    Offset(xOf(newer), needleEnd + index * step),
                    Offset(xOf(older), needleEnd + (index + 1) * step),
                    strokeWidth = 3.dp.toPx(),
                )
            }
        }

        val x = xOf(cents)
        val top = Offset(x, bubble / 2 + 4.dp.toPx())
        drawLine(needle, top, Offset(x, needleEnd), 4.dp.toPx(), StrokeCap.Round)
        val width = maxOf(bubble, (number?.size?.width ?: 0) + 16.dp.toPx())
        drawRoundRect(
            needle,
            // A number too long for the circle still stays inside the display.
            Offset((x - width / 2).coerceIn(0f, size.width - width), top.y - bubble / 2),
            Size(width, bubble),
            CornerRadius(bubble / 2),
        )
        if (number != null) {
            val middle = x.coerceIn(width / 2, size.width - width / 2)
            val color = if (reading.isInTune) Color.White else colors.onPrimary
            drawCentered(number, color, Offset(middle, top.y))
        }
    }
}

private fun signed(cents: Double): String {
    val rounded = cents.roundToInt()
    return if (rounded > 0) "+$rounded" else "$rounded"
}

private fun DrawScope.drawCentered(text: TextLayoutResult, color: Color, middle: Offset) =
    drawText(text, color, middle - Offset(text.size.width / 2f, text.size.height / 2f))
