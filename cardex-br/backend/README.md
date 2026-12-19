# CarDex BR — backend de reconhecimento (Vercel + Claude)

Implementa `POST /v1/vehicles/recognize` conforme [`../docs/backend-contract.md`](../docs/backend-contract.md).
Recebe a foto **já tratada** pelo app (placas e rostos borrados, sem EXIF), pede ao Claude
(`claude-opus-5-5`, saída estruturada) a identificação e devolve o JSON do contrato.

Produção: **https://cardex-br-api.vercel.app** (`/health` mostra se está configurado).

## Variáveis de ambiente (Vercel → Project → Settings → Environment Variables)

| Nome | Obrigatória | Para quê |
|---|---|---|
| `ANTHROPIC_API_KEY` | sim | Chave da API da Anthropic (console.anthropic.com). Nunca vai para o app nem para o git. |
| `CARDEX_APP_TOKEN` | não | Se definida, exige o cabeçalho `X-CarDex-Client` com o mesmo valor. |

Depois de mudar uma variável, faça um novo deploy (Deployments → Redeploy).

## Privacidade

- A imagem fica só em memória durante a requisição; nada é gravado e os logs não têm imagem nem resultado.
- O prompt proíbe ler placas, identificar pessoas/donos e comentar trava, alarme ou rastreador.
- O valor é uma estimativa do modelo, rotulada "Estimativa por IA" + aviso. Sem consulta à Tabela FIPE.
- A requisição usa fallback automático no servidor da Anthropic se o modelo recusar por engano.

## Desenvolvimento

```bash
npm install
npm run typecheck
npm test          # testes sem chamar a API (analisador falso)
npx vercel deploy --prod
```
