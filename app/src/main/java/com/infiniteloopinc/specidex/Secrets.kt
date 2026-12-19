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
import kotlin.math.min

/** A hidden, just-for-fun catch: toys, statues and festival creatures. No points. */
data class SecretInfo(
    val key: String,
    val name: String,
    val label: String,
    val emoji: String,
    val description: String,
    val fact: String,
)

object Secrets {
    val all = listOf(
        SecretInfo(
            "trex", "Tyrannosaurus rex", "Tyrannosaurus rex", "🦖",
            "A recreation of the famous predator: a toy, a model or an animatronic. The real T. rex lived about 68 to 66 million years ago in what is now western North America.",
            "T. rex lived closer in time to us than to Stegosaurus: about 66 million years separate T. rex from today, while Stegosaurus lived around 150 million years ago.",
        ),
        SecretInfo(
            "pteranodon", "Pterodactyl", "Pteranodon", "🦅",
            "A recreation of a flying reptile. The big crested \"pterodactyl\" most people picture is usually Pteranodon, which soared over the seas of North America about 86 to 84 million years ago.",
            "Pterosaurs like Pteranodon weren't dinosaurs: they were flying reptiles, close cousins of the dinosaurs. The name Pteranodon means \"toothless wing\", and it really had no teeth.",
        ),
        SecretInfo(
            "triceratops", "Triceratops", "Triceratops", "🦕",
            "A recreation of the three-horned plant-eater that shared its world with T. rex, about 68 to 66 million years ago.",
            "Triceratops means \"three-horned face\". Its skull was one of the largest of any land animal ever, more than 2 metres long.",
        ),
        SecretInfo(
            "mammoth", "Woolly mammoth", "Mammuthus primigenius", "🦣",
            "A recreation of the shaggy Ice Age elephant that roamed the cold grasslands of Europe, Asia and North America.",
            "Woolly mammoths were still alive when the Egyptian pyramids were being built: the last ones lived on Wrangel Island in the Arctic until about 4,000 years ago.",
        ),
        SecretInfo(
            "eastern_dragon", "Eastern dragon", "Long", "🐉",
            "The long, serpent-like dragon of China and East Asia, seen in festival dances, temples and decorations.",
            "Chinese dragons usually have no wings, yet they're said to fly. They're linked with water, rain and good fortune, and the dragon is one of the 12 animals of the Chinese zodiac.",
        ),
        SecretInfo(
            "western_dragon", "Western dragon", "Draco occidentalis", "🐲",
            "The winged, four-legged dragon of European legend, found in statues, carvings, coats of arms and flags.",
            "The red dragon has been a symbol of Wales for centuries, and Wales is one of very few countries with a dragon on its national flag.",
        ),
        SecretInfo(
            "teddy", "Teddy bear", "Ursus plushicus", "🧸",
            "The world's most-hugged bear. Found on beds, shelves and in toy shops everywhere.",
            "Teddy bears are named after US President Theodore \"Teddy\" Roosevelt, after a 1902 cartoon showed him refusing to shoot a bear that had been tied up for him.",
        ),
        SecretInfo(
            "rubber_duck", "Rubber duck", "Anas plasticus", "🦆",
            "A classic bath-time companion. It doesn't quack, but it floats perfectly.",
            "In 1992 a shipping container spilled about 28,000 plastic bath toys, including yellow ducks, into the Pacific. Some washed up years later thousands of kilometres away, helping scientists study ocean currents.",
        ),
        SecretInfo(
            "unicorn", "Unicorn", "Equus monoceros", "🦄",
            "The one-horned horse of legend, seen in toys, statues and coats of arms.",
            "The unicorn is Scotland's national animal, and it appears on the Scottish royal coat of arms.",
        ),
    )
    val byKey: Map<String, SecretInfo> = all.associateBy { it.key }
    const val PREFIX = "secret:"

    fun species(id: String): Species? {
        val s = byKey[id.removePrefix(PREFIX)] ?: return null
        return Species(
            id = id, sci = s.label, common = s.name, group = "secret", rank = "SECRET",
            cls = null, order = null, family = null, occ = null, iucn = null,
            rarity = Rarity.SECRET, summary = s.description, fact = s.fact,
        )
    }
}

