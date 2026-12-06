@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.core.os.LocaleListCompat

private const val TOK_PISIN = "tpi"

/**
 * One tap switches English <-> Tok Pisin. AppCompat stores the choice and applies it on
 * every start (Android 8+). The button shows the language you would switch TO, in that
 * language, which is the convention people recognise.
 */
@Composable
fun LanguageToggle() {
    val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    val isTokPisin = current.startsWith(TOK_PISIN)
    TextButton(onClick = {
        val next = if (isTokPisin) "en" else TOK_PISIN
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(next))
    }) {
        Text(if (isTokPisin) "English" else "Tok Pisin", color = LocalContentColor.current, fontWeight = FontWeight.SemiBold)
    }
}
