// Fluxo completo com um armazenamento em memória: upload do tablet, página, cadastro, download e admin.
const assert = require("assert");
const { Readable } = require("stream");
const L = require("../api/_lib");

const mem = new Map();
L.store.impl = {
  async put(path, data, opts) {
    if (mem.has(path) && !opts.allowOverwrite) throw new Error("existe");
    mem.set(path, { data: Buffer.from(data), contentType: opts.contentType, ttl: opts.ttlDays });
    return { pathname: path };
  },
  async get(path) {
    const f = mem.get(path);
    return f ? { stream: Readable.from([f.data]), blob: { contentType: f.contentType } } : null;
  },
  async list({ prefix }) {
    return { blobs: [...mem.keys()].filter((k) => k.startsWith(prefix)).map((pathname) => ({ pathname })), hasMore: false };
  },
};
Object.assign(process.env, { CABINE_CHAVE: "chave-teste", CABINE_SEGREDO: "segredo-teste", CABINE_ADMIN_SENHA: "senha-teste", CABINE_URL: "https://cabinedophill.phillcassiano.com" });

function chamar(mod, { method = "GET", url = "/", headers = {}, body } = {}) {
  const req = Readable.from(body == null ? [] : [Buffer.isBuffer(body) ? body : Buffer.from(typeof body === "string" ? body : JSON.stringify(body))]);
  Object.assign(req, { method, url, headers: Object.assign({ host: "x" }, headers) });
  return new Promise((resolve) => {
    const res = { headers: {}, statusCode: 200, setHeader(k, v) { this.headers[k.toLowerCase()] = v; }, end(d) { resolve({ status: this.statusCode, headers: this.headers, body: d }); } };
    Promise.resolve(require("../api/" + mod)(req, res)).catch((e) => resolve({ status: 500, body: String(e) }));
  });
}
const J = (r) => JSON.parse(r.body);

(async () => {
  const previa = Buffer.concat([Buffer.from([0xff, 0xd8]), Buffer.alloc(100, 1)]);
  const final = Buffer.concat([Buffer.from([0xff, 0xd8]), Buffer.alloc(5000, 2)]);
  const up = { "x-previa-tamanho": String(previa.length), "x-tipo": "image/jpeg" };

  let r = await chamar("upload", { method: "POST", url: "/api/upload", headers: Object.assign({ "x-cabine-chave": "errada" }, up), body: Buffer.concat([previa, final]) });
  assert.strictEqual(r.status, 401);
  r = await chamar("upload", { method: "POST", url: "/api/upload", headers: Object.assign({ "x-cabine-chave": "chave-teste" }, up), body: Buffer.concat([previa, Buffer.from("texto")]) });
  assert.strictEqual(r.status, 400, "rejeita o que não é imagem");

  r = await chamar("upload", { method: "POST", url: "/api/upload?evento=Casamento%20R%26M&instagram=%40phill.teste&estudio=Phill", headers: Object.assign({ "x-cabine-chave": "chave-teste" }, up), body: Buffer.concat([previa, final]) });
  assert.strictEqual(r.status, 200, r.body);
  const { id, url } = J(r);
  assert.ok(L.idValido(id));
  assert.strictEqual(url, "https://cabinedophill.phillcassiano.com/f/" + id);
  assert.strictEqual(mem.get(`f/${id}/final.jpg`).ttl, 30, "foto some em 30 dias");

  r = await chamar("foto", { url: "/api/foto?id=" + id });
  assert.deepStrictEqual([J(r).instagram, J(r).evento, J(r).gif], ["phill.teste", "Casamento R&M", false]);
  r = await chamar("img", { url: "/api/img?id=" + id });
  assert.ok(Buffer.from(r.body).equals(previa));
  r = await chamar("foto", { url: "/api/foto?id=AAAAAAAAAAAA" });
  assert.strictEqual(r.status, 404);

  // Sem cadastro, nada de arquivo final.
  r = await chamar("baixar", { url: `/api/baixar?id=${id}&t=chute` });
  assert.strictEqual(r.status, 403);

  r = await chamar("liberar", { method: "POST", url: "/api/liberar", body: { id, nome: "Ana", whatsapp: "61 9999", aceite: true } });
  assert.strictEqual(r.status, 400);
  r = await chamar("liberar", { method: "POST", url: "/api/liberar", body: { id, nome: "Ana Souza", whatsapp: "(61) 99999-8888", aceite: false } });
  assert.strictEqual(r.status, 400, "precisa do aceite");
  r = await chamar("liberar", { method: "POST", url: "/api/liberar", body: { id, nome: "Ana <b>Souza</b>", whatsapp: "(61) 99999-8888", instagram: "@ana.s", aceite: true, seguiu: true } });
  assert.strictEqual(r.status, 200, r.body);
  const lib = J(r);
  r = await chamar("baixar", { url: lib.baixar });
  assert.strictEqual(r.status, 200);
  assert.ok(Buffer.from(r.body).equals(final));
  assert.match(r.headers["content-disposition"], /attachment; filename="cabine-.*\.jpg"/);

  // GIF
  const gif = Buffer.concat([Buffer.from("GIF89a"), Buffer.alloc(300, 3)]);
  r = await chamar("upload", { method: "POST", url: "/api/upload", headers: { "x-cabine-chave": "chave-teste", "x-previa-tamanho": String(previa.length), "x-tipo": "image/gif" }, body: Buffer.concat([previa, gif]) });
  assert.strictEqual(r.status, 200);
  assert.ok(mem.has(`f/${J(r).id}/final.gif`));

  r = await chamar("leads", { headers: { "x-senha": "nao" } });
  assert.strictEqual(r.status, 401);
  r = await chamar("leads", { headers: { "x-senha": "senha-teste" } });
  const leads = J(r).leads;
  assert.strictEqual(leads.length, 1);
  assert.deepStrictEqual([leads[0].nome, leads[0].whatsapp, leads[0].instagram, leads[0].seguiu, leads[0].evento], ["Ana bSouza/b", "5561999998888", "ana.s", true, "Casamento R&M"]);
  console.log("ok: fluxo da cabine online");
})().catch((e) => {
  console.error(e);
  process.exit(1);
});
