package com.infiniteloopinc.specidex

import android.content.Context
import java.util.Calendar

/** A design for the back of every card. Unlocked by an achievement; the Field guide is free. */
data class CardBack(
    val key: String,
    val name: String,
    /** What to do to unlock it, shown on the Card backs screen. */
    val goal: String,
    val target: Int,
    /** The art already has its own border and wordmark (the secret Cabinet back). */
    val ownFrame: Boolean = false,
    /** Hidden from the Card backs screen until it's unlocked. */
    val secret: Boolean = false,
    val count: (CatchStats) -> Int,
) {
    val asset get() = "cardbacks/$key.webp"
}

/** Numbers the achievements are measured by, worked out from the user's catches. */
class CatchStats(catches: List<Catch>, db: SpeciesDb) {
    // Exact species only: group-level catches ("Unidentified spider") and secrets don't count.
    private val exact = catches.filter { !it.speciesId.startsWith("taxon:") && !it.speciesId.startsWith(Secrets.PREFIX) }
    private val species: List<Species> = exact.map { it.speciesId }.distinct().mapNotNull { db[it] }
    private fun speciesWhere(test: (Species) -> Boolean) = species.count(test)
    private fun speciesCaughtAt(hours: (Int) -> Boolean) =
        exact.filter { hours(hourOf(it.time)) }.map { it.speciesId }.distinct().size

    val bees = speciesWhere { it.family in BEE_FAMILIES }
    val butterflies = speciesWhere { it.family in BUTTERFLY_FAMILIES }
    val birds = speciesWhere { it.group == "bird" }
    val snakes = speciesWhere { isSnake(it) }
    val amphibians = speciesWhere { it.group == "amphibian" }
    val spiders = speciesWhere { it.group == "arachnid" && (it.order == "Araneae" || it.sci.substringBefore(' ') in SPIDER_GENERA) }
    val seaCreatures = speciesWhere { it.sci in db.seaCreatures }
    val fungi = speciesWhere { it.group == "fungus" }
    val flowers = speciesWhere { Plants.isFlower(it) }
    val trees = speciesWhere { Plants.isTree(it) }
    val spookyFungi = speciesWhere { it.sci in SpookyFungi.SPECIES }
    val legendaryFish = speciesWhere { it.group == "fish" && it.rarity == Rarity.LEGENDARY }
    val snowLeopard = speciesWhere { it.sci == "Panthera uncia" }
    val legendaries = speciesWhere { it.rarity == Rarity.LEGENDARY }
    val nightSpecies = speciesCaughtAt { it >= 22 || it < 4 }
    val dawnSpecies = speciesCaughtAt { it in 4..6 }
    val curios = catches.filter { it.speciesId.startsWith(Secrets.PREFIX) }.map { it.speciesId }.distinct().size
    /** See [DragonEgg]. */
    val eggFound = catches.any { it.speciesId in DragonEgg.CURIOS }
    val eggCracks = listOf(species.any(DragonEgg::isTree), species.any(DragonEgg::isFlower), species.any(DragonEgg::isKin)).count { it }
    val eggHatched get() = DragonEgg.kept || eggFound && eggCracks == 3
    val totalSpecies = species.size
    /** How many of the five rarities, Common to Legendary. */
    val rarities = species.map { it.rarity }.filter { it != Rarity.SECRET }.distinct().size
    /** How many of the big groups of life; "other" (worms, jellyfish...) isn't one. */
    val groups = species.map { it.group }.filter { it in GROUPS }.distinct().size

    /** Longest run of consecutive days with at least one catch. */
    val longestStreak: Int = run {
        val days = catches.map { java.time.Instant.ofEpochMilli(it.time).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }.toSortedSet()
        var best = 0; var run = 0; var prev: java.time.LocalDate? = null
        for (d in days) { run = if (prev != null && d == prev.plusDays(1)) run + 1 else 1; best = maxOf(best, run); prev = d }
        best
    }

    /**
     * How many different countries the user has provably caught in. Two species that share no country
     * can't have been caught in the same country, so this is the largest set of caught species whose
     * country lists don't overlap (picked greedily, narrowest ranges first). Many catches in one
     * country always overlap there, so they count once.
     */
    val countries: Int = run {
        val used = HashSet<String>()
        var n = 0
        for (sp in species.filter { it.countries.isNotEmpty() }.sortedBy { it.countries.size }) {
            if (sp.countries.none { it in used }) {
                used += sp.countries
                n++
            }
        }
        n
    }

    private fun hourOf(time: Long) = Calendar.getInstance().apply { timeInMillis = time }.get(Calendar.HOUR_OF_DAY)

