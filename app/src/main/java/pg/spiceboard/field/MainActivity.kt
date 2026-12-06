package pg.spiceboard.field

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.CompositionLocalProvider
import pg.spiceboard.field.ui.AppRoot
import pg.spiceboard.field.ui.LocalAppContainer
import pg.spiceboard.field.ui.theme.SpiceTheme

/**
 * Single activity. It extends AppCompatActivity (not ComponentActivity) only so that
 * AppCompatDelegate.setApplicationLocales() can switch English/Tok Pisin on Android 8-12.
 */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as SpiceFieldApp).container
        setContent {
            SpiceTheme {
                CompositionLocalProvider(LocalAppContainer provides container) {
                    AppRoot()
                }
            }
        }
    }
}
