package pg.spiceboard.field.ui

import androidx.annotation.StringRes
import pg.spiceboard.field.R
import pg.spiceboard.field.domain.AgeBand
import pg.spiceboard.field.domain.AuditCheck
import pg.spiceboard.field.domain.AuditOutcome
import pg.spiceboard.field.domain.AuditStage
import pg.spiceboard.field.domain.CaseType
import pg.spiceboard.field.domain.PermissionReason
import pg.spiceboard.field.domain.TradeActivity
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

@StringRes
fun CaseType.labelRes(): Int = when (this) {
    CaseType.UNLICENSED_TRADING -> R.string.case_type_unlicensed_trading
    CaseType.EXPIRED_LICENCE -> R.string.case_type_expired_licence
    CaseType.TAMPERED_PRODUCT -> R.string.case_type_tampered_product
    CaseType.IMMATURE_HARVEST -> R.string.case_type_immature_harvest
    CaseType.BORDER_TRADE -> R.string.case_type_border_trade
    CaseType.UNDERPAYMENT -> R.string.case_type_underpayment
    CaseType.AUDIT_NON_COMPLIANCE -> R.string.case_type_audit_non_compliance
    CaseType.UNPAID_LEVY -> R.string.case_type_unpaid_levy
    CaseType.OTHER -> R.string.case_type_other
}

@StringRes
fun AuditStage.labelRes(): Int = when (this) {
    AuditStage.PRODUCTION_DRYING -> R.string.audit_stage_production_drying
    AuditStage.HANDLING_GRADING -> R.string.audit_stage_handling_grading
    AuditStage.PACKING -> R.string.audit_stage_packing
    AuditStage.STORAGE -> R.string.audit_stage_storage
    AuditStage.TRANSPORT -> R.string.audit_stage_transport
}

@StringRes
fun AuditOutcome.labelRes(): Int = when (this) {
    AuditOutcome.COMPLIANT -> R.string.audit_outcome_compliant
    AuditOutcome.MINOR_ISSUES -> R.string.audit_outcome_minor_issues
    AuditOutcome.NON_COMPLIANT -> R.string.audit_outcome_non_compliant
}

@StringRes
fun AuditCheck.labelRes(): Int = when (this) {
    AuditCheck.LICENCE_DISPLAYED -> R.string.audit_check_licence_displayed
    AuditCheck.RECORDS_KEPT -> R.string.audit_check_records_kept
    AuditCheck.HARVEST_MATURE -> R.string.audit_check_harvest_mature
    AuditCheck.DRYING_RAISED_SURFACE -> R.string.audit_check_drying_raised_surface
    AuditCheck.DRYING_COVERED_FROM_RAIN -> R.string.audit_check_drying_covered_from_rain
    AuditCheck.GRADING_STANDARD_USED -> R.string.audit_check_grading_standard_used
    AuditCheck.NO_MIXED_GRADES -> R.string.audit_check_no_mixed_grades
    AuditCheck.CLEAN_HANDLING_AREA -> R.string.audit_check_clean_handling_area
    AuditCheck.CLEAN_PACKAGING -> R.string.audit_check_clean_packaging
    AuditCheck.LOTS_LABELLED -> R.string.audit_check_lots_labelled
    AuditCheck.WEIGHTS_VERIFIED -> R.string.audit_check_weights_verified
    AuditCheck.STORAGE_OFF_GROUND -> R.string.audit_check_storage_off_ground
    AuditCheck.STORAGE_DRY_VENTILATED -> R.string.audit_check_storage_dry_ventilated
    AuditCheck.PEST_CONTROL -> R.string.audit_check_pest_control
    AuditCheck.TRANSPORT_COVERED -> R.string.audit_check_transport_covered
    AuditCheck.TRANSPORT_DOCUMENTS -> R.string.audit_check_transport_documents
    AuditCheck.NO_MIXED_LOADS -> R.string.audit_check_no_mixed_loads
}

@StringRes
fun TradeActivity.labelRes(): Int = when (this) {
    TradeActivity.TRADE -> R.string.activity_trade
    TradeActivity.PROCESS -> R.string.activity_process
    TradeActivity.EXPORT -> R.string.activity_export
}

@StringRes
fun PermissionReason.labelRes(): Int = when (this) {
    PermissionReason.NOT_FOUND -> R.string.permission_not_found
    PermissionReason.REVOKED -> R.string.permission_revoked
    PermissionReason.SUSPENDED -> R.string.permission_suspended
    PermissionReason.NOT_YET_VALID -> R.string.permission_not_yet_valid
    PermissionReason.EXPIRED -> R.string.permission_expired
    PermissionReason.WRONG_TYPE -> R.string.permission_wrong_type
    PermissionReason.COMMODITY_NOT_COVERED -> R.string.permission_commodity_not_covered
}
