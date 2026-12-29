package com.infiniteloopinc.specidex

enum class AchievementGroup(val label: String) {
    COLLECTION("Collection"), LEGENDARY("Legendary finds"), BIRDS("Birds"), SNAKES("Snakes and amphibians"), SPIDERS("Spiders"), SEA("Sea life"), BEES("Bees"), BUTTERFLIES("Butterflies"), FUNGI("Fungi"), PLANTS("Plants"),
    TIME("Day and night"), EXPLORING("Exploring"), SECRET("Secret"),
}

/** One goal on the Achievements screen. Targets and counts come from the reward itself, so they can't drift apart. */
data class Achievement(
    val group: AchievementGroup,
    val name: String,
    val goal: String,
    /** The name of the item it unlocks. */
    val reward: String,
    val target: Int,
    /** The reward is a hidden card back, so it isn't named until it's earned. */
    val hiddenReward: Boolean = false,
    /** What a secret one shows, name and text, once the player is on its trail. */
    val teaser: (CatchStats) -> Pair<String, String>? = { null },
    val count: (CatchStats) -> Int,
) {
    val secret get() = group == AchievementGroup.SECRET
    fun progress(stats: CatchStats?) = if (stats == null) 0 else count(stats).coerceAtMost(target)
    fun done(stats: CatchStats?) = stats != null && count(stats) >= target
}

object Achievements {
    private fun item(group: AchievementGroup, slot: AvatarSlot, key: String): Achievement {
        val it = AvatarItems.of(slot).first { i -> i.key == key }
        val text = it.achievement.orEmpty()
        val goal = text.substringAfter(": ")
        val full = if (goal.startsWith("catch") || goal.startsWith("find")) goal.replaceFirstChar { c -> c.uppercase() } else "Catch $goal"
        return Achievement(group, text.substringBefore(":"), full, it.name, it.target, count = it.count)
    }

    private fun back(group: AchievementGroup, key: String, name: String): Achievement {
        val b = CardBacks.all.first { it.key == key }
        return Achievement(group, name, b.goal, "${b.name} card back", b.target, b.secret, count = b.count)
    }

    val all: List<Achievement> = listOf(
        item(AchievementGroup.COLLECTION, AvatarSlot.PAL, "beetle"),
        item(AchievementGroup.COLLECTION, AvatarSlot.OUTFIT, "labcoat").copy(reward = "Lab coat and Laurel wreath"),
        item(AchievementGroup.COLLECTION, AvatarSlot.PAL, "chameleon"),
        item(AchievementGroup.COLLECTION, AvatarSlot.GEAR, "satchel")
            .copy(goal = "Catch one of each: mammal, bird, reptile, amphibian, fish, insect, spider or scorpion, crustacean, snail or other mollusc, plant and fungus"),
        back(AchievementGroup.LEGENDARY, "goldleaf", "Living legend"),
        back(AchievementGroup.LEGENDARY, "snowleopard", "Ghost of the mountains"),
        back(AchievementGroup.LEGENDARY, "coelacanth", "Living fossil"),
        item(AchievementGroup.BIRDS, AvatarSlot.OUTFIT, "camo"),
        item(AchievementGroup.BIRDS, AvatarSlot.GEAR, "binoculars"),
        back(AchievementGroup.BIRDS, "flock", "Ornithologist"),
        back(AchievementGroup.SNAKES, "snakes", "Snake charmer"),
        back(AchievementGroup.SNAKES, "treefrog", "Leap of faith"),
        back(AchievementGroup.SPIDERS, "orbweb", "Web master"),
        back(AchievementGroup.SEA, "octopus", "Deep diver"),
        item(AchievementGroup.BEES, AvatarSlot.HAT, "veil"),
        back(AchievementGroup.BEES, "honeycomb", "Honey hunter"),
        item(AchievementGroup.BEES, AvatarSlot.PAL, "bee"),
        item(AchievementGroup.BUTTERFLIES, AvatarSlot.PAL, "butterfly"),
        back(AchievementGroup.BUTTERFLIES, "butterfly", "Lepidopterist"),
        item(AchievementGroup.FUNGI, AvatarSlot.HAT, "mushroom"),
        back(AchievementGroup.FUNGI, "mushrooms", "Mycologist"),
        back(AchievementGroup.FUNGI, "skull", "Memento mori")
            .copy(goal = "Catch 3 deadly or spooky fungi, like a deathcap or dead man's fingers. Look, don't touch or eat!"),
        back(AchievementGroup.PLANTS, "passionflower", "Full bloom"),
        back(AchievementGroup.PLANTS, "fourseasons", "Tree hugger"),
        back(AchievementGroup.TIME, "dawn", "Early bird"),
        item(AchievementGroup.TIME, AvatarSlot.HAT, "torch"),
        back(AchievementGroup.TIME, "moth", "Nocturnal"),
        item(AchievementGroup.EXPLORING, AvatarSlot.OUTFIT, "raincoat"),
        item(AchievementGroup.EXPLORING, AvatarSlot.OUTFIT, "explorer"),
        back(AchievementGroup.EXPLORING, "map", "World traveller"),
        back(AchievementGroup.SECRET, "cabinet", "Curator").copy(goal = "Find every curio"),
        item(AchievementGroup.SECRET, AvatarSlot.PAL, "dragon").copy(
            goal = "Hatch the mysterious egg",
            teaser = { if (it.eggFound) "A mysterious egg" to "${DragonEgg.INTRO} Listen to it among your explorer's pals." else null },
        ),
    )
}
