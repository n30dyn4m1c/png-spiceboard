@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.inspection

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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.SavedStateHandleSaveableApi
import androidx.lifecycle.viewmodel.compose.saveable
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.InspectionLot
import pg.spiceboard.field.data.repo.FarmerRepository
import pg.spiceboard.field.data.repo.RecordStamper
import pg.spiceboard.field.data.repo.ReferenceRepository
import pg.spiceboard.field.data.repo.TradeRepository
import pg.spiceboard.field.domain.BeanColour
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.GpsFix
import pg.spiceboard.field.domain.Limits
import pg.spiceboard.field.domain.LotCodes
import pg.spiceboard.field.domain.ProductForm
import pg.spiceboard.field.domain.QualityGrade
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.domain.Validators
import pg.spiceboard.field.domain.GradingScheme
import pg.spiceboard.field.domain.LevyEstimate
import pg.spiceboard.field.domain.LotMeasurements
import pg.spiceboard.field.domain.ReferenceData
import pg.spiceboard.field.domain.validate
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.components.CheckRow
import pg.spiceboard.field.ui.finance.LevyEstimateCard
import pg.spiceboard.field.ui.components.ChoiceChips
import pg.spiceboard.field.ui.components.DateField
import pg.spiceboard.field.ui.components.FarmerPickerField
import pg.spiceboard.field.ui.components.FormScaffold
import pg.spiceboard.field.ui.components.GpsPointField
import pg.spiceboard.field.ui.components.PhotoField
import pg.spiceboard.field.ui.components.PickerField
import pg.spiceboard.field.ui.components.SectionTitle
import pg.spiceboard.field.ui.components.TextInput
import pg.spiceboard.field.ui.labelRes

@Parcelize
data class InspectionForm(
    /** Fixed when the form opens so the code can be written on the bag before saving. */
    val id: String = "",
    val lotCode: String = "",
    val date: Long = System.currentTimeMillis(),
    val farmerId: String? = null,
    val farmerName: String? = null,
    val sellerName: String = "",
    val commodity: Commodity = Commodity.VANILLA,
    val form: ProductForm = ProductForm.CURED,
    val weightKg: String = "",
    val lengthCm: String = "",
    val colour: BeanColour? = null,
    val moisturePct: String = "",
    val splitPct: String = "",
    val foreignMatterPct: String = "",
    val defectsPct: String = "",
    val mould: Boolean = false,
    val grade: QualityGrade? = null,
    val photos: List<String> = emptyList(),
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracyM: Float? = null,
    val gpsTime: Long? = null,
    val notes: String = "",
) : Parcelable {
    val gps: GpsFix? get() = if (lat != null && lng != null) GpsFix(lat, lng, accuracyM ?: 0f, gpsTime ?: 0L) else null

    val measurements: LotMeasurements
        get() = LotMeasurements(
            lengthCm = Validators.parseDecimal(lengthCm),
            moisturePct = Validators.parseDecimal(moisturePct),
            colour = colour,
            splitPct = Validators.parseDecimal(splitPct),
            foreignMatterPct = Validators.parseDecimal(foreignMatterPct),
            defectsPct = Validators.parseDecimal(defectsPct),
            mouldPresent = mould,
        )
}

