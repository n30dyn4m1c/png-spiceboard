package pg.spiceboard.field.sync

import org.json.JSONArray
import org.json.JSONObject
import pg.spiceboard.field.domain.CommodityCategory
import pg.spiceboard.field.domain.CommoditySpec
import pg.spiceboard.field.domain.GradeRule
import pg.spiceboard.field.domain.GradingScheme
import pg.spiceboard.field.domain.LevyBasis
import pg.spiceboard.field.domain.LevyKind
import pg.spiceboard.field.domain.LevyRate
import pg.spiceboard.field.domain.LicenceTypeSpec
import pg.spiceboard.field.domain.PriceBand
import pg.spiceboard.field.domain.QualityGrade
import pg.spiceboard.field.domain.ReferenceData
import pg.spiceboard.field.domain.TradeActivity
import java.time.LocalDate

/**
 * Parses the "reference" block of GET /api/v1/sync/pull. Lenient on purpose: an entry with an
 * unknown category, grade or scheme is skipped rather than failing the whole snapshot, so a
 * newer server never breaks an older phone.
 */
object ReferenceJson {
    const val KIND = "board_reference"

    fun parse(body: String): ReferenceData = parse(JSONObject(body))

    fun parse(json: JSONObject): ReferenceData = ReferenceData(
        commodities = json.optJSONArray("commodities").objects().mapNotNull(::commodity),
        gradeRules = json.optJSONArray("grade_rules").objects().mapNotNull(::gradeRule),
        licenceTypes = json.optJSONArray("licence_types").objects().mapNotNull(::licenceType),
        levyRates = json.optJSONArray("levy_rates").objects().mapNotNull(::levyRate),
        priceBands = json.optJSONArray("price_bands").objects().mapNotNull(::priceBand),
    )

    private fun date(o: JSONObject, name: String): LocalDate? =
        o.str(name)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }

    private fun levyRate(o: JSONObject): LevyRate? {
        return LevyRate(
            kind = o.enum<LevyKind>("kind") ?: return null,
            commodity = o.str("commodity") ?: return null,
            grade = o.str("grade"),
            basis = o.enum<LevyBasis>("basis") ?: return null,
            rate = o.dbl("rate") ?: return null,
            effectiveFrom = date(o, "effective_from") ?: return null,
            effectiveTo = date(o, "effective_to"),
        )
    }

    private fun priceBand(o: JSONObject): PriceBand? {
        return PriceBand(
            commodity = o.str("commodity") ?: return null,
            active = o.optBoolean("active", true),
            levyTriggerToea = o.lng("levy_trigger_toea_per_kg"),
            bountyFloorToea = o.lng("bounty_floor_toea_per_kg"),
            bountySharePct = o.dbl("bounty_share_pct") ?: 50.0,
            bountyCapToea = o.lng("bounty_cap_toea_per_kg"),
            pricePeriod = o.str("period"),
            priceToea = o.lng("price_toea_per_kg"),
        )
    }

    internal fun JSONObject.strings(name: String): List<String> {
        val a = optJSONArray(name) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotEmpty() } }
    }

    private fun licenceType(o: JSONObject): LicenceTypeSpec? {
        val code = o.str("code") ?: return null
        return LicenceTypeSpec(
            code = code,
            permits = o.strings("permits").mapNotNull { p -> TradeActivity.entries.firstOrNull { it.name == p } }.toSet(),
            termMonths = o.optInt("term_months", 12),
            active = o.optBoolean("active", true),
            name = o.str("name"),
            nameTpi = o.str("name_tpi"),
        )
    }

    internal fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    internal fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

    internal fun JSONObject.dbl(name: String): Double? = if (isNull(name) || !has(name)) null else optDouble(name).takeIf { !it.isNaN() }

    internal fun JSONObject.lng(name: String): Long? = if (isNull(name) || !has(name)) null else optLong(name)

    internal inline fun <reified E : Enum<E>> JSONObject.enum(name: String): E? =
        str(name)?.let { v -> enumValues<E>().firstOrNull { it.name == v } }

    private fun commodity(o: JSONObject): CommoditySpec? {
        val code = o.str("code") ?: return null
        return CommoditySpec(
            code = code,
            category = o.enum<CommodityCategory>("category") ?: return null,
            regulated = o.optBoolean("regulated", true),
            active = o.optBoolean("active", true),
            grading = o.enum<GradingScheme>("grading") ?: GradingScheme.GENERIC,
            sortOrder = o.optInt("sort_order", 100),
            name = o.str("name"),
            nameTpi = o.str("name_tpi"),
            includes = o.str("includes"),
        )
    }

    private fun gradeRule(o: JSONObject): GradeRule? {
        return GradeRule(
            commodity = o.str("commodity") ?: return null,
            grade = o.enum<QualityGrade>("grade") ?: return null,
            maxMoisturePct = o.dbl("max_moisture_pct"),
            maxForeignMatterPct = o.dbl("max_foreign_matter_pct"),
            maxDefectsPct = o.dbl("max_defects_pct"),
        )
    }
}