    companion object {
        fun isSnake(sp: Species) = sp.group == "reptile" && (sp.family in SNAKE_FAMILIES || sp.sci.substringBefore(' ') in SNAKE_GENERA)
        val SNAKE_FAMILIES = setOf(
            "Colubridae", "Viperidae", "Elapidae", "Boidae", "Pythonidae", "Psammophiidae", "Typhlopidae", "Pseudoxyrhophiidae", "Homalopsidae",
            "Pareidae", "Leptotyphlopidae", "Lamprophiidae", "Atractaspididae", "Xenodermidae", "Pseudaspididae", "Tropidophiidae",
            "Cylindrophiidae", "Acrochordidae", "Prosymnidae", "Anomalepididae", "Uropeltidae", "Xenopeltidae", "Aniliidae", "Loxocemidae",
        )
        /** Snakes with a missing or wrong family in the species data. */
        val SNAKE_GENERA = setOf("Micrurus", "Mesotes", "Leptophis", "Elaiophis", "Adelphostigma", "Oligodon", "Lycodon", "Tachymenis")
        /** Spiders with a missing or wrong order in the species data. */
        val SPIDER_GENERA = setOf(
            "Neochelas", "Astia", "Nopalityna", "Famakytta", "Puwere", "Califorenigma", "Leviaraneus", "Songaraneus", "Drapeta",
            "Khalotyna", "Phenasurya", "Spinaarachne", "Gigathele", "Nativus", "Tenkana", "Triascutum", "Pellenattus",
        )
        val GROUPS = setOf("mammal", "bird", "reptile", "amphibian", "fish", "insect", "arachnid", "crustacean", "mollusc", "plant", "fungus")
        val BEE_FAMILIES = setOf("Apidae", "Megachilidae", "Halictidae", "Andrenidae", "Colletidae", "Melittidae", "Stenotritidae")
        val BUTTERFLY_FAMILIES = setOf("Papilionidae", "Pieridae", "Nymphalidae", "Lycaenidae", "Riodinidae", "Hesperiidae", "Hedylidae")
    }
}

object CardBacks {
    val all = listOf(
        CardBack("field", "Field guide", "The classic back", 0) { 0 },
        CardBack("goldleaf", "Golden beetle", "Catch a Legendary species", 1, secret = true) { it.legendaries },
        CardBack("snowleopard", "Snow leopard", "Catch a snow leopard", 1, secret = true) { it.snowLeopard },
        CardBack("coelacanth", "Coelacanth", "Catch a Legendary fish", 1, secret = true) { it.legendaryFish },
        CardBack("flock", "The great flock", "Catch 50 bird species", 50) { it.birds },
        CardBack("snakes", "Snake pit", "Catch 8 snake species", 8) { it.snakes },
        CardBack("treefrog", "Tree frog", "Catch 8 amphibian species", 8) { it.amphibians },
        CardBack("orbweb", "Orb weaver", "Catch 10 spider species", 10) { it.spiders },
        CardBack("octopus", "Octopus", "Catch 15 sea creature species", 15) { it.seaCreatures },
        CardBack("honeycomb", "Honeycomb", "Catch 10 bee species", 10) { it.bees },
        CardBack("butterfly", "Butterfly", "Catch 15 butterfly species", 15) { it.butterflies },
        CardBack("mushrooms", "Mushroom ring", "Catch 15 fungi species", 15) { it.fungi },
        CardBack("skull", "Mushroom skull", "Catch 3 deadly or spooky fungi", 3) { it.spookyFungi },
        CardBack("passionflower", "Passionflower", "Catch 15 flower species", 15) { it.flowers },
        CardBack("fourseasons", "Four seasons", "Catch 15 tree species", 15) { it.trees },
        CardBack("moth", "Night moth", "Catch 15 species after 10 pm", 15) { it.nightSpecies },
        CardBack("dawn", "Dawn chorus", "Catch 15 species before 7 am", 15) { it.dawnSpecies },
        CardBack("map", "World map", "Catch species from 5 different countries", 5) { it.countries },
        CardBack("cabinet", "Cabinet of curiosities", "A secret: you found every curio", Secrets.all.size, ownFrame = true, secret = true) { it.curios },
    )

    fun get(key: String?) = all.firstOrNull { it.key == (if (key == "feather") "flock" else key) } // the birds' back used to be a feather
        ?: all.first()

    /** What the Card backs screen lists: every back except secret ones not yet unlocked. */
    fun visible(stats: CatchStats?) = all.filter { !it.secret || stats != null && isUnlocked(it, stats) }

    fun progress(back: CardBack, stats: CatchStats): Int = if (back.target == 0) 0 else back.count(stats).coerceAtMost(back.target)

    fun isUnlocked(back: CardBack, stats: CatchStats) = back.target == 0 || back.count(stats) >= back.target

    fun unlocked(stats: CatchStats): Set<String> = all.filter { isUnlocked(it, stats) }.mapTo(LinkedHashSet()) { it.key }

    private fun prefs(context: Context) = context.getSharedPreferences("specidex", Context.MODE_PRIVATE)

    /** The back in use. Falls back to the Field guide if the saved one is missing. */
    fun selected(context: Context): CardBack = get(prefs(context).getString("cardBack", null))

    fun select(context: Context, back: CardBack) = prefs(context).edit().putString("cardBack", back.key).apply()

    /**
     * Backs unlocked since the user was last told, and marks them as told. The first call only
     * records what's already unlocked, so existing players aren't flooded with announcements.
     */
    /** Remember what's unlocked now, if nothing has been recorded yet (first launch with this feature). */
    fun initSeen(context: Context, stats: CatchStats) {
        val p = prefs(context)
        if (p.getStringSet("seenBacks", null) == null) p.edit().putStringSet("seenBacks", HashSet(unlocked(stats))).apply()
    }

    fun newlyUnlocked(context: Context, stats: CatchStats): List<CardBack> {
        val p = prefs(context)
        val now = unlocked(stats)
        val seen = p.getStringSet("seenBacks", null)
        p.edit().putStringSet("seenBacks", HashSet(now)).apply()
        if (seen == null) return emptyList()
        return all.filter { it.key in now && it.key !in seen }
    }
}
