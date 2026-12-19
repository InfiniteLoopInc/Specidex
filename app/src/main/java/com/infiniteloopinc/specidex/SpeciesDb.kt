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
    val fact: String? = null,
    /** ISO country codes with wild sightings (from GBIF). */
    val countries: List<String> = emptyList(),
)

data class LabelRef(val speciesId: String, val variant: String?)

/** Species facts and model label maps, generated at build time into assets/species.json. */
class SpeciesDb(
    val models: Map<String, List<LabelRef?>>,
    val species: Map<String, Species>,
    private val familyFacts: Map<String, String> = emptyMap(),
) {
    /** Catchable species (exact species, not broad groups) for each country code. */
    val byCountry: Map<String, List<Species>> by lazy {
        val m = HashMap<String, MutableList<Species>>()
        for (sp in species.values) {
            if (!Classifier.isSpecies(sp)) continue
            for (c in sp.countries) m.getOrPut(c) { ArrayList() } += sp
        }
        m
    }

    /** The species' own fun fact, or one shared by its whole family (second value true). */
    fun funFact(sp: Species): Pair<String, Boolean>? =
        sp.fact?.let { it to false } ?: sp.family?.let { f -> familyFacts[f]?.let { it to true } }

    operator fun get(id: String): Species? = species[id] ?: when {
        id.startsWith("taxon:") -> parseTaxon(id)
        id.startsWith(Secrets.PREFIX) -> Secrets.species(id)
        else -> null
    }

    /** A catch for a whole family/order/class when the exact species is unclear. */
    fun taxon(rank: String, name: String, example: Species, label: String? = null): Species {
        val probe = when (rank) {
            "genus", "family" -> example
            "order" -> example.copy(family = null)
            else -> example.copy(family = null, order = null)
        }
        val kind = (label ?: kindOf(probe) ?: name).replace(":", " ")
        return parseTaxon("taxon:$rank:$name:${example.group}:$kind:${example.cls ?: ""}:${probe.order ?: ""}:${if (rank == "genus") example.family ?: "" else ""}")!!
    }

    private fun parseTaxon(id: String): Species? {
        val p = id.split(":")
        if (p.size < 5) return null
        val (_, rank, name, group, kind) = p
        val cls = p.getOrNull(5)?.ifBlank { null }
        val order = p.getOrNull(6)?.ifBlank { null }
        return Species(
            id = id,
            sci = name,
            common = "Unidentified ${kind.lowercase()}",
            group = group,
            rank = rank.uppercase(),
            cls = if (rank == "class") name else cls,
            order = if (rank == "order") name else order,
            family = if (rank == "family") name else if (rank == "genus") p.getOrNull(7)?.ifBlank { null } else null,
            occ = null,
            iucn = null,
            rarity = Rarity.COMMON,
            summary = "Specidex could tell this is a ${kind.lowercase()} ($name) but not which species. " +
                "Catch it again with a closer, sharper photo to add the exact species to your collection.",
        )
    }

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
                    fact = o.str("fact"),
                    countries = o.optJSONArray("countries")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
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
            val familyFacts = HashMap<String, String>()
            root.optJSONObject("familyFacts")?.let { ff -> for (k in ff.keys()) familyFacts[k] = ff.getString(k) }
            return SpeciesDb(models, species, familyFacts)
        }
    }
}

internal fun JSONObject.str(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).ifBlank { null }
