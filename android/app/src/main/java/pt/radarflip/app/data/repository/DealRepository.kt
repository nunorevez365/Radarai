// /android/app/src/main/java/pt/radarflip/app/data/repository/DealRepository.kt
package pt.radarflip.app.data.repository

import pt.radarflip.app.data.preferences.AppSettings
import pt.radarflip.app.data.preferences.SettingsRepository
import pt.radarflip.app.data.remote.DirectRadarEngine
import pt.radarflip.app.data.remote.RadarFlipApi
import pt.radarflip.app.data.remote.dto.AnalyzeRequestDto
import pt.radarflip.app.data.remote.dto.AnalyzeResponseDto
import pt.radarflip.app.data.remote.dto.DealDto
import pt.radarflip.app.data.remote.dto.DealsListResponseDto
import pt.radarflip.app.data.remote.dto.GenerateAdRequestDto
import pt.radarflip.app.data.remote.dto.GenerateAdResponseDto
import pt.radarflip.app.data.remote.dto.HealthResponseDto
import pt.radarflip.app.data.remote.dto.LatestAlertsResponseDto
import pt.radarflip.app.data.remote.dto.ScanTriggerResponseDto
import retrofit2.HttpException
import java.io.IOException
import java.time.Instant

class DealRepository(
    private val api: RadarFlipApi,
    private val directEngine: DirectRadarEngine,
    private val settingsRepository: SettingsRepository,
) {
    private val dealCache = LinkedHashMap<Int, DealDto>()

    fun getCachedDeal(id: Int): DealDto? = dealCache[id] ?: directEngine.getCachedDeal(id)

    private suspend fun shouldUseCustomServer(): Boolean {
        val settings = settingsRepository.getSnapshot()
        return settings.useCustomServer && settings.serverUrl.isNotBlank()
    }

    suspend fun fetchDeals(
        maxBudget: Double? = null,
        minProfit: Double? = null,
        euOnly: Boolean = false,
        signal: String? = "GREEN,YELLOW",
        category: String? = null,
        search: String? = null,
        sortBy: String = "score_desc",
        batchOffset: Int = 0,
        excludeIds: Set<Int> = emptySet(),
    ): Result<DealsListResponseDto> = runSafeCall {
        val response = if (shouldUseCustomServer()) {
            api.getDeals(
                maxBudget = maxBudget,
                minProfit = minProfit,
                euOnly = euOnly,
                signal = signal,
                category = category,
                search = search?.takeIf { it.isNotBlank() },
                sortBy = sortBy,
            )
        } else {
            directEngine.discoverDeals(
                maxBudget = maxBudget,
                minProfit = minProfit,
                euOnly = euOnly,
                signal = signal,
                category = category,
                search = search,
                sortBy = sortBy,
                batchOffset = batchOffset,
                excludeIds = excludeIds,
            )
        }
        response.items.forEach { dealCache[it.id] = it }
        response
    }

    suspend fun fetchDealById(id: Int): Result<DealDto> = runSafeCall {
        if (!shouldUseCustomServer()) {
            val cached = getCachedDeal(id)
                ?: throw IllegalStateException("Negócio não encontrado em memória. Volta ao Radar para atualizar.")
            return@runSafeCall cached
        }
        val deal = api.getDealById(id)
        dealCache[deal.id] = deal
        deal
    }

    suspend fun triggerRemoteScan(): Result<ScanTriggerResponseDto> = runSafeCall {
        if (!shouldUseCustomServer()) {
            directEngine.clearCachesForFreshScan()
            return@runSafeCall ScanTriggerResponseDto(
                started = true,
                alreadyRunning = false,
                message = "Radar direto atualizado com preços ao vivo da AliExpress PT e OLX.pt.",
                triggeredAt = Instant.now().toString(),
            )
        }
        api.triggerScan()
    }

    suspend fun analyzeManual(
        queryOrUrl: String,
        buyPrice: Double,
        shippingCost: Double,
        origin: String,
    ): Result<AnalyzeResponseDto> = runSafeCall {
        if (!shouldUseCustomServer()) {
            return@runSafeCall directEngine.analyzeManual(
                queryOrUrl = queryOrUrl.trim(),
                buyPrice = buyPrice,
                shippingCost = shippingCost,
                origin = origin,
            )
        }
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
        if (!shouldUseCustomServer()) {
            return@runSafeCall directEngine.generateAd(request)
        }
        api.generateAd(request)
    }

    suspend fun fetchAlertsForWorker(settings: AppSettings): Result<LatestAlertsResponseDto> = runSafeCall {
        if (settings.useCustomServer && settings.serverUrl.isNotBlank()) {
            return@runSafeCall api.getLatestAlerts(
                sinceTimestamp = settings.lastAlertCheckIso.ifBlank { null },
                maxBudget = settings.alertMaxBudgetEur,
                minProfit = settings.alertMinProfitEur,
                euOnly = settings.alertEuOnly,
            )
        }
        directEngine.fetchAlertsDirect(
            maxBudget = settings.alertMaxBudgetEur,
            minProfit = settings.alertMinProfitEur,
            euOnly = settings.alertEuOnly,
        )
    }

    suspend fun checkHealth(): Result<Pair<HealthResponseDto, Long>> = runSafeCall {
        if (!shouldUseCustomServer()) {
            return@runSafeCall directEngine.checkDirectConnectivity()
        }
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
                401 -> "Chave X-API-Key inválida ou em falta no servidor externo."
                404 -> "Recurso não encontrado no servidor externo."
                503 -> "Servidor externo indisponível."
                else -> "Erro do servidor externo (HTTP ${e.code()})."
            }
            Result.failure(Exception(message, e))
        } catch (e: IOException) {
            Result.failure(
                Exception(
                    "Sem ligação à internet. Verifica o Wi-Fi ou dados móveis e tenta novamente.",
                    e,
                ),
            )
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Erro inesperado ao consultar oportunidades.", e))
        }
    }
}
