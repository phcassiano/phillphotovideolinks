// Prévia da foto (JPEG leve) para a página abrir rápido.
const L = require("./_lib");

module.exports = async (req, res) => {
  const id = L.query(req).get("id");
  if (!L.idValido(id) || !(await L.vigente(id))) return L.json(res, 404, { erro: "foto não encontrada" });
  const f = await L.read(`f/${id}/previa.jpg`);
  if (!f) return L.json(res, 404, { erro: "foto não encontrada" });
  res.statusCode = 200;
  res.setHeader("Content-Type", "image/jpeg");
  res.setHeader("Cache-Control", "private, no-store");
  res.end(f.data);
};
