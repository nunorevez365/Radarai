// /android/app/src/main/java/pt/radarflip/app/data/preferences/SettingsRepository.kt
package pt.radarflip.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "radarflip_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val USE_CUSTOM_SERVER = booleanPreferencesKey("use_custom_server")
        val SERVER_URL = stringPreferencesKey("server_url")
        val API_KEY = stringPreferencesKey("api_key")
        val ALERTS_ENABLED = booleanPreferencesKey("alerts_enabled")
        val ALERT_MAX_BUDGET = doublePreferencesKey("alert_max_budget_eur")
        val ALERT_MIN_PROFIT = doublePreferencesKey("alert_min_profit_eur")
        val ALERT_EU_ONLY = booleanPreferencesKey("alert_eu_only")
        val ALERT_INTERVAL_MIN = longPreferencesKey("alert_interval_minutes")
        val LAST_ALERT_CHECK_ISO = stringPreferencesKey("last_alert_check_iso")
        val DEFAULT_LOW_CAPITAL_BUDGET = doublePreferencesKey("default_low_capital_budget_eur")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            useCustomServer = prefs[Keys.USE_CUSTOM_SERVER] ?: false,
            serverUrl = prefs[Keys.SERVER_URL] ?: "",
            apiKey = prefs[Keys.API_KEY] ?: "",
            alertsEnabled = prefs[Keys.ALERTS_ENABLED] ?: false,
            alertMaxBudgetEur = prefs[Keys.ALERT_MAX_BUDGET] ?: 35.0,
            alertMinProfitEur = prefs[Keys.ALERT_MIN_PROFIT] ?: 8.0,
            alertEuOnly = prefs[Keys.ALERT_EU_ONLY] ?: false,
            alertIntervalMinutes = prefs[Keys.ALERT_INTERVAL_MIN] ?: 30L,
            lastAlertCheckIso = prefs[Keys.LAST_ALERT_CHECK_ISO] ?: "",
            defaultLowCapitalBudgetEur = prefs[Keys.DEFAULT_LOW_CAPITAL_BUDGET] ?: 35.0,
        )
    }

    val currentSettings: StateFlow<AppSettings> = settingsFlow.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = AppSettings(),
    )

    suspend fun getSnapshot(): AppSettings = settingsFlow.first()

    suspend fun updateConnection(
        useCustomServer: Boolean,
        serverUrl: String,
        apiKey: String,
    ) {
        val normalizedUrl = if (serverUrl.isBlank()) "" else normalizeServerUrl(serverUrl)
        context.dataStore.edit { prefs ->
            prefs[Keys.USE_CUSTOM_SERVER] = useCustomServer
            prefs[Keys.SERVER_URL] = normalizedUrl
            prefs[Keys.API_KEY] = apiKey.trim()
        }
    }

    suspend fun updateAlertSettings(
        enabled: Boolean,
        maxBudgetEur: Double,
        minProfitEur: Double,
        euOnly: Boolean,
        intervalMinutes: Long,
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ALERTS_ENABLED] = enabled
            prefs[Keys.ALERT_MAX_BUDGET] = maxBudgetEur.coerceAtLeast(5.0)
            prefs[Keys.ALERT_MIN_PROFIT] = minProfitEur.coerceAtLeast(4.0)
            prefs[Keys.ALERT_EU_ONLY] = euOnly
            prefs[Keys.ALERT_INTERVAL_MIN] = intervalMinutes.coerceIn(15L, 60L)
        }
    }

    suspend fun updateLastAlertCheckIso(isoTimestamp: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_ALERT_CHECK_ISO] = isoTimestamp
        }
    }

    companion object {
        fun normalizeServerUrl(raw: String): String {
            var trimmed = raw.trim().removeSuffix("/")
            if (trimmed.isEmpty()) return ""
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed = "https://$trimmed"
            }
            return trimmed
        }
    }
}
