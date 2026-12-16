@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.purchase

import android.os.Parcelable
import android.widget.Toast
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
import pg.spiceboard.field.data.model.Purchase
import pg.spiceboard.field.data.repo.FarmerRepository
import pg.spiceboard.field.data.repo.RecordStamper
import pg.spiceboard.field.data.repo.TradeRepository
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.TradeActivity
import pg.spiceboard.field.domain.GpsFix
import pg.spiceboard.field.domain.Limits
import pg.spiceboard.field.domain.Money
import pg.spiceboard.field.domain.ProductForm
import pg.spiceboard.field.domain.QualityGrade
import pg.spiceboard.field.domain.SellerType
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.domain.Validators
import pg.spiceboard.field.domain.validate
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.enforcement.LicenceWarning
import pg.spiceboard.field.ui.rememberReference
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
data class PurchaseForm(
    val sellerType: SellerType = SellerType.FARMER,
    val farmerId: String? = null,
    val farmerName: String? = null,
    val sellerName: String = "",
    val buyerName: String = "",
    val buyerLicenceNo: String = "",
    val date: Long = System.currentTimeMillis(),
    val commodity: Commodity = Commodity.VANILLA,
    val form: ProductForm = ProductForm.GREEN,
    val grade: QualityGrade? = null,
    val quantityKg: String = "",
    val pricePerKg: String = "",
    val locationName: String = "",
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracyM: Float? = null,
    val gpsTime: Long? = null,
    val receiptPhoto: String? = null,
    val notes: String = "",
    val buyerPrefilled: Boolean = false,
) : Parcelable {
    val gps: GpsFix? get() = if (lat != null && lng != null) GpsFix(lat, lng, accuracyM ?: 0f, gpsTime ?: 0L) else null

    /** Live total for the screen, or null while inputs are incomplete. */
    val totalToea: Long?
        get() {
            val kg = Validators.parseDecimal(quantityKg) ?: return null
            val price = Money.kinaToToea(pricePerKg) ?: return null
            return Money.totalToea(kg, price)
        }
}

