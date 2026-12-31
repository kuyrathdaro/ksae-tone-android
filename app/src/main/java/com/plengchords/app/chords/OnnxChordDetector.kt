package com.plengchords.app.chords

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import java.nio.FloatBuffer
import org.json.JSONObject

/** The parts of a model release's `config.json` that the app needs. */
data class ModelConfig(val labels: List<String>, val sampleRate: Int, val hopLength: Int) {
    companion object {
        fun parse(json: String): ModelConfig {
            val config = JSONObject(json)
            val labels = config.getJSONArray("labels")
            val features = config.getJSONObject("features")
            return ModelConfig(
                labels = List(labels.length()) { labels.getString(it) },
                sampleRate = features.getInt("sample_rate"),
                hopLength = features.getInt("hop_length"),
            )
        }
    }
}

/** Runs a `model.onnx` from a pleng-chords-ai release. */
class OnnxChordDetector(model: ByteArray, private val config: ModelConfig) : ChordDetector {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = environment.createSession(model)

    override val sampleRate = config.sampleRate
    override val isSample = false

    /**
     * The song goes through in one piece. The model scales its input by the loudest sample, so
     * a quiet passage sent on its own would be scaled differently and could get other chords.
     */
    override fun detect(audio: FloatArray): List<ChordSegment> {
        val shape = longArrayOf(1, audio.size.toLong())
        val chords = OnnxTensor.createTensor(environment, FloatBuffer.wrap(audio), shape).use { input ->
            session.run(mapOf("audio" to input)).use { result ->
                val output = result["logits"].get() as OnnxTensor
                val (_, frames, classes) = output.info.shape.map { it.toInt() }
                check(classes == config.labels.size) {
                    "The model has $classes classes but config.json has ${config.labels.size} labels"
                }
                val logits = output.floatBuffer
                List(frames) { frame ->
                    config.labels[(0 until classes).maxBy { logits[frame * classes + it] }]
                }
            }
        }
        return segmentsFromFrames(
            chords,
            frameSeconds = config.hopLength.toDouble() / sampleRate,
            songSeconds = audio.size.toDouble() / sampleRate,
        )
    }
}
