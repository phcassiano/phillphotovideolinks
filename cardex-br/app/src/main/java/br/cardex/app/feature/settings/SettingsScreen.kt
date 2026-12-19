package br.cardex.app.feature.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.cardex.app.BuildConfig
import br.cardex.app.core.ui.appContainer
import br.cardex.app.core.ui.components.DrivingWarning
import br.cardex.app.core.ui.components.NavRow
import br.cardex.app.core.ui.components.SectionTitle
import br.cardex.app.data.local.prefs.MockScenario
import br.cardex.app.data.local.prefs.RecognitionMode
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenPrivacy: () -> Unit, onDataDeleted: () -> Unit) {
    val container = appContainer()
    val repo = container.settings
    val s by repo.settings.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { container.localData.exportTo(it) } ?: error("sem acesso")
            }.isSuccess
            Toast.makeText(context, if (ok) "Dados exportados." else "Não foi possível exportar.", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Configurações") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        val settings = s ?: return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle("Perfil")
            var nickname by rememberSaveable { mutableStateOf(settings.nickname) }
            LaunchedEffect(settings.nickname) { if (nickname.isBlank()) nickname = settings.nickname }
            OutlinedTextField(
                value = nickname, onValueChange = { nickname = it.take(24) }, label = { Text("Apelido") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    if (nickname.trim() != settings.nickname && nickname.isNotBlank()) {
                        TextButton(onClick = { scope.launch { repo.setNickname(nickname) } }) { Text("Salvar") }
                    }
                },
            )

            SectionTitle("Reconhecimento")
            SettingsCard {
                RecognitionMode.entries.forEach { mode ->
                    val enabled = mode == RecognitionMode.MOCK || (container.recognition.isRemoteConfigured && settings.cloudConsent)
                    RadioRow(
                        selected = settings.recognitionMode == mode, enabled = enabled,
                        title = mode.label,
                        subtitle = when {
                            mode == RecognitionMode.REMOTE && !container.recognition.isRemoteConfigured ->
                                "Servidor não configurado neste build (veja o README)."
                            mode == RecognitionMode.REMOTE && !settings.cloudConsent -> "Ative o consentimento abaixo para usar."
                            else -> mode.description
                        },
                        onClick = { scope.launch { repo.setRecognitionMode(mode) } },
                    )
                }
                SwitchRow(
                    title = "Permitir envio da imagem ao servidor",
                    subtitle = "Somente a foto já borrada, reduzida e sem metadados. Usada apenas para identificar o carro. Você pode revogar quando quiser.",
                    checked = settings.cloudConsent,
                    onChange = { scope.launch { repo.setCloudConsent(it) } },
                )
            }

            SectionTitle("Cidade aproximada")
            SettingsCard {
                SwitchRow(
                    title = "Guardar a cidade junto das capturas",
                    subtitle = "Opcional. O app nunca usa GPS: você digita a cidade, se quiser. Desligar apaga a cidade salva nas preferências.",
                    checked = settings.cityConsent,
                    onChange = { scope.launch { repo.setCityConsent(it) } },
                )
                if (settings.cityConsent) {
                    var city by rememberSaveable { mutableStateOf(settings.city) }
                    OutlinedTextField(
                        value = city, onValueChange = { city = it.take(60) }, label = { Text("Cidade (ex.: Campinas)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        trailingIcon = {
                            if (city.trim() != settings.city) TextButton(onClick = { scope.launch { repo.setCity(city) } }) { Text("Salvar") }
                        },
                    )
                }
            }

            if (BuildConfig.DEV_TOOLS) {
                SectionTitle("Desenvolvimento")
                SettingsCard {
                    Text(
                        "Cenário do modo simulado",
                        Modifier.padding(start = 16.dp, top = 12.dp), fontWeight = FontWeight.SemiBold,
                    )
                    MockScenario.entries.forEach { sc ->
                        RadioRow(
                            selected = settings.mockScenario == sc, enabled = true, title = sc.label, subtitle = null,
                            onClick = { scope.launch { repo.setMockScenario(sc) } },
                        )
                    }
                    SwitchRow(
                        title = "Ignorar checagem de qualidade",
                        subtitle = "Não avisa sobre imagens escuras ou tremidas (útil no emulador).",
                        checked = settings.skipQualityCheck,
                        onChange = { scope.launch { repo.setSkipQualityCheck(it) } },
                    )
                }
            }

            SectionTitle("Privacidade e dados (LGPD)")
            SettingsCard {
                LinkRow(Icons.Outlined.Policy, "Política de privacidade", "Como tratamos seus dados", onOpenPrivacy)
                LinkRow(Icons.Outlined.FileDownload, "Exportar meus dados", "Gera um arquivo JSON com garagem, progresso e consentimentos") {
                    exportLauncher.launch("cardex-dados-${LocalDate.now()}.json")
                }
                LinkRow(Icons.Outlined.DeleteForever, "Apagar todos os dados", "Remove garagem, fotos, progresso e preferências deste aparelho") {
                    confirmDelete = true
                }
            }

            SectionTitle("Sobre")
            DrivingWarning()
            Text(
                "CarDex BR ${BuildConfig.VERSION_NAME}. Projeto independente. Marcas e modelos de veículos citados pertencem " +
                    "aos seus respectivos titulares e aparecem apenas para identificação. Valores são estimativas, não avaliações oficiais.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Apagar todos os dados?") },
            text = {
                Text(
                    "Isso apaga permanentemente sua garagem, fotos, pontos, conquistas e preferências deste aparelho. " +
                        "Se quiser guardar uma cópia, exporte antes. Esta ação não pode ser desfeita."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        scope.launch {
                            container.localData.deleteEverything()
                            Toast.makeText(context, "Todos os dados foram apagados.", Toast.LENGTH_SHORT).show()
                            onDataDeleted()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Apagar tudo") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun RadioRow(selected: Boolean, enabled: Boolean, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled, modifier = Modifier.padding(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LinkRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) = NavRow(icon, title, subtitle, onClick)
