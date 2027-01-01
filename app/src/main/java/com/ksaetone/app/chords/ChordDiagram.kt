package com.ksaetone.app.chords

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.ksaetone.app.ui.theme.InTuneGreen
import com.ksaetone.app.ui.theme.Ink
import com.ksaetone.app.ui.theme.OffTuneRed
import com.ksaetone.app.ui.theme.Pearl
import kotlin.random.Random

private const val STRINGS = ChordShape.STRING_COUNT
private const val FRETS = ChordShape.SHOWN_FRETS

/** Width over height of the big fretboard, with the row of marks above it. */
const val FRETBOARD_RATIO = 0.84f

// The dark wood, ivory and brass of the headstocks in the tuner.
private val WoodEdge = Color(0xFF241815)
private val WoodMiddle = Color(0xFF46312A)
private val WoodGrain = Color(0xFF1A100E)
private val Ivory = Color(0xFFE9E2CC)
private val IvoryShade = Color(0xFFB6AD92)
private val Steel = Color(0xFFD9DEE3)
private val SteelShade = Color(0xFF70777E)
private val Brass = Color(0xFFD9AE62)
private val BrassShade = Color(0xFF7A5A28)
private val Shell = Color(0xFFD7DCE0)

/** Frets with a dot on most guitars. The twelfth has two. */
private val DOTTED_FRETS = setOf(3, 5, 7, 9, 12)

/** A run of strings that one finger presses on the same fret. */
private class Press(val fret: Int, val finger: Int, val strings: IntRange)

private fun ChordShape.presses(): List<Press> =
    fingers.indices.filter { fingers[it] > 0 }.groupBy { fingers[it] }.map { (finger, strings) ->
        Press(frets[strings.first()], finger, strings.first()..strings.last())
    }

/** How a string turned out after a check. */
enum class StringResult { Heard, NotHeard }

/**
 * A piece of a guitar neck seen from the front, thickest string on the left, with the fingers of
 * [shape]. [results] colors the strings that were checked.
 */
@Composable
fun Fretboard(shape: ChordShape, results: List<StringResult?>, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val marks = MaterialTheme.colorScheme.onSurfaceVariant
    val background = MaterialTheme.colorScheme.background
    Canvas(modifier) {
        val top = size.height * 0.12f
        val side = size.width * 0.13f
        drawMarks(shape, side, top, marks)
        inset(side, top, side * 0.45f, 0f) {
            drawNeck(measurer, shape, results)
            // The neck goes on, so it fades out instead of ending.
            drawRect(
                Brush.verticalGradient(
                    listOf(background.copy(alpha = 0f), background),
                    startY = size.height * 0.9f,
                    endY = size.height,
                )
            )
        }
        if (shape.firstFret > 1) {
            val row = (size.height - top) / FRETS
            drawLabel(
                measurer,
                "${shape.firstFret}",
                Offset(side * 0.45f, top + row / 2),
                side * 0.42f,
                marks,
            )
        }
    }
}

/** Where the middle of string number [index] is, on a neck of [width]. */
private fun stringX(index: Int, width: Float): Float =
    width * (0.085f + 0.83f * index / (STRINGS - 1))

private fun DrawScope.drawMarks(
    shape: ChordShape,
    side: Float,
    top: Float,
    color: Color,
) {
    val radius = top * 0.2f
    val stroke = radius * 0.34f
    shape.frets.forEachIndexed { index, fret ->
        val middle = Offset(side + stringX(index, size.width - side * 1.45f), top * 0.45f)
        when (fret) {
            0 -> drawCircle(color, radius, middle, style = Stroke(stroke))

            MUTED -> {
                val arm = Offset(radius, radius) * 0.85f
                val otherArm = Offset(arm.x, -arm.y)
                drawLine(color, middle - arm, middle + arm, stroke, StrokeCap.Round)
                drawLine(color, middle - otherArm, middle + otherArm, stroke, StrokeCap.Round)
            }
        }
    }
}

private fun DrawScope.drawNeck(
    measurer: TextMeasurer,
    shape: ChordShape,
    results: List<StringResult?>,
) = clipRect {
    val row = size.height / FRETS
    drawRect(
        Brush.horizontalGradient(
            0f to WoodEdge, 0.18f to WoodMiddle, 0.6f to WoodMiddle, 1f to WoodEdge,
        )
    )
    // The same grain every time, so that it does not flicker.
    val random = Random(7)
    repeat(70) {
        val x = random.nextFloat() * size.width
        val y = random.nextFloat() * size.height
        drawLine(
            WoodGrain.copy(alpha = 0.15f + 0.35f * random.nextFloat()),
            Offset(x, y),
            Offset(
                x + random.nextFloat() * 3,
                y + size.height * (0.05f + 0.25f * random.nextFloat()),
            ),
            strokeWidth = size.width * 0.003f,
            cap = StrokeCap.Round,
        )
    }

    for (place in 0 until FRETS) {
        val fret = shape.firstFret + place
        val y = row * (place + 0.5f)
        if (fret in DOTTED_FRETS) {
            val xs = if (fret == 12) listOf(0.25f, 0.75f) else listOf(0.5f)
            for (x in xs) drawInlay(Offset(size.width * x, y), size.width * 0.045f)
        }
        drawFret(row * (place + 1), row * 0.035f)
    }
    if (shape.firstFret == 1) drawNut(row * 0.1f) else drawFret(0f, row * 0.035f)

    drawBinding()

    for (index in 0 until STRINGS) {
        drawString(index, shape.frets[index] == MUTED, results.getOrNull(index))
    }
    for (press in shape.presses()) {
        val y = row * (press.fret - shape.firstFret + 0.52f)
        drawFinger(measurer, press, y, results)
    }
}

