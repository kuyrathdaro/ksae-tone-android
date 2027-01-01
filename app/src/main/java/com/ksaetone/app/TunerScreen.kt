package com.ksaetone.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresPermission
import androidx.annotation.StringRes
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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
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
import com.ksaetone.app.tuner.SettingsPage
import com.ksaetone.app.tuner.TRAIL_LENGTH
import com.ksaetone.app.tuner.Tuner
import com.ksaetone.app.tuner.TunerReading
import com.ksaetone.app.tuner.TuningButton
import com.ksaetone.app.tuner.TuningPage
import com.ksaetone.app.tuner.centsBetween
import com.ksaetone.app.tuner.headstockUnit
import com.ksaetone.app.ui.theme.TunerTheme
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch

private enum class MicrophoneAccess { Unknown, Granted, Needed, Blocked }

/**
 * Asks for the microphone, then listens and shows how far the played string is from its note.
 *
 * [canAskAgain] tells, after a refusal, whether Android would show its question once more.
 */
@Composable
fun TunerScreen(canAskAgain: () -> Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var access by remember { mutableStateOf(MicrophoneAccess.Unknown) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        access = when {
            granted -> MicrophoneAccess.Granted
            // Android no longer shows its question once the user has refused for good.
            canAskAgain() -> MicrophoneAccess.Needed
            else -> MicrophoneAccess.Blocked
        }
    }

    val tuner = remember { Tuner() }
    var locked by rememberSaveable { mutableStateOf<GuitarString?>(null) }
    val settings = remember { context.getSharedPreferences("tuner", Context.MODE_PRIVATE) }
    var type by remember {
        val saved = settings.getString(TYPE_SETTING, null)
        mutableStateOf(GuitarType.entries.find { it.name == saved } ?: GuitarType.Acoustic)
    }
    var tuned by rememberSaveable { mutableStateOf(emptySet<GuitarString>()) }
    var reading by remember { mutableStateOf<TunerReading?>(null) }
    var trail by remember { mutableStateOf(emptyList<Float?>()) }

    var a4 by remember { mutableIntStateOf(settings.getInt(A4_SETTING, STANDARD_A4)) }
    var hasChime by remember { mutableStateOf(settings.getBoolean(CHIME_SETTING, true)) }
    var isInSettings by rememberSaveable { mutableStateOf(false) }
    var isChoosingTuning by rememberSaveable { mutableStateOf(false) }
    val isTuning = !isInSettings && !isChoosingTuning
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

    LaunchedEffect(lifecycle, attempt, isTuning) {
        // The other pages do not need the microphone.
        if (!isTuning) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Checked on every return, because the user may come back from the settings.
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                access = MicrophoneAccess.Granted
                failed = false
                tuner.lockedString = locked
                tuner.a4 = a4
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
                                if (hasChime) playSound { playChime() }
                            }
                            tuned = tuner.tuned
                        }
                    }
                } catch (e: IOException) {
                    Log.w("TunerScreen", "Could not listen", e)
                    failed = true
                } finally {
                    sound?.cancel()
                    reading = null
                    trail = emptyList()
                }
            } else if (access != MicrophoneAccess.Blocked) {
                access = MicrophoneAccess.Needed
            }
        }
    }

    BackHandler(enabled = !isTuning) {
        if (isChoosingTuning) isChoosingTuning = false else isInSettings = false
    }

    when {
        isChoosingTuning -> TuningPage(
            type = type,
            onTypeChange = {
                // Another headstock means another guitar.
                if (it != type) tuned = emptySet()
                type = it
                settings.edit { putString(TYPE_SETTING, it.name) }
            },
            onDone = { isChoosingTuning = false },
            modifier = modifier,
        )

        isInSettings -> SettingsPage(
            a4 = a4,
            hasChime = hasChime,
            onTuningClick = { isChoosingTuning = true },
            onA4Change = {
                a4 = it
                tuned = emptySet()
                settings.edit { putInt(A4_SETTING, it) }
            },
            onChimeChange = {
                hasChime = it
                settings.edit { putBoolean(CHIME_SETTING, it) }
            },
            onBack = { isInSettings = false },
            modifier = modifier,
        )

        access == MicrophoneAccess.Unknown -> Unit

        access == MicrophoneAccess.Needed -> Notice(
            text = R.string.tuner_needs_microphone,
            button = R.string.tuner_allow_microphone,
            onClick = { permission.launch(Manifest.permission.RECORD_AUDIO) },
            modifier = modifier,
        )

        access == MicrophoneAccess.Blocked -> Notice(
            text = R.string.tuner_microphone_blocked,
            button = R.string.tuner_open_settings,
            onClick = {
                val app = Uri.fromParts("package", context.packageName, null)
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
            },
            modifier = modifier,
        )

        failed -> Notice(
            text = R.string.tuner_microphone_failed,
            button = R.string.tuner_try_again,
            onClick = { attempt++ },
            modifier = modifier,
        )

        else -> TunerContent(
            reading = reading,
            trail = trail,
            locked = locked,
            tuned = tuned,
            type = type,
            a4 = a4,
            onPegClick = { string ->
                choose(string)
                playSound { playReferenceTone(string.frequency(a4)) }
            },
            onAutoChange = { auto ->
                choose(if (auto) null else reading?.string ?: GuitarString.LowE)
            },
            onTuningClick = { isChoosingTuning = true },
            onSettingsClick = { isInSettings = true },
            // Tuning takes both hands, so the screen should not go dark.
            modifier = modifier.keepScreenOn(),
        )
    }
}

