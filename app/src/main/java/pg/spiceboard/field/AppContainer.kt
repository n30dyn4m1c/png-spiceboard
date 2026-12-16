package pg.spiceboard.field

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import pg.spiceboard.field.data.db.AppDatabase
import pg.spiceboard.field.data.db.DatabaseKeyProvider
import pg.spiceboard.field.data.repo.ActivityRepository
import pg.spiceboard.field.data.repo.AuthRepository
import pg.spiceboard.field.data.repo.EnforcementRepository
import pg.spiceboard.field.data.repo.FarmerRepository
import pg.spiceboard.field.data.repo.RecordStamper
import pg.spiceboard.field.data.repo.ReferenceRepository
import pg.spiceboard.field.data.repo.TradeRepository
import pg.spiceboard.field.device.DeviceIdentity
import pg.spiceboard.field.device.LocationService
import pg.spiceboard.field.device.PhotoStore
import pg.spiceboard.field.sync.HttpRemoteApi
import pg.spiceboard.field.sync.ServerConfigStore
import pg.spiceboard.field.sync.SyncRepository

/**
 * Hand-written dependency container. A DI framework (Hilt) adds build time, generated code
 * and method count for little gain at this size; swap in Hilt if the app grows past ~15
 * screens. Everything is lazy so cold start only pays for what the first screen uses.
 */
class AppContainer(app: Application) {
    private val prefs = app.getSharedPreferences("spiceboard_prefs", Context.MODE_PRIVATE)
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val deviceIdentity = DeviceIdentity(prefs)

    val database: AppDatabase by lazy { AppDatabase.create(app, DatabaseKeyProvider(prefs)) }

    val auth: AuthRepository by lazy {
        AuthRepository(database.userDao(), prefs, deviceIdentity.deviceId, appScope)
    }
    val stamper: RecordStamper by lazy { RecordStamper(deviceIdentity.deviceId, auth) }

    val farmers: FarmerRepository by lazy { FarmerRepository(database.farmerDao(), database.plotDao()) }
    val activities: ActivityRepository by lazy { ActivityRepository(database.visitDao(), database.harvestDao()) }
    val trade: TradeRepository by lazy { TradeRepository(database.purchaseDao(), database.inspectionDao()) }
    val serverConfig = ServerConfigStore(prefs)
    val enforcement: EnforcementRepository by lazy { EnforcementRepository(database) }
    val reference: ReferenceRepository by lazy { ReferenceRepository(database.referenceDao()) }
    val sync: SyncRepository by lazy { SyncRepository(database, HttpRemoteApi(serverConfig), prefs, reference) }

    val location: LocationService by lazy { LocationService(app) }
    val photos: PhotoStore by lazy { PhotoStore(app) }
}
