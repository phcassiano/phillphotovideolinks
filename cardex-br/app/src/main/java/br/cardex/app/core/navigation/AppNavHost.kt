package br.cardex.app.core.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Garage
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import br.cardex.app.feature.achievements.AchievementsScreen
import br.cardex.app.feature.collection.CollectionScreen
import br.cardex.app.feature.garage.CarDetailScreen
import br.cardex.app.feature.garage.GarageScreen
import br.cardex.app.feature.home.HomeScreen
import br.cardex.app.feature.onboarding.OnboardingScreen
import br.cardex.app.feature.profile.ProfileScreen
import br.cardex.app.feature.scanner.ScannerScreen
import br.cardex.app.feature.scanresult.ScanResultScreen
import br.cardex.app.feature.settings.PrivacyScreen
import br.cardex.app.feature.settings.SettingsScreen
import kotlin.reflect.KClass

private data class TopLevel(val route: Route, val klass: KClass<*>, val label: String, val icon: ImageVector)

private val topLevel = listOf(
    TopLevel(Route.Home, Route.Home::class, "Início", Icons.Filled.Home),
    TopLevel(Route.Garage, Route.Garage::class, "Garagem", Icons.Filled.Garage),
    TopLevel(Route.Collection, Route.Collection::class, "CarDex", Icons.Filled.Collections),
    TopLevel(Route.Profile, Route.Profile::class, "Perfil", Icons.Filled.Person),
)

@Composable
fun AppNavHost(onboardingDone: Boolean, navController: NavHostController = rememberNavController()) {
    val backStack by navController.currentBackStackEntryAsState()
    val destination = backStack?.destination
    // O destino inicial é decidido uma única vez; mudanças depois são feitas por navegação.
    val start: Route = androidx.compose.runtime.remember { if (onboardingDone) Route.Home else Route.Onboarding }
    val showBottomBar = topLevel.any { t -> destination?.hierarchy?.any { it.hasRoute(t.klass) } == true }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    topLevel.forEach { item ->
                        val selected = destination?.hierarchy?.any { it.hasRoute(item.klass) } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(item.label) },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = start,
            modifier = Modifier.padding(bottom = if (showBottomBar) padding.calculateBottomPadding() else androidx.compose.ui.unit.Dp(0f)),
        ) {
            composable<Route.Onboarding> {
                OnboardingScreen(onFinished = {
                    navController.navigate(Route.Home) { popUpTo<Route.Onboarding> { inclusive = true } }
                }, onOpenPrivacy = { navController.navigate(Route.Privacy) })
            }
            composable<Route.Home> {
                HomeScreen(
                    onScan = { navController.navigate(Route.Scanner) },
                    onOpenCar = { navController.navigate(Route.CarDetail(it)) },
                    onOpenAchievements = { navController.navigate(Route.Achievements) },
                    onOpenGarage = { navController.navigate(Route.Garage) { launchSingleTop = true } },
                )
            }
            composable<Route.Scanner> {
                ScannerScreen(
                    onBack = { navController.popBackStack() },
                    onResult = { navController.navigate(Route.ScanResult) { popUpTo<Route.Scanner> { inclusive = true } } },
                    onOpenSettings = { navController.navigate(Route.Settings) },
                )
            }
            composable<Route.ScanResult> {
                ScanResultScreen(
                    onClose = { navController.popBackStack() },
                    onScanAgain = { navController.navigate(Route.Scanner) { popUpTo<Route.ScanResult> { inclusive = true } } },
                    onOpenCar = { id -> navController.navigate(Route.CarDetail(id)) { popUpTo<Route.ScanResult> { inclusive = true } } },
                    onOpenSettings = { navController.navigate(Route.Settings) },
                )
            }
            composable<Route.Garage> {
                GarageScreen(onOpenCar = { navController.navigate(Route.CarDetail(it)) }, onScan = { navController.navigate(Route.Scanner) })
            }
            composable<Route.CarDetail> { entry ->
                CarDetailScreen(id = entry.toRoute<Route.CarDetail>().id, onBack = { navController.popBackStack() })
            }
            composable<Route.Collection> { CollectionScreen() }
            composable<Route.Achievements> { AchievementsScreen(onBack = { navController.popBackStack() }) }
            composable<Route.Profile> {
                ProfileScreen(
                    onOpenSettings = { navController.navigate(Route.Settings) },
                    onOpenAchievements = { navController.navigate(Route.Achievements) },
                )
            }
            composable<Route.Settings> {
                SettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenPrivacy = { navController.navigate(Route.Privacy) },
                    onDataDeleted = {
                        navController.navigate(Route.Onboarding) { popUpTo(0) { inclusive = true } }
                    },
                )
            }
            composable<Route.Privacy> { PrivacyScreen(onBack = { navController.popBackStack() }) }
        }
    }
}
