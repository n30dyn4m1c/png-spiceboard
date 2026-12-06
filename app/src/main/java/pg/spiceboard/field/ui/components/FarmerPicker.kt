@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.Farmer
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.ui.LocalAppContainer

/**
 * Button that opens a searchable farmer list. It reads the repository directly (via the
 * container) so the four forms that need it do not each repeat the search plumbing.
 */
@Composable
fun FarmerPickerField(
    label: String,
    selectedName: String?,
    onSelect: (Farmer) -> Unit,
    required: Boolean = false,
    error: ValidationError? = null,
) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FieldLabel(label, required)
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget)) {
            Icon(Icons.Default.Person, contentDescription = null)
            Text(
                selectedName ?: stringResource(R.string.farmer_pick),
                modifier = Modifier.weight(1f).padding(start = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        ErrorLine(error)
    }
    if (open) {
        FarmerSearchDialog(onDismiss = { open = false }, onSelect = { onSelect(it); open = false })
    }
}

@Composable
private fun FarmerSearchDialog(onDismiss: () -> Unit, onSelect: (Farmer) -> Unit) {
    val repo = LocalAppContainer.current.farmers
    var query by remember { mutableStateOf("") }
    val flow = remember(query) { repo.search(query) }
    val results by flow.collectAsStateWithLifecycle(initialValue = emptyList())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.farmer_pick)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    placeholder = { Text(stringResource(R.string.farmer_search_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (results.isEmpty()) {
                    Text(stringResource(R.string.farmer_none_found), style = MaterialTheme.typography.bodyMedium)
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(results, key = { it.id }) { farmer ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = TouchTarget)
                                .clickable { onSelect(farmer) }
                                .padding(vertical = 8.dp),
                        ) {
                            Text(farmer.fullName, style = MaterialTheme.typography.bodyLarge)
                            Text("${farmer.village}, ${farmer.district}", style = MaterialTheme.typography.bodyMedium)
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