@OptIn(SavedStateHandleSaveableApi::class)
class InspectionFormViewModel(
    handle: SavedStateHandle,
    private val farmers: FarmerRepository,
    private val trade: TradeRepository,
    private val stamper: RecordStamper,
    referenceRepo: ReferenceRepository,
) : ViewModel() {
    /** Commodities and grade limits from the Board; defaults until the first sync. */
    var reference by mutableStateOf(ReferenceData.DEFAULT)
        private set
    var form by handle.saveable { mutableStateOf(InspectionForm()) }
        private set
    var errors by mutableStateOf<Map<String, ValidationError>>(emptyMap())
        private set
    var saving by mutableStateOf(false)
        private set
    var saved by mutableStateOf(false)
        private set
    private var attempted = false

    /** Vanilla beans or generic dried-spice grading, as the Board configured this commodity. */
    val scheme: GradingScheme get() = reference.gradingFor(form.commodity)

    /** The grade the app suggests (never imposes) from the measurements taken so far. */
    val suggestedGrade: QualityGrade? get() = reference.suggestGrade(form.commodity, form.measurements)

    /** Export and stabilization levy the lot would attract at today's Board rates; null until weighed. */
    val levyEstimate: LevyEstimate?
        get() = Validators.parseDecimal(form.weightKg)?.takeIf { it > 0 }?.let { kg ->
            val day = java.time.Instant.ofEpochMilli(form.date).atZone(java.time.ZoneId.of("Pacific/Port_Moresby")).toLocalDate()
            reference.estimateLevy(form.commodity, form.grade ?: suggestedGrade, kg, day)
        }

    init {
        viewModelScope.launch {
            referenceRepo.data.collect { reference = it; if (attempted) errors = validateForm() }
        }
        if (form.id.isEmpty()) {
            val id = stamper.newId()
            form = form.copy(id = id, lotCode = LotCodes.generate(form.commodity, form.date, id))
        }
        val preset: String? = handle["farmerId"]
        if (preset != null && form.farmerId == null) viewModelScope.launch {
            farmers.get(preset)?.let { f -> update { copy(farmerId = f.id, farmerName = f.fullName) } }
        }
    }

    fun update(change: InspectionForm.() -> InspectionForm) {
        val before = form
        var next = form.change()
        // Keep the lot code's commodity prefix and date in step with the form.
        if (next.commodity != before.commodity || next.date != before.date) {
            next = next.copy(lotCode = LotCodes.generate(next.commodity, next.date, next.id))
        }
        form = next
        if (attempted) errors = validateForm()
    }

    private fun validateForm(): Map<String, ValidationError> {
        val f = form
        val vanilla = scheme == GradingScheme.VANILLA
        return validate {
            check("date", Validators.notInFuture(f.date, System.currentTimeMillis()))
            check("weightKg", Validators.decimal(f.weightKg, Limits.QUANTITY_KG_MIN, Limits.QUANTITY_KG_MAX, required = false))
            check("lengthCm", Validators.decimal(f.lengthCm, Limits.BEAN_LENGTH_CM_MIN, Limits.BEAN_LENGTH_CM_MAX, required = vanilla))
            check("moisturePct", Validators.decimal(f.moisturePct, Limits.MOISTURE_PCT_MIN, Limits.MOISTURE_PCT_MAX))
            check("splitPct", Validators.decimal(f.splitPct, 0.0, Limits.SPLIT_PCT_MAX, required = false))
            if (vanilla) check("colour", Validators.requiredChoice(f.colour))
            if (!vanilla) {
                check("foreignMatterPct", Validators.decimal(f.foreignMatterPct, 0.0, Limits.FOREIGN_MATTER_PCT_MAX, required = false))
                check("defectsPct", Validators.decimal(f.defectsPct, 0.0, Limits.DEFECTS_PCT_MAX, required = false))
            }
            check("grade", Validators.requiredChoice(f.grade))
            // Overriding the suggestion is allowed, but the reason must be written down for audit.
            val suggested = suggestedGrade
            if (suggested != null && f.grade != null && f.grade != suggested && f.notes.isBlank()) {
                check("notes", ValidationError.OVERRIDE_REASON_REQUIRED)
            }
        }
    }

    fun save() {
        attempted = true
        errors = validateForm()
        if (errors.isNotEmpty() || saving) return
        saving = true
        val vanillaScheme = scheme == GradingScheme.VANILLA
        viewModelScope.launch {
            var f = form
            // Practically impossible, but the column is UNIQUE, so re-roll rather than crash.
            while (trade.lotCodeTaken(f.lotCode)) {
                val id = stamper.newId()
                f = f.copy(id = id, lotCode = LotCodes.generate(f.commodity, f.date, id))
            }
            form = f
            trade.saveInspection(
                InspectionLot(
                    id = f.id,
                    lotCode = f.lotCode,
                    farmerId = f.farmerId,
                    purchaseId = null,
                    sellerName = f.farmerName ?: f.sellerName.trim().ifEmpty { null },
                    inspectionDate = f.date,
                    commodity = f.commodity,
                    form = f.form,
                    weightKg = Validators.parseDecimal(f.weightKg),
                    beanLengthCm = if (vanillaScheme) Validators.parseDecimal(f.lengthCm) else null,
                    colour = if (vanillaScheme) f.colour else null,
                    moisturePct = Validators.parseDecimal(f.moisturePct),
                    splitPct = if (vanillaScheme) Validators.parseDecimal(f.splitPct) else null,
                    mouldPresent = f.mould,
                    suggestedGrade = suggestedGrade,
                    grade = f.grade!!,
                    photos = f.photos,
                    latitude = f.lat,
                    longitude = f.lng,
                    gpsAccuracyM = f.accuracyM,
                    notes = f.notes.trim().ifEmpty { null },
                    meta = stamper.newMeta(),
                    foreignMatterPct = if (vanillaScheme) null else Validators.parseDecimal(f.foreignMatterPct),
                    defectsPct = if (vanillaScheme) null else Validators.parseDecimal(f.defectsPct),
                ),
            )
            saving = false
            saved = true
        }
    }
}

