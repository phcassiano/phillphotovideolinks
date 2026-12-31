// Arquivo final em alta (JPEG ou GIF). ?ver=1 abre na página; sem ele, baixa.
const L = require("./_lib");

module.exports = async (req, res) => {
  const q = L.query(req);
  const id = q.get("id");
  const meta = L.idValido(id) ? await L.vigente(id) : null;
  if (!meta) return L.json(res, 404, { erro: "Essa foto não está mais aqui." });
  const f = await L.read(`f/${id}/final.${meta.tipo === "image/gif" ? "gif" : "jpg"}`);
  if (!f) return L.json(res, 404, { erro: "Essa foto não está mais aqui." });
  res.statusCode = 200;
  res.setHeader("Content-Type", meta.tipo);
  res.setHeader("Cache-Control", "private, no-store");
  res.setHeader("Content-Disposition", `${q.get("ver") ? "inline" : "attachment"}; filename="${meta.arquivo}"`);
  res.end(f.data);
};
