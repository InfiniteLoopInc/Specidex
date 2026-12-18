package com.infiniteloopinc.specidex

import androidx.compose.ui.graphics.Color

enum class Rarity(val label: String, val color: Color, val points: Int) {
    COMMON("Common", Color(0xFF9AA5A1), 10),
    UNCOMMON("Uncommon", Color(0xFF52B788), 25),
    RARE("Rare", Color(0xFF4EA8DE), 60),
    EPIC("Epic", Color(0xFFB36BFF), 150),
    LEGENDARY("Legendary", Color(0xFFFFB703), 400);

    val shiny: Boolean get() = this == EPIC || this == LEGENDARY

    companion object {
        fun fromTier(t: Int): Rarity = entries[t.coerceIn(0, entries.size - 1)]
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
