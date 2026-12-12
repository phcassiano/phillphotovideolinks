# Nós Dois: site

App para casais em uma página (`index.html`) + uma função do Vercel (`api/space.js`) que guarda o espaço de cada casal no Upstash Redis.

## Publicar no Vercel
1. Em vercel.com → **Add New… → Project**, importe o repositório `phcassiano/phillphotovideolinks`.
2. Em **Root Directory**, escolha `nos-dois/site`. Framework: **Other**. Sem comando de build.
3. **Deploy.**
4. No projeto, aba **Storage** → crie um banco **Upstash** ou o **Redis** oficial e conecte ao projeto. O código aceita as variáveis do Upstash (`KV_REST_API_URL`/`KV_REST_API_TOKEN` ou `UPSTASH_REDIS_REST_*`) e qualquer `REDIS_URL` (inclusive com prefixo, como `kv_REDIS_URL`).
5. Faça **Redeploy** para as variáveis valerem.

Sem o passo 4 o site funciona, mas salva só no aparelho (sem sincronizar o casal).

## Como funciona a dois
- Quem cria o espaço vê, em **Ajustes → Usar a dois**, um código de 8 letras e números para cada pessoa.
- A outra pessoa abre o app, toca em **Tenho um código** e digita o dela; entra já com o próprio nome. O app sincroniza a cada 4 segundos.
- O servidor guarda só o hash da chave do espaço, e a chave nunca vai em links. Se um código vazar, "Gerar outro" invalida o antigo.
- Links antigos no formato `/#entrar-<id>-<chave>` não abrem mais o espaço.

## Sincronização, modo sem internet e atualizações
- **Só o que mudou:** cada gravação marca o item num histórico (`nd:<id>:chg`). O app pede "o que mudou desde a versão X" e recebe só esses itens (os apagados vêm como `null`). Espaços antigos baixam tudo uma vez e passam a usar a diferença.
- **Edição ao mesmo tempo:** cada item tem uma trava curta no servidor. Se os dois mexem em campos diferentes do mesmo item, os dois campos ficam. No mesmo campo, vale a última gravação, e os dois aparelhos terminam iguais.
- **Sem internet:** o que se faz fica numa fila no aparelho (`nd-outq-v1`) e numa cópia local. O app avisa numa faixa ("Sem conexão · 2 alterações guardadas neste aparelho") e envia sozinho quando a conexão volta, mesmo que o app tenha sido fechado.
- **Abrir rápido:** quem já entrou vê na hora a última cópia do aparelho; a conferência com o servidor acontece em segundo plano. Toda chamada tem tempo limite (o app não fica preso na tela de abertura).
- **Versão nova:** o service worker busca a página na rede primeiro (em rede ruim, depois de 4 s, abre a cópia guardada). Quando sai uma versão nova, o app recarrega sozinho se ninguém estiver digitando; se estiver, aparece "Tem uma versão nova do app · Atualizar". `APP_VER` (index.html) e `VER` (sw.js) sobem juntos; o `npm run check` confere.
- **Partes sob demanda:** retrospectiva, livro do casal, Família, Cofre e demonstração ficam em `extra.js`, baixado só quando alguém abre (ou quando o celular folga, na primeira visita). Fica guardado para o modo sem internet.

## Avisos com hora marcada
- Recado agendado: o aviso no celular do outro é guardado no servidor e sai na hora marcada pelo **`/api/cron`**. Reagendar troca o anterior; retirar o recado cancela. Cada aviso sai uma vez só.
- Com o app aberto na tela, os avisos que chegaram na bandeja são fechados (a novidade já aparece dentro do app).
- Para ligar, crie `CRON_SECRET` (texto aleatório com 16+ caracteres) no Vercel e chame `/api/cron` **a cada minuto** com o cabeçalho `Authorization: Bearer <CRON_SECRET>`. No plano Pro do Vercel, dá para usar o Vercel Cron (`"crons": [{"path": "/api/cron", "schedule": "* * * * *"}]` no `vercel.json`); no plano Hobby, o Vercel Cron só roda uma vez por dia, então use um agendador externo gratuito. Sem isso, o recado continua aparecendo na hora certa para quem abrir o app.

| Nome | Para quê |
|---|---|
| `CRON_SECRET` | Senha do `/api/cron` (avisos agendados). Sem ela, o endpoint recusa tudo. |

## Erros e registros
- Erros do app no aparelho de alguém vão para o log do Vercel como `erro_app` (mensagem, arquivo:linha, tela, versão), sem textos, nomes, e-mails ou códigos do casal (o servidor ainda corta e-mails, sequências longas e números). Limite de 30 por IP por hora.
- Se uma tela quebrar, aparece "Ops, esta tela travou" com "Voltar ao início", "Recarregar o app" e "Baixar uma cópia dos dados". Os dados não se perdem.
- Erros do servidor saem como `erro_servidor`; avisos agendados como `avisos_agendados`.

## Teste grátis, plano grátis e Premium

- Todo espaço **criado a partir desta versão** ganha 7 dias com tudo liberado. Espaços mais antigos seguem completos, sem prazo ("casal fundador").
- Quando o teste acaba, o casal fica no plano grátis: pergunta do dia, tarefas, listas, datas e avisos. As outras seções ficam com cadeado, e o servidor também recusa gravações nelas. Nada é apagado.
- Para liberar, o casal paga por Pix e recebe um **código de ativação** (`ND-XXXX-XXXX`, mensal ou anual). Um código vale uma vez e os meses se somam.
- Os códigos são gerados no painel **`/admin`**.

