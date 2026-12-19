package br.cardex.app.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import br.cardex.app.core.format.Formatters
import br.cardex.app.core.ui.appViewModel
import br.cardex.app.core.ui.components.CarImage
import br.cardex.app.core.ui.components.DrivingWarning
import br.cardex.app.core.ui.components.RarityBadge
import br.cardex.app.core.ui.components.SectionTitle
import br.cardex.app.core.ui.theme.CarDexColors
import br.cardex.app.core.ui.theme.MonoLabel
import br.cardex.app.data.local.prefs.SettingsRepository
import br.cardex.app.data.repository.GarageRepository
import br.cardex.app.data.repository.PlayerProgress
import br.cardex.app.domain.game.MissionEngine
import br.cardex.app.domain.model.GarageCar
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class HomeState(
    val nickname: String = "",
    val progress: PlayerProgress? = null,
    val recent: List<GarageCar> = emptyList(),
)

class HomeViewModel(garage: GarageRepository, settings: SettingsRepository) : ViewModel() {
    val state: StateFlow<HomeState> = combine(garage.observeProgress(), garage.observeCars(), settings.settings) { p, cars, s ->
        HomeState(s.nickname, p, cars.take(10))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())
}

@Composable
fun HomeScreen(
    onScan: () -> Unit,
    onOpenCar: (Long) -> Unit,
    onOpenAchievements: () -> Unit,
    onOpenGarage: () -> Unit,
) {
    val vm = appViewModel { HomeViewModel(it.garage, it.settings) }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onScan,
                icon = { Icon(Icons.Filled.CenterFocusStrong, null) },
                text = { Text("Escanear carro") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = padding.calculateBottomPadding() + 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("CARDEX BR", style = MonoLabel, color = MaterialTheme.colorScheme.primary)
                Text(
                    if (state.nickname.isBlank()) "Bora caçar carros?" else "E aí, ${state.nickname}!",
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            state.progress?.let { p ->
                item { LevelCard(p) }
                item { MissionsCard(p.missions) }
            }
            item {
                SectionTitle("Capturas recentes") {
                    if (state.recent.isNotEmpty()) TextButton(onClick = onOpenGarage) { Text("Ver garagem") }
                }
            }
            item {
                if (state.recent.isEmpty()) {
                    Text(
                        "Sua garagem está vazia. Toque em \"Escanear carro\" e capture o primeiro!",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.recent, key = { it.id }) { car -> RecentCarCard(car) { onOpenCar(car.id) } }
                    }
                }
            }
            item {
                SectionTitle("Conquistas") { TextButton(onClick = onOpenAchievements) { Text("Ver todas") } }
                val p = state.progress
                if (p != null) {
                    Text(
                        "${p.achievements.count { it.unlocked }} de ${p.achievements.size} desbloqueadas",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { DrivingWarning() }
        }
    }
}

@Composable
private fun LevelCard(p: PlayerProgress) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("NÍVEL ${p.level.number}", style = MonoLabel, color = MaterialTheme.colorScheme.primary)
                    Text(p.level.title, style = MaterialTheme.typography.titleLarge)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.LocalFireDepartment, null,
                        tint = if (p.streak.activeToday) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text("${p.streak.current} dia(s)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (p.streak.activeToday) "sequência ativa" else "escaneie hoje!",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(progress = { p.level.progress }, modifier = Modifier.fillMaxWidth().height(8.dp))
            Spacer(Modifier.height(6.dp))
            Text(
                "${Formatters.points(p.xp)} XP · faltam ${Formatters.points(p.level.xpToNext)} para o nível ${p.level.number + 1}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MissionsCard(missions: List<MissionEngine.MissionProgress>) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Flag, null, tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(8.dp))
                Text("Missões de hoje", style = MaterialTheme.typography.titleMedium)
            }
            missions.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (m.completed) {
                        Icon(Icons.Filled.CheckCircle, null, tint = CarDexColors.Success, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(m.mission.title, style = MaterialTheme.typography.bodyMedium)
                        if (!m.completed) {
                            LinearProgressIndicator(
                                progress = { m.progress.toFloat() / m.mission.target },
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (m.completed) "+${m.mission.reward}" else "${m.progress}/${m.mission.target} · +${m.mission.reward}",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentCarCard(car: GarageCar, onClick: () -> Unit) {
    Card(
        Modifier.width(160.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Box { CarImage(car.imagePath, Modifier.fillMaxWidth().height(100.dp), corner = 0.dp) }
        Column(Modifier.padding(10.dp)) {
            Text(car.make, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(car.model, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Spacer(Modifier.height(6.dp))
            RarityBadge(car.rarity)
        }
    }
}
