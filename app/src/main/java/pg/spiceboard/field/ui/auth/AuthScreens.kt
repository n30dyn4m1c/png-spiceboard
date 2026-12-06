@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package pg.spiceboard.field.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pg.spiceboard.field.R
import pg.spiceboard.field.data.model.User
import pg.spiceboard.field.data.repo.AuthRepository
import pg.spiceboard.field.domain.UserRole
import pg.spiceboard.field.domain.ValidationError
import pg.spiceboard.field.domain.Validators
import pg.spiceboard.field.domain.validate
import pg.spiceboard.field.ui.LanguageToggle
import pg.spiceboard.field.ui.appViewModel
import pg.spiceboard.field.ui.components.BigButton
import pg.spiceboard.field.ui.components.ChoiceChips
import pg.spiceboard.field.ui.components.ErrorLine
import pg.spiceboard.field.ui.components.SpiceTopBar
import pg.spiceboard.field.ui.components.TextInput
import pg.spiceboard.field.ui.labelRes

// ---------- Login ----------

class LoginViewModel(private val auth: AuthRepository) : ViewModel() {
    val users = auth.activeUsers
    var selectedId by mutableStateOf<String?>(null)
    var pin by mutableStateOf("")
    var error by mutableStateOf<ValidationError?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private var failures = 0
    var lockedUntil by mutableLongStateOf(0L)
        private set

    fun login() {
        val id = selectedId ?: run { error = ValidationError.SELECT_ONE; return }
        if (System.currentTimeMillis() < lockedUntil || busy) return
        busy = true
        viewModelScope.launch {
            val ok = withContext(Dispatchers.Default) { auth.login(id, pin) }
            busy = false
            if (!ok) {
                failures++
                pin = ""
                error = ValidationError.PIN_WRONG
                // Slow down guessing: 30 s pause after every 5 wrong PINs.
                if (failures % 5 == 0) lockedUntil = System.currentTimeMillis() + 30_000
            }
        }
    }
}

@Composable
fun LoginScreen() {
    val vm = appViewModel { c, _ -> LoginViewModel(c.auth) }
    val users by vm.users.collectAsStateWithLifecycle(initialValue = emptyList<User>())
    var secondsLeft by remember { mutableIntStateOf(0) }
    LaunchedEffect(vm.lockedUntil) {
        while (System.currentTimeMillis() < vm.lockedUntil) {
            secondsLeft = ((vm.lockedUntil - System.currentTimeMillis()) / 1000).toInt() + 1
            delay(1000)
        }
        secondsLeft = 0
    }
    LaunchedEffect(users) {
        if (vm.selectedId == null && users.size == 1) vm.selectedId = users.first().id
    }

    Scaffold(topBar = { SpiceTopBar(stringResource(R.string.app_name), actions = { LanguageToggle() }) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.login_title), style = MaterialTheme.typography.headlineSmall)
            ChoiceChips(
                label = stringResource(R.string.login_who),
                options = users,
                selected = users.firstOrNull { it.id == vm.selectedId },
                onSelect = { vm.selectedId = it.id },
                optionLabel = { it.displayName },
            )
            TextInput(
                label = stringResource(R.string.login_pin),
                value = vm.pin,
                onValueChange = { v -> vm.pin = v.filter(Char::isDigit).take(8) },
                keyboardType = KeyboardType.NumberPassword,
                isPassword = true,
            )
            ErrorLine(vm.error)
            if (secondsLeft > 0) Text(stringResource(R.string.login_locked, secondsLeft), color = MaterialTheme.colorScheme.error)
            BigButton(
                text = stringResource(R.string.login_button),
                onClick = vm::login,
                enabled = !vm.busy && secondsLeft == 0 && vm.pin.length >= 4,
                icon = Icons.Default.Lock,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.login_forgot_hint), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// ---------- Officer setup (first run, or "add officer" from the home menu) ----------

class OfficerSetupViewModel(private val auth: AuthRepository) : ViewModel() {
    var name by mutableStateOf("")
    var role by mutableStateOf<UserRole?>(UserRole.EXTENSION_OFFICER)
    var pin by mutableStateOf("")
    var pin2 by mutableStateOf("")
    var errors by mutableStateOf<Map<String, ValidationError>>(emptyMap())
        private set
    var done by mutableStateOf(false)
        private set
    private var busy = false

    fun save() {
        val e = validate {
            check("name", Validators.required(name))
            check("role", Validators.requiredChoice(role))
            check("pin", Validators.pin(pin))
            check("pin2", if (pin != pin2) ValidationError.PIN_MISMATCH else null)
        }
        errors = e
        if (e.isNotEmpty() || busy) return
        busy = true
        viewModelScope.launch {
            withContext(Dispatchers.Default) { auth.createUser(name, role!!, pin) }
            done = true
        }
    }
}

@Composable
fun OfficerSetupScreen(firstRun: Boolean, onDone: () -> Unit, onBack: (() -> Unit)?) {
    val vm = appViewModel { c, _ -> OfficerSetupViewModel(c.auth) }
    LaunchedEffect(vm.done) { if (vm.done) onDone() }

    Scaffold(
        topBar = {
            SpiceTopBar(
                stringResource(if (firstRun) R.string.setup_title_first else R.string.setup_title_add),
                onBack = onBack,
                actions = { if (firstRun) LanguageToggle() },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (firstRun) Text(stringResource(R.string.setup_intro), style = MaterialTheme.typography.bodyLarge)
            TextInput(
                stringResource(R.string.setup_name), vm.name, { vm.name = it },
                error = vm.errors["name"], required = true, capitalization = KeyboardCapitalization.Words,
            )
            ChoiceChips(
                label = stringResource(R.string.setup_role),
                options = UserRole.entries,
                selected = vm.role,
                onSelect = { vm.role = it },
                optionLabel = { stringResource(it.labelRes()) },
                error = vm.errors["role"],
                required = true,
            )
            TextInput(
                stringResource(R.string.setup_pin), vm.pin, { v -> vm.pin = v.filter(Char::isDigit).take(8) },
                error = vm.errors["pin"], required = true, keyboardType = KeyboardType.NumberPassword, isPassword = true,
            )
            TextInput(
                stringResource(R.string.setup_pin_again), vm.pin2, { v -> vm.pin2 = v.filter(Char::isDigit).take(8) },
                error = vm.errors["pin2"], required = true, keyboardType = KeyboardType.NumberPassword, isPassword = true,
            )
            BigButton(stringResource(R.string.action_save), onClick = vm::save, modifier = Modifier.fillMaxWidth())
        }
    }
}
