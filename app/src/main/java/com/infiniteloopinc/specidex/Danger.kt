package com.infiniteloopinc.specidex

import android.content.Context

/** How careful to be with a species. Never "safe": the app can be wrong, and so can its sources. */
enum class DangerLevel(val label: String) {
    NONE_KNOWN("Not known to be dangerous"),
    UNKNOWN("No safety information"),
    CARE("Take care"),
    DANGEROUS("Dangerous"),
}

/**
 * What the danger is, how serious it is, when it happens and what to do then. The deadly ones have their own
 * advice: "call an ambulance" for a wasp sting scares people for nothing, "wash it" for a stonefish can kill.
 */
enum class DangerKind(
    val key: String, val short: String, val how: String, val whenIt: String, val risk: String, val help: String,
    val deadlyRisk: String = "This can be deadly.", val deadlyHelp: String = EMERGENCY,
) {
    VENOM("venom", "Venomous bite", "Its bite injects venom.",
        "Mostly when it's squeezed, stepped on or picked up. Look, but don't touch.",
        "Usually painful rather than dangerous.", MINOR_BITE,
        "This can be deadly without treatment.", "$EMERGENCY Keep still. Don't cut, suck or tie off a bite."),
    MILD("mild", "Mildly venomous bite", "Its bite can inject a weak venom.",
        "Mostly when it's picked up or cornered.",
        "Usually not serious for people: it may swell and hurt for a while.",
        "Wash the bite and have a doctor look at it, in case it was another snake."),
    SQUEEZE("squeeze", "Powerful snake", "It isn't venomous, but it bites and can squeeze very hard.",
        "When it's handled, cornered or hunting. Don't approach or handle a large one.",
        "Attacks on people are rare.", "Wash a bite and see a doctor. Get other people to help if it wraps around someone.",
        "Attacks are very rare, but a large one is strong enough to kill a person.", "Get other people to help and call emergency services right away."),
    BITE("bite", "Can bite", "It can give a painful bite or scratch.",
        "Mostly when it's touched, fed or cornered.",
        "It won't usually hurt you if you leave it alone.",
        "Wash the wound well with soap and water. See a doctor if it's deep, or if a mammal bit you, because of infection and rabies."),
    STING("sting", "Can sting", "Its sting injects venom.",
        "Mostly when it's touched, stepped on or its nest is disturbed.",
        "Usually painful but not dangerous, unless you're allergic.", "Wash it and cool it. $ALLERGY",
        "This can be deadly without treatment.", "$EMERGENCY Keep still."),
    HAIRS("hairs", "Irritating hairs", "Its hairs or spines can hurt or irritate skin, eyes and lungs. In moths, it's mainly the caterpillar.",
        "When you touch it, or when loose hairs blow around.",
        "Usually an itchy rash that goes away by itself.", "Lift the hairs off with sticky tape and wash the skin. $ALLERGY"),
    JELLY("jelly", "Stings on touch", "Its stinging cells fire when touched, even when it's washed up on the beach.",
        "When skin touches it, in the water or on the sand.",
        "Usually painful but not dangerous.", "Leave the water and ask a lifeguard. $ALLERGY",
        "This can be deadly.", "Get out of the water, call a lifeguard and emergency services right away."),
    SPINE("spine", "Venomous spines", "Its spines or stinger can inject venom or break off in the skin.",
        "When it's stepped on or handled. In shallow water, wear shoes and shuffle your feet.",
        "Usually painful but not dangerous.", "Rinse the wound and see a doctor if the pain is strong or a piece is stuck: it can get infected."),
    ATTACK("attack", "May attack", "It's strong enough to seriously injure a person.",
        "When it's surprised, has young, or people come too close or feed it. Never approach it for a photo.",
        "Attacks are rare if you keep your distance.", "Move away slowly without running, and call emergency services if anyone is hurt.",
        "Most of them avoid people, but an attack can be deadly.", "Move away slowly without running, and call emergency services if anyone is hurt."),
    KICK("kick", "Can kick or charge", "It's big and strong enough to hurt a person.",
        "When it's startled, cornered or protecting its young. Give it plenty of room and don't stand behind it.",
        "It's usually calm if you give it space, but accidents can be serious.", "Move away calmly, and call emergency services if anyone is badly hurt."),
    SHOCK("shock", "Electric shock", "It can give a strong electric shock.",
        "When it's touched or stepped on.",
        "Usually a nasty fright more than a danger, but it's risky in deep water.", "Get out of the water and get medical help if you feel unwell."),
    RABIES("rabies", "Can carry rabies", "A bite or scratch can pass on rabies in some countries.",
        "When it's touched or picked up, above all if it looks sick or unusually tame.",
        "It rarely bites people, and just seeing one is no risk. But rabies is almost always deadly once symptoms start.",
        "Wash the wound with soap and water for 15 minutes and see a doctor the same day."),
    DISEASE("disease", "Can spread disease", "Its bite can pass on diseases in some parts of the world.",
        "When it feeds on you. Cover your skin and use repellent.",
        "Most bites do no harm.", "Remove a tick with tweezers. See a doctor if you get a fever or a spreading rash."),
    PARASITE("parasite", "Can carry a parasite", "It can carry rat lungworm, a parasite that can make people very ill.",
        "When it's eaten raw or undercooked, or you eat after touching it.",
        "No risk if you don't eat it and wash your hands.", "See a doctor if you get a bad headache or a stiff neck in the weeks after."),
    SKIN("skin", "Irritates the skin", "Touching it can cause a rash, blisters or burning.",
        "When it touches bare skin, or you touch your eyes afterwards.",
        "Unpleasant, but usually not dangerous.", "Wash the skin with soap and water. $ALLERGY"),
    SAP("sap", "Irritating sap", "Its sap can irritate skin and eyes, and it can make you ill if eaten.",
        "When it's picked, cut or chewed.",
        "Usually mild on the skin, but painful in the eyes.", "Rinse skin or eyes with plenty of water. If any was eaten, call a poison centre."),
    SUN("sun", "Sap burns in sunlight", "Its sap makes skin burn and blister in sunlight.",
        "When sap gets on your skin and the sun shines on it, often a day later.",
        "Walking past it is fine. Burns can be painful and leave marks.", "Wash the skin right away, keep it out of the sun, and see a doctor for blisters."),
    SPRAY("spray", "Irritating spray", "It can spray a liquid that stings skin and eyes.",
        "When it's picked up or bothered.",
        "Unpleasant, but usually not dangerous.", "Rinse with plenty of water, and see a doctor if your eyes still hurt."),
    SPUR("spur", "Venomous spur", "The male has a venomous spur on each back leg.",
        "When it's picked up.",
        "Not deadly to people, but extremely painful, sometimes for weeks.", "Get medical help: ordinary painkillers hardly work."),
    POISON_TOUCH("poison_touch", "Poisonous skin", "It carries poison on its skin or surface.",
        "When you touch it and then your eyes, mouth or a cut.",
        "Usually not serious if you wash your hands.", "Wash your hands. If you feel unwell, call a poison centre.",
        "This can be deadly. Don't touch it.", "$EMERGENCY Wash the skin with plenty of water."),
    POISON_EAT("poison_eat", "Poisonous if eaten", "Eating it can make you ill.",
        "When it's eaten, raw or sometimes even cooked.",
        "Looking at it is no risk. Eating it mostly upsets the stomach, but it can be worse, above all for children.", "Call a poison centre, even if you feel fine, and tell them what was eaten.",
        "Looking at it is no risk, but eating it can kill.", "Call a poison centre or emergency services right away, even if you feel fine."),
    MIXED("mixed", "Some kinds are dangerous", "Some species in this group are dangerous, and Specidex couldn't tell which one this is.",
        "When it's touched, stepped on or cornered.",
        "Many kinds are no danger to people, but a few are. Keep your distance until you know which one it is.",
        "See a doctor if it bit or stung you, and take the photo with you. $ALLERGY"),
    NONE("", "", "", "", "", "");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: NONE }
}

