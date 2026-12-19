// /android/app/src/main/java/pt/radarflip/app/data/remote/NetworkModule.kt
package pt.radarflip.app.data.remote

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import pt.radarflip.app.BuildConfig
import pt.radarflip.app.data.preferences.SettingsRepository
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object NetworkModule {

    // URL placeholder técnico substituído em tempo real pelo DynamicBaseUrlInterceptor
    private const val PLACEHOLDER_BASE_URL = "http://localhost/"

    fun createApi(settingsRepository: SettingsRepository): RadarFlipApi {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
            redactHeader("X-API-Key")
        }

        val okHttpClient = OkHttpClient.Builder()
            .addInterceptor(DynamicBaseUrlInterceptor(settingsRepository))
            .addInterceptor(AuthInterceptor(settingsRepository))
            .addInterceptor(loggingInterceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        val retrofit = Retrofit.Builder()
            .baseUrl(PLACEHOLDER_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()

        return retrofit.create(RadarFlipApi::class.java)
    }
}
