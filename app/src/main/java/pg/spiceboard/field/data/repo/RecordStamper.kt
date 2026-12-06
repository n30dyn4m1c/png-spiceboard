package pg.spiceboard.field.data.repo

import pg.spiceboard.field.data.model.RecordMeta
import java.util.UUID

/**
 * Creates the audit/sync columns for new and edited records, so ViewModels never have to
 * remember which user, device or clock to use.
 */
class RecordStamper(
    private val deviceId: String,
    private val auth: AuthRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun newId(): String = UUID.randomUUID().toString()

    fun now(): Long = clock()

    fun newMeta(): RecordMeta {
        val userId = auth.requireUserId()
        val now = clock()
        return RecordMeta(
            createdBy = userId, deviceId = deviceId, createdAt = now,
            updatedAt = now, updatedBy = userId,
        )
    }

    fun touch(meta: RecordMeta): RecordMeta = meta.touched(auth.requireUserId(), clock())
}
