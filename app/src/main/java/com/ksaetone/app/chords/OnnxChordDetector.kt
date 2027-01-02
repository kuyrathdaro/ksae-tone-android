package com.ksaetone.app.chords

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.exp
import org.json.JSONArray
import org.json.JSONObject

/** Structured chord vocabulary produced by `ksae-tone-ai` PR #5 (`root`, `quality`, `bass`). */
data class StructuredVocab(
    val roots: List<String>,
    val qualities: List<String>,
    val basses: List<String>,
)

/** The parts of a model release's `config.json` that the app needs (legacy or structured). */
data class ModelConfig(
    val labels: List<String>,
    val sampleRate: Int,
    val hopLength: Int,
    val vocab: StructuredVocab? = null,
) {
    companion object {
        fun parse(json: String): ModelConfig {
            val config = JSONObject(json)
            val features = config.getJSONObject("features")
            val sampleRate = features.getInt("sample_rate")
            val hopLength = features.getInt("hop_length")
            return if (config.has("vocab")) {
                val vocabObj = config.getJSONObject("vocab")
                ModelConfig(
                    labels = emptyList(),
                    sampleRate = sampleRate,
                    hopLength = hopLength,
                    vocab = StructuredVocab(
                        roots = vocabObj.getJSONArray("roots").toStringList(),
                        qualities = vocabObj.getJSONArray("qualities").toStringList(),
                        basses = vocabObj.getJSONArray("basses").toStringList(),
                    ),
                )
            } else {
                ModelConfig(
                    labels = config.getJSONArray("labels").toStringList(),
                    sampleRate = sampleRate,
                    hopLength = hopLength,
                    vocab = null,
                )
            }
        }

        private fun JSONArray.toStringList(): List<String> = List(length()) { getString(it) }
    }
}

private val BASIC_MAJOR_NAMES = setOf("maj", "7", "maj7", "sus2", "sus4", "aug", "6")
private val BASIC_MINOR_NAMES = setOf("min", "min7", "dim", "dim7", "hdim7", "min6")
private val QUALITY_SUFFIX = mapOf(
    "N" to "",
    "maj" to "",
    "min" to "m",
    "7" to "7",
    "maj7" to "maj7",
    "min7" to "m7",
    "sus2" to "sus2",
    "sus4" to "sus4",
    "dim" to "dim",
    "dim7" to "dim7",
    "hdim7" to "m7b5",
    "aug" to "aug",
    "6" to "6",
    "min6" to "m6",
)

/**
 * Decodes structured 3-head logits (`(frames, classes)` flattened row-major) into aligned
 * `(basic, rich)` chord labels, mirroring `ksae_tone.decode.decode_frames`.
 */
internal fun decodeStructuredFrames(
    rootLogits: FloatArray,
    qualityLogits: FloatArray,
    bassLogits: FloatArray,
    frames: Int,
    vocab: StructuredVocab,
    smoothFrames: Int = 5,
    bassThreshold: Float = 0.5f,
): Pair<List<String>, List<String>> {
    if (frames <= 0) return emptyList<String>() to emptyList()
    val rootClasses = vocab.roots.size
    val qualClasses = vocab.qualities.size
    val bassClasses = vocab.basses.size
    val rootProbs = smoothProbs(softmaxRows(rootLogits, frames, rootClasses), frames, rootClasses, smoothFrames)
    val qualProbs = smoothProbs(softmaxRows(qualityLogits, frames, qualClasses), frames, qualClasses, smoothFrames)
    val bassProbs = smoothProbs(softmaxRows(bassLogits, frames, bassClasses), frames, bassClasses, smoothFrames)

    val noChordRoot = vocab.roots.indexOf(NO_CHORD)
    val noChordQual = vocab.qualities.indexOf(NO_CHORD)
    val majorIndices = vocab.qualities.indices.filter { vocab.qualities[it] in BASIC_MAJOR_NAMES }
    val minorIndices = vocab.qualities.indices.filter { vocab.qualities[it] in BASIC_MINOR_NAMES }

    val basic = ArrayList<String>(frames)
    val rich = ArrayList<String>(frames)
    for (frame in 0 until frames) {
        val rOff = frame * rootClasses
        val qOff = frame * qualClasses
        val bOff = frame * bassClasses

        var rootId = 0
        var bestRoot = rootProbs[rOff]
        for (c in 1 until rootClasses) {
            val p = rootProbs[rOff + c]
            if (p > bestRoot) {
                bestRoot = p
                rootId = c
            }
        }

        // Basic mode sums probabilities over major-family vs minor-family qualities.
        val pNoChord = if (noChordQual >= 0) qualProbs[qOff + noChordQual] else 0f
        var pMaj = 0f
        for (c in majorIndices) pMaj += qualProbs[qOff + c]
        var pMin = 0f
        for (c in minorIndices) pMin += qualProbs[qOff + c]

        val rootName = vocab.roots[rootId]
        val basicLabel = if (rootId == noChordRoot || pNoChord >= maxOf(pMaj, pMin)) {
            NO_CHORD
        } else if (pMin > pMaj) {
            "${rootName}m"
        } else {
            rootName
        }

        // Rich mode uses argmax quality plus a confident non-root slash bass.
        var qualId = 0
        var bestQual = qualProbs[qOff]
        for (c in 1 until qualClasses) {
            val p = qualProbs[qOff + c]
            if (p > bestQual) {
                bestQual = p
                qualId = c
            }
        }
        val richLabel = if (rootId == noChordRoot || qualId == noChordQual) {
            NO_CHORD
        } else {
            val qualName = vocab.qualities[qualId]
            val suffix = QUALITY_SUFFIX[qualName].orEmpty()
            val symbol = rootName + suffix
            if (bassClasses > 1) {
                var bestBass = 1
                var bestBassProb = bassProbs[bOff + 1]
                for (c in 2 until bassClasses) {
                    val p = bassProbs[bOff + c]
                    if (p > bestBassProb) {
                        bestBassProb = p
                        bestBass = c
                    }
                }
                val bassName = vocab.basses[bestBass]
                if (bestBassProb >= bassThreshold && bassName != NO_CHORD && bassName != rootName) {
                    "$symbol/$bassName"
                } else {
                    symbol
                }
            } else {
                symbol
            }
        }
        basic += basicLabel
        rich += richLabel
    }
    return basic to rich
}

