package br.cardex.app.core.navigation

import kotlinx.serialization.Serializable

sealed interface Route {
    @Serializable data object Onboarding : Route
    @Serializable data object Home : Route
    @Serializable data object Scanner : Route
    @Serializable data object ScanResult : Route
    @Serializable data object Garage : Route
    @Serializable data class CarDetail(val id: Long) : Route
    @Serializable data object Collection : Route
    @Serializable data object Achievements : Route
    @Serializable data object Profile : Route
    @Serializable data object Settings : Route
    @Serializable data object Privacy : Route
}
