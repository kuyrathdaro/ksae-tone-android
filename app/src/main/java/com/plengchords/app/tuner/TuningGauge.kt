package com.plengchords.app.tuner

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.plengchords.app.ui.theme.InTuneGreen
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The gauge ends half a semitone away from the note. */
private const val GAUGE_CENTS = 50f

/** The angle between the middle and either end. */
private const val GAUGE_DEGREES = 60f

/** A needle that points left when the string is flat and right when it is sharp. */
@Composable
fun TuningGauge(reading: TunerReading?, modifier: Modifier = Modifier) {
    val cents by animateFloatAsState(
        reading?.cents?.toFloat()?.coerceIn(-GAUGE_CENTS, GAUGE_CENTS) ?: 0f,
        label = "needle",
    )
    val colors = MaterialTheme.colorScheme
    val needle = when {
        reading == null -> colors.outlineVariant
        reading.isInTune -> InTuneGreen
        else -> colors.primary
    }
    Canvas(modifier.aspectRatio(2f)) {
        val pivot = Offset(size.width / 2, size.height * 0.92f)
        val radius = size.height * 0.82f
        val line = size.height / 45

        fun pointAt(cents: Float, distance: Float): Offset {
            val angle = cents / GAUGE_CENTS * GAUGE_DEGREES * PI.toFloat() / 180
            return pivot + Offset(sin(angle), -cos(angle)) * (radius * distance)
        }

        val zone = TunerReading.IN_TUNE_CENTS.toFloat() / GAUGE_CENTS * GAUGE_DEGREES
        drawArc(
            InTuneGreen.copy(alpha = 0.35f),
            startAngle = -90 - zone,
            sweepAngle = 2 * zone,
            useCenter = false,
            topLeft = pivot - Offset(radius, radius) * 0.91f,
            size = Size(radius, radius) * 1.82f,
            style = Stroke(radius * 0.18f),
        )
        for (tick in -50..50 step 5) {
            val isLong = tick % 25 == 0
            drawLine(
                if (tick == 0) InTuneGreen else colors.onSurfaceVariant,
                pointAt(tick.toFloat(), 1f),
                pointAt(tick.toFloat(), if (isLong) 0.84f else 0.92f),
                strokeWidth = if (isLong) line else line / 2,
                cap = StrokeCap.Round,
            )
        }
        drawLine(needle, pivot, pointAt(cents, 0.8f), strokeWidth = line * 1.5f, cap = StrokeCap.Round)
        drawCircle(needle, line * 2.5f, pivot)
    }
}