private fun softmaxRows(logits: FloatArray, rows: Int, cols: Int): FloatArray {
    val probs = FloatArray(rows * cols)
    for (r in 0 until rows) {
        val off = r * cols
        var maxVal = logits[off]
        for (c in 1 until cols) {
            if (logits[off + c] > maxVal) maxVal = logits[off + c]
        }
        var sum = 0.0
        for (c in 0 until cols) {
            val e = exp((logits[off + c] - maxVal).toDouble())
            probs[off + c] = e.toFloat()
            sum += e
        }
        val inv = if (sum > 0.0) (1.0 / sum).toFloat() else 0f
        for (c in 0 until cols) probs[off + c] *= inv
    }
    return probs
}

/** Center-weighted triangular moving average over frames, with edge padding. */
private fun smoothProbs(probs: FloatArray, rows: Int, cols: Int, window: Int): FloatArray {
    if (window <= 1 || rows <= 1) return probs
    val radius = window / 2
    if (radius == 0) return probs
    val kernelSize = radius * 2 + 1
    val kernel = FloatArray(kernelSize) { i ->
        (if (i <= radius) i + 1 else kernelSize - i).toFloat()
    }
    val weightSum = kernel.sum()
    for (i in kernel.indices) kernel[i] /= weightSum

    val out = FloatArray(rows * cols)
    for (r in 0 until rows) {
        val outOff = r * cols
        for (k in 0 until kernelSize) {
            val srcRow = (r + k - radius).coerceIn(0, rows - 1)
            val srcOff = srcRow * cols
            val w = kernel[k]
            for (c in 0 until cols) {
                out[outOff + c] += probs[srcOff + c] * w
            }
        }
    }
    return out
}

/** Runs a `model.onnx` from a ksae-tone-ai release (structured 3-head or legacy 25-class). */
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
        val songSeconds = audio.size.toDouble() / sampleRate
        val frameSeconds = config.hopLength.toDouble() / sampleRate
        return try {
            val shape = longArrayOf(1, audio.size.toLong())
            OnnxTensor.createTensor(environment, FloatBuffer.wrap(audio), shape).use { input ->
                session.run(mapOf("audio" to input)).use { result ->
                    val vocab = config.vocab
                    if (vocab != null) {
                        val rootTensor = result["root_logits"].get() as OnnxTensor
                        val qualTensor = result["quality_logits"].get() as OnnxTensor
                        val bassTensor = result["bass_logits"].get() as OnnxTensor
                        val (_, frames, rootClasses) = rootTensor.info.shape.map { it.toInt() }
                        val qualClasses = qualTensor.info.shape[2].toInt()
                        val bassClasses = bassTensor.info.shape[2].toInt()
                        check(rootClasses == vocab.roots.size) {
                            "root_logits has $rootClasses classes, config has ${vocab.roots.size}"
                        }
                        check(qualClasses == vocab.qualities.size) {
                            "quality_logits has $qualClasses classes, config has ${vocab.qualities.size}"
                        }
                        check(bassClasses == vocab.basses.size) {
                            "bass_logits has $bassClasses classes, config has ${vocab.basses.size}"
                        }
                        val rootData = FloatArray(frames * rootClasses).also { rootTensor.floatBuffer.get(it) }
                        val qualData = FloatArray(frames * qualClasses).also { qualTensor.floatBuffer.get(it) }
                        val bassData = FloatArray(frames * bassClasses).also { bassTensor.floatBuffer.get(it) }
                        val (basic, rich) = decodeStructuredFrames(
                            rootData, qualData, bassData, frames, vocab,
                        )
                        segmentsFromStructuredFrames(basic, rich, frameSeconds, songSeconds)
                    } else {
                        val output = result["logits"].get() as OnnxTensor
                        val (_, frames, classes) = output.info.shape.map { it.toInt() }
                        check(classes == config.labels.size) {
                            "The model has $classes classes but config.json has ${config.labels.size} labels"
                        }
                        val logits = output.floatBuffer
                        val chords = List(frames) { frame ->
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
                        segmentsFromFrames(chords, frameSeconds, songSeconds)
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
