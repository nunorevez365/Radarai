// /android/app/src/main/java/pt/radarflip/app/data/remote/dto/ApiDtos.kt
package pt.radarflip.app.data.remote.dto

import com.google.gson.annotations.SerializedName

data class HealthResponseDto(
    @SerializedName("status") val status: String = "",
    @SerializedName("service") val service: String = "",
    @SerializedName("version") val version: String = "",
    @SerializedName("database_ok") val databaseOk: Boolean = false,
    @SerializedName("last_scan_at") val lastScanAt: String? = null,
    @SerializedName("last_scan_status") val lastScanStatus: String = "IDLE",
    @SerializedName("scan_in_progress") val scanInProgress: Boolean = false,
    @SerializedName("active_deals_count") val activeDealsCount: Int = 0,
    @SerializedName("green_deals_count") val greenDealsCount: Int = 0,
    @SerializedName("connectors") val connectors: Map<String, String> = emptyMap(),
)

data class DealDto(
    @SerializedName("id") val id: Int,
    @SerializedName("external_id") val externalId: String,
    @SerializedName("title") val title: String,
    @SerializedName("normalized_model") val normalizedModel: String,
    @SerializedName("brand") val brand: String = "",
    @SerializedName("category") val category: String = "OTHER",
    @SerializedName("store_name") val storeName: String = "",
    @SerializedName("source_connector") val sourceConnector: String = "",
    @SerializedName("source_url") val sourceUrl: String = "",
    @SerializedName("image_url") val imageUrl: String? = null,
    @SerializedName("origin") val origin: String = "UE",
    @SerializedName("buy_price_eur") val buyPriceEur: Double = 0.0,
    @SerializedName("previous_price_eur") val previousPriceEur: Double? = null,
    @SerializedName("shipping_cost_eur") val shippingCostEur: Double = 0.0,
    @SerializedName("total_cost_eur") val totalCostEur: Double = 0.0,
    @SerializedName("pt_store_min_price_eur") val ptStoreMinPriceEur: Double? = null,
    @SerializedName("pt_store_name") val ptStoreName: String? = null,
    @SerializedName("kuantokusta_url") val kuantokustaUrl: String = "",
    @SerializedName("olx_median_price_eur") val olxMedianPriceEur: Double? = null,
    @SerializedName("olx_min_valid_price_eur") val olxMinValidPriceEur: Double? = null,
    @SerializedName("olx_competitors_count") val olxCompetitorsCount: Int = 0,
    @SerializedName("olx_search_url") val olxSearchUrl: String = "",
    @SerializedName("saturation_level") val saturationLevel: String = "LOW",
    @SerializedName("quick_sale_price_eur") val quickSalePriceEur: Double = 0.0,
    @SerializedName("negotiation_buffer_eur") val negotiationBufferEur: Double = 0.0,
    @SerializedName("net_profit_eur") val netProfitEur: Double = 0.0,
    @SerializedName("roi_percent") val roiPercent: Double = 0.0,
    @SerializedName("pt_price_ratio") val ptPriceRatio: Double? = null,
    @SerializedName("score") val score: Int = 0,
    @SerializedName("signal") val signal: String = "RED",
    @SerializedName("decision_reason") val decisionReason: String = "",
    @SerializedName("detected_at") val detectedAt: String = "",
    @SerializedName("updated_at") val updatedAt: String = "",
)

data class DealsListResponseDto(
    @SerializedName("total") val total: Int = 0,
    @SerializedName("last_scan_at") val lastScanAt: String? = null,
    @SerializedName("items") val items: List<DealDto> = emptyList(),
)

data class ScanTriggerResponseDto(
    @SerializedName("started") val started: Boolean = false,
    @SerializedName("already_running") val alreadyRunning: Boolean = false,
    @SerializedName("message") val message: String = "",
    @SerializedName("triggered_at") val triggeredAt: String = "",
)

data class AnalyzeRequestDto(
    @SerializedName("query_or_url") val queryOrUrl: String,
    @SerializedName("buy_price") val buyPrice: Double,
    @SerializedName("shipping_cost") val shippingCost: Double,
    @SerializedName("origin") val origin: String,
)

