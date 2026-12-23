package com.infiniteloopinc.specidex

enum class AchievementGroup(val label: String) {
    COLLECTION("Collection"), BIRDS("Birds"), BEES("Bees"), BUTTERFLIES("Butterflies"), FUNGI("Fungi"),
    TIME("Day and night"), EXPLORING("Exploring"), SECRET("Secret"),
}

/** One goal on the Achievements screen. Targets and counts come from the reward itself, so they can't drift apart. */
data class Achievement(
    val group: AchievementGroup,
    val name: String,
    val goal: String,
    /** What it unlocks, without giving away which item. */
    val reward: String,
    /** The item's name, shown once it's earned. */
    val rewardName: String,
    val target: Int,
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
        val reward = when (slot) {
            AvatarSlot.OUTFIT -> "an outfit"
            AvatarSlot.HAT -> "a hat"
            AvatarSlot.GEAR -> "gear"
            AvatarSlot.PAL -> "a pal"
            else -> "a look"
        }
        val full = if (goal.startsWith("catch") || goal.startsWith("find")) goal.replaceFirstChar { c -> c.uppercase() } else "Catch $goal"
        return Achievement(group, text.substringBefore(":"), full, reward, it.name, it.target, it.count)
    }

    private fun back(group: AchievementGroup, key: String, name: String): Achievement {
        val b = CardBacks.all.first { it.key == key }
        return Achievement(group, name, b.goal, "a card back", "${b.name} card back", b.target, b.count)
    }

    val all: List<Achievement> = listOf(
        item(AchievementGroup.COLLECTION, AvatarSlot.PAL, "beetle"),
        item(AchievementGroup.COLLECTION, AvatarSlot.OUTFIT, "labcoat"),
        back(AchievementGroup.COLLECTION, "goldleaf", "Living legend"),
        item(AchievementGroup.BIRDS, AvatarSlot.OUTFIT, "camo"),
        item(AchievementGroup.BIRDS, AvatarSlot.GEAR, "binoculars"),
        back(AchievementGroup.BIRDS, "feather", "Ornithologist"),
        item(AchievementGroup.BEES, AvatarSlot.HAT, "veil"),
        back(AchievementGroup.BEES, "honeycomb", "Honey hunter"),
        item(AchievementGroup.BEES, AvatarSlot.PAL, "bee"),
        item(AchievementGroup.BUTTERFLIES, AvatarSlot.GEAR, "net"),
        back(AchievementGroup.BUTTERFLIES, "butterfly", "Lepidopterist"),
        item(AchievementGroup.FUNGI, AvatarSlot.HAT, "mushroom"),
        back(AchievementGroup.FUNGI, "mushrooms", "Mycologist"),
        back(AchievementGroup.TIME, "dawn", "Early bird"),
        item(AchievementGroup.TIME, AvatarSlot.HAT, "torch"),
        back(AchievementGroup.TIME, "moth", "Nocturnal"),
        item(AchievementGroup.EXPLORING, AvatarSlot.OUTFIT, "raincoat"),
        item(AchievementGroup.EXPLORING, AvatarSlot.OUTFIT, "explorer"),
        back(AchievementGroup.EXPLORING, "map", "World traveller"),
        item(AchievementGroup.SECRET, AvatarSlot.PAL, "dragon")
            .copy(rewardName = "Tiny dragon and Cabinet of curiosities card back"),
    )
}
