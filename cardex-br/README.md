# CarDex BR (MVP)

Jogo de coleção de carros da vida real para Android. Aponte a câmera para um carro, **segure o botão de
scan**, e o app protege a privacidade (borra placas e rostos no celular), identifica marca/modelo/geração,
estima uma faixa de valor em reais, define a raridade, dá pontos e guarda o carro na sua garagem virtual.

Interface 100% em português do Brasil, valores em BRL, identidade visual original.

| Onboarding | Privacidade | Baixa confiança | Capturado |
|---|---|---|---|
| ![](docs/screenshots/01-onboarding-boas-vindas.png) | ![](docs/screenshots/03-onboarding-privacidade.png) | ![](docs/screenshots/05-resultado-baixa-confianca.png) | ![](docs/screenshots/07-capturado.png) |

| Início | Garagem | CarDex | Configurações |
|---|---|---|---|
| ![](docs/screenshots/09-home.png) | ![](docs/screenshots/10-garagem.png) | ![](docs/screenshots/11-colecao.png) | ![](docs/screenshots/14-configuracoes.png) |

*(Capturas geradas automaticamente pelos testes de interface; as "fotos" são imagens sintéticas.)*

## Instalar no celular

1. Baixe o APK no GitHub: **Actions → "CarDex BR: testes e APK" → execução mais recente → artefato
   `cardex-br-apks`**. Use `app-arm64-v8a-release.apk` (quase todo celular atual).
2. No Android, permita "instalar apps desconhecidos" para o navegador/gerenciador de arquivos e abra o APK.
3. O app abre no **modo simulado**: funciona offline, sem servidor, e gera resultados fictícios porém
   determinísticos (a mesma foto sempre dá o mesmo carro).

> O build de release está assinado com a chave de debug só para facilitar testes. Configure uma
> `signingConfig` própria antes de publicar na Play Store.

## Compilar localmente

Requisitos: JDK 17+ e Android SDK com `platforms;android-37.2`.

```bash
cd cardex-br
./gradlew :app:testDebugUnitTest    # 42 testes (regras, rede, privacidade e fluxos de UI via Robolectric)
./gradlew :app:assembleDebug        # APKs em app/build/outputs/apk/debug/
./gradlew :app:installDebug         # instala no aparelho conectado
```

### Ligar o reconhecimento real

Crie/edite `cardex-br/local.properties` (não versionado):

```properties
cardex.recognitionBaseUrl=https://cardex-br-api.vercel.app
# opcional: mesmo valor de CARDEX_APP_TOKEN no Vercel
cardex.recognitionClientToken=...
```

ou passe `-PcardexRecognitionBaseUrl=https://...` / `-PcardexRecognitionClientToken=...` no Gradle.
O backend pronto (Vercel + Claude) está em [`backend/`](backend/README.md). Depois, no app: **Perfil → Configurações →
ativar "Permitir envio da imagem ao servidor" → escolher "Servidor CarDex"**. O contrato está em
[`docs/backend-contract.md`](docs/backend-contract.md). Nenhuma chave de API fica no app.

## Stack

Kotlin · Jetpack Compose · Material 3 · CameraX · Coroutines/Flow · Room · DataStore · Coil 3 · Retrofit +
OkHttp · kotlinx.serialization · ML Kit (detecção de rosto e texto, **no aparelho**) · Gradle Version
Catalog · minSdk 26 · compile/targetSdk 37 · AGP 9.5 · Kotlin 2.5.

## Arquitetura

MVVM simples, injeção de dependência manual (`AppContainer`), pacotes por funcionalidade:

```
br.cardex.app
├── domain/        modelos, VehicleRecognitionProvider, VehicleValuation, regras do jogo (puras, testadas)
│   └── game/      ScoringEngine, LevelCalculator, StreakCalculator, MissionEngine, AchievementEngine
├── data/
│   ├── privacy/       ImagePrivacyProcessor (borra placas/rostos, remove EXIF), heurísticas de placa e qualidade
│   ├── recognition/   VehicleCatalog, mock/MockVehicleRecognitionProvider, remote/RemoteVehicleRecognitionProvider
│   ├── repository/    GarageRepository (salvar + progressão), ScanPipeline, ScanSessionStore, ScanDraft
│   ├── local/         Room (cars, rewards) e DataStore (preferências e consentimentos)
│   └── export/        LocalDataManager: exportar JSON e apagar tudo (LGPD)
├── core/          tema, componentes, navegação, formatação BRL
└── feature/       onboarding, home, scanner, scanresult, garage, collection, achievements, profile, settings
```

