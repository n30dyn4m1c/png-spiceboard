@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.plot

import android.os.Parcelable
import android.widget.Toast
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.SavedStateHandleSaveableApi
import androidx.lifecycle.viewmodel.compose.saveable
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.Plot
import pg.spiceboard.field.data.repo.FarmerRepository
import pg.spiceboard.field.data.repo.RecordStamper
import pg.spiceboard.field.domain.AreaSource
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.GeoPoint
import pg.spiceboard.field.domain.GpsFix
import pg.spiceboard.field.domain.Limits
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.domain.Validators
import pg.spiceboard.field.domain.validate
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.rememberReference
import pg.spiceboard.field.ui.components.BoundaryWalkField
import pg.spiceboard.field.ui.components.CheckRow
import pg.spiceboard.field.ui.components.ChoiceChips
import pg.spiceboard.field.ui.components.FormScaffold
import pg.spiceboard.field.ui.components.GpsPointField
import pg.spiceboard.field.ui.components.PickerField
import pg.spiceboard.field.ui.components.TextInput
import pg.spiceboard.field.ui.currentYear
import pg.spiceboard.field.ui.labelRes
import java.util.Locale

@Parcelize
data class PlotForm(
    val name: String = "",
    val commodity: Commodity = Commodity.VANILLA,
    val variety: String = "",
    val areaHa: String = "",
    val areaFromBoundary: Boolean = false,
    val vineCount: String = "",
    val plantingYear: String = "",
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracyM: Float? = null,
    val gpsTime: Long? = null,
    /** GeoPoint.encode() text; GeoPoint itself is not Parcelable (pure domain class). */
    val boundary: String = "",
    val noGpsAvailable: Boolean = false,
    val notes: String = "",
) : Parcelable {
    val pin: GpsFix?
        get() = if (lat != null && lng != null) GpsFix(lat, lng, accuracyM ?: 0f, gpsTime ?: 0L) else null
    val boundaryPoints: List<GeoPoint> get() = GeoPoint.decode(boundary)
}

@OptIn(SavedStateHandleSaveableApi::class)
class PlotFormViewModel(
    handle: SavedStateHandle,
    private val repo: FarmerRepository,
    private val stamper: RecordStamper,
) : ViewModel() {
    private val farmerId: String = checkNotNull(handle["farmerId"])
    var form by handle.saveable { mutableStateOf(PlotForm()) }
        private set
    var errors by mutableStateOf<Map<String, ValidationError>>(emptyMap())
        private set
    var saving by mutableStateOf(false)
        private set
    var saved by mutableStateOf(false)
        private set
    private var attempted = false

    init {
        // Suggest "Plot 1", "Plot 2"... so the officer rarely has to type a name.
        if (form.name.isEmpty()) viewModelScope.launch {
            val n = repo.plotCount(farmerId) + 1
            if (form.name.isEmpty()) form = form.copy(name = "Plot $n")
        }
    }

    fun update(change: PlotForm.() -> PlotForm) {
        form = form.change()
        if (attempted) errors = validateForm()
    }

    fun addCorner(p: GeoPoint) = update { copy(boundary = GeoPoint.encode(boundaryPoints + p)) }
    fun undoCorner() = update { copy(boundary = GeoPoint.encode(boundaryPoints.dropLast(1))) }
    fun clearBoundary() = update { copy(boundary = "", areaFromBoundary = false) }
    fun useBoundaryArea(ha: Double) = update {
        copy(areaHa = String.format(Locale.ROOT, "%.3f", ha), areaFromBoundary = true)
    }

    private fun validateForm(): Map<String, ValidationError> {
        val f = form
        return validate {
            check("name", Validators.required(f.name))
            check("areaHa", Validators.decimal(f.areaHa, Limits.PLOT_AREA_HA_MIN, Limits.PLOT_AREA_HA_MAX, required = false))
            check("vineCount", Validators.integer(f.vineCount, 1, Limits.VINE_COUNT_MAX, required = false))
            check("plantingYear", Validators.year(f.plantingYear, Limits.PLANTING_YEAR_MIN, currentYear()))
            // A pin is required unless the officer explicitly records that no fix was possible.
            check("gps", if (f.pin == null && !f.noGpsAvailable) ValidationError.GPS_REQUIRED else null)
            val corners = f.boundaryPoints.size
            check("boundary", if (corners in 1 until Limits.BOUNDARY_MIN_POINTS) ValidationError.TOO_FEW_POINTS else null)
        }
    }

    fun save() {
        attempted = true
        errors = validateForm()
        if (errors.isNotEmpty() || saving) return
        saving = true
        viewModelScope.launch {
            val f = form
            val area = Validators.parseDecimal(f.areaHa)
            repo.savePlot(
                Plot(
                    id = stamper.newId(),
                    farmerId = farmerId,
                    name = f.name.trim(),
                    commodity = f.commodity,
                    variety = f.variety.trim().ifEmpty { null },
                    areaHa = area,
                    areaSource = area?.let { if (f.areaFromBoundary) AreaSource.GPS_BOUNDARY else AreaSource.ESTIMATED },
                    vineCount = Validators.parseInt(f.vineCount),
                    plantingYear = Validators.parseInt(f.plantingYear),
                    latitude = f.lat,
                    longitude = f.lng,
                    gpsAccuracyM = f.accuracyM,
                    boundary = f.boundaryPoints,
                    notes = f.notes.trim().ifEmpty { null },
                    meta = stamper.newMeta(),
                ),
            )
            saving = false
            saved = true
        }
    }
}

