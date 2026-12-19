package br.cardex.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Política de privacidade do MVP. Antes de publicar, revise com um(a)
 * advogado(a) e preencha o contato do controlador e do encarregado (DPO).
 */
private val sections: List<Pair<String, String>> = listOf(
    "Quem somos" to
        "O CarDex BR é um jogo de coleção de carros. Nesta versão de testes, o controlador dos dados é o responsável pelo " +
        "projeto. Contato do encarregado (DPO): a definir antes da publicação.",
    "O que coletamos" to
        "• Fotos de carros que você escaneia, depois de tratadas no celular.\n" +
        "• Dados do jogo: carros salvos, pontos, missões, conquistas e sequência de dias.\n" +
        "• Apelido que você escolher.\n" +
        "• Cidade aproximada, apenas se você ativar e digitar.\n" +
        "Não coletamos nome completo, e-mail, telefone, GPS, contatos ou identificadores de publicidade.",
    "Como protegemos as fotos" to
        "Antes de qualquer envio ou armazenamento, o app borra no próprio aparelho as placas e os rostos detectados, reduz " +
        "a resolução e grava uma nova imagem sem metadados EXIF (sem localização, data original ou modelo do celular). " +
        "A foto original é apagada em seguida. A detecção automática pode falhar em alguns casos; evite fotografar pessoas.",
    "Placas e proprietários" to
        "O app não lê, pesquisa, guarda ou envia placas para identificar veículos, e não identifica proprietários. " +
        "Também não informa se um veículo está trancado, alarmado, rastreado ou vulnerável.",
    "Onde os dados ficam" to
        "Por padrão, tudo fica apenas neste aparelho. No modo simulado nenhuma imagem sai do celular. Se você der " +
        "consentimento para o reconhecimento na nuvem, a foto já tratada é enviada ao servidor do CarDex apenas para " +
        "identificar o veículo. O servidor não deve guardar a imagem além do necessário para responder.",
    "Bases legais (LGPD)" to
        "Consentimento (art. 7º, I) para o reconhecimento na nuvem e para a cidade aproximada, revogável a qualquer momento " +
        "em Configurações. Execução do serviço solicitado por você para as funções locais do jogo.",
    "Seus direitos" to
        "Você pode, a qualquer momento: acessar e exportar seus dados (Configurações → Exportar meus dados), corrigir seu " +
        "apelido, revogar consentimentos e apagar tudo (Configurações → Apagar todos os dados).",
    "Crianças e adolescentes" to
        "O uso por menores de 18 anos depende de autorização do responsável legal.",
    "Segurança no trânsito" to
        "Nunca use o app dirigindo. Escaneie apenas parado, como pedestre ou passageiro, respeitando a lei e a propriedade alheia.",
    "Valores estimados" to
        "As faixas de valor são estimativas automáticas e não substituem avaliações oficiais ou tabelas de referência.",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Política de privacidade") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Versão de testes (MVP). Última atualização: dezembro de 2026.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            sections.forEach { (title, body) ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
