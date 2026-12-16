@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.enforcement

import android.os.Parcelable
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.SavedStateHandleSaveableApi
import androidx.lifecycle.viewmodel.compose.saveable
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.ComplianceCase
import pg.spiceboard.field.data.model.SiteAudit
import pg.spiceboard.field.data.repo.EnforcementRepository
import pg.spiceboard.field.data.repo.RecordStamper
import pg.spiceboard.field.data.repo.ReferenceRepository
import pg.spiceboard.field.domain.AuditCheck
import pg.spiceboard.field.domain.AuditOutcome
import pg.spiceboard.field.domain.AuditRules
import pg.spiceboard.field.domain.AuditStage
import pg.spiceboard.field.domain.CaseType
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.GpsFix
import pg.spiceboard.field.domain.Permission
import pg.spiceboard.field.domain.ReferenceData
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.domain.Validators
import pg.spiceboard.field.domain.validate
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.components.CheckRow
import pg.spiceboard.field.ui.components.ChoiceChips
import pg.spiceboard.field.ui.components.DateField
import pg.spiceboard.field.ui.components.FormScaffold
import pg.spiceboard.field.ui.components.GpsPointField
import pg.spiceboard.field.ui.components.MultiChoiceChips
import pg.spiceboard.field.ui.components.PhotoField
import pg.spiceboard.field.ui.components.PickerField
import pg.spiceboard.field.ui.components.SectionTitle
import pg.spiceboard.field.ui.components.TextInput
import pg.spiceboard.field.ui.labelRes

private const val DAY_MS = 24L * 60 * 60 * 1000

@Parcelize
data class SiteAuditForm(
    val date: Long = System.currentTimeMillis(),
    val businessName: String = "",
    val licenceNo: String = "",
    val stage: AuditStage? = null,
    val commodity: Commodity? = null,
    val failed: Set<AuditCheck> = emptySet(),
    val outcome: AuditOutcome? = null,
    val findings: String = "",
    val correctiveAction: String = "",
    val followUp: Boolean = false,
    val followUpDate: Long = System.currentTimeMillis() + 14 * DAY_MS,
    val lotCodes: String = "",
    val photos: List<String> = emptyList(),
    val locationName: String = "",
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracyM: Float? = null,
    val gpsTime: Long? = null,
) : Parcelable {
    val gps: GpsFix? get() = if (lat != null && lng != null) GpsFix(lat, lng, accuracyM ?: 0f, gpsTime ?: 0L) else null

    /** Lot codes typed one per line or separated by commas or spaces. */
    val lotCodeList: List<String> get() = lotCodes.split(',', '\n', ' ').map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct()
}

/**
 * A Spice Inspector's audit of a business at one stage of the chain (production and drying,
 * handling and grading, packing, storage, transport). A non-compliant audit opens a compliance
 * case in the same transaction, so it reaches the Board's enforcement queue on the next sync.
 */
