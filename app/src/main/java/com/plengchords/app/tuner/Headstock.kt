package com.plengchords.app.tuner

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.min
import com.plengchords.app.R
import com.plengchords.app.ui.theme.InTuneGreen
import com.plengchords.app.ui.theme.Ink
import com.plengchords.app.ui.theme.OffTuneRed
import com.plengchords.app.ui.theme.Pearl
import kotlin.math.PI
import kotlin.math.abs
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
    internal val letterSize: Float,
    private val woundStringColor: Color,
) {
    /** Three pegs on each side. */
    Acoustic(R.string.tuner_acoustic, R.drawable.headstock_acoustic, 60f, 46f, Color(0xFFD9A45B)),

    /** Six pegs in a row. */
    Electric(R.string.tuner_electric, R.drawable.headstock_electric, 48f, 40f, Color(0xFFB4BAC2));

    internal fun stringColor(string: GuitarString): Color =
        if (string.number > 3) woundStringColor else Color(0xFFE3E6EA)
}

private const val WIDTH = 320f
private const val HEIGHT = 420f

/** Where both headstocks start at the middle, in units of the image. */
const val HEADSTOCK_TOP = 38f

/** Half the width and height of the oval that shows how to turn a peg. */
private val OVAL = Size(20f, 24f)

/** How far the turning guide goes, which is most of the way around. */
private const val SWEEP_ANGLE = 5.2f
private const val TAIL_ANGLE = 2.8f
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
                peg = Offset(middle + side * 87, y),
                letter = Offset(middle + side * 134, y),
            )
        }

        GuitarType.Electric -> {
            val y = 296f - 48f * index
            StringPlace(
                nut = nut,
                post = Offset(nut, y),
                peg = Offset(nut - 48, y),
                letter = Offset(nut - 97, y),
            )
        }
    }
}

