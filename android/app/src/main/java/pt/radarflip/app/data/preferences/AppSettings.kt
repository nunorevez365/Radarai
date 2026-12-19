// /android/app/src/main/java/pt/radarflip/app/data/preferences/AppSettings.kt
package pt.radarflip.app.data.preferences

data class AppSettings(
    val serverUrl: String = "https://ais-pre-g74b6pi6msq5o2ok43vzkj-155760453712.europe-west1.run.app",
    val apiKey: String = "",
    val alertsEnabled: Boolean = false,
    val alertMaxBudgetEur: Double = 35.0,
    val alertMinProfitEur: Double = 12.0,
    val alertEuOnly: Boolean = true,
    val alertIntervalMinutes: Long = 30L,
    val lastAlertCheckIso: String = "",
    val defaultLowCapitalBudgetEur: Double = 50.0,
)
