package br.cardex.app.feature.garage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Garage
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import br.cardex.app.core.format.Formatters
import br.cardex.app.core.ui.appViewModel
import br.cardex.app.core.ui.components.CarImage
import br.cardex.app.core.ui.components.EmptyState
import br.cardex.app.core.ui.components.RarityBadge
import br.cardex.app.data.repository.GarageRepository
import br.cardex.app.domain.model.GarageCar
import br.cardex.app.domain.model.Rarity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

enum class GarageSort(val label: String) { RECENT("Mais recentes"), RARITY("Raridade"), POINTS("Pontos"), NAME("Nome") }

class GarageViewModel(garage: GarageRepository) : ViewModel() {
    val cars: StateFlow<List<GarageCar>?> = garage.observeCars()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun GarageScreen(onOpenCar: (Long) -> Unit, onScan: () -> Unit) {
    val vm = appViewModel { GarageViewModel(it.garage) }
    val cars by vm.cars.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<Rarity?>(null) }
    var sort by rememberSaveable { mutableStateOf(GarageSort.RECENT) }
    var sortMenu by remember { mutableStateOf(false) }

    val all = cars ?: return
    val visible = remember(all, filter, sort) {
        val filtered = all.filter { filter == null || it.rarity == filter }
        when (sort) {
            GarageSort.RECENT -> filtered
            GarageSort.RARITY -> filtered.sortedByDescending { it.rarity }
            GarageSort.POINTS -> filtered.sortedByDescending { it.points }
            GarageSort.NAME -> filtered.sortedBy { it.displayName.lowercase() }
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Garagem", style = MaterialTheme.typography.headlineMedium)
                Row {
                    Text(
                        "${all.size} carro(s) · ${all.map { it.collectionKey }.distinct().size} modelo(s)",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).padding(top = 12.dp),
                    )
                    Column {
                        TextButton(onClick = { sortMenu = true }) { Text("Ordenar: ${sort.label}") }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            GarageSort.entries.forEach {
                                DropdownMenuItem(text = { Text(it.label) }, onClick = { sort = it; sortMenu = false })
                            }
                        }
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("Todos") }) }
                    items(Rarity.entries) { r ->
                        FilterChip(selected = filter == r, onClick = { filter = if (filter == r) null else r }, label = { Text(r.label) })
                    }
                }
            }
        }
        if (visible.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(
                    Icons.Outlined.Garage,
                    if (all.isEmpty()) "Garagem vazia" else "Nada por aqui",
                    if (all.isEmpty()) "Escaneie seu primeiro carro para começar a coleção." else "Nenhum carro com esse filtro.",
                    action = if (all.isEmpty()) ({ Button(onClick = onScan) { Text("Escanear agora") } }) else null,
                )
            }
        }
        items(visible, key = { it.id }) { car -> GarageCard(car) { onOpenCar(car.id) } }
    }
}

@Composable
private fun GarageCard(car: GarageCar, onClick: () -> Unit) {
    Card(Modifier.clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        CarImage(car.imagePath, Modifier.fillMaxWidth().aspectRatio(4f / 3f), corner = 0.dp)
        Column(Modifier.padding(10.dp)) {
            Text(car.make, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(car.model, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Spacer(Modifier.height(6.dp))
            Row {
                RarityBadge(car.rarity)
                Spacer(Modifier.weight(1f))
                Text("+${car.points}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(Formatters.date(car.capturedAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
