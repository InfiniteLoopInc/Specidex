package com.infiniteloopinc.specidex

/**
 * Sorts plants into trees and flowers for the achievements. The species data only says "plant", so trees
 * go by genus. A flowering tree counts only as a tree; conifers are trees; grasses, sedges, rushes,
 * ferns and mosses are neither. Genera that are mostly shrubs or herbs count as flowers.
 */
object Plants {
    fun isTree(sp: Species): Boolean =
        sp.group == "plant" && (sp.cls in CONIFER_CLASSES || sp.family == "Arecaceae" && genus(sp) !in SHRUB_PALMS ||
            genus(sp) in TREE_GENERA || sp.sci in TREE_SPECIES)

    fun isFlower(sp: Species): Boolean =
        sp.group == "plant" && sp.cls in FLOWERING_CLASSES && sp.family !in GRASSY_FAMILIES && !isTree(sp)

    private fun genus(sp: Species) = sp.sci.substringBefore(' ')

    private val CONIFER_CLASSES = setOf("Pinopsida", "Ginkgoopsida")
    private val FLOWERING_CLASSES = setOf("Magnoliopsida", "Liliopsida")
    private val GRASSY_FAMILIES = setOf("Poaceae", "Cyperaceae", "Juncaceae", "Typhaceae", "Zosteraceae", "Posidoniaceae", "Potamogetonaceae")
    private val SHRUB_PALMS = setOf("Serenoa", "Calamus", "Chamaerops")

    private val TREE_SPECIES = setOf(
        "Cornus florida", "Cornus kousa", "Cornus nuttallii", "Cornus mas", "Yucca brevifolia", "Rhus typhina",
        "Hibiscus tiliaceus", "Salix babylonica", "Salix alba", "Salix nigra", "Salix fragilis", "Salix caprea",
    )

    private val TREE_GENERA = (
        "Acacia Acer Adansonia Aesculus Ailanthus Albizia Alectryon Alnus Aloidendron Alphitonia Amelanchier Annona Arbutus Aria " +
            "Artocarpus Asimina Averrhoa Avicennia Azadirachta Barringtonia Beilschmiedia Betula Brachychiton Broussonetia Bursera " +
            "Camphora Carpinus Carpodetus Carya Castanea Casuarina Catalpa Ceiba Celtis Ceratonia Cercis Chilopsis Chionanthus " +
            "Chrysolepis Citrus Coccoloba Cocos Conocarpus Cordia Cordyline Corymbia Corynocarpus Couroupita Crataegus Crescentia " +
            "Cupaniopsis Delonix Didymocheton Dimocarpus Diospyros Dysoxylum Ebenopsis Elaeocarpus Entelea Eriobotrya Erythrina " +
            "Eucalyptus Fagus Ficus Fraxinus Fuscospora Gleditsia Gliricidia Guazuma Gymnocladus Handroanthus Hedycarya Hoheria " +
            "Jacaranda Juglans Knightia Koelreuteria Laburnum Lagerstroemia Laguncularia Laurelia Laurus Leucaena Liquidambar " +
            "Liriodendron Maclura Magnolia Malus Mangifera Melaleuca Melia Metrosideros Moringa Morus Muntingia Neltuma " +
            "Notholithocarpus Nothofagus Nyssa Olea Olneya Ostrya Paraserianthes Parkinsonia Paulownia Pennantia Persea Pistacia " +
            "Pithecellobium Platanus Pongamia Populus Prosopis Prunus Pseudopanax Psidium Pterophylla Pyrus Quercus Rhizophora " +
            "Robinia Sapindus Sassafras Schefflera Heptapleurum Schinus Senegalia Sorbus Spathodea Styphnolobium Tabebuia " +
            "Tamarindus Tectona Terminalia Theobroma Tilia Torminalis Trema Triadica Ulmus Umbellularia Ungnadia Vachellia " +
            "Vernicia Weinmannia Zelkova Ziziphus"
        ).split(" ").toSet()
}

/** Fungi that count toward the Mushroom skull: truly deadly ones, and ones with a deathly name. */
object SpookyFungi {
    val SPECIES = setOf(
        // deadly
        "Amanita phalloides", "Amanita virosa", "Amanita bisporigera", "Amanita ocreata", "Amanita verna", "Amanita pantherina",
        "Galerina marginata", "Gyromitra esculenta", "Paxillus involutus", "Cortinarius rubellus", "Cortinarius orellanus",
        // deathly names
        "Xylaria polymorpha", "Clathrus archeri", "Omphalotus nidiformis", "Omphalotus illudens", "Omphalotus olivascens",
        "Omphalotus olearius", "Urnula craterium", "Mutinus elegans", "Mycena haematopus", "Hydnellum peckii",
    )
}
