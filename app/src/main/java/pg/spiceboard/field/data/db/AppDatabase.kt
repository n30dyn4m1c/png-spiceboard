package pg.spiceboard.field.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import pg.spiceboard.field.data.dao.FarmerDao
import pg.spiceboard.field.data.dao.HarvestDao
import pg.spiceboard.field.data.dao.InspectionDao
import pg.spiceboard.field.data.dao.PlotDao
import pg.spiceboard.field.data.dao.PurchaseDao
import pg.spiceboard.field.data.dao.UserDao
import pg.spiceboard.field.data.dao.VisitDao
import pg.spiceboard.field.data.model.Farmer
import pg.spiceboard.field.data.model.Harvest
import pg.spiceboard.field.data.model.InspectionLot
import pg.spiceboard.field.data.model.Plot
import pg.spiceboard.field.data.model.Purchase
import pg.spiceboard.field.data.model.User
import pg.spiceboard.field.data.model.Visit

@Database(
    entities = [User::class, Farmer::class, Plot::class, Visit::class, Harvest::class, Purchase::class, InspectionLot::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun farmerDao(): FarmerDao
    abstract fun plotDao(): PlotDao
    abstract fun visitDao(): VisitDao
    abstract fun harvestDao(): HarvestDao
    abstract fun purchaseDao(): PurchaseDao
    abstract fun inspectionDao(): InspectionDao

    companion object {
        private const val NAME = "spiceboard_field.db"

        fun create(context: Context, keys: DatabaseKeyProvider): AppDatabase {
            System.loadLibrary("sqlcipher")
            val factory = SupportOpenHelperFactory(keys.getOrCreatePassphrase())
            return Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .openHelperFactory(factory)
                // Deliberately NO fallbackToDestructiveMigration(): a schema change must never
                // silently wipe weeks of unsynced field data. Add a Migration for every version bump.
                .build()
        }
    }
}