private const val EMERGENCY = "Call emergency services right away, even if you feel fine."
private const val ALLERGY = "Call emergency services if breathing gets hard, the face swells or someone feels very unwell."
private const val MINOR_BITE =
    "Wash the bite with soap and water and cool it. See a doctor if the pain spreads, it gets worse or you feel ill. $ALLERGY"
private const val ANY_SNAKE = "$EMERGENCY Keep still. Don't cut, suck or tie off a bite."

/** What's special about a well-known danger, from assets/danger_notes.tsv. */
data class DangerNote(val short: String, val risk: String, val help: String = "")

data class Danger(val level: DangerLevel, val kind: DangerKind = DangerKind.NONE, val note: DangerNote? = null, val snake: Boolean = false) {
    private val deadly get() = level == DangerLevel.DANGEROUS
    val short get() = note?.short?.ifEmpty { null } ?: kind.short
    val risk get() = note?.risk ?: if (deadly) kind.deadlyRisk else kind.risk
    val help get() = when {
        kind == DangerKind.MIXED && snake -> ANY_SNAKE
        !note?.help.isNullOrEmpty() -> note!!.help
        deadly -> kind.deadlyHelp
        else -> kind.help
    }

    companion object { val UNKNOWN = Danger(DangerLevel.UNKNOWN) }
}

/** A dangerous species the photo could also show. */
data class Lookalike(val species: Species, val danger: Danger)

/** Danger ratings, from assets/danger.tsv (checked by tools/danger.py). */
class Dangers(private val table: Map<String, Danger>, private val notes: Map<String, DangerNote>, private val species: () -> Collection<Species>) {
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
        val at = names.indexOfFirst { n -> n != null && table.containsKey(sp.group + "\t" + n) }
        if (at < 0) return Danger.UNKNOWN
        val rating = table.getValue(sp.group + "\t" + names[at])
        if (rating.level < DangerLevel.CARE) return rating
        // A note about the family doesn't count when a closer name has a rating of its own.
        val note = names.take(at + 1).firstNotNullOfOrNull { n -> n?.let { notes[sp.group + "\t" + it] } }
        return if (note == null) rating else rating.copy(note = note)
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
        val note = notes[sp.group + "\t" + name]
        val ratings = members.map { ofSpecies(it) }
        fun share(level: DangerLevel) = ratings.count { it.level == level } / ratings.size.toFloat()
        fun usual(level: DangerLevel) = ratings.filter { it.level == level }.groupingBy { it.kind }.eachCount().maxByOrNull { it.value }!!.key
        return when {
            share(DangerLevel.DANGEROUS) >= 0.5f -> Danger(DangerLevel.DANGEROUS, usual(DangerLevel.DANGEROUS), note)
            share(DangerLevel.DANGEROUS) >= 0.005f -> Danger(DangerLevel.CARE,
                if (sp.group == "plant" || sp.group == "fungus") DangerKind.POISON_EAT else DangerKind.MIXED, snake = sp.group == "reptile")
            share(DangerLevel.CARE) >= 0.05f -> Danger(DangerLevel.CARE, usual(DangerLevel.CARE), note)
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
            val notes = HashMap<String, DangerNote>()
            context.assets.open("danger_notes.tsv").bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.isBlank() || line.startsWith("#")) continue
                    val (group, name, short, risk, help) = (line + "\t").split('\t')
                    notes["$group\t$name"] = DangerNote(short, risk, help)
                }
            }
            return Dangers(table, notes, species)
        }
    }
}
