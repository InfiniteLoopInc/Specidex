package com.infiniteloopinc.specidex

import android.content.Context
import org.json.JSONObject

/** How the user's explorer looks. Saved on the phone only. */
data class AvatarLook(
    val body: String = "m",
    val skin: String = "#E9B48F",
    val hairColor: String = "#6B3E26",
    val hair: String = "short",
    val beard: String = "none",
    val face: String = "smile",
    val outfit: String = "vest",
    val hat: String = "safari",
    val gear: String = "none",
    val companion: String = "none",
) {
    val male get() = body == "m"

    operator fun get(slot: AvatarSlot): String = when (slot) {
        AvatarSlot.LOOK -> beard; AvatarSlot.FACE -> face; AvatarSlot.HAIR -> hair; AvatarSlot.OUTFIT -> outfit; AvatarSlot.HAT -> hat
        AvatarSlot.GEAR -> gear; AvatarSlot.PAL -> companion
    }

    fun with(slot: AvatarSlot, key: String) = when (slot) {
        AvatarSlot.LOOK -> copy(beard = key); AvatarSlot.FACE -> copy(face = key); AvatarSlot.HAIR -> copy(hair = key); AvatarSlot.OUTFIT -> copy(outfit = key)
        AvatarSlot.HAT -> copy(hat = key); AvatarSlot.GEAR -> copy(gear = key); AvatarSlot.PAL -> copy(companion = key)
    }

    fun toJson(): String = JSONObject().apply {
        put("body", body); put("skin", skin); put("hairColor", hairColor); put("hair", hair); put("beard", beard); put("face", face)
        put("outfit", outfit); put("hat", hat); put("gear", gear); put("companion", companion)
    }.toString()

    companion object {
        fun fromJson(s: String?): AvatarLook = runCatching {
            val o = JSONObject(s ?: return AvatarLook())
            val d = AvatarLook()
            AvatarLook(
                body = o.optString("body", d.body), skin = o.optString("skin", d.skin), hairColor = o.optString("hairColor", d.hairColor),
                hair = o.optString("hair", d.hair).let { h -> if (AvatarItems.all.any { it.slot == AvatarSlot.HAIR && it.key == h }) h else d.hair }, beard = o.optString("beard", d.beard), face = o.optString("face", d.face),
                outfit = o.optString("outfit", d.outfit), hat = o.optString("hat", d.hat), gear = o.optString("gear", d.gear).let { if (it == "net") d.gear else it }, // the net was replaced by the butterfly
                companion = o.optString("companion", d.companion),
            )
        }.getOrDefault(AvatarLook())

        fun load(context: Context) = fromJson(context.getSharedPreferences("specidex", Context.MODE_PRIVATE).getString("avatar", null))
        fun save(context: Context, look: AvatarLook) =
            context.getSharedPreferences("specidex", Context.MODE_PRIVATE).edit().putString("avatar", look.toJson()).apply()

        val SKINS = listOf("#F6D5B8" to "Light", "#E9B48F" to "Medium light", "#C98B62" to "Medium", "#8D5534" to "Deep", "#5E3A24" to "Darkest")
        val HAIR_COLORS = listOf(
            "#2B1D14" to "Black", "#6B3E26" to "Brown", "#D9A441" to "Blonde", "#C0502E" to "Red",
            "#9EA3A8" to "Grey", "#E27AAE" to "Pink",
        )
    }
}

