package pg.spiceboard.field.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pg.spiceboard.field.data.model.User

@Dao
interface UserDao {
    @Upsert
    suspend fun upsert(user: User)

    @Query("SELECT * FROM users WHERE id = :id")
    suspend fun get(id: String): User?

    @Query("SELECT * FROM users WHERE active = 1 AND deleted = 0 ORDER BY display_name COLLATE NOCASE")
    fun observeActive(): Flow<List<User>>

    @Query("SELECT COUNT(*) FROM users WHERE deleted = 0")
    suspend fun count(): Int

    /** All officers, for the upload (name and role only are sent). */
    @Query("SELECT * FROM users")
    suspend fun all(): List<User>
}
