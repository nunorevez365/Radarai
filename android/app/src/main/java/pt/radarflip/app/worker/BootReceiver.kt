// /android/app/src/main/java/pt/radarflip/app/worker/BootReceiver.kt
package pt.radarflip.app.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import pt.radarflip.app.data.preferences.SettingsRepository

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = SettingsRepository(context.applicationContext)
                val settings = repo.getSnapshot()
                AlertScheduler.syncWithSettings(context.applicationContext, settings)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
