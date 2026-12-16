package pg.spiceboard.field.domain

/**
 * One commodity as the Board configures it (server table `commodities`, migration 003).
 * [code] is a string so the phone can carry codes it has no enum constant for; such codes are
 * simply not offered in pickers until an app update adds them.
 */
data class CommoditySpec(
    val code: String,
    val category: CommodityCategory,
    val regulated: Boolean = true,
    val active: Boolean = true,
    val grading: GradingScheme = GradingScheme.GENERIC,
    val sortOrder: Int = 100,
    val name: String? = null,
    val nameTpi: String? = null,
    val includes: String? = null,
)

/**
 * The phone's view of the regulated commodities: the server's list when the phone has pulled
 * one, otherwise built-in defaults matching the server's seed. Pure Kotlin, unit-tested.
 */
object CommodityCatalog {
    val DEFAULTS: List<CommoditySpec> = listOf(
        CommoditySpec("VANILLA", CommodityCategory.POD_SEED, grading = GradingScheme.VANILLA, sortOrder = 10),
        CommoditySpec("CARDAMOM", CommodityCategory.POD_SEED, sortOrder = 20),
        CommoditySpec("NUTMEG", CommodityCategory.POD_SEED, sortOrder = 30, includes = "mace"),
        CommoditySpec("ANNATTO", CommodityCategory.POD_SEED, sortOrder = 40),
        CommoditySpec("GINGER", CommodityCategory.ROOT_BARK, sortOrder = 50),
        CommoditySpec("TURMERIC", CommodityCategory.ROOT_BARK, sortOrder = 60),
        CommoditySpec("CINNAMON", CommodityCategory.ROOT_BARK, sortOrder = 70),
        CommoditySpec("PEPPER", CommodityCategory.FRUIT_BUD_LEAF, sortOrder = 80),
        CommoditySpec("CLOVES", CommodityCategory.FRUIT_BUD_LEAF, sortOrder = 90),
        CommoditySpec("MINT", CommodityCategory.FRUIT_BUD_LEAF, sortOrder = 100),
        CommoditySpec("CHILLI", CommodityCategory.FRUIT_BUD_LEAF, sortOrder = 110, includes = "paprika, pimento, tabasco"),
        CommoditySpec("OTHER", CommodityCategory.OTHER, regulated = false, sortOrder = 999),
    )

    /** The server's list wins whole when present: the Board may have hidden or added spices. */
    fun effective(server: List<CommoditySpec>?): List<CommoditySpec> =
        (if (server.isNullOrEmpty()) DEFAULTS else server).sortedWith(compareBy({ it.sortOrder }, { it.code }))

    fun spec(specs: List<CommoditySpec>, commodity: Commodity): CommoditySpec =
        specs.firstOrNull { it.code == commodity.name }
            ?: DEFAULTS.first { it.code == commodity.name || it.code == "OTHER" }

    /**
     * Commodities to offer in a picker: active ones this app version knows, in the Board's order.
     * [keep] stays in the list even if since hidden, so editing an old record never drops its value.
     */
    fun selectable(specs: List<CommoditySpec>, keep: Commodity? = null): List<Commodity> {
        val offered = specs.filter { it.active }.mapNotNull { Commodity.fromCode(it.code) }
        val list = if (offered.isEmpty()) Commodity.entries else offered
        return if (keep != null && keep !in list) list + keep else list
    }

    fun regulated(specs: List<CommoditySpec>, commodity: Commodity): Boolean = spec(specs, commodity).regulated

    fun grading(specs: List<CommoditySpec>, commodity: Commodity): GradingScheme = spec(specs, commodity).grading

    /** Regulated codes per category: used to check the eleven statutory categories are covered. */
    fun byCategory(specs: List<CommoditySpec>): Map<CommodityCategory, List<String>> =
        specs.filter { it.regulated }.groupBy({ it.category }, { it.code })
}