@OptIn(SavedStateHandleSaveableApi::class)
class SiteAuditViewModel(
    handle: SavedStateHandle,
    private val enforcement: EnforcementRepository,
    private val stamper: RecordStamper,
    referenceRepo: ReferenceRepository,
) : ViewModel() {
    var reference by mutableStateOf(ReferenceData.DEFAULT)
        private set
    var form by handle.saveable { mutableStateOf(SiteAuditForm()) }
        private set
    var errors by mutableStateOf<Map<String, ValidationError>>(emptyMap())
        private set
    var saving by mutableStateOf(false)
        private set
    var saved by mutableStateOf<AuditOutcome?>(null)
        private set
    /** The licence's standing for what the business does at this stage; null until a number is typed. */
    var licence by mutableStateOf<Permission?>(null)
        private set
    private var attempted = false

    val suggested: AuditOutcome get() = AuditRules.suggest(form.failed, licence)

    init {
        viewModelScope.launch { referenceRepo.data.collect { reference = it; refreshLicence() } }
    }

    fun update(change: SiteAuditForm.() -> SiteAuditForm) {
        val before = form
        var next = form.change()
        // Items that belong to another stage cannot have failed at this one.
        if (next.stage != before.stage && next.stage != null) {
            val allowed = AuditCheck.forStage(next.stage!!).toSet()
            next = next.copy(failed = next.failed.intersect(allowed))
        }
        form = next
        if (next.licenceNo != before.licenceNo || next.stage != before.stage || next.commodity != before.commodity) {
            refreshLicence()
        }
        if (attempted) errors = validateForm()
    }

    private fun refreshLicence() {
        val f = form
        val stage = f.stage
        viewModelScope.launch {
            licence = if (f.licenceNo.isBlank() || stage == null) null
            else enforcement.permission(f.licenceNo, AuditRules.activityFor(stage), f.commodity, reference.effectiveLicenceTypes)
            if (attempted) errors = validateForm()
        }
    }

    private fun validateForm(): Map<String, ValidationError> {
        val f = form
        return validate {
            check("date", Validators.notInFuture(f.date, System.currentTimeMillis()))
            check("businessName", Validators.required(f.businessName))
            check("stage", Validators.requiredChoice(f.stage))
            check("outcome", Validators.requiredChoice(f.outcome))
            val outcome = f.outcome
            if (outcome != null && AuditRules.findingsRequired(outcome, suggested) && f.findings.isBlank()) {
                check("findings", if (outcome.ordinal < suggested.ordinal) ValidationError.OVERRIDE_REASON_REQUIRED else ValidationError.REQUIRED)
            }
        }
    }

    fun save() {
        attempted = true
        errors = validateForm()
        if (errors.isNotEmpty() || saving) return
        saving = true
        viewModelScope.launch {
            val f = form
            val outcome = f.outcome!!
            val licenceNo = f.licenceNo.trim().ifEmpty { null }
            val findings = f.findings.trim().ifEmpty { null }
            val case = if (AuditRules.opensCase(outcome)) {
                ComplianceCase(
                    id = stamper.newId(),
                    caseDate = f.date,
                    caseType = CaseType.AUDIT_NON_COMPLIANCE,
                    businessName = f.businessName.trim(),
                    licenceNo = licenceNo,
                    peopleInvolved = null,
                    commodity = f.commodity,
                    quantityKg = null,
                    description = findings ?: f.failed.joinToString(", ") { it.name },
                    actionTaken = f.correctiveAction.trim().ifEmpty { null },
                    photos = f.photos,
                    locationName = f.locationName.trim().ifEmpty { null },
                    latitude = f.lat,
                    longitude = f.lng,
                    gpsAccuracyM = f.accuracyM,
                    meta = stamper.newMeta(),
                )
            } else null
            enforcement.saveAudit(
                SiteAudit(
                    id = stamper.newId(),
                    auditDate = f.date,
                    businessName = f.businessName.trim(),
                    licenceNo = licenceNo,
                    stage = f.stage!!,
                    commodity = f.commodity,
                    failedChecks = f.failed.sortedBy { it.ordinal }.map { it.name },
                    outcome = outcome,
                    findings = findings,
                    correctiveAction = f.correctiveAction.trim().ifEmpty { null },
                    followUpDate = if (f.followUp) f.followUpDate else null,
                    lotCodes = f.lotCodeList,
                    caseId = case?.id,
                    photos = f.photos,
                    locationName = f.locationName.trim().ifEmpty { null },
                    latitude = f.lat,
                    longitude = f.lng,
                    gpsAccuracyM = f.accuracyM,
                    meta = stamper.newMeta(),
                ),
                case,
            )
            saving = false
            saved = outcome
        }
    }
}

