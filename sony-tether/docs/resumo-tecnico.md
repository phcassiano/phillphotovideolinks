# Revela: resumo técnico do app (versão 0.24.0-beta, dez/2026)

Documento para orientar melhorias de usabilidade. Descreve o que existe hoje, como o usuário
chega em cada coisa e as limitações conhecidas.

## 1. O produto

- **Revela** é um app Android (tablet e celular) para fotógrafos de eventos. Ele recebe as fotos da câmera
  na hora, aplica preset, mostra, vende, imprime e entrega ao cliente, tudo no aparelho e funcionando sem internet.
- **Dois modos no mesmo app**, uma chave de ativação só:
  - **Revela (modo fotógrafo):** captura, edição, seleção, venda e entrega.
  - **Revela Cabine (modo convidado):** cabine de fotos. A foto aparece grande, o convidado escolhe o filtro,
    baixa no celular pelo QR Code ou imprime.
- **Público:** fotógrafo brasileiro de eventos (festas, shows, formaturas, esporte). Usa câmera Sony
  (A7 III, A7R III), Canon ou Nikon, muitas vezes sozinho e com pressa, em ambiente escuro e barulhento.
- **Comercial:**
  - R$ 39/mês ou R$ 348/ano, com 3 dias de teste grátis;
  - venda pela Kiwify, com garantia de 7 dias;
  - a chave é assinada no servidor (ECDSA P-256) e conferida no app.
- **Projetos vizinhos no mesmo repositório:**
  - `revela-site/`: site, checkout, admin e licenças (Vercel);
  - `revela-mac/`: versão beta para Mac, em Swift.

## 2. Arquitetura

- Kotlin, sem Jetpack Compose nem AndroidX. A interface é montada em código, com helpers próprios (`Ui.kt`).
  São cerca de 13 mil linhas, pacote `com.phill.sonytether`.