@OptIn(SavedStateHandleSaveableApi::class)
class PurchaseFormViewModel(
    handle: SavedStateHandle,
    private val farmers: FarmerRepository,
    private val trade: TradeRepository,
    private val stamper: RecordStamper,
) : ViewModel() {
    var form by handle.saveable { mutableStateOf(PurchaseForm()) }
        private set
    var errors by mutableStateOf<Map<String, ValidationError>>(emptyMap())
        private set
    var saving by mutableStateOf(false)
        private set
    var saved by mutableStateOf(false)
        private set
    private var attempted = false

    init {
        viewModelScope.launch {
            val preset: String? = handle["farmerId"]
            if (preset != null && form.farmerId == null) {
                farmers.get(preset)?.let { f -> update { copy(sellerType = SellerType.FARMER, farmerId = f.id, farmerName = f.fullName) } }
            }
            if (!form.buyerPrefilled) {
                val last = trade.lastBuyerName().orEmpty()
                update { copy(buyerName = buyerName.ifEmpty { last }, buyerPrefilled = true) }
            }
        }
    }

    fun update(change: PurchaseForm.() -> PurchaseForm) {
        form = form.change()
        if (attempted) errors = validateForm()
    }

    private fun validateForm(): Map<String, ValidationError> {
        val f = form
        return validate {
            if (f.sellerType == SellerType.FARMER) check("farmer", Validators.requiredChoice(f.farmerId))
            else check("sellerName", Validators.required(f.sellerName))
            check("buyerName", Validators.required(f.buyerName))
            check("date", Validators.notInFuture(f.date, System.currentTimeMillis()))
            check("quantityKg", Validators.decimal(f.quantityKg, Limits.QUANTITY_KG_MIN, Limits.QUANTITY_KG_MAX))
            check("pricePerKg", Validators.decimal(f.pricePerKg.removePrefix("K"), Limits.PRICE_KINA_PER_KG_MIN, Limits.PRICE_KINA_PER_KG_MAX))
        }
    }

    fun save() {
        attempted = true
        errors = validateForm()
        if (errors.isNotEmpty() || saving) return
        saving = true
        viewModelScope.launch {
            val f = form
            val kg = Validators.parseDecimal(f.quantityKg)!!
            val priceToea = Money.kinaToToea(f.pricePerKg)!!
            trade.savePurchase(
                Purchase(
                    id = stamper.newId(),
                    sellerType = f.sellerType,
                    farmerId = if (f.sellerType == SellerType.FARMER) f.farmerId else null,
                    sellerName = if (f.sellerType == SellerType.FARMER) f.farmerName.orEmpty() else f.sellerName.trim(),
                    buyerName = f.buyerName.trim(),
                    buyerLicenceNo = f.buyerLicenceNo.trim().ifEmpty { null },
                    purchaseDate = f.date,
                    commodity = f.commodity,
                    form = f.form,
                    grade = f.grade,
                    quantityKg = kg,
                    pricePerKgToea = priceToea,
                    totalToea = Money.totalToea(kg, priceToea),
                    locationName = f.locationName.trim().ifEmpty { null },
                    latitude = f.lat,
                    longitude = f.lng,
                    gpsAccuracyM = f.accuracyM,
                    receiptPhoto = f.receiptPhoto,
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
fun PurchaseFormScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    val vm = appViewModel { c, h -> PurchaseFormViewModel(h, c.farmers, c.trade, c.stamper) }
    val context = LocalContext.current
    LaunchedEffect(vm.saved) {
        if (vm.saved) {
            Toast.makeText(context, R.string.saved_on_phone, Toast.LENGTH_SHORT).show()
            onSaved()
        }
    }
    val f = vm.form
    val e = vm.errors

    FormScaffold(stringResource(R.string.purchase_title), onBack, vm.saving, vm::save) {
        SectionTitle(stringResource(R.string.purchase_section_who))
        ChoiceChips(
            stringResource(R.string.purchase_seller_type), SellerType.entries, f.sellerType,
            { t -> vm.update { copy(sellerType = t) } }, optionLabel = { stringResource(it.labelRes()) }, required = true,
        )
        if (f.sellerType == SellerType.FARMER) {
            FarmerPickerField(
                stringResource(R.string.purchase_seller), f.farmerName,
                { farmer -> vm.update { copy(farmerId = farmer.id, farmerName = farmer.fullName) } },
                required = true, error = e["farmer"],
            )
        } else {
            TextInput(
                stringResource(R.string.purchase_seller_name), f.sellerName, { v -> vm.update { copy(sellerName = v) } },
                error = e["sellerName"], required = true, capitalization = KeyboardCapitalization.Words,
            )
        }
        TextInput(
            stringResource(R.string.purchase_buyer), f.buyerName, { v -> vm.update { copy(buyerName = v) } },
            error = e["buyerName"], required = true, capitalization = KeyboardCapitalization.Words,
        )
        TextInput(
            stringResource(R.string.purchase_buyer_licence), f.buyerLicenceNo, { v -> vm.update { copy(buyerLicenceNo = v) } },
            capitalization = KeyboardCapitalization.Characters,
        )
        // Only licensed buyers may trade a regulated spice; checked against the register copy, offline.
        LicenceWarning(f.buyerLicenceNo, TradeActivity.TRADE, f.commodity)
        DateField(stringResource(R.string.date), f.date, { d -> vm.update { copy(date = d) } }, error = e["date"])

        SectionTitle(stringResource(R.string.purchase_section_what))
        PickerField(
            stringResource(R.string.commodity), rememberReference().selectableCommodities(f.commodity), f.commodity, { c -> vm.update { copy(commodity = c) } },
            optionLabel = { stringResource(it.labelRes()) }, required = true,
        )
        ChoiceChips(
            stringResource(R.string.product_form), ProductForm.entries, f.form, { p -> vm.update { copy(form = p) } },
            optionLabel = { stringResource(it.labelRes()) }, required = true,
        )
        ChoiceChips(
            stringResource(R.string.purchase_grade), QualityGrade.entries, f.grade,
            { g -> vm.update { copy(grade = if (grade == g) null else g) } }, optionLabel = { stringResource(it.labelRes()) },
        )
        TextInput(
            stringResource(R.string.quantity_kg), f.quantityKg, { v -> vm.update { copy(quantityKg = v) } },
            error = e["quantityKg"], required = true, keyboardType = KeyboardType.Decimal, suffix = "kg",
        )
        TextInput(
            stringResource(R.string.purchase_price_per_kg), f.pricePerKg, { v -> vm.update { copy(pricePerKg = v) } },
            error = e["pricePerKg"], required = true, keyboardType = KeyboardType.Decimal, suffix = "K/kg",
        )
        f.totalToea?.let { total ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Text(
                    stringResource(R.string.purchase_total, Money.format(total)),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        SectionTitle(stringResource(R.string.purchase_section_where))
        TextInput(
            stringResource(R.string.purchase_location_name), f.locationName, { v -> vm.update { copy(locationName = v) } },
            capitalization = KeyboardCapitalization.Words,
        )
        GpsPointField(
            label = stringResource(R.string.gps_location),
            captured = f.gps,
            onCapture = { fix -> vm.update { copy(lat = fix.lat, lng = fix.lng, accuracyM = fix.accuracyM, gpsTime = fix.timeMillis) } },
            onClear = { vm.update { copy(lat = null, lng = null, accuracyM = null, gpsTime = null) } },
        )
        PhotoField(
            stringResource(R.string.purchase_receipt_photo), listOfNotNull(f.receiptPhoto),
            onAdd = { name -> vm.update { copy(receiptPhoto = name) } },
            onRemove = { vm.update { copy(receiptPhoto = null) } },
            max = 1,
        )
        TextInput(stringResource(R.string.notes), f.notes, { v -> vm.update { copy(notes = v) } }, singleLine = false, minLines = 2)
    }
}
