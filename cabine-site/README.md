# Cabine de Fotos online (cabinedophill.phillcassiano.com)

Em vez do QR local (Wi-Fi do tablet), a Cabine de Fotos do Revela manda a peça pronta para
cá e o QR leva o convidado para `/f/<id>`. Lá ele vê a prévia e, para baixar em alta, segue o
Instagram do fotógrafo e deixa nome + WhatsApp (com aceite LGPD). Os cadastros ficam em `/admin`.

- Projeto "cabinedophill" no Vercel; fotos e cadastros num Blob **privado** (`cabinedophill-fotos`).
- Fotos somem sozinhas em 30 dias (`ttlDays`); cadastros ficam.
- O "seguir" não é conferido: o Instagram não deixa um site saber quem segue quem. O cadastro
  marca se a pessoa tocou no botão.

| Rota | O que faz |
|---|---|
| `POST /api/upload` | O tablet manda prévia + final (cabeçalhos `X-Cabine-Chave`, `X-Previa-Tamanho`, `X-Tipo`) |
| `GET /api/foto?id=` | Dados da página (evento, Instagram, GIF ou não) |
| `GET /api/img?id=` | Prévia |
| `POST /api/liberar` | Cadastro; devolve o link do arquivo final |
| `GET /api/baixar?id=&t=` | Arquivo final (só com a ficha do cadastro) |
| `GET /api/leads` | Cadastros para o `/admin` (cabeçalho `X-Senha`) |

Variáveis no Vercel (secretas): `CABINE_CHAVE` (a mesma digitada no tablet), `CABINE_SEGREDO`,
`CABINE_ADMIN_SENHA`; `CABINE_URL`; e `BLOB_READ_WRITE_TOKEN` (vem da ligação com o Blob).
Teste: `node test/fluxo.test.js`.

DNS: `cabinedophill` CNAME `cname.vercel-dns.com` no painel do domínio (Hostinger).
