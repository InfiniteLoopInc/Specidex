package com.infiniteloopinc.specidex

import android.content.Context

/** How careful to be with a species. Never "safe": the app can be wrong, and so can its sources. */
enum class DangerLevel(val label: String) {
    NONE_KNOWN("Not known to be dangerous"),
    UNKNOWN("No safety information"),
    CARE("Take care"),
    DANGEROUS("Dangerous"),
}

/** What the danger is, when it happens and what to do then. */
enum class DangerKind(val key: String, val short: String, val how: String, val whenIt: String, val help: String) {
    VENOM("venom", "Venomous bite", "Its bite injects venom.",
        "Mostly when it's stepped on, picked up or cornered. Keep your distance.", MEDICAL_BITE),
    MILD("mild", "Mildly venomous bite", "Its bite can inject a weak venom.",
        "Mostly when it's picked up or cornered.", "Wash the bite and get medical advice, even if it looks minor."),
    SQUEEZE("squeeze", "Powerful snake", "It isn't venomous, but it bites and can squeeze very hard.",
        "When it's handled, cornered or hunting. Never approach or handle a large one.", "Get help from other people right away, and see a doctor for any bite."),
    BITE("bite", "Can bite", "It can give a painful bite or scratch.",
        "Mostly when it's touched, fed or cornered.", "Wash the wound well with soap and water, and see a doctor if it's deep or from a mammal."),
    STING("sting", "Can sting", "Its sting injects venom.",
        "Mostly when it's touched, stepped on or its nest is disturbed.", ALLERGY),
    HAIRS("hairs", "Irritating hairs", "Its hairs or spines can hurt or irritate skin, eyes and lungs. In moths, it's mainly the caterpillar.",
        "When you touch it, or when loose hairs blow around.", "Lift the hairs off with sticky tape and wash the skin. " + ALLERGY),
    JELLY("jelly", "Stings on touch", "Its stinging cells fire when touched, even when it's washed up on the beach.",
        "When skin touches it, in the water or on the sand.", "Leave the water and ask a lifeguard. " + ALLERGY),
    SPINE("spine", "Venomous spines", "Its spines or stinger can inject venom or break off in the skin.",
        "When it's stepped on or handled. Wear shoes in the shallows and shuffle your feet.", "Get medical help: these wounds can be very painful and get infected."),
    ATTACK("attack", "May attack", "It's strong enough to seriously injure a person.",
        "When it's surprised, has young, or people come too close or feed it. Never approach it for a photo.", "Move away slowly without running, and call emergency services if anyone is hurt."),
    KICK("kick", "Can kick or charge", "It's big and strong enough to seriously hurt a person.",
        "When it's startled, cornered or protecting its young. Give it plenty of room and don't stand behind it.", "Move away calmly, and call emergency services if anyone is badly hurt."),
    SHOCK("shock", "Electric shock", "It can give a strong electric shock.",
        "When it's touched or stepped on.", "Get out of the water and get medical help if you feel unwell."),
    RABIES("rabies", "Can carry rabies", "A bite or scratch can pass on rabies, which is almost always deadly once symptoms start.",
        "When it's touched or picked up, above all if it looks sick or unusually tame.", "Wash the wound with soap and water for 15 minutes and see a doctor the same day."),
    DISEASE("disease", "Can spread disease", "Its bite can pass on diseases in some parts of the world.",
        "When it feeds on you. Cover your skin and use repellent.", "Remove a tick with tweezers. See a doctor if you get a fever or a spreading rash."),
    PARASITE("parasite", "Can carry a parasite", "It can carry rat lungworm, a parasite that can make people very ill.",
        "When it's eaten raw or undercooked, or you eat after touching it.", "Wash your hands after touching it. See a doctor if you get a bad headache or a stiff neck."),
    SKIN("skin", "Irritates the skin", "Touching it can cause a rash, blisters or burning.",
        "When it touches bare skin, or you touch your eyes afterwards.", "Wash the skin with soap and water. " + ALLERGY),
    SAP("sap", "Irritating sap", "Its sap can irritate skin and eyes, and it can make you ill if eaten.",
        "When it's picked, cut or chewed.", "Rinse skin or eyes with plenty of water. If any was eaten, call a poison centre."),
    SUN("sun", "Sap burns in sunlight", "Its sap makes skin burn and blister in sunlight.",
        "When sap gets on your skin and the sun shines on it, often a day later.", "Wash the skin right away, keep it out of the sun, and see a doctor for blisters."),
    SPRAY("spray", "Irritating spray", "It can spray a liquid that stings skin and eyes.",
        "When it's picked up or bothered.", "Rinse with plenty of water, and see a doctor if your eyes still hurt."),
    SPUR("spur", "Venomous spur", "The male has a venomous spur on each back leg.",
        "When it's picked up.", "Get medical help: it's extremely painful."),
    POISON_TOUCH("poison_touch", "Poisonous skin", "It carries poison on its skin or surface.",
        "When you touch it and then your eyes, mouth or a cut.", "Wash your hands. If you feel unwell, call a poison centre."),
    POISON_EAT("poison_eat", "Poisonous if eaten", "Eating it can make you ill, sometimes seriously.",
        "When any part is eaten, cooked or raw.", "Call a poison centre or emergency services right away, even before you feel ill."),
    MIXED("mixed", "Some kinds are dangerous", "Some species in this group are dangerous, and Specidex couldn't tell which one this is.",
        "Keep your distance and don't touch it.", MEDICAL_BITE),
    NONE("", "", "", "", "");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: NONE }
}

