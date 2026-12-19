// /android/app/src/main/java/pt/radarflip/app/data/remote/DynamicBaseUrlInterceptor.kt
package pt.radarflip.app.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import pt.radarflip.app.data.preferences.SettingsRepository
import java.io.IOException

/**
 * Reencaminha dinamicamente todos os pedidos Retrofit para o URL do servidor FastAPI
 * guardado no Jetpack DataStore em tempo real — permite mudar de domínio/IP nas
 * Definições da app sem voltar a compilar o APK.
 */
class DynamicBaseUrlInterceptor(
    private val settingsRepository: SettingsRepository,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val configuredUrlRaw = SettingsRepository.normalizeServerUrl(
            settingsRepository.currentSettings.value.serverUrl,
        )
        val parsedBaseUrl = configuredUrlRaw.toHttpUrlOrNull()
            ?: throw IOException("URL do servidor inválido nas Definições: $configuredUrlRaw")

        val basePathSegments = parsedBaseUrl.pathSegments.filter { it.isNotBlank() }
        val requestPathSegments = originalRequest.url.pathSegments.filter { it.isNotBlank() }

        val newUrlBuilder = originalRequest.url.newBuilder()
            .scheme(parsedBaseUrl.scheme)
            .host(parsedBaseUrl.host)
            .port(parsedBaseUrl.port)
            .encodedPath("/")

        for (segment in basePathSegments) {
            newUrlBuilder.addPathSegment(segment)
        }
        for (segment in requestPathSegments) {
            newUrlBuilder.addPathSegment(segment)
        }

        val updatedRequest = originalRequest.newBuilder()
            .url(newUrlBuilder.build())
            .build()

        return chain.proceed(updatedRequest)
    }
}
