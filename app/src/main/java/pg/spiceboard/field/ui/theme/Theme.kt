@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/*
 * One high-contrast light theme only: dark themes wash out in direct tropical sun, and a
 * single theme halves the UI testing. Text is one step larger than Material defaults
 * because phones are often used at arm's length, outdoors, by people who need glasses.
 */
val SpiceGreen = Color(0xFF2E6B30)
val VanillaBrown = Color(0xFF5D4037)
val SyncedGreen = Color(0xFF2E7D32)
val PendingAmber = Color(0xFFB26A00)
val PoorRed = Color(0xFFB3261E)

private val colors = lightColorScheme(
    primary = SpiceGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8EBC0),
    onPrimaryContainer = Color(0xFF002106),
    secondary = VanillaBrown,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDBCF),
    onSecondaryContainer = Color(0xFF2C150D),
    background = Color(0xFFFFFBF6),
    onBackground = Color(0xFF1C1B18),
    surface = Color(0xFFFFFBF6),
    onSurface = Color(0xFF1C1B18),
    surfaceVariant = Color(0xFFEDE6DB),
    onSurfaceVariant = Color(0xFF4A463F),
    error = PoorRed,
)

private val base = Typography()
private val typography = Typography(
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 18.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    labelLarge = base.labelLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun SpiceTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
