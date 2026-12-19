// /android/app/src/main/java/pt/radarflip/app/data/remote/RadarFlipApi.kt
package pt.radarflip.app.data.remote

import pt.radarflip.app.data.remote.dto.AnalyzeRequestDto
import pt.radarflip.app.data.remote.dto.AnalyzeResponseDto
import pt.radarflip.app.data.remote.dto.DealDto
import pt.radarflip.app.data.remote.dto.DealsListResponseDto
import pt.radarflip.app.data.remote.dto.GenerateAdRequestDto
import pt.radarflip.app.data.remote.dto.GenerateAdResponseDto
import pt.radarflip.app.data.remote.dto.HealthResponseDto
import pt.radarflip.app.data.remote.dto.LatestAlertsResponseDto
import pt.radarflip.app.data.remote.dto.ScanTriggerResponseDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface RadarFlipApi {

    @GET("api/health")
    suspend fun getHealth(
        @Query("diagnostic") diagnostic: Boolean = false,
    ): HealthResponseDto

    @GET("api/deals")
    suspend fun getDeals(
        @Query("max_budget") maxBudget: Double? = null,
        @Query("min_profit") minProfit: Double? = null,
        @Query("eu_only") euOnly: Boolean = false,
        @Query("signal") signal: String? = "GREEN,YELLOW",
        @Query("category") category: String? = null,
        @Query("search") search: String? = null,
        @Query("sort_by") sortBy: String = "score_desc",
        @Query("limit") limit: Int = 80,
        @Query("offset") offset: Int = 0,
    ): DealsListResponseDto

    @GET("api/deals/{id}")
    suspend fun getDealById(
        @Path("id") id: Int,
    ): DealDto

    @POST("api/scan/trigger")
    suspend fun triggerScan(): ScanTriggerResponseDto

    @POST("api/analyze")
    suspend fun analyzeManual(
        @Body request: AnalyzeRequestDto,
    ): AnalyzeResponseDto

    @POST("api/generate-ad")
    suspend fun generateAd(
        @Body request: GenerateAdRequestDto,
    ): GenerateAdResponseDto

    @GET("api/alerts/latest")
    suspend fun getLatestAlerts(
        @Query("since_timestamp") sinceTimestamp: String? = null,
        @Query("max_budget") maxBudget: Double? = null,
        @Query("min_profit") minProfit: Double? = null,
        @Query("eu_only") euOnly: Boolean = true,
    ): LatestAlertsResponseDto
}
