package br.cardex.app.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.cardex.app.core.format.Formatters
import br.cardex.app.core.ui.theme.MonoLabel
import br.cardex.app.domain.model.ValueEstimate

@Composable
fun ValueEstimateCard(value: ValueEstimate?, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("VALOR ESTIMADO", style = MonoLabel, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (value == null) {
                Text("Sem estimativa disponível", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Não há faixa de valor para este modelo.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(Formatters.brlRange(value.minBrl, value.maxBrl), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                Text(value.sourceLabel, style = MaterialTheme.typography.labelMedium)
                Text(
                    "${value.disclaimer} Os valores variam conforme ano, versão, quilometragem e estado do carro.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun SpecTable(rows: List<Pair<String, String?>>, modifier: Modifier = Modifier) {
    val visible = rows.filter { !it.second.isNullOrBlank() }
    if (visible.isEmpty()) return
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            visible.forEachIndexed { i, (label, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value.orEmpty(), Modifier.weight(1.3f), textAlign = TextAlign.End)
                }
                if (i < visible.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
