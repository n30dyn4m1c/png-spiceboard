package pg.spiceboard.field.data.repo

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import pg.spiceboard.field.data.dao.ReferenceDao
import pg.spiceboard.field.data.model.ReferenceRow
import pg.spiceboard.field.domain.ReferenceData
import pg.spiceboard.field.sync.ReferenceJson

/** The Board's reference data on this phone: commodities, grade limits and (later) rates. */
class ReferenceRepository(private val dao: ReferenceDao, private val clock: () -> Long = System::currentTimeMillis) {
    val data: Flow<ReferenceData> = dao.observe(ReferenceJson.KIND).map(::decode)

    suspend fun current(): ReferenceData = decode(dao.get(ReferenceJson.KIND))

    suspend fun etag(): String? = dao.get(ReferenceJson.KIND)?.etag

    suspend fun replace(etag: String, body: String) {
        ReferenceJson.parse(body) // refuse to store something unreadable
        dao.put(ReferenceRow(ReferenceJson.KIND, etag, body, clock()))
    }

    private fun decode(row: ReferenceRow?): ReferenceData =
        row?.let { runCatching { ReferenceJson.parse(it.body) }.getOrNull() } ?: ReferenceData.DEFAULT
}
