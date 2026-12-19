// /android/app/src/main/java/pt/radarflip/app/data/remote/AuthInterceptor.kt
package pt.radarflip.app.data.remote

import okhttp3.Interceptor
import okhttp3.Response
import pt.radarflip.app.data.preferences.SettingsRepository

/**
 * Anexa automaticamente o cabeçalho X-API-Key guardado no DataStore em tempo real.
 */
class AuthInterceptor(
    private val settingsRepository: SettingsRepository,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val apiKey = settingsRepository.currentSettings.value.apiKey.trim()

        val builder = original.newBuilder()
            .header("Accept", "application/json")

        if (apiKey.isNotEmpty()) {
            builder.header("X-API-Key", apiKey)
        }

        return chain.proceed(builder.build())
    }
}
