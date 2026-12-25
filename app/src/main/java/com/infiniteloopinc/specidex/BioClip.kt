package com.infiniteloopinc.specidex

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.nio.channels.FileChannel
import kotlin.math.exp

/**
 * BioCLIP (imageomics/bioclip, MIT licence) running on the phone with ONNX Runtime.
 *
 * The image encoder turns a photo into a list of numbers; each species has a list
 * computed from its description beforehand (tools/model_pack.py). The closest
 * descriptions are the likeliest species. Keep in sync with tools/compare_models.py.
 */
class BioClip private constructor(
    private val env: OrtEnvironment,
    private val session: OrtSession,
    private val ids: List<String>,
    private val text: ShortBuffer, // ids.size x dim float16 values, read straight from the installed app
    private val dim: Int,
    private val logitScale: Float,
    private val mean: FloatArray,
    private val std: FloatArray,
    private val size: Int,
    /** How sure the app must be before naming a species, tuned per model (tools/model_pack.py tune). */
    val minConfidence: Float,
    val minLead: Float,
) : AutoCloseable {

    /** Probability for every row in [ids], averaged over the given square crops. */
    fun probabilities(crops: List<Bitmap>): FloatArray {
        val embeddings = crops.map { embed(it) }
        val logits = List(crops.size) { FloatArray(ids.size) }
        val row = ShortArray(dim)
        val values = FloatArray(dim)
        val halves = HALVES
        val rows = text.duplicate()
        rows.position(0)
        for (r in ids.indices) {
            rows.get(row)
            for (k in 0 until dim) values[k] = halves[row[k].toInt() and 0xFFFF]
            for (c in embeddings.indices) {
                val e = embeddings[c]
                var dot = 0f
                for (k in 0 until dim) dot += values[k] * e[k]
                logits[c][r] = logitScale * dot
            }
        }
        val avg = FloatArray(ids.size)
        for (l in logits) {
            val max = l.max()
            var total = 0.0
            for (r in l.indices) { l[r] = exp(l[r] - max); total += l[r] }
            for (r in l.indices) avg[r] += (l[r] / total).toFloat() / crops.size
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

        /** Every float16 value as a float, so reading the descriptions is a simple lookup. */
        private val HALVES by lazy { FloatArray(65536) { halfToFloat(it.toShort()) } }

        fun load(context: Context): BioClip? {
            val assets = context.assets
            val files = assets.list(DIR)?.toSet() ?: return null
            if (!files.containsAll(listOf("visual_int8.onnx", "text_f16.bin", "meta.json"))) return null

            val meta = JSONObject(assets.open("$DIR/meta.json").bufferedReader().use { it.readText() })
            val idsJson = meta.getJSONArray("ids")
            val ids = List(idsJson.length()) { idsJson.getString(it) }
            val dim = meta.getInt("dim")
            fun floats(key: String) = meta.getJSONArray(key).let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }

            // Species descriptions stay in the installed file; only the parts being read take up memory.
            val text = assets.openFd("$DIR/text_f16.bin").use { fd ->
                fd.createInputStream().channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
            }.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            require(text.remaining() == ids.size * dim) { "BioCLIP text size mismatch" }

            // ONNX Runtime wants a file path for large models; copy it out of the APK once.
            val model = File(context.noBackupFilesDir, "bioclip_visual_int8.onnx")
            val expected = assets.openFd("$DIR/visual_int8.onnx").use { it.length }
            if (!model.exists() || model.length() != expected) {
                model.delete() // an older model: make room first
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
                meta.optDouble("min_confidence", 0.5).toFloat(), meta.optDouble("min_lead", 1.6).toFloat(),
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