@Composable
fun SiteAuditFormScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    val vm = appViewModel { c, h -> SiteAuditViewModel(h, c.enforcement, c.stamper, c.reference) }
    val context = LocalContext.current
    LaunchedEffect(vm.saved) {
        val outcome = vm.saved ?: return@LaunchedEffect
        val message = if (AuditRules.opensCase(outcome)) R.string.audit_saved_with_case else R.string.saved_on_phone
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        onSaved()
    }
    val f = vm.form
    val e = vm.errors
    val suggested = vm.suggested

    FormScaffold(stringResource(R.string.audit_title), onBack, vm.saving, vm::save) {
        DateField(stringResource(R.string.date), f.date, { d -> vm.update { copy(date = d) } }, error = e["date"])
        TextInput(
            stringResource(R.string.audit_business), f.businessName, { v -> vm.update { copy(businessName = v) } },
            error = e["businessName"], required = true, capitalization = KeyboardCapitalization.Words,
        )
        TextInput(
            stringResource(R.string.audit_licence_no), f.licenceNo, { v -> vm.update { copy(licenceNo = v) } },
            capitalization = KeyboardCapitalization.Characters,
        )
        vm.licence?.let { PermissionLine(f.stage?.let(AuditRules::activityFor), it) }
        ChoiceChips(
            stringResource(R.string.audit_stage), AuditStage.entries, f.stage, { s -> vm.update { copy(stage = s) } },
            optionLabel = { stringResource(it.labelRes()) }, error = e["stage"], required = true,
        )
        PickerField(
            stringResource(R.string.commodity), vm.reference.selectableCommodities(f.commodity), f.commodity,
            { c -> vm.update { copy(commodity = c) } }, optionLabel = { stringResource(it.labelRes()) },
        )

        val stage = f.stage
        if (stage != null) {
            SectionTitle(stringResource(R.string.audit_section_checklist))
            MultiChoiceChips(
                stringResource(R.string.audit_failed_checks), AuditCheck.forStage(stage), f.failed,
                { c -> vm.update { copy(failed = if (c in failed) failed - c else failed + c) } },
                optionLabel = { (if (it.critical) "! " else "") + stringResource(it.labelRes()) },
            )
            Text(stringResource(R.string.audit_checklist_hint), style = MaterialTheme.typography.bodyMedium)
        }

        SectionTitle(stringResource(R.string.audit_section_outcome))
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (suggested == AuditOutcome.NON_COMPLIANT) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.primaryContainer,
            ),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.audit_suggested, stringResource(suggested.labelRes())),
                    style = MaterialTheme.typography.titleLarge,
                )
                if (AuditRules.opensCase(suggested)) {
                    Text(stringResource(R.string.audit_opens_case_hint), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        ChoiceChips(
            stringResource(R.string.audit_outcome), AuditOutcome.entries, f.outcome, { o -> vm.update { copy(outcome = o) } },
            optionLabel = { stringResource(it.labelRes()) }, error = e["outcome"], required = true,
        )
        TextInput(
            stringResource(R.string.audit_findings), f.findings, { v -> vm.update { copy(findings = v) } },
            error = e["findings"], singleLine = false, minLines = 2,
            required = f.outcome?.let { AuditRules.findingsRequired(it, suggested) } == true,
        )
        TextInput(
            stringResource(R.string.audit_corrective_action), f.correctiveAction,
            { v -> vm.update { copy(correctiveAction = v) } }, singleLine = false, minLines = 2,
        )
        CheckRow(stringResource(R.string.audit_follow_up), f.followUp, { b -> vm.update { copy(followUp = b) } })
        if (f.followUp) {
            DateField(stringResource(R.string.audit_follow_up_date), f.followUpDate, { d -> vm.update { copy(followUpDate = d) } })
        }
        TextInput(
            stringResource(R.string.audit_lot_codes), f.lotCodes, { v -> vm.update { copy(lotCodes = v) } },
            singleLine = false, capitalization = KeyboardCapitalization.Characters,
        )
        PhotoField(
            stringResource(R.string.photos), f.photos,
            onAdd = { name -> vm.update { copy(photos = photos + name) } },
            onRemove = { name -> vm.update { copy(photos = photos - name) } },
        )
        TextInput(
            stringResource(R.string.case_location_name), f.locationName, { v -> vm.update { copy(locationName = v) } },
            capitalization = KeyboardCapitalization.Words,
        )
        GpsPointField(
            label = stringResource(R.string.gps_location),
            captured = f.gps,
            onCapture = { fix -> vm.update { copy(lat = fix.lat, lng = fix.lng, accuracyM = fix.accuracyM, gpsTime = fix.timeMillis) } },
            onClear = { vm.update { copy(lat = null, lng = null, accuracyM = null, gpsTime = null) } },
        )
    }
}
