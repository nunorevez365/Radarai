// /android/app/src/main/java/pt/radarflip/app/data/preferences/AppSettings.kt
package pt.radarflip.app.data.preferences

data class AppSettings(
    val useCustomServer: Boolean = false,
    val serverUrl: String = "",
    val apiKey: String = "",
    val alertsEnabled: Boolean = false,
    val alertMaxBudgetEur: Double = 35.0,
    val alertMinProfitEur: Double = 8.0,
    val alertEuOnly: Boolean = false,
    val alertIntervalMinutes: Long = 30L,
    val lastAlertCheckIso: String = "",
    val defaultLowCapitalBudgetEur: Double = 35.0,
)
