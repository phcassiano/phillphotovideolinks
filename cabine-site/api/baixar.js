// Arquivo final em alta, só com a ficha que o cadastro devolve.
const L = require("./_lib");

module.exports = async (req, res) => {
  const q = L.query(req);
  const id = q.get("id");
  if (!L.idValido(id) || !process.env.CABINE_SEGREDO || !L.iguais(q.get("t"), L.ficha(id))) return L.json(res, 403, { erro: "Faça o cadastro na página da foto para baixar." });
  const m = await L.read(`f/${id}/meta.json`);
  if (!m) return L.json(res, 404, { erro: "Essa foto não existe mais." });
  const meta = JSON.parse(m.data.toString("utf8"));
  const f = await L.read(`f/${id}/final.${meta.tipo === "image/gif" ? "gif" : "jpg"}`);
  if (!f) return L.json(res, 404, { erro: "Essa foto não existe mais." });
  res.statusCode = 200;
  res.setHeader("Content-Type", meta.tipo);
  res.setHeader("Cache-Control", "private, max-age=3600");
  res.setHeader("Content-Disposition", `${q.get("ver") ? "inline" : "attachment"}; filename="${meta.arquivo}"`);
  res.end(f.data);
};
