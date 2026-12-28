package com.infiniteloopinc.specidex

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

data class Candidate(
    val species: Species,
    val variant: String?,
    val score: Float,
)

/** A photo to identify, and where in it the subject is if the player marked it (in parts of the photo, 0 to 1). */
class View(val photo: Bitmap, val box: RectF? = null)

/**
 * The app's single answer for a photo. [exact] is false when it could only tell the
 * family or order (e.g. "Unidentified spider"); [candidate] is null when it can't tell at all.
 */
data class Identification(
    val candidate: Candidate?,
    val exact: Boolean,
    val alternatives: List<Candidate>,
    /** Key of a secret catch (see Secrets), when the photo shows one. */
    val secret: String? = null,
    /** Country used as a hint, if any. */
    val country: String? = null,
    /** Everything the photo could reasonably show, unlikely ones included: used to warn about dangerous lookalikes. */
    val possible: List<Candidate> = emptyList(),
)

/** Which models to run. Only AUTO is offered in the app so players can't steer the answer. */
enum class Mode(val label: String, val models: List<String>, val groups: Set<String>?) {
    AUTO("Auto", listOf("birds", "insects", "plants", "general"), null),
    BUG("Bug", listOf("insects", "general"), setOf("insect", "arachnid", "other")),
    BIRD("Bird", listOf("birds", "general"), setOf("bird")),
    PLANT("Plant", listOf("plants"), setOf("plant")),
    ANIMAL("Animal", listOf("general"), setOf("mammal", "reptile", "amphibian", "fish", "crustacean", "mollusc", "other")),
}

/** Runs the bundled TensorFlow Lite models entirely on the phone. */
class Classifier(context: Context, private val db: SpeciesDb) : AutoCloseable {

    private class Model(
        val interpreter: Interpreter,
        val labels: List<LabelRef?>,
        val width: Int,
        val height: Int,
        val inType: DataType,
        val outType: DataType,
        val outScale: Float,
        val outZero: Int,
        val outSize: Int,
    )

    init { ModelFile.deleteOldCopies(context) }

    private val models = LinkedHashMap<String, Model>()
    val loadedModels: Set<String> get() = models.keys

    /** BioCLIP, when this build includes it; otherwise the older TFLite models are used. */
    private val bio: BioClip? = try {
        BioClip.load(context)
    } catch (e: Throwable) {
        android.util.Log.e("Specidex", "BioCLIP failed to load", e)
        null
    }
    val usesBioClip: Boolean get() = bio != null
    private val minConfidence = bio?.minConfidence ?: 0.5f
    private val minLead = bio?.minLead ?: 1.6f

    private val secrets: SecretDetector? = try {
        SecretDetector.load(context)
    } catch (e: Throwable) {
        android.util.Log.e("Specidex", "Secret detector failed to load", e)
        null
    }

    /** Per-row weights for a country: species not recorded there count for less. */
    private val countryWeights = HashMap<String, FloatArray>()

    private fun weightsFor(country: String, b: BioClip): FloatArray = countryWeights.getOrPut(country) {
        FloatArray(b.rowCount) { row ->
            val sp = db[b.id(row)]
            if (sp == null || sp.countries.isEmpty() || country in sp.countries) 1f else OTHER_COUNTRY_WEIGHT
        }
    }

    init {
        val files = if (bio != null) emptySet() else context.assets.list("models")?.toSet() ?: emptySet()
        for (name in listOf("birds", "insects", "plants", "general")) {
            val labels = db.models[name] ?: continue
            if ("$name.tflite" !in files) continue
            try {
                val interpreter = Interpreter(mapAsset(context, "models/$name.tflite"), Interpreter.Options().setNumThreads(4))
                val inT = interpreter.getInputTensor(0)
                val outT = interpreter.getOutputTensor(0)
                val shape = inT.shape() // [1, h, w, 3]
                val q = outT.quantizationParams()
                models[name] = Model(
                    interpreter = interpreter,
                    labels = labels,
                    width = shape[2],
                    height = shape[1],
                    inType = inT.dataType(),
                    outType = outT.dataType(),
                    outScale = if (q.scale == 0f) 1f / 255f else q.scale,
                    outZero = q.zeroPoint,
                    outSize = outT.shape().last(),
                )
            } catch (e: Exception) {
                android.util.Log.e("Specidex", "Could not load model $name", e)
            }
        }
    }

