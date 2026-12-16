package pg.spiceboard.field.ui

import androidx.annotation.StringRes
import pg.spiceboard.field.R
import pg.spiceboard.field.domain.AgeBand
import pg.spiceboard.field.domain.BeanColour
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.ExtensionTopic
import pg.spiceboard.field.domain.Gender
import pg.spiceboard.field.domain.ProductForm
import pg.spiceboard.field.domain.QualityGrade
import pg.spiceboard.field.domain.SellerType
import pg.spiceboard.field.domain.UserRole
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.domain.VisitType

// Domain enums are pure Kotlin; their translated labels live here, next to the UI.

@StringRes
fun ValidationError.labelRes(): Int = when (this) {
    ValidationError.REQUIRED -> R.string.err_required
    ValidationError.NOT_A_NUMBER -> R.string.err_not_a_number
    ValidationError.OUT_OF_RANGE -> R.string.err_out_of_range
    ValidationError.NOT_WHOLE_NUMBER -> R.string.err_not_whole_number
    ValidationError.INVALID_PHONE -> R.string.err_invalid_phone
    ValidationError.YEAR_OUT_OF_RANGE -> R.string.err_year_out_of_range
    ValidationError.CONSENT_REQUIRED -> R.string.err_consent_required
    ValidationError.GPS_REQUIRED -> R.string.err_gps_required
    ValidationError.SELECT_ONE -> R.string.err_select_one
    ValidationError.PIN_TOO_SHORT -> R.string.err_pin_too_short
    ValidationError.PIN_MISMATCH -> R.string.err_pin_mismatch
    ValidationError.PIN_WRONG -> R.string.err_pin_wrong
    ValidationError.TOO_FEW_POINTS -> R.string.err_too_few_points
    ValidationError.FEMALE_MORE_THAN_TOTAL -> R.string.err_female_more_than_total
    ValidationError.OVERRIDE_REASON_REQUIRED -> R.string.err_override_reason_required
    ValidationError.DATE_IN_FUTURE -> R.string.err_date_in_future
}

@StringRes
fun Commodity.labelRes(): Int = when (this) {
    Commodity.VANILLA -> R.string.commodity_vanilla
    Commodity.CARDAMOM -> R.string.commodity_cardamom
    Commodity.NUTMEG -> R.string.commodity_nutmeg
    Commodity.CINNAMON -> R.string.commodity_cinnamon
    Commodity.PEPPER -> R.string.commodity_pepper
    Commodity.CHILLI -> R.string.commodity_chilli
    Commodity.TURMERIC -> R.string.commodity_turmeric
    Commodity.GINGER -> R.string.commodity_ginger
    Commodity.ANNATTO -> R.string.commodity_annatto
    Commodity.CLOVES -> R.string.commodity_cloves
    Commodity.MINT -> R.string.commodity_mint
    Commodity.OTHER -> R.string.commodity_other
}

@StringRes
fun Gender.labelRes(): Int = when (this) {
    Gender.FEMALE -> R.string.gender_female
    Gender.MALE -> R.string.gender_male
    Gender.NOT_STATED -> R.string.gender_not_stated
}

@StringRes
fun AgeBand.labelRes(): Int = when (this) {
    AgeBand.AGE_15_24 -> R.string.age_15_24
    AgeBand.AGE_25_34 -> R.string.age_25_34
    AgeBand.AGE_35_44 -> R.string.age_35_44
    AgeBand.AGE_45_54 -> R.string.age_45_54
    AgeBand.AGE_55_64 -> R.string.age_55_64
    AgeBand.AGE_65_PLUS -> R.string.age_65_plus
}

@StringRes
fun UserRole.labelRes(): Int = when (this) {
    UserRole.EXTENSION_OFFICER -> R.string.role_extension_officer
    UserRole.QUALITY_INSPECTOR -> R.string.role_quality_inspector
    UserRole.SUPERVISOR -> R.string.role_supervisor
}

@StringRes
fun VisitType.labelRes(): Int = when (this) {
    VisitType.FARM_VISIT -> R.string.visit_type_farm
    VisitType.GROUP_TRAINING -> R.string.visit_type_training
}

@StringRes
fun ProductForm.labelRes(): Int = when (this) {
    ProductForm.GREEN -> R.string.form_green
    ProductForm.CURED -> R.string.form_cured
    ProductForm.DRIED -> R.string.form_dried
    ProductForm.OTHER -> R.string.form_other
}

@StringRes
fun SellerType.labelRes(): Int = when (this) {
    SellerType.FARMER -> R.string.seller_farmer
    SellerType.GROUP -> R.string.seller_group
    SellerType.OTHER -> R.string.seller_other
}

@StringRes
fun QualityGrade.labelRes(): Int = when (this) {
    QualityGrade.A -> R.string.grade_a
    QualityGrade.B -> R.string.grade_b
    QualityGrade.C -> R.string.grade_c
    QualityGrade.D -> R.string.grade_d
    QualityGrade.REJECT -> R.string.grade_reject
}

@StringRes
fun BeanColour.labelRes(): Int = when (this) {
    BeanColour.DARK_BROWN_BLACK -> R.string.colour_dark
    BeanColour.BROWN -> R.string.colour_brown
    BeanColour.REDDISH_BROWN -> R.string.colour_reddish
    BeanColour.LIGHT_OR_PATCHY -> R.string.colour_light_patchy
    BeanColour.GREEN_UNCURED -> R.string.colour_green
}

@StringRes
fun ExtensionTopic.labelRes(): Int = when (this) {
    ExtensionTopic.NURSERY_PLANTING -> R.string.topic_nursery_planting
    ExtensionTopic.SHADE_SUPPORT -> R.string.topic_shade_support
    ExtensionTopic.PRUNING_LOOPING -> R.string.topic_pruning_looping
    ExtensionTopic.POLLINATION -> R.string.topic_pollination
    ExtensionTopic.PEST_DISEASE -> R.string.topic_pest_disease
    ExtensionTopic.HARVEST_MATURITY -> R.string.topic_harvest_maturity
    ExtensionTopic.CURING -> R.string.topic_curing
    ExtensionTopic.STORAGE_PACKING -> R.string.topic_storage_packing
    ExtensionTopic.MARKETING_PRICES -> R.string.topic_marketing_prices
    ExtensionTopic.RECORD_KEEPING -> R.string.topic_record_keeping
    ExtensionTopic.OTHER -> R.string.topic_other
}
