package com.infiniteloopinc.specidex

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.exp

/**
 * BioCLIP (imageomics/bioclip, MIT licence) running on the phone with ONNX Runtime.
 *
 * The image encoder turns a photo into 512 numbers; each species has 512 numbers
 * computed from its description at build time (tools/bioclip_export.py). The closest
 * descriptions are the likeliest species. Keep in sync with tools/eval_accuracy.py.
 */
class BioClip private constructor(
    private val env: OrtEnvironment,
    private val session: OrtSession,
    private val ids: List<String>,
    private val text: FloatArray, // ids.size x dim, row-major
    private val dim: Int,
    private val logitScale: Float,
    private val mean: FloatArray,
    private val std: FloatArray,
    private val size: Int,
) : AutoCloseable {

    /** Probability for every row in [ids], averaged over the given square crops. */
    fun probabilities(crops: List<Bitmap>): FloatArray {
        val avg = FloatArray(ids.size)
        for (c in crops) {
            val e = embed(c)
            val logits = FloatArray(ids.size)
            var max = Float.NEGATIVE_INFINITY
            for (r in ids.indices) {
                var dot = 0f
                val base = r * dim
                for (k in 0 until dim) dot += text[base + k] * e[k]
                logits[r] = logitScale * dot
                if (logits[r] > max) max = logits[r]
            }
            var total = 0.0
            for (r in logits.indices) { logits[r] = exp(logits[r] - max); total += logits[r] }
            for (r in logits.indices) avg[r] += (logits[r] / total).toFloat() / crops.size
        }
        return avg
    }

    fun id(row: Int): String = ids[row]

    val rowCount: Int get() = ids.size

    private fun embed(square: Bitmap): FloatArray {
        val img = if (square.width == size && square.height == size) square
        else Bitmap.createScaledBitmap(square, size, size, true)
        val px = IntArray(size * size)
        img.getPixels(px, 0, size, 0, 0, size, size)
        if (img !== square) img.recycle()

        // NCHW float input, CLIP normalisation.
        val plane = size * size
        val buf = FloatBuffer.allocate(3 * plane)
        for (i in 0 until plane) {
            val p = px[i]
            buf.put(i, (((p shr 16) and 0xFF) / 255f - mean[0]) / std[0])
            buf.put(plane + i, (((p shr 8) and 0xFF) / 255f - mean[1]) / std[1])
            buf.put(2 * plane + i, ((p and 0xFF) / 255f - mean[2]) / std[2])
        }
        OnnxTensor.createTensor(env, buf, longArrayOf(1, 3, size.toLong(), size.toLong())).use { input ->
            session.run(mapOf("pixels" to input)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val e = (out[0].value as Array<FloatArray>)[0]
                return e
            }
        }
    }

    override fun close() {
        session.close()
    }

    companion object {
        private const val DIR = "bioclip"

        fun load(context: Context): BioClip? {
            val assets = context.assets
            val files = assets.list(DIR)?.toSet() ?: return null
            if (!files.containsAll(listOf("visual_int8.onnx", "text_f16.bin", "meta.json"))) return null

            val meta = JSONObject(assets.open("$DIR/meta.json").bufferedReader().use { it.readText() })
            val idsJson = meta.getJSONArray("ids")
            val ids = List(idsJson.length()) { idsJson.getString(it) }
            val dim = meta.getInt("dim")
            fun floats(key: String) = meta.getJSONArray(key).let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }

            // Species descriptions: float16 on disk -> float32 in memory.
            val raw = assets.open("$DIR/text_f16.bin").use { it.readBytes() }
            val halves = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val text = FloatArray(halves.remaining()) { halfToFloat(halves.get(it)) }
            require(text.size == ids.size * dim) { "BioCLIP text size mismatch" }

            // ONNX Runtime wants a file path for large models; copy it out of the APK once.
            val model = File(context.noBackupFilesDir, "bioclip_visual_int8.onnx")
            val expected = assets.openFd("$DIR/visual_int8.onnx").use { it.length }
            if (!model.exists() || model.length() != expected) {
                val tmp = File(model.parentFile, model.name + ".tmp")
                assets.open("$DIR/visual_int8.onnx").use { input -> tmp.outputStream().use { input.copyTo(it, 1 shl 20) } }
                tmp.renameTo(model)
            }
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(4)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val session = env.createSession(model.absolutePath, opts)
            return BioClip(
                env, session, ids, text, dim,
                meta.getDouble("logit_scale").toFloat(), floats("mean"), floats("std"), meta.getInt("size"),
            )
        }

        fun halfToFloat(h: Short): Float {
            val bits = h.toInt() and 0xFFFF
            val sign = bits and 0x8000
            val exponent = (bits ushr 10) and 0x1F
            val mantissa = bits and 0x3FF
            val f = when (exponent) {
                0 -> if (mantissa == 0) 0f else mantissa * 5.9604645E-8f // subnormal: m * 2^-24
                0x1F -> if (mantissa == 0) Float.POSITIVE_INFINITY else Float.NaN
                else -> java.lang.Float.intBitsToFloat(((exponent + 112) shl 23) or (mantissa shl 13))
            }
            return if (sign != 0) -f else f
        }
    }
}
