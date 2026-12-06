package pg.spiceboard.field.data.repo

import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import pg.spiceboard.field.data.dao.UserDao
import pg.spiceboard.field.data.model.RecordMeta
import pg.spiceboard.field.data.model.User
import pg.spiceboard.field.domain.PinHasher
import pg.spiceboard.field.domain.UserRole
import java.util.UUID

sealed interface AuthState {
    data object Loading : AuthState
    /** First launch on this phone: no officer exists yet. */
    data object NeedsSetup : AuthState
    data object LoggedOut : AuthState
    data class LoggedIn(val user: User) : AuthState
}

/**
 * Local, offline login. Several officers can share one phone; each has their own PIN and
 * every record is stamped with the officer's user ID.
 *
 * The session is persisted so that if Android kills the app while the camera is open (common
 * on 2 GB phones) the officer returns to their half-filled form instead of the login screen.
 */
class AuthRepository(
    private val userDao: UserDao,
    private val prefs: SharedPreferences,
    private val deviceId: String,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state

    init {
        scope.launch { restore() }
    }

    val activeUsers: Flow<List<User>> get() = userDao.observeActive()

    fun currentUser(): User? = (state.value as? AuthState.LoggedIn)?.user

    fun requireUserId(): String = currentUser()?.id ?: error("No officer is logged in")

    private suspend fun restore() {
        if (userDao.count() == 0) {
            _state.value = AuthState.NeedsSetup
            return
        }
        val id = prefs.getString(KEY_SESSION_USER, null)
        val startedAt = prefs.getLong(KEY_SESSION_STARTED, 0L)
        val user = id?.let { userDao.get(it) }
        _state.value = if (user != null && user.active && clock() - startedAt < SESSION_MAX_MS) {
            AuthState.LoggedIn(user)
        } else {
            AuthState.LoggedOut
        }
    }

    /** Creates an officer. The very first officer on a phone is logged in straight away. */
    suspend fun createUser(name: String, role: UserRole, pin: String): User {
        val isFirst = userDao.count() == 0
        val id = UUID.randomUUID().toString()
        val now = clock()
        val creator = currentUser()?.id ?: id
        val user = User(
            id = id, displayName = name.trim(), role = role, pinHash = PinHasher.hash(pin),
            meta = RecordMeta(
                createdBy = creator, deviceId = deviceId, createdAt = now,
                updatedAt = now, updatedBy = creator,
            ),
        )
        userDao.upsert(user)
        if (isFirst) startSession(user)
        return user
    }

    /** PBKDF2 is CPU-bound; call from a background dispatcher. */
    suspend fun login(userId: String, pin: String): Boolean {
        val user = userDao.get(userId) ?: return false
        if (!user.active || !PinHasher.verify(pin, user.pinHash)) return false
        startSession(user)
        return true
    }

    fun logout() {
        prefs.edit().remove(KEY_SESSION_USER).remove(KEY_SESSION_STARTED).apply()
        _state.value = AuthState.LoggedOut
    }

    private fun startSession(user: User) {
        prefs.edit().putString(KEY_SESSION_USER, user.id).putLong(KEY_SESSION_STARTED, clock()).apply()
        _state.value = AuthState.LoggedIn(user)
    }

    private companion object {
        const val KEY_SESSION_USER = "session_user_id"
        const val KEY_SESSION_STARTED = "session_started_at"
        /** One field day. After that the PIN is asked again. */
        const val SESSION_MAX_MS = 12L * 60 * 60 * 1000
    }
}
