package pg.spiceboard.field.ui.visit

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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.SavedStateHandleSaveableApi
import androidx.lifecycle.viewmodel.compose.saveable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.Plot
import pg.spiceboard.field.data.model.Visit
import pg.spiceboard.field.data.repo.ActivityRepository
import pg.spiceboard.field.data.repo.FarmerRepository
import pg.spiceboard.field.data.repo.RecordStamper
import pg.spiceboard.field.domain.ExtensionTopic
import pg.spiceboard.field.domain.GpsFix
import pg.spiceboard.field.domain.Limits
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.domain.Validators
import pg.spiceboard.field.domain.VisitType
import pg.spiceboard.field.domain.validate
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.components.ChoiceChips
import pg.spiceboard.field.ui.components.DateField
import pg.spiceboard.field.ui.components.FarmerPickerField
import pg.spiceboard.field.ui.components.FormScaffold
import pg.spiceboard.field.ui.components.GpsPointField
import pg.spiceboard.field.ui.components.MultiChoiceChips
import pg.spiceboard.field.ui.components.PhotoField
import pg.spiceboard.field.ui.components.TextInput
import pg.spiceboard.field.ui.labelRes

@Parcelize
data class VisitForm(
    val visitType: VisitType = VisitType.FARM_VISIT,
    val date: Long = System.currentTimeMillis(),
    val farmerId: String? = null,
    val farmerName: String? = null,
    val plotId: String? = null,
    val topics: List<String> = emptyList(),
    val advice: String = "",
    val pests: String = "",
    val groupName: String = "",
    val attendeesTotal: String = "",
    val attendeesFemale: String = "",
    val photos: List<String> = emptyList(),
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracyM: Float? = null,
    val gpsTime: Long? = null,
    val notes: String = "",
) : Parcelable {
    val gps: GpsFix? get() = if (lat != null && lng != null) GpsFix(lat, lng, accuracyM ?: 0f, gpsTime ?: 0L) else null
}

