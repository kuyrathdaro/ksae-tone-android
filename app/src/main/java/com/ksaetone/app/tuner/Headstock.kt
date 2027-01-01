package com.ksaetone.app.tuner

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.min
import com.ksaetone.app.R
import com.ksaetone.app.ui.theme.InTuneGreen
import com.ksaetone.app.ui.theme.Ink
import com.ksaetone.app.ui.theme.Pearl
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the parts of one string are, in the units of the headstock image. */
internal class StringPlace(val nut: Float, val post: Offset, val peg: Offset, val letter: Offset)

/** The headstocks that the tuner can show. The images are [WIDTH] by [HEIGHT]. */
enum class GuitarType(
    @param:StringRes val label: Int,
    @param:StringRes internal val pegs: Int,
    @param:DrawableRes internal val image: Int,
    /** Height of the area that reacts to a tap, so that neighbours do not overlap. */
    internal val pegSpacing: Float,
    internal val letterSize: Float,
) {
    /** Three pegs on each side. */
    Acoustic(
        R.string.tuner_acoustic,
        R.string.tuner_pegs_both_sides,
        R.drawable.headstock_acoustic,
        pegSpacing = 60f,
        letterSize = 46f,
    ),

    /** Six pegs in a row. */
    Electric(
        R.string.tuner_electric,
        R.string.tuner_pegs_in_line,
        R.drawable.headstock_electric,
        pegSpacing = 48f,
        letterSize = 40f,
    ),
}

private const val WIDTH = 320f
private const val HEIGHT = 420f

/** Where both headstocks start at the middle, in units of the image. */
const val HEADSTOCK_TOP = 38f

private const val THUMBNAIL_TOP = 4f

/** One picture in the row of pegs, in units of the headstock image, and its button's middle. */
private val PEG_SIZE = IntSize(64, 52)
private val PEG_CENTER = Offset(26f, 26f)

/** The row has white pegs over half a turn, then one of metal and one in green. */
private const val PEG_FRAMES = 12
private const val METAL_PEG = 12
private const val GREEN_PEG = 13
private const val PEG_PICTURES = 14

// These places match the pictures that art/headstocks.py makes.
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

internal val StringPlace.isPegOnLeft get() = letter.x < peg.x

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
 * when it is in tune. Until then, its peg turns and an arrow runs around it the same way. [locked]
 * has a white letter, and each string in [tuned] has a check mark. The letters are the notes of
 * [tuning].
 */
