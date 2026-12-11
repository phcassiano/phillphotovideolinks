// Nós Dois: pagamento Premium por Pix com ativação imediata, independente de gateway.
//
// O app nunca escolhe o gateway sozinho. Ele fica desligado até NOS_DOIS_PAY_PROVIDER apontar para um
// adaptador desta lista. Hoje só existe o "fake", para testes locais e prévias (nunca liga em produção).
// Para ligar um gateway real (Mercado Pago, Asaas, Efí, Woovi...), escreva um adaptador com a mesma forma:
//
//   name                         nome curto, usado nos registros
//   createPix({cents, ref, description, expiresInSec})
//                                cria a cobrança Pix e devolve {providerId, copyPaste, qrImage, expiresAt}
//                                (qrImage = PNG em base64, opcional; ref = nosso id, vai como referência externa)
//   getStatus(providerId)        consulta o gateway e devolve "pending" | "paid" | "expired" | "refunded"
//   verifyWebhook(req, rawBody)  confere a assinatura do aviso do gateway e devolve {eventId, providerId} ou null
//
// O servidor nunca confia só no conteúdo do webhook: depois de validar a assinatura, consulta getStatus.
const crypto = require("crypto");

// Preço único do app (centavos). A landing e o app mostram estes valores.
const PRICES = {
  m: { cents: 990, months: 1, label: "Mensal" },
  y: { cents: 6990, months: 12, label: "Anual" },
};
const brl = (cents) => "R$ " + (cents / 100).toFixed(2).replace(".", ",");

const hmac = (secret, body) => crypto.createHmac("sha256", secret).update(body).digest("hex");
const safeEq = (a, b) => { const x = Buffer.from(String(a || "")), y = Buffer.from(String(b || "")); return x.length === y.length && crypto.timingSafeEqual(x, y); };

// Adaptador de teste: a "cobrança" é paga por um aviso assinado com NOS_DOIS_PAY_WEBHOOK_SECRET.
const fakeState = new Map();
const fake = {
  name: "fake",
  async createPix({ cents, ref, expiresInSec }) {
    const providerId = "fake_" + ref;
    fakeState.set(providerId, "pending");
    return { providerId, copyPaste: `00020126TESTE-NOS-DOIS-${ref}-${cents}`, qrImage: null, expiresAt: Date.now() + expiresInSec * 1000 };
  },
  async getStatus(providerId) { return fakeState.get(providerId) || "pending"; },
  verifyWebhook(req, rawBody) {
    const secret = process.env.NOS_DOIS_PAY_WEBHOOK_SECRET || "";
    if (secret.length < 16) return null;
    if (!safeEq(req.headers["x-fake-signature"], hmac(secret, rawBody))) return null;
    let b; try { b = JSON.parse(rawBody); } catch { return null; }
    if (!b || !b.eventId || !b.providerId) return null;
    if (b.status) fakeState.set(b.providerId, b.status); // simula o gateway mudando de estado
    return { eventId: String(b.eventId), providerId: String(b.providerId) };
  },
};

const ADAPTERS = { fake };
function provider() {
  const name = String(process.env.NOS_DOIS_PAY_PROVIDER || "").trim().toLowerCase();
  if (!name) return null;
  if (name === "fake" && process.env.VERCEL_ENV === "production") return null;
  return ADAPTERS[name] || null;
}

module.exports = { PRICES, brl, provider, hmac, ADAPTERS };
