// /android/app/src/main/java/pt/radarflip/app/ui/viewmodel/PortfolioViewModel.kt
package pt.radarflip.app.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.radarflip.app.data.local.entity.PortfolioItemEntity
import pt.radarflip.app.data.local.entity.PortfolioStatus
import pt.radarflip.app.data.repository.PortfolioRepository
import pt.radarflip.app.util.CsvExporter
import java.util.concurrent.TimeUnit

data class PortfolioKpis(
    val capitalTiedUpEur: Double = 0.0,
    val realizedProfitEur: Double = 0.0,
    val averageRealRoiPercent: Double = 0.0,
    val averageDaysToSell: Double = 0.0,
    val preListedCount: Int = 0,
)

data class PortfolioUiState(
    val items: List<PortfolioItemEntity> = emptyList(),
    val selectedStatusFilter: String? = null,
    val kpis: PortfolioKpis = PortfolioKpis(),
    val feedbackMessage: String? = null,
)

class PortfolioViewModel(
    private val portfolioRepository: PortfolioRepository,
) : ViewModel() {

    private val selectedFilter = MutableStateFlow<String?>(null)
    private val feedback = MutableStateFlow<String?>(null)

    val uiState: StateFlow<PortfolioUiState> = combine(
        portfolioRepository.allItems,
        selectedFilter,
        feedback,
    ) { allItems, filter, msg ->
        val tiedStatuses = setOf(
            PortfolioStatus.ORDERED,
            PortfolioStatus.IN_STOCK,
            PortfolioStatus.LISTED,
        )
        val capitalTied = allItems
            .filter { it.status in tiedStatuses }
            .sumOf { it.totalCostEur }

        val soldItems = allItems.filter { it.status == PortfolioStatus.SOLD }
        val realizedProfit = soldItems.sumOf { it.realizedProfitEur ?: 0.0 }
        val soldTotalCost = soldItems.sumOf { it.totalCostEur }
        val avgRoi = if (soldTotalCost > 0.0) (realizedProfit / soldTotalCost) * 100.0 else 0.0

        val daysList = soldItems.mapNotNull { item ->
            val saleDate = item.saleDateMillis ?: return@mapNotNull null
            val diffMillis = (saleDate - item.purchaseDateMillis).coerceAtLeast(0L)
            diffMillis.toDouble() / TimeUnit.DAYS.toMillis(1).toDouble()
        }
        val avgDays = if (daysList.isNotEmpty()) daysList.average() else 0.0
        val preListedCount = allItems.count { it.status == PortfolioStatus.PRE_LISTED }

        val filtered = if (filter == null) allItems else allItems.filter { it.status == filter }

        PortfolioUiState(
            items = filtered,
            selectedStatusFilter = filter,
            kpis = PortfolioKpis(
                capitalTiedUpEur = capitalTied,
                realizedProfitEur = realizedProfit,
                averageRealRoiPercent = avgRoi,
                averageDaysToSell = avgDays,
                preListedCount = preListedCount,
            ),
            feedbackMessage = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PortfolioUiState(),
    )

    fun selectFilter(status: String?) {
        selectedFilter.value = status
    }

    fun clearFeedback() {
        feedback.value = null
    }

    fun saveItem(item: PortfolioItemEntity) {
        viewModelScope.launch {
            if (item.id == 0L) {
                portfolioRepository.insertItem(item)
                feedback.value = "Artigo adicionado à Carteira."
            } else {
                portfolioRepository.updateItem(item)
                feedback.value = "Artigo atualizado."
            }
        }
    }

    fun advanceStatus(item: PortfolioItemEntity) {
        viewModelScope.launch {
            portfolioRepository.advanceStatus(item)
            val nextLabel = PortfolioStatus.labelPt(PortfolioStatus.nextStatus(item.status))
            feedback.value = "${item.name} avançou para $nextLabel."
        }
    }

    fun deleteItem(item: PortfolioItemEntity) {
        viewModelScope.launch {
            portfolioRepository.deleteItem(item)
            feedback.value = "Artigo eliminado."
        }
    }

    fun exportCsv(context: Context) {
        viewModelScope.launch {
            val all = portfolioRepository.getAllSnapshot()
            if (all.isEmpty()) {
                feedback.value = "A Carteira ainda não tem artigos para exportar."
                return@launch
            }
            CsvExporter.exportAndSharePortfolio(context, all).fold(
                onSuccess = { feedback.value = "CSV gerado e pronto a partilhar." },
                onFailure = { err -> feedback.value = "Erro ao exportar CSV: ${err.message}" },
            )
        }
    }

    class Factory(private val portfolioRepository: PortfolioRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PortfolioViewModel(portfolioRepository) as T
        }
    }
}