@Composable
fun Headstock(
    type: GuitarType,
    tuning: Tuning,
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
    val turn = if (outOfTune != null) rememberTurn() else null
    val stringPath = remember { Path() }
    val arrowPath = remember { Path() }

    BoxWithConstraints(modifier, contentAlignment = Alignment.TopCenter) {
        val unit = headstockUnit(maxWidth, maxHeight)
        Box(
            Modifier.size(unit * WIDTH, unit * HEIGHT),
            contentAlignment = AbsoluteAlignment.TopLeft,
        ) {
            HeadstockPicture(type) { string ->
                when {
                    string == outOfTune?.string -> whitePeg(isUp, turn?.invoke() ?: 0.5f)
                    highlight(string) != null -> GREEN_PEG
                    else -> METAL_PEG
                }
            }
            Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                inImageUnits {
                    reading?.string?.let { string ->
                        highlight(string)?.let { lightUp(string, type.placeOf(string), it, stringPath) }
                    }
                    if (outOfTune != null && turn != null) {
                        val place = type.placeOf(outOfTune.string)
                        drawTurnArrow(place.peg, place.isPegOnLeft, isUp, turn(), arrowPath)
                    }
                }
            }
            val inTune = stringResource(R.string.tuner_in_tune)
            for (string in GuitarString.entries) {
                val place = type.placeOf(string)
                val left = minOf(place.letter.x, place.peg.x) - type.letterSize / 2
                val width = maxOf(place.letter.x, place.peg.x) + type.letterSize / 2 - left
                val letter = tuning.letter(string)
                val description =
                    stringResource(R.string.tuner_string, string.number, letter)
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
                    val fontScale = if (letter.length > 1) 0.35f else 0.42f
                    Letter(
                        letter,
                        // Sized with the headstock, so that it fits its circle on any screen.
                        with(LocalDensity.current) { (unit * type.letterSize * fontScale).toSp() },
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

/** The upper part of a headstock with its pegs, as wide as [modifier] makes it. */
@Composable
internal fun HeadstockThumbnail(type: GuitarType, modifier: Modifier) {
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = AbsoluteAlignment.TopLeft) {
        val unit = maxWidth / WIDTH
        Box(
            Modifier
                .wrapContentSize(AbsoluteAlignment.TopLeft, unbounded = true)
                .absoluteOffset(y = unit * -THUMBNAIL_TOP)
                .size(unit * WIDTH, unit * HEIGHT),
        ) {
            HeadstockPicture(type, sampleSize = 4) { METAL_PEG }
        }
    }
}

/** The headstock and, below it, the picture from the row of pegs that [pegOf] gives each string. */
@Composable
private fun HeadstockPicture(
    type: GuitarType,
    sampleSize: Int = 1,
    pegOf: (GuitarString) -> Int,
) {
    val pegs = rememberHeadstockBitmap(R.drawable.pegs, sampleSize)
    val headstock = rememberHeadstockBitmap(type.image, sampleSize)
    if (pegs == null || headstock == null) return
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        inImageUnits {
            for (string in GuitarString.entries) {
                drawPeg(pegs, pegOf(string), type.placeOf(string))
            }
        }
    }
    Image(
        bitmap = headstock,
        contentDescription = null,
        modifier = Modifier.fillMaxSize().graphicsLayer(),
        filterQuality = FilterQuality.Medium,
    )
}

private object HeadstockBitmaps {
    private val cache = object : LruCache<Long, ImageBitmap>(24 * 1024) {
        override fun sizeOf(key: Long, value: ImageBitmap): Int =
            (value.width * value.height * 4 / 1024).coerceAtLeast(1)
    }

    fun get(@DrawableRes resId: Int, sampleSize: Int): ImageBitmap? =
        cache.get(key(resId, sampleSize))

    fun load(context: Context, @DrawableRes resId: Int, sampleSize: Int): ImageBitmap? {
        val cacheKey = key(resId, sampleSize)
        cache.get(cacheKey)?.let { return it }
        val decoded = decodeBitmap(context, resId, sampleSize) ?: return null
        cache.put(cacheKey, decoded)
        return decoded
    }

    private fun key(resId: Int, sampleSize: Int): Long =
        (resId.toLong() shl 32) or (sampleSize.toLong() and 0xFFFF_FFFFL)
}

@Composable
private fun rememberHeadstockBitmap(@DrawableRes resId: Int, sampleSize: Int = 1): ImageBitmap? {
    val context = LocalContext.current
    if (LocalInspectionMode.current) {
        return remember(resId, sampleSize) { decodeBitmap(context, resId, sampleSize) }
    }
    val appContext = context.applicationContext
    var loaded by remember(resId, sampleSize) {
        mutableStateOf(HeadstockBitmaps.get(resId, sampleSize))
    }
    LaunchedEffect(resId, sampleSize) {
        if (loaded == null) {
            loaded = withContext(Dispatchers.IO) {
                HeadstockBitmaps.load(appContext, resId, sampleSize)
            }
        }
    }
    return loaded
}

private fun decodeBitmap(context: Context, @DrawableRes resId: Int, sampleSize: Int): ImageBitmap? {
    val options = BitmapFactory.Options().apply {
        inScaled = false
        inSampleSize = sampleSize
    }
    return BitmapFactory.decodeResource(context.resources, resId, options)?.asImageBitmap()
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
                maxLines = 1,
                softWrap = false,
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

/** Runs [draw] with one unit of the headstock image as the unit of length. */
private fun DrawScope.inImageUnits(draw: DrawScope.() -> Unit) =
    scale(size.width / WIDTH, size.height / HEIGHT, Offset.Zero, draw)

/**
 * Which picture shows a peg that has come as far as [turn], from 0 to 1, of half a turn. It starts
 * and ends with its edge to the front, so that its broad side shows half way.
 */
private fun whitePeg(isUp: Boolean, turn: Float): Int {
    val way = (if (isUp) ease(turn) else 1 - ease(turn)) + 0.5f
    return (way * PEG_FRAMES).roundToInt() % PEG_FRAMES
}

/** Draws one [picture] of the row of [pegs]. They are for the left side, so others are mirrored. */
private fun DrawScope.drawPeg(pegs: ImageBitmap, picture: Int, place: StringPlace) {
    val width = pegs.width / PEG_PICTURES
    scale(if (place.isPegOnLeft) 1f else -1f, 1f, place.peg) {
        translate(place.peg.x - PEG_CENTER.x, place.peg.y - PEG_CENTER.y) {
            drawImage(
                pegs,
                srcOffset = IntOffset(picture * width, 0),
                srcSize = IntSize(width, pegs.height),
                dstSize = PEG_SIZE,
                filterQuality = FilterQuality.Medium,
            )
        }
    }
}

/** Makes [string] glow in [color], exactly over the string in the picture. */
private fun DrawScope.lightUp(
    string: GuitarString,
    place: StringPlace,
    color: Color,
    path: Path,
) {
    val thickness = 1.24f + 0.37f * (string.number - 1)
    // The string leaves its post on the side that faces the middle.
    val side = if (place.isPegOnLeft) 1 else -1
    val post = place.post + Offset(side * (5 + thickness / 2), 0f)
    val nut = Offset(place.nut, 339.5f)
    // Strings spread out a little from the nut to the body.
    val end = Offset(WIDTH / 2 + (place.nut - WIDTH / 2) * 1.064f, HEIGHT)
    path.reset()
    path.moveTo(post.x, post.y)
    path.lineTo(nut.x, nut.y)
    path.lineTo(end.x, end.y)
    fun draw(color: Color, width: Float) =
        drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    draw(color.copy(alpha = 0.18f), thickness + 11f)
    draw(color.copy(alpha = 0.35f), thickness + 6f)
    draw(color, thickness + 1.2f)
    draw(lerp(color, Color.White, 0.6f), thickness * 0.5f)
}
