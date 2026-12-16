@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.enforcement

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.RegisterLicence
import pg.spiceboard.field.data.repo.EnforcementRepository
import pg.spiceboard.field.data.repo.facts
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.Permission
import pg.spiceboard.field.domain.TradeActivity
import pg.spiceboard.field.domain.TradePermission
import pg.spiceboard.field.ui.LocalAppContainer
import pg.spiceboard.field.ui.components.SpiceTopBar
import pg.spiceboard.field.ui.components.TextInput
import pg.spiceboard.field.ui.labelRes
import pg.spiceboard.field.ui.rememberReference

/**
 * Looks a business or licence number up in the phone's copy of the Board's register and shows,
 * for each activity, whether the licence permits it today. Works offline; the copy is as fresh
 * as the last sync.
 */
@Composable
fun LicenceCheckScreen(onBack: () -> Unit) {
    val container = LocalAppContainer.current
    var query by rememberSaveable { mutableStateOf("") }
    val count by container.enforcement.registerCount().collectAsStateWithLifecycle(initialValue = 0)
    val results by remember(query) { container.enforcement.searchRegister(query) }
        .collectAsStateWithLifecycle(initialValue = emptyList())

    Scaffold(topBar = { SpiceTopBar(stringResource(R.string.licence_check_title), onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextInput(
                stringResource(R.string.licence_check_search), query, { query = it },
                capitalization = KeyboardCapitalization.Characters,
            )
            Text(
                if (count == 0) stringResource(R.string.licence_check_empty_register)
                else stringResource(R.string.licence_check_register_size, count),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (query.isNotBlank() && results.isEmpty() && count > 0) {
                Text(
                    stringResource(R.string.licence_check_no_match),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results, key = { it.licenceKey }) { LicenceCard(it) }
            }
        }
    }
}

@Composable
private fun LicenceCard(licence: RegisterLicence) {
    val types = rememberReference().effectiveLicenceTypes
    val today = remember { EnforcementRepository.today() }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(licence.businessName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("${licence.licenceNo} · ${licence.licenceType}", fontFamily = FontFamily.Monospace)
            Text(
                stringResource(R.string.licence_check_dates, licence.issuedOn ?: "-", licence.expiresOn ?: "-"),
                style = MaterialTheme.typography.bodyMedium,
            )
            val crops = licence.commodities.mapNotNull { Commodity.fromCode(it) }
            Text(
                if (crops.isEmpty()) stringResource(R.string.licence_check_all_spices)
                else crops.map { stringResource(it.labelRes()) }.joinToString(", "),
                style = MaterialTheme.typography.bodyMedium,
            )
            TradeActivity.entries.forEach { activity ->
                PermissionLine(activity, TradePermission.check(licence.facts(), activity, null, today, types))
            }
        }
    }
}

/** "Trade: allowed" in the normal colour, or "Export: licence expired" in red. */
@Composable
fun PermissionLine(activity: TradeActivity?, permission: Permission) {
    val reason = permission.reason
    val text = if (reason == null) stringResource(R.string.permission_allowed) else stringResource(reason.labelRes())
    Text(
        if (activity == null) text else stringResource(activity.labelRes()) + ": " + text,
        color = if (reason == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

/**
 * Live warning under a licence-number field: checks the typed number against the register copy
 * for [activity] with [commodity]. Shows nothing while the field is empty.
 */
@Composable
fun LicenceWarning(licenceNo: String, activity: TradeActivity, commodity: Commodity?) {
    val container = LocalAppContainer.current
    val types = rememberReference().effectiveLicenceTypes
    val permission by produceState<Permission?>(null, licenceNo, activity, commodity, types) {
        value = if (licenceNo.isBlank()) null else container.enforcement.permission(licenceNo, activity, commodity, types)
    }
    permission?.let { PermissionLine(null, it) }
}
