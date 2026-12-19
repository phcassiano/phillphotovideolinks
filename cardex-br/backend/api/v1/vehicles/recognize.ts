import Anthropic from "@anthropic-ai/sdk";
import { claudeAnalyzer, handleRecognize, type Analyzer } from "../../../lib/recognize.js";

// Credencial lida do ambiente do Vercel (ANTHROPIC_API_KEY). Nunca no app nem no repositório.
let analyzer: Analyzer | undefined;

export async function POST(request: Request): Promise<Response> {
  if (!process.env.ANTHROPIC_API_KEY) {
    return Response.json(
      { error: "not_configured", message: "Servidor sem credencial configurada." },
      { status: 503, headers: { "cache-control": "no-store" } },
    );
  }
  analyzer ??= claudeAnalyzer(new Anthropic({ timeout: 50_000, maxRetries: 0 }));
  return handleRecognize(request, { analyzer, clientToken: process.env.CARDEX_APP_TOKEN || undefined });
}
