// /android/app/src/main/java/pt/radarflip/app/data/repository/DealRepository.kt
package pt.radarflip.app.data.repository

import pt.radarflip.app.data.remote.RadarFlipApi
import pt.radarflip.app.data.remote.dto.AnalyzeRequestDto
import pt.radarflip.app.data.remote.dto.AnalyzeResponseDto
import pt.radarflip.app.data.remote.dto.DealDto
import pt.radarflip.app.data.remote.dto.DealsListResponseDto
import pt.radarflip.app.data.remote.dto.GenerateAdRequestDto
import pt.radarflip.app.data.remote.dto.GenerateAdResponseDto
import pt.radarflip.app.data.remote.dto.HealthResponseDto
import pt.radarflip.app.data.remote.dto.ScanTriggerResponseDto
import retrofit2.HttpException
import java.io.IOException

class DealRepository(
    private val api: RadarFlipApi,
) {
    private val dealCache = LinkedHashMap<Int, DealDto>()

    fun getCachedDeal(id: Int): DealDto? = dealCache[id]

    suspend fun fetchDeals(
        maxBudget: Double? = null,
        minProfit: Double? = null,
        euOnly: Boolean = false,
        signal: String? = "GREEN,YELLOW",
        category: String? = null,
        search: String? = null,
        sortBy: String = "score_desc",
    ): Result<DealsListResponseDto> = runSafeCall {
        val response = api.getDeals(
            maxBudget = maxBudget,
            minProfit = minProfit,
            euOnly = euOnly,
            signal = signal,
            category = category,
            search = search?.takeIf { it.isNotBlank() },
            sortBy = sortBy,
        )
        response.items.forEach { dealCache[it.id] = it }
        response
    }

    suspend fun fetchDealById(id: Int): Result<DealDto> = runSafeCall {
        val deal = api.getDealById(id)
        dealCache[deal.id] = deal
        deal
    }

    suspend fun triggerRemoteScan(): Result<ScanTriggerResponseDto> = runSafeCall {
        api.triggerScan()
    }

    suspend fun analyzeManual(
        queryOrUrl: String,
        buyPrice: Double,
        shippingCost: Double,
        origin: String,
    ): Result<AnalyzeResponseDto> = runSafeCall {
        api.analyzeManual(
            AnalyzeRequestDto(
                queryOrUrl = queryOrUrl.trim(),
                buyPrice = buyPrice,
                shippingCost = shippingCost,
                origin = origin,
            ),
        )
    }

    suspend fun generateAd(request: GenerateAdRequestDto): Result<GenerateAdResponseDto> = runSafeCall {
        api.generateAd(request)
    }

    suspend fun checkHealth(): Result<Pair<HealthResponseDto, Long>> = runSafeCall {
        val start = System.currentTimeMillis()
        val response = api.getHealth(diagnostic = false)
        val latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        response to latencyMs
    }

    private suspend fun <T> runSafeCall(block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: HttpException) {
            val message = when (e.code()) {
                401 -> "Chave X-API-Key inválida ou em falta. Confirma nas Definições."
                404 -> "Recurso não encontrado no servidor."
                503 -> "Servidor sem API_KEY configurada no ficheiro .env."
                else -> "Erro do servidor (HTTP ${e.code()})."
            }
            Result.failure(Exception(message, e))
        } catch (e: IOException) {
            Result.failure(
                Exception(
                    "Sem ligação ao servidor RadarFlip. Confirma o URL nas Definições e a ligação à internet.",
                    e,
                ),
            )
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Erro inesperado ao comunicar com o servidor.", e))
        }
    }
}
