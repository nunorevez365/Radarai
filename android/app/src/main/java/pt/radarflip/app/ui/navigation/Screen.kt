// /android/app/src/main/java/pt/radarflip/app/ui/navigation/Screen.kt
package pt.radarflip.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.graphics.vector.ImageVector

sealed class Screen(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    data object Radar : Screen("radar", "Radar", Icons.Rounded.Radar)
    data object Simulator : Screen("deal_detail/{dealId}", "Detalhe", Icons.Rounded.Tune) {
        fun createRoute(dealId: Int): String = "deal_detail/$dealId"
        const val DEFAULT_ROUTE = "deal_detail/-1"
    }
    data object Scanner : Screen("scanner", "Scanner", Icons.Rounded.QrCodeScanner)
    data object Portfolio : Screen("portfolio", "Carteira", Icons.Rounded.AccountBalanceWallet)
    data object Settings : Screen("settings", "Definições", Icons.Rounded.Settings)
}
