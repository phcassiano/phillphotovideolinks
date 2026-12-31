// O tablet da cabine manda a peça pronta: corpo = prévia (JPEG pequeno) + arquivo final (JPEG ou GIF).
// Cabeçalhos: X-Cabine-Chave, X-Previa-Tamanho (bytes da prévia), X-Tipo (image/jpeg | image/gif).
// Responde { id, url } com o endereço que vai no QR Code.
const L = require("./_lib");

module.exports = async (req, res) => {
  if (req.method !== "POST") return L.json(res, 405, { erro: "use POST" });
  if (!process.env.CABINE_CHAVE || !L.iguais(req.headers["x-cabine-chave"], process.env.CABINE_CHAVE)) return L.json(res, 401, { erro: "chave da cabine errada" });
  let body;
  try {
    body = await L.corpo(req);
  } catch (e) {
    return L.json(res, e.status || 400, { erro: e.message });
  }
  const pn = parseInt(req.headers["x-previa-tamanho"], 10);
  const tipo = req.headers["x-tipo"] === "image/gif" ? "image/gif" : "image/jpeg";
  if (!(pn > 0) || pn >= body.length) return L.json(res, 400, { erro: "prévia ausente" });
  const previa = body.subarray(0, pn);
  const final = body.subarray(pn);
  const magic = (b, s) => b.subarray(0, s.length).equals(Buffer.from(s));
  if (!magic(previa, [0xff, 0xd8]) || !(tipo === "image/gif" ? magic(final, "GIF8") : magic(final, [0xff, 0xd8]))) return L.json(res, 400, { erro: "não é imagem" });
  const q = L.query(req);
  const id = L.novoId();
  const ext = tipo === "image/gif" ? "gif" : "jpg";
  const meta = {
    id,
    criado: new Date().toISOString(),
    evento: L.limpa(q.get("evento"), 80),
    instagram: L.arroba(q.get("instagram")),
    estudio: L.limpa(q.get("estudio"), 80),
    tipo,
    arquivo: `cabine-${id}.${ext}`,
  };
  try {
    await L.put(`f/${id}/previa.jpg`, previa, "image/jpeg", L.DIAS_FOTO);
    await L.put(`f/${id}/final.${ext}`, final, tipo, L.DIAS_FOTO);
    await L.put(`f/${id}/meta.json`, JSON.stringify(meta), "application/json", L.DIAS_FOTO);
  } catch (e) {
    console.error("upload", e);
    return L.json(res, 502, { erro: "não consegui guardar a foto" });
  }
  // Aproveita o envio (que acontece toda hora no evento) para apagar as fotos vencidas.
  try {
    require("@vercel/functions").waitUntil(L.varrer().catch((e) => console.error("varrer", e)));
  } catch (e) {}
  const base = process.env.CABINE_URL || `https://${req.headers.host}`;
  return L.json(res, 200, { id, url: `${base}/f/${id}` });
};
