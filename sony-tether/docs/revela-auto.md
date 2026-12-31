# Revela Auto: só o smartphone, no tripé

O terceiro modo do Revela, disponível a partir da versão 0.25.0-beta.

O celular fica parado no tripé e fotografa sozinho, com a própria câmera, quando uma pessoa cruza a
linha marcada na tela. Não usa câmera profissional nem disparo por cabo (PTP).

Cada foto:
- entra numa sessão do Revela;
- passa pela seleção automática;
- recebe o preset escolhido;
- vai para a fila de envio (Banlek, Google Drive ou Fotop).

**Limites honestos:** a qualidade não é a de uma câmera profissional, e o Auto não substitui o
fotógrafo. Ele serve para cobrir um ponto fixo da prova. A detecção roda no próprio celular, sem
nuvem.

## Como usar

1. Na tela inicial, toque em **Revela Auto** e libere a câmera quando o Android pedir. Ele abre
   **em pé**, porque a maioria das fotos de atleta é vertical. O botão **Deitar** (ou **Em pé**) no
   menu lateral gira a tela; com o Auto armado, ele não gira.
2. **Perfil:** escolha corrida, chegada/pódio, crossfit ou beach tennis. O perfil monta a linha, o
   sentido, a rajada e a pausa entre disparos.
3. **Linha:** arraste as pontas A e B, ou a linha inteira. Os cantos tracejados mudam a zona; fora
   dela a imagem escurece e ninguém conta.
4. **Modo teste:** com ele ligado, toque em **ARMAR**. Cada cruzamento pisca a tela de azul e conta
   no relatório, mas nada é fotografado. Use para conferir a linha.
5. Desligue o modo teste e toque em **ARMAR**: cada cruzamento pisca a tela de branco e dispara a
   rajada. Para parar, toque em **DESARMAR**.

**Nunca arma sozinho.** Ao abrir, ao voltar de outro app ou depois de uma parada, o Auto fica
desarmado. Ele também desarma se o fotógrafo sair da tela.

## O que aparece na tela

- **Estado:** Desarmado, Armado, Teste, Fotografando, Pausa entre disparos (com contagem) ou Parado.
- **Contadores:** fotos, cruzamentos e o limite da sessão.
- **Linha de situação:** detector e quadros por segundo, fila de envio, bateria, temperatura,
  memória livre e rede.
- **Avisos em dourado:** celular quente, bateria baixa, pouca memória, fila crescendo, ou pouca luz
  para a velocidade escolhida.
- **Caixas das pessoas:** verde quando a pessoa conta, cinza quando é pequena demais, tem confiança
  baixa ou está fora da zona. Cada caixa mostra o número da pessoa e a confiança.

## Como decide (`auto/AutoTrigger.kt`)

- **Rastreamento:** o app prevê onde cada pessoa deve estar (pela velocidade) e liga cada caixa à
  pessoa certa pela sobreposição e pela distância. Isso segura o rastro quando dois atletas passam
  lado a lado. Cruzar é o centro da caixa passar de um lado da linha para o outro. Cada pessoa
  dispara uma vez só.
- **Contra disparo falso:**
  - a pessoa precisa aparecer em 3 quadros seguidos antes de contar (some com reflexo e sombra de um quadro só);
  - há uma faixa em volta da linha (2% da imagem) que não muda o lado: quem fica parado em cima dela não dispara;
  - velocidade mínima atravessando a linha (8% da imagem por segundo): público parado, juiz e braço mexendo não contam.
- **Disparo antecipado:** o app mede, a cada rajada, quanto a câmera demora do quadro até expor a
  foto (mediana das últimas 9) e dispara esse tempo antes, pela velocidade de cada atleta. Assim a
  foto sai com o atleta na linha, não um passo depois. O painel mostra "antecipa N ms".
- **Grupo:** quem cruza durante a rajada ou a pausa entre disparos entra numa fila. Assim que a
  câmera fica livre, sai uma rajada para o que está mais perto da linha, se ele ainda estiver
  inteiro na imagem (até 1,5 s). A pausa vale só para não repetir a mesma cena.
