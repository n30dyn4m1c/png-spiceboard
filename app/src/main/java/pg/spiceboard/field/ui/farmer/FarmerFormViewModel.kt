package pg.spiceboard.field.ui.farmer

import android.os.Parcelable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.SavedStateHandleSaveableApi
import androidx.lifecycle.viewmodel.compose.saveable
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import pg.spiceboard.field.data.model.Farmer
import pg.spiceboard.field.data.repo.FarmerRepository
import pg.spiceboard.field.data.repo.RecordStamper
import pg.spiceboard.field.domain.AgeBand
import pg.spiceboard.field.domain.AgeBands
import pg.spiceboard.field.domain.Gender
import pg.spiceboard.field.domain.Limits
import pg.spiceboard.field.domain.Places
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.domain.Validators
import pg.spiceboard.field.domain.validate
import pg.spiceboard.field.ui.currentYear

/** Form draft. Parcelable so it survives process death (see appViewModel). */
@Parcelize
data class FarmerForm(
    val fullName: String = "",
    val gender: Gender? = null,
    val birthYear: String = "",
    val ageBand: AgeBand? = null,
    val phone: String = "",
    val province: String = Places.EAST_SEPIK,
    val district: String? = null,
    val llg: String = "",
    val village: String = "",
    val groupName: String = "",
    val photo: String? = null,
    val consent: Boolean = false,
    val notes: String = "",
) : Parcelable

@OptIn(SavedStateHandleSaveableApi::class)
class FarmerFormViewModel(
    handle: SavedStateHandle,
    private val repo: FarmerRepository,
    private val stamper: RecordStamper,
) : ViewModel() {
    val editingId: String? = handle["farmerId"]

    var form by handle.saveable { mutableStateOf(FarmerForm()) }
        private set
    private var loadedForEdit by handle.saveable { mutableStateOf(false) }
    private var original: Farmer? = null

    var errors by mutableStateOf<Map<String, ValidationError>>(emptyMap())
        private set
    var saving by mutableStateOf(false)
        private set
    var savedId by mutableStateOf<String?>(null)
        private set
    /** Set when a farmer with the same name already exists in the village. */
    var duplicateWarning by mutableStateOf(false)
        private set
    var llgSuggestions by mutableStateOf<List<String>>(emptyList())
        private set
    var villageSuggestions by mutableStateOf<List<String>>(emptyList())
        private set
    private var attempted = false

    init {
        editingId?.let { id ->
            viewModelScope.launch {
                val farmer = repo.get(id) ?: return@launch
                original = farmer
                if (!loadedForEdit) {
                    form = farmer.toForm()
                    loadedForEdit = true
                }
                refreshSuggestions()
            }
        }
    }

    fun update(change: FarmerForm.() -> FarmerForm) {
        val before = form
        form = form.change()
        duplicateWarning = false
        if (attempted) errors = validateForm()
        if (before.district != form.district || before.llg != form.llg) refreshSuggestions()
    }

    private fun refreshSuggestions() {
        val f = form
        viewModelScope.launch {
            llgSuggestions = f.district?.let { repo.knownLlgs(it) } ?: emptyList()
            villageSuggestions = if (f.llg.isNotBlank()) repo.knownVillages(f.llg.trim()) else emptyList()
        }
    }

    private fun validateForm(): Map<String, ValidationError> {
        val f = form
        val year = currentYear()
        return validate {
            check("fullName", Validators.required(f.fullName))
            check("gender", Validators.requiredChoice(f.gender))
            check("birthYear", Validators.year(f.birthYear, Limits.BIRTH_YEAR_MIN, year - Limits.MIN_FARMER_AGE))
            // Either a birth year or an age band, so age-disaggregated reports always work.
            if (f.birthYear.isBlank()) check("ageBand", Validators.requiredChoice(f.ageBand))
            check("phone", Validators.phone(f.phone))
            check("district", Validators.requiredChoice(f.district))
            check("llg", Validators.required(f.llg))
            check("village", Validators.required(f.village))
            check("consent", if (!f.consent) ValidationError.CONSENT_REQUIRED else null)
        }
    }

    fun save() {
        attempted = true
        errors = validateForm()
        if (errors.isNotEmpty() || saving) return
        saving = true
        viewModelScope.launch {
            val f = form
            val id = original?.id ?: stamper.newId()
            // Warn once about likely double registration; a second tap on Save confirms.
            if (!duplicateWarning && repo.possibleDuplicate(f.fullName, f.village, id)) {
                duplicateWarning = true
                saving = false
                return@launch
            }
            val birthYear = Validators.parseInt(f.birthYear)
            val now = stamper.now()
            val farmer = Farmer(
                id = id,
                fullName = f.fullName.trim(),
                gender = f.gender!!,
                birthYear = birthYear,
                ageBand = birthYear?.let { AgeBands.forBirthYear(it, currentYear()) } ?: f.ageBand,
                phone = f.phone.takeIf { it.isNotBlank() }?.let { Validators.normalisePhone(it) },
                province = f.province,
                district = f.district!!,
                llg = f.llg.trim(),
                village = f.village.trim(),
                groupName = f.groupName.trim().ifEmpty { null },
                photo = f.photo,
                consentGiven = true,
                consentAt = original?.consentAt ?: now,
                notes = f.notes.trim().ifEmpty { null },
                meta = original?.meta?.let(stamper::touch) ?: stamper.newMeta(),
            )
            repo.save(farmer)
            saving = false
            savedId = farmer.id
        }
    }

    private fun Farmer.toForm() = FarmerForm(
        fullName = fullName, gender = gender, birthYear = birthYear?.toString().orEmpty(), ageBand = ageBand,
        phone = phone.orEmpty(), province = province, district = district, llg = llg, village = village,
        groupName = groupName.orEmpty(), photo = photo, consent = consentGiven, notes = notes.orEmpty(),
    )
}
