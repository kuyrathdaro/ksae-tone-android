package com.plengchords.app.tuner

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.plengchords.app.R
import com.plengchords.app.ui.theme.InTuneGreen
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Where the parts of one string are, in the units of the headstock image. */
private class StringPlace(val nut: Float, val post: Offset, val peg: Offset, val letter: Offset)

/** The headstocks that the tuner can show. The images are [WIDTH] by [HEIGHT]. */
enum class GuitarType(
    @param:StringRes val label: Int,
    @param:DrawableRes internal val image: Int,
    /** Height of the area that reacts to a tap, so that neighbours do not overlap. */
    internal val pegSpacing: Float,
    private val woundStringColor: Color,
) {
    /** Three pegs on each side. */
    Acoustic(R.string.tuner_acoustic, R.drawable.headstock_acoustic, 60f, Color(0xFFD9A45B)),

    /** Six pegs in a row. */
    Electric(R.string.tuner_electric, R.drawable.headstock_electric, 48f, Color(0xFFB4BAC2));

    internal fun stringColor(string: GuitarString): Color =
        if (string.number > 3) woundStringColor else Color(0xFFE3E6EA)
}

private const val WIDTH = 320f
private const val HEIGHT = 420f
private const val LETTER_SIZE = 42f

/** Half the width and height of the oval that shows how to turn a peg. */
private val OVAL = Size(17f, 23f)
private const val TAIL_ANGLE = 4f
private const val TAIL_STEPS = 32

private fun GuitarType.placeOf(string: GuitarString): StringPlace {
    val index = string.ordinal
    val nut = 134f + index * 10.4f
    return when (this) {
        GuitarType.Acoustic -> {
            val left = index < 3
            val y = 264f - 80f * (if (left) index else 5 - index)
            val middle = WIDTH / 2
            val side = if (left) -1 else 1
            StringPlace(
                nut = nut,
                post = Offset(middle + side * 38, y),
                peg = Offset(middle + side * 84, y),
                letter = Offset(middle + side * 128, y),
            )
        }

        GuitarType.Electric -> {
            val y = 296f - 48f * index
            StringPlace(
                nut = nut,
                post = Offset(nut, y),
                peg = Offset(nut - 46, y),
                letter = Offset(nut - 90, y),
            )
        }
    }
}

private val StringPlace.isPegOnLeft get() = letter.x < peg.x

/**
 * Whether the side of the peg that faces the player's audience moves up, away from the nut.
 *
 * Strings wind around the inner side of their posts, so tightening moves the left pegs up and the
 * right pegs down.
 */
internal fun GuitarType.turnsUp(string: GuitarString, tighten: Boolean): Boolean =
    placeOf(string).isPegOnLeft == tighten

/**
 * A guitar headstock seen from the front. The string of [reading] lights up, and its peg turns
 * green when it is in tune. Until then, an arrow circles the peg the way to turn it. [locked] is
 * marked with a ring, and each string in [tuned] with a check mark.
 */
