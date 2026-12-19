package br.cardex.app.feature.garage

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.cardex.app.core.format.Formatters
import br.cardex.app.core.ui.appContainer
import br.cardex.app.core.ui.components.CarImage
import br.cardex.app.core.ui.components.PrivacyNote
import br.cardex.app.core.ui.components.RarityBadge
import br.cardex.app.core.ui.components.SpecTable
import br.cardex.app.core.ui.components.ValueEstimateCard
import br.cardex.app.domain.model.GarageCar
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarDetailScreen(id: Long, onBack: () -> Unit) {
    val container = appContainer()
    val car by remember(id) { container.garage.observeCar(id) }.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(car?.displayName ?: "") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
                actions = {
                    car?.let { c ->
                        if (c.imagePath != null && File(c.imagePath).exists()) {
                            IconButton(onClick = { share(context, c) }) { Icon(Icons.Outlined.Share, "Compartilhar") }
                        }
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Remover") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        val c = car ?: return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CarImage(c.imagePath, Modifier.fillMaxWidth().aspectRatio(4f / 3f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.make, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(c.model, style = MaterialTheme.typography.headlineMedium)
                }
                RarityBadge(c.rarity)
            }
            Text(
                "Capturado em ${Formatters.dateTime(c.capturedAt)}" + (c.city?.let { " · $it" } ?: "") + " · +${c.points} pontos",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SpecTable(
                listOf(
                    "Geração" to c.generation,
                    "Ano aproximado" to c.yearRange?.label,
                    "Categoria" to c.category,
                    "Carroceria" to c.bodyType,
                    "Cor predominante" to c.color,
                    "Confiança" to Formatters.percent(c.confidence),
                    "Identificação" to if (c.manuallyEdited) "Corrigida manualmente" else "Automática",
                )
            )
            ValueEstimateCard(c.value)
            PrivacyNote("A foto guardada já tem placas e rostos borrados e não tem metadados de localização.")
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Remover da garagem?") },
            text = { Text("O carro e a foto serão apagados deste aparelho. Os pontos já ganhos com missões e conquistas são mantidos.") },
            confirmButton = {
                Button(onClick = {
                    confirmDelete = false
                    scope.launch { container.garage.delete(id); onBack() }
                }) { Text("Remover") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

/** Compartilha só a imagem já borrada, via FileProvider (sem expor caminhos). */
private fun share(context: android.content.Context, car: GarageCar) {
    val file = File(car.imagePath ?: return)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val text = "Capturei um ${car.displayName} (${car.rarity.label}) no CarDex BR!"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, text)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Compartilhar captura"))
}
