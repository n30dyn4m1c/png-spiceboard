package pg.spiceboard.field.data.db

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Checks every Room migration without a device: builds each old version's database from the
 * schema Room exported (app/schemas/.../N.json), fills it with a row per table, replays
 * MigrationSql, and compares the result with the next exported schema, the same checks Room
 * makes when it opens a migrated database (columns, types, NOT NULL, primary keys, indexes).
 */
class MigrationSqlTest {
    private val schemaDir = listOf(
        File("schemas/pg.spiceboard.field.data.db.AppDatabase"),
        File("app/schemas/pg.spiceboard.field.data.db.AppDatabase"),
    ).first { it.isDirectory }

    private fun schema(version: Int): JSONObject =
        JSONObject(File(schemaDir, "$version.json").readText()).getJSONObject("database")

    private fun Connection.exec(sql: String) = createStatement().use { it.execute(sql) }

    private fun create(version: Int): Connection {
        val conn = DriverManager.getConnection("jdbc:sqlite::memory:")
        val entities = schema(version).getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val table = e.getString("tableName")
            conn.exec(e.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = e.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                conn.exec(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        return conn
    }

    private data class Column(val name: String, val type: String, val notNull: Boolean, val pk: Int)

    private fun Connection.columns(table: String): Set<Column> = createStatement().use { st ->
        st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
            buildSet { while (rs.next()) add(Column(rs.getString("name"), rs.getString("type").uppercase(), rs.getInt("notnull") == 1, rs.getInt("pk"))) }
        }
    }

    private fun Connection.indexes(table: String): Set<String> = createStatement().use { st ->
        st.executeQuery("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = '$table' AND sql IS NOT NULL").use { rs ->
            buildSet { while (rs.next()) add(rs.getString(1)) }
        }
    }

    private fun Connection.indexColumns(index: String): List<String> = createStatement().use { st ->
        st.executeQuery("PRAGMA index_info(`$index`)").use { rs -> buildList { while (rs.next()) add(rs.getString("name")) } }
    }

    private fun Connection.tables(): Set<String> = createStatement().use { st ->
        st.executeQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'room_%'").use { rs ->
            buildSet { while (rs.next()) add(rs.getString(1)) }
        }
    }

    /** What Room expects for [version], from its exported schema. */
    private fun expected(version: Int): Map<String, Pair<Set<Column>, Map<String, List<String>>>> {
        val conn = create(version)
        return conn.use { c -> c.tables().associateWith { t -> c.columns(t) to c.indexes(t).associateWith { c.indexColumns(it) } } }
    }

    /** One dummy row per table, so migrations are tested on data, not only on empty tables. */
    private fun fill(conn: Connection) {
        for (table in conn.tables()) {
            val cols = conn.columns(table)
            val names = cols.joinToString(", ") { "`${it.name}`" }
            val values = cols.joinToString(", ") { if (it.type == "TEXT") "'${it.name}-x'" else "1" }
            conn.exec("INSERT INTO `$table` ($names) VALUES ($values)")
        }
    }

    @Test fun latestSchemaIsExported() {
        assertTrue("Build once so Room exports ${MigrationSql.LATEST}.json", File(schemaDir, "${MigrationSql.LATEST}.json").isFile)
        assertEquals(MigrationSql.LATEST, schema(MigrationSql.LATEST).getInt("version"))
    }

    @Test fun everyStepProducesTheNextExportedSchemaAndKeepsData() {
        for (from in 1 until MigrationSql.LATEST) {
            val steps = MigrationSql.STEPS[from] ?: error("No migration from version $from")
            create(from).use { conn ->
                fill(conn)
                val before = conn.tables().associateWith { t ->
                    conn.createStatement().use { st -> st.executeQuery("SELECT COUNT(*) FROM `$t`").use { it.next(); it.getInt(1) } }
                }
                steps.forEach { conn.exec(it) }
                val want = expected(from + 1)
                assertEquals("tables after $from -> ${from + 1}", want.keys, conn.tables())
                for ((table, spec) in want) {
                    assertEquals("columns of $table at ${from + 1}", spec.first, conn.columns(table))
                    assertEquals("indexes of $table at ${from + 1}", spec.second, conn.indexes(table).associateWith { conn.indexColumns(it) })
                }
                for ((table, count) in before) {
                    val after = conn.createStatement().use { st -> st.executeQuery("SELECT COUNT(*) FROM `$table`").use { it.next(); it.getInt(1) } }
                    assertEquals("rows kept in $table", count, after)
                }
            }
        }
    }
}