@Composable
fun InspectionFormScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    val vm = appViewModel { c, h -> InspectionFormViewModel(h, c.farmers, c.trade, c.stamper, c.reference) }
    val context = LocalContext.current
    LaunchedEffect(vm.saved) {
        if (vm.saved) {
            Toast.makeText(context, R.string.saved_on_phone, Toast.LENGTH_SHORT).show()
            onSaved()
        }
    }
    val f = vm.form
    val e = vm.errors
    val suggested = vm.suggestedGrade
    val vanilla = vm.scheme == GradingScheme.VANILLA

    FormScaffold(stringResource(R.string.inspection_title), onBack, vm.saving, vm::save) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(stringResource(R.string.inspection_lot_code), style = MaterialTheme.typography.bodyMedium)
                Text(f.lotCode, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace)
                Text(stringResource(R.string.inspection_lot_code_hint), style = MaterialTheme.typography.bodyMedium)
            }
        }
        DateField(stringResource(R.string.date), f.date, { d -> vm.update { copy(date = d) } }, error = e["date"])
        FarmerPickerField(
            stringResource(R.string.inspection_farmer_optional), f.farmerName,
            { farmer -> vm.update { copy(farmerId = farmer.id, farmerName = farmer.fullName) } },
        )
        if (f.farmerId == null) {
            TextInput(
                stringResource(R.string.inspection_seller_name), f.sellerName, { v -> vm.update { copy(sellerName = v) } },
                capitalization = KeyboardCapitalization.Words,
            )
        }
        PickerField(
            stringResource(R.string.commodity), vm.reference.selectableCommodities(f.commodity), f.commodity, { c -> vm.update { copy(commodity = c) } },
            optionLabel = { stringResource(it.labelRes()) }, required = true,
        )
        ChoiceChips(
            stringResource(R.string.product_form), ProductForm.entries, f.form, { p -> vm.update { copy(form = p) } },
            optionLabel = { stringResource(it.labelRes()) }, required = true,
        )

        SectionTitle(stringResource(R.string.inspection_section_measure))
        TextInput(
            stringResource(R.string.inspection_weight), f.weightKg, { v -> vm.update { copy(weightKg = v) } },
            error = e["weightKg"], keyboardType = KeyboardType.Decimal, suffix = "kg",
        )
        if (vanilla) {
            TextInput(
                stringResource(R.string.inspection_length), f.lengthCm, { v -> vm.update { copy(lengthCm = v) } },
                error = e["lengthCm"], required = true, keyboardType = KeyboardType.Decimal, suffix = "cm",
            )
        }
        TextInput(
            stringResource(R.string.inspection_moisture), f.moisturePct, { v -> vm.update { copy(moisturePct = v) } },
            error = e["moisturePct"], required = true, keyboardType = KeyboardType.Decimal, suffix = "%",
        )
        if (!vanilla) {
            TextInput(
                stringResource(R.string.inspection_foreign_matter), f.foreignMatterPct,
                { v -> vm.update { copy(foreignMatterPct = v) } },
                error = e["foreignMatterPct"], keyboardType = KeyboardType.Decimal, suffix = "%",
            )
            TextInput(
                stringResource(R.string.inspection_defects), f.defectsPct, { v -> vm.update { copy(defectsPct = v) } },
                error = e["defectsPct"], keyboardType = KeyboardType.Decimal, suffix = "%",
            )
        }
        if (vanilla) {
            ChoiceChips(
                stringResource(R.string.inspection_colour), BeanColour.entries, f.colour, { c -> vm.update { copy(colour = c) } },
                optionLabel = { stringResource(it.labelRes()) }, error = e["colour"], required = true,
            )
            TextInput(
                stringResource(R.string.inspection_splits), f.splitPct, { v -> vm.update { copy(splitPct = v) } },
                error = e["splitPct"], keyboardType = KeyboardType.Decimal, suffix = "%",
            )
        }
        CheckRow(stringResource(R.string.inspection_mould), f.mould, { m -> vm.update { copy(mould = m) } })

        SectionTitle(stringResource(R.string.inspection_section_grade))
        if (suggested != null) {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.inspection_suggested, stringResource(suggested.labelRes())),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(stringResource(R.string.inspection_suggested_hint), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        ChoiceChips(
            stringResource(R.string.inspection_final_grade), QualityGrade.entries, f.grade, { g -> vm.update { copy(grade = g) } },
            optionLabel = { stringResource(it.labelRes()) }, error = e["grade"], required = true,
        )
        vm.levyEstimate?.let { LevyEstimateCard(it) }
        PhotoField(
            stringResource(R.string.photos), f.photos,
            onAdd = { name -> vm.update { copy(photos = photos + name) } },
            onRemove = { name -> vm.update { copy(photos = photos - name) } },
        )
        GpsPointField(
            label = stringResource(R.string.gps_location),
            captured = f.gps,
            onCapture = { fix -> vm.update { copy(lat = fix.lat, lng = fix.lng, accuracyM = fix.accuracyM, gpsTime = fix.timeMillis) } },
            onClear = { vm.update { copy(lat = null, lng = null, accuracyM = null, gpsTime = null) } },
        )
        TextInput(
            stringResource(R.string.notes), f.notes, { v -> vm.update { copy(notes = v) } },
            error = e["notes"], singleLine = false, minLines = 2,
        )
    }
}
