package pg.spiceboard.field.domain

// Domain enums are stored in Room by name (TEXT). Never rename a constant once
// data exists in the field: add new ones instead, and map old names in a migration.

/**
 * Codes for the spices the Board regulates under the Spice Industry Act 1989 (as amended): the
 * eleven statutory categories plus OTHER. Which of them are offered, regulated and how they are
 * graded is configured by the Board on the server and pulled to the phone (see CommodityCatalog);
 * this enum is only the set of codes this app version can store and label.
 * NUTMEG covers nutmeg and mace; CHILLI covers paprika, pimento and tabasco; PEPPER is black pepper.
 */
enum class Commodity {
    VANILLA, CARDAMOM, NUTMEG, CINNAMON, PEPPER, CHILLI, TURMERIC, GINGER, OTHER,
    // Added in database version 2 (statutory alignment). Append only.
    ANNATTO, CLOVES, MINT;

    companion object {
        fun fromCode(code: String?): Commodity? = entries.firstOrNull { it.name == code }
    }
}

/** The Act's three groups of regulated spices. */
enum class CommodityCategory { POD_SEED, ROOT_BARK, FRUIT_BUD_LEAF, OTHER }

/** How the inspection form suggests a grade: vanilla bean measurements, or generic dried-spice limits. */
enum class GradingScheme { VANILLA, GENERIC }

enum class Gender { FEMALE, MALE, NOT_STATED }

/** Coarse age bands, used when a farmer does not know their birth year. */
enum class AgeBand { AGE_15_24, AGE_25_34, AGE_35_44, AGE_45_54, AGE_55_64, AGE_65_PLUS }

enum class UserRole { EXTENSION_OFFICER, QUALITY_INSPECTOR, SUPERVISOR }

/** Lifecycle of a record relative to the (future) central server. */
enum class SyncStatus { PENDING, SYNCED, CONFLICT }

enum class VisitType { FARM_VISIT, GROUP_TRAINING }

/** State of the product being harvested, bought or inspected. */
enum class ProductForm { GREEN, CURED, DRIED, OTHER }

enum class SellerType { FARMER, GROUP, OTHER }

/** How a plot's area was obtained; matters for later analysis of yield per hectare. */
enum class AreaSource { ESTIMATED, GPS_BOUNDARY }

/** Board grades A-D plus reject. Shared by purchases and inspections. */
enum class QualityGrade { A, B, C, D, REJECT }

/** Simplified visual colour classes for cured vanilla beans. */
enum class BeanColour { DARK_BROWN_BLACK, BROWN, REDDISH_BROWN, LIGHT_OR_PATCHY, GREEN_UNCURED }

/**
 * Extension topics. Stored as their names in a list column (not as an enum column) so
 * that topic codes added later on the server do not crash older app versions.
 */
enum class ExtensionTopic {
    NURSERY_PLANTING, SHADE_SUPPORT, PRUNING_LOOPING, POLLINATION, PEST_DISEASE,
    HARVEST_MATURITY, CURING, STORAGE_PACKING, MARKETING_PRICES, RECORD_KEEPING, OTHER;

    companion object {
        fun fromCode(code: String): ExtensionTopic? = entries.firstOrNull { it.name == code }
    }
}

object AgeBands {
    fun forBirthYear(birthYear: Int, currentYear: Int): AgeBand? {
        val age = currentYear - birthYear
        return when {
            age < 15 -> null
            age <= 24 -> AgeBand.AGE_15_24
            age <= 34 -> AgeBand.AGE_25_34
            age <= 44 -> AgeBand.AGE_35_44
            age <= 54 -> AgeBand.AGE_45_54
            age <= 64 -> AgeBand.AGE_55_64
            else -> AgeBand.AGE_65_PLUS
        }
    }
}

/** Kinds of compliance problem an officer can report (plan module 8). Matches the server's CaseType. */
enum class CaseType {
    UNLICENSED_TRADING, EXPIRED_LICENCE, TAMPERED_PRODUCT, IMMATURE_HARVEST, BORDER_TRADE, UNDERPAYMENT, OTHER,
}
