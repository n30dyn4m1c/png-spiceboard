package pg.spiceboard.field

import android.app.Application
import pg.spiceboard.field.sync.SyncScheduler

class SpiceFieldApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        SyncScheduler.schedulePeriodic(this)
    }
}
