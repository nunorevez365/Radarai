// /android/app/src/main/java/pt/radarflip/app/ui/viewmodel/DealDetailViewModel.kt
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
import pt.radarflip.app.data.remote.dto.DealDto
import pt.radarflip.app.data.remote.dto.GenerateAdRequestDto
import pt.radarflip.app.data.remote.dto.GenerateAdResponseDto
import pt.radarflip.app.data.repository.DealRepository
import pt.radarflip.app.data.repository.PortfolioRepository
import kotlin.math.round

data class SimulatedMetrics(
    val totalCostEur: Double,
    val negotiationBufferEur: Double,
    val netProfitEur: Double,
    val roiPercent: Double,
    val signal: String,
)

data class DealDetailUiState(
    val deal: DealDto? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val simBuyPrice: String = "35.00",
    val simShippingCost: String = "0.00",
    val simExpectedSalePrice: String = "75.00",
    val simNegotiationPercent: Float = 10f,
    val preListLeadTimeMode: Boolean = true,
    val isGeneratingAd: Boolean = false,
    val generatedAd: GenerateAdResponseDto? = null,
    val showAdSheet: Boolean = false,
    val feedbackMessage: String? = null,
) {
    val simulated: SimulatedMetrics
        get() {
            val buy = simBuyPrice.replace(",", ".").toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
            val extra = simShippingCost.replace(",", ".").toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
            val sale = simExpectedSalePrice.replace(",", ".").toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
            val totalCost = round((buy + extra) * 100.0) / 100.0
            val negBuf = round(sale * (simNegotiationPercent / 100.0) * 100.0) / 100.0
            val netProfit = round((sale - negBuf - totalCost) * 100.0) / 100.0
            val roi = if (totalCost > 0.0) round((netProfit / totalCost) * 10000.0) / 100.0 else 0.0
            val ptMin = deal?.ptStoreMinPriceEur
            val ptRatio = if (ptMin != null && totalCost > 0.0) ptMin / totalCost else null
            val sat = deal?.saturationLevel ?: "LOW"

            val signal = when {
                totalCost <= 0.0 || netProfit < 15.0 -> "RED"
                ptRatio != null && ptRatio < 1.35 -> "RED"
                netProfit >= 25.0 && roi >= 40.0 && sat != "HIGH" && (ptRatio == null || ptRatio >= 1.65) -> "GREEN"
                else -> "YELLOW"
            }
            return SimulatedMetrics(
                totalCostEur = totalCost,
                negotiationBufferEur = negBuf,
                netProfitEur = netProfit,
                roiPercent = roi,
                signal = signal,
            )
        }
}

