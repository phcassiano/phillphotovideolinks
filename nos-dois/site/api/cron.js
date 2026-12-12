// Envia os avisos agendados (recado com hora marcada) que já venceram.
// Chamado pelo Vercel Cron ou por qualquer agendador que mande "Authorization: Bearer <CRON_SECRET>".
const crypto = require("crypto");
const space = require("./space.js");

function sameText(a, b) {
  const x = Buffer.from(String(a || "")), y = Buffer.from(String(b || ""));
  return x.length === y.length && crypto.timingSafeEqual(x, y);
}

module.exports = async (req, res) => {
  res.setHeader("cache-control", "no-store");
  const secret = process.env.CRON_SECRET || "";
  if (secret.length < 16 || !sameText((req.headers || {}).authorization, "Bearer " + secret)) return res.status(401).json({ error: "Não autorizado." });
  const st = space.storage();
  if (!st) return res.status(503).json({ error: "Armazenamento não configurado." });
  try {
    const host = String((req.headers || {})["x-forwarded-host"] || (req.headers || {}).host || "nos-dois.app").split(",")[0].trim();
    const r = await space.runScheduled(st, `https://${host}`);
    if (r.due) console.warn(JSON.stringify({ level: "warn", event: "avisos_agendados", ...r }));
    return res.status(200).json(r);
  } catch (e) {
    console.error(JSON.stringify({ level: "error", event: "cron_falhou", msg: String((e && e.message) || e).slice(0, 120) }));
    return res.status(500).json({ error: "Falhou. Tenta de novo no próximo minuto." });
  }
};
