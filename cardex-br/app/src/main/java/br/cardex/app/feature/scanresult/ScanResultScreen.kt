package br.cardex.app.feature.scanresult

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.cardex.app.core.format.Formatters
import br.cardex.app.core.ui.appViewModel
import br.cardex.app.core.ui.components.CarImage
import br.cardex.app.core.ui.components.NoticeCard
import br.cardex.app.core.ui.components.PrivacyNote
import br.cardex.app.core.ui.components.RarityBadge
import br.cardex.app.core.ui.components.SectionTitle
import br.cardex.app.core.ui.components.SpecTable
import br.cardex.app.core.ui.components.ValueEstimateCard
import br.cardex.app.core.ui.theme.CarDexColors
import br.cardex.app.core.ui.theme.MonoLabel
import br.cardex.app.core.ui.theme.color
import br.cardex.app.data.repository.SaveResult
import br.cardex.app.domain.model.RecognitionOutcome
import br.cardex.app.domain.model.VehicleRecognition

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanResultScreen(
    onClose: () -> Unit,
    onScanAgain: () -> Unit,
    onOpenCar: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val vm = appViewModel { ScanResultViewModel(it.scanSessions, it.garage, it.settings) }
    val state by vm.state.collectAsStateWithLifecycle()
    val close = { vm.discard(); onClose() }
    BackHandler { close() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.saved != null) "Capturado!" else "Resultado do scan") },
                navigationIcon = { IconButton(onClick = close) { Icon(Icons.Filled.Close, "Fechar") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        val session = state.session
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (session == null) {
                ErrorBlock(Icons.AutoMirrored.Outlined.HelpOutline, "Nenhum scan em andamento", "Volte para a câmera e tente de novo.")
                Button(onClick = onScanAgain, Modifier.fillMaxWidth()) { Text("Abrir câmera") }
                return@Column
            }
            CarImage(session.sanitizedImage.absolutePath, Modifier.fillMaxWidth().aspectRatio(4f / 3f))
            PrivacyNote(privacySummary(session.facesBlurred, session.platesBlurred))

            val saved = state.saved
            when {
                saved != null -> SavedBlock(saved, onOpenCar = { onOpenCar(saved.carId) }, onScanAgain = onScanAgain)
                session.outcome is RecognitionOutcome.Success -> SuccessBlock(vm, state, session.outcome.recognition, close)
                else -> OutcomeError(session.outcome, onScanAgain, onOpenSettings)
            }
        }
    }
}