### Fluxo do scan

1. **CameraX** captura a foto ao completar o anel (≈1,8 s segurando). Soltar antes cancela.
2. **Privacidade (no aparelho)**: aplica rotação, reduz para ≤1280 px, detecta rostos e regiões com
   formato de placa (ABC-1234 / Mercosul ABC1D23), borra de forma irreversível, grava um JPEG novo
   **sem EXIF** e apaga a foto original. Se a detecção falhar, o scan é abortado (nada é enviado).
3. **Qualidade**: avisa se a imagem está escura ou tremida ("tentar de novo" ou "analisar mesmo assim").
4. **Reconhecimento**: `MockVehicleRecognitionProvider` (padrão) ou `RemoteVehicleRecognitionProvider`
   (só com consentimento e URL configurada).
5. **Resultado**: dados, valor estimado sempre com aviso, raridade. Com confiança < 60%, mostra
   alternativas e permite corrigir marca/modelo/ano.
6. **Salvar**: pontos, missões, conquistas, nível e sequência são atualizados.

Estados tratados: nenhum veículo, vários veículos, baixa confiança, sem internet, timeout, erro do
servidor, imagem escura/borrada, servidor não configurado, cancelamento pelo usuário (em qualquer etapa).

O modo simulado tem cenários forçáveis em **Configurações → Desenvolvimento** (só no build debug):
sucesso, baixa confiança, nenhum veículo, vários veículos, sem internet, timeout e erro do servidor.

## Regras do jogo

| Raridade | Base |
|---|---|
| Comum | 10 |
| Incomum | 25 |
| Raro | 60 |
| Épico | 150 |
| Lendário | 400 |

- Modelo inédito na coleção: **+50%**. Modelo repetido: vale **50%** da base.
- Correção manual: vale **50%**. A raridade passa a vir do catálogo, e modelos fora do catálogo contam como
  Comum (assim não dá para "inventar" um lendário). Escolher uma alternativa sugerida pela IA não é penalizado.
- Sequência de dias: **+5% por dia a partir do 2º**, até +50%.
- Acima de 30 scans no dia, o carro é salvo mas não pontua.
- Nível *n* exige `50·n·(n−1)` XP (2→100, 3→300, 5→1000…). Títulos: Novato, Observador, Caçador de Carros,
  Colecionador, Especialista, Lenda das Ruas.
- **Missões diárias**: 3 por dia, sorteadas de forma determinística pela data (ex.: "Encontre um SUV").
- **Conquistas**: 13 permanentes (primeira captura, 10/50 carros, marcas, raridades, sequências, cores…).
- O **CarDex** (coleção) lista 43 modelos de referência; os não encontrados aparecem como "???".

## Privacidade, segurança e LGPD

- Sem GPS e sem permissão de localização (removida do manifesto). Cidade aproximada só se o usuário
  ativar e **digitar**.
- Placas nunca são lidas para identificação, guardadas, enviadas ou buscadas. O texto do OCR só é usado,
  em memória, para decidir o que borrar.
- O app não identifica proprietários e não informa trava, alarme, rastreador ou vulnerabilidades.
- Imagens guardadas e compartilhadas são sempre as já borradas (compartilhamento via `FileProvider`).
- Backup em nuvem e transferência entre aparelhos desativados; tráfego HTTP em texto puro bloqueado.
- Telas de consentimento (onboarding), política de privacidade, revogação de consentimentos,
  **exportar dados** (JSON) e **apagar todos os dados**.
- Aviso para não usar dirigindo no onboarding, na câmera, na home e nas configurações.

## Limitações conhecidas do MVP

- A detecção de placas é heurística (OCR + formato). Placas muito pequenas, inclinadas ou sujas podem
  escapar. O texto avisa o usuário, mas um detector de placas dedicado deve ser avaliado.
- O modo simulado não "vê" o carro: o resultado vem do hash da imagem. O modo "Servidor CarDex"
  usa o backend em `backend/`, que identifica o carro de verdade com o Claude.
- O token `X-CarDex-Client` fica dentro do APK: dificulta uso casual do endpoint, mas não é
  autenticação. Defina limite de gastos na sua conta da Anthropic.
- Valores são ilustrativos. Uma fonte licenciada deve ser plugada via `VehicleValuation`.
- A política de privacidade é um rascunho: revise com assessoria jurídica e preencha controlador/DPO.
- O app é só local: não há contas, ranking ou sincronização.
