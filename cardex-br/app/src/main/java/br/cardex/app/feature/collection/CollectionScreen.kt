package br.cardex.app.feature.collection

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.cardex.app.core.ui.appContainer
import br.cardex.app.core.ui.components.RarityBadge
import br.cardex.app.core.ui.components.SectionTitle
import br.cardex.app.data.recognition.VehicleCatalog
import br.cardex.app.domain.model.GarageCar

/** O "CarDex": catálogo de modelos, com os ainda não encontrados ocultos. */
@Composable
fun CollectionScreen() {
    val container = appContainer()
    val cars by remember { container.garage.observeCars() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val found = remember(cars) { cars.map { it.collectionKey }.toSet() }
    val catalogKeys = remember { VehicleCatalog.entries.map { it.key }.toSet() }
    val others = remember(cars) {
        cars.filter { it.collectionKey !in catalogKeys }.distinctBy { it.collectionKey }
    }
    val byMake = remember { VehicleCatalog.entries.groupBy { it.make }.toSortedMap() }
    val total = VehicleCatalog.entries.size
    val discovered = VehicleCatalog.entries.count { it.key in found }

    LazyColumn(
        Modifier.statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text("CarDex", style = MaterialTheme.typography.headlineMedium)
            Text("$discovered de $total modelos descobertos", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { discovered.toFloat() / total }, modifier = Modifier.fillMaxWidth().height(8.dp))
        }
        byMake.forEach { (make, entries) ->
            item(key = "h-$make") {
                SectionTitle("$make · ${entries.count { it.key in found }}/${entries.size}")
            }
            items(entries, key = { "${it.key}-${it.generation}" }) { e ->
                val isFound = e.key in found
                CollectionRow(
                    title = if (isFound) e.model else "???",
                    subtitle = if (isFound) listOfNotNull(e.generation, e.category).joinToString(" · ") else e.bodyType,
                    found = isFound,
                ) { RarityBadge(e.rarity) }
            }
        }
        if (others.isNotEmpty()) {
            item { SectionTitle("Fora do catálogo · ${others.size}") }
            items(others, key = { "o-${it.collectionKey}" }) { car: GarageCar ->
                CollectionRow(car.displayName, car.category, true) { RarityBadge(car.rarity) }
            }
        }
    }
}

@Composable
private fun CollectionRow(title: String, subtitle: String, found: Boolean, trailing: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (found) Icons.Outlined.Verified else Icons.AutoMirrored.Outlined.HelpOutline, null,
                tint = if (found) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall,
                    color = if (found) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing()
        }
    }
}