/** The light edges of the neck, which the acoustic headstock has too. */
private fun DrawScope.drawBinding() {
    val width = size.width * 0.02f
    for (x in listOf(0f, size.width - width)) {
        drawRect(
            Brush.horizontalGradient(listOf(Ivory, IvoryShade), x, x + width),
            Offset(x, 0f),
            Size(width, size.height),
        )
    }
    for (x in listOf(width, size.width - 1.6f * width)) {
        drawRect(Color.Black.copy(alpha = 0.45f), Offset(x, 0f), Size(width * 0.6f, size.height))
    }
}

private fun DrawScope.drawInlay(middle: Offset, radius: Float) {
    drawCircle(Color.Black.copy(alpha = 0.5f), radius * 1.1f, middle)
    drawCircle(
        Brush.linearGradient(
            listOf(Shell, lerp(Shell, IvoryShade, 0.7f), Shell),
            middle - Offset(radius, radius),
            middle + Offset(radius, radius),
        ),
        radius,
        middle,
        alpha = 0.7f,
    )
}

private fun DrawScope.drawFret(y: Float, height: Float) {
    drawRect(
        Color.Black.copy(alpha = 0.4f),
        Offset(0f, y + height * 0.3f),
        Size(size.width, height),
    )
    drawRect(
        Brush.verticalGradient(
            listOf(SteelShade, Steel, SteelShade), y - height / 2, y + height / 2,
        ),
        Offset(0f, y - height / 2),
        Size(size.width, height),
    )
}

private fun DrawScope.drawNut(height: Float) {
    drawRect(Color.Black.copy(alpha = 0.45f), Offset(0f, height), Size(size.width, height * 0.35f))
    drawRect(
        Brush.verticalGradient(listOf(Ivory, Ivory, IvoryShade), 0f, height),
        size = Size(size.width, height),
    )
}

/** The three thick strings are wound with brass wire, like those on the acoustic headstock. */
private fun DrawScope.drawString(index: Int, isMuted: Boolean, result: StringResult?) {
    val x = stringX(index, size.width)
    val width = size.width * (0.019f - 0.0022f * index)
    val isWound = index < 3
    val light = if (isWound) Brass else Steel
    val shade = if (isWound) BrassShade else SteelShade
    val alpha = if (isMuted) 0.35f else 1f
    val start = Offset(x, 0f)
    val end = Offset(x, size.height)
    drawLine(
        Color.Black.copy(alpha = 0.4f * alpha),
        start + Offset(width, 0f),
        end + Offset(width, 0f),
        width,
    )
    val glow = when (result) {
        StringResult.Heard -> InTuneGreen
        StringResult.NotHeard -> OffTuneRed
        null -> null
    }
    if (glow != null) {
        drawLine(glow.copy(alpha = 0.22f), start, end, width * 4.5f)
        drawLine(glow, start, end, width * 1.3f)
        return
    }
    drawLine(
        Brush.horizontalGradient(listOf(shade, light, shade), x - width / 2, x + width / 2),
        start,
        end,
        width,
        alpha = alpha,
    )
    if (isWound) {
        val turns = PathEffect.dashPathEffect(floatArrayOf(width * 0.3f, width * 0.3f))
        drawLine(shade.copy(alpha = 0.6f * alpha), start, end, width, pathEffect = turns)
    }
}

private fun DrawScope.drawFinger(
    measurer: TextMeasurer,
    press: Press,
    y: Float,
    results: List<StringResult?>,
) {
    val radius = size.width * 0.072f
    val left = stringX(press.strings.first, size.width)
    val right = stringX(press.strings.last, size.width)
    val checked = press.strings.map { results.getOrNull(it) }
    val color = when {
        StringResult.NotHeard in checked -> OffTuneRed
        StringResult.Heard in checked -> InTuneGreen
        else -> Pearl
    }
    val corner = CornerRadius(radius)
    val start = Offset(left - radius, y - radius)
    val area = Size(right - left + 2 * radius, 2 * radius)
    drawRoundRect(Color.Black.copy(alpha = 0.4f), start + Offset(0f, radius * 0.18f), area, corner)
    drawRoundRect(
        // Light from above makes the finger tips round.
        Brush.verticalGradient(
            listOf(lerp(color, Color.White, 0.35f), color, lerp(color, Color.Black, 0.16f)),
            start.y,
            start.y + area.height,
        ),
        start,
        area,
        corner,
    )
    drawLabel(
        measurer,
        "${press.finger}",
        Offset(left, y),
        radius * 1.15f,
        if (color == InTuneGreen) Color.White else Ink,
    )
}

/** Draws [text] around [middle], [height] tall whatever font size the phone is set to. */
private fun DrawScope.drawLabel(
    measurer: TextMeasurer,
    text: String,
    middle: Offset,
    height: Float,
    color: Color,
) {
    val style = TextStyle(color, height.toSp(), FontWeight.Bold)
    val layout = measurer.measure(text, style)
    val offset = Offset(layout.size.width / 2f, layout.size.height / 2f)
    drawText(layout, topLeft = middle - offset)
}