    /** Set by [rank]: see [Identification.possible]. */
    private var possible: List<Candidate> = emptyList()

    @Synchronized
    fun identify(views: List<View>, country: String? = null): Identification {
        val first = views.first()
        // A curio only has to be recognised in the first photo, where the player marked it.
        val area = first.box?.let { around(first.photo, it, MARGINS.last()) } ?: first.photo
        val curio = secrets?.detect(area)
        if (area !== first.photo) area.recycle()
        curio?.let { (key, score) ->
            val sp = db[Secrets.PREFIX + key]
            if (sp != null) return Identification(Candidate(sp, null, score), true, emptyList(), secret = key)
        }
        val ranked = rank(views, Mode.AUTO, country)
        val sure = when {
            views.size > 1 -> maxOf(minConfidence, SURE_WITH_TWO)
            first.box != null -> maxOf(minConfidence, SURE_WITH_BOX)
            else -> minConfidence
        }
        val found = identifySpecies(ranked, sure)
        return found.copy(country = country, possible = possible.ifEmpty { ranked })
    }

    private fun identifySpecies(ranked: List<Candidate>, sure: Float): Identification {
        if (ranked.isEmpty()) return Identification(null, false, emptyList())

        // Only species-level labels can be an exact answer. Broad labels from the general
        // model ("Dragonfly", "Pelican") support a group-level catch instead, and don't
        // count against a specialist's species from the same order.
        val top = ranked.firstOrNull { isSpecies(it.species) }
        if (top != null) {
            val rival = ranked.filter { it !== top && !(!isSpecies(it.species) && it.species.order == top.species.order) }
                .maxOfOrNull { it.score } ?: 0f
            if (top.score >= sure && top.score >= rival * minLead) {
                return Identification(top, true, ranked.filter { it !== top })
            }
        }

        // Not sure which species: if the likely ones share a genus, family, order or class,
        // award that instead, e.g. three spider species -> "Unidentified spider".
        val ranks: List<Pair<String, (Species) -> String?>> = listOf(
            "genus" to { sp: Species -> genusOf(sp) },
            "family" to { sp: Species -> sp.family },
            "order" to { sp: Species -> sp.order },
            "class" to { sp: Species -> sp.cls },
        )
        for ((rankName, key) in ranks) {
            val sums = HashMap<String, Float>()
            for (c in ranked) key(c.species)?.let { sums[it] = (sums[it] ?: 0f) + c.score }
            val (taxon, sum) = sums.maxByOrNull { it.value } ?: continue
            if (sum >= sure) {
                val example = ranked.first { key(it.species) == taxon }.species
                // If the general model named this group itself, use its name ("Pelican").
                val label = ranked.firstOrNull { !isSpecies(it.species) && it.species.sci == taxon }?.species?.common
                val sp = db.taxon(rankName, taxon, example, label)
                return Identification(Candidate(sp, null, sum.coerceAtMost(1f)), false, ranked)
            }
        }
        return Identification(null, false, ranked)
    }

