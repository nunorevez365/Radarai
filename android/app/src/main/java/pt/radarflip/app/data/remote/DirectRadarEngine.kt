// /android/app/src/main/java/pt/radarflip/app/data/remote/DirectRadarEngine.kt
package pt.radarflip.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import pt.radarflip.app.data.remote.dto.AlertDealItemDto
import pt.radarflip.app.data.remote.dto.AnalyzeResponseDto
import pt.radarflip.app.data.remote.dto.DealDto
import pt.radarflip.app.data.remote.dto.DealsListResponseDto
import pt.radarflip.app.data.remote.dto.GenerateAdRequestDto
import pt.radarflip.app.data.remote.dto.GenerateAdResponseDto
import pt.radarflip.app.data.remote.dto.HealthResponseDto
import pt.radarflip.app.data.remote.dto.LatestAlertsResponseDto
import java.net.URLEncoder
import java.text.Normalizer
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Motor autónomo RadarFlip PT a correr 100% diretamente no telemóvel Android:
 * - Consulta m.aliexpress.com (Portugal EUR + 23% IVA incluído) sem servidor externo nem API Key.
 * - Valida preços reais de revenda em www.olx.pt (mediana limpa por IQR) ao vivo.
 * - Aplica todas as regras anti-falso-negócio, micro-capital (10€ -> 2x/3x) e 64 nichos PT.
 */
class DirectRadarEngine {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private data class AliSeed(
        val slug: String,
        val cat: String,
        val olxQueryPt: String,
        val ptStoreName: String,
        val ptTypicalMultiplier: Double,
        val minRealDeviceEur: Double,
        val requiredTitleHints: Regex? = null,
    )

    private data class RawAliItem(
        val productId: String,
        val title: String,
        val priceEur: Double,
        val origin: String,
        val category: String,
        val directUrl: String,
        val imageUrl: String?,
        val ordersText: String?,
        val rating: Double?,
        val heatScore: Int,
    )

    private data class OlxSnapshot(
        val medianPriceEur: Double?,
        val minValidPriceEur: Double?,
        val competitorsCount: Int,
        val samplePrices: List<Double>,
        val searchUrl: String,
        val verifiedLive: Boolean,
    )

    private data class MarketEval(
        val totalCostEur: Double,
        val quickSalePriceEur: Double,
        val negotiationBufferEur: Double,
        val suggestedListPriceEur: Double,
        val netProfitEur: Double,
        val roiPercent: Double,
        val ptPriceRatio: Double?,
        val saturationLevel: String,
        val score: Int,
        val signal: String,
        val decisionReason: String,
    )

    private data class CachedAli(val fetchedAt: Long, val items: List<RawAliItem>)
    private data class CachedOlx(val fetchedAt: Long, val data: OlxSnapshot)

    private val aliCache = ConcurrentHashMap<String, CachedAli>()
    private val olxCache = ConcurrentHashMap<String, CachedOlx>()
    private val dealStore = ConcurrentHashMap<Int, DealDto>()
    @Volatile
    private var aliBlockedUntil: Long = 0L
    @Volatile
    private var lastScanIso: String? = null

    fun getCachedDeal(id: Int): DealDto? = dealStore[id]

    fun clearCachesForFreshScan() {
        aliCache.clear()
        olxCache.clear()
    }

    suspend fun discoverDeals(
        maxBudget: Double? = null,
        minProfit: Double? = null,
        euOnly: Boolean = false,
        signal: String? = "GREEN,YELLOW",
        category: String? = null,
        search: String? = null,
        sortBy: String = "score_desc",
        batchOffset: Int = 0,
        excludeIds: Set<Int> = emptySet(),
    ): DealsListResponseDto = withContext(Dispatchers.IO) {
        val effectiveBudget = (maxBudget ?: 150.0).coerceIn(5.0, 250.0)
        val isMicroCapital = effectiveBudget <= 15.0
        val effectiveMinProfit = minProfit ?: when {
            effectiveBudget <= 12.0 -> 5.0
            effectiveBudget <= 25.0 -> 8.0
            else -> 12.0
        }

        val cleanSearch = search?.trim().orEmpty()
        val selectedSeeds = selectSeeds(
            category = category,
            customFocus = cleanSearch,
            maxBudget = effectiveBudget,
            batchOffset = batchOffset,
        )

        val evaluatedDeals = mutableListOf<DealDto>()
        val seenExternalIds = HashSet<String>()
        val nowIso = Instant.now().toString()

        // Lotes suaves de 2 nichos em paralelo com pausa curta para evitar bloqueio WAF
        val chunks = selectedSeeds.chunked(2)
        for ((chunkIndex, chunk) in chunks.withIndex()) {
            if (chunkIndex > 0) delay(200L)

            val chunkResults = coroutineScope {
                chunk.map { seed ->
                    async {
                        val rawItems = fetchMobileAliSeed(seed.slug, seed.cat)
                        if (rawItems.isEmpty()) return@async emptyList<DealDto>()

                        val filtered = rawItems.filter { item ->
                            if (euOnly && item.origin != "UE") return@filter false
                            if (item.priceEur > effectiveBudget) return@filter false
                            if (item.priceEur < seed.minRealDeviceEur) return@filter false
                            if (seed.requiredTitleHints != null && !seed.requiredTitleHints.containsMatchIn(item.title)) {
                                return@filter false
                            }
                            true
                        }.sortedByDescending { it.heatScore }

                        if (filtered.isEmpty()) return@async emptyList<DealDto>()

                        val medianBuyRef = filtered.map { it.priceEur }.sorted()[filtered.size / 2]
                        val olx = fetchLiveOlx(seed.olxQueryPt, medianBuyRef)

                        val seedDeals = mutableListOf<DealDto>()
                        val maxPerSeed = if (cleanSearch.isNotBlank()) 8 else 3
                        val pickedBuckets = HashSet<Int>()

                        for (item in filtered) {
                            if (seedDeals.size >= maxPerSeed) break
                            val numericId = stableIdFor(item.productId)
                            if (numericId in excludeIds) continue

                            // Diversificar preços dentro do mesmo nicho para evitar anúncios duplicados
                            val priceBucket = (item.priceEur / 2.5).roundToInt()
                            if (cleanSearch.isBlank() && priceBucket in pickedBuckets && seedDeals.isNotEmpty()) {
                                continue
                            }

                            val estPtStoreMin = round2(
                                max(
                                    item.priceEur * seed.ptTypicalMultiplier,
                                    (olx.medianPriceEur ?: 0.0) * 1.15,
                                ),
                            )

                            val eval = evaluatePortugueseMarket(
                                buyPrice = item.priceEur,
                                shippingCost = 0.0,
                                origin = item.origin,
                                ptStoreMin = estPtStoreMin,
                                olxMedian = olx.medianPriceEur,
                                olxCompetitors = olx.competitorsCount,
                                minProfitFloor = effectiveMinProfit,
                                olxVerifiedLive = olx.verifiedLive,
                            )

                            // Rejeitar SEMPRE falsos negócios (RED)
                            if (eval.signal == "RED") continue
                            if (signal == "GREEN" && eval.signal != "GREEN") continue

                            pickedBuckets.add(priceBucket)

                            val cleanTitle = cleanPortugueseDisplayTitle(item.title, seed.olxQueryPt)
                            val kkUrl = "https://www.kuantokusta.pt/search?q=${encodeQuery(seed.olxQueryPt)}"

                            val dto = DealDto(
                                id = numericId,
                                externalId = "ali-${item.productId}",
                                title = item.title,
                                normalizedModel = cleanTitle,
                                brand = extractBrand(item.title),
                                category = seed.cat,
                                storeName = buildStoreName(item.ordersText, item.rating),
                                sourceConnector = "aliexpress_mobile_pt_direct",
                                sourceUrl = item.directUrl,
                                imageUrl = item.imageUrl,
                                origin = item.origin,
                                buyPriceEur = item.priceEur,
                                previousPriceEur = null,
                                shippingCostEur = 0.0,
                                totalCostEur = eval.totalCostEur,
                                ptStoreMinPriceEur = estPtStoreMin,
                                ptStoreName = seed.ptStoreName,
                                kuantokustaUrl = kkUrl,
                                olxMedianPriceEur = olx.medianPriceEur,
                                olxMinValidPriceEur = olx.minValidPriceEur,
                                olxCompetitorsCount = olx.competitorsCount,
                                olxSearchUrl = olx.searchUrl,
                                saturationLevel = eval.saturationLevel,
                                quickSalePriceEur = eval.quickSalePriceEur,
                                negotiationBufferEur = eval.negotiationBufferEur,
                                netProfitEur = eval.netProfitEur,
                                roiPercent = eval.roiPercent,
                                ptPriceRatio = eval.ptPriceRatio,
                                score = eval.score,
                                signal = eval.signal,
                                decisionReason = eval.decisionReason,
                                detectedAt = nowIso,
                                updatedAt = nowIso,
                            )
                            seedDeals.add(dto)
                        }
                        seedDeals
                    }
                }.awaitAll().flatten()
            }

            for (deal in chunkResults) {
                if (seenExternalIds.add(deal.externalId)) {
                    evaluatedDeals.add(deal)
                    dealStore[deal.id] = deal
                }
            }
        }

        val sorted = when (sortBy) {
            "profit_desc" -> evaluatedDeals.sortedWith(
                compareByDescending<DealDto> { it.signal == "GREEN" }
                    .thenByDescending { it.netProfitEur },
            )
            "roi_desc" -> evaluatedDeals.sortedWith(
                compareByDescending<DealDto> { it.signal == "GREEN" }
                    .thenByDescending { it.roiPercent },
            )
            "price_asc" -> evaluatedDeals.sortedBy { it.totalCostEur }
            else -> evaluatedDeals.sortedWith(
                compareByDescending<DealDto> { it.signal == "GREEN" }
                    .thenByDescending { if (isMicroCapital) it.roiPercent else it.score.toDouble() }
                    .thenByDescending { it.netProfitEur },
            )
        }.take(16)

        lastScanIso = nowIso

        DealsListResponseDto(
            total = sorted.size,
            lastScanAt = nowIso,
            items = sorted,
        )
    }

