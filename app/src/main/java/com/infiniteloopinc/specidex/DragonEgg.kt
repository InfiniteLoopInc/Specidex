package com.infiniteloopinc.specidex

import android.content.Context

/**
 * A secret: catching one of the two dragons among the curios leaves an egg with the explorer's pals. A dragon tree, a dragon
 * flower and an animal with dragon in its name, caught in any order, before or after, hatch it into the Tiny dragon.
 */
object DragonEgg {
    /** The two trees whose sap is dragon's blood and whose crown looks like an umbrella. */
    private val TREES = setOf("Dracaena draco", "Dracaena cinnabari")
    private val FLOWERS = setOf("Antirrhinum", "Dracocephalum", "Dracunculus")
    val CURIOS = setOf(Secrets.PREFIX + "eastern_dragon", Secrets.PREFIX + "western_dragon")

    const val INTRO = "It's warm. Something inside is waiting."
    const val RIDDLE = "A tree weeps my blood when its bark is cut, and wears its crown like an umbrella. " +
        "Gardeners gave my name to a flower that has no fire and no wings. " +
        "And my kin still walk the earth and swim the sea: they forgot the fire, but they kept the name. " +
        "Find them all, and I will wake."

    private fun named(sp: Species) = sp.common.lowercase().let { "dragon" in it && "dragonfl" !in it }
    fun isTree(sp: Species) = sp.sci in TREES
    fun isFlower(sp: Species) = sp.group == "plant" && !sp.sci.startsWith("Dracaena ") &&
        (sp.sci.substringBefore(' ') in FLOWERS || named(sp) && listOf("tree", "fern").none { it in sp.common.lowercase() })
    /** Lizards, seadragons, sea slugs... but not insects: dragonflies would make it too easy. */
    fun isKin(sp: Species) = sp.group !in setOf("plant", "fungus", "insect", "secret") && named(sp)

    /** Every species in these is a dragon of some kind, so "some kind of bearded dragon" is enough. */
    private val KIN_GENERA = setOf(
        "Pogona", "Draco", "Intellagama", "Physignathus", "Ctenophorus", "Diporiphora", "Tympanocryptis", "Lophosaurus", "Amphibolurus",
        "Phyllopteryx", "Phycodurus", "Pteraeolidia",
    )

    /** How many of the three have been caught. */
    fun cracks(species: List<Species>, catches: List<Catch>): Int {
        val genera = catches.mapNotNullTo(HashSet()) { c -> c.speciesId.takeIf { it.startsWith("taxon:genus:") }?.split(':')?.get(2) }
        return listOf(
            species.any(::isTree),
            species.any(::isFlower) || genera.any { it in FLOWERS },
            species.any(::isKin) || genera.any { it in KIN_GENERA },
        ).count { it }
    }

    /** What the player has seen of it: nothing, an egg with 0 to 2 cracks, or a dragon. */
    enum class News { EGG, CRACK, HATCHED }

    private const val NOTHING = -1
    private const val HATCHED = 3

    /** Set when the dragon was earned the old way (every curio), or has hatched: it never goes back into its egg. */
    @Volatile var kept = false
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("specidex", Context.MODE_PRIVATE)
    private fun state(stats: CatchStats) = if (stats.eggFound) stats.eggCracks else NOTHING

    /** Call once the catches are loaded. */
    fun init(context: Context, stats: CatchStats) {
        val p = prefs(context)
        if (!p.contains("dragonKept")) p.edit().putBoolean("dragonKept", stats.curios >= Secrets.all.size).apply()
        kept = p.getBoolean("dragonKept", false)
    }

    /** What this catch changed, told only once. */
    fun news(context: Context, stats: CatchStats): News? {
        if (kept) return null
        val p = prefs(context)
        val before = p.getInt("eggSeen", NOTHING)
        val now = state(stats)
        if (now <= before) return null
        p.edit().putInt("eggSeen", now).apply()
        return when {
            now == HATCHED -> {
                p.edit().putBoolean("dragonKept", true).apply()
                kept = true
                News.HATCHED
            }
            before == NOTHING -> News.EGG
            else -> News.CRACK
        }
    }
}
