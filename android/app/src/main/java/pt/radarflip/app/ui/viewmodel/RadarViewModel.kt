// /android/app/src/main/java/pt/radarflip/app/ui/viewmodel/RadarViewModel.kt
package pt.radarflip.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.radarflip.app.data.remote.dto.DealDto
import pt.radarflip.app.data.repository.DealRepository

data class RadarUiState(
    val deals: List<DealDto> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isRefreshing: Boolean = false,
    val isTriggeringScan: Boolean = false,
    val batchOffset: Int = 0,
    val errorMessage: String? = null,
    val statusBanner: String? = null,
    val lastScanAt: String? = null,
    val maxBudgetFilter: Double? = null,
    val euOnly: Boolean = false,
    val onlyGreen: Boolean = false,
    val selectedCategory: String? = null,
    val searchQuery: String = "",
    val sortBy: String = "score_desc",
)

class RadarViewModel(
    private val dealRepository: DealRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(RadarUiState(isLoading = true))
    val uiState: StateFlow<RadarUiState> = _uiState.asStateFlow()

    init {
        loadDeals(isPullRefresh = false)
    }

    fun loadDeals(isPullRefresh: Boolean = false) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = !isPullRefresh && it.deals.isEmpty(),
                    isRefreshing = isPullRefresh,
                    isLoadingMore = false,
                    batchOffset = 0,
                    errorMessage = null,
                )
            }

            val current = _uiState.value
            val signalParam = if (current.onlyGreen) "GREEN" else "GREEN,YELLOW"

            val result = dealRepository.fetchDeals(
                maxBudget = current.maxBudgetFilter,
                euOnly = current.euOnly,
                signal = signalParam,
                category = current.selectedCategory,
                search = current.searchQuery,
                sortBy = current.sortBy,
                batchOffset = 0,
            )

            result.fold(
                onSuccess = { payload ->
                    _uiState.update {
                        it.copy(
                            deals = payload.items,
                            lastScanAt = payload.lastScanAt,
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = null,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = err.message ?: "Erro ao carregar oportunidades.",
                        )
                    }
                },
            )
        }
    }

    fun loadMoreDeals() {
        val current = _uiState.value
        if (current.isLoading || current.isLoadingMore) return

        val nextOffset = current.batchOffset + 1
        val existingIds = current.deals.map { it.id }.toSet()

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true, statusBanner = null) }

            val signalParam = if (current.onlyGreen) "GREEN" else "GREEN,YELLOW"
            val result = dealRepository.fetchDeals(
                maxBudget = current.maxBudgetFilter,
                euOnly = current.euOnly,
                signal = signalParam,
                category = current.selectedCategory,
                search = current.searchQuery,
                sortBy = current.sortBy,
                batchOffset = nextOffset,
                excludeIds = existingIds,
            )

            result.fold(
                onSuccess = { payload ->
                    val fresh = payload.items.filter { it.id !in existingIds }
                    _uiState.update {
                        it.copy(
                            deals = it.deals + fresh,
                            batchOffset = nextOffset,
                            isLoadingMore = false,
                            statusBanner = if (fresh.isEmpty()) {
                                "Sem mais artigos novos neste lote. Toca novamente para explorar outros nichos."
                            } else {
                                "+${fresh.size} novos artigos adicionados ao Radar."
                            },
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingMore = false,
                            statusBanner = err.message ?: "Não foi possível carregar mais artigos.",
                        )
                    }
                },
            )
        }
    }

    fun triggerRemoteScan() {
        viewModelScope.launch {
            _uiState.update { it.copy(isTriggeringScan = true, statusBanner = null) }
            val result = dealRepository.triggerRemoteScan()
            result.fold(
                onSuccess = { resp ->
                    _uiState.update {
                        it.copy(
                            isTriggeringScan = false,
                            statusBanner = resp.message,
                        )
                    }
                    loadDeals(isPullRefresh = true)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isTriggeringScan = false,
                            errorMessage = err.message ?: "Falha ao atualizar o radar.",
                        )
                    }
                },
            )
        }
    }

    fun setMaxBudget(budget: Double?) {
        _uiState.update { it.copy(maxBudgetFilter = budget) }
        loadDeals()
    }

    fun toggleEuOnly() {
        _uiState.update { it.copy(euOnly = !it.euOnly) }
        loadDeals()
    }

    fun toggleOnlyGreen() {
        _uiState.update { it.copy(onlyGreen = !it.onlyGreen) }
        loadDeals()
    }

    fun setCategory(category: String?) {
        _uiState.update { it.copy(selectedCategory = category) }
        loadDeals()
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    class Factory(private val dealRepository: DealRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return RadarViewModel(dealRepository) as T
        }
    }
}