    suspend fun analyzeManual(
        queryOrUrl: String,
        buyPrice: Double,
        shippingCost: Double,
        origin: String,
    ): AnalyzeResponseDto = withContext(Dispatchers.IO) {
        val cleanedQuery = extractQueryFromInput(queryOrUrl)
        val totalCost = round2(max(0.0, buyPrice) + max(0.0, shippingCost))
        val olx = fetchLiveOlx(cleanedQuery, totalCost)
        val estPtStoreMin = olx.medianPriceEur?.let { round2(it * 1.18) }
        val minFloor = if (totalCost <= 12.0) 5.0 else 10.0

        val eval = evaluatePortugueseMarket(
            buyPrice = buyPrice,
            shippingCost = shippingCost,
            origin = origin,
            ptStoreMin = estPtStoreMin,
            olxMedian = olx.medianPriceEur,
            olxCompetitors = olx.competitorsCount,
            minProfitFloor = minFloor,
            olxVerifiedLive = olx.verifiedLive,
        )

        val warnings = mutableListOf<String>()
        if (origin == "CHINA_IOSS" && totalCost >= 150.0) {
            warnings.add("Atenção: encomendas acima de 150€ fora da UE pagam taxas alfandegárias e despesas CTT.")
        }
        if (!olx.verifiedLive) {
            warnings.add("Poucos resultados exatos no OLX.pt para este termo. Experimenta pesquisar com menos palavras (ex.: marca + modelo).")
        }
        if (eval.saturationLevel == "HIGH") {
            warnings.add("Concorrência elevada no OLX.pt (${olx.competitorsCount} anúncios) — pode demorar mais a vender.")
        }

        AnalyzeResponseDto(
            inputQuery = queryOrUrl,
            normalizedModel = cleanedQuery.replaceFirstChar { it.titlecase(PT_LOCALE) },
            brand = extractBrand(cleanedQuery),
            category = inferCategory(cleanedQuery),
            origin = origin,
            buyPriceEur = round2(buyPrice),
            shippingCostEur = round2(shippingCost),
            totalCostEur = eval.totalCostEur,
            ptStoreMinPriceEur = estPtStoreMin,
            ptStoreName = "Referência PT (KuantoKusta)",
            kuantokustaUrl = "https://www.kuantokusta.pt/search?q=${encodeQuery(cleanedQuery)}",
            olxMedianPriceEur = olx.medianPriceEur,
            olxMinValidPriceEur = olx.minValidPriceEur,
            olxCompetitorsCount = olx.competitorsCount,
            olxSearchUrl = olx.searchUrl,
            olxSamplePrices = olx.samplePrices,
            saturationLevel = eval.saturationLevel,
            quickSalePriceEur = eval.quickSalePriceEur,
            negotiationBufferEur = eval.negotiationBufferEur,
            netProfitEur = eval.netProfitEur,
            roiPercent = eval.roiPercent,
            ptPriceRatio = eval.ptPriceRatio,
            score = eval.score,
            signal = eval.signal,
            decisionReason = eval.decisionReason,
            warnings = warnings,
            analyzedAt = Instant.now().toString(),
        )
    }

    fun generateAd(request: GenerateAdRequestDto): GenerateAdResponseDto {
        val model = request.normalizedModel.trim().ifBlank { "Artigo Novo" }
        val target = request.targetSalePriceEur.coerceAtLeast(5.0)
        val suggestedList = roundListPrice(target)
        val minAcceptable = round2(target * 0.92)
        val listStr = String.format(PT_LOCALE, "%.0f€", suggestedList)
        val ptStoreLine = request.ptStoreMinPriceEur?.takeIf { it > suggestedList + 3 }?.let {
            "Preço habitual em loja em Portugal ronda os ${String.format(PT_LOCALE, "%.0f€", it)}.\n"
        } ?: ""

        val olxTitle = "$model - ${request.condition}".take(70)
        val olxDesc = buildString {
            appendLine("Vendo $model em estado ${request.condition.lowercase(PT_LOCALE)}, nunca usado.")
            if (ptStoreLine.isNotEmpty()) append(ptStoreLine)
            appendLine()
            appendLine("Principais vantagens:")
            appendLine("• Artigo novo na caixa original, pronto a entregar.")
            appendLine("• Excelente relação qualidade/preço face às lojas em Portugal.")
            if (request.extraNotes.isNotBlank()) {
                appendLine("• ${request.extraNotes.trim()}")
            }
            appendLine()
            appendLine("Entrega e pagamento:")
            appendLine("• ${request.location}")
            appendLine("• Pagamento em dinheiro, MB WAY ou envio à cobrança / CTT Expresso 24h.")
            appendLine()
            append("Qualquer dúvida, envie mensagem pelo OLX. Respondo rápido!")
        }

        val fbDesc = buildString {
            appendLine("$model (${request.condition}) — $listStr")
            if (ptStoreLine.isNotEmpty()) append(ptStoreLine)
            appendLine("Artigo selado na caixa. ${request.location}.")
            append("Aceito MB WAY ou dinheiro na entrega. Envie mensagem privada se tiver interesse!")
        }

        return GenerateAdResponseDto(
            olxTitle = olxTitle,
            olxDescription = olxDesc,
            marketplaceDescription = fbDesc,
            suggestedListPrice = suggestedList,
            minAcceptablePrice = minAcceptable,
            generatedBy = "RadarFlip PT (Motor Local PT-PT)",
        )
    }

