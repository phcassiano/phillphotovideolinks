// Lista de cadastros para o /admin (exige a senha no cabeçalho X-Senha).
const L = require("./_lib");

module.exports = async (req, res) => {
  if (!process.env.CABINE_ADMIN_SENHA || !L.iguais(req.headers["x-senha"], process.env.CABINE_ADMIN_SENHA)) return L.json(res, 401, { erro: "senha errada" });
  const blobs = await L.list("leads/");
  const leads = [];
  // Em lotes, para não abrir centenas de conexões de uma vez.
  for (let i = 0; i < blobs.length; i += 20) {
    const lote = await Promise.all(blobs.slice(i, i + 20).map((b) => L.read(b.pathname).catch(() => null)));
    for (const f of lote) if (f) try { leads.push(JSON.parse(f.data.toString("utf8"))); } catch (e) {}
  }
  leads.sort((a, b) => (a.quando < b.quando ? 1 : -1));
  return L.json(res, 200, { total: leads.length, leads });
};
