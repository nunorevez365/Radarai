// /android/app/src/main/java/pt/radarflip/app/ui/viewmodel/ScannerViewModel.kt
package pt.radarflip.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.radarflip.app.data.local.entity.PortfolioItemEntity
import pt.radarflip.app.data.local.entity.PortfolioStatus
import pt.radarflip.app.data.remote.dto.AnalyzeResponseDto
import pt.radarflip.app.data.remote.dto.GenerateAdRequestDto
import pt.radarflip.app.data.remote.dto.GenerateAdResponseDto
import pt.radarflip.app.data.repository.DealRepository
import pt.radarflip.app.data.repository.PortfolioRepository

data class ScannerUiState(
    val queryOrUrl: String = "",
    val buyPrice: String = "",
    val shippingCost: String = "0",
    val origin: String = "UE",
    val isAnalyzing: Boolean = false,
    val result: AnalyzeResponseDto? = null,
    val errorMessage: String? = null,
    val feedbackMessage: String? = null,
    val isGeneratingAd: Boolean = false,
    val generatedAd: GenerateAdResponseDto? = null,
    val showAdSheet: Boolean = false,
)

class ScannerViewModel(
    private val dealRepository: DealRepository,
    private val portfolioRepository: PortfolioRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ScannerUiState())
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    fun updateQuery(v: String) = _uiState.update { it.copy(queryOrUrl = v) }
    fun updateBuyPrice(v: String) = _uiState.update { it.copy(buyPrice = v) }
    fun updateShipping(v: String) = _uiState.update { it.copy(shippingCost = v) }
    fun updateOrigin(v: String) = _uiState.update { it.copy(origin = v) }
    fun dismissAdSheet() = _uiState.update { it.copy(showAdSheet = false) }
    fun clearFeedback() = _uiState.update { it.copy(feedbackMessage = null) }

    fun analyze() {
        val state = _uiState.value
        val query = state.queryOrUrl.trim()
        val buy = state.buyPrice.replace(",", ".").toDoubleOrNull()
        val ship = state.shippingCost.replace(",", ".").toDoubleOrNull() ?: 0.0

        if (query.length < 2) {
            _uiState.update { it.copy(errorMessage = "Introduz o link, marca/modelo ou EAN do artigo.") }
            return
        }
        if (buy == null || buy <= 0.0) {
            _uiState.update { it.copy(errorMessage = "Introduz um preço de compra válido em euros.") }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(isAnalyzing = true, errorMessage = null, feedbackMessage = null)
            }
            dealRepository.analyzeManual(
                queryOrUrl = query,
                buyPrice = buy,
                shippingCost = ship.coerceAtLeast(0.0),
                origin = state.origin,
            ).fold(
                onSuccess = { analysis ->
                    _uiState.update {
                        it.copy(isAnalyzing = false, result = analysis, errorMessage = null)
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            errorMessage = err.message ?: "Erro ao analisar mercado português.",
                        )
                    }
                },
            )
        }
    }

    fun generatePreListingAd() {
        val analysis = _uiState.value.result ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingAd = true, feedbackMessage = null) }
            val isChinaOrAli = analysis.origin == "CHINA_IOSS" ||
                _uiState.value.queryOrUrl.contains("aliexpress", ignoreCase = true)

            dealRepository.generateAd(
                GenerateAdRequestDto(
                    normalizedModel = analysis.normalizedModel,
                    brand = analysis.brand,
                    category = analysis.category,
                    condition = "Novo / Selado",
                    targetSalePriceEur = analysis.quickSalePriceEur.coerceAtLeast(analysis.totalCostEur + 10.0),
                    ptStoreMinPriceEur = analysis.ptStoreMinPriceEur,
                    location = if (isChinaOrAli) {
                        "Envio rápido 3–5 dias úteis / Entrega em Mão"
                    } else {
                        "Entrega em Mão / Envio CTT Expresso 24h"
                    },
                    extraNotes = if (isChinaOrAli) {
                        "Novo em caixa selada. Envio com rastreio em 3–5 dias úteis."
                    } else {
                        "Novo em caixa selada. Entrega imediata."
                    },
                ),
            ).fold(
                onSuccess = { ad ->
                    _uiState.update {
                        it.copy(isGeneratingAd = false, generatedAd = ad, showAdSheet = true)
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isGeneratingAd = false, feedbackMessage = err.message ?: "Erro ao gerar anúncio.")
                    }
                },
            )
        }
    }

    fun saveToPortfolio(asPreListed: Boolean) {
        val analysis = _uiState.value.result ?: return
        val rawInput = _uiState.value.queryOrUrl.trim()
        val sourceUrl = if (rawInput.startsWith("http://") || rawInput.startsWith("https://")) rawInput else ""
        val status = if (asPreListed) PortfolioStatus.PRE_LISTED else PortfolioStatus.ORDERED

        viewModelScope.launch {
            portfolioRepository.insertItem(
                PortfolioItemEntity(
                    name = analysis.normalizedModel,
                    status = status,
                    buyPriceEur = analysis.buyPriceEur,
                    extraCostsEur = analysis.shippingCostEur,
                    targetSalePriceEur = analysis.quickSalePriceEur,
                    salePlatform = "OLX",
                    sourceUrl = sourceUrl,
                    notes = if (asPreListed) {
                        "Pré-anunciado via Scanner Manual (0€ empatado até confirmar comprador)."
                    } else {
                        "Adicionado via Scanner Manual (${analysis.origin})."
                    },
                ),
            )
            _uiState.update {
                it.copy(
                    feedbackMessage = if (asPreListed) {
                        "Guardado como Pré-Anunciado na Carteira (0€ empatado)."
                    } else {
                        "Guardado na Carteira como Encomendado."
                    },
                )
            }
        }
    }

    class Factory(
        private val dealRepository: DealRepository,
        private val portfolioRepository: PortfolioRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ScannerViewModel(dealRepository, portfolioRepository) as T
        }
    }
}