private fun privacySummary(faces: Int, plates: Int): String {
    val parts = buildList {
        if (plates > 0) add("$plates placa(s)")
        if (faces > 0) add("$faces rosto(s)")
    }
    return if (parts.isEmpty()) {
        "Imagem tratada no celular: metadados removidos. Nenhuma placa ou rosto foi detectado."
    } else {
        "Imagem tratada no celular: ${parts.joinToString(" e ")} borrado(s) e metadados removidos."
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuccessBlock(vm: ScanResultViewModel, state: ScanResultState, recognition: VehicleRecognition, onDiscard: () -> Unit) {
    val draft = state.draft ?: return
    var editing by rememberSaveable { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(draft.make, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(draft.model, style = MaterialTheme.typography.headlineMedium)
        }
        RarityBadge(draft.rarity)
    }
    Text(
        "Confiança da identificação: ${Formatters.percent(draft.confidence)}" + if (draft.manuallyEdited) " · corrigido por você" else "",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (recognition.isLowConfidence) {
        NoticeCard(
            "Não temos certeza deste carro. Confira as alternativas abaixo ou corrija marca, modelo e ano antes de salvar.",
            tint = MaterialTheme.colorScheme.primary,
        )
        if (recognition.alternatives.isNotEmpty()) {
            SectionTitle("Pode ser também")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.selectedAlternative == null && !draft.manuallyEdited,
                    onClick = { vm.chooseAlternative(null) },
                    label = { Text("${recognition.make} ${recognition.model} (${Formatters.percent(recognition.confidence)})") },
                )
                recognition.alternatives.forEach { alt ->
                    FilterChip(
                        selected = state.selectedAlternative == alt,
                        onClick = { vm.chooseAlternative(alt) },
                        label = { Text("${alt.make} ${alt.model} (${Formatters.percent(alt.confidence)})") },
                    )
                }
            }
        }
    }

    if (editing) {
        ManualCorrectionForm(
            initialMake = draft.make, initialModel = draft.model,
            initialStart = draft.yearRange?.start, initialEnd = draft.yearRange?.end,
            onCancel = { editing = false },
            onApply = { make, model, start, end ->
                vm.applyManualCorrection(make, model, start, end)
                editing = false
            },
        )
    } else {
        TextButton(onClick = { editing = true }) { Text("Corrigir marca, modelo ou ano") }
    }

    SpecTable(
        listOf(
            "Geração" to draft.generation,
            "Ano aproximado" to draft.yearRange?.label,
            "Categoria" to draft.category,
            "Carroceria" to draft.bodyType,
            "Cor predominante" to draft.color,
            "Lugares" to recognition.specs.seats?.toString()?.takeIf { !draft.manuallyEdited },
            "Portas" to recognition.specs.doors?.toString()?.takeIf { !draft.manuallyEdited },
            "Combustível" to recognition.specs.fuel,
            "Câmbio" to recognition.specs.transmission,
            "Motor" to recognition.specs.engine,
        )
    )
    ValueEstimateCard(draft.value)

    Card(colors = CardDefaults.cardColors(containerColor = draft.rarity.color().copy(alpha = 0.12f))) {
        Text(
            "Base de ${draft.rarity.basePoints} pontos pela raridade ${draft.rarity.label}. " +
                "Bônus de modelo inédito e de sequência são calculados ao salvar." +
                if (draft.manuallyEdited) " Correções manuais valem metade dos pontos." else "",
            Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall,
        )
    }

    state.error?.let { NoticeCard(it, tint = MaterialTheme.colorScheme.error) }

    Button(onClick = vm::save, enabled = !state.saving, modifier = Modifier.fillMaxWidth().height(52.dp)) {
        if (state.saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else Text("Salvar na garagem")
    }
    OutlinedButton(onClick = onDiscard, modifier = Modifier.fillMaxWidth()) { Text("Descartar") }
}

@Composable
private fun ManualCorrectionForm(
    initialMake: String,
    initialModel: String,
    initialStart: Int?,
    initialEnd: Int?,
    onCancel: () -> Unit,
    onApply: (String, String, Int?, Int?) -> Unit,
) {
    var make by rememberSaveable { mutableStateOf(initialMake) }
    var model by rememberSaveable { mutableStateOf(initialModel) }
    var start by rememberSaveable { mutableStateOf(initialStart?.toString().orEmpty()) }
    var end by rememberSaveable { mutableStateOf(initialEnd?.toString().orEmpty()) }
    val maxYear = java.time.Year.now().value + 1
    fun parseYear(s: String) = s.toIntOrNull()?.takeIf { it in 1900..maxYear }
    val yearsValid = (start.isBlank() || parseYear(start) != null) && (end.isBlank() || parseYear(end) != null)
    val valid = make.isNotBlank() && model.isNotBlank() && yearsValid

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Corrigir identificação", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(make, { make = it.take(40) }, label = { Text("Marca") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(model, { model = it.take(40) }, label = { Text("Modelo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    start, { start = it.filter(Char::isDigit).take(4) }, label = { Text("Ano de") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    end, { end = it.filter(Char::isDigit).take(4) }, label = { Text("Ano até") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
            }
            if (!yearsValid) Text("Ano inválido (use 1900–$maxYear).", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Text(
                "A raridade passa a vir do catálogo do CarDex. Modelos fora do catálogo contam como Comum.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row {
                TextButton(onClick = onCancel) { Text("Cancelar") }
                Spacer(Modifier.weight(1f))
                Button(enabled = valid, onClick = { onApply(make, model, parseYear(start), parseYear(end)) }) { Text("Aplicar") }
            }
        }
    }
}

@Composable
private fun SavedBlock(saved: SaveResult, onOpenCar: () -> Unit, onScanAgain: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("+${Formatters.points(saved.totalPoints)} XP", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
            Text("Carro salvo na sua garagem", color = MaterialTheme.colorScheme.onPrimaryContainer)
            if (saved.levelAfter > saved.levelBefore) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Outlined.TrendingUp, null, tint = CarDexColors.Success)
                    Spacer(Modifier.width(6.dp))
                    Text("Subiu para o nível ${saved.levelAfter}!", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    SectionTitle("Pontos do carro")
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            saved.score.lines.forEach { line ->
                Row {
                    Text(line.label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (line.points >= 0) "+${line.points}" else "${line.points}")
                }
            }
            Row {
                Text("Total", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text("${saved.score.total}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
    if (saved.missionsCompleted.isNotEmpty()) {
        SectionTitle("Missões concluídas")
        saved.missionsCompleted.forEach { RewardRow(Icons.Outlined.Flag, it.title, it.reward) }
    }
    if (saved.achievementsUnlocked.isNotEmpty()) {
        SectionTitle("Conquistas desbloqueadas")
        saved.achievementsUnlocked.forEach { RewardRow(Icons.Outlined.EmojiEvents, it.title, it.reward) }
    }
    Spacer(Modifier.height(4.dp))
    Button(onClick = onScanAgain, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Escanear outro carro") }
    OutlinedButton(onClick = onOpenCar, modifier = Modifier.fillMaxWidth()) { Text("Ver na garagem") }
}

@Composable
private fun RewardRow(icon: ImageVector, title: String, points: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.width(10.dp))
        Text(title, Modifier.weight(1f))
        Text("+$points", style = MonoLabel, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun OutcomeError(outcome: RecognitionOutcome, onScanAgain: () -> Unit, onOpenSettings: () -> Unit) {
    val (icon, title, message) = when (outcome) {
        RecognitionOutcome.NoVehicle -> Triple(
            Icons.Outlined.DirectionsCar, "Nenhum veículo encontrado",
            "Não encontramos um carro nesta foto. Enquadre o veículo inteiro, de frente, lateral ou traseira.",
        )
        RecognitionOutcome.MultipleVehicles -> Triple(
            Icons.Outlined.ViewModule, "Mais de um veículo",
            "Encontramos vários carros na imagem. Aproxime-se e deixe só um carro no quadro.",
        )
        RecognitionOutcome.Offline -> Triple(
            Icons.Outlined.CloudOff, "Sem internet",
            "Não foi possível falar com o servidor. Verifique sua conexão ou use o modo simulado nas configurações.",
        )
        RecognitionOutcome.Timeout -> Triple(
            Icons.Outlined.HourglassEmpty, "Demorou demais",
            "O servidor não respondeu a tempo. Tente de novo em instantes.",
        )
        is RecognitionOutcome.ServerError -> Triple(
            Icons.Outlined.Error, "Erro no servidor",
            // Mensagens do nosso backend já vêm em pt-BR; erros de rede crus não são exibidos.
            outcome.message?.takeIf { outcome.code != null && it.isNotBlank() }
                ?.let { "$it (código ${outcome.code})" }
                ?: ("O serviço de reconhecimento falhou" + (outcome.code?.let { " (código $it)" } ?: "") +
                    ". Tente novamente mais tarde."),
        )
        RecognitionOutcome.NotConfigured -> Triple(
            Icons.Outlined.Settings, "Reconhecimento na nuvem indisponível",
            "O servidor não está configurado neste build ou você ainda não autorizou o envio de imagens. Ajuste nas configurações.",
        )
        is RecognitionOutcome.Success -> return
    }
    ErrorBlock(icon, title, message)
    Text(
        "A imagem tratada não foi salva. Nenhum ponto foi perdido.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(onClick = onScanAgain, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Escanear de novo") }
    if (outcome is RecognitionOutcome.NotConfigured || outcome is RecognitionOutcome.Offline) {
        OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) { Text("Abrir configurações") }
    }
}

@Composable
private fun ErrorBlock(icon: ImageVector, title: String, message: String) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(message, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
