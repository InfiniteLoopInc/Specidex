package com.infiniteloopinc.specidex

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Species(
    val id: String,
    val sci: String,
    val common: String,
    val group: String,
    val rank: String?,
    val cls: String?,
    val order: String?,
    val family: String?,
    val occ: Long?,
    val iucn: String?,
    val rarity: Rarity,
    val summary: String,
)

data class LabelRef(val speciesId: String, val variant: String?)

/** Species facts and model label maps, generated at build time into assets/species.json. */
class SpeciesDb(
    val models: Map<String, List<LabelRef?>>,
    val species: Map<String, Species>,
) {
    operator fun get(id: String): Species? = species[id]

    companion object {
        fun load(context: Context): SpeciesDb {
            val text = try {
                context.assets.open("species.json").bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                return SpeciesDb(emptyMap(), emptyMap())
            }
            val root = JSONObject(text)

            val species = HashMap<String, Species>()
            val sp = root.getJSONObject("species")
            for (id in sp.keys()) {
                val o = sp.getJSONObject(id)
                species[id] = Species(
                    id = id,
                    sci = o.str("sci") ?: id,
                    common = o.str("common") ?: id,
                    group = o.str("group") ?: "other",
                    rank = o.str("rank"),
                    cls = o.str("class"),
                    order = o.str("order"),
                    family = o.str("family"),
                    occ = if (o.isNull("occ")) null else o.optLong("occ"),
                    iucn = o.str("iucn"),
                    rarity = Rarity.fromTier(o.optInt("rarity", 1)),
                    summary = o.str("summary") ?: "",
                )
            }

            val models = HashMap<String, List<LabelRef?>>()
            val mo = root.getJSONObject("models")
            for (name in mo.keys()) {
                val arr = mo.getJSONArray(name)
                val list = ArrayList<LabelRef?>(arr.length())
                for (i in 0 until arr.length()) {
                    val v = arr.opt(i)
                    list += when (v) {
                        is String -> LabelRef(v, null)
                        is JSONArray -> LabelRef(v.getString(0), v.optString(1).ifBlank { null })
                        else -> null
                    }
                }
                models[name] = list
            }
            return SpeciesDb(models, species)
        }
    }
}

internal fun JSONObject.str(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).ifBlank { null }
