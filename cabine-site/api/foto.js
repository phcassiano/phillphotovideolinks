// Dados da página da foto (sem o arquivo final): evento, Instagram a seguir e tipo.
const L = require("./_lib");

module.exports = async (req, res) => {
  const id = L.query(req).get("id");
  if (!L.idValido(id)) return L.json(res, 404, { erro: "foto não encontrada" });
  const m = await L.read(`f/${id}/meta.json`);
  if (!m) return L.json(res, 404, { erro: "Essa foto não existe mais (as fotos ficam 30 dias no ar)." });
  const meta = JSON.parse(m.data.toString("utf8"));
  return L.json(res, 200, { id, evento: meta.evento, instagram: meta.instagram || process.env.CABINE_INSTAGRAM || "", estudio: meta.estudio, gif: meta.tipo === "image/gif", criado: meta.criado });
};
