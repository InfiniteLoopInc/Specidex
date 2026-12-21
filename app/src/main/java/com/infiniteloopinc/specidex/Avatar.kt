package com.infiniteloopinc.specidex

import android.content.Context
import org.json.JSONObject

/** How the user's explorer looks. Saved on the phone only. */
data class AvatarLook(
    val skin: String = "#E9B48F",
    val hairColor: String = "#6B3E26",
    val hair: String = "short",
    val outfit: String = "vest",
    val hat: String = "safari",
    val gear: String = "none",
    val companion: String = "none",
) {
    operator fun get(slot: AvatarSlot): String = when (slot) {
        AvatarSlot.HAIR -> hair; AvatarSlot.OUTFIT -> outfit; AvatarSlot.HAT -> hat
        AvatarSlot.GEAR -> gear; AvatarSlot.PAL -> companion
    }

    fun with(slot: AvatarSlot, key: String) = when (slot) {
        AvatarSlot.HAIR -> copy(hair = key); AvatarSlot.OUTFIT -> copy(outfit = key); AvatarSlot.HAT -> copy(hat = key)
        AvatarSlot.GEAR -> copy(gear = key); AvatarSlot.PAL -> copy(companion = key)
    }

    fun toJson(): String = JSONObject().apply {
        put("skin", skin); put("hairColor", hairColor); put("hair", hair); put("outfit", outfit)
        put("hat", hat); put("gear", gear); put("companion", companion)
    }.toString()

    companion object {
        fun fromJson(s: String?): AvatarLook = runCatching {
            val o = JSONObject(s ?: return AvatarLook())
            AvatarLook(
                o.optString("skin", "#E9B48F"), o.optString("hairColor", "#6B3E26"), o.optString("hair", "short"),
                o.optString("outfit", "vest"), o.optString("hat", "safari"), o.optString("gear", "none"), o.optString("companion", "none"),
            )
        }.getOrDefault(AvatarLook())

        fun load(context: Context) = fromJson(context.getSharedPreferences("specidex", Context.MODE_PRIVATE).getString("avatar", null))
        fun save(context: Context, look: AvatarLook) =
            context.getSharedPreferences("specidex", Context.MODE_PRIVATE).edit().putString("avatar", look.toJson()).apply()

        val SKINS = listOf("#F6D5B8" to "Light", "#E9B48F" to "Medium light", "#C98B62" to "Medium", "#8D5534" to "Deep")
        val HAIR_COLORS = listOf("#2B1D14" to "Black", "#6B3E26" to "Brown", "#D9A441" to "Blonde", "#C0502E" to "Red")
    }
}

enum class AvatarSlot(val label: String) { HAIR("Look"), OUTFIT("Outfits"), HAT("Hats"), GEAR("Gear"), PAL("Pals") }

/** Something the explorer can wear or bring along. Starters have no goal; the rest come from achievements. */
data class AvatarItem(
    val slot: AvatarSlot,
    val key: String,
    val name: String,
    /** The achievement that unlocks it, or null for a starter. */
    val achievement: String? = null,
    val target: Int = 0,
    val count: (CatchStats) -> Int = { 0 },
) {
    fun unlocked(stats: CatchStats?) = target == 0 || stats != null && count(stats) >= target
}

object AvatarItems {
    val all = listOf(
        AvatarItem(AvatarSlot.HAIR, "short", "Short"),
        AvatarItem(AvatarSlot.HAIR, "long", "Long"),
        AvatarItem(AvatarSlot.HAIR, "curly", "Curly"),
        AvatarItem(AvatarSlot.HAIR, "buns", "Buns"),
        AvatarItem(AvatarSlot.OUTFIT, "vest", "Field vest"),
        AvatarItem(AvatarSlot.OUTFIT, "hoodie", "Hoodie"),
        AvatarItem(AvatarSlot.OUTFIT, "raincoat", "Raincoat", "All weather: catch on 7 days in a row", 7) { it.longestStreak },
        AvatarItem(AvatarSlot.HAT, "none", "No hat"),
        AvatarItem(AvatarSlot.HAT, "safari", "Safari hat"),
        AvatarItem(AvatarSlot.HAT, "beanie", "Beanie"),
        AvatarItem(AvatarSlot.HAT, "torch", "Head torch", "Night owl: 5 species after 10 pm", 5) { it.nightSpecies },
        AvatarItem(AvatarSlot.HAT, "veil", "Beekeeper veil", "Bee whisperer: 5 bee species", 5) { it.bees },
        AvatarItem(AvatarSlot.HAT, "mushroom", "Mushroom cap", "Forager: 5 fungi species", 5) { it.fungi },
        AvatarItem(AvatarSlot.GEAR, "none", "Nothing"),
        AvatarItem(AvatarSlot.GEAR, "backpack", "Backpack"),
        AvatarItem(AvatarSlot.GEAR, "binoculars", "Binoculars", "Birder: 25 bird species", 25) { it.birds },
        AvatarItem(AvatarSlot.GEAR, "net", "Butterfly net", "Butterfly chaser: 5 butterfly species", 5) { it.butterflies },
        AvatarItem(AvatarSlot.PAL, "none", "No pal"),
        AvatarItem(AvatarSlot.PAL, "beetle", "Beetle", "Naturalist: 50 species", 50) { it.totalSpecies },
        AvatarItem(AvatarSlot.PAL, "bee", "Bumblebee", "Bee whisperer, silver: 15 bee species", 15) { it.bees },
        AvatarItem(AvatarSlot.PAL, "dragon", "Tiny dragon", "Curator: find every curio", Secrets.all.size) { it.curios },
    )

    fun of(slot: AvatarSlot) = all.filter { it.slot == slot }
}
