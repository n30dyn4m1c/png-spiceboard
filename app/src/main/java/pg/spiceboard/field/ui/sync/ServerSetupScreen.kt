@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.sync

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import pg.spiceboard.field.BuildConfig
import pg.spiceboard.field.R
import pg.spiceboard.field.sync.EnrollResult
import pg.spiceboard.field.sync.HttpRemoteApi
import pg.spiceboard.field.sync.ServerConfig
import pg.spiceboard.field.sync.ServerConfigStore
import pg.spiceboard.field.sync.ServerUrls
import pg.spiceboard.field.sync.SyncScheduler
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.components.BigButton
import pg.spiceboard.field.ui.components.SpiceTopBar
import pg.spiceboard.field.ui.components.TextInput
import pg.spiceboard.field.ui.components.TouchTarget

/** Problems the screen can show; mapped to strings in the composable. */
enum class ServerSetupError { BAD_URL, BAD_CODE, UNREACHABLE, SERVER }

class ServerSetupViewModel(private val store: ServerConfigStore, private val deviceId: String) : ViewModel() {
    var current by mutableStateOf(store.get())
        private set
    var url by mutableStateOf(current?.baseUrl.orEmpty())
    var code by mutableStateOf("")
    var label by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<ServerSetupError?>(null)
        private set
    var serverStatus by mutableStateOf(0)
        private set

    fun connect(onConnected: () -> Unit) {
        if (busy) return
        val base = ServerUrls.normalise(url, allowHttp = BuildConfig.DEBUG)
            ?: run { error = ServerSetupError.BAD_URL; return }
        val phoneName = label.trim().ifEmpty { "${Build.MANUFACTURER} ${Build.MODEL}".trim() }
        busy = true
        error = null
        viewModelScope.launch {
            when (val r = HttpRemoteApi.enroll(base, code, deviceId, phoneName)) {
                is EnrollResult.Enrolled -> {
                    store.save(r.config)
                    current = r.config
                    code = ""
                    onConnected()
                }
                EnrollResult.BadCode -> error = ServerSetupError.BAD_CODE
                EnrollResult.Unreachable -> error = ServerSetupError.UNREACHABLE
                is EnrollResult.ServerError -> { serverStatus = r.status; error = ServerSetupError.SERVER }
            }
            busy = false
        }
    }

    fun disconnect() {
        store.clear()
        current = null
    }
}

@Composable
fun ServerSetupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val vm = appViewModel { c, _ -> ServerSetupViewModel(c.serverConfig, c.deviceIdentity.deviceId) }
    var confirmDisconnect by remember { mutableStateOf(false) }

    Scaffold(topBar = { SpiceTopBar(stringResource(R.string.server_title), onBack = onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val current: ServerConfig? = vm.current
            if (current != null) {
                Text(
                    stringResource(R.string.server_connected, current.baseUrl, current.deviceLabel),
                    style = MaterialTheme.typography.titleMedium,
                )
                OutlinedButton(
                    onClick = { confirmDisconnect = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget),
                ) { Text(stringResource(R.string.server_disconnect)) }
                Text(stringResource(R.string.server_reconnect_hint), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(stringResource(R.string.server_intro), style = MaterialTheme.typography.bodyLarge)
            }

            TextInput(
                label = stringResource(R.string.server_url),
                value = vm.url,
                onValueChange = { vm.url = it.trim() },
                keyboardType = KeyboardType.Uri,
                capitalization = KeyboardCapitalization.None,
                required = true,
            )
            TextInput(
                label = stringResource(R.string.server_code),
                value = vm.code,
                onValueChange = { v -> vm.code = v.uppercase().filter { it.isLetterOrDigit() || it == '-' }.take(12) },
                capitalization = KeyboardCapitalization.Characters,
                required = true,
            )
            TextInput(
                label = stringResource(R.string.server_phone_name),
                value = vm.label,
                onValueChange = { vm.label = it.take(60) },
            )

            vm.error?.let { err ->
                val text = when (err) {
                    ServerSetupError.BAD_URL -> stringResource(R.string.server_err_url)
                    ServerSetupError.BAD_CODE -> stringResource(R.string.server_err_code)
                    ServerSetupError.UNREACHABLE -> stringResource(R.string.server_err_network)
                    ServerSetupError.SERVER -> stringResource(R.string.server_err_server, vm.serverStatus)
                }
                Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            BigButton(
                text = stringResource(if (vm.busy) R.string.server_busy else R.string.server_connect),
                onClick = { vm.connect { SyncScheduler.syncNow(context) } },
                enabled = !vm.busy && vm.url.isNotBlank() && vm.code.count { it.isLetterOrDigit() } >= 8,
                icon = Icons.Default.Check,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            text = { Text(stringResource(R.string.server_disconnect_confirm)) },
            confirmButton = {
                TextButton(onClick = { vm.disconnect(); confirmDisconnect = false }) {
                    Text(stringResource(R.string.server_disconnect))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