    private fun rank(views: List<View>, mode: Mode, country: String? = null): List<Candidate> {
        // Look at the photo at three zoom levels and average: small subjects
        // (a moth on a wall) are recognised much better when zoomed in.
        // When the player marked the subject, look at the marked place instead, from close to wider.
        val looks = views.map { v ->
            v.box?.let { box -> MARGINS.map { shrink(around(v.photo, box, it), 224) } }
                ?: ZOOMS.map { shrink(centerCrop(v.photo, it), 224) }
        }
        val crops = looks.flatten()
        val photos = views.map { it.photo }
        bio?.let { b ->
            val probs = combine(looks.map { b.probabilities(it) })
            if (country != null) {
                // Favour species recorded in the chosen country (accuracy test: right answers 36% -> 44%).
                val w = weightsFor(country, b)
                var total = 0f
                for (i in probs.indices) { probs[i] *= w[i]; total += probs[i] }
                if (total > 0f) for (i in probs.indices) probs[i] /= total
            }
            crops.forEach { if (it !in photos) it.recycle() }
            val ranked = ArrayList<Candidate>()
            for (row in probs.indices.sortedByDescending { probs[it] }.take(30)) {
                val sp = db[b.id(row)] ?: continue // also skips the "_none:" non-organism rows
                ranked += Candidate(sp, null, probs[row])
            }
            possible = ranked
            val topScore = ranked.firstOrNull()?.score ?: return emptyList()
            return mergeForms(ranked.filter { it.score >= topScore * 0.15f }.take(6))
        }
        fun avgScores(m: Model): FloatArray {
            val acc = FloatArray(m.outSize)
            for (c in crops) {
                val r = run(m, c)
                for (i in acc.indices) acc[i] += r[i] / crops.size
            }
            return acc
        }
        val general = models["general"]
        val generalScores = general?.let { avgScores(it) }

        // In Auto mode the general model first judges what kind of thing is in the photo
        // (insect, bird, other animal, or none of those - likely a plant). Specialist models
        // always name *something*, so a bird model shown a moth still says "owl"; their
        // scores are scaled down when the general model sees no bird / insect / plant.
        val weights = HashMap<String, Float>()
        if (mode == Mode.AUTO && general != null && generalScores != null) {
            val mass = HashMap<String, Float>()
            val diff = general.labels.size - general.outSize
            for (i in generalScores.indices) {
                val ref = general.labels.getOrNull(i + diff)
                val g = ref?.let { db[it.speciesId]?.group } ?: "none"
                mass[g] = (mass[g] ?: 0f) + generalScores[i]
            }
            fun w(groups: List<String>, floor: Float) =
                ((groups.sumOf { (mass[it] ?: 0f).toDouble() }.toFloat() + floor) / 0.5f).coerceAtMost(1f)
            weights["birds"] = w(listOf("bird"), 0.02f)
            weights["insects"] = w(listOf("insect"), 0.05f)
            weights["plants"] = w(listOf("none"), 0.2f)
        }

        val best = HashMap<String, Candidate>()
        for (name in mode.models) {
            val m = models[name] ?: continue
            val scores = if (name == "general" && generalScores != null) generalScores else avgScores(m)
            val weight = weights[name] ?: 1f
            val diff = m.labels.size - m.outSize
            val top = scores.indices.sortedByDescending { scores[it] }.take(8)
            for (i in top) {
                val score = scores[i] * weight
                if (score < 0.02f) continue
                val ref = m.labels.getOrNull(i + diff) ?: continue
                val sp = db[ref.speciesId] ?: continue
                if (mode.groups != null && sp.group !in mode.groups) continue
                val prev = best[sp.id]
                if (prev == null || prev.score < score) best[sp.id] = Candidate(sp, ref.variant, score)
            }
        }
        crops.forEach { if (it !in photos) it.recycle() }
        val sorted = best.values.sortedByDescending { it.score }
        val topScore = sorted.firstOrNull()?.score ?: 0f
        // Hide long-shot guesses that are far behind the best one.
        return sorted.filter { it.score >= topScore * 0.15f }.take(6)
    }

    private fun run(m: Model, square: Bitmap): FloatArray {
        val scaled = Bitmap.createScaledBitmap(square, m.width, m.height, true)
        val pixels = IntArray(m.width * m.height)
        scaled.getPixels(pixels, 0, m.width, 0, 0, m.width, m.height)
        if (scaled !== square) scaled.recycle()

        val bytesPer = if (m.inType == DataType.FLOAT32) 4 else 1
        val input = ByteBuffer.allocateDirect(pixels.size * 3 * bytesPer).order(ByteOrder.nativeOrder())
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            when (m.inType) {
                DataType.FLOAT32 -> {
                    input.putFloat((r - 127.5f) / 127.5f)
                    input.putFloat((g - 127.5f) / 127.5f)
                    input.putFloat((b - 127.5f) / 127.5f)
                }
                DataType.INT8 -> {
                    input.put((r - 128).toByte()); input.put((g - 128).toByte()); input.put((b - 128).toByte())
                }
                else -> {
                    input.put(r.toByte()); input.put(g.toByte()); input.put(b.toByte())
                }
            }
        }
        input.rewind()

