// /android/app/src/main/java/pt/radarflip/app/worker/DealAlertWorker.kt
package pt.radarflip.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import pt.radarflip.app.RadarFlipApplication

class DealAlertWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? RadarFlipApplication ?: return Result.failure()
        val settingsRepo = app.container.settingsRepository
        val api = app.container.api

        val settings = settingsRepo.getSnapshot()
        if (!settings.alertsEnabled) {
            return Result.success()
        }
        if (settings.apiKey.isBlank()) {
            return Result.success()
        }

        return try {
            val response = api.getLatestAlerts(
                sinceTimestamp = settings.lastAlertCheckIso.ifBlank { null },
                maxBudget = settings.alertMaxBudgetEur,
                minProfit = settings.alertMinProfitEur,
                euOnly = settings.alertEuOnly,
            )

            for (deal in response.alerts.take(4)) {
                NotificationHelper.showDealAlert(
                    context = applicationContext,
                    notificationId = 2000 + deal.id,
                    modelName = deal.normalizedModel,
                    buyCostEur = deal.totalCostEur,
                    netProfitEur = deal.netProfitEur,
                    roiPercent = deal.roiPercent,
                    storeName = deal.storeName,
                )
            }

            if (response.serverTime.isNotBlank()) {
                settingsRepo.updateLastAlertCheckIso(response.serverTime)
            }

            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
