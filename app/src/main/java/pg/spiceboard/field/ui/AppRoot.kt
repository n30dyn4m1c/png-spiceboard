@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pg.spiceboard.field.data.repo.AuthState
import pg.spiceboard.field.ui.auth.LoginScreen
import pg.spiceboard.field.ui.auth.OfficerSetupScreen

/** Auth gate: nothing behind it renders until an officer is logged in. */
@Composable
fun AppRoot() {
    val auth = LocalAppContainer.current.auth
    val state by auth.state.collectAsStateWithLifecycle()
    when (val s = state) {
        AuthState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        AuthState.NeedsSetup -> OfficerSetupScreen(firstRun = true, onDone = {}, onBack = null)
        AuthState.LoggedOut -> LoginScreen()
        is AuthState.LoggedIn -> AppNavHost(user = s.user)
    }
}
