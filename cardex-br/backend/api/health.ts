export function GET(): Response {
  return Response.json({
    ok: true,
    service: "cardex-br-recognition",
    anthropic_key_configured: Boolean(process.env.ANTHROPIC_API_KEY),
    client_token_required: Boolean(process.env.CARDEX_APP_TOKEN),
  });
}
