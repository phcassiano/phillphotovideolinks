# Cabine de Fotos (`booth/`)

O convidado se fotografa sozinho com a câmera do tablet ou celular: 4 fotos guiadas, a tirinha
montada por ele e a entrega impressa, no celular (QR na rede local) ou em versão story. Tudo offline.
O antigo modo "Revela Cabine" (câmera Sony no cabo, filtro na hora) agora se chama **Eventos Pro**.

## Fluxo

1. **Início**: nome do evento, "Fotos por <estúdio>", botão **Entrar na cabine** e os temas (Ano Novo,
   Casamento, Aniversário, Formatura, Corporativo, Livre), se o fotógrafo deixar o convidado escolher.
2. **Pagamento** (só com cobrança ligada): pago por sessão (QR do Pix com a chave dos Ajustes de vendas;
   o fotógrafo confirma com a senha, ou segurando o botão se não houver senha) ou código (cada código
   libera uma sessão). Grátis pula esta tela.
3. **Preparação**: prévia espelhada em tela cheia, com o retângulo 4:3 da foto, "Todo mundo no quadro?" e **Começar**.
4. **4 fotos**: pose do tema em letra grande, contagem 3-2-1 (número grande e bip), tela branca no clique
   (flash de tela), som do obturador e a miniatura embaixo. Depois de cada foto: **Refazer esta** ou
   **Próxima** (segue sozinho em 3,5 s; na última, em 6 s).
5. **Personalização**: papel (branco, preto, cor do tema), efeito (cor, P&B, retrô, quente, frio), texto
   da tirinha, carimbo (ano ou logo) e brilho, com a prévia ao vivo.
6. **Entrega**: **Imprimir**, **Salvar no celular** (QR), **Versão story** (1080×1920) e **Terminar**.
   Volta sozinho ao início (45 s padrão, contados desde o último toque).

## Galeria do Revela

Cada evento tem uma sessão "Cabine de Fotos · <evento>" na galeria do modo fotógrafo, com as 4 fotos
originais (não espelhadas) e a tirinha (marcada com ♥). A página de impressão vai para a subpasta
Impressao e o story para Story.

## Ajustes do fotógrafo

Segure o nome do evento na tela inicial (pede a senha, se houver): evento, tema padrão, texto e poses do
tema (`{evento}` e `{data}`), contagem 3/5/10 s, flash de tela, som, câmera da frente ou de trás,
cobrança (grátis, paga, código), valor, códigos, senha, impressão automática, tamanho (duas tirinhas no
10×15 para cortar, ou tirinha 5×15), cópias, tempo para voltar, modo quiosque (fixa o app na tela),
contagem de sessões do dia. Logo, estúdio e Instagram vêm da marca do modo fotógrafo. O Wi-Fi do QR é o
mesmo do Eventos Pro.

## Erros

Câmera ocupada ou sem resposta: aviso com **Tentar de novo** e **Voltar ao início**. Impressora que não
responde: aviso e o QR. Sessão abandonada por 3 minutos volta ao início.

## Testes

`BoothTest`: cobrança (grátis nunca para; pago nunca entrega sem liberar; cada código vale uma vez),
texto do tema, poses próprias, proporção da tirinha e das fotos, efeitos, página dupla, story e as
capturas `design/tirinha-*.png` (com fotos de mentira).

## Fora desta versão

Filtros de rosto e realidade aumentada, publicação automática em redes, busca por rosto, iOS.

## Formatos

O convidado escolhe na tela inicial (o fotógrafo pode travar um formato nos ajustes):

- **Tirinha**: 3 ou 4 fotos deitadas numa faixa 1:3 (impressa sozinha 5×15 ou duas no 10×15).
- **Foto 10×15**: 4 fotos em grade ou 1 foto grande, em pé, 1200×1800 (300 dpi).
- **GIF**:
  - **Boomerang**: depois da contagem a câmera grava ~1,6 s (12 quadros por segundo) e o GIF vai e volta sem parar.
  - **4 fotos animadas**: as fotos da sessão se alternando.

  O GIF sai com a moldura, o texto e os efeitos escolhidos, é salvo em `<pasta do evento>/Gif` e chega ao convidado pelo QR Code (Wi-Fi local, nada vai para a internet). GIF não imprime.

As fotos seguem sozinhas: conta, fotografa, mostra ~2 s (dá para refazer só aquela) e já conta a próxima. O timer (3, 5 ou 10 s) é escolhido na preparação.

## Moldura e logo do evento

Nos ajustes da Cabine (segurar a engrenagem), seção **Moldura e logo do evento**:

- **Logo do evento** (PNG, de preferência com fundo transparente), separado do logo do estúdio. Pode ir:
  - no pé, no lugar do texto;
  - no pé, acima do texto (padrão);
  - como selo no canto de cada foto.
- **Moldura PNG por formato**, desenhada por cima da peça pronta (tirinha de 3 ou 4 fotos, 10×15 grade ou 1 foto, boomerang, GIF). As áreas das fotos ficam transparentes na arte.
- **Salvar os modelos de moldura na galeria** grava em Imagens › Revela › Modelos de moldura um PNG de cada formato no tamanho final (tirinha 900×2700, 10×15 1200×1800, GIF 480×576), com as áreas das fotos marcadas. Use como guia no Canva ou Photoshop e exporte em PNG com as fotos transparentes.

O logo e as molduras valem para a prévia, a impressão, o QR, o story e o GIF.

## Cabine online (cadastro para baixar)

Ajustes da Cabine › **Cabine online**: ligue "Entregar pelo site, com cadastro" e digite a chave da cabine
(a mesma de `CABINE_CHAVE` no projeto "cabinedophill" do Vercel). Ao terminar cada sessão, a peça
(tirinha, 10×15 ou GIF) sobe para https://cabinedophill.phillcassiano.com e o QR leva o convidado a
`/f/<id>`: ele vê a prévia e, para baixar em alta, toca em "Seguir @<seu Instagram>" (de Ajustes ›
Sua marca) e deixa nome e WhatsApp com aceite. Os cadastros ficam em `/admin` (planilha CSV e
botão de WhatsApp). As fotos somem do site em 30 dias. O Instagram não permite conferir se a pessoa
seguiu: o cadastro marca só que ela tocou no botão.

Sem internet no tablet (ou chave errada), o QR volta para a rede local, como antes. O story continua
pela rede local. Código do site: `cabine-site/`.
