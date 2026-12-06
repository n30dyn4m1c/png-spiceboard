@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.farmer

import android.widget.Toast
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import pg.spiceboard.field.R
import pg.spiceboard.field.domain.AgeBand
import pg.spiceboard.field.domain.Gender
import pg.spiceboard.field.domain.Places
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.components.CheckRow
import pg.spiceboard.field.ui.components.ChoiceChips
import pg.spiceboard.field.ui.components.FormScaffold
import pg.spiceboard.field.ui.components.PhotoField
import pg.spiceboard.field.ui.components.PickerField
import pg.spiceboard.field.ui.components.SectionTitle
import pg.spiceboard.field.ui.components.SuggestTextInput
import pg.spiceboard.field.ui.components.TextInput
import pg.spiceboard.field.ui.labelRes

@Composable
fun FarmerFormScreen(onBack: () -> Unit, onSaved: (String) -> Unit) {
    val vm = appViewModel { c, h -> FarmerFormViewModel(h, c.farmers, c.stamper) }
    val context = LocalContext.current
    LaunchedEffect(vm.savedId) {
        vm.savedId?.let {
            Toast.makeText(context, R.string.saved_on_phone, Toast.LENGTH_SHORT).show()
            onSaved(it)
        }
    }
    val f = vm.form
    val e = vm.errors

    FormScaffold(
        title = stringResource(if (vm.editingId == null) R.string.farmer_new_title else R.string.farmer_edit_title),
        onBack = onBack,
        saving = vm.saving,
        onSave = vm::save,
        saveLabel = stringResource(if (vm.duplicateWarning) R.string.action_save_anyway else R.string.action_save),
    ) {
        if (vm.duplicateWarning) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(stringResource(R.string.farmer_duplicate_warning), modifier = Modifier.padding(12.dp))
            }
        }
        SectionTitle(stringResource(R.string.farmer_section_person))
        TextInput(
            stringResource(R.string.farmer_name), f.fullName, { v -> vm.update { copy(fullName = v) } },
            error = e["fullName"], required = true, capitalization = KeyboardCapitalization.Words,
        )
        ChoiceChips(
            stringResource(R.string.farmer_gender), Gender.entries, f.gender, { g -> vm.update { copy(gender = g) } },
            optionLabel = { stringResource(it.labelRes()) }, error = e["gender"], required = true,
        )
        TextInput(
            stringResource(R.string.farmer_birth_year), f.birthYear,
            { v -> vm.update { copy(birthYear = v.filter(Char::isDigit).take(4)) } },
            error = e["birthYear"], keyboardType = KeyboardType.Number,
        )
        if (f.birthYear.isBlank()) {
            ChoiceChips(
                stringResource(R.string.farmer_age_band), AgeBand.entries, f.ageBand, { a -> vm.update { copy(ageBand = a) } },
                optionLabel = { stringResource(it.labelRes()) }, error = e["ageBand"], required = true,
            )
        }
        TextInput(
            stringResource(R.string.farmer_phone), f.phone, { v -> vm.update { copy(phone = v) } },
            error = e["phone"], keyboardType = KeyboardType.Phone,
        )
        PhotoField(
            stringResource(R.string.farmer_photo),
            photos = listOfNotNull(f.photo),
            onAdd = { name -> vm.update { copy(photo = name) } },
            onRemove = { vm.update { copy(photo = null) } },
            max = 1,
        )

        SectionTitle(stringResource(R.string.farmer_section_location))
        ChoiceChips(
            stringResource(R.string.farmer_province), Places.provinces, f.province,
            { p -> vm.update { copy(province = p, district = null) } }, optionLabel = { it }, required = true,
        )
        PickerField(
            stringResource(R.string.farmer_district), Places.districtsByProvince[f.province].orEmpty(), f.district,
            { d -> vm.update { copy(district = d) } }, optionLabel = { it }, error = e["district"], required = true,
        )
        SuggestTextInput(
            stringResource(R.string.farmer_llg), f.llg, { v -> vm.update { copy(llg = v) } },
            suggestions = vm.llgSuggestions, error = e["llg"], required = true,
        )
        SuggestTextInput(
            stringResource(R.string.farmer_village), f.village, { v -> vm.update { copy(village = v) } },
            suggestions = vm.villageSuggestions, error = e["village"], required = true,
        )
        TextInput(
            stringResource(R.string.farmer_group), f.groupName, { v -> vm.update { copy(groupName = v) } },
            capitalization = KeyboardCapitalization.Words,
        )

        SectionTitle(stringResource(R.string.farmer_section_consent))
        Text(stringResource(R.string.farmer_consent_script), style = MaterialTheme.typography.bodyMedium)
        CheckRow(
            stringResource(R.string.farmer_consent_given), f.consent, { c -> vm.update { copy(consent = c) } },
            error = e["consent"],
        )
        TextInput(
            stringResource(R.string.notes), f.notes, { v -> vm.update { copy(notes = v) } },
            singleLine = false, minLines = 2,
        )
    }
}
