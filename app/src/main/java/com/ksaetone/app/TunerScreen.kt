package com.ksaetone.app

import android.Manifest
import android.annotation.SuppressLint
import androidx.annotation.RequiresPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ksaetone.app.audio.MICROPHONE_SAMPLE_RATE
import com.ksaetone.app.audio.microphoneFrames
import com.ksaetone.app.audio.playChime
import com.ksaetone.app.audio.playReferenceTone
import com.ksaetone.app.tuner.GuitarString
import com.ksaetone.app.tuner.GuitarType
import com.ksaetone.app.tuner.HEADSTOCK_TOP
import com.ksaetone.app.tuner.Headstock
import com.ksaetone.app.tuner.PitchDetector
import com.ksaetone.app.tuner.PitchDisplay
import com.ksaetone.app.tuner.STANDARD_A4
import com.ksaetone.app.tuner.SettingsButton
import com.ksaetone.app.tuner.TRAIL_LENGTH
import com.ksaetone.app.tuner.Tuner
import com.ksaetone.app.tuner.TunerReading
import com.ksaetone.app.tuner.Tuning
import com.ksaetone.app.tuner.TuningButton
import com.ksaetone.app.tuner.centsBetween
import com.ksaetone.app.tuner.headstockUnit
import com.ksaetone.app.ui.theme.KsaeToneTheme
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch

/**
 * Listens to the guitar and shows how far the played string is from its note.
 *
 * [canAskAgain] tells, after the user refused the microphone, whether Android would show its
 * question once more.
 */
@Composable
fun TunerScreen(
    settings: GuitarSettings,
    canAskAgain: () -> Boolean,
    onTuningClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tuner = remember { Tuner() }
    var locked by rememberSaveable { mutableStateOf<GuitarString?>(null) }
    var tuned by rememberSaveable { mutableStateOf(emptySet<GuitarString>()) }
    var reading by remember { mutableStateOf<TunerReading?>(null) }
    var trail by remember { mutableStateOf(emptyList<Float?>()) }

    // The marks are saved while another page is open, and are wrong once the user has chosen
    // another headstock, which means another guitar, or other notes for the strings there.
    val setup = "${settings.type} ${settings.a4} ${settings.tuning}"
    var tunedSetup by rememberSaveable { mutableStateOf(setup) }
    if (tunedSetup != setup) {
        tuned = emptySet()
        tunedSetup = setup
    }

    val scope = rememberCoroutineScope()
    var sound by remember { mutableStateOf<Job?>(null) }
    val activeSounds = remember { AtomicInteger(0) }
    fun playSound(block: suspend () -> Unit) {
        sound?.cancel()
        activeSounds.incrementAndGet()
        val job = scope.launch { block() }
        job.invokeOnCompletion { activeSounds.decrementAndGet() }
        sound = job
    }
    fun choose(string: GuitarString?) {
        locked = string
        tuner.lockedString = string
        reading = null
        trail = emptyList()
        sound?.cancel()
    }

    @SuppressLint("MissingPermission") // rememberMicrophone checks it.
    val microphone = rememberMicrophone {
        tuner.lockedString = locked
        tuner.a4 = settings.a4
        tuner.tuning = settings.tuning
        tuner.tuned = tuned
        try {
            listen(isMuted = { activeSounds.get() > 0 }) { pitch ->
                // The microphone also hears the app's own sounds.
                if (activeSounds.get() == 0) {
                    reading = tuner.add(pitch)
                    val newest = reading?.let { trailPoint(it, pitch) }
                    // Once the old trail has run out there is nothing left to move.
                    if (newest != null || trail.any { it != null }) {
                        val nextTrail = ArrayList<Float?>(minOf(trail.size + 1, TRAIL_LENGTH))
                        nextTrail.add(newest)
                        val keep = minOf(trail.size, TRAIL_LENGTH - 1)
                        for (i in 0 until keep) nextTrail.add(trail[i])
                        trail = nextTrail
                    }
                    if ((tuner.tuned - tuned).isNotEmpty()) {
                        if (settings.hasChime) playSound { playChime() }
                    }
                    tuned = tuner.tuned
                }
            }
        } finally {
            sound?.cancel()
            reading = null
            trail = emptyList()
        }
    }

    if (microphone.access == MicrophoneAccess.Granted) {
        TunerContent(
            reading = reading,
            trail = trail,
            locked = locked,
            tuned = tuned,
            type = settings.type,
            tuning = settings.tuning,
            a4 = settings.a4,
            onPegClick = { string ->
                choose(string)
                val frequency = settings.tuning.frequency(string, settings.a4)
                playSound { playReferenceTone(frequency, settings.type) }
            },
            onAutoChange = { auto ->
                choose(if (auto) null else reading?.string ?: GuitarString.LowE)
            },
            onTuningClick = onTuningClick,
            onSettingsClick = onSettingsClick,
            // Tuning takes both hands, so the screen should not go dark.
            modifier = modifier.keepScreenOn(),
        )
    } else {
        Column(modifier) {
            SettingsButton(onSettingsClick, Modifier.align(Alignment.End).padding(4.dp))
            MicrophoneNotice(microphone, R.string.tuner_needs_microphone, canAskAgain)
        }
    }
}

