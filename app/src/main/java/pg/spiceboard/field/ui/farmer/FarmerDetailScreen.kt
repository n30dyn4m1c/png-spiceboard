@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.farmer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.Farmer
import pg.spiceboard.field.data.model.Plot
import pg.spiceboard.field.data.model.Visit
import pg.spiceboard.field.data.repo.ActivityRepository
import pg.spiceboard.field.data.repo.FarmerRepository
import pg.spiceboard.field.domain.ExtensionTopic
import pg.spiceboard.field.ui.Routes
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.components.BigButton
import pg.spiceboard.field.ui.finance.BountyCard
import pg.spiceboard.field.ui.rememberReference
import pg.spiceboard.field.ui.components.PhotoThumbnail
import pg.spiceboard.field.ui.components.SectionTitle
import pg.spiceboard.field.ui.components.SpiceTopBar
import pg.spiceboard.field.ui.components.SyncBadge
import pg.spiceboard.field.ui.components.TouchTarget
import pg.spiceboard.field.ui.formatDate
import pg.spiceboard.field.ui.formatHa
import pg.spiceboard.field.ui.labelRes

class FarmerDetailViewModel(handle: SavedStateHandle, farmers: FarmerRepository, activities: ActivityRepository) : ViewModel() {
    private val id: String = checkNotNull(handle["farmerId"])
    val farmer: Flow<Farmer?> = farmers.observe(id)
    val plots: Flow<List<Plot>> = farmers.plotsFor(id)
    val visits: Flow<List<Visit>> = activities.visitsFor(id)
}

@Composable
fun FarmerDetailScreen(onBack: () -> Unit, navigate: (String) -> Unit, farmerId: String) {
    val vm = appViewModel { c, h -> FarmerDetailViewModel(h, c.farmers, c.activities) }
    val farmer by vm.farmer.collectAsStateWithLifecycle(initialValue = null)
    val plots by vm.plots.collectAsStateWithLifecycle(initialValue = emptyList())
    val visits by vm.visits.collectAsStateWithLifecycle(initialValue = emptyList())

    Scaffold(
        topBar = {
            SpiceTopBar(farmer?.fullName ?: "", onBack) {
                IconButton(onClick = { navigate(Routes.farmerForm(farmerId)) }) {
                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit))
                }
            }
        },
    ) { padding ->
        val f = farmer
        if (f == null) {
            CircularProgressIndicator(Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    f.photo?.let {
                        PhotoThumbnail(it, 80.dp)
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(f.fullName, style = MaterialTheme.typography.titleLarge)
                        val age = f.birthYear?.toString() ?: f.ageBand?.let { stringResource(it.labelRes()) } ?: ""
                        Text("${stringResource(f.gender.labelRes())} · $age", style = MaterialTheme.typography.bodyMedium)
                        Text("${f.village}, ${f.llg}, ${f.district}", style = MaterialTheme.typography.bodyMedium)
                        f.phone?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        f.groupName?.let { Text(stringResource(R.string.farmer_group_value, it), style = MaterialTheme.typography.bodyMedium) }
                    }
                    SyncBadge(f.meta.syncStatus)
                }
            }

            // The next things an officer does with this farmer, as big buttons.
            BigButton(
                stringResource(R.string.plot_add),
                onClick = { navigate(Routes.plotForm(farmerId)) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(R.string.home_visit, Modifier.weight(1f)) { navigate(Routes.visitForm(farmerId)) }
                ActionButton(R.string.home_harvest, Modifier.weight(1f)) { navigate(Routes.harvestForm(farmerId)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(R.string.home_purchase, Modifier.weight(1f)) { navigate(Routes.purchaseForm(farmerId)) }
                ActionButton(R.string.home_inspection, Modifier.weight(1f)) { navigate(Routes.inspectionForm(farmerId)) }
            }

            BountyCard(plots.map { it.commodity }, rememberReference())

            SectionTitle(stringResource(R.string.plots_title, plots.size))
            if (plots.isEmpty()) Text(stringResource(R.string.plots_none), style = MaterialTheme.typography.bodyMedium)
            plots.forEach { plot ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${plot.name} · ${stringResource(plot.commodity.labelRes())}", style = MaterialTheme.typography.titleMedium)
                            val details = listOfNotNull(
                                plot.areaHa?.let { formatHa(it) },
                                plot.vineCount?.let { stringResource(R.string.plot_vines_value, it) },
                                plot.plantingYear?.let { stringResource(R.string.plot_planted_value, it) },
                            ).joinToString(" · ")
                            if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodyMedium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(painterResource(R.drawable.ic_gps), contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                                Text(
                                    stringResource(if (plot.latitude != null) R.string.plot_has_gps else R.string.plot_no_gps),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        SyncBadge(plot.meta.syncStatus)
                    }
                }
            }

            SectionTitle(stringResource(R.string.visits_title))
            if (visits.isEmpty()) Text(stringResource(R.string.visits_none), style = MaterialTheme.typography.bodyMedium)
            visits.forEach { v ->
                Column {
                    Text("${formatDate(v.visitDate)} · ${stringResource(v.visitType.labelRes())}", style = MaterialTheme.typography.titleMedium)
                    val topics = v.topics.mapNotNull { ExtensionTopic.fromCode(it) }.map { stringResource(it.labelRes()) }
                    if (topics.isNotEmpty()) Text(topics.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun ActionButton(label: Int, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = TouchTarget)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
    }
}