data class AnalyzeResponseDto(
    @SerializedName("input_query") val inputQuery: String = "",
    @SerializedName("normalized_model") val normalizedModel: String = "",
    @SerializedName("brand") val brand: String = "",
    @SerializedName("category") val category: String = "OTHER",
    @SerializedName("origin") val origin: String = "UE",
    @SerializedName("buy_price_eur") val buyPriceEur: Double = 0.0,
    @SerializedName("shipping_cost_eur") val shippingCostEur: Double = 0.0,
    @SerializedName("total_cost_eur") val totalCostEur: Double = 0.0,
    @SerializedName("pt_store_min_price_eur") val ptStoreMinPriceEur: Double? = null,
    @SerializedName("pt_store_name") val ptStoreName: String? = null,
    @SerializedName("kuantokusta_url") val kuantokustaUrl: String = "",
    @SerializedName("olx_median_price_eur") val olxMedianPriceEur: Double? = null,
    @SerializedName("olx_min_valid_price_eur") val olxMinValidPriceEur: Double? = null,
    @SerializedName("olx_competitors_count") val olxCompetitorsCount: Int = 0,
    @SerializedName("olx_search_url") val olxSearchUrl: String = "",
    @SerializedName("olx_sample_prices") val olxSamplePrices: List<Double> = emptyList(),
    @SerializedName("saturation_level") val saturationLevel: String = "LOW",
    @SerializedName("quick_sale_price_eur") val quickSalePriceEur: Double = 0.0,
    @SerializedName("negotiation_buffer_eur") val negotiationBufferEur: Double = 0.0,
    @SerializedName("net_profit_eur") val netProfitEur: Double = 0.0,
    @SerializedName("roi_percent") val roiPercent: Double = 0.0,
    @SerializedName("pt_price_ratio") val ptPriceRatio: Double? = null,
    @SerializedName("score") val score: Int = 0,
    @SerializedName("signal") val signal: String = "RED",
    @SerializedName("decision_reason") val decisionReason: String = "",
    @SerializedName("warnings") val warnings: List<String> = emptyList(),
    @SerializedName("analyzed_at") val analyzedAt: String = "",
)

data class GenerateAdRequestDto(
    @SerializedName("normalized_model") val normalizedModel: String,
    @SerializedName("brand") val brand: String = "",
    @SerializedName("category") val category: String = "OTHER",
    @SerializedName("condition") val condition: String = "Novo / Selado",
    @SerializedName("target_sale_price_eur") val targetSalePriceEur: Double,
    @SerializedName("pt_store_min_price_eur") val ptStoreMinPriceEur: Double? = null,
    @SerializedName("location") val location: String = "Entrega em mão / Envio CTT Expresso 24h",
    @SerializedName("extra_notes") val extraNotes: String = "",
)

data class GenerateAdResponseDto(
    @SerializedName("olx_title") val olxTitle: String = "",
    @SerializedName("olx_description") val olxDescription: String = "",
    @SerializedName("marketplace_description") val marketplaceDescription: String = "",
    @SerializedName("suggested_list_price") val suggestedListPrice: Double = 0.0,
    @SerializedName("min_acceptable_price") val minAcceptablePrice: Double = 0.0,
    @SerializedName("generated_by") val generatedBy: String = "",
)

data class AlertDealItemDto(
    @SerializedName("id") val id: Int,
    @SerializedName("title") val title: String,
    @SerializedName("normalized_model") val normalizedModel: String,
    @SerializedName("origin") val origin: String,
    @SerializedName("store_name") val storeName: String,
    @SerializedName("total_cost_eur") val totalCostEur: Double,
    @SerializedName("quick_sale_price_eur") val quickSalePriceEur: Double,
    @SerializedName("net_profit_eur") val netProfitEur: Double,
    @SerializedName("roi_percent") val roiPercent: Double,
    @SerializedName("score") val score: Int,
    @SerializedName("signal") val signal: String,
    @SerializedName("detected_at") val detectedAt: String,
)

data class LatestAlertsResponseDto(
    @SerializedName("server_time") val serverTime: String = "",
    @SerializedName("count") val count: Int = 0,
    @SerializedName("alerts") val alerts: List<AlertDealItemDto> = emptyList(),
)