/** The pitch before it is steadied, so that the trail trembles with the string. */
private fun trailPoint(reading: TunerReading, pitch: Double?): Float {
    val heard = pitch?.let { centsBetween(reading.target, it) }
    // A stray pitch would draw a spike.
    return (heard?.takeIf { abs(it - reading.cents) < 20 } ?: reading.cents).toFloat()
}

/** Shorter screens scroll, so that the pegs stay large enough to tap. */
private val SHORT_SCREEN = 540.dp

/** Calls [onPitch] about twenty times a second until cancelled. */
@RequiresPermission(Manifest.permission.RECORD_AUDIO)
private suspend fun listen(isMuted: () -> Boolean, onPitch: (Double?) -> Unit) {
    val detector = PitchDetector(MICROPHONE_SAMPLE_RATE)
    microphoneFrames(detector.frameSize, hop = MICROPHONE_SAMPLE_RATE / 20)
        .transform { frame ->
            if (!isMuted()) emit(detector.detect(frame))
        }
        .flowOn(Dispatchers.IO)
        .conflate()
        .collect { onPitch(it) }
}

@Composable
fun TunerContent(
    reading: TunerReading?,
    trail: List<Float?>,
    locked: GuitarString?,
    tuned: Set<GuitarString>,
    type: GuitarType,
    tuning: Tuning,
    a4: Int,
    onPegClick: (GuitarString) -> Unit,
    onAutoChange: (Boolean) -> Unit,
    onTuningClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val headstock = @Composable { headstockModifier: Modifier ->
        Headstock(type, tuning, reading, locked, tuned, onPegClick, headstockModifier)
    }
    val display = @Composable { height: Dp, displayModifier: Modifier ->
        PitchDisplay(
            reading,
            trail,
            target = reading?.string ?: locked,
            tuning,
            hint = if (locked == null) stringResource(R.string.tuner_auto_hint) else null,
            height,
            displayModifier,
        )
    }
    val header = @Composable {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The box keeps the area that reacts to a tap as wide as the text.
            Box(Modifier.weight(1f)) { TuningButton(tuning, onTuningClick) }
            AutoSwitch(locked == null, onAutoChange)
            SettingsButton(onSettingsClick)
        }
    }
    val heard = reading?.frequency
    val target = reading?.target ?: locked?.let { tuning.frequency(it, a4) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) {
            Row {
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                ) {
                    header()
                    display(150.dp, Modifier.fillMaxWidth().height(150.dp))
                    Frequency(heard, target, Modifier.padding(16.dp))
                }
                headstock(Modifier.weight(1f).fillMaxHeight().padding(top = 8.dp))
            }
        } else {
            val isShort = maxHeight < SHORT_SCREEN
            Column(if (isShort) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
                header()
                // The neck runs out of the screen, which leaves room for the numbers beside it.
                BoxWithConstraints(
                    (if (isShort) Modifier.height(460.dp) else Modifier.weight(1f)).fillMaxWidth()
                ) {
                    val top = if (isShort) 110.dp else 140.dp
                    val unit = headstockUnit(maxWidth, maxHeight - top)
                    headstock(Modifier.fillMaxSize().padding(top = top))
                    display(top + unit * HEADSTOCK_TOP, Modifier.fillMaxSize())
                    Frequency(heard, target, Modifier.align(Alignment.BottomStart).padding(16.dp))
                }
            }
        }
    }
}

/** The [heard] pitch above the [target], both in Hz. */
@Composable
private fun Frequency(heard: Double?, target: Double?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            heard?.let { stringResource(R.string.tuner_heard, it) }.orEmpty(),
            style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr),
        )
        Text(
            target?.let { stringResource(R.string.tuner_target, it) }.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AutoSwitch(isAuto: Boolean, onAutoChange: (Boolean) -> Unit) {
    Row(
        Modifier.toggleable(isAuto, role = Role.Switch, onValueChange = onAutoChange),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.tuner_auto))
        Switch(checked = isAuto, onCheckedChange = null)
    }
}

@Preview(showBackground = true)
@Composable
private fun TunerAcousticPreview() {
    KsaeToneTheme {
        Surface {
            TunerContent(
                reading = TunerReading(GuitarString.A, 108.9, 110.0),
                trail = List(TRAIL_LENGTH) { -18f - it / 3f },
                locked = GuitarString.A,
                tuned = setOf(GuitarString.LowE),
                type = GuitarType.Acoustic,
                tuning = Tuning.Standard,
                a4 = STANDARD_A4,
                onPegClick = {},
                onAutoChange = {},
                onTuningClick = {},
                onSettingsClick = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TunerElectricPreview() {
    KsaeToneTheme {
        Surface {
            TunerContent(
                reading = TunerReading(GuitarString.G, 196.1, 196.0),
                trail = emptyList(),
                locked = null,
                tuned = setOf(GuitarString.G),
                type = GuitarType.Electric,
                tuning = Tuning.Standard,
                a4 = STANDARD_A4,
                onPegClick = {},
                onAutoChange = {},
                onTuningClick = {},
                onSettingsClick = {},
            )
        }
    }
}
