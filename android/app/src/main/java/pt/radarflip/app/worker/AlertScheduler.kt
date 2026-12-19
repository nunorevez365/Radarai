// /android/app/src/main/java/pt/radarflip/app/worker/AlertScheduler.kt
package pt.radarflip.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import pt.radarflip.app.data.preferences.AppSettings
import java.util.concurrent.TimeUnit

object AlertScheduler {

    private const val UNIQUE_WORK_NAME = "radarflip_green_deals_polling"

    fun syncWithSettings(context: Context, settings: AppSettings) {
        val workManager = WorkManager.getInstance(context)
        if (!settings.alertsEnabled) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        val interval = settings.alertIntervalMinutes.coerceIn(15L, 60L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<DealAlertWorker>(interval, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }
}
