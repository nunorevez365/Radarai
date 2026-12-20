// /android/app/src/main/java/pt/radarflip/app/ui/navigation/RadarFlipNavHost.kt
package pt.radarflip.app.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import pt.radarflip.app.di.AppContainer
import pt.radarflip.app.ui.screens.DealDetailScreen
import pt.radarflip.app.ui.screens.PortfolioScreen
import pt.radarflip.app.ui.screens.RadarScreen
import pt.radarflip.app.ui.screens.ScannerScreen
import pt.radarflip.app.ui.screens.SettingsScreen
import pt.radarflip.app.ui.theme.RfBackground
import pt.radarflip.app.ui.theme.RfGreen
import pt.radarflip.app.ui.theme.RfGreenContainer
import pt.radarflip.app.ui.theme.RfSurface
import pt.radarflip.app.ui.theme.RfTextSecondary
import pt.radarflip.app.ui.viewmodel.DealDetailViewModel
import pt.radarflip.app.ui.viewmodel.PortfolioViewModel
import pt.radarflip.app.ui.viewmodel.RadarViewModel
import pt.radarflip.app.ui.viewmodel.ScannerViewModel
import pt.radarflip.app.ui.viewmodel.SettingsViewModel

@Composable
fun RadarFlipAppRoot(container: AppContainer) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val bottomTabs = listOf(
        Screen.Radar,
        Screen.Simulator,
        Screen.Scanner,
        Screen.Portfolio,
        Screen.Settings,
    )

    Scaffold(
        containerColor = RfBackground,
        bottomBar = {
            NavigationBar(containerColor = RfSurface) {
                bottomTabs.forEach { screen ->
                    val targetRoute = if (screen == Screen.Simulator) Screen.Simulator.DEFAULT_ROUTE else screen.route
                    val selected = if (screen == Screen.Simulator) {
                        currentRoute?.startsWith("deal_detail") == true
                    } else {
                        currentRoute == screen.route
                    }

                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(targetRoute) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = screen != Screen.Simulator
                            }
                        },
                        icon = { Icon(screen.icon, contentDescription = screen.label) },
                        label = {
                            Text(
                                text = screen.label,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = RfGreen,
                            selectedTextColor = RfGreen,
                            indicatorColor = RfGreenContainer,
                            unselectedIconColor = RfTextSecondary,
                            unselectedTextColor = RfTextSecondary,
                        ),
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Radar.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(Screen.Radar.route) {
                val vm: RadarViewModel = viewModel(
                    factory = RadarViewModel.Factory(container.dealRepository),
                )
                RadarScreen(
                    viewModel = vm,
                    onDealClick = { dealId ->
                        navController.navigate(Screen.Simulator.createRoute(dealId))
                    },
                    onGoToSettings = {
                        navController.navigate(Screen.Settings.route)
                    },
                )
            }

            composable(
                route = Screen.Simulator.route,
                arguments = listOf(navArgument("dealId") { type = NavType.IntType }),
            ) { backStackEntry ->
                val dealId = backStackEntry.arguments?.getInt("dealId") ?: -1
                val vm: DealDetailViewModel = viewModel(
                    key = "deal_detail_$dealId",
                    factory = DealDetailViewModel.Factory(
                        dealId = dealId,
                        dealRepository = container.dealRepository,
                        portfolioRepository = container.portfolioRepository,
                    ),
                )
                DealDetailScreen(
                    viewModel = vm,
                    canNavigateBack = dealId > 0,
                    onNavigateBack = { navController.popBackStack() },
                )
            }

            composable(Screen.Scanner.route) {
                val vm: ScannerViewModel = viewModel(
                    factory = ScannerViewModel.Factory(
                        dealRepository = container.dealRepository,
                        portfolioRepository = container.portfolioRepository,
                    ),
                )
                ScannerScreen(viewModel = vm)
            }

            composable(Screen.Portfolio.route) {
                val vm: PortfolioViewModel = viewModel(
                    factory = PortfolioViewModel.Factory(container.portfolioRepository),
                )
                PortfolioScreen(viewModel = vm)
            }

            composable(Screen.Settings.route) {
                val vm: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.Factory(
                        settingsRepository = container.settingsRepository,
                        dealRepository = container.dealRepository,
                    ),
                )
                SettingsScreen(viewModel = vm)
            }
        }
    }
}