        val out = FloatArray(m.outSize)
        when (m.outType) {
            DataType.FLOAT32 -> {
                val o = Array(1) { FloatArray(m.outSize) }
                m.interpreter.run(input, o)
                System.arraycopy(o[0], 0, out, 0, m.outSize)
            }
            DataType.UINT8 -> {
                val o = Array(1) { ByteArray(m.outSize) }
                m.interpreter.run(input, o)
                for (i in out.indices) out[i] = ((o[0][i].toInt() and 0xFF) - m.outZero) * m.outScale
            }
            else -> {
                val o = Array(1) { ByteArray(m.outSize) }
                m.interpreter.run(input, o)
                for (i in out.indices) out[i] = (o[0][i].toInt() - m.outZero) * m.outScale
            }
        }
        // Some models output raw logits; turn those into probabilities.
        val sum = out.sum()
        if (out.any { it < 0f } || sum > 1.5f) {
            val max = out.maxOrNull() ?: 0f
            var total = 0f
            for (i in out.indices) { out[i] = exp(out[i] - max); total += out[i] }
            for (i in out.indices) out[i] /= total
        }
        return out
    }

    /** Halve repeatedly before the final resize so small details aren't lost to aliasing. */
    private fun shrink(src: Bitmap, target: Int): Bitmap {
        var b = src
        while (b.width >= target * 2 && b.height >= target * 2) {
            val half = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
            if (b !== src) b.recycle()
            b = half
        }
        return b
    }

    /** One verdict from several photos of the same subject: a species has to fit all of them. */
    private fun combine(each: List<FloatArray>): FloatArray {
        if (each.size == 1) return each[0]
        val out = FloatArray(each[0].size) { row -> each.fold(1.0) { p, one -> p * Math.pow(one[row] + 1e-6, TOGETHER) }.toFloat() }
        val total = out.sum()
        for (i in out.indices) out[i] /= total
        return out
    }

    /** A square around the marked box, [margin] times its longer side, kept inside the photo. */
    private fun around(b: Bitmap, box: RectF, margin: Float): Bitmap {
        val longer = max(box.width() * b.width, box.height() * b.height)
        val side = (longer * margin).toInt().coerceIn(min(16, min(b.width, b.height)), min(b.width, b.height))
        val x = (box.centerX() * b.width - side / 2f).toInt().coerceIn(0, b.width - side)
        val y = (box.centerY() * b.height - side / 2f).toInt().coerceIn(0, b.height - side)
        return Bitmap.createBitmap(b, x, y, side, side)
    }

    private fun centerCrop(b: Bitmap, zoom: Float): Bitmap {
        val side = (min(b.width, b.height) * zoom).toInt().coerceAtLeast(1)
        if (b.width == side && b.height == side) return b
        return Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
    }

    override fun close() {
        bio?.close()
        secrets?.close()
        models.values.forEach { it.interpreter.close() }
        models.clear()
    }

    companion object {
        private val SPECIES_RANKS = setOf("SPECIES", "SUBSPECIES", "VARIETY", "FORM")

        fun isSpecies(sp: Species): Boolean =
            sp.rank in SPECIES_RANKS || (sp.rank == null && !sp.id.startsWith("taxon:") && sp.sci.trim().contains(' '))

        /**
         * Wild and domestic forms of one species (mallard and farm duck) count together towards certainty,
         * and the likeliest form is the answer. Dogs, wolves and dingoes stay apart: they look too much alike.
         */
        fun mergeForms(ranked: List<Candidate>): List<Candidate> =
            ranked.groupBy { formsOf(it.species.id) }.values
                .map { forms -> forms.maxBy { it.score }.copy(score = forms.sumOf { it.score.toDouble() }.toFloat().coerceAtMost(1f)) }
                .sortedByDescending { it.score }

        private fun formsOf(id: String): String =
            if (id.startsWith("Canis lupus")) id else id.split(' ').take(2).joinToString(" ")

        fun genusOf(sp: Species): String? = when {
            sp.rank == "GENUS" -> sp.sci
            isSpecies(sp) -> sp.sci.substringBefore(' ')
            else -> null
        }

        private val ZOOMS = listOf(1.0f, 0.7f, 0.45f)
        // Measured by tools/views_test.py: some background around a marked box helps, and with a box or a
        // second photo the scores run higher, so the app has to be surer before it names a species.
        private val MARGINS = listOf(1.25f, 1.6f, 2.2f)
        private const val TOGETHER = 0.75
        private const val SURE_WITH_BOX = 0.6f
        private const val SURE_WITH_TWO = 0.7f
        private const val OTHER_COUNTRY_WEIGHT = 0.1f

        private fun mapAsset(context: Context, path: String): MappedByteBuffer {
            context.assets.openFd(path).use { fd ->
                FileInputStream(fd.fileDescriptor).use { stream ->
                    return stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                }
            }
        }
    }
}
