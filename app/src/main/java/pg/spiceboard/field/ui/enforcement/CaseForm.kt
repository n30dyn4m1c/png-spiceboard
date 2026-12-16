@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.enforcement

import android.os.Parcelable
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.SavedStateHandleSaveableApi
import androidx.lifecycle.viewmodel.compose.saveable
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.ComplianceCase
import pg.spiceboard.field.data.repo.EnforcementRepository
import pg.spiceboard.field.data.repo.RecordStamper
import pg.spiceboard.field.domain.CaseType
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.GpsFix
import pg.spiceboard.field.domain.Limits
import pg.spiceboard.field.domain.TradeActivity
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.domain.Validators
import pg.spiceboard.field.domain.validate
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.components.DateField
import pg.spiceboard.field.ui.components.FormScaffold
import pg.spiceboard.field.ui.components.GpsPointField
import pg.spiceboard.field.ui.components.PhotoField
import pg.spiceboard.field.ui.components.PickerField
import pg.spiceboard.field.ui.components.TextInput
import pg.spiceboard.field.ui.labelRes
import pg.spiceboard.field.ui.rememberReference

/** Case types an officer reports by hand; AUDIT_NON_COMPLIANCE comes from a site audit. */
private val REPORTABLE = CaseType.entries - CaseType.AUDIT_NON_COMPLIANCE

@Parcelize
data class CaseForm(
    val date: Long = System.currentTimeMillis(),
    val type: CaseType? = null,
    val businessName: String = "",
    val licenceNo: String = "",
    val people: String = "",
    val commodity: Commodity? = null,
    val quantityKg: String = "",
    val description: String = "",
    val actionTaken: String = "",
    val photos: List<String> = emptyList(),
    val locationName: String = "",
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracyM: Float? = null,
    val gpsTime: Long? = null,
) : Parcelable {
    val gps: GpsFix? get() = if (lat != null && lng != null) GpsFix(lat, lng, accuracyM ?: 0f, gpsTime ?: 0L) else null
}

/** An incident report (unlicensed trading, tampered product, border trade, ...) for the Board to review. */
@OptIn(SavedStateHandleSaveableApi::class)
class CaseFormViewModel(
    handle: SavedStateHandle,
    private val enforcement: EnforcementRepository,
    private val stamper: RecordStamper,
) : ViewModel() {
    var form by handle.saveable { mutableStateOf(CaseForm()) }
        private set
    var errors by mutableStateOf<Map<String, ValidationError>>(emptyMap())
        private set
    var saving by mutableStateOf(false)
        private set
    var saved by mutableStateOf(false)
        private set
    private var attempted = false

    fun update(change: CaseForm.() -> CaseForm) {
        form = form.change()
        if (attempted) errors = validateForm()
    }

    private fun validateForm(): Map<String, ValidationError> {
        val f = form
        return validate {
            check("date", Validators.notInFuture(f.date, System.currentTimeMillis()))
            check("type", Validators.requiredChoice(f.type))
            check("quantityKg", Validators.decimal(f.quantityKg, Limits.QUANTITY_KG_MIN, Limits.QUANTITY_KG_MAX, required = false))
            check("description", Validators.required(f.description))
        }
    }

    fun save() {
        attempted = true
        errors = validateForm()
        if (errors.isNotEmpty() || saving) return
        saving = true
        viewModelScope.launch {
            val f = form
            enforcement.saveCase(
                ComplianceCase(
                    id = stamper.newId(),
                    caseDate = f.date,
                    caseType = f.type!!,
                    businessName = f.businessName.trim().ifEmpty { null },
                    licenceNo = f.licenceNo.trim().ifEmpty { null },
                    peopleInvolved = f.people.trim().ifEmpty { null },
                    commodity = f.commodity,
                    quantityKg = Validators.parseDecimal(f.quantityKg),
                    description = f.description.trim(),
                    actionTaken = f.actionTaken.trim().ifEmpty { null },
                    photos = f.photos,
                    locationName = f.locationName.trim().ifEmpty { null },
                    latitude = f.lat,
                    longitude = f.lng,
                    gpsAccuracyM = f.accuracyM,
                    meta = stamper.newMeta(),
                ),
            )
            saving = false
            saved = true
        }
    }
}

@Composable
fun CaseFormScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    val vm = appViewModel { c, h -> CaseFormViewModel(h, c.enforcement, c.stamper) }
    val context = LocalContext.current
    LaunchedEffect(vm.saved) {
        if (vm.saved) {
            Toast.makeText(context, R.string.saved_on_phone, Toast.LENGTH_SHORT).show()
            onSaved()
        }
    }
    val f = vm.form
    val e = vm.errors
    val reference = rememberReference()

    FormScaffold(stringResource(R.string.case_title), onBack, vm.saving, vm::save) {
        DateField(stringResource(R.string.date), f.date, { d -> vm.update { copy(date = d) } }, error = e["date"])
        PickerField(
            stringResource(R.string.case_type), REPORTABLE, f.type, { t -> vm.update { copy(type = t) } },
            optionLabel = { stringResource(it.labelRes()) }, error = e["type"], required = true,
        )
        TextInput(
            stringResource(R.string.case_business), f.businessName, { v -> vm.update { copy(businessName = v) } },
            capitalization = KeyboardCapitalization.Words,
        )
        TextInput(
            stringResource(R.string.audit_licence_no), f.licenceNo, { v -> vm.update { copy(licenceNo = v) } },
            capitalization = KeyboardCapitalization.Characters,
        )
        LicenceWarning(f.licenceNo, TradeActivity.TRADE, f.commodity)
        TextInput(
            stringResource(R.string.case_people), f.people, { v -> vm.update { copy(people = v) } },
            capitalization = KeyboardCapitalization.Words,
        )
        PickerField(
            stringResource(R.string.commodity), reference.selectableCommodities(f.commodity), f.commodity,
            { c -> vm.update { copy(commodity = c) } }, optionLabel = { stringResource(it.labelRes()) },
        )
        TextInput(
            stringResource(R.string.case_quantity), f.quantityKg, { v -> vm.update { copy(quantityKg = v) } },
            error = e["quantityKg"], keyboardType = KeyboardType.Decimal, suffix = "kg",
        )
        TextInput(
            stringResource(R.string.case_description), f.description, { v -> vm.update { copy(description = v) } },
            error = e["description"], required = true, singleLine = false, minLines = 3,
        )
        TextInput(
            stringResource(R.string.case_action_taken), f.actionTaken, { v -> vm.update { copy(actionTaken = v) } },
            singleLine = false, minLines = 2,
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
