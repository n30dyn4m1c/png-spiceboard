@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pg.spiceboard.field.R
import pg.spiceboard.field.domain.SyncStatus
import pg.spiceboard.field.ui.theme.PendingAmber
import pg.spiceboard.field.ui.theme.PoorRed
import pg.spiceboard.field.ui.theme.SyncedGreen

/** Text badge (not colour alone) so it is readable for colour-blind users and in glare. */
@Composable
fun SyncBadge(status: SyncStatus, modifier: Modifier = Modifier) {
    val (color, label) = when (status) {
        SyncStatus.PENDING -> PendingAmber to R.string.sync_badge_pending
        SyncStatus.SYNCED -> SyncedGreen to R.string.sync_badge_synced
        SyncStatus.CONFLICT -> PoorRed to R.string.sync_badge_conflict
    }
    Text(
        stringResource(label),
        color = Color.White,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier
            .background(color, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}
