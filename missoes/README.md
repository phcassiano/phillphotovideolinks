# Missões Brasília

Tarefas da vida real viram missões espalhadas pelo mapa de Brasília. Quem cria cadastra as missões (título, descrição, endereço, tipo, pontos, prazo); quem joga vê os ícones no mapa, abre cada missão, traça a rota e marca como concluída. Tudo sincroniza entre os dois celulares em poucos segundos.

## O que tem
- Mapa real (OpenStreetMap) com um ícone por missão, colorido por tipo (encomenda, compras, mercado, farmácia, romance…).
- Busca de endereço (Nominatim, priorizando o DF). Também aceita colar coordenadas ou um link do Google Maps, e tocar no mapa para escolher ou ajustar o ponto.
- Na missão: descrição, endereço, prazo, prêmio, distância, **rota desenhada no mapa** (OSRM) e botões para abrir no **Google Maps** ou **Waze**.
- Concluir com comentário, tela de "Missão cumprida", pontos ($) e barra de progresso.
- **Missão secreta**: aparece trancada 🔒 até a data escolhida (o servidor não envia os detalhes antes).
- Prazo vencendo hoje faz o ícone pulsar.
- Avisos: o jogador vê "Nova missão" quando você publica; você vê "Missão cumprida" quando ele conclui.
- Instalável no celular (Adicionar à tela inicial).

## Custo
Zero para uso de um casal:
| Peça | Serviço | Custo |
|---|---|---|
| Site + função `api/jogo.js` | Vercel (plano Hobby) | grátis |
| Banco das missões | Upstash Redis pelo Vercel Marketplace | grátis (até 500 mil comandos/mês) |
| Mapa | OpenStreetMap | grátis, sem chave |
| Busca de endereço | Nominatim | grátis, sem chave (uso leve) |
| Rota desenhada | OSRM (servidor público) | grátis |
| Navegação | links do Google Maps / Waze | grátis |

## Publicar no Vercel
1. Em vercel.com → **Add New… → Project**, importe o repositório `phcassiano/phillphotovideolinks`.
2. Em **Root Directory**, escolha `missoes`. Framework: **Other**. Sem comando de build. **Deploy**.
3. No projeto, aba **Storage** → **Upstash for Redis** (ou Redis) → criar e conectar ao projeto.
4. **Redeploy** para as variáveis do banco valerem.
5. (Opcional) Em **Settings → Domains**, use algo como `missoes.phillcassiano.com`.

Sem o passo 3 a tela abre, mas só o modo de teste (salva no aparelho) funciona.

## Como usar
1. No seu celular, abra o site → **Vou criar as missões**. Aparece o código de 8 letras do jogador.
2. Envie o convite (botão **Enviar convite** em ⚙️). No celular dele: abrir o link ou **Recebi um código** e digitar.
3. Toque em **+ Nova missão**, preencha e publique. O ícone aparece no mapa dele em até 5 segundos.
4. Editar ou excluir: toque no ícone → **Editar** / **Excluir**.

A chave de quem cria fica só no seu aparelho. Se sair do jogo nele, perde o acesso de edição. **Trocar código** desconecta os aparelhos do jogador.

## Arquivos
- `index.html`: app inteiro (Leaflet + JS puro, sem build).
- `api/jogo.js`: função do Vercel. Operações: `create`, `join`, `get`, `save`, `delete`, `done`, `clearDone`, `rename`, `newCode`.
- `manifest.webmanifest`, `sw.js`, ícones: instalação no celular.

## Próximos passos possíveis
- Notificação push com o app fechado (Web Push, como no Nós Dois).
- Foto como prova ao concluir (Vercel Blob).
- APK Android reaproveitando o fluxo de Capacitor de `nos-dois/android-app`.
- Se o uso crescer: mapa com chave (MapTiler/Stadia) e geocodificação do Google ou Mapbox, que acham melhor endereços como "SQN 308 Bloco C".
