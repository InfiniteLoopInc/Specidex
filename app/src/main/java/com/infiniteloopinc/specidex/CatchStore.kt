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
    /** The photo chosen to show on this species' card. */
    val cover: Boolean = false,
)

/** A photo the app couldn't identify, kept so a later version can rescan it. */
data class PendingPhoto(val id: String, val time: Long, val photo: String, val thumb: String)

/** Saves catches as JPEGs plus one small JSON index in the app's private storage. */
class CatchStore(context: Context) {
    private val dir = File(context.filesDir, "catches").apply { mkdirs() }
    private val index = File(context.filesDir, "catches.json")

    private val pendingIndex = File(context.filesDir, "unidentified.json")

    var catches by mutableStateOf(load())
        private set

    var pending by mutableStateOf(loadPending())
        private set

    val totalPoints: Int get() = catches.sumOf { it.points }
    val speciesCaught: Set<String> get() = catches.mapTo(HashSet()) { it.speciesId }

    /** The card photo of each species (the chosen one, else the newest), most recently caught species first. */
    fun bestPerSpecies(): List<Catch> =
        catches.groupBy { it.speciesId }.values
            .map { g -> (g.firstOrNull { it.cover } ?: g.maxBy { it.time }) to g.maxOf { it.time } }
            .sortedByDescending { it.second }
            .map { it.first }

    /** The photo shown on a species' card. */
    fun cardPhoto(speciesId: String): Catch? =
        catches.filter { it.speciesId == speciesId }.let { g -> g.firstOrNull { it.cover } ?: g.maxByOrNull { it.time } }

    /** All photos of a species, newest first. */
    fun photosOf(speciesId: String): List<Catch> =
        catches.filter { it.speciesId == speciesId }.sortedByDescending { it.time }

    /** Make this photo the one on the species' card. */
    fun setCover(c: Catch) {
        catches = catches.map { if (it.speciesId == c.speciesId) it.copy(cover = it.id == c.id) else it }
        persist()
    }

    fun sightings(speciesId: String): Int = catches.count { it.speciesId == speciesId }

    fun add(photo: Bitmap, candidate: Candidate, time: Long = System.currentTimeMillis()): Catch {
        val id = UUID.randomUUID().toString()
        val full = File(dir, "$id.jpg")
        val thumb = File(dir, "${id}_t.jpg")
        Images.saveJpeg(photo, full, 1280)
        Images.saveJpeg(photo, thumb, 360, 82)
        val isNew = candidate.species.id !in speciesCaught
        // A repeat catch doesn't replace the card photo by itself: pin the current one until the user picks.
        if (!isNew && catches.none { it.speciesId == candidate.species.id && it.cover }) {
            cardPhoto(candidate.species.id)?.let { old -> catches = catches.map { if (it.id == old.id) it.copy(cover = true) else it } }
        }
        val c = Catch(
            id = id,
            speciesId = candidate.species.id,
            variant = candidate.variant,
            time = time,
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

    fun addPending(photo: Bitmap): PendingPhoto {
        val id = UUID.randomUUID().toString()
        val full = File(dir, "u_$id.jpg")
        val thumb = File(dir, "u_${id}_t.jpg")
        Images.saveJpeg(photo, full, 1280)
        Images.saveJpeg(photo, thumb, 360, 82)
        val p = PendingPhoto(id, System.currentTimeMillis(), full.absolutePath, thumb.absolutePath)
        pending = pending + p
        persistPending()
        return p
    }

    fun deletePending(p: PendingPhoto) {
        File(p.photo).delete()
        File(p.thumb).delete()
        pending = pending.filter { it.id != p.id }
        persistPending()
    }

    /** A rescan identified it: turn it into a catch dated when the photo was taken. */
    fun resolvePending(p: PendingPhoto, photo: Bitmap, candidate: Candidate): Catch {
        val c = add(photo, candidate, p.time)
        deletePending(p)
        return c
    }

    private fun loadPending(): List<PendingPhoto> {
        if (!pendingIndex.exists()) return emptyList()
        return try {
            val arr = JSONArray(pendingIndex.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                PendingPhoto(o.getString("id"), o.getLong("time"), o.getString("photo"), o.getString("thumb"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun persistPending() {
        val arr = JSONArray()
        for (p in pending) {
            arr.put(JSONObject().apply {
                put("id", p.id); put("time", p.time); put("photo", p.photo); put("thumb", p.thumb)
            })
        }
        val tmp = File(pendingIndex.parentFile, "unidentified.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(pendingIndex)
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
                    cover = o.optBoolean("cover", false),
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
                put("cover", c.cover)
            })
        }
        val tmp = File(index.parentFile, "catches.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(index)
    }
}
