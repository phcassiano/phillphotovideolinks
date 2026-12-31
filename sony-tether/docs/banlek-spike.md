# Revela + Banlek: spike de integração e envio direto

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

---

## Resultado no tablet (27/12/2026) e rota escolhida

- **Compartilhar (rota 2):** o app da Banlek recebe a foto, mas abre a criação de álbum e depois a tela de conexão da câmera. Pede ação manual em cada envio, então é **assistido, não automático**.
- **FTP (rota 3):** em Album details › Camera Connection › By Wi-Fi (FTP), o app da Banlek abre um **servidor FTP no próprio tablet**:
  - porta **2100**, usuário "Anyone, with any password";
  - destino escolhido no próprio app (álbum + pasta › "Use this destination");
  - a tela diz "Scan with a camera or **FTP-compatible mobile app**".
  - Não há credencial secreta: o protocolo é público, com os dados que o app mostra ao fotógrafo.

**Rota escolhida: FTP local da Banlek (127.0.0.1:2100).** A câmera continua no cabo, só no Revela. O app da Banlek nunca abre a câmera, então os dois não disputam o USB.

```
Câmera --cabo--> Revela (preset, seleção, sem rejeitadas) --> JPEG final --> fila (SQLite)
       --> FTP 127.0.0.1:2100 --> app da Banlek --> álbum
```

Recomendado confirmar com o suporte da Banlek que esse uso por outro app é permitido, para não quebrar numa atualização.

## Como usar

1. No app da Banlek: crie ou abra o álbum › Camera Connection › By Wi-Fi (FTP) › escolha a pasta › **Use this destination**. Deixe o app aberto em segundo plano. Não ligue a câmera nele.
2. No Revela: Upload ao vivo › Banlek:
   - ligue **Enviar na hora** e **Direto para o álbum**;
   - escreva o nome do álbum (o mesmo da Banlek);
   - toque em **Testar a conexão**.
3. Fotografe. Cada foto pronta entra na fila e sobe. O contador mostra enviadas, na fila e com erro. "Ver a fila da Banlek" mostra a fila e tem os botões tentar de novo, pausar/retomar e limpar as enviadas.

Regras:
- Só sobe o JPEG final, com o preset. Nunca o RAW, nem as rejeitadas, se "pular as separadas" estiver ligado (padrão).
- Não duplica: o mesmo hash (SHA-256) ou o mesmo nome vão uma vez só por álbum. Depois de uma queda no meio do envio, o Revela confere o tamanho no servidor (SIZE) antes de mandar de novo.
- Sem o app da Banlek no ar: a fila espera e tenta de novo, com espera crescente (2 s até 5 min, com variação aleatória). Sobrevive a fechar o app e reiniciar o tablet.
- Trocar o nome do álbum: as fotos que estavam na fila do álbum anterior ficam paradas, sem ir para o novo.
- Foto mudada de visual depois de enviada: não sobe de novo, para não duplicar no álbum.
- O Diagnóstico registra o nome do arquivo e o resultado. Não há senha nem token para registrar.

Limites conhecidos:
- O Revela não sabe qual álbum está em "Use this destination". O nome digitado é só para você ver; manter os dois iguais é com você.
- A Cabine ainda não manda para a Banlek. Só o modo fotógrafo.
- O FTP é feito para câmeras. Se o app da Banlek ficar em segundo plano por muito tempo, o Android pode fechá-lo. Aí a fila espera até você reabrir o app.