@Composable
fun Headstock(
    type: GuitarType,
    reading: TunerReading?,
    locked: GuitarString?,
    tuned: Set<GuitarString>,
    onPegClick: (GuitarString) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lit = MaterialTheme.colorScheme.primary
    fun highlight(string: GuitarString): Color? = when {
        reading?.string != string -> null
        reading.isInTune -> InTuneGreen
        else -> lit
    }

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val unit = min(maxWidth / WIDTH, maxHeight / HEIGHT)
        Box(
            Modifier.size(unit * WIDTH, unit * HEIGHT),
            contentAlignment = AbsoluteAlignment.TopLeft,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                inImageUnits {
                    for (string in GuitarString.entries) {
                        drawPeg(type.placeOf(string), highlight(string))
                    }
                }
            }
            Image(painterResource(type.image), contentDescription = null, Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                inImageUnits {
                    for (string in GuitarString.entries) {
                        drawString(
                            string,
                            type.placeOf(string),
                            type.stringColor(string),
                            highlight(string),
                        )
                    }
                }
            }
            if (reading != null && !reading.isInTune) {
                TurnGuide(
                    type.placeOf(reading.string),
                    isUp = type.turnsUp(reading.string, tighten = reading.cents < 0),
                    Modifier.fillMaxSize(),
                )
            }
            val inTune = stringResource(R.string.tuner_in_tune)
            for (string in GuitarString.entries) {
                val place = type.placeOf(string)
                val left = minOf(place.letter.x, place.peg.x) - LETTER_SIZE / 2
                val width = maxOf(place.letter.x, place.peg.x) + LETTER_SIZE / 2 - left
                val description = stringResource(R.string.tuner_string, string.number, string.letter)
                Box(
                    Modifier
                        .absoluteOffset(unit * left, unit * (place.post.y - type.pegSpacing / 2))
                        .size(unit * width, unit * type.pegSpacing)
                        .selectable(
                            selected = string == locked,
                            role = Role.Button,
                            onClick = { onPegClick(string) },
                        )
                        .semantics {
                            contentDescription = description
                            if (string in tuned) stateDescription = inTune
                        },
                    contentAlignment = if (place.isPegOnLeft) {
                        AbsoluteAlignment.CenterLeft
                    } else {
                        AbsoluteAlignment.CenterRight
                    },
                ) {
                    val letterSize = Modifier.size(unit * LETTER_SIZE).clearAndSetSemantics {}
                    Letter(
                        string.letter,
                        // Sized with the headstock, so that it fits its circle on any screen.
                        with(LocalDensity.current) { (unit * LETTER_SIZE * 0.42f).toSp() },
                        highlight(string),
                        isLocked = string == locked,
                        letterSize,
                    )
                    if (string in tuned) CheckMark(letterSize)
                }
            }
        }
    }
}

