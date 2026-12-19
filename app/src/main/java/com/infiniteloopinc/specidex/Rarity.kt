package com.infiniteloopinc.specidex

import androidx.compose.ui.graphics.Color

enum class Rarity(val label: String, val color: Color, val points: Int) {
    COMMON("Common", Color(0xFF9AA5A1), 10),
    UNCOMMON("Uncommon", Color(0xFF52B788), 25),
    RARE("Rare", Color(0xFF4EA8DE), 60),
    EPIC("Epic", Color(0xFFB36BFF), 150),
    LEGENDARY("Legendary", Color(0xFFFFB703), 400),
    SECRET("Secret", Color(0xFFFF7EDB), 0);

    val shiny: Boolean get() = this == EPIC || this == LEGENDARY || this == SECRET

    companion object {
        fun fromTier(t: Int): Rarity = entries[t.coerceIn(0, LEGENDARY.ordinal)]
    }
}

fun iucnName(code: String?): String? = when (code) {
    "EX" -> "Extinct"
    "EW" -> "Extinct in the wild"
    "CR" -> "Critically endangered"
    "EN" -> "Endangered"
    "VU" -> "Vulnerable"
    "NT" -> "Near threatened"
    "LC" -> "Least concern"
    "DD" -> "Data deficient"
    else -> null
}

fun groupEmoji(group: String): String = when (group) {
    "bird" -> "🐦"
    "insect" -> "🐞"
    "plant" -> "🌿"
    "mammal" -> "🦊"
    "reptile" -> "🦎"
    "amphibian" -> "🐸"
    "fish" -> "🐟"
    "arachnid" -> "🕷️"
    "crustacean" -> "🦀"
    "mollusc" -> "🐌"
    "fungus" -> "🍄"
    else -> "✨"
}

private val BUTTERFLY_FAMILIES = setOf(
    "Papilionidae", "Pieridae", "Nymphalidae", "Lycaenidae", "Riodinidae", "Hesperiidae", "Hedylidae",
)

/** Plain-English kind of organism, e.g. "Moth" for Spodoptera, so names like "armyworm" make sense. */
fun kindOf(sp: Species): String? = when (sp.order) {
    "Lepidoptera" -> if (sp.family in BUTTERFLY_FAMILIES) "Butterfly" else "Moth"
    "Coleoptera" -> "Beetle"
    "Odonata" -> if (sp.family in setOf("Coenagrionidae", "Calopterygidae", "Lestidae", "Platycnemididae")) "Damselfly" else "Dragonfly"
    "Hymenoptera" -> when (sp.family) {
        "Formicidae" -> "Ant"
        "Apidae", "Megachilidae", "Halictidae", "Andrenidae", "Colletidae" -> "Bee"
        else -> "Wasp, bee or sawfly"
    }
    "Hemiptera" -> when (sp.family) {
        "Cicadidae" -> "Cicada"
        "Aphididae" -> "Aphid"
        else -> "True bug"
    }
    "Diptera" -> "Fly"
    "Orthoptera" -> "Grasshopper or cricket"
    "Mantodea" -> "Mantis"
    "Phasmida", "Phasmatodea" -> "Stick insect"
    "Neuroptera" -> "Lacewing"
    "Blattodea" -> "Cockroach or termite"
    "Araneae" -> "Spider"
    else -> when (sp.group) {
        "bird" -> "Bird"
        "mammal" -> "Mammal"
        "reptile" -> "Reptile"
        "amphibian" -> "Amphibian"
        "fish" -> "Fish"
        "insect" -> "Insect"
        "arachnid" -> "Arachnid"
        "plant" -> when (sp.cls) {
            "Pinopsida" -> "Conifer"
            "Polypodiopsida" -> "Fern"
            "Bryopsida" -> "Moss"
            else -> "Plant"
        }
        else -> null
    }
}

fun emojiOf(sp: Species): String = Secrets.byKey[sp.id.removePrefix(Secrets.PREFIX)]?.emoji ?: when (sp.order) {
    "Lepidoptera" -> "🦋"
    "Coleoptera" -> "🪲"
    "Hymenoptera" -> if (sp.family == "Formicidae") "🐜" else "🐝"
    "Araneae" -> "🕷️"
    "Orthoptera" -> "🦗"
    "Diptera" -> "🪰"
    "Blattodea" -> "🪳"
    else -> groupEmoji(sp.group)
}