/**
 * Spots secret catches with MobileCLIP-S1 (Apple, open weights). Each secret is compared with
 * descriptions of real look-alikes in their usual settings ("a wild duck on a lake"), and only
 * awarded when it clearly wins. Rule and settings come from tools/secrets_test.py.
 */
class SecretDetector private constructor(
    private val env: OrtEnvironment,
    private val session: OrtSession,
    private val keys: List<String>,
    private val secretCount: Int,
    private val text: FloatArray,
    private val dim: Int,
    private val logitScale: Float,
    private val mean: FloatArray,
    private val std: FloatArray,
    private val size: Int,
) : AutoCloseable {

    fun detect(bitmap: Bitmap): Pair<String, Float>? {
        val avg = FloatArray(keys.size)
        for (zoom in ZOOMS) {
            val side = (min(bitmap.width, bitmap.height) * zoom).toInt().coerceAtLeast(1)
            val crop = Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
            val e = embed(crop)
            if (crop !== bitmap) crop.recycle()
            val logits = FloatArray(keys.size) { r ->
                var dot = 0f
                for (k in 0 until dim) dot += text[r * dim + k] * e[k]
                logitScale * dot
            }
            val max = logits.max()
            var total = 0.0
            for (r in logits.indices) { logits[r] = exp(logits[r] - max); total += logits[r] }
            for (r in logits.indices) avg[r] += (logits[r] / total).toFloat() / ZOOMS.size
        }
        var best = 0
        for (i in 1 until secretCount) if (avg[i] > avg[best]) best = i
        var real = 0f
        for (i in secretCount until keys.size) if (avg[i] > real) real = avg[i]
        val key = keys[best]
        val margin = if (key == "pteranodon") PTERO_MARGIN else MARGIN
        return if (avg[best] >= MIN_PROB && avg[best] >= margin * real) key to avg[best] else null
    }

    private fun embed(square: Bitmap): FloatArray {
        var b = square
        while (b.width >= size * 2) {
            val half = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
            if (b !== square) b.recycle()
            b = half
        }
        val img = Bitmap.createScaledBitmap(b, size, size, true)
        if (b !== square && b !== img) b.recycle()
        val px = IntArray(size * size)
        img.getPixels(px, 0, size, 0, 0, size, size)
        if (img !== square) img.recycle()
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
                return (out[0].value as Array<FloatArray>)[0]
            }
        }
    }

    override fun close() = session.close()

    companion object {
        private val ZOOMS = listOf(1.0f, 0.7f, 0.45f)
        private const val MIN_PROB = 0.5f
        private const val MARGIN = 4f
        private const val PTERO_MARGIN = 8f // flying seabirds can look like pterodactyls
        private const val DIR = "secrets"

        fun load(context: Context): SecretDetector? {
            val assets = context.assets
            val files = assets.list(DIR)?.toSet() ?: return null
            if (!files.containsAll(listOf("visual_int8.onnx", "text_f16.bin", "meta.json"))) return null
            val meta = JSONObject(assets.open("$DIR/meta.json").bufferedReader().use { it.readText() })
            val keysJson = meta.getJSONArray("keys")
            val keys = List(keysJson.length()) { keysJson.getString(it) }
            val dim = meta.getInt("dim")
            fun floats(k: String) = meta.getJSONArray(k).let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }
            val raw = assets.open("$DIR/text_f16.bin").use { it.readBytes() }
            val halves = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val text = FloatArray(halves.remaining()) { BioClip.halfToFloat(halves.get(it)) }
            require(text.size == keys.size * dim) { "secrets text size mismatch" }

            val model = File(context.noBackupFilesDir, "secrets_visual_int8.onnx")
            val expected = assets.openFd("$DIR/visual_int8.onnx").use { it.length }
            if (!model.exists() || model.length() != expected) {
                val tmp = File(model.parentFile, model.name + ".tmp")
                assets.open("$DIR/visual_int8.onnx").use { i -> tmp.outputStream().use { i.copyTo(it, 1 shl 20) } }
                tmp.renameTo(model)
            }
            val env = OrtEnvironment.getEnvironment()
            val session = env.createSession(model.absolutePath, OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) })
            return SecretDetector(
                env, session, keys, meta.getInt("secret_count"), text, dim,
                meta.getDouble("logit_scale").toFloat(), floats("mean"), floats("std"), meta.getInt("size"),
            )
        }
    }
}