@Composable
private fun Letter(
    letter: String,
    textSize: TextUnit,
    highlight: Color?,
    isLocked: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = highlight ?: colors.surfaceVariant,
        contentColor = when (highlight) {
            null -> colors.onSurfaceVariant
            InTuneGreen -> Color.White
            else -> colors.onPrimary
        },
        border = if (isLocked) BorderStroke(3.dp, colors.onSurface) else null,
        modifier = modifier,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                letter,
                fontSize = textSize,
                lineHeight = textSize,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/** A small badge at the top of the letter. */
@Composable
private fun CheckMark(modifier: Modifier) {
    Canvas(modifier) {
        val radius = size.width * 0.23f
        val middle = Offset(size.width * 0.86f, size.height * 0.14f)
        drawCircle(Color.White, radius * 1.18f, middle)
        drawCircle(InTuneGreen, radius, middle)
        val check = Path().apply {
            moveTo(middle.x - radius * 0.48f, middle.y + radius * 0.02f)
            lineTo(middle.x - radius * 0.12f, middle.y + radius * 0.4f)
            lineTo(middle.x + radius * 0.5f, middle.y - radius * 0.36f)
        }
        drawPath(
            check,
            Color.White,
            style = Stroke(radius * 0.26f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/**
 * An arrow that circles the peg of [place] the way it has to turn.
 *
 * The oval is a circle around the peg's shaft, seen a little from the peg's end. Its side next to
 * the headstock is therefore the one in front, and is drawn stronger.
 */
@Composable
private fun TurnGuide(place: StringPlace, isUp: Boolean, modifier: Modifier) {
    val turn by rememberInfiniteTransition(label = "turn").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1300, easing = LinearEasing)),
        label = "turn",
    )
    val inward = if (place.isPegOnLeft) 1 else -1
    val direction = if (isUp) 1 else -1

    // At angle 0 the arrow is in front of the peg, at a quarter turn above it.
    fun pointAt(angle: Float) =
        place.peg + Offset(inward * OVAL.width * cos(angle), -OVAL.height * sin(angle))

    Canvas(modifier) {
        inImageUnits {
            val head = direction * turn * 2 * PI.toFloat()
            val step = direction * TAIL_ANGLE / TAIL_STEPS
            val ahead = pointAt(head + direction * 0.5f)
            val along = (ahead - pointAt(head)).let { it / it.getDistance() }
            val across = Offset(-along.y, along.x)
            val arrow = Path().apply {
                val middle = pointAt(head)
                val tip = middle + along * 9f
                val left = middle + across * 7f - along * 2f
                val right = middle - across * 7f - along * 2f
                moveTo(tip.x, tip.y)
                lineTo(left.x, left.y)
                lineTo(right.x, right.y)
                close()
            }
            for ((color, outline) in listOf(Color.Black to 3f, Color.White to 0f)) {
                for (index in 1..TAIL_STEPS) {
                    val angle = head - step * index
                    val front = 0.75f + 0.25f * cos(angle)
                    val taper = 1 - index.toFloat() / (TAIL_STEPS + 1)
                    drawLine(
                        color,
                        pointAt(angle),
                        pointAt(angle + step),
                        strokeWidth = 5f * front * taper + outline * minOf(1f, taper * 2),
                        cap = StrokeCap.Round,
                    )
                }
                drawPath(arrow, color)
                if (outline > 0) {
                    drawPath(arrow, color, style = Stroke(outline, join = StrokeJoin.Round))
                }
            }
        }
    }
}

/** Runs [draw] with one unit of the headstock image as the unit of length. */
private fun DrawScope.inImageUnits(draw: DrawScope.() -> Unit) =
    scale(size.width / WIDTH, size.height / HEIGHT, Offset.Zero, draw)

private fun DrawScope.drawPeg(place: StringPlace, highlight: Color?) {
    val y = place.peg.y
    drawLine(Color(0xFF8A9098), Offset(place.post.x, y), Offset(place.peg.x, y), strokeWidth = 7f)
    drawLine(
        Color(0xFFD9DDE2),
        Offset(place.post.x, y - 1.5f),
        Offset(place.peg.x, y - 1.5f),
        strokeWidth = 2f,
    )
    val metal = highlight ?: Color(0xFFB9BFC7)
    val button = Size(24f, 32f)
    val corner = Offset(place.peg.x - button.width / 2, y - button.height / 2)
    drawRoundRect(
        Brush.verticalGradient(
            0f to lerp(metal, Color.White, 0.45f),
            0.45f to metal,
            1f to lerp(metal, Color.Black, 0.35f),
            startY = corner.y,
            endY = corner.y + button.height,
        ),
        topLeft = corner,
        size = button,
        cornerRadius = CornerRadius(10f),
    )
}

private fun DrawScope.drawString(
    string: GuitarString,
    place: StringPlace,
    color: Color,
    highlight: Color?,
) {
    val thickness = 1.2f + 0.35f * (string.number - 1)
    // Strings spread out a little from the nut to the body.
    val nut = Offset(place.nut, 340f)
    val end = Offset(WIDTH / 2 + (place.nut - WIDTH / 2) * 1.07f, HEIGHT)
    fun draw(color: Color, width: Float) {
        drawLine(color, place.post, nut, width, StrokeCap.Round)
        drawLine(color, nut, end, width)
    }
    draw(Color.Black.copy(alpha = 0.35f), thickness + 1.5f)
    if (highlight == null) {
        draw(color, thickness)
    } else {
        draw(highlight.copy(alpha = 0.45f), thickness + 7f)
        draw(lerp(highlight, Color.White, 0.6f), thickness + 1f)
    }

    drawCircle(Color.Black.copy(alpha = 0.3f), 12f, place.post + Offset(0f, 1.5f))
    drawCircle(
        Brush.linearGradient(
            listOf(Color(0xFFF2F4F6), Color(0xFF8C939B)),
            start = place.post - Offset(9f, 9f),
            end = place.post + Offset(9f, 9f),
        ),
        11f,
        place.post,
    )
    drawCircle(Color(0xFF6B7178), 6.5f, place.post)
    drawCircle(Color(0xFFD5D9DE), 5.5f, place.post)
    drawCircle(Color(0xFF33373C), 2f, place.post)
}