    suspend fun fetchAlertsDirect(
        maxBudget: Double,
        minProfit: Double,
        euOnly: Boolean,
    ): LatestAlertsResponseDto {
        val response = discoverDeals(
            maxBudget = maxBudget,
            minProfit = minProfit,
            euOnly = euOnly,
            signal = "GREEN",
            sortBy = "roi_desc",
            batchOffset = 0,
        )
        val alerts = response.items.take(4).map { deal ->
            AlertDealItemDto(
                id = deal.id,
                title = deal.title,
                normalizedModel = deal.normalizedModel,
                origin = deal.origin,
                storeName = deal.storeName,
                totalCostEur = deal.totalCostEur,
                quickSalePriceEur = deal.quickSalePriceEur,
                netProfitEur = deal.netProfitEur,
                roiPercent = deal.roiPercent,
                score = deal.score,
                signal = deal.signal,
                detectedAt = deal.detectedAt,
            )
        }
        return LatestAlertsResponseDto(
            serverTime = Instant.now().toString(),
            count = alerts.size,
            alerts = alerts,
        )
    }

    suspend fun checkDirectConnectivity(): Pair<HealthResponseDto, Long> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val sampleItems = fetchMobileAliSeed("obd2-bluetooth-car-scanner", "AUTO")
        val olxCheck = fetchLiveOlx("obd2 bluetooth carro", 6.0)
        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)

        val aliOk = sampleItems.isNotEmpty()
        val olxOk = olxCheck.verifiedLive || olxCheck.searchUrl.isNotBlank()
        if (!aliOk && !olxOk) {
            throw IllegalStateException("Sem acesso direto à internet (AliExpress PT / OLX.pt).")
        }

        val greenCount = dealStore.values.count { it.signal == "GREEN" }
        val health = HealthResponseDto(
            status = "ok",
            service = "RadarFlip PT (Modo Direto no Telemóvel)",
            version = "2.0-Direct",
            databaseOk = true,
            lastScanAt = lastScanIso,
            lastScanStatus = if (aliOk) "DIRECT_OK" else "DEGRADED",
            scanInProgress = false,
            activeDealsCount = max(dealStore.size, sampleItems.size),
            greenDealsCount = greenCount,
            connectors = mapOf(
                "aliexpress_pt" to if (aliOk) "LIVE (${sampleItems.size} artigos)" else "LIMITADO",
                "olx_pt" to if (olxCheck.verifiedLive) "LIVE (${olxCheck.competitorsCount} anúncios)" else "OK",
            ),
        )
        health to elapsed
    }

    private fun fetchMobileAliSeed(slug: String, cat: String): List<RawAliItem> {
        val cleanSlug = normalizeSearchText(slug).replace(" ", "-")
        if (cleanSlug.isBlank()) return emptyList()

        val now = System.currentTimeMillis()
        val cached = aliCache[cleanSlug]
        if (cached != null && now - cached.fetchedAt < 25 * 60 * 1000L) {
            return cached.items
        }
        if (now < aliBlockedUntil) {
            return cached?.items ?: emptyList()
        }

        val url = "https://m.aliexpress.com/wholesale/${encodeQuery(cleanSlug)}.html"
        return try {
            val request = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36",
                )
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "pt-PT,pt;q=0.9,en;q=0.7")
                .header("Cookie", "aep_usuc_f=site=prt&c_tp=EUR&region=PT&b_locale=pt_PT")
                .build()

            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return cached?.items ?: emptyList()
                val html = resp.body?.string().orEmpty()
                if (WAF_REGEX.containsMatchIn(html)) {
                    aliBlockedUntil = System.currentTimeMillis() + 5 * 60 * 1000L
                    return cached?.items ?: emptyList()
                }
                val parsed = extractMobileAliItems(html, cat)
                if (parsed.isNotEmpty()) {
                    aliCache[cleanSlug] = CachedAli(System.currentTimeMillis(), parsed)
                }
                parsed
            }
        } catch (_: Exception) {
            cached?.items ?: emptyList()
        }
    }

    private fun extractMobileAliItems(html: String, cat: String): List<RawAliItem> {
        val results = mutableListOf<RawAliItem>()
        val seenIds = HashSet<String>()

        for (match in PRODUCT_ID_REGEX.findAll(html)) {
            if (results.size >= 36) break
            val productId = match.groupValues[1]
            if (!seenIds.add(productId)) continue

            // Localizar '{' de abertura que envolve "productId"
            var start = match.range.first
            var depth = 0
            var foundStart = false
            val minScan = max(0, start - 6000)
            for (i in start downTo minScan) {
                when (html[i]) {
                    '}' -> depth++
                    '{' -> {
                        if (depth == 0) {
                            start = i
                            foundStart = true
                            break
                        }
                        depth--
                    }
                }
            }
            if (!foundStart) continue

            // Localizar '}' equilibrado respeitando strings escapadas
            var end = -1
            depth = 0
            var inStr = false
            var esc = false
            val maxScan = min(html.length, start + 18000)
            for (j in start until maxScan) {
                val ch = html[j]
                if (inStr) {
                    if (esc) {
                        esc = false
                    } else if (ch == '\\') {
                        esc = true
                    } else if (ch == '"') {
                        inStr = false
                    }
                } else {
                    when (ch) {
                        '"' -> inStr = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                end = j + 1
                                break
                            }
                        }
                    }
                }
            }
            if (end <= start) continue

            try {
                val obj = JSONObject(html.substring(start, end))
                val titleObj = obj.optJSONObject("title")
                val title = (titleObj?.optString("displayTitle")?.ifBlank { null }
                    ?: titleObj?.optString("seoTitle").orEmpty()).trim()

                val salePrice = obj.optJSONObject("prices")?.optJSONObject("salePrice")
                val currency = salePrice?.optString("currencyCode", "EUR")?.uppercase(Locale.US) ?: "EUR"
                var priceEur = salePrice?.optDouble("minPrice", Double.NaN) ?: Double.NaN
                if (priceEur.isNaN()) {
                    val formatted = salePrice?.optString("formattedPrice").orEmpty()
                    priceEur = parseEurNumber(formatted, minVal = 2.0) ?: Double.NaN
                }

                if (title.length < 10 || priceEur.isNaN() || priceEur < 2.5 || priceEur > 165.0) continue
                if (currency == "USD") {
                    priceEur = round2(priceEur * 0.94)
                }
                if (SPARE_PART_NOISE_REGEX.containsMatchIn(title)) continue

                val spText = obj.optJSONArray("sellingPoints")?.toString().orEmpty()
                val isEuOrFast = FAST_SHIPPING_REGEX.containsMatchIn(spText)
                val isStrictEu = STRICT_EU_REGEX.containsMatchIn(spText)

                val tradeObj = obj.optJSONObject("trade")
                val tradeCount = parseTradeCount(tradeObj)
                val ratingNum = obj.optJSONObject("evaluation")?.optDouble("starRating", Double.NaN) ?: Double.NaN
                val rating = if (!ratingNum.isNaN() && ratingNum > 0.0) round2(ratingNum) else null
                if (rating != null && rating < 4.1) continue

                val rawImg = obj.optJSONObject("image")?.optString("imgUrl").orEmpty().trim()
                val imageUrl = when {
                    rawImg.startsWith("//") -> "https:$rawImg"
                    rawImg.startsWith("http") -> rawImg
                    else -> null
                }

                val tradeDesc = tradeObj?.optString("tradeDesc").orEmpty().trim()
                val ordersText = when {
                    tradeDesc.isNotBlank() -> tradeDesc.replace(Regex("sold", RegexOption.IGNORE_CASE), "vendidos")
                    tradeCount > 0 -> "$tradeCount+ vendidos"
                    else -> null
                }

                val heatScore = min(250, (log10(max(10.0, (tradeCount + 10).toDouble())) * 55.0).roundToInt()) +
                    (rating?.let { (it * 15.0).roundToInt() } ?: 50) +
                    if (isEuOrFast) 25 else 0

                results.add(
                    RawAliItem(
                        productId = productId,
                        title = title,
                        priceEur = round2(priceEur),
                        origin = if (isStrictEu) "UE" else "CHINA_IOSS",
                        category = cat,
                        directUrl = "https://pt.aliexpress.com/item/$productId.html",
                        imageUrl = imageUrl,
                        ordersText = ordersText,
                        rating = rating,
                        heatScore = heatScore,
                    ),
                )
            } catch (_: Exception) {
                // Ignora objeto JSON parcial
            }
        }
        return results
    }

    private fun fetchLiveOlx(queryPt: String, referenceBuyPrice: Double): OlxSnapshot {
        val effectiveQuery = queryPt.trim().replace(Regex("\\s+"), " ")
        val cacheKey = "${normalizeSearchText(effectiveQuery)}|${(referenceBuyPrice / 5.0).roundToInt() * 5}"
        val now = System.currentTimeMillis()
        val cached = olxCache[cacheKey]
        if (cached != null && now - cached.fetchedAt < 20 * 60 * 1000L) {
            return cached.data
        }

        val slug = encodeQuery(effectiveQuery.replace(" ", "-"))
        val searchUrl = "https://www.olx.pt/ads/q-$slug/"
        val emptySnapshot = OlxSnapshot(
            medianPriceEur = null,
            minValidPriceEur = null,
            competitorsCount = 0,
            samplePrices = emptyList(),
            searchUrl = searchUrl,
            verifiedLive = false,
        )

        return try {
            val request = Request.Builder()
                .url(searchUrl)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36",
                )
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "pt-PT,pt;q=0.9,es;q=0.8,en;q=0.6")
                .header("Referer", "https://www.olx.pt/")
                .build()

            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return emptySnapshot
                val fullHtml = resp.body?.string().orEmpty()
                val similarMatch = SIMILAR_ADS_REGEX.find(fullHtml)
                val html = if (similarMatch != null && similarMatch.range.first > 5000) {
                    fullHtml.substring(0, similarMatch.range.first)
                } else {
                    fullHtml
                }

                val queryTokens = extractMeaningfulTokens(effectiveQuery)
                val queryNorm = normalizeSearchText(effectiveQuery)
                val minTokensRequired = if (queryTokens.size <= 2) max(1, queryTokens.size) else 2
                val minPriceFloor = if (referenceBuyPrice > 0.0) max(8.0, referenceBuyPrice * 0.7) else 8.0

                val cards = html.split("data-testid=\"l-card\"").drop(1).take(40)
                val matchedPrices = mutableListOf<Double>()

                for (card in cards) {
                    val rawTitle = H4_TITLE_REGEX.find(card)?.groupValues?.getOrNull(1)
                        ?: H6_TITLE_REGEX.find(card)?.groupValues?.getOrNull(1)
                        ?: continue
                    val rawPrice = AD_PRICE_REGEX.find(card)?.groupValues?.getOrNull(1) ?: continue

                    val titleNorm = normalizeSearchText(rawTitle)
                    val isAccessoryNoise = ACCESSORY_WORDS.any { w ->
                        titleNorm.contains(w) && !queryNorm.contains(w)
                    }
                    if (isAccessoryNoise) continue

                    val hits = queryTokens.count { tok -> titleNorm.contains(tok) }
                    if (hits < minTokensRequired) continue

                    val priceMatch = EUR_PRICE_IN_TEXT_REGEX.find(rawPrice) ?: continue
                    val parsed = parseEurNumber(priceMatch.groupValues[1], minVal = 5.0)
                    if (parsed != null && parsed >= minPriceFloor) {
                        matchedPrices.add(parsed)
                    }
                }

                val validPrices = filterIqrOutliers(matchedPrices, referenceBuyPrice)
                if (validPrices.isEmpty()) {
                    olxCache[cacheKey] = CachedOlx(System.currentTimeMillis(), emptySnapshot)
                    return emptySnapshot
                }

                val snapshot = OlxSnapshot(
                    medianPriceEur = medianOf(validPrices),
                    minValidPriceEur = validPrices.first(),
                    competitorsCount = validPrices.size,
                    samplePrices = validPrices.take(9),
                    searchUrl = searchUrl,
                    verifiedLive = true,
                )
                olxCache[cacheKey] = CachedOlx(System.currentTimeMillis(), snapshot)
                snapshot
            }
        } catch (_: Exception) {
            emptySnapshot
        }
    }

    private fun evaluatePortugueseMarket(
        buyPrice: Double,
        shippingCost: Double,
        origin: String,
        ptStoreMin: Double?,
        olxMedian: Double?,
        olxCompetitors: Int,
        minProfitFloor: Double,
        olxVerifiedLive: Boolean,
    ): MarketEval {
        val totalCost = round2(max(0.0, buyPrice) + max(0.0, shippingCost))
        val validPt = ptStoreMin?.takeIf { it > 0.0 }
        val validOlx = olxMedian?.takeIf { it > 0.0 }
        val competitors = max(0, olxCompetitors)
        val saturation = when {
            competitors < 12 -> "LOW"
            competitors <= 32 -> "MEDIUM"
            else -> "HIGH"
        }
        val ptRatio = if (validPt != null && totalCost > 0.0) round2(validPt / totalCost) else null

        if (totalCost <= 0.0 || (validPt == null && validOlx == null)) {
            return MarketEval(
                totalCostEur = totalCost,
                quickSalePriceEur = 0.0,
                negotiationBufferEur = 0.0,
                suggestedListPriceEur = 0.0,
                netProfitEur = round2(-totalCost),
                roiPercent = -100.0,
                ptPriceRatio = ptRatio,
                saturationLevel = saturation,
                score = 0,
                signal = "RED",
                decisionReason = "Sem referência de preço fiável em Portugal. Descartado automaticamente.",
            )
        }

        val quickSale = round2(
            when {
                validPt != null && validOlx != null -> min(validPt * 0.88, validOlx)
                validOlx != null -> validOlx * 0.95
                validPt != null -> validPt * 0.82
                else -> 0.0
            },
        )
        val negotiationBuffer = round2(quickSale * 0.10)
        val netProfit = round2(quickSale - negotiationBuffer - totalCost)
        val roi = if (totalCost > 0.0) round2((netProfit / totalCost) * 100.0) else 0.0
        val suggestedList = roundListPrice(quickSale)

        val profitPts = min(35.0, max(0.0, (netProfit / 35.0) * 35.0))
        val roiPts = min(30.0, max(0.0, (roi / 80.0) * 30.0))
        val satPts = when (saturation) {
            "LOW" -> 20.0
            "MEDIUM" -> 13.0
            else -> 5.0
        }
        val originPts = when {
            origin == "UE" || origin == "PT_LOCAL" -> 10.0
            totalCost < 150.0 -> 7.0
            else -> 0.0
        }
        val ratioPts = if (ptRatio != null) min(5.0, max(0.0, ((ptRatio - 1.2) / 0.8) * 5.0)) else 3.0
        val score = (profitPts + roiPts + satPts + originPts + ratioPts).roundToInt().coerceIn(0, 100)

        val olxTag = if (olxVerifiedLive) "OLX.pt validado ao vivo" else "Baixa concorrência no OLX.pt"

        if (origin == "CHINA_IOSS" && totalCost >= 150.0) {
            return MarketEval(
                totalCostEur = totalCost,
                quickSalePriceEur = quickSale,
                negotiationBufferEur = negotiationBuffer,
                suggestedListPriceEur = suggestedList,
                netProfitEur = netProfit,
                roiPercent = roi,
                ptPriceRatio = ptRatio,
                saturationLevel = saturation,
                score = min(score, 20),
                signal = "RED",
                decisionReason = "Custo total >= 150€ fora da regra IOSS: sujeito a desalfandegamento em Portugal.",
            )
        }

        val floor = max(4.0, minProfitFloor)
        if (netProfit < floor) {
            return MarketEval(
                totalCostEur = totalCost,
                quickSalePriceEur = quickSale,
                negotiationBufferEur = negotiationBuffer,
                suggestedListPriceEur = suggestedList,
                netProfitEur = netProfit,
                roiPercent = roi,
                ptPriceRatio = ptRatio,
                saturationLevel = saturation,
                score = min(score, 35),
                signal = "RED",
                decisionReason = "Falso negócio descartado ($olxTag): lucro líquido abaixo do mínimo de ${floor.roundToInt()}€.",
            )
        }

        if (ptRatio != null && ptRatio < 1.32) {
            return MarketEval(
                totalCostEur = totalCost,
                quickSalePriceEur = quickSale,
                negotiationBufferEur = negotiationBuffer,
                suggestedListPriceEur = suggestedList,
                netProfitEur = netProfit,
                roiPercent = roi,
                ptPriceRatio = ptRatio,
                saturationLevel = saturation,
                score = min(score, 35),
                signal = "RED",
                decisionReason = "Lojas portuguesas vendem demasiado próximo do custo (${String.format(PT_LOCALE, "%.2fx", ptRatio)}).",
            )
        }

        // Micro-capital (<= 12€): se permite DOBRAR ou TRIPLICAR o dinheiro investido (ROI >= 85% e lucro >= 5€), é EXCELENTE NEGÓCIO!
        val isMicroDoubleCapital = totalCost <= 12.0 && netProfit >= max(5.0, floor) && roi >= 85.0
        val greenMinProfit = if (totalCost <= 25.0) max(floor, 10.0) else max(floor, 15.0)

        if ((isMicroDoubleCapital || (netProfit >= greenMinProfit && roi >= 40.0)) &&
            saturation != "HIGH" &&
            (ptRatio == null || ptRatio >= 1.5)
        ) {
            val mult = String.format(PT_LOCALE, "%.1fx", (totalCost + netProfit) / max(1.0, totalCost))
            val reason = if (isMicroDoubleCapital) {
                "MICRO-CAPITAL ($olxTag): multiplica o investimento em $mult (+${String.format(PT_LOCALE, "%.2f€", netProfit)} líquidos)."
            } else {
                "EXCELENTE NEGÓCIO ($olxTag): lucro líquido de ${String.format(PT_LOCALE, "%.2f€", netProfit)} (${String.format(PT_LOCALE, "%.0f%%", roi)} ROI) com folga de 10%."
            }
            return MarketEval(
                totalCostEur = totalCost,
                quickSalePriceEur = quickSale,
                negotiationBufferEur = negotiationBuffer,
                suggestedListPriceEur = suggestedList,
                netProfitEur = netProfit,
                roiPercent = roi,
                ptPriceRatio = ptRatio,
                saturationLevel = saturation,
                score = max(score, 74),
                signal = "GREEN",
                decisionReason = reason,
            )
        }

        return MarketEval(
            totalCostEur = totalCost,
            quickSalePriceEur = quickSale,
            negotiationBufferEur = negotiationBuffer,
            suggestedListPriceEur = suggestedList,
            netProfitEur = netProfit,
            roiPercent = roi,
            ptPriceRatio = ptRatio,
            saturationLevel = saturation,
            score = score.coerceIn(50, 72),
            signal = "YELLOW",
            decisionReason = "NEGÓCIO VIÁVEL ($olxTag): lucro líquido estimado de ${String.format(PT_LOCALE, "%.2f€", netProfit)} (${String.format(PT_LOCALE, "%.0f%%", roi)} ROI).",
        )
    }

    private fun selectSeeds(
        category: String?,
        customFocus: String,
        maxBudget: Double,
        batchOffset: Int,
    ): List<AliSeed> {
        val isMicro = maxBudget <= 15.0
        val safeOffset = max(0, batchOffset)

        if (customFocus.length >= 2) {
            val cat = category?.takeIf { it in VALID_CATEGORIES } ?: inferCategory(customFocus)
            return listOf(
                AliSeed(
                    slug = customFocus,
                    cat = cat,
                    olxQueryPt = customFocus,
                    ptStoreName = "Worten / Lojas PT",
                    ptTypicalMultiplier = if (isMicro) 2.8 else 2.25,
                    minRealDeviceEur = if (isMicro) 2.5 else 7.0,
                ),
            )
        }

        val sourceMap = if (isMicro) MICRO_SEEDS_BY_CATEGORY else STANDARD_SEEDS_BY_CATEGORY

        if (category != null && category in sourceMap) {
            val allCat = sourceMap.getValue(category)
            val batchSize = 4
            val startIdx = (safeOffset * batchSize) % allCat.size
            return (0 until min(batchSize, allCat.size)).map { i ->
                allCat[(startIdx + i) % allCat.size]
            }
        }

        val interleaved = mutableListOf<AliSeed>()
        val maxLen = VALID_CATEGORIES.maxOf { sourceMap.getValue(it).size }
        for (idx in 0 until maxLen) {
            for (cat in VALID_CATEGORIES) {
                val list = sourceMap.getValue(cat)
                if (idx < list.size) interleaved.add(list[idx])
            }
        }

        val batchSize = 6
        val startIdx = (safeOffset * batchSize) % interleaved.size
        return (0 until min(batchSize, interleaved.size)).map { i ->
            interleaved[(startIdx + i) % interleaved.size]
        }
    }

    private fun filterIqrOutliers(prices: List<Double>, referenceBuyPrice: Double): List<Double> {
        if (prices.isEmpty()) return emptyList()
        val floor = if (referenceBuyPrice > 0.0) max(8.0, referenceBuyPrice * 0.65) else 8.0
        val aboveFloor = prices.filter { it >= floor }
        val sorted = (if (aboveFloor.isNotEmpty()) aboveFloor else prices).sorted()
        if (sorted.size < 4) return sorted

        val q1 = sorted[sorted.size / 4]
        val q3 = sorted[(3 * sorted.size) / 4]
        val iqr = max(q3 - q1, 1.0)
        val low = max(floor, q1 - 1.5 * iqr)
        val high = q3 + 1.5 * iqr
        val filtered = sorted.filter { it in low..high }
        return if (filtered.isNotEmpty()) filtered else sorted
    }

    private fun medianOf(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            round2((sorted[mid - 1] + sorted[mid]) / 2.0)
        } else {
            round2(sorted[mid])
        }
    }

    private fun parseTradeCount(tradeObj: JSONObject?): Int {
        if (tradeObj == null) return 0
        val realCount = tradeObj.optInt("realTradeCount", 0)
        if (realCount > 0) return realCount
        val desc = tradeObj.optString("tradeDesc").replace(",", "")
        val m = Regex("(\\d+)").find(desc)
        return m?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun parseEurNumber(raw: String, minVal: Double): Double? {
        val cleaned = raw
            .replace("€", "")
            .replace("\u00a0", "")
            .replace(Regex("\\s+"), "")
            .replace(Regex("[^\\d.,]"), "")
            .trim()
        if (cleaned.isEmpty()) return null
        val normalized = if (cleaned.contains(",") && cleaned.contains(".")) {
            cleaned.replace(".", "").replace(",", ".")
        } else {
            cleaned.replace(",", ".")
        }
        val value = normalized.toDoubleOrNull() ?: return null
        if (value < minVal || value > 15000.0) return null
        return round2(value)
    }

    private fun normalizeSearchText(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return DIACRITICS_REGEX.replace(decomposed, "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun extractMeaningfulTokens(text: String): List<String> =
        normalizeSearchText(text)
            .split(" ")
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .distinct()

    private fun cleanPortugueseDisplayTitle(rawTitle: String, fallbackNichePt: String): String {
        val trimmed = rawTitle.replace(Regex("\\s+"), " ").trim()
        if (trimmed.length <= 72) return trimmed
        val cut = trimmed.take(72)
        val lastSpace = cut.lastIndexOf(' ')
        return if (lastSpace > 24) cut.substring(0, lastSpace) else cut.ifBlank { fallbackNichePt }
    }

    private fun extractBrand(title: String): String {
        val upper = title.uppercase(Locale.ROOT)
        for (brand in KNOWN_BRANDS) {
            if (upper.contains(brand)) return brand
        }
        return title.split(" ").firstOrNull { it.length >= 3 && it.all { ch -> ch.isLetter() } } ?: "AliExpress"
    }

    private fun inferCategory(text: String): String {
        val norm = normalizeSearchText(text)
        return when {
            Regex("carro|auto|obd|carplay|dashcam|pneu|arrancador|polidora").containsMatchIn(norm) -> "AUTO"
            Regex("laser|motosserra|chave|aparafusadora|multimetro|paquimetro|soldar|poda|ferramenta").containsMatchIn(norm) -> "TOOLS"
            Regex("cafe|vapor|vacuo|cabelo|barba|balanca|desumidificador|massagem|cozinha|picadora").containsMatchIn(norm) -> "HOME"
            else -> "TECH"
        }
    }

    private fun extractQueryFromInput(input: String): String {
        val trimmed = input.trim()
        if (!trimmed.startsWith("http", ignoreCase = true)) return trimmed
        val withoutQuery = trimmed.substringBefore("?")
        val segment = withoutQuery.substringAfterLast("/").substringBeforeLast(".")
        val cleaned = segment.replace(Regex("[-_]+"), " ").replace(Regex("\\d{8,}"), "").trim()
        return if (cleaned.length >= 3) cleaned else "Produto AliExpress"
    }

    private fun buildStoreName(ordersText: String?, rating: Double?): String {
        val parts = mutableListOf("AliExpress PT")
        if (rating != null) parts.add("★${String.format(PT_LOCALE, "%.1f", rating)}")
        if (!ordersText.isNullOrBlank()) parts.add(ordersText)
        return parts.joinToString(" · ")
    }

    private fun stableIdFor(productId: String): Int {
        val tail = productId.takeLast(8).toIntOrNull()
        return if (tail != null && tail > 0) tail else (abs(productId.hashCode()) % 900_000_000) + 1000
    }

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun round2(n: Double): Double = (n * 100.0).roundToInt() / 100.0

    private fun roundListPrice(target: Double): Double {
        val withMargin = target * 1.10
        return if (withMargin >= 50.0) ceil(withMargin / 5.0) * 5.0 else ceil(withMargin)
    }

    companion object {
        private val PT_LOCALE = Locale("pt", "PT")
        private val VALID_CATEGORIES = listOf("AUTO", "TECH", "TOOLS", "HOME")
        private val DIACRITICS_REGEX = Regex("[\\p{InCombiningDiacriticalMarks}]")
        private val PRODUCT_ID_REGEX = Regex("\"productId\":\"(\\d{10,})\"")
        private val WAF_REGEX = Regex("punish\\?x5secdata|_____tmd_____", RegexOption.IGNORE_CASE)
        private val SIMILAR_ADS_REGEX = Regex("An[uú]ncios\\s+semelhantes|Resultados\\s+semelhantes", RegexOption.IGNORE_CASE)
        private val H4_TITLE_REGEX = Regex("<h4[^>]*>([^<]{2,140})<", RegexOption.IGNORE_CASE)
        private val H6_TITLE_REGEX = Regex("<h6[^>]*>([^<]{2,140})<", RegexOption.IGNORE_CASE)
        private val AD_PRICE_REGEX = Regex("data-testid=\"ad-price\"[^>]*>([^<]{1,40})<", RegexOption.IGNORE_CASE)
        private val EUR_PRICE_IN_TEXT_REGEX = Regex("(\\d{1,4}(?:[\\s.]\\d{3})*(?:[.,]\\d{1,2})?)\\s*€")

        private val FAST_SHIPPING_REGEX = Regex(
            "Ships from Spain|Ships from Europe|Ships from Poland|Ships from France|Ships from Germany|Armazém|No import charges|Choice|Free shipping",
            RegexOption.IGNORE_CASE,
        )
        private val STRICT_EU_REGEX = Regex(
            "Ships from Spain|Ships from Europe|Ships from Poland|Ships from France|Ships from Germany|Local\\+|Envio da Espanha",
            RegexOption.IGNORE_CASE,
        )
        private val SPARE_PART_NOISE_REGEX = Regex(
            "\\b(only\\s*bag|storage\\s*bag|carrying\\s*case|eva\\s*case|protective\\s*case|silicone\\s*case|replacement\\s*chain|saw\\s*chain|guide\\s*bar|clamp\\s*only|alligator\\s*clip|jumper\\s*cable\\s*only|battery\\s*adapter|wall\\s*mount|bracket\\s*only|tripod\\s*only|filter\\s*only|hepa\\s*filter|dust\\s*bag|nozzle\\s*only|blade\\s*only|replacement\\s*blade|screen\\s*protector|tempered\\s*glass|watch\\s*strap|watch\\s*band|sticker|decal|shell\\s*only|bare\\s*case|empty\\s*box|extension\\s*cable|charging\\s*cable|power\\s*cord|lens\\s*cap|remote\\s*only)\\b",
            RegexOption.IGNORE_CASE,
        )

        private val STOP_WORDS = setOf(
            "de", "da", "do", "das", "dos", "para", "com", "sem", "em", "na", "no", "por",
            "the", "and", "for", "with", "pro", "plus", "mini", "max", "ultra", "novo", "nova",
            "portatil", "eletrico", "eletrica", "electric", "portable", "wireless", "smart", "auto", "carro",
        )

        private val ACCESSORY_WORDS = listOf(
            "suporte", "capa", "pelicula", "camara de ar", "avariado", "avariada",
            "para pecas", "pecas", "caixa vazia", "manual", "adaptador de cabo", "correia",
            "bateria avulso", "so bateria", "carregador avulso", "mala vazia",
        )

        private val KNOWN_BRANDS = listOf(
            "BASEUS", "UGREEN", "XIAOMI", "ANKER", "ESSAGER", "TOOCKI", "KEMEI", "VGR",
            "HILDA", "DEKO", "ANENG", "KAIWEETS", "MAGCUBIC", "LENOVO", "QCY", "HAYLOU",
            "AUTEL", "KONNWEI", "CARLIN", "70MAI", "YI", "IMOU", "REOLINK",
        )

        // 32 nichos standard (15€–150€) com elevada margem comprovada em Portugal
        private val STANDARD_SEEDS_BY_CATEGORY: Map<String, List<AliSeed>> = mapOf(
            "AUTO" to listOf(
                AliSeed("arrancador-bateria-carro", "AUTO", "arrancador bateria carro", "Norauto / Worten", 2.35, 14.0, Regex("jump|starter|arrancador|booster|power\\s*bank|battery", RegexOption.IGNORE_CASE)),
                AliSeed("wireless-carplay-adapter", "AUTO", "carplay sem fios", "Worten / Norauto", 2.40, 9.0, Regex("carplay|android\\s*auto|dongle|box|adapter", RegexOption.IGNORE_CASE)),
                AliSeed("compressor-ar-portatil-carro", "AUTO", "compressor ar portatil", "Norauto / Leroy Merlin", 2.25, 11.0, Regex("compressor|inflator|pump|bomba|tire|pneu|air", RegexOption.IGNORE_CASE)),
                AliSeed("dashcam-carro-wifi", "AUTO", "dashcam carro", "Worten / Norauto", 2.30, 12.0, Regex("dash|cam|dvr|camera|recorder|1080|4k", RegexOption.IGNORE_CASE)),
                AliSeed("scanner-obd2-carro", "AUTO", "maquina diagnostico obd2", "Norauto / PCDiga", 2.40, 10.0, Regex("obd|scanner|diagnostic|diagnostico|code\\s*reader", RegexOption.IGNORE_CASE)),
                AliSeed("cordless-car-polisher-waxing", "AUTO", "polidora carro sem fios", "Norauto / Leroy Merlin", 2.35, 13.0, Regex("polisher|polishing|wax|buffer|cordless|car|polidora", RegexOption.IGNORE_CASE)),
                AliSeed("cordless-car-vacuum-cleaner-brushless", "AUTO", "aspirador carro sem fios", "Norauto / Worten", 2.30, 11.0, Regex("vacuum|cleaner|suction|blower|cordless|car|aspirador", RegexOption.IGNORE_CASE)),
                AliSeed("car-rear-view-camera-monitor-kit", "AUTO", "camara marcha atras carro", "Norauto / Worten", 2.35, 12.0, Regex("rear|backup|reverse|parking|camera|monitor|screen|car", RegexOption.IGNORE_CASE)),
            ),
            "TECH" to listOf(
                AliSeed("camera-vigilancia-solar-wifi", "TECH", "camera vigilancia solar", "Worten / Leroy Merlin", 2.35, 15.0, Regex("camera|camara|solar|wifi|ptz|security|cctv|4g", RegexOption.IGNORE_CASE)),
                AliSeed("hy300-projector-wifi", "TECH", "projetor hy300", "Worten / Radio Popular", 2.35, 18.0, Regex("projector|projetor|proyector|hy300|hy320|4k|android|wifi", RegexOption.IGNORE_CASE)),
                AliSeed("r36s-retro-handheld-console", "TECH", "consola r36s", "Worten / FNAC", 2.30, 16.0, Regex("r36s|console|consola|handheld|retro|game|ips", RegexOption.IGNORE_CASE)),
                AliSeed("carregador-gan-100w", "TECH", "carregador gan 100w", "PCDiga / Worten", 2.25, 10.0, Regex("gan|charger|carregador|65w|100w|120w|140w", RegexOption.IGNORE_CASE)),
                AliSeed("endoscope-camera-screen", "TECH", "camara endoscopica", "Leroy Merlin / PCDiga", 2.35, 13.0, Regex("endoscope|borescope|inspection|camera|screen|ips|lens", RegexOption.IGNORE_CASE)),
                AliSeed("wireless-mechanical-keyboard-rgb", "TECH", "teclado mecanico sem fios", "PCDiga / Worten", 2.30, 15.0, Regex("keyboard|mechanical|switch|rgb|wireless|bluetooth|gaming", RegexOption.IGNORE_CASE)),
                AliSeed("anc-bluetooth-headphones-over-ear", "TECH", "auscultadores bluetooth anc", "Worten / FNAC", 2.30, 13.0, Regex("headphone|headset|anc|noise|cancel|bluetooth|wireless|ear", RegexOption.IGNORE_CASE)),
                AliSeed("smartwatch-amoled-gps-call", "TECH", "smartwatch amoled gps", "Worten / PCDiga", 2.30, 14.0, Regex("smartwatch|watch|amoled|gps|call|sport|relogio", RegexOption.IGNORE_CASE)),
            ),
            "TOOLS" to listOf(
                AliSeed("chave-impacto-bateria", "TOOLS", "chave impacto bateria", "Leroy Merlin / Maxmat", 2.35, 16.0, Regex("wrench|impact|chave|impacto|brushless|torque|drill", RegexOption.IGNORE_CASE)),
                AliSeed("nivel-laser-360", "TOOLS", "nivel laser 360", "Leroy Merlin / Maxmat", 2.35, 13.0, Regex("laser|level|nivel|360|line|16|12", RegexOption.IGNORE_CASE)),
                AliSeed("mini-motosserra-bateria", "TOOLS", "mini motosserra bateria", "Leroy Merlin / Agriloja", 2.30, 14.0, Regex("chainsaw|motosserra|saw|serra|pruning|brushless", RegexOption.IGNORE_CASE)),
                AliSeed("aparafusadora-eletrica-precisao", "TOOLS", "aparafusadora eletrica", "Leroy Merlin / Worten", 2.25, 9.0, Regex("screwdriver|aparafusadora|drill|bit|electric|cordless", RegexOption.IGNORE_CASE)),
                AliSeed("lavadora-alta-pressao-bateria", "TOOLS", "maquina lavar alta pressao bateria", "Leroy Merlin / Norauto", 2.30, 14.0, Regex("washer|lavadora|pressure|pressao|car\\s*wash|spray|gun", RegexOption.IGNORE_CASE)),
                AliSeed("electric-pruning-shears-cordless", "TOOLS", "tesoura poda eletrica bateria", "Leroy Merlin / Agriloja", 2.40, 16.0, Regex("pruning|shear|secateur|scissor|branch|cutter|cordless|brushless", RegexOption.IGNORE_CASE)),
                AliSeed("laser-distance-meter-100m", "TOOLS", "medidor distancia laser", "Leroy Merlin / Maxmat", 2.35, 11.0, Regex("laser|distance|rangefinder|meter|measure|tape|digital", RegexOption.IGNORE_CASE)),
                AliSeed("cordless-paint-sprayer-electric", "TOOLS", "pistola pintura eletrica", "Leroy Merlin / Maxmat", 2.35, 14.0, Regex("paint|sprayer|spray\\s*gun|hvlp|cordless|electric", RegexOption.IGNORE_CASE)),
            ),
            "HOME" to listOf(
                AliSeed("portable-espresso-coffee-maker", "HOME", "maquina cafe portatil", "Worten / Radio Popular", 2.35, 15.0, Regex("coffee|espresso|cafe|maker|maquina|portable|capsule|3\\s*in\\s*1", RegexOption.IGNORE_CASE)),
                AliSeed("handheld-steam-cleaner", "HOME", "maquina limpeza vapor", "Worten / Leroy Merlin", 2.35, 14.0, Regex("steam|vapor|cleaner|limpeza|pressurized|high\\s*temperature", RegexOption.IGNORE_CASE)),
                AliSeed("vacuum-sealer-food-machine", "HOME", "maquina embalar vacuo", "Worten / Radio Popular", 2.30, 12.0, Regex("vacuum|sealer|vacuo|embalar|food|packaging|machine", RegexOption.IGNORE_CASE)),
                AliSeed("compressed-air-duster-jet-fan", "HOME", "soprador ar eletrico", "PCDiga / Worten", 2.35, 11.0, Regex("duster|blower|fan|jet|turbo|soprador|air", RegexOption.IGNORE_CASE)),
                AliSeed("maquina-cortar-cabelo-profissional", "HOME", "maquina cortar cabelo profissional", "Worten / Radio Popular", 2.35, 12.0, Regex("clipper|trimmer|hair|cabelo|barber|shaver|kemei|vgr", RegexOption.IGNORE_CASE)),
                AliSeed("mini-dehumidifier-electric-home", "HOME", "desumidificador portatil", "Worten / Leroy Merlin", 2.35, 15.0, Regex("dehumidifier|humidity|moisture|absorber|air\\s*dryer|desumidificador", RegexOption.IGNORE_CASE)),
                AliSeed("handheld-garment-steamer-iron", "HOME", "ferro engomar vapor vertical", "Worten / Radio Popular", 2.30, 12.0, Regex("steamer|iron|garment|clothes|vapor|portable|handheld", RegexOption.IGNORE_CASE)),
                AliSeed("fascia-massage-gun-deep-tissue", "HOME", "pistola massagem muscular", "Worten / Decathlon", 2.30, 12.0, Regex("massage|fascia|gun|percussion|muscle|massager", RegexOption.IGNORE_CASE)),
            ),
        )

        // 32 nichos micro-capital (2,50€–12€ na AliExpress PT -> revenda 15€–32€ = dobrar/triplicar 10€)
        private val MICRO_SEEDS_BY_CATEGORY: Map<String, List<AliSeed>> = mapOf(
            "AUTO" to listOf(
                AliSeed("obd2-bluetooth-car-scanner", "AUTO", "obd2 bluetooth carro", "Norauto / Worten", 3.0, 2.8, Regex("obd|elm327|scanner|diagnostic|bluetooth|reader|car", RegexOption.IGNORE_CASE)),
                AliSeed("bluetooth-fm-transmitter-car-charger", "AUTO", "transmissor fm bluetooth carro", "Norauto / Worten", 2.9, 3.0, Regex("fm|transmitter|bluetooth|car|charger|usb|qc|pd", RegexOption.IGNORE_CASE)),
                AliSeed("magsafe-car-phone-holder-mount", "AUTO", "suporte telemovel carro magsafe", "Worten / Norauto", 2.8, 3.0, Regex("magsafe|magnetic|holder|mount|car|phone|stand|charger", RegexOption.IGNORE_CASE)),
                AliSeed("car-led-ambient-light-rgb", "AUTO", "luz led interior carro rgb", "Norauto / Worten", 2.9, 3.0, Regex("led|ambient|rgb|strip|car|interior|light|app", RegexOption.IGNORE_CASE)),
                AliSeed("digital-tire-pressure-gauge-lcd", "AUTO", "medidor pressao pneus digital", "Norauto / Leroy Merlin", 2.9, 2.8, Regex("tire|tyre|pressure|gauge|digital|psi|bar|car", RegexOption.IGNORE_CASE)),
                AliSeed("car-windshield-sunshade-umbrella", "AUTO", "para sol carro guarda chuva", "Norauto / Worten", 2.9, 3.0, Regex("sunshade|umbrella|windshield|car|uv|sun|shade|visor", RegexOption.IGNORE_CASE)),
                AliSeed("car-trunk-storage-organizer-box", "AUTO", "organizador mala carro", "Norauto / Leroy Merlin", 2.9, 3.5, Regex("trunk|organizer|storage|bag|box|foldable|car|boot", RegexOption.IGNORE_CASE)),
                AliSeed("car-seat-gap-organizer-usb", "AUTO", "organizador banco carro", "Norauto / Worten", 2.8, 3.0, Regex("gap|filler|organizer|seat|pocket|storage|car|box", RegexOption.IGNORE_CASE)),
            ),
            "TECH" to listOf(
                AliSeed("wireless-lavalier-microphone-usb-c", "TECH", "microfone lapela sem fios", "Worten / FNAC", 3.0, 3.5, Regex("mic|microphone|lavalier|wireless|lapel|type|usb|iphone", RegexOption.IGNORE_CASE)),
                AliSeed("smart-air-tag-gps-tracker-find-my", "TECH", "localizador gps smart tag", "Worten / PCDiga", 3.0, 2.8, Regex("tag|tracker|finder|find\\s*my|gps|smart|anti|key|apple", RegexOption.IGNORE_CASE)),
                AliSeed("usb-c-hub-hdmi-4k-multiport", "TECH", "hub usb c hdmi", "PCDiga / Worten", 2.9, 3.5, Regex("hub|usb|type\\s*c|hdmi|adapter|dock|4k|pd|in\\s*1", RegexOption.IGNORE_CASE)),
                AliSeed("gan-65w-fast-charger-usb-c", "TECH", "carregador gan 65w", "PCDiga / Worten", 2.9, 3.5, Regex("gan|charger|65w|100w|usb|pd|fast|quick", RegexOption.IGNORE_CASE)),
                AliSeed("mini-bluetooth-thermal-printer-pocket", "TECH", "mini impressora termica portatil", "Worten / FNAC", 2.9, 4.5, Regex("printer|thermal|pocket|mini|bluetooth|label|photo", RegexOption.IGNORE_CASE)),
                AliSeed("tuya-wifi-smart-plug-power-monitor", "TECH", "tomada inteligente wifi", "Leroy Merlin / Worten", 2.9, 3.0, Regex("smart|plug|socket|wifi|tuya|alexa|energy|monitor|16a|20a", RegexOption.IGNORE_CASE)),
                AliSeed("bluetooth-5-3-tws-earbuds-led", "TECH", "auriculares bluetooth sem fios", "Worten / PCDiga", 2.9, 3.0, Regex("earbud|earphone|headphone|tws|bluetooth|wireless|anc", RegexOption.IGNORE_CASE)),
                AliSeed("selfie-stick-tripod-bluetooth-led", "TECH", "tripe telemovel bluetooth", "Worten / FNAC", 2.9, 3.5, Regex("tripod|selfie|stick|gimbal|stabilizer|bluetooth|phone|stand", RegexOption.IGNORE_CASE)),
            ),
            "TOOLS" to listOf(
                AliSeed("digital-multimeter-lcd-voltmeter", "TOOLS", "multimetro digital", "Leroy Merlin / Maxmat", 2.9, 3.5, Regex("multimeter|voltmeter|tester|digital|lcd|ohm|voltage|meter", RegexOption.IGNORE_CASE)),
                AliSeed("rechargeable-led-headlamp-sensor", "TOOLS", "lanterna frontal led recarregavel", "Decathlon / Leroy Merlin", 2.9, 3.0, Regex("headlamp|headlight|led|cob|torch|flashlight|sensor|rechargeable|usb", RegexOption.IGNORE_CASE)),
                AliSeed("precision-screwdriver-set-magnetic", "TOOLS", "kit chaves precisao", "Leroy Merlin / Worten", 2.9, 3.0, Regex("screwdriver|bit|precision|repair|kit|magnetic|tool|set", RegexOption.IGNORE_CASE)),
                AliSeed("digital-vernier-caliper-150mm", "TOOLS", "paquimetro digital", "Leroy Merlin / Maxmat", 2.9, 3.5, Regex("caliper|vernier|micrometer|digital|150mm|ruler|gauge|stainless", RegexOption.IGNORE_CASE)),
                AliSeed("electric-soldering-iron-kit-adjustable", "TOOLS", "ferro soldar eletrico kit", "Leroy Merlin / PCDiga", 2.9, 3.5, Regex("solder|soldering|iron|welding|kit|temperature|60w|80w|usb", RegexOption.IGNORE_CASE)),
                AliSeed("contour-gauge-profile-duplicator-lock", "TOOLS", "medidor contornos perfis", "Leroy Merlin / Maxmat", 2.9, 3.0, Regex("contour|profile|gauge|duplicator|shape|ruler|lock|woodworking", RegexOption.IGNORE_CASE)),
                AliSeed("mini-electric-engraving-pen-usb", "TOOLS", "caneta gravacao eletrica", "Leroy Merlin / Worten", 2.9, 3.5, Regex("engrav|rotary|grinder|pen|drill|mini|cordless|usb|tool", RegexOption.IGNORE_CASE)),
                AliSeed("non-contact-voltage-tester-pen-lcd", "TOOLS", "detetor tensao eletrica", "Leroy Merlin / Maxmat", 2.9, 3.0, Regex("voltage|detector|tester|pen|ncv|electrical|sensor|ac|lcd", RegexOption.IGNORE_CASE)),
            ),
            "HOME" to listOf(
                AliSeed("t9-hair-trimmer-usb-rechargeable", "HOME", "maquina cortar cabelo barba", "Worten / Radio Popular", 3.0, 3.0, Regex("trimmer|clipper|hair|shaver|t9|barber|beard|usb", RegexOption.IGNORE_CASE)),
                AliSeed("electric-lint-remover-usb-rechargeable", "HOME", "papa borbotos eletrico", "Worten / Radio Popular", 2.9, 3.0, Regex("lint|remover|shaver|fabric|fuzz|sweater|usb|rechargeable", RegexOption.IGNORE_CASE)),
                AliSeed("digital-coffee-kitchen-scale-timer", "HOME", "balanca digital precisao cozinha", "Worten / Leroy Merlin", 2.8, 3.5, Regex("scale|digital|coffee|kitchen|timer|gram|0\\.1g|lcd", RegexOption.IGNORE_CASE)),
                AliSeed("motion-sensor-led-closet-light-usb", "HOME", "luz led sensor movimento armario", "Leroy Merlin / IKEA", 2.9, 2.8, Regex("sensor|motion|led|light|cabinet|closet|lamp|rechargeable|magnetic", RegexOption.IGNORE_CASE)),
                AliSeed("electric-milk-frother-usb-rechargeable", "HOME", "espumador leite eletrico", "Worten / Radio Popular", 2.9, 3.0, Regex("frother|whisk|mixer|milk|coffee|foam|electric|usb", RegexOption.IGNORE_CASE)),
                AliSeed("portable-mini-blender-usb-juicer", "HOME", "liquidificadora portatil usb", "Worten / Radio Popular", 2.9, 4.0, Regex("blender|juicer|smoothie|cup|portable|usb|mini|mixer", RegexOption.IGNORE_CASE)),
                AliSeed("electric-mini-garlic-chopper-usb", "HOME", "picadora eletrica portatil", "Worten / Radio Popular", 2.9, 3.0, Regex("chopper|mincer|garlic|food|processor|electric|usb|mini", RegexOption.IGNORE_CASE)),
                AliSeed("ultrasonic-cleaner-glasses-jewelry", "HOME", "limpador ultrassonico oculos", "Worten / Leroy Merlin", 2.9, 4.0, Regex("ultrasonic|cleaner|glasses|jewelry|watch|washing|machine", RegexOption.IGNORE_CASE)),
            ),
        )
    }
}
