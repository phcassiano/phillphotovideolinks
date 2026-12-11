// Nós Dois: aviso do gateway de pagamento (webhook). POST /api/pagamento
// Lê o corpo cru (a assinatura do gateway é calculada sobre ele) e repassa para space.js.
const { payWebhook } = require("./space.js");
async function rawBody(req) {
  if (typeof req.rawBody === "string") return req.rawBody;
  const chunks = [];
  for await (const c of req) chunks.push(typeof c === "string" ? Buffer.from(c) : c);
  return Buffer.concat(chunks).toString("utf8");
}
module.exports = async (req, res) => {
  let raw = "";
  try { raw = await rawBody(req); } catch { return res.status(400).json({ error: "Corpo inválido." }); }
  if (raw.length > 100000) return res.status(413).json({ error: "Grande demais." });
  return payWebhook(req, res, raw);
};
// Sem o leitor automático de JSON do Vercel: precisamos do corpo exatamente como chegou.
module.exports.config = { api: { bodyParser: false } };
