// /android/app/src/main/java/pt/radarflip/app/ui/viewmodel/SettingsViewModel.kt
package pt.radarflip.app.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.radarflip.app.data.preferences.SettingsRepository
import pt.radarflip.app.data.repository.DealRepository
import pt.radarflip.app.worker.AlertScheduler
import pt.radarflip.app.worker.NotificationHelper

data class SettingsUiState(
    val serverUrl: String = "http://192.168.1.100:8000",
    val apiKey: String = "",
    val alertsEnabled: Boolean = false,
    val alertMaxBudget: String = "50",
    val alertMinProfit: String = "15",
    val alertEuOnly: Boolean = true,
    val alertIntervalMinutes: Long = 30L,
    val isTestingConnection: Boolean = false,
    val connectionOk: Boolean? = null,
    val connectionStatusMessage: String = "",
    val savedFeedback: String? = null,
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val dealRepository: DealRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val snapshot = settingsRepository.getSnapshot()
            _uiState.update {
                it.copy(
                    serverUrl = snapshot.serverUrl,
                    apiKey = snapshot.apiKey,
                    alertsEnabled = snapshot.alertsEnabled,
                    alertMaxBudget = snapshot.alertMaxBudgetEur.toInt().toString(),
                    alertMinProfit = snapshot.alertMinProfitEur.toInt().toString(),
                    alertEuOnly = snapshot.alertEuOnly,
                    alertIntervalMinutes = snapshot.alertIntervalMinutes,
                )
            }
        }
    }

    fun updateServerUrl(v: String) = _uiState.update { it.copy(serverUrl = v) }
    fun updateApiKey(v: String) = _uiState.update { it.copy(apiKey = v) }
    fun updateAlertsEnabled(v: Boolean) = _uiState.update { it.copy(alertsEnabled = v) }
    fun updateAlertMaxBudget(v: String) = _uiState.update { it.copy(alertMaxBudget = v) }
    fun updateAlertMinProfit(v: String) = _uiState.update { it.copy(alertMinProfit = v) }
    fun updateAlertEuOnly(v: Boolean) = _uiState.update { it.copy(alertEuOnly = v) }
    fun updateAlertInterval(minutes: Long) = _uiState.update { it.copy(alertIntervalMinutes = minutes) }
    fun clearFeedback() = _uiState.update { it.copy(savedFeedback = null) }

    fun saveAllSettings(context: Context) {
        val state = _uiState.value
        val maxBudget = state.alertMaxBudget.replace(",", ".").toDoubleOrNull() ?: 50.0
        val minProfit = state.alertMinProfit.replace(",", ".").toDoubleOrNull() ?: 15.0

        viewModelScope.launch {
            settingsRepository.updateConnection(state.serverUrl, state.apiKey)
            settingsRepository.updateAlertSettings(
                enabled = state.alertsEnabled,
                maxBudgetEur = maxBudget,
                minProfitEur = minProfit,
                euOnly = state.alertEuOnly,
                intervalMinutes = state.alertIntervalMinutes,
            )
            val updated = settingsRepository.getSnapshot()
            AlertScheduler.syncWithSettings(context.applicationContext, updated)
            _uiState.update {
                it.copy(
                    serverUrl = updated.serverUrl,
                    savedFeedback = "Definições guardadas e WorkManager sincronizado.",
                )
            }
        }
    }

    fun testConnection(context: Context) {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTestingConnection = true,
                    connectionOk = null,
                    connectionStatusMessage = "A testar ligação ao servidor...",
                )
            }
            settingsRepository.updateConnection(state.serverUrl, state.apiKey)
            dealRepository.checkHealth().fold(
                onSuccess = { (health, latencyMs) ->
                    val statusText =
                        "Ligado (${latencyMs} ms) · v${health.version} · " +
                            "${health.activeDealsCount} negócios ativos (${health.greenDealsCount} VERDES)"
                    _uiState.update {
                        it.copy(
                            isTestingConnection = false,
                            connectionOk = true,
                            connectionStatusMessage = statusText,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isTestingConnection = false,
                            connectionOk = false,
                            connectionStatusMessage = err.message ?: "Erro de ligação desconhecido.",
                        )
                    }
                },
            )
            val updated = settingsRepository.getSnapshot()
            AlertScheduler.syncWithSettings(context.applicationContext, updated)
        }
    }

    fun sendTestNotification(context: Context) {
        val sent = NotificationHelper.showTestNotification(context)
        _uiState.update {
            it.copy(
                savedFeedback = if (sent) {
                    "Notificação de teste enviada para o telemóvel."
                } else {
                    "Sem permissão de notificações. Toca em 'Autorizar Notificações' primeiro."
                },
            )
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val dealRepository: DealRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(settingsRepository, dealRepository) as T
        }
    }
}
