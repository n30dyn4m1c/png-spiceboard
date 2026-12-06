@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package pg.spiceboard.field.ui.records

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pg.spiceboard.field.R
import pg.spiceboard.field.domain.ExtensionTopic
import pg.spiceboard.field.domain.Money
import pg.spiceboard.field.domain.SyncStatus
import pg.spiceboard.field.ui.LocalAppContainer
import pg.spiceboard.field.ui.components.SpiceTopBar
import pg.spiceboard.field.ui.components.SyncBadge
import pg.spiceboard.field.ui.components.TouchTarget
import pg.spiceboard.field.ui.formatDate
import pg.spiceboard.field.ui.formatKg
import pg.spiceboard.field.ui.labelRes

private enum class RecordTab(val label: Int) {
    VISITS(R.string.home_visit), HARVESTS(R.string.home_harvest),
    PURCHASES(R.string.home_purchase), INSPECTIONS(R.string.home_inspection),
}

/** One row in any list: what, when, details, sync state. */
private data class Row3(
    val id: String,
    val title: String,
    val subtitle: String,
    val status: SyncStatus,
    val farmerId: String?,
)

/** Recent records on this phone, so officers can check what they captured today. Read-only in Phase 1. */
@Composable
fun RecordsScreen(onBack: () -> Unit, onOpenFarmer: (String) -> Unit) {
    val c = LocalAppContainer.current
    var tab by rememberSaveable { mutableStateOf(RecordTab.VISITS) }

    Scaffold(topBar = { SpiceTopBar(stringResource(R.string.home_records), onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                RecordTab.entries.forEach { t ->
                    FilterChip(
                        selected = t == tab,
                        onClick = { tab = t },
                        label = { Text(stringResource(t.label)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            val rows: List<Row3> = when (tab) {
                RecordTab.VISITS -> {
                    val items by (remember { c.activities.recentVisits() }).collectAsStateWithLifecycle(initialValue = emptyList())
                    items.map { v ->
                        val topics = v.visit.topics.mapNotNull { ExtensionTopic.fromCode(it) }.map { stringResource(it.labelRes()) }
                        Row3(
                            v.visit.id,
                            "${formatDate(v.visit.visitDate)} · ${v.farmerName ?: v.visit.groupName.orEmpty()}",
                            "${stringResource(v.visit.visitType.labelRes())}: ${topics.joinToString(", ")}",
                            v.visit.meta.syncStatus, v.visit.farmerId,
                        )
                    }
                }
                RecordTab.HARVESTS -> {
                    val items by (remember { c.activities.recentHarvests() }).collectAsStateWithLifecycle(initialValue = emptyList())
                    items.map { h ->
                        Row3(
                            h.harvest.id,
                            "${formatDate(h.harvest.harvestDate)} · ${h.farmerName.orEmpty()}",
                            "${stringResource(h.harvest.commodity.labelRes())} (${stringResource(h.harvest.form.labelRes())}) · ${formatKg(h.harvest.quantityKg)}",
                            h.harvest.meta.syncStatus, h.harvest.farmerId,
                        )
                    }
                }
                RecordTab.PURCHASES -> {
                    val items by (remember { c.trade.recentPurchases() }).collectAsStateWithLifecycle(initialValue = emptyList())
                    items.map { p ->
                        Row3(
                            p.id,
                            "${formatDate(p.purchaseDate)} · ${p.sellerName}",
                            "${formatKg(p.quantityKg)} × ${Money.format(p.pricePerKgToea)} = ${Money.format(p.totalToea)} · ${p.buyerName}",
                            p.meta.syncStatus, p.farmerId,
                        )
                    }
                }
                RecordTab.INSPECTIONS -> {
                    val items by (remember { c.trade.recentInspections() }).collectAsStateWithLifecycle(initialValue = emptyList())
                    items.map { i ->
                        Row3(
                            i.id,
                            "${i.lotCode} · ${stringResource(i.grade.labelRes())}",
                            "${formatDate(i.inspectionDate)} · ${i.sellerName.orEmpty()} · ${i.moisturePct?.let { "$it%" } ?: ""}",
                            i.meta.syncStatus, i.farmerId,
                        )
                    }
                }
            }
            if (rows.isEmpty()) Text(stringResource(R.string.records_none), modifier = Modifier.padding(top = 24.dp))
            LazyColumn(Modifier.fillMaxSize()) {
                items(rows, key = { it.id }) { row ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = TouchTarget)
                            .then(if (row.farmerId != null) Modifier.clickable { onOpenFarmer(row.farmerId) } else Modifier)
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(row.title, style = MaterialTheme.typography.titleMedium)
                            Text(row.subtitle, style = MaterialTheme.typography.bodyMedium)
                        }
                        SyncBadge(row.status)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