- **Filtros:** zona, tamanho mínimo (em % da altura da imagem), confiança mínima (média dos
  quadros, 0,4 por padrão) e sentido.
  - Com a linha em pé, "ida" é da esquerda para a direita.
  - Com a linha deitada, "ida" é de baixo para cima.
  - A seta dourada na tela mostra o sentido que dispara.
- **Limites:**
  - pausa entre disparos;
  - rajada de 1 a 10 fotos (Disparo › Rajada), com o tempo entre as fotos: o mais rápido que o
    celular faz, ou espaçadas de 50 a 500 ms para pegar momentos diferentes da passada;
  - de cada rajada vão para o envio só a mais nítida, as 2 ou 3 mais nítidas, ou todas as nítidas
    e diferentes (padrão). Todas ficam guardadas na sessão;
  - máximo de fotos por minuto;
  - máximo de fotos por sessão;
  - não dispara enquanto a rajada anterior não terminou.
- **Erros de captura:** três seguidos param o Auto.

Cada decisão vai para o log `files/auto/<sessão>.csv` (hora, evento, pessoa, detalhe). Isso inclui
os cruzamentos ignorados e o motivo de cada um.

## Onde pôr a linha (`auto/LineAdvisor.kt`)

Na gravação de uma corrida de rua (31/12/2026), a estrada fazia curva e os atletas vinham e iam ao longo dela,
olhando para o celular. Com a linha em pé no meio da imagem, quem vinha cruzava ainda pequeno, longe (e era
descartado pelo tamanho mínimo), e saía grande pela esquerda sem cruzar nada. Em 15 pessoas, 5 disparos.

- **O que cruza a linha** (Disparo › O que cruza a linha): os pés (padrão; corrida, chegada) ou o centro do corpo
  (salto; crossfit e beach tennis já vêm assim). Quem vem de frente cresce na imagem e o centro quase não anda;
  os pés descem.
- **Perfil "Corrida de frente"**: linha deitada atravessando a pista em 72% da altura, pelos pés, rajada de 5 a
  120 ms enviando as 2 mais nítidas.
- **SUGERIR** (na edição da linha) e o aviso ao desarmar: com o Auto armado (teste ou não), guarda o caminho de cada
  pessoa. Testa 12 ângulos × 81 pontos e fica com a linha que mais gente cruza já grande (tamanho mínimo) e inteira
  na imagem. Na gravação: 8 disparos em vez de 5 (`AutoReplayTest.suggestedLineCatchesMoreRunners`).
- O detector "Movimento" volta para "Pessoas" uma vez (quem escolheu na época do detector de uma pessoa só).

## Detecção (offline)

- **Pessoas:** detector de objetos do Google (MediaPipe, modelo EfficientDet-Lite treinado no
  COCO), que roda no celular, sem internet. Acha várias pessoas por quadro, cada uma com a sua
  caixa e confiança, então um grupo lado a lado vira um rastro por atleta. Começa no modelo
  preciso, na placa de vídeo do celular quando dá; se passar de 90 ms por quadro, troca sozinho
  para o rápido (Mais › Diagnóstico mostra qual está em uso e o tempo). Caixa mais larga que alta
  ou minúscula (carro, placa, cabeça solta) é descartada.
- **Teste com corrida de verdade:** os quadros de um vídeo de corrida (10 por segundo) passaram
  pelo detector, e as caixas estão em `app/src/test/resources/corrida-deteccoes.txt`. O teste
  `AutoReplayTest` passa tudo pela decisão de disparo: 24 rajadas, uma por atleta que cruzou a
  linha, nenhuma repetida. Com o detector antigo (uma pessoa por quadro), eram 14.
- **Movimento:** compara cada quadro com o fundo aprendido, sem modelo. Vê vários atletas ao mesmo
  tempo, mas exige o celular bem firme. Se a imagem inteira muda (luz acendeu, alguém mexeu no
  tripé), ele aprende o fundo de novo.
- **Desempenho:** a análise usa quadros de 640 px numa thread própria. Se ela estiver ocupada, o
  quadro é descartado, então a prévia e a captura nunca travam.

## Câmera (`auto/AutoCamera.kt`, Camera2)

O que o aparelho não permite aparece em vermelho na tela Câmera, com o motivo.

