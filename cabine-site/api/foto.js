// Dados da página da foto. A primeira abertura começa a contar as 24 h até a foto ser apagada.
const L = require("./_lib");

module.exports = async (req, res) => {
  const id = L.query(req).get("id");
  if (!L.idValido(id)) return L.json(res, 404, { erro: "foto não encontrada" });
  const meta = await L.vigente(id, true);
  if (!meta) return L.json(res, 404, { erro: "Essa foto não está mais aqui: ela fica no ar por 24 horas depois de aberta." });
  return L.json(res, 200, { id, evento: meta.evento, instagram: meta.instagram || process.env.CABINE_INSTAGRAM || "", estudio: meta.estudio, gif: meta.tipo === "image/gif", arquivo: meta.arquivo, expira: meta.expira });
};
