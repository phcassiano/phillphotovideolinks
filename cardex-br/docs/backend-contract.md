# Contrato do backend de reconhecimento

O app **nunca** contém chaves de API. Ele conversa só com o *seu* backend, que por sua vez chama o
provedor de IA de visão que você escolher (com a chave guardada no servidor).

## Requisição

```
POST /v1/vehicles/recognize
Content-Type: multipart/form-data
```

| Campo            | Tipo    | Descrição                                                                 |
|------------------|---------|---------------------------------------------------------------------------|
| `image`          | arquivo | JPEG de no máx. 1280 px no maior lado, **sem EXIF**, placas/rostos borrados |
| `locale`         | texto   | `pt-BR`                                                                   |
| `country`        | texto   | `BR`                                                                      |
| `client_scan_id` | texto   | UUID gerado no app (use para idempotência/logs)                           |

## Resposta 200

```json
{
  "scan_id": "uuid",
  "is_vehicle": true,
  "vehicle_count": 1,
  "make": "Volkswagen",
  "model": "Golf GTI",
  "generation": "MK7",
  "year_range": { "start": 2014, "end": 2019 },
  "category": "Hatch esportivo",
  "body_type": "Hatch",
  "color": "Cinza",
  "confidence": 0.91,
  "rarity": "RARO",
  "estimated_value_brl": {
    "min": 145000, "max": 185000, "currency": "BRL",
    "source_label": "Estimativa por IA",
    "disclaimer": "Valor estimado. Não é avaliação oficial."
  },
  "specs": { "seats": 5, "doors": 4, "fuel": null, "transmission": null, "engine": null },
  "alternatives": [ { "make": "Volkswagen", "model": "Golf Highline", "confidence": 0.62 } ]
}
```

- `rarity`: `COMUM`, `INCOMUM`, `RARO`, `EPICO`, `LENDARIO` (acentos e minúsculas também são aceitos).
- `vehicle_count` é uma **extensão opcional**: se `> 1`, o app mostra "mais de um veículo".
- `is_vehicle: false` → "nenhum veículo".
- `confidence < 0.6` → o app mostra as `alternatives` e permite correção manual antes de salvar.
- Campos desconhecidos são ignorados. Se `disclaimer` vier vazio, o app usa o aviso padrão.

## Erros

Qualquer status ≠ 2xx vira "erro do servidor", exceto quando o corpo traz um código conhecido:

```json
{ "error": "multiple_vehicles", "message": "..." }   // ou "no_vehicle"
```

Quando há `message` e status HTTP, o app mostra a mensagem (o servidor deve escrevê-la em pt-BR).
Códigos usados pelo backend de referência (`backend/`): `missing_image` 400, `unauthorized` 401,
`image_too_large` 413, `unsupported_image` 415, `refused` 422, `upstream_error`/`bad_model_output` 502,
`not_configured`/`busy` 503, `upstream_timeout` 504.

Cabeçalho opcional `X-CarDex-Client`: se o servidor exigir, o app envia o valor de
`cardex.recognitionClientToken`.

Timeouts do cliente: conexão 10 s, leitura 60 s, chamada total 70 s.

## Obrigações do servidor (privacidade/LGPD)

- Não armazenar a imagem além do necessário para responder (idealmente, não armazenar).
- Não tentar ler placas, identificar pessoas ou proprietários.
- Não devolver informação sobre trava, alarme, rastreador ou vulnerabilidades do veículo.
- Valores: só estimativas rotuladas. **Não fazer scraping da Tabela FIPE** ou de outros sites; uma fonte
  licenciada pode ser plugada no futuro via a interface `VehicleValuation`.
- HTTPS obrigatório (o app bloqueia tráfego em texto puro).