| Controle | Como funciona | Quando o aparelho não suporta |
|---|---|---|
| Lente | câmeras traseiras que o Android expõe | muitos aparelhos mostram só uma; as outras lentes entram pelo zoom |
| Zoom | zoom do sistema (troca de lente sozinho, Android 11+) | só zoom digital, com aviso de que perde resolução |
| Foco travado | foco manual na distância atual | trava o último foco, mas pode variar; lente de foco fixo não trava |
| Exposição | compensação em EV | aviso |
| Velocidade mínima e ISO máximo | "prioridade de velocidade": obturador fixo, e o ISO acompanha o brilho do quadro até o máximo escolhido | sem controle manual (MANUAL_SENSOR): fica no automático, com aviso |
| Balanço de branco | modos que o aparelho tem | só automático |
| RAW/DNG | **não grava nesta versão**, mesmo em aparelho que suporta: deixa a rajada lenta e esquenta o celular. Só depois de testar por aparelho | — |

**Foco e luz na linha:** a câmera foca e mede a luz na região em volta da linha (dentro da zona),
onde o atleta vai estar na foto, e não no céu ou no prédio atrás. Muda sozinho quando você move a
linha.

**A melhor da rajada é a do atleta nítido:** a nitidez é medida na caixa de quem disparou (onde ele
deve estar na foto), não na imagem inteira. Um fundo nítido não salva mais uma foto com o atleta
tremido.

As fotos saem em JPEG de qualidade 95, com o giro certo, em **9:16** (16:9 com o celular deitado), na maior resolução que o aparelho tem nessa proporção. Em Câmera › Proporção da foto dá para trocar para 3:4, que usa o sensor inteiro e tem mais resolução.

## Fotos, sessão e envio

- **Sessão:** cada foto é salva como original em `Imagens/Revela/<sessão>`. A sessão é uma sessão
  normal do Revela: aparece no modo fotógrafo para revisar, vender e entregar.
- **Seleção automática:** de cada rajada, a foto mais nítida fica. As outras parecidas com ela
  ficam marcadas como repetidas, e as tremidas, como tremidas.
- **Envio:** **as rejeitadas não são enviadas**, a não ser que o fotógrafo ligue essa opção.
- **Preset:** pode ser o Original, um dos filtros da Cabine ou um preset do Lightroom importado. A
  versão com preset (3000 px) fica em `<sessão>/Com preset`.
- **Destinos:**
  - Banlek: a mesma fila do modo fotógrafo, sem duplicar (SHA-256 e nome por álbum).
  - Google Drive: pasta do DriveSync do evento.
  - Fotop: pasta "Fotop ao vivo".


**Preset do Lightroom.** Em Envios › Importar preset do Lightroom (.xmp, .zip com vários, .dng ou
.lrtemplate). O último importado já fica escolhido, e o painel de cima mostra "preset <nome>". Cada
foto boa sai com ele (3000 px) na pasta `Com preset` da sessão, mesmo sem envio ligado, e é essa
versão que vai para a Banlek, o Drive e a Fotop; o original fica sempre guardado. Se o Auto nunca
teve um preset escolhido, ele usa o preset ativo do modo fotógrafo.
## Tela apagada enquanto armado

Armado e 15 s sem ninguém tocar, a tela fica preta, com o brilho no mínimo e só um resumo pequeno
(estado, fotos, última foto, último número de peito, bateria e temperatura). A detecção e as fotos
continuam iguais. Um toque acende a tela, sem apertar nada por baixo. Desarmar, parar por segurança
ou ligar a contagem manual do teste de campo mantém a tela acesa. Desliga em Mais › Apagar a tela.

## Número de peito (`Bibs.kt`)

Cada foto que vale (a melhor da rajada) passa pelo leitor de texto do Google, que roda no celular,
sem internet. Fica o número maior da foto (o do peito) e os do mesmo tamanho, até 3 atletas;
textos pequenos (patrocínio, placa, relógio), palavras e "10km" ficam de fora, e O/I lidos no lugar
de 0/1 são corrigidos. As repetidas da rajada herdam o número. O número vai:

