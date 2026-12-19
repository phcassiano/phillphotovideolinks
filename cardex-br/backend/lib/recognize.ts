import Anthropic from "@anthropic-ai/sdk";
import { betaZodOutputFormat } from "@anthropic-ai/sdk/helpers/beta/zod";
import { SYSTEM_PROMPT, USER_INSTRUCTION } from "./prompt.js";
import { toContract, VehicleAnalysisSchema, type RecognizeResponse, type VehicleAnalysis } from "./schema.js";

export const MODEL = "claude-opus-5-5";
const MAX_IMAGE_BYTES = 4 * 1024 * 1024;
const JPEG_MAGIC = [0xff, 0xd8, 0xff];

export class AnalysisError extends Error {
  constructor(public status: number, public code: string, message: string) {
    super(message);
  }
}

/** Abstração do modelo, para testar o handler sem chamar a API. */
export type Analyzer = (jpegBase64: string) => Promise<VehicleAnalysis>;

export function claudeAnalyzer(client: Anthropic): Analyzer {
  return async (jpegBase64) => {
    const response = await client.beta.messages.parse({
      model: MODEL,
      max_tokens: 16000,
      // Fallback automático no servidor caso o modelo recuse por engano.
      betas: ["server-side-fallback-2026-07-01"],
      fallbacks: "default",
      // Identificar um carro é uma tarefa curta: esforço médio equilibra precisão e espera.
      output_config: { effort: "medium", format: betaZodOutputFormat(VehicleAnalysisSchema) },
      system: [{ type: "text", text: SYSTEM_PROMPT, cache_control: { type: "ephemeral" } }],
      messages: [
        {
          role: "user",
          content: [
            { type: "image", source: { type: "base64", media_type: "image/jpeg", data: jpegBase64 } },
            { type: "text", text: USER_INSTRUCTION },
          ],
        },
      ],
    });
    if (response.stop_reason === "refusal") {
      throw new AnalysisError(422, "refused", "A análise desta imagem foi recusada.");
    }
    if (!response.parsed_output) {
      throw new AnalysisError(502, "bad_model_output", "Resposta do modelo fora do formato esperado.");
    }
    return response.parsed_output;
  };
}

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });

export interface HandlerConfig {
  analyzer: Analyzer;
  /** Se definido, o app precisa mandar o mesmo valor no cabeçalho X-CarDex-Client. */
  clientToken?: string;
}

/**
 * POST /v1/vehicles/recognize (multipart): image, locale, country, client_scan_id.
 * A imagem fica só em memória durante a requisição: nada é gravado nem registrado.
 */
export async function handleRecognize(request: Request, cfg: HandlerConfig): Promise<Response> {
  if (request.method !== "POST") return json(405, { error: "method_not_allowed" });
  if (cfg.clientToken && request.headers.get("x-cardex-client") !== cfg.clientToken) {
    return json(401, { error: "unauthorized", message: "Cliente não autorizado." });
  }
  const length = Number(request.headers.get("content-length") ?? "0");
  if (length > MAX_IMAGE_BYTES + 64 * 1024) return json(413, { error: "image_too_large" });

  let form: FormData;
  try {
    form = await request.formData();
  } catch {
    return json(400, { error: "invalid_multipart", message: "Envie multipart/form-data." });
  }
  const image = form.get("image");
  if (!(image instanceof Blob) || image.size === 0) {
    return json(400, { error: "missing_image", message: "Campo 'image' ausente." });
  }
  if (image.size > MAX_IMAGE_BYTES) return json(413, { error: "image_too_large" });
  const bytes = new Uint8Array(await image.arrayBuffer());
  if (!JPEG_MAGIC.every((b, i) => bytes[i] === b)) {
    return json(415, { error: "unsupported_image", message: "A imagem deve ser JPEG." });
  }
  const rawId = String(form.get("client_scan_id") ?? "");
  const scanId = /^[0-9a-fA-F-]{8,64}$/.test(rawId) ? rawId : crypto.randomUUID();

  const started = Date.now();
  try {
    const analysis = await cfg.analyzer(Buffer.from(bytes).toString("base64"));
    const body: RecognizeResponse = toContract(analysis, scanId);
    // Log mínimo: sem imagem e sem conteúdo identificável.
    console.log(JSON.stringify({ event: "recognized", ms: Date.now() - started, vehicle: body.is_vehicle }));
    return json(200, body);
  } catch (e) {
    if (e instanceof AnalysisError) return json(e.status, { error: e.code, message: e.message });
    if (e instanceof Anthropic.RateLimitError) return json(503, { error: "busy", message: "Muitas requisições. Tente de novo." });
    if (e instanceof Anthropic.AuthenticationError) {
      console.error("ANTHROPIC_API_KEY inválida ou ausente");
      return json(503, { error: "not_configured", message: "Servidor sem credencial configurada." });
    }
    if (e instanceof Anthropic.APIConnectionTimeoutError) return json(504, { error: "upstream_timeout" });
    if (e instanceof Anthropic.APIError) {
      console.error(JSON.stringify({ event: "anthropic_error", status: e.status }));
      return json(502, { error: "upstream_error" });
    }
    console.error(JSON.stringify({ event: "unexpected_error", name: (e as Error)?.name }));
    return json(500, { error: "internal_error" });
  }
}
