@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.farmer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.Farmer
import pg.spiceboard.field.data.repo.FarmerRepository
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.components.SpiceTopBar
import pg.spiceboard.field.ui.components.SyncBadge
import pg.spiceboard.field.ui.components.TouchTarget

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class FarmerListViewModel(repo: FarmerRepository) : ViewModel() {
    val query = MutableStateFlow("")
    val farmers: StateFlow<List<Farmer>> = query
        .debounce(250)
        .flatMapLatest { repo.search(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@Composable
fun FarmerListScreen(onBack: () -> Unit, onOpen: (String) -> Unit, onRegister: () -> Unit) {
    val vm = appViewModel { c, _ -> FarmerListViewModel(c.farmers) }
    val query by vm.query.collectAsStateWithLifecycle()
    val farmers by vm.farmers.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { SpiceTopBar(stringResource(R.string.home_farmers), onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onRegister,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.home_register_farmer)) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.query.value = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.farmer_search_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            if (farmers.isEmpty()) {
                Text(stringResource(R.string.farmer_none_found), modifier = Modifier.padding(top = 24.dp))
            }
            // Lazy list: only visible rows are composed, so 2,000 farmers cost the same as 20.
            LazyColumn(Modifier.fillMaxSize()) {
                items(farmers, key = { it.id }) { farmer ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = TouchTarget + 16.dp)
                            .clickable { onOpen(farmer.id) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(farmer.fullName, style = MaterialTheme.typography.titleMedium)
                            Text("${farmer.village} · ${farmer.llg} · ${farmer.district}", style = MaterialTheme.typography.bodyMedium)
                        }
                        SyncBadge(farmer.meta.syncStatus)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
