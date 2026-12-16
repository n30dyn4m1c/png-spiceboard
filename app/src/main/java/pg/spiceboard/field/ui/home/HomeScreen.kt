@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.User
import pg.spiceboard.field.sync.SyncOutcome
import pg.spiceboard.field.sync.SyncScheduler
import pg.spiceboard.field.ui.LanguageToggle
import pg.spiceboard.field.ui.LocalAppContainer
import pg.spiceboard.field.ui.Routes
import pg.spiceboard.field.ui.components.SpiceTopBar
import pg.spiceboard.field.ui.components.TouchTarget
import pg.spiceboard.field.ui.formatDateTime
import pg.spiceboard.field.ui.labelRes

private data class Tile(val label: Int, val icon: ImageVector, val route: String)

private val tiles = listOf(
    Tile(R.string.home_register_farmer, Icons.Default.Add, Routes.farmerForm()),
    Tile(R.string.home_farmers, Icons.Default.Person, Routes.FARMERS),
    Tile(R.string.home_visit, Icons.Default.Face, Routes.visitForm()),
    Tile(R.string.home_harvest, Icons.Default.Star, Routes.harvestForm()),
    Tile(R.string.home_purchase, Icons.Default.ShoppingCart, Routes.purchaseForm()),
    Tile(R.string.home_inspection, Icons.Default.CheckCircle, Routes.inspectionForm()),
    Tile(R.string.home_licence_check, Icons.Default.Search, Routes.LICENCE_CHECK),
    Tile(R.string.home_site_audit, Icons.Default.Build, Routes.SITE_AUDIT),
    Tile(R.string.home_report_case, Icons.Default.Warning, Routes.CASE_FORM),
    Tile(R.string.home_records, Icons.AutoMirrored.Filled.List, Routes.RECORDS),
)

@Composable
fun HomeScreen(user: User, navigate: (String) -> Unit) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val pending by container.sync.pendingCount.collectAsStateWithLifecycle(initialValue = 0)
    val syncStatus by container.sync.status.collectAsStateWithLifecycle()
    val conflicts by container.sync.conflictCount.collectAsStateWithLifecycle(initialValue = 0)
    var menuOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            SpiceTopBar(
                title = stringResource(R.string.app_name),
                actions = {
                    LanguageToggle()
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.action_more))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_add_officer)) },
                            onClick = { menuOpen = false; navigate(Routes.ADD_OFFICER) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_server)) },
                            onClick = { menuOpen = false; navigate(Routes.SERVER_SETUP) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_logout)) },
                            onClick = { menuOpen = false; container.auth.logout() },
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.home_hello, user.displayName, stringResource(user.role.labelRes())),
                style = MaterialTheme.typography.titleMedium,
            )

            // Sync card: always tells the officer their data is safe on the phone.
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (pending == 0) stringResource(R.string.sync_all_done) else stringResource(R.string.sync_pending, pending),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(stringResource(R.string.sync_safe_on_phone), style = MaterialTheme.typography.bodyMedium)
                    val outcomeText = when (syncStatus.outcome) {
                        SyncOutcome.NEVER -> stringResource(R.string.sync_never)
                        SyncOutcome.NOT_CONFIGURED -> stringResource(R.string.sync_not_configured)
                        SyncOutcome.NOTHING_TO_SEND -> stringResource(R.string.sync_nothing)
                        SyncOutcome.SUCCESS -> stringResource(R.string.sync_success)
                        SyncOutcome.FAILED -> stringResource(R.string.sync_failed)
                        SyncOutcome.NOT_ENROLLED -> stringResource(R.string.sync_not_enrolled)
                    }
                    val at = syncStatus.lastAttemptAt
                    Text(
                        if (at != null) stringResource(R.string.sync_last_attempt, formatDateTime(at), outcomeText) else outcomeText,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (conflicts > 0) {
                        Text(
                            stringResource(R.string.sync_conflicts, conflicts),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    // Re-read whenever the screen comes back or a sync finishes.
                    val connected = remember(syncStatus) { container.serverConfig.isConfigured() }
                    val needsServer = !connected || syncStatus.outcome == SyncOutcome.NOT_ENROLLED
                    if (needsServer) {
                        OutlinedButton(
                            onClick = { navigate(Routes.SERVER_SETUP) },
                            modifier = Modifier.heightIn(min = TouchTarget),
                        ) {
                            Text(stringResource(R.string.sync_connect))
                        }
                    } else {
                        OutlinedButton(
                            onClick = { SyncScheduler.syncNow(context) },
                            modifier = Modifier.heightIn(min = TouchTarget),
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Text(stringResource(R.string.sync_now), modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }

            // Two big tiles per row: easy to hit, no scrolling on most phones.
            tiles.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { tile ->
                        HomeTile(tile, Modifier.weight(1f)) { navigate(tile.route) }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun HomeTile(tile: Tile, modifier: Modifier, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, modifier = modifier.heightIn(min = 112.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(tile.icon, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(tile.label), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
    }
}
