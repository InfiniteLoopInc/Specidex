package com.infiniteloopinc.specidex

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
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
    /** Scientific names of animals that live in the sea and not in fresh water (from WoRMS, tools/marine.py). */
    val seaCreatures: Set<String> = emptySet(),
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
                "Catch it again with a sharper photo, zoomed in from a safe distance, to add the exact species to your collection.",
        )
    }

    companion object {
        /** Reads the file piece by piece: with 50,000 species, all of it at once would fill the phone's memory. */
        fun load(context: Context): SpeciesDb {
            val species = HashMap<String, Species>(70_000)
            val models = HashMap<String, List<LabelRef?>>()
            val familyFacts = HashMap<String, String>()
            val shared = HashMap<String, String>() // one copy of each country code, family, order…
            try {
                JsonReader(context.assets.open("species.json").bufferedReader()).use { r ->
                    r.beginObject()
                    while (r.hasNext()) when (r.nextName()) {
                        "species" -> r.eachField { id -> species[id] = r.species(id, shared) }
                        "models" -> r.eachField { name -> models[name] = r.labels() }
                        "familyFacts" -> r.eachField { family -> familyFacts[family] = r.nextString() }
                        else -> r.skipValue()
                    }
                    r.endObject()
                }
            } catch (e: Exception) {
                android.util.Log.e("Specidex", "Could not read the species data", e)
                return SpeciesDb(emptyMap(), emptyMap())
            }
            val sea = context.assets.open("sea.txt").bufferedReader().useLines { lines -> lines.filter { it.isNotBlank() }.toHashSet() }
            return SpeciesDb(models, species, familyFacts, sea)
        }

        private inline fun JsonReader.eachField(read: (String) -> Unit) {
            beginObject()
            while (hasNext()) read(nextName())
            endObject()
        }

        private fun JsonReader.text(): String? =
            if (peek() == JsonToken.NULL) { nextNull(); null } else nextString().ifBlank { null }

        private fun JsonReader.species(id: String, shared: HashMap<String, String>): Species {
            fun share(s: String?) = s?.let { shared.getOrPut(it) { it } }
            var sci: String? = null
            var common: String? = null
            var group: String? = null
            var rank: String? = null
            var cls: String? = null
            var order: String? = null
            var family: String? = null
            var occ: Long? = null
            var iucn: String? = null
            var rarity = 1
            var summary: String? = null
            var fact: String? = null
            var countries: List<String> = emptyList()
            beginObject()
            while (hasNext()) {
                when (nextName()) {
                    "sci" -> sci = text()
                    "common" -> common = text()
                    "group" -> group = share(text())
                    "rank" -> rank = share(text())
                    "class" -> cls = share(text())
                    "order" -> order = share(text())
                    "family" -> family = share(text())
                    "occ" -> { if (peek() == JsonToken.NULL) nextNull() else { occ = nextLong() } }
                    "iucn" -> iucn = share(text())
                    "rarity" -> rarity = nextInt()
                    "summary" -> summary = text()
                    "fact" -> fact = text()
                    "countries" -> if (peek() == JsonToken.NULL) { nextNull() } else {
                        val list = ArrayList<String>()
                        beginArray()
                        while (hasNext()) share(text())?.let { list += it }
                        endArray()
                        list.trimToSize()
                        countries = list
                    }
                    else -> skipValue()
                }
            }
            endObject()
            return Species(
                id = id, sci = sci ?: id, common = common ?: id, group = group ?: "other", rank = rank, cls = cls,
                order = order, family = family, occ = occ, iucn = iucn, rarity = Rarity.fromTier(rarity),
                summary = summary ?: "", fact = fact, countries = countries,
            )
        }

        /** A model's labels: null, "species id", or ["species id", "variant"]. */
        private fun JsonReader.labels(): List<LabelRef?> {
            val list = ArrayList<LabelRef?>()
            beginArray()
            while (hasNext()) when (peek()) {
                JsonToken.STRING -> list += LabelRef(nextString(), null)
                JsonToken.BEGIN_ARRAY -> {
                    beginArray()
                    val id = nextString()
                    val variant = if (hasNext()) text() else null
                    while (hasNext()) skipValue()
                    endArray()
                    list += LabelRef(id, variant)
                }
                else -> { skipValue(); list += null }
            }
            endArray()
            return list
        }
    }
}

internal fun JSONObject.str(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).ifBlank { null }
