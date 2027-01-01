package com.ksaetone.app.chords

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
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

/** Runs a `model.onnx` from a ksae-tone-ai release. */
class OnnxChordDetector(model: ByteArray, private val config: ModelConfig) : ChordDetector {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        environment.createSession(model, options)
    }

    private val lock = Any()
    private var inUse = 0
    private var closeRequested = false
    private var closed = false

    override val sampleRate = config.sampleRate
    override val isSample = false

    /**
     * The song goes through in one piece. The model scales its input by the loudest sample, so
     * a quiet passage sent on its own would be scaled differently and could get other chords.
     */
    override fun detect(audio: FloatArray): List<ChordSegment> {
        synchronized(lock) {
            check(!closeRequested && !closed) { "Chord detector has been closed" }
            inUse++
        }
        val chords = try {
            val shape = longArrayOf(1, audio.size.toLong())
            OnnxTensor.createTensor(environment, FloatBuffer.wrap(audio), shape).use { input ->
                session.run(mapOf("audio" to input)).use { result ->
                    val output = result["logits"].get() as OnnxTensor
                    val (_, frames, classes) = output.info.shape.map { it.toInt() }
                    check(classes == config.labels.size) {
                        "The model has $classes classes but config.json has ${config.labels.size} labels"
                    }
                    val logits = output.floatBuffer
                    List(frames) { frame ->
                        val offset = frame * classes
                        var best = 0
                        var bestScore = logits[offset]
                        for (c in 1 until classes) {
                            val score = logits[offset + c]
                            if (score > bestScore) {
                                bestScore = score
                                best = c
                            }
                        }
                        config.labels[best]
                    }
                }
            }
        } finally {
            val shouldClose = synchronized(lock) {
                inUse--
                if (inUse == 0 && closeRequested && !closed) {
                    closed = true
                    true
                } else {
                    false
                }
            }
            if (shouldClose) session.close()
        }
        return segmentsFromFrames(
            chords,
            frameSeconds = config.hopLength.toDouble() / sampleRate,
            songSeconds = audio.size.toDouble() / sampleRate,
        )
    }

    override fun close() {
        val shouldClose = synchronized(lock) {
            closeRequested = true
            if (inUse == 0 && !closed) {
                closed = true
                true
            } else {
                false
            }
        }
        if (shouldClose) session.close()
    }
}
