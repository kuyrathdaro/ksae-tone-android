package com.ksaetone.app.chords

import android.content.Context

/** Finds the chords of a song. */
interface ChordDetector : AutoCloseable {
    /** Rate of the mono audio that [detect] expects. */
    val sampleRate: Int

    /** True when the chords do not come from the song. The screen must then say so. */
    val isSample: Boolean

    /** Takes a whole song. Slow, so call it off the main thread. */
    fun detect(audio: FloatArray): List<ChordSegment>

    override fun close() {}
}

/**
 * Stands in until the app has a trained model: it repeats C, G, Am and F, two seconds each,
 * whatever the song is.
 */
class SampleChordDetector : ChordDetector {
    override val sampleRate = 22_050
    override val isSample = true

    override fun detect(audio: FloatArray): List<ChordSegment> {
        val songSeconds = audio.size.toDouble() / sampleRate
        return generateSequence(0) { it + 1 }
            .takeWhile { it * SECONDS < songSeconds }
            .map {
                ChordSegment(
                    it * SECONDS, minOf((it + 1) * SECONDS, songSeconds), CHORDS[it % CHORDS.size]
                )
            }
            .toList()
    }

    private companion object {
        const val SECONDS = 2.0
        val CHORDS = listOf("C", "G", "Am", "F")
    }
}

/** Whether `assets/chord_model/` contains a bundled trained `model.onnx` file. */
fun hasBundledChordModel(context: Context): Boolean =
    "model.onnx" in context.assets.list(MODEL_FOLDER).orEmpty()

/** Whether an OTA-downloaded or bundled `model.onnx` file is available on the device. */
fun hasChordModel(context: Context): Boolean =
    OtaModelManager(context).installedModelFiles() != null || hasBundledChordModel(context)

/**
 * Prefers an OTA model downloaded in Settings, then `assets/chord_model/`, or falls back to
 * sample chords when neither exists. Broken model files fail loudly instead of using samples.
 */
fun createChordDetector(context: Context): ChordDetector {
    OtaModelManager(context).installedModelFiles()?.let { (modelFile, configFile) ->
        return OnnxChordDetector(
            modelFile.readBytes(),
            ModelConfig.parse(configFile.readText(Charsets.UTF_8)),
        )
    }
    if (!hasBundledChordModel(context)) return SampleChordDetector()
    fun read(name: String) = context.assets.open("$MODEL_FOLDER/$name").use { it.readBytes() }
    return OnnxChordDetector(read("model.onnx"), ModelConfig.parse(read("config.json").decodeToString()))
}

private const val MODEL_FOLDER = "chord_model"
