// /android/app/src/main/java/pt/radarflip/app/di/AppContainer.kt
package pt.radarflip.app.di

import android.content.Context
import pt.radarflip.app.data.local.RadarFlipDatabase
import pt.radarflip.app.data.preferences.SettingsRepository
import pt.radarflip.app.data.remote.NetworkModule
import pt.radarflip.app.data.remote.RadarFlipApi
import pt.radarflip.app.data.repository.DealRepository
import pt.radarflip.app.data.repository.PortfolioRepository

class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    val settingsRepository: SettingsRepository = SettingsRepository(appContext)

    val database: RadarFlipDatabase = RadarFlipDatabase.getInstance(appContext)

    val api: RadarFlipApi = NetworkModule.createApi(settingsRepository)

    val dealRepository: DealRepository = DealRepository(api)

    val portfolioRepository: PortfolioRepository = PortfolioRepository(database.portfolioDao())
}
