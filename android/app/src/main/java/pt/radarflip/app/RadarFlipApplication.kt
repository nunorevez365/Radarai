// /android/app/src/main/java/pt/radarflip/app/RadarFlipApplication.kt
package pt.radarflip.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import pt.radarflip.app.di.AppContainer
import pt.radarflip.app.worker.AlertScheduler
import pt.radarflip.app.worker.NotificationHelper

class RadarFlipApplication : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannel(this)

        appScope.launch {
            val settings = container.settingsRepository.getSnapshot()
            AlertScheduler.syncWithSettings(this@RadarFlipApplication, settings)
        }
    }
}
