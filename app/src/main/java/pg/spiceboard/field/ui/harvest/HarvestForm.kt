package pg.spiceboard.field.ui.harvest

import android.os.Parcelable
import android.widget.Toast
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.SavedStateHandleSaveableApi
import androidx.lifecycle.viewmodel.compose.saveable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.Harvest
import pg.spiceboard.field.data.model.Plot
import pg.spiceboard.field.data.repo.ActivityRepository
import pg.spiceboard.field.data.repo.FarmerRepository
import pg.spiceboard.field.data.repo.RecordStamper
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.Limits
import pg.spiceboard.field.domain.ProductForm
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.domain.Validators
import pg.spiceboard.field.domain.validate
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.rememberReference
import pg.spiceboard.field.ui.components.ChoiceChips
import pg.spiceboard.field.ui.components.DateField
import pg.spiceboard.field.ui.components.FarmerPickerField
import pg.spiceboard.field.ui.components.FormScaffold
import pg.spiceboard.field.ui.components.PickerField
import pg.spiceboard.field.ui.components.TextInput
import pg.spiceboard.field.ui.labelRes

@Parcelize
data class HarvestForm(
    val date: Long = System.currentTimeMillis(),
    val farmerId: String? = null,
    val farmerName: String? = null,
    val plotId: String? = null,
    val commodity: Commodity = Commodity.VANILLA,
    val form: ProductForm = ProductForm.GREEN,
    val quantityKg: String = "",
    val notes: String = "",
) : Parcelable

@OptIn(SavedStateHandleSaveableApi::class, ExperimentalCoroutinesApi::class)
class HarvestFormViewModel(
    handle: SavedStateHandle,
    private val farmers: FarmerRepository,
    private val activities: ActivityRepository,
    private val stamper: RecordStamper,
) : ViewModel() {
    var form by handle.saveable { mutableStateOf(HarvestForm()) }
        private set
    var errors by mutableStateOf<Map<String, ValidationError>>(emptyMap())
        private set
    var saving by mutableStateOf(false)
        private set
    var saved by mutableStateOf(false)
        private set
    private var attempted = false
    private val selectedFarmer = MutableStateFlow(form.farmerId)
    val plots: Flow<List<Plot>> = selectedFarmer.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else farmers.plotsFor(id) }

    init {
        val preset: String? = handle["farmerId"]
        if (preset != null && form.farmerId == null) viewModelScope.launch {
            farmers.get(preset)?.let { f -> selectFarmer(f.id, f.fullName) }
        }
    }

    fun selectFarmer(id: String, name: String) {
        update { copy(farmerId = id, farmerName = name, plotId = null) }
        selectedFarmer.value = id
    }

    fun update(change: HarvestForm.() -> HarvestForm) {
        form = form.change()
        if (attempted) errors = validateForm()
    }

    private fun validateForm(): Map<String, ValidationError> {
        val f = form
        return validate {
            check("farmer", Validators.requiredChoice(f.farmerId))
            check("date", Validators.notInFuture(f.date, System.currentTimeMillis()))
            check("quantityKg", Validators.decimal(f.quantityKg, Limits.QUANTITY_KG_MIN, Limits.QUANTITY_KG_MAX))
        }
    }

    fun save() {
        attempted = true
        errors = validateForm()
        if (errors.isNotEmpty() || saving) return
        saving = true
        viewModelScope.launch {
            val f = form
            activities.saveHarvest(
                Harvest(
                    id = stamper.newId(),
                    farmerId = f.farmerId!!,
                    plotId = f.plotId,
                    harvestDate = f.date,
                    commodity = f.commodity,
                    form = f.form,
                    quantityKg = Validators.parseDecimal(f.quantityKg)!!,
                    notes = f.notes.trim().ifEmpty { null },
                    meta = stamper.newMeta(),
                ),
            )
            saving = false
            saved = true
        }
    }
}

@Composable
fun HarvestFormScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    val vm = appViewModel { c, h -> HarvestFormViewModel(h, c.farmers, c.activities, c.stamper) }
    val context = LocalContext.current
    LaunchedEffect(vm.saved) {
        if (vm.saved) {
            Toast.makeText(context, R.string.saved_on_phone, Toast.LENGTH_SHORT).show()
            onSaved()
        }
    }
    val plots by vm.plots.collectAsStateWithLifecycle(initialValue = emptyList())
    val f = vm.form
    val e = vm.errors

    FormScaffold(stringResource(R.string.harvest_title), onBack, vm.saving, vm::save) {
        FarmerPickerField(
            stringResource(R.string.farmer), f.farmerName, { farmer -> vm.selectFarmer(farmer.id, farmer.fullName) },
            required = true, error = e["farmer"],
        )
        if (plots.isNotEmpty()) {
            ChoiceChips(
                stringResource(R.string.plot), plots, plots.firstOrNull { it.id == f.plotId },
                { p -> vm.update { copy(plotId = p.id) } }, optionLabel = { it.name },
            )
        }
        DateField(stringResource(R.string.date), f.date, { d -> vm.update { copy(date = d) } }, error = e["date"])
        PickerField(
            stringResource(R.string.commodity), rememberReference().selectableCommodities(f.commodity), f.commodity, { c -> vm.update { copy(commodity = c) } },
            optionLabel = { stringResource(it.labelRes()) }, required = true,
        )
        ChoiceChips(
            stringResource(R.string.product_form), ProductForm.entries, f.form, { p -> vm.update { copy(form = p) } },
            optionLabel = { stringResource(it.labelRes()) }, required = true,
        )
        TextInput(
            stringResource(R.string.quantity_kg), f.quantityKg, { v -> vm.update { copy(quantityKg = v) } },
            error = e["quantityKg"], required = true, keyboardType = KeyboardType.Decimal, suffix = "kg",
        )
        TextInput(stringResource(R.string.notes), f.notes, { v -> vm.update { copy(notes = v) } }, singleLine = false, minLines = 2)
    }
}