@OptIn(SavedStateHandleSaveableApi::class, ExperimentalCoroutinesApi::class)
class VisitFormViewModel(
    handle: SavedStateHandle,
    private val farmers: FarmerRepository,
    private val activities: ActivityRepository,
    private val stamper: RecordStamper,
) : ViewModel() {
    var form by handle.saveable { mutableStateOf(VisitForm()) }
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
        // Opened from a farmer's page: pre-select that farmer.
        val preset: String? = handle["farmerId"]
        if (preset != null && form.farmerId == null) viewModelScope.launch {
            farmers.get(preset)?.let { f -> selectFarmer(f.id, f.fullName) }
        }
    }

    fun selectFarmer(id: String, name: String) {
        update { copy(farmerId = id, farmerName = name, plotId = null) }
        selectedFarmer.value = id
    }

    fun update(change: VisitForm.() -> VisitForm) {
        form = form.change()
        if (attempted) errors = validateForm()
    }

    private fun validateForm(): Map<String, ValidationError> {
        val f = form
        val training = f.visitType == VisitType.GROUP_TRAINING
        return validate {
            check("date", Validators.notInFuture(f.date, System.currentTimeMillis()))
            if (!training) check("farmer", Validators.requiredChoice(f.farmerId))
            if (training) {
                check("groupName", Validators.required(f.groupName))
                check("attendeesTotal", Validators.integer(f.attendeesTotal, 1, Limits.ATTENDEES_MAX))
                check("attendeesFemale", Validators.integer(f.attendeesFemale, 0, Limits.ATTENDEES_MAX, required = false))
                val total = Validators.parseInt(f.attendeesTotal)
                val female = Validators.parseInt(f.attendeesFemale)
                if (total != null && female != null && female > total) check("attendeesFemale", ValidationError.FEMALE_MORE_THAN_TOTAL)
            }
            check("topics", if (f.topics.isEmpty()) ValidationError.SELECT_ONE else null)
        }
    }

    fun save() {
        attempted = true
        errors = validateForm()
        if (errors.isNotEmpty() || saving) return
        saving = true
        viewModelScope.launch {
            val f = form
            val training = f.visitType == VisitType.GROUP_TRAINING
            activities.saveVisit(
                Visit(
                    id = stamper.newId(),
                    farmerId = f.farmerId,
                    plotId = f.plotId,
                    visitType = f.visitType,
                    visitDate = f.date,
                    topics = f.topics,
                    advice = f.advice.trim().ifEmpty { null },
                    pestsObserved = f.pests.trim().ifEmpty { null },
                    groupName = if (training) f.groupName.trim() else null,
                    attendeesTotal = if (training) Validators.parseInt(f.attendeesTotal) else null,
                    attendeesFemale = if (training) Validators.parseInt(f.attendeesFemale) else null,
                    photos = f.photos,
                    latitude = f.lat,
                    longitude = f.lng,
                    gpsAccuracyM = f.accuracyM,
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
fun VisitFormScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    val vm = appViewModel { c, h -> VisitFormViewModel(h, c.farmers, c.activities, c.stamper) }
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
    val training = f.visitType == VisitType.GROUP_TRAINING

    FormScaffold(stringResource(R.string.visit_title), onBack, vm.saving, vm::save) {
        ChoiceChips(
            stringResource(R.string.visit_type), VisitType.entries, f.visitType, { t -> vm.update { copy(visitType = t) } },
            optionLabel = { stringResource(it.labelRes()) }, required = true,
        )
        DateField(stringResource(R.string.date), f.date, { d -> vm.update { copy(date = d) } }, error = e["date"])
        FarmerPickerField(
            stringResource(if (training) R.string.visit_host_farmer else R.string.farmer),
            f.farmerName, { farmer -> vm.selectFarmer(farmer.id, farmer.fullName) },
            required = !training, error = e["farmer"],
        )
        if (plots.isNotEmpty()) {
            ChoiceChips(
                stringResource(R.string.plot), plots, plots.firstOrNull { it.id == f.plotId },
                { p -> vm.update { copy(plotId = p.id) } }, optionLabel = { it.name },
            )
        }
        if (training) {
            TextInput(
                stringResource(R.string.visit_group_name), f.groupName, { v -> vm.update { copy(groupName = v) } },
                error = e["groupName"], required = true, capitalization = KeyboardCapitalization.Words,
            )
            TextInput(
                stringResource(R.string.visit_attendees_total), f.attendeesTotal,
                { v -> vm.update { copy(attendeesTotal = v.filter(Char::isDigit)) } },
                error = e["attendeesTotal"], required = true, keyboardType = KeyboardType.Number,
            )
            TextInput(
                stringResource(R.string.visit_attendees_female), f.attendeesFemale,
                { v -> vm.update { copy(attendeesFemale = v.filter(Char::isDigit)) } },
                error = e["attendeesFemale"], keyboardType = KeyboardType.Number,
            )
        }
        MultiChoiceChips(
            stringResource(R.string.visit_topics), ExtensionTopic.entries,
            f.topics.mapNotNull { ExtensionTopic.fromCode(it) }.toSet(),
            { t -> vm.update { copy(topics = if (t.name in topics) topics - t.name else topics + t.name) } },
            optionLabel = { stringResource(it.labelRes()) }, error = e["topics"], required = true,
        )
        TextInput(stringResource(R.string.visit_advice), f.advice, { v -> vm.update { copy(advice = v) } }, singleLine = false, minLines = 3)
        TextInput(stringResource(R.string.visit_pests), f.pests, { v -> vm.update { copy(pests = v) } }, singleLine = false, minLines = 2)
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
        TextInput(stringResource(R.string.notes), f.notes, { v -> vm.update { copy(notes = v) } }, singleLine = false, minLines = 2)
    }
}