/** The size of one unit of the headstock image when it has [width] by [height] of space. */
fun headstockUnit(width: Dp, height: Dp): Dp = min(width / WIDTH, height / HEIGHT)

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
 * A guitar headstock seen from the front. The string of [reading] lights up in white, and in green
 * when it is in tune. Until then, the peg turns with an arrow around it. [locked] has a
 * white letter, and each string in [tuned] with a check mark.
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
    fun highlight(string: GuitarString): Color? = when {
        reading?.string != string -> null
        reading.isInTune -> InTuneGreen
        else -> Pearl
    }

    val outOfTune = reading?.takeUnless { it.isInTune }
    val isUp = outOfTune != null && type.turnsUp(outOfTune.string, tighten = outOfTune.cents < 0)
    val turn = if (outOfTune != null) rememberTurn(isUp) else null

    BoxWithConstraints(modifier, contentAlignment = Alignment.TopCenter) {
        val unit = headstockUnit(maxWidth, maxHeight)
        Box(
            Modifier.size(unit * WIDTH, unit * HEIGHT),
            contentAlignment = AbsoluteAlignment.TopLeft,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                inImageUnits {
                    for (string in GuitarString.entries) {
                        val place = type.placeOf(string)
                        val turning = if (string == outOfTune?.string) turn?.invoke() else null
                        turning?.let { drawTurn(place, isUp, it, inFront = false) }
                        drawPeg(place, highlight(string), turning?.angle ?: 0f)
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
            if (outOfTune != null && turn != null) {
                Canvas(Modifier.fillMaxSize()) {
                    inImageUnits {
                        drawTurn(type.placeOf(outOfTune.string), isUp, turn(), inFront = true)
                    }
                }
            }
            val inTune = stringResource(R.string.tuner_in_tune)
            for (string in GuitarString.entries) {
                val place = type.placeOf(string)
                val left = minOf(place.letter.x, place.peg.x) - type.letterSize / 2
                val width = maxOf(place.letter.x, place.peg.x) + type.letterSize / 2 - left
                val description =
                    stringResource(R.string.tuner_string, string.number, string.letter)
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
                    val letterSize = Modifier.size(unit * type.letterSize).clearAndSetSemantics {}
                    Letter(
                        string.letter,
                        // Sized with the headstock, so that it fits its circle on any screen.
                        with(LocalDensity.current) { (unit * type.letterSize * 0.42f).toSp() },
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
        color = highlight ?: if (isLocked) Pearl else colors.surfaceVariant,
        contentColor = when (highlight) {
            null -> if (isLocked) Ink else colors.onSurface
            InTuneGreen -> Color.White
            else -> Ink
        },
        modifier = modifier,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                letter,
                fontSize = textSize,
                lineHeight = textSize,
                fontWeight = FontWeight.Bold,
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
        drawCheck(middle, radius, Color.White)
    }
}

/**
 * How far around the peg the arrow has come, and how large it is, from 0 to 1.
 *
 * At angle 0 the arrow is in front of the peg, at a quarter turn above it.
 */
private class Turn(val angle: Float, val size: Float)

/**
 * One sweep after the other from behind the peg, across its front and back again. It speeds up and
 * slows down like a hand, and shrinks away in between.
 */
@Composable
private fun rememberTurn(isUp: Boolean): () -> Turn {
    val progress = rememberInfiniteTransition(label = "turn").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1500, easing = LinearEasing)),
        label = "turn",
    )
    return {
        // Starts and ends with the arrow in front, where it stays when animations are turned off.
        val sweep = (progress.value + 0.5f) % 1f
        val eased = sweep * sweep * (3 - 2 * sweep)
        Turn(
            angle = (if (isUp) 1 else -1) * (eased - 0.5f) * SWEEP_ANGLE,
            size = minOf(1f, sweep / 0.15f, (1 - sweep) / 0.15f),
        )
    }
}

/**
 * Draws an arrow that circles the peg of [place], in front of or behind it.
 *
 * The oval is a circle around the peg's shaft, seen a little from the peg's end. Its side next to
 * the headstock is therefore the one in front.
 */
private fun DrawScope.drawTurn(place: StringPlace, isUp: Boolean, turn: Turn, inFront: Boolean) {
    val inward = if (place.isPegOnLeft) 1 else -1
    val direction = if (isUp) 1 else -1

    fun pointAt(angle: Float) =
        place.peg + Offset(inward * OVAL.width * cos(angle), -OVAL.height * sin(angle))

    fun isHere(angle: Float) = (cos(angle) >= 0) == inFront

    // The whole way around, so that the oval can be seen at once.
    val track = Path()
    val steps = 48
    for (index in 0 until steps) {
        val angle = index * 2 * PI.toFloat() / steps
        if (!isHere(angle + PI.toFloat() / steps)) continue
        val from = pointAt(angle)
        val to = pointAt(angle + 2 * PI.toFloat() / steps)
        track.moveTo(from.x, from.y)
        track.lineTo(to.x, to.y)
    }
    drawPath(track, OffTuneRed.copy(alpha = 0.25f), style = Stroke(2f))

    val start = -direction * SWEEP_ANGLE / 2
    val length = minOf(TAIL_ANGLE, (turn.angle - start) * direction)
    val step = direction * length / TAIL_STEPS
    for (index in 1..TAIL_STEPS) {
        val angle = turn.angle - step * index
        if (!isHere(angle)) continue
        val taper = 1 - index.toFloat() / (TAIL_STEPS + 1)
        drawLine(
            OffTuneRed,
            pointAt(angle),
            pointAt(angle + step),
            strokeWidth = (1f + 3.5f * taper) * turn.size,
            cap = StrokeCap.Round,
        )
    }
    if (!isHere(turn.angle)) return
    val middle = pointAt(turn.angle)
    val ahead = pointAt(turn.angle + direction * 0.5f) - middle
    val along = ahead / ahead.getDistance() * turn.size
    val across = Offset(-along.y, along.x)
    val arrow = Path().apply {
        val tip = middle + along * 9f
        val left = middle + across * 6.5f - along * 3f
        val right = middle - across * 6.5f - along * 3f
        moveTo(tip.x, tip.y)
        lineTo(left.x, left.y)
        lineTo(right.x, right.y)
        close()
    }
    drawPath(arrow, OffTuneRed)
    drawPath(arrow, OffTuneRed, style = Stroke(2f * turn.size, join = StrokeJoin.Round))
}

/** Runs [draw] with one unit of the headstock image as the unit of length. */
private fun DrawScope.inImageUnits(draw: DrawScope.() -> Unit) =
    scale(size.width / WIDTH, size.height / HEIGHT, Offset.Zero, draw)

/** Draws the peg of [place], turned by [angle] around its shaft. */
private fun DrawScope.drawPeg(place: StringPlace, highlight: Color?, angle: Float) {
    val y = place.peg.y
    drawLine(Color(0xFF8A9098), Offset(place.post.x, y), Offset(place.peg.x, y), strokeWidth = 7f)
    drawLine(
        Color(0xFFD9DDE2),
        Offset(place.post.x, y - 1.5f),
        Offset(place.peg.x, y - 1.5f),
        strokeWidth = 2f,
    )
    // The bushing where the shaft leaves the headstock.
    val side = if (place.isPegOnLeft) -1 else 1
    drawRoundRect(
        chrome(y - 7, y + 7),
        Offset(place.peg.x - side * 19 - 3, y - 7),
        Size(6f, 14f),
        CornerRadius(2f),
    )

    // A flat button, of which more or less of the edge shows as it turns.
    val button = Size(28f, 38f * abs(cos(angle)) + 15f * abs(sin(angle)))
    val corner = Offset(place.peg.x - button.width / 2, y - button.height / 2)
    // Round towards the player's fingers and almost straight at the shaft.
    val outer = CornerRadius(18f, button.height / 2)
    val inner = CornerRadius(6f, minOf(8f, button.height / 2))
    val left = if (side < 0) outer else inner
    val right = if (side < 0) inner else outer
    val shape = Path().apply {
        addRoundRect(RoundRect(Rect(corner, button), left, right, right, left))
    }
    translate(top = 2f) { drawPath(shape, Color.Black.copy(alpha = 0.35f)) }
    val brush = if (highlight == null) {
        chrome(corner.y, corner.y + button.height)
    } else {
        Brush.verticalGradient(
            0f to lerp(highlight, Color.White, 0.5f),
            0.45f to highlight,
            1f to lerp(highlight, Color.Black, 0.28f),
            startY = corner.y,
            endY = corner.y + button.height,
        )
    }
    drawPath(shape, brush)
    drawPath(shape, Color.Black.copy(alpha = 0.35f), style = Stroke(0.8f))
    // Light from above.
    drawRoundRect(
        Color.White.copy(alpha = 0.65f),
        corner + Offset(8f, button.height * 0.13f),
        Size(button.width - 16f, button.height * 0.09f),
        CornerRadius(3f),
    )
}

/** Polished metal: bright sky above, dark horizon in the middle, light floor below. */
private fun chrome(top: Float, bottom: Float) = Brush.verticalGradient(
    0f to Color(0xFFDDE2E7),
    0.22f to Color(0xFFFFFFFF),
    0.46f to Color(0xFFAFB6BE),
    0.54f to Color(0xFF59616A),
    0.72f to Color(0xFFA9B1B9),
    0.88f to Color(0xFFE3E7EB),
    1f to Color(0xFF6B737C),
    startY = top,
    endY = bottom,
)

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
    fun draw(color: Color, width: Float, effect: PathEffect? = null) {
        drawLine(color, place.post, nut, width, StrokeCap.Butt, effect)
        drawLine(color, nut, end, width, StrokeCap.Butt, effect)
    }
    draw(Color.Black.copy(alpha = 0.4f), thickness + 1.8f)
    if (highlight != null) draw(highlight.copy(alpha = 0.35f), thickness + 8f)
    val metal = highlight?.let { lerp(it, Color.White, 0.55f) } ?: color
    draw(lerp(metal, Color.Black, 0.3f), thickness)
    draw(lerp(metal, Color.White, 0.35f), thickness * 0.45f)
    // The three thick strings have wire wound around them.
    if (string.number > 3) {
        val winding = PathEffect.dashPathEffect(floatArrayOf(0.7f, 1.3f))
        draw(Color.Black.copy(alpha = 0.4f), thickness, winding)
    }

    drawCircle(Color.Black.copy(alpha = 0.35f), 12.5f, place.post + Offset(0f, 2f))
    drawCircle(chrome(place.post.y - 11, place.post.y + 11), 11f, place.post)
    drawCircle(Color.Black.copy(alpha = 0.4f), 11f, place.post, style = Stroke(0.7f))
    drawCircle(Color.Black.copy(alpha = 0.45f), 6.8f, place.post)
    // Turns of the string around the post.
    drawCircle(lerp(metal, Color.Black, 0.15f), 6.2f, place.post, style = Stroke(1.2f))
    drawCircle(chrome(place.post.y - 5, place.post.y + 5), 5f, place.post)
    drawCircle(Color(0xFF2A2E33), 1.6f, place.post)
}
