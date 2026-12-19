package br.cardex.app.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Settings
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.cardex.app.core.format.Formatters
import br.cardex.app.core.ui.appContainer
import br.cardex.app.core.ui.components.NavRow
import br.cardex.app.core.ui.components.RarityBadge
import br.cardex.app.core.ui.components.SectionTitle
import br.cardex.app.core.ui.components.StatTile
import br.cardex.app.core.ui.theme.MonoLabel
import br.cardex.app.core.ui.theme.color
import br.cardex.app.domain.model.Rarity

@Composable
fun ProfileScreen(onOpenSettings: () -> Unit, onOpenAchievements: () -> Unit) {
    val container = appContainer()
    val progress by remember { container.garage.observeProgress() }.collectAsStateWithLifecycle(initialValue = null)
    val cars by remember { container.garage.observeCars() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val p = progress ?: return

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val name = settings?.nickname?.ifBlank { null } ?: "Colecionador"
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { Text(name.take(1).uppercase(), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary) }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(name, style = MaterialTheme.typography.headlineSmall)
                Text("NÍVEL ${p.level.number} · ${p.level.title.uppercase()}", style = MonoLabel, color = MaterialTheme.colorScheme.primary)
            }
        }
        LinearProgressIndicator(progress = { p.level.progress }, modifier = Modifier.fillMaxWidth().height(8.dp))
        Text("${Formatters.points(p.xp)} XP no total", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Carros", "${p.stats.totalCars}", Modifier.weight(1f))
            StatTile("Modelos", "${p.stats.distinctModels}", Modifier.weight(1f))
            StatTile("Marcas", "${p.stats.distinctMakes}", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Sequência atual", "${p.streak.current}d", Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
            StatTile("Melhor sequência", "${p.streak.best}d", Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
        }

        SectionTitle("Por raridade")
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Rarity.entries.reversed().forEach { r ->
                    val count = cars.count { it.rarity == r }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RarityBadge(r)
                        Spacer(Modifier.width(12.dp))
                        LinearProgressIndicator(
                            progress = { if (cars.isEmpty()) 0f else count.toFloat() / cars.size },
                            modifier = Modifier.weight(1f), color = r.color(),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("$count", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            NavRow(Icons.Outlined.EmojiEvents, "Conquistas", "${p.achievements.count { it.unlocked }} de ${p.achievements.size}", onOpenAchievements)
            NavRow(Icons.Outlined.Settings, "Configurações e privacidade", "Reconhecimento, consentimentos, exportar e apagar dados", onOpenSettings)
        }
    }
}
