// Faxina diária (cron do Vercel): apaga as fotos abertas há mais de 24 h.
const L = require("./_lib");

module.exports = async (req, res) => {
  const segredo = process.env.CRON_SECRET;
  if (!segredo || req.headers.authorization !== `Bearer ${segredo}`) return L.json(res, 401, { erro: "não autorizado" });
  const apagadas = await L.varrer();
  return L.json(res, 200, { apagadas });
};