/** The builder's tabs. LOOK holds body, skin, expressions (FACE, shown inside it) and, for the male body, beards. */
enum class AvatarSlot(val label: String) { LOOK("Look"), FACE("Face"), HAIR("Hair"), OUTFIT("Outfits"), HAT("Hats"), GEAR("Gear"), PAL("Pals") }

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
        AvatarItem(AvatarSlot.LOOK, "none", "Clean shaven"),
        AvatarItem(AvatarSlot.LOOK, "stubble", "Stubble"),
        AvatarItem(AvatarSlot.LOOK, "moustache", "Moustache"),
        AvatarItem(AvatarSlot.LOOK, "goatee", "Goatee"),
        AvatarItem(AvatarSlot.LOOK, "short", "Short beard"),
        AvatarItem(AvatarSlot.LOOK, "full", "Full beard"),
        AvatarItem(AvatarSlot.FACE, "smile", "Smiling"),
        AvatarItem(AvatarSlot.FACE, "neutral", "Neutral"),
        AvatarItem(AvatarSlot.FACE, "bored", "Bored"),
        AvatarItem(AvatarSlot.FACE, "curious", "Curious"),
        AvatarItem(AvatarSlot.FACE, "scared", "Scared"),
        AvatarItem(AvatarSlot.FACE, "side", "Side-eye"),
        AvatarItem(AvatarSlot.HAIR, "short", "Short"),
        AvatarItem(AvatarSlot.HAIR, "sidepart", "Side part"),
        AvatarItem(AvatarSlot.HAIR, "spiky", "Spiky"),
        AvatarItem(AvatarSlot.HAIR, "curly", "Curly"),
        AvatarItem(AvatarSlot.HAIR, "afro", "Afro"),
        AvatarItem(AvatarSlot.HAIR, "curlybig", "Big curls"),
        AvatarItem(AvatarSlot.HAIR, "bob", "Bob"),
        AvatarItem(AvatarSlot.HAIR, "bobpart", "Parted bob"),
        AvatarItem(AvatarSlot.HAIR, "bangs", "Blunt bangs"),
        AvatarItem(AvatarSlot.HAIR, "wavy", "Wavy"),
        AvatarItem(AvatarSlot.HAIR, "wavybangs", "Wavy fringe"),
        AvatarItem(AvatarSlot.HAIR, "long", "Long"),
        AvatarItem(AvatarSlot.HAIR, "longpart", "Long, parted"),
        AvatarItem(AvatarSlot.HAIR, "longbangs", "Long with bangs"),
        AvatarItem(AvatarSlot.HAIR, "longside", "Long side-swept"),
        AvatarItem(AvatarSlot.HAIR, "ponytail", "Ponytail"),
        AvatarItem(AvatarSlot.HAIR, "braids", "Braids"),
        AvatarItem(AvatarSlot.HAIR, "buns", "Buns"),
        AvatarItem(AvatarSlot.HAIR, "bald", "Bald"),
        AvatarItem(AvatarSlot.OUTFIT, "vest", "Field vest"),
        AvatarItem(AvatarSlot.OUTFIT, "tshirt", "T-shirt"),
        AvatarItem(AvatarSlot.OUTFIT, "hoodie", "Hoodie"),
        AvatarItem(AvatarSlot.OUTFIT, "flannel", "Flannel shirt"),
        AvatarItem(AvatarSlot.OUTFIT, "sweater", "Sweater"),
        AvatarItem(AvatarSlot.OUTFIT, "raincoat", "Raincoat", "All weather: catch on 7 days in a row", 7) { it.longestStreak },
        AvatarItem(AvatarSlot.OUTFIT, "camo", "Camo jacket", "Birdwatcher: 10 bird species", 10) { it.birds },
        AvatarItem(AvatarSlot.OUTFIT, "explorer", "Explorer jacket", "Globetrotter: species from 3 countries", 3) { it.countries },
        AvatarItem(AvatarSlot.OUTFIT, "labcoat", "Lab coat", "Centurion: 100 species", 100) { it.totalSpecies },
        AvatarItem(AvatarSlot.HAT, "none", "No hat"),
        AvatarItem(AvatarSlot.HAT, "safari", "Safari hat"),
        AvatarItem(AvatarSlot.HAT, "beanie", "Beanie"),
        AvatarItem(AvatarSlot.HAT, "cap", "Cap"),
        AvatarItem(AvatarSlot.HAT, "bandana", "Bandana"),
        AvatarItem(AvatarSlot.HAT, "turban", "Turban"),
        AvatarItem(AvatarSlot.HAT, "hijab", "Hijab"),
        AvatarItem(AvatarSlot.HAT, "torch", "Head torch", "Night owl: 5 species after 10 pm", 5) { it.nightSpecies },
        AvatarItem(AvatarSlot.HAT, "veil", "Beekeeper veil", "Bee whisperer: 5 bee species", 5) { it.bees },
        AvatarItem(AvatarSlot.HAT, "mushroom", "Mushroom hat", "Forager: 5 fungi species", 5) { it.fungi },
        AvatarItem(AvatarSlot.HAT, "laurel", "Laurel wreath", "Centurion: 100 species", 100) { it.totalSpecies },
        AvatarItem(AvatarSlot.GEAR, "none", "Nothing"),
        AvatarItem(AvatarSlot.GEAR, "backpack", "Backpack"),
        AvatarItem(AvatarSlot.GEAR, "binoculars", "Binoculars", "Birder: 25 bird species", 25) { it.birds },
        AvatarItem(AvatarSlot.GEAR, "satchel", "Explorer's satchel", "A bit of everything: one species from each of 11 groups", CatchStats.GROUPS.size) { it.groups },
        AvatarItem(AvatarSlot.PAL, "none", "No pal"),
        AvatarItem(AvatarSlot.PAL, "butterfly", "Butterfly", "Butterfly chaser: 5 butterfly species", 5) { it.butterflies },
        AvatarItem(AvatarSlot.PAL, "beetle", "Beetle", "Naturalist: 50 species", 50) { it.totalSpecies },
        AvatarItem(AvatarSlot.PAL, "chameleon", "Rainbow chameleon", "Full spectrum: one species of every rarity, from Common to Legendary", 5) { it.rarities },
        AvatarItem(AvatarSlot.PAL, "bee", "Bumblebee", "Queen bee: 15 bee species", 15) { it.bees },
        AvatarItem(AvatarSlot.PAL, "dragon", "Tiny dragon", "Dragon keeper: hatch the mysterious egg", 1) { if (it.eggHatched) 1 else 0 },
    )

    fun of(slot: AvatarSlot) = all.filter { it.slot == slot }
}
