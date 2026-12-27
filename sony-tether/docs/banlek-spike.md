# Revela + Banlek: spike de integração (Fase 0)

Data: 27/12/2026. Só fontes públicas e APIs públicas do Android. Não houve engenharia reversa,
captura de tráfego, login automatizado nem acessibilidade.

## O que foi verificado

| # | Pergunta | Evidência | Resultado |
|---|----------|-----------|-----------|
| 1 | O app Banlek Android aceita `ACTION_SEND` / `ACTION_SEND_MULTIPLE` de imagem? | Busca na Play: "Banlek Tethered Capture", pacote `com.banlek.fotografo`. A página do app não pôde ser lida daqui. | **Pendente no tablet.** O Revela 0.22.0 testa isso sozinho (Diagnóstico) e tem o botão de teste. |
| 2 | Deep link / app link documentado, álbum, token, integração? | Uploader (Mac) cita "Banlek link integration", sem documentação. A central de ajuda (ajuda.banlek.com) recusou a leitura (HTTP 403). | Nada documentado. O Diagnóstico mostra se o app abre links banlek.com. |
| 3 | O FTP da Banlek tem credenciais reutilizáveis? | iOS 2.9.7: "o painel FTP reabre na pasta ativa". Não diz como obter as credenciais nem se servem fora da câmera. | **Pendente no tablet:** ver no app o que o painel FTP mostra. |
| 4 | O Banlek mobile vigia pasta / MediaStore? | Só o Uploader **para Mac** vigia pasta ("monitors folders automatically"). A página do iOS fala em enviar "do rolo da câmera ou da nuvem". | Não comprovado no Android. |
| 5 | API ou programa de parceria oficial? | Nenhuma página pública cita API, SDK ou parceria. | Não existe publicamente. Caminho: pedir à Banlek pelo suporte. |

Outros fatos públicos:
- Captura Vinculada iOS 2.9.9: "Importe presets do Lightroom e escolha o tratamento por álbum ou origem". O preset já existe do lado da Banlek no iOS. No Android, não confirmado.
- RAW→JPEG: nenhuma página pública diz isso.

## Rotas

| Rota | Evidência | Confirmação manual | JPEG editado | Lote/fila | Risco de quebra | Conformidade |
|------|-----------|--------------------|--------------|-----------|-----------------|--------------|
| 1. API oficial / parceria | Não existe pública | n/a | sim | sim | baixo | ok, se autorizada |
| 2. Intent `ACTION_SEND` para `com.banlek.fotografo` | Pendente no tablet | provável (escolher álbum) | sim | só se aceitar `SEND_MULTIPLE` | médio (o app pode mudar) | ok: Intent público |
| 3. FTP oficial da Banlek | Painel FTP existe no iOS; uso por terceiros não documentado | não | sim | sim | alto | **só se a Banlek disser que pode** |
| 4. Pasta de saída (já existe: Imagens › Revela › Banlek ao vivo) | Uploader Mac vigia pasta | não, no Mac | sim | sim | baixo | ok |
| 5. Compartilhar em lote manual | Intent público | sim | sim | sim | baixo | ok |

## Rota escolhida agora

Nenhuma rota automática no Android está comprovada. Ficam:
- **Rota 4**: a pasta, que já existe (JPEG final, preset, sem rejeitadas, nome estável, sem duplicar).
- **Rota 2 como teste assistido**: botão "Teste: mandar uma foto para o app da Banlek" e linhas
  "Banlek:" no Diagnóstico.

Envio automático pela Banlek fica desligado até haver evidência.

## O que o fotógrafo precisa fazer no tablet (5 minutos)

1. Instalar o Revela 0.22.0 e o app da Banlek para fotógrafos (Banlek Tethered Capture).
2. Revela › Upload ao vivo › Banlek › "Teste: mandar uma foto para o app da Banlek".
3. Anotar:
   - o app abriu?
   - perguntou o álbum, ou mandou para um álbum fixo?
   - pediu para confirmar?
   - a foto chegou ao álbum no site, e com o preset?
4. No app da Banlek, abrir o painel FTP/Wi-Fi e anotar quais campos aparecem: host, porta, usuário, senha, pasta. Não mandar a senha.
5. Revela › Ajustes › Diagnóstico › Copiar, e enviar as linhas "Banlek:".

## Próximo passo, conforme o resultado

- **Aceita `SEND_MULTIPLE` e manda para o álbum certo sem confirmar:** adaptador automático com
  fila persistente, idempotência por SHA-256 + álbum, backoff, pausa.
- **Aceita, mas pede confirmação:** fila + envio assistido em lote ("Mandar 37 fotos para a Banlek").
- **Não aceita:** fica a pasta (rota 4) e o pedido de parceria/API à Banlek.