- no começo do nome do arquivo enviado: `1234_Prova_20261230_0042.jpg` (dois atletas: `1234-567_…`);
- na sessão, e daí na busca do modo fotógrafo (Mostrar › Número de peito);
- na galeria do QR: o atleta digita o número e vê só as fotos dele (ou abre o link com `#1234`).

O modo fotógrafo também lê o número das fotos da Sony quando elas chegam, e "Analisar a sessão"
lê as que ficaram sem. Liga e desliga em Ajustes (modo fotógrafo) e em Envios (Auto). Número
dobrado, tapado pelo braço ou de lado não sai: a foto continua na sessão, só sem número.

## Parada segura (`auto/AutoSafety.kt`, conferida a cada 2 s)

O Auto desarma, toca um bipe e mostra o motivo numa faixa vermelha quando acontece qualquer uma
destas situações:

- aviso térmico do Android "grave" ou pior;
- bateria acima de 45 °C;
- bateria em 10% ou menos, fora da tomada;
- menos de 500 MB livres;
- 300 fotos ou mais esperando envio;
- três erros de captura seguidos;
- erro ou desconexão da câmera.

Para voltar, o fotógrafo resolve o problema e toca em ARMAR de novo.

## Relatório de aproveitamento

O botão Relatório mostra o texto abaixo, que dá para compartilhar. Ele também fica salvo em
`files/auto/<sessão>-relatorio.txt`.

- tempo armado, de verdade e em teste;
- cruzamentos válidos e disparos;
- cruzamentos que não dispararam, e por quê;
- cruzamentos ignorados, por motivo;
- fotos aproveitáveis, tremidas e repetidas;
- disparos com pelo menos uma foto nítida;
- latência (do quadro que disparou até a câmera começar a expor);
- erros e paradas;
- envios.

Com a **contagem manual** ligada (em Mais), aparece o botão "+1 real" para o teste de campo, e o
relatório calcula as duas metas do MVP.

## Testes automáticos

`AutoTriggerTest` cobre:
- cruzamento, sentido (linha em pé e deitada), tamanho, confiança e zona;
- pausa entre disparos, limites por minuto e por sessão;
- modo teste e começar desarmado;
- parada depois de três erros;
- dois atletas ao mesmo tempo;
- parada segura;
- prioridade de velocidade;
- detector de movimento e giro da caixa;
- relatório.

`BanlekUploadTest.autoPhotoQueuedTwiceGoesOnce` confere que a mesma foto do Auto não sobe duas vezes.

As capturas `design/auto-*.png` são feitas sem câmera de verdade: a área da prévia sai em branco.

## Teste de campo (falta fazer)

**Nenhum aparelho foi validado ainda.** O Auto só foi testado no computador.

**Protocolo:**
- 2 horas num treino, num celular topo de linha e num intermediário.
- Em cada um:
  1. Escolha o perfil e calibre, cronometrando a montagem (meta: menos de 5 minutos).
  2. Ligue a contagem manual e toque "+1 real" a cada cruzamento real.
  3. No fim, compartilhe o relatório e o Diagnóstico.
- Anote também:
  - falsos positivos (disparos sem ninguém cruzando);
  - bateria no início e no fim;
  - temperatura máxima;
  - travamentos;
  - uploads que chegaram à Banlek.

**Critério do MVP:**
- 90% dos cruzamentos válidos com foto aproveitável;
- menos de 10% de disparos inúteis;
- nenhum travamento;
- montagem e calibração em menos de 5 minutos.

| Aparelho | Android | Resultado |
|---|---|---|
| (topo de linha) | | não testado |
| (intermediário) | | não testado |

## Limites conhecidos

- O detector "Pessoa" vê uma pessoa por vez. Com vários atletas juntos, use "Movimento".
- O Android não deixa outros apps usarem todas as lentes em muitos aparelhos.
- A "prioridade de velocidade" só existe em aparelho com controle manual (MANUAL_SENSOR).
- RAW/DNG fica para depois do teste por aparelho.
- O app da Banlek precisa estar aberto em segundo plano, como no modo fotógrafo.
- Não muda preço, teste grátis nem licença: o Auto usa a mesma chave do Revela.
