package pg.spiceboard.field.ui.finance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pg.spiceboard.field.R
import pg.spiceboard.field.domain.BountyReason
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.LevyEstimate
import pg.spiceboard.field.domain.LevyProblem
import pg.spiceboard.field.domain.Money
import pg.spiceboard.field.domain.ReferenceData
import pg.spiceboard.field.ui.labelRes

/** Estimated export and stabilization levies on a lot, from the Board's rates (a guide only). */
@Composable
fun LevyEstimateCard(estimate: LevyEstimate) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.levy_estimate_title), style = MaterialTheme.typography.titleMedium)
            val export = estimate.exportToea
            Text(
                stringResource(
                    R.string.levy_export_value,
                    if (export != null) Money.format(export)
                    else if (LevyProblem.FOB_MISSING in estimate.problems) stringResource(R.string.levy_depends_on_fob)
                    else stringResource(R.string.levy_no_rate),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                if (estimate.stabilizationCollected) stringResource(R.string.levy_stabilization_value, Money.format(estimate.stabilizationToea))
                else stringResource(R.string.levy_stabilization_not_collected),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(stringResource(R.string.levy_estimate_hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Where a grower stands with the Spice Stabilization Fund for each spice they grow. */
@Composable
fun BountyCard(commodities: List<Commodity>, reference: ReferenceData) {
    val shown = commodities.distinct().filter { reference.priceBand(it) != null }
    if (shown.isEmpty()) return
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.bounty_title), style = MaterialTheme.typography.titleMedium)
            shown.forEach { c ->
                val band = reference.priceBand(c)!!
                val b = reference.bounty(c)
                val name = stringResource(c.labelRes())
                val rate = b.rateToeaPerKg
                Text(
                    when {
                        rate != null -> stringResource(R.string.bounty_eligible, name, Money.format(rate))
                        b.reason == BountyReason.PRICE_NOT_BELOW_FLOOR ->
                            stringResource(R.string.bounty_not_needed, name, Money.format(band.priceToea ?: 0))
                        else -> stringResource(R.string.bounty_none, name)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (rate != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Text(stringResource(R.string.bounty_hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}