Variáveis de ambiente no Vercel (Settings › Environment Variables):

| Nome | Para quê |
|---|---|
| `NOS_DOIS_ADMIN_KEY` | Senha do painel `/admin` (mínimo 10 caracteres). Sem ela o painel não abre. |
| `NOS_DOIS_WHATSAPP` | Seu WhatsApp com DDI e DDD, ex.: `5511999990000`. Vira o botão "Falar no WhatsApp". |
| `NOS_DOIS_PIX` | Sua chave Pix, mostrada com botão de copiar. |

### Pix automático pelo app (preparado, desligado)
Preços vêm do servidor (`api/_pay.js`): **R$ 9,90/mês** e **R$ 69,90/ano** para o casal. Sem gateway configurado, o app mostra só o fluxo manual acima (Pix + comprovante + código).

Quando houver um gateway escolhido, o fluxo fica: "Pagar com Pix agora" → QR/copia-e-cola → o app consulta o status a cada 4 s → o gateway avisa em **`/api/pagamento`** (webhook) → o Premium libera sozinho para os dois. O webhook confere a assinatura, ignora eventos repetidos e **sempre reconsulta o status no gateway** antes de liberar. Histórico em Ajustes → Histórico de pagamentos. Aviso de renovação quando faltam 7 dias (não há cobrança automática).

| Nome | Para quê |
|---|---|
| `NOS_DOIS_PAY_PROVIDER` | Nome do adaptador do gateway. Vazio = desligado. `fake` só funciona fora de produção (testes). |
| `NOS_DOIS_PAY_WEBHOOK_SECRET` | Segredo do webhook (16+ caracteres), conforme o gateway. |

Para ligar um gateway real falta: escolher o gateway, criar o adaptador em `api/_pay.js` (`createPix`, `getStatus`, `verifyWebhook`) e cadastrar a URL `https://SEU_DOMINIO/api/pagamento` no painel dele.

## Privacidade e termos
- `/privacidade` e `/termos` leem os dados do responsável de **um único arquivo: `legal.js`** (nome ou razão social, CPF/CNPJ e e-mail). Preencha e publique.
- Enquanto estiver vazio, as páginas mostram um aviso neutro (sem colchetes e sem dados inventados), o painel `/admin` mostra um alerta e o servidor registra `legal_incompleto` no log de produção. `npm run check:prod` (em `nos-dois/`) falha listando o que falta.
- Quem cria o espaço precisa marcar o aceite da política e dos termos (inclui dados de gestação e dos filhos). Quem entra por código vê o aviso no mesmo cartão.
- Em **Ajustes → Privacidade**: baixar uma cópia dos dados (JSON, com plano e aparelhos) e apagar tudo. O app só limpa o aparelho depois que o servidor confirma a exclusão.

## Acesso e recuperação
- O acesso é pelo código de entrada de 8 letras e números. O onboarding avisa que perder o código e o celular pode bloquear o acesso.
- **Folha de recuperação** (Ajustes → Acesso e segurança, e lembrete no início): código de 20 letras e números, mostrado uma vez, de uso único. Em "Perdi o acesso", na tela de entrada, ele devolve o acesso e o app já mostra uma folha nova.
- **Aparelhos conectados**: lista com tipo de aparelho e último acesso. "Desconectar todos os outros aparelhos" troca a chave do espaço e os dois códigos.
- **E-mail de recuperação (opcional, desligado por padrão)**: link mágico de uso único, válido por 15 minutos. Liga sozinho quando as três variáveis abaixo existem no Vercel. O servidor guarda só o hash do e-mail.

| Nome | Para quê |
|---|---|
| `RESEND_API_KEY` | Chave da conta no Resend (envio do e-mail). |
| `NOS_DOIS_EMAIL_FROM` | Remetente verificado, ex.: `Nós Dois <oi@seudominio.com>`. |
| `NOS_DOIS_SECRET` | Texto aleatório com 32+ caracteres. Cifra a chave do espaço para o link de e-mail. Se trocar, os e-mails cadastrados param de funcionar. |

## Segurança no servidor
- Códigos de entrada guardados como índice scrypt + chave cifrada com o próprio código (AES-256-GCM); a chave do espaço só como hash SHA-256. Códigos antigos (texto puro) são convertidos no primeiro uso, sem mudar o código.
- Limites: 30 códigos errados por IP por hora, 10 tentativas de recuperação por IP por hora, teto global de 3.000 erros por hora, 5 pedidos de link por IP e 3 por e-mail por hora.
- Dados gravados passam por limpeza de chaves perigosas (`__proto__`, `constructor`, `prototype`) e limite de profundidade.

## Testes
Em `nos-dois/`: `npm test` (datas em três fusos, servidor com Redis em memória, sincronização por diferença, edição simultânea, avisos agendados, pagamentos com gateway simulado, dados da demo) e `npm run check` (cópia do index.html, textos provisórios, sintaxe, dados legais). Não há dependências para instalar.

## Limites atuais
- Sem login por conta: o acesso é pelos códigos de entrada.
- Limites por IP no servidor: 1.500 pedidos a cada 10 minutos (a sincronização de vários celulares na mesma rede cabe com folga), 20 espaços novos por hora e bloqueio de 1 hora depois de muitos códigos, senhas ou ativações erradas.
- Gestação e saúde são dados sensíveis pela LGPD: a consulta com advogado prevista em `../founder/launch.md` continua recomendada antes de divulgar.
