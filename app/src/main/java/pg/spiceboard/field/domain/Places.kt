package pg.spiceboard.field.domain

/**
 * Admin geography for the pilot. Districts are a fixed list so reports group cleanly;
 * LLG and village stay free text in Phase 1 (with suggestions from earlier entries)
 * until the Board supplies an authoritative LLG/ward list.
 */
object Places {
    const val EAST_SEPIK = "East Sepik"
    const val WEST_SEPIK = "West Sepik (Sandaun)"

    val districtsByProvince: Map<String, List<String>> = linkedMapOf(
        EAST_SEPIK to listOf(
            "Ambunti-Dreikikir", "Angoram", "Maprik", "Wewak", "Wosera-Gawi", "Yangoru-Saussia",
        ),
        WEST_SEPIK to listOf(
            "Aitape-Lumi", "Nuku", "Telefomin", "Vanimo-Green River",
        ),
    )

    val provinces: List<String> get() = districtsByProvince.keys.toList()
}
