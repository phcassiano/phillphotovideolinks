package br.cardex.app.feature.onboarding

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import br.cardex.app.core.ui.appContainer
import br.cardex.app.core.ui.theme.MonoLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val STEPS = 4

@Composable
fun OnboardingScreen(onFinished: () -> Unit, onOpenPrivacy: () -> Unit) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableStateOf(0) }
    var acceptedPrivacy by rememberSaveable { mutableStateOf(false) }
    var ageOk by rememberSaveable { mutableStateOf(false) }
    var cloudConsent by rememberSaveable { mutableStateOf(false) }
    var nickname by rememberSaveable { mutableStateOf("") }

    val canAdvance = when (step) {
        2 -> acceptedPrivacy && ageOk
        3 -> nickname.isNotBlank()
        else -> true
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(STEPS) { i ->
                Box(
                    Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        AnimatedContent(targetState = step, modifier = Modifier.weight(1f), label = "onboarding") { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (s) {
                    0 -> WelcomeStep()
                    1 -> SafetyStep()
                    2 -> PrivacyStep(
                        acceptedPrivacy, { acceptedPrivacy = it },
                        ageOk, { ageOk = it },
                        cloudConsent, { cloudConsent = it },
                        onOpenPrivacy,
                    )
                    else -> NicknameStep(nickname) { nickname = it.take(24) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) TextButton(onClick = { step-- }) { Text("Voltar") }
            Spacer(Modifier.weight(1f))
            Button(
                enabled = canAdvance,
                onClick = {
                    if (step < STEPS - 1) step++
                    else scope.launch {
                        container.settings.completeOnboarding(nickname, cloudConsent)
                        // Navegação sempre na thread principal, independente de onde o DataStore retomou.
                        withContext(Dispatchers.Main.immediate) { onFinished() }
                    }
                },
            ) { Text(if (step < STEPS - 1) "Continuar" else "Começar a colecionar") }
        }
    }
}

@Composable
private fun WelcomeStep() {
    Text("CARDEX BR", style = MonoLabel, color = MaterialTheme.colorScheme.primary)
    Text("As ruas são o seu álbum.", style = MaterialTheme.typography.displaySmall)
    Text(
        "Aponte a câmera para um carro, segure o botão de scan e descubra marca, modelo, geração e raridade. " +
            "Cada carro vira uma carta na sua garagem virtual.",
        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    Bullet(Icons.Outlined.CameraAlt, "Escaneie", "Segure o botão por cerca de 2 segundos com o carro enquadrado.")
    Bullet(Icons.Outlined.EmojiEvents, "Evolua", "Ganhe pontos, suba de nível, mantenha a sequência de dias e complete missões.")
    Bullet(Icons.Outlined.Shield, "Com privacidade", "Placas e rostos são borrados no próprio celular antes de qualquer coisa.")
}

@Composable
private fun SafetyStep() {
    Text("Segurança em primeiro lugar", style = MaterialTheme.typography.headlineMedium)
    Bullet(Icons.Outlined.WarningAmber, "Nunca use dirigindo", "Escaneie apenas parado, como pedestre ou passageiro. Respeite o trânsito e a propriedade alheia.")
    Bullet(Icons.Outlined.Block, "Só colecionar", "O CarDex não informa se um carro está trancado, alarmado, rastreado ou vulnerável, e não ajuda a abrir, copiar chaves ou localizar veículos.")
    Bullet(Icons.Outlined.PhoneAndroid, "Sem identificar pessoas", "Não identificamos donos de carros e não lemos, buscamos ou guardamos placas.")
    Bullet(Icons.Outlined.LocationOff, "Sem GPS", "O app não pede sua localização. Se quiser, você pode informar só a cidade, com consentimento.")
}

@Composable
private fun PrivacyStep(
    accepted: Boolean, onAccepted: (Boolean) -> Unit,
    ageOk: Boolean, onAgeOk: (Boolean) -> Unit,
    cloud: Boolean, onCloud: (Boolean) -> Unit,
    onOpenPrivacy: () -> Unit,
) {
    Text("Seus dados, suas regras", style = MaterialTheme.typography.headlineMedium)
    Text(
        "Seguimos a LGPD. Por padrão, tudo fica neste aparelho: fotos já borradas, garagem e progresso. " +
            "Você pode exportar ou apagar seus dados a qualquer momento em Configurações.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(
        Modifier.fillMaxWidth().toggleable(value = cloud, role = Role.Switch, onValueChange = onCloud),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.CloudUpload, null, tint = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Reconhecimento na nuvem (opcional)", fontWeight = FontWeight.SemiBold)
            Text(
                "Permite enviar a foto, já borrada e sem metadados, ao servidor do CarDex para identificar o carro. " +
                    "Sem isso, o app usa o modo simulado, que funciona offline.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = cloud, onCheckedChange = null)
    }
    CheckRow(ageOk, onAgeOk, "Tenho 18 anos ou mais, ou tenho autorização do meu responsável legal.")
    CheckRow(accepted, onAccepted, "Li e aceito a Política de Privacidade e os Termos de Uso.")
    TextButton(onClick = onOpenPrivacy) { Text("Ler a Política de Privacidade") }
}

@Composable
private fun NicknameStep(nickname: String, onChange: (String) -> Unit) {
    Text("Como quer ser chamado?", style = MaterialTheme.typography.headlineMedium)
    Text(
        "Use um apelido, não seu nome completo. Ele fica só neste aparelho.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = nickname, onValueChange = onChange, singleLine = true,
        label = { Text("Apelido") }, modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, text: String) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Bullet(icon: ImageVector, title: String, body: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