/** The pitch before it is steadied, so that the trail trembles with the string. */
private fun trailPoint(reading: TunerReading, pitch: Double?): Float {
    val heard = pitch?.let { centsBetween(reading.target, it) }
    // A stray pitch would draw a spike.
    return (heard?.takeIf { abs(it - reading.cents) < 20 } ?: reading.cents).toFloat()
}

private const val A4_SETTING = "a4"
private const val CHIME_SETTING = "chime"
private const val TYPE_SETTING = "guitar"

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
private fun Notice(
    @StringRes text: Int,
    @StringRes button: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(text),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onClick) { Text(stringResource(button)) }
    }
}

@Composable
fun TunerContent(
    reading: TunerReading?,
    trail: List<Float?>,
    locked: GuitarString?,
    tuned: Set<GuitarString>,
    type: GuitarType,
    a4: Int,
    onPegClick: (GuitarString) -> Unit,
    onAutoChange: (Boolean) -> Unit,
    onTuningClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val headstock = @Composable { headstockModifier: Modifier ->
        Headstock(type, reading, locked, tuned, onPegClick, headstockModifier)
    }
    val display = @Composable { height: Dp, displayModifier: Modifier ->
        PitchDisplay(
            reading,
            trail,
            target = reading?.string ?: locked,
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
            Box(Modifier.weight(1f)) { TuningButton(onTuningClick) }
            AutoSwitch(locked == null, onAutoChange)
            IconButton(onSettingsClick) {
                Icon(
                    painterResource(R.drawable.ic_settings),
                    stringResource(R.string.tuner_settings),
                )
            }
        }
    }
    val heard = reading?.frequency
    val target = reading?.target ?: locked?.frequency(a4)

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
    TunerTheme {
        Surface {
            TunerContent(
                reading = TunerReading(GuitarString.A, 108.9, 110.0),
                trail = List(TRAIL_LENGTH) { -18f - it / 3f },
                locked = GuitarString.A,
                tuned = setOf(GuitarString.LowE),
                type = GuitarType.Acoustic,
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
    TunerTheme {
        Surface {
            TunerContent(
                reading = TunerReading(GuitarString.G, 196.1, 196.0),
                trail = emptyList(),
                locked = null,
                tuned = setOf(GuitarString.G),
                type = GuitarType.Electric,
                a4 = STANDARD_A4,
                onPegClick = {},
                onAutoChange = {},
                onTuningClick = {},
                onSettingsClick = {},
            )
        }
    }
}