- Visual em estilo Lightroom: grafite neutro, cards planos, destaque dourado (#E9B45A) e sliders finos.
  Paleta: fundo #141414, painel #1C1C1C, card #242424, texto #E8E8E8 / #A3A3A3 / #6E6E6E.
- **Telas (Activities):**
  - `HomeActivity`: escolha do modo. Com a câmera ligada no cabo, abre direto o último modo usado.
  - `MainActivity`: modo fotógrafo. Os recursos ficam divididos em arquivos `MainX.kt`.
  - `CabineActivity`: modo cabine.
- **Câmera por USB (PTP):** implementação própria (`ptp/PtpUsb.kt`, `Cameras.kt`, `SonyCamera.kt`).
  - Uma thread por sessão (`CameraSession`), com reconexão automática.
  - Destrava a câmera quando ela trava e espera quando ela responde "ocupada".
  - Só uma tela e uma sessão falam com a câmera por vez.
- **Câmera por Wi-Fi:** servidor FTP próprio no tablet (porta 2121). A câmera envia por FTP.
- Fotos salvas no MediaStore em `Imagens/Revela/<sessão>`, com os originais preservados.
- **Diagnóstico:** registro interno (últimas 400 linhas), com o erro da última vez que o app fechou
  sozinho. Dá para copiar e compartilhar.
- 109 testes automáticos (Robolectric), que também geram as capturas de tela em `design/`.

## 3. Modo fotógrafo (Revela)

### Estrutura da tela
- **Área principal:** foto grande com zoom e passagem entre fotos. Faixa de miniaturas da sessão.
- **Topo:** situação da câmera (bolinha colorida, modelo e bateria da câmera), contador de fotos e
  faixa de avisos.
- **Três abas embaixo** (ícone + nome, sublinhado dourado):
  - **Câmera:** conectar pelo cabo, receber pelo Wi-Fi (FTP), sessão, modo evento, upload ao vivo.
  - **Visual:** presets do Lightroom, luz e cor, filtros, marca d'água, recortar e girar.
  - **Entregar:** mostrar ao cliente, imprimir, vender no Pix, compartilhar.
- **Ajustes:** assinatura, dicas, diagnóstico (escondido: 5 toques na versão), trocar para a Cabine.

### Captura
- **Cabo USB:** conecta sozinho ao ligar o cabo e pede a permissão do Android uma vez.
  - Mensagens orientam o modo da câmera: na Sony, Conexão USB em "PC Remoto"; na Nikon, MTP/PTP;
    na Canon, desligar o Wi-Fi da câmera.
  - Reconecta sozinho, com espera crescente entre tentativas.
- **RAW+JPEG:** quando chegam os dois arquivos da mesma foto, fica uma foto só (de preferência o JPEG)
  e o RAW é guardado como extra.
- **Wi-Fi (FTP):** mostra os dados para digitar na câmera (endereço, porta, usuário, senha).
- **Sessões:** cada trabalho é uma sessão com nome. Os arquivos recebem nomes únicos (prefixo + número).
- **Avisos:** pouco espaço no tablet (estimado pelo tamanho médio das fotos), bateria da câmera e
  do tablet, e sem internet com upload ligado.

### Visual (edição)
- **Presets do Lightroom:** importa .xmp, .zip ou .dng.
  - Aplica na hora em cada foto que chega.
  - Faixa de presets com miniaturas; "Usar em todas?".
- **Editor** (painel à direita, em estilo Lightroom):
  - grupos recolhíveis Luz / Cor / Efeitos, cada ajuste com valor;
  - dois toques no ajuste volta ao zero;
  - botões Zerar / Copiar / Colar / Em todas.
- **Recortar e girar**, com guias de recorte para Instagram feed e story, capa e lâmina de álbum.
  As guias não cortam a foto salva.
- **Filtros** rápidos.
- **Marca d'água:** logo em PNG ou texto, com posição e tamanho. Vale para a tela e a entrega,
  nunca para a versão vendida.

### Seleção automática (offline)
- Marca as fotos tremidas ou fora de foco, as com olhos fechados (detector de rostos ML Kit, no aparelho)
  e as repetidas de uma rajada (fica a melhor).
- Nada é apagado: a foto só fica marcada, e o fotógrafo pode dizer "esta é boa".
- Também há favoritas (♥), estrelas, esconder e apagar.

### Entregar
- **Mostrar ao cliente:**
  - **Foto com QR em tela cheia:** a foto em destaque, com o QR para baixar no celular. Se houver
    Wi-Fi de convidado, mostra também o QR do Wi-Fi.
  - **Exibição em tela cheia no tablet:** slideshow com transição e zoom lento. As fotos novas entram
    na hora. Para sair, é preciso segurar o botão.
  - **Modo cliente:** o cliente navega no tablet. O fotógrafo sai segurando o cadeado por 2 s.
  - **Galeria no celular do cliente:** página servida pelo próprio tablet na rede local, sem internet,
    com link de código aleatório e QR Code.
  - **Slideshow para TV ou notebook** pela mesma rede.
- **Impressão:** pelo serviço de impressão do Android (Canon Selphy, Mopria).
  - Papel postal 100×148 mm, sem margens, gira a foto sozinho.
  - Moldura de impressão com título do evento e selo. Opções "Imprimir" e "Imprimir favoritas".
- **Vendas:**
  - Pix "copia e cola" com o valor preenchido, mostrado como QR;
  - tabela de preços e o que foi vendido em cada sessão;
  - o WhatsApp do fotógrafo vai no QR da foto impressa.
- **Sua marca:** nome do estúdio, Instagram e WhatsApp na galeria do cliente; logo.

### Modo evento
- Um botão liga um pacote para o evento: galeria no ar e envios ao vivo ligados.
- Continua de onde parou se o app for reaberto.

### Upload ao vivo
Cada foto nova sai pronta: com o preset, a edição e o recorte, sem a marca d'água, em JPEG de 3000 px,
com nome único. Escolhas para cada destino:
- quais fotos: todas, só favoritas ou 3 estrelas ou mais;
- pular as rejeitadas pela seleção automática;
- enviar na hora.

Os destinos:
- **Fotop:** pasta "Fotop ao vivo", que o app da Fotop vigia.
- **Google Drive:** pela pasta `DCIM/revela/drive`, que o app DriveSync sincroniza.
  - Uma pasta por evento, com o nome do evento.
  - Alta resolução (até 4096 px) por padrão.
  - Começa ligado se o DriveSync estiver instalado.
  - Aviso sobre o modo Two-way do DriveSync, em que apagar no tablet apaga no Drive.
- **Banlek:**
  - envio direto para o álbum pelo FTP que o app da Banlek abre no próprio tablet (127.0.0.1:2100);
  - fila guardada em SQLite que não se perde e não duplica (hash SHA-256 + nome por álbum);
  - novas tentativas com espera crescente; botões pausar e tentar de novo;
  - tela "Ver a fila"; botão para testar a conexão;
  - trocar o álbum não mistura destinos.
- Em todos: contador "X na pasta / na fila / com problema" e "Esvaziar a pasta para o próximo evento".

## 4. Modo cabine (Revela Cabine)

- **Tela:** a foto grande dentro da moldura do evento (em pé ou deitada, com a foto encaixada na moldura).
- **Barra inferior:**
  - miniaturas de filtros com o nome embaixo (Original, P&B, Sépia, Luz, Filme, mais os presets
    importados), com a seleção marcada por contorno branco;
  - botão dourado "Baixar no celular";
  - Salvar, Enviar, Imprimir e Apagar (vermelho).
- **"Baixar no celular":** tela cheia com a foto e o QR. Mostra antes o QR do Wi-Fi de convidado,
  se estiver configurado. Fecha sozinha em 90 s.
- Passar entre as fotos anteriores. Apagar também apaga o par RAW/JPEG.
- **Opção "Todas com cada filtro":** salva todas as versões da foto.
- **Cópia no Google Drive:** cada foto, com o filtro escolhido, vai para a pasta do evento.
  Trocar o filtro troca a cópia.
- **Ajustes (engrenagem):**
  - moldura (em pé e deitada) e evento;
  - presets importados;
  - Wi-Fi de convidado;
  - Google Drive;
  - assinatura, diagnóstico e trocar para o modo fotógrafo.
- Status da câmera em pílula no canto: "Câmera desconectada" ou "<modelo> conectada".

## 5. Problemas e limitações conhecidos (relevantes para usabilidade)

- **Câmera:**
  - Ainda há quedas de conexão em alguns aparelhos. No Galaxy com Android 17, a versão 0.24 tenta corrigir.
  - Sony: é preciso lembrar de pôr a Conexão USB em "PC Remoto". É recomendado desligar a alimentação USB da câmera.
  - Ainda não testados no aparelho: leitura da bateria da Sony e a correção da trava da A7R III.
- **Dois apps disputando a câmera:** se outro app (o da Banlek, o Meus Arquivos, a Galeria) abrir a câmera, a conexão falha.
- **Banlek:** o Revela não sabe qual álbum está escolhido no app da Banlek. O nome é digitado pelo
  fotógrafo só para conferência. O app da Banlek precisa ficar aberto em segundo plano.
- **Muitas opções e textos longos:** várias telas de ajustes explicam o passo a passo em texto.
  O fluxo do primeiro uso ainda depende de ler.
- **Configurações espalhadas:** a marca, a moldura e o evento aparecem em mais de um lugar.
  O nome do evento vem do título da moldura de impressão.
- **Diálogos do sistema** (AlertDialog) para quase tudo; poucas telas próprias.
- **Sem conta e sem nuvem própria:** tudo fica no aparelho, só a licença consulta o servidor.

## 6. Perguntas úteis para a revisão de usabilidade

1. Como reduzir o primeiro uso a: ligar o cabo, escolher o preset e fotografar?
2. Como deixar visível, sem poluir, o estado de tudo o que corre em segundo plano (câmera, fila, galeria no ar, impressão)?
3. A divisão em três abas (Câmera / Visual / Entregar) faz sentido para quem está no meio do evento?
4. Como juntar evento, marca e moldura num só "Evento"?
5. Na Cabine, o convidado entende sozinho os filtros e o "Baixar no celular"?
6. Os textos de ajuda estão longos e técnicos demais?