private const val MEDICAL_BITE =
    "Call emergency services right away, even if you feel fine. Keep still. Don't cut, suck or tie off a bite."
private const val ALLERGY =
    "Call emergency services if breathing gets hard, the face swells or someone feels very unwell."

data class Danger(val level: DangerLevel, val kind: DangerKind = DangerKind.NONE) {
    companion object { val UNKNOWN = Danger(DangerLevel.UNKNOWN) }
}

/** A dangerous species the photo could also show. */
data class Lookalike(val species: Species, val danger: Danger)

/** Danger ratings, from assets/danger.tsv (checked by tools/danger.py). */
class Dangers(private val table: Map<String, Danger>, private val species: () -> Collection<Species>) {
    private val groups = HashMap<String, Danger>()

    fun of(sp: Species): Danger = when {
        sp.id.startsWith(Secrets.PREFIX) -> Danger.UNKNOWN
        sp.id.startsWith("taxon:") -> synchronized(groups) { groups.getOrPut(sp.id) { ofGroup(sp) } }
        Classifier.isSpecies(sp) -> ofSpecies(sp)
        else -> synchronized(groups) { groups.getOrPut(sp.id) { ofGroup(sp) } }
    }

    private fun ofSpecies(sp: Species): Danger {
        val words = sp.sci.split(' ')
        val names = listOf(sp.sci, words.take(2).joinToString(" "), words[0], sp.family, sp.order, sp.cls, "group:" + sp.group)
        return names.firstNotNullOfOrNull { n -> n?.let { table[sp.group + "\t" + it] } } ?: Danger.UNKNOWN
    }

    /**
     * "Unidentified snake": as dangerous as its members, assuming the worst. When only the genus is known,
     * its whole family counts too: the genus is a guess, and the relatives are what it gets mixed up with.
     */
    private fun ofGroup(sp: Species): Danger {
        val own = ofMembers(sp, sp.sci)
        val family = sp.family?.takeIf { sp.rank == "GENUS" && own.level < DangerLevel.CARE }?.let { ofMembers(sp, it) }
        return if (family != null && family.level >= DangerLevel.CARE) family else own
    }

    private fun ofMembers(sp: Species, name: String): Danger {
        val members = species().filter {
            it.group == sp.group && Classifier.isSpecies(it) &&
                (it.cls == name || it.order == name || it.family == name || it.sci.substringBefore(' ') == name)
        }
        if (members.isEmpty()) return Danger.UNKNOWN
        val ratings = members.map { ofSpecies(it) }
        fun share(level: DangerLevel) = ratings.count { it.level == level } / ratings.size.toFloat()
        fun usual(level: DangerLevel) = ratings.filter { it.level == level }.groupingBy { it.kind }.eachCount().maxByOrNull { it.value }!!.key
        return when {
            share(DangerLevel.DANGEROUS) >= 0.5f -> Danger(DangerLevel.DANGEROUS, usual(DangerLevel.DANGEROUS))
            share(DangerLevel.DANGEROUS) >= 0.005f -> Danger(DangerLevel.CARE,
                if (sp.group == "plant" || sp.group == "fungus") DangerKind.POISON_EAT else DangerKind.MIXED)
            share(DangerLevel.CARE) >= 0.05f -> Danger(DangerLevel.CARE, usual(DangerLevel.CARE))
            share(DangerLevel.NONE_KNOWN) >= 0.9f -> Danger(DangerLevel.NONE_KNOWN)
            else -> Danger.UNKNOWN
        }
    }

    /** The most likely more dangerous species among the other answers, if it's a real possibility. */
    fun lookalike(r: Identification): Lookalike? {
        if (r.secret != null) return null
        val answer = r.candidate?.species
        val own = answer?.let { of(it).level } ?: DangerLevel.UNKNOWN
        return r.possible
            .filter { it.score >= LOOKALIKE && Classifier.isSpecies(it.species) && it.species.id != answer?.id }
            .map { it to of(it.species) }
            .filter { (sp, d) ->
                d.level > own && (d.level == DangerLevel.DANGEROUS ||
                    // milder ones only when they're the same kind of thing as the answer; "could be a pig" helps nobody
                    d.level == DangerLevel.CARE && sp.species.group == answer?.group && answer.group != "mammal")
            }
            .maxWithOrNull(compareBy({ it.second.level }, { it.first.score }))
            ?.let { (c, d) -> Lookalike(c.species, d) }
    }

    companion object {
        /** A dangerous runner-up counts from this score: low on purpose. */
        private const val LOOKALIKE = 0.05f

        fun load(context: Context, species: () -> Collection<Species>): Dangers {
            val table = HashMap<String, Danger>()
            context.assets.open("danger.tsv").bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.isBlank() || line.startsWith("#")) continue
                    val (group, name, level, kind) = (line + "\t\t").split('\t')
                    table["$group\t$name"] = Danger(
                        when (level) {
                            "D" -> DangerLevel.DANGEROUS
                            "C" -> DangerLevel.CARE
                            "G" -> DangerLevel.NONE_KNOWN
                            else -> DangerLevel.UNKNOWN
                        },
                        DangerKind.of(kind),
                    )
                }
            }
            return Dangers(table, species)
        }
    }
}
