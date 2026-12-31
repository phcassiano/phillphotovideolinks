# Cabine de Fotos online (cabinedophill.phillcassiano.com)

Em vez do QR local (Wi-Fi do tablet), a Cabine de Fotos do Revela manda a peça pronta para
cá e o QR leva o convidado para `/f/<id>`: ele vê a foto e baixa direto no celular, sem cadastro.

- Projeto "cabinedophill" no Vercel; fotos num Blob **privado** (`cabinedophill-fotos`).
- A primeira abertura da página grava `f/<id>/aberto.json`; 24 h depois a foto deixa de ser
  servida e é apagada (na hora em que alguém tenta abrir, a cada envio do tablet e na faxina diária
  do cron `/api/limpar`). Foto nunca aberta some sozinha em 30 dias (`ttlDays`).

| Rota | O que faz |
|---|---|
| `POST /api/upload` | O tablet manda prévia + final (cabeçalhos `X-Cabine-Chave`, `X-Previa-Tamanho`, `X-Tipo`) |
| `GET /api/foto?id=` | Dados da página; a primeira chamada começa as 24 h |
| `GET /api/img?id=` | Prévia |
| `GET /api/baixar?id=` | Arquivo final (`&ver=1` abre em vez de baixar) |
| `GET /api/limpar` | Faxina diária (cron, `Authorization: Bearer $CRON_SECRET`) |

Variáveis no Vercel (secretas): `CABINE_CHAVE` (a mesma digitada no tablet), `CRON_SECRET`;
`CABINE_URL`; e `BLOB_READ_WRITE_TOKEN` (vem da ligação com o Blob). Teste: `node test/fluxo.test.js`.
