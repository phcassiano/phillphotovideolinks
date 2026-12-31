// Cadastro do convidado (nome, WhatsApp, aceite) e "seguir no Instagram": guarda o lead e libera a foto.
const L = require("./_lib");

module.exports = async (req, res) => {
  if (req.method !== "POST") return L.json(res, 405, { erro: "use POST" });
  const b = await L.corpoJson(req);
  const id = b.id;
  if (!L.idValido(id)) return L.json(res, 404, { erro: "foto não encontrada" });
  const nome = L.limpa(b.nome, 80);
  let zap = String(b.whatsapp || "").replace(/\D/g, "");
  if (zap.length === 10 || zap.length === 11) zap = "55" + zap;
  if (nome.length < 2) return L.json(res, 400, { erro: "Escreva o seu nome." });
  if (!/^55\d{10,11}$/.test(zap)) return L.json(res, 400, { erro: "Confira o WhatsApp com DDD." });
  if (b.aceite !== true) return L.json(res, 400, { erro: "Marque o aceite para continuar." });
  const m = await L.read(`f/${id}/meta.json`);
  if (!m) return L.json(res, 404, { erro: "Essa foto não existe mais." });
  const meta = JSON.parse(m.data.toString("utf8"));
  const agora = new Date();
  const lead = {
    quando: agora.toISOString(),
    nome,
    whatsapp: zap,
    instagram: L.arroba(b.instagram),
    seguiu: b.seguiu === true,
    evento: meta.evento,
    foto: id,
    aceite: "Aceitou receber contato do fotógrafo pelo WhatsApp (LGPD).",
  };
  try {
    await L.put(`leads/${agora.toISOString().slice(0, 7)}/${agora.getTime()}-${id}-${L.novoId().slice(0, 4)}.json`, JSON.stringify(lead), "application/json");
  } catch (e) {
    console.error("lead", e);
    return L.json(res, 502, { erro: "Não deu para salvar agora. Tente de novo." });
  }
  return L.json(res, 200, { baixar: `/api/baixar?id=${id}&t=${L.ficha(id)}`, ver: `/api/baixar?id=${id}&t=${L.ficha(id)}&ver=1`, arquivo: meta.arquivo, gif: meta.tipo === "image/gif" });
};