private val VANILLA_VARIETIES = listOf("Planifolia", "Tahitensis")

@Composable
fun PlotFormScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    val vm = appViewModel { c, h -> PlotFormViewModel(h, c.farmers, c.stamper) }
    val context = LocalContext.current
    LaunchedEffect(vm.saved) {
        if (vm.saved) {
            Toast.makeText(context, R.string.saved_on_phone, Toast.LENGTH_SHORT).show()
            onSaved()
        }
    }
    val f = vm.form
    val e = vm.errors

    FormScaffold(stringResource(R.string.plot_add), onBack, vm.saving, vm::save) {
        GpsPointField(
            label = stringResource(R.string.plot_pin),
            captured = f.pin,
            onCapture = { fix -> vm.update { copy(lat = fix.lat, lng = fix.lng, accuracyM = fix.accuracyM, gpsTime = fix.timeMillis) } },
            onClear = { vm.update { copy(lat = null, lng = null, accuracyM = null, gpsTime = null) } },
            required = !f.noGpsAvailable,
            error = e["gps"],
        )
        if (f.pin == null) {
            CheckRow(stringResource(R.string.plot_no_gps_fix), f.noGpsAvailable, { v -> vm.update { copy(noGpsAvailable = v) } })
        }
        TextInput(stringResource(R.string.plot_name), f.name, { v -> vm.update { copy(name = v) } }, error = e["name"], required = true)
        PickerField(
            stringResource(R.string.commodity), rememberReference().selectableCommodities(f.commodity), f.commodity, { c -> vm.update { copy(commodity = c) } },
            optionLabel = { stringResource(it.labelRes()) }, required = true,
        )
        TextInput(stringResource(R.string.plot_variety), f.variety, { v -> vm.update { copy(variety = v) } })
        if (f.commodity == Commodity.VANILLA) {
            ChoiceChips(
                stringResource(R.string.plot_variety_quick), VANILLA_VARIETIES, f.variety.takeIf { it in VANILLA_VARIETIES },
                { v -> vm.update { copy(variety = v) } }, optionLabel = { it },
            )
        }
        TextInput(
            stringResource(R.string.plot_vines), f.vineCount, { v -> vm.update { copy(vineCount = v.filter(Char::isDigit)) } },
            error = e["vineCount"], keyboardType = KeyboardType.Number,
        )
        TextInput(
            stringResource(R.string.plot_planting_year), f.plantingYear,
            { v -> vm.update { copy(plantingYear = v.filter(Char::isDigit).take(4)) } },
            error = e["plantingYear"], keyboardType = KeyboardType.Number,
        )
        TextInput(
            stringResource(R.string.plot_area), f.areaHa, { v -> vm.update { copy(areaHa = v, areaFromBoundary = false) } },
            error = e["areaHa"], keyboardType = KeyboardType.Decimal, suffix = "ha",
        )
        if (f.areaFromBoundary) {
            Text(stringResource(R.string.plot_area_from_boundary), style = MaterialTheme.typography.bodyMedium)
        }
        BoundaryWalkField(
            points = f.boundaryPoints,
            onAddPoint = vm::addCorner,
            onUndo = vm::undoCorner,
            onClear = vm::clearBoundary,
            onUseArea = vm::useBoundaryArea,
            error = e["boundary"],
        )
        TextInput(stringResource(R.string.notes), f.notes, { v -> vm.update { copy(notes = v) } }, singleLine = false, minLines = 2)
    }
}