class DealDetailViewModel(
    private val dealId: Int,
    private val dealRepository: DealRepository,
    private val portfolioRepository: PortfolioRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DealDetailUiState())
    val uiState: StateFlow<DealDetailUiState> = _uiState.asStateFlow()

    init {
        if (dealId > 0) {
            loadDeal(dealId)
        }
    }

    private fun loadDeal(id: Int) {
        val cached = dealRepository.getCachedDeal(id)
        if (cached != null) {
            applyDeal(cached)
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = cached == null, errorMessage = null) }
            dealRepository.fetchDealById(id).fold(
                onSuccess = { fresh -> applyDeal(fresh) },
                onFailure = { err ->
                    if (cached == null) {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = err.message ?: "Erro ao carregar detalhe.",
                            )
                        }
                    } else {
                        _uiState.update { it.copy(isLoading = false) }
                    }
                },
            )
        }
    }

    private fun applyDeal(deal: DealDto) {
        _uiState.update {
            it.copy(
                deal = deal,
                isLoading = false,
                errorMessage = null,
                simBuyPrice = String.format(java.util.Locale.US, "%.2f", deal.buyPriceEur),
                simShippingCost = String.format(java.util.Locale.US, "%.2f", deal.shippingCostEur),
                simExpectedSalePrice = String.format(java.util.Locale.US, "%.2f", deal.quickSalePriceEur),
                preListLeadTimeMode = deal.sourceConnector.equals("aliexpress", ignoreCase = true) ||
                    deal.origin == "CHINA_IOSS",
            )
        }
    }

    fun updateSimBuyPrice(value: String) {
        _uiState.update { it.copy(simBuyPrice = value) }
    }

    fun updateSimShippingCost(value: String) {
        _uiState.update { it.copy(simShippingCost = value) }
    }

    fun updateSimExpectedSale(value: String) {
        _uiState.update { it.copy(simExpectedSalePrice = value) }
    }

    fun updateSimNegotiationPercent(percent: Float) {
        _uiState.update { it.copy(simNegotiationPercent = percent) }
    }

    fun togglePreListLeadTimeMode(enabled: Boolean) {
        _uiState.update { it.copy(preListLeadTimeMode = enabled) }
    }

    fun generateAd() {
        val state = _uiState.value
        val currentDeal = state.deal
        val targetSale = state.simExpectedSalePrice.replace(",", ".").toDoubleOrNull()
            ?: currentDeal?.quickSalePriceEur
            ?: 50.0

        val leadTimeNote = if (state.preListLeadTimeMode) {
            "Artigo novo em caixa selada. Envio rápido em 3 a 5 dias úteis com código de seguimento ou entrega em mão assim que disponível."
        } else {
            "Artigo novo selado com entrega imediata em mão ou envio CTT Expresso 24h."
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingAd = true, feedbackMessage = null) }
            val result = dealRepository.generateAd(
                GenerateAdRequestDto(
                    normalizedModel = currentDeal?.normalizedModel ?: "Artigo Selecionado",
                    brand = currentDeal?.brand ?: "",
                    category = currentDeal?.category ?: "OTHER",
                    condition = "Novo / Selado",
                    targetSalePriceEur = targetSale.coerceAtLeast(1.0),
                    ptStoreMinPriceEur = currentDeal?.ptStoreMinPriceEur,
                    location = if (state.preListLeadTimeMode) {
                        "Envio CTT Expresso (3–5 dias úteis) / Entrega em Mão"
                    } else {
                        "Entrega em Mão / Envio CTT Expresso 24h"
                    },
                    extraNotes = leadTimeNote,
                ),
            )
            result.fold(
                onSuccess = { ad ->
                    _uiState.update {
                        it.copy(
                            isGeneratingAd = false,
                            generatedAd = ad,
                            showAdSheet = true,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isGeneratingAd = false,
                            feedbackMessage = err.message ?: "Erro ao gerar anúncio PT-PT.",
                        )
                    }
                },
            )
        }
    }

    fun dismissAdSheet() {
        _uiState.update { it.copy(showAdSheet = false) }
    }

    fun registerInPortfolio(asPreListed: Boolean) {
        val state = _uiState.value
        val currentDeal = state.deal
        val buy = state.simBuyPrice.replace(",", ".").toDoubleOrNull() ?: currentDeal?.buyPriceEur ?: 0.0
        val extra = state.simShippingCost.replace(",", ".").toDoubleOrNull() ?: currentDeal?.shippingCostEur ?: 0.0
        val target = state.simExpectedSalePrice.replace(",", ".").toDoubleOrNull() ?: currentDeal?.quickSalePriceEur ?: 0.0
        val status = if (asPreListed) PortfolioStatus.PRE_LISTED else PortfolioStatus.ORDERED

        viewModelScope.launch {
            portfolioRepository.insertItem(
                PortfolioItemEntity(
                    name = currentDeal?.normalizedModel ?: "Negócio Simulado",
                    status = status,
                    buyPriceEur = buy,
                    extraCostsEur = extra,
                    targetSalePriceEur = target,
                    salePlatform = "OLX",
                    sourceUrl = currentDeal?.sourceUrl ?: "",
                    notes = if (asPreListed) {
                        "Pré-anunciado para validar procura em PT antes de encomendar (${currentDeal?.storeName ?: "Fornecedor"})."
                    } else {
                        "Registado a partir do Radar (${currentDeal?.storeName ?: "Fornecedor"})."
                    },
                ),
            )
            _uiState.update {
                it.copy(
                    feedbackMessage = if (asPreListed) {
                        "Guardado como Pré-Anunciado (0€ empatado). Encomenda apenas quando tiveres comprador!"
                    } else {
                        "Registado na Carteira como Encomendado."
                    },
                )
            }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    class Factory(
        private val dealId: Int,
        private val dealRepository: DealRepository,
        private val portfolioRepository: PortfolioRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DealDetailViewModel(dealId, dealRepository, portfolioRepository) as T
        }
    }
}
