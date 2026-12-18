package com.infiniteloopinc.specidex

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Catch(
    val id: String,
    val speciesId: String,
    val variant: String?,
    val time: Long,
    val photo: String,
    val thumb: String,
    val points: Int,
    val confidence: Float,
)

/** Saves catches as JPEGs plus one small JSON index in the app's private storage. */
class CatchStore(context: Context) {
    private val dir = File(context.filesDir, "catches").apply { mkdirs() }
    private val index = File(context.filesDir, "catches.json")

    var catches by mutableStateOf(load())
        private set

    val totalPoints: Int get() = catches.sumOf { it.points }
    val speciesCaught: Set<String> get() = catches.mapTo(HashSet()) { it.speciesId }

    /** Newest catch of each species, newest first: what the collection grid shows. */
    fun bestPerSpecies(): List<Catch> =
        catches.sortedByDescending { it.time }.distinctBy { it.speciesId }

    fun sightings(speciesId: String): Int = catches.count { it.speciesId == speciesId }

    fun add(photo: Bitmap, candidate: Candidate): Catch {
        val id = UUID.randomUUID().toString()
        val full = File(dir, "$id.jpg")
        val thumb = File(dir, "${id}_t.jpg")
        Images.saveJpeg(photo, full, 1280)
        Images.saveJpeg(photo, thumb, 360, 82)
        val isNew = candidate.species.id !in speciesCaught
        val c = Catch(
            id = id,
            speciesId = candidate.species.id,
            variant = candidate.variant,
            time = System.currentTimeMillis(),
            photo = full.absolutePath,
            thumb = thumb.absolutePath,
            points = if (isNew) candidate.species.rarity.points else 0,
            confidence = candidate.score,
        )
        catches = catches + c
        persist()
        return c
    }

    fun delete(c: Catch) {
        File(c.photo).delete()
        File(c.thumb).delete()
        var rest = catches.filter { it.id != c.id }
        // If the first sighting of a species was deleted, let the next one carry its points.
        if (c.points > 0) {
            val next = rest.filter { it.speciesId == c.speciesId }.minByOrNull { it.time }
            if (next != null) rest = rest.map { if (it.id == next.id) it.copy(points = c.points) else it }
        }
        catches = rest
        persist()
    }

    private fun load(): List<Catch> {
        if (!index.exists()) return emptyList()
        return try {
            val arr = JSONArray(index.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Catch(
                    id = o.getString("id"),
                    speciesId = o.getString("speciesId"),
                    variant = o.str("variant"),
                    time = o.getLong("time"),
                    photo = o.getString("photo"),
                    thumb = o.getString("thumb"),
                    points = o.optInt("points"),
                    confidence = o.optDouble("confidence", 0.0).toFloat(),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun persist() {
        val arr = JSONArray()
        for (c in catches) {
            arr.put(JSONObject().apply {
                put("id", c.id)
                put("speciesId", c.speciesId)
                put("variant", c.variant ?: JSONObject.NULL)
                put("time", c.time)
                put("photo", c.photo)
                put("thumb", c.thumb)
                put("points", c.points)
                put("confidence", c.confidence.toDouble())
            })
        }
        val tmp = File(index.parentFile, "catches.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(index)
    }
}
