// Fluxo com armazenamento em memória: upload do tablet, página, download direto e as 24 h.
const assert = require("assert");
const { Readable } = require("stream");
const L = require("../api/_lib");

let relogio = Date.now();
Date.now = () => relogio;
const mem = new Map();
L.store.impl = {
  async put(path, data, opts) {
    if (mem.has(path) && !opts.allowOverwrite) throw new Error("existe");
    mem.set(path, { data: Buffer.from(data), contentType: opts.contentType, ttl: opts.ttlDays, uploadedAt: new Date(relogio) });
    return { pathname: path };
  },
  async get(path) {
    const f = mem.get(path);
    return f ? { stream: Readable.from([f.data]), blob: { contentType: f.contentType } } : null;
  },
  async list({ prefix }) {
    return { blobs: [...mem.entries()].filter(([k]) => k.startsWith(prefix)).map(([pathname, f]) => ({ pathname, uploadedAt: f.uploadedAt })), hasMore: false };
  },
  async del(paths) {
    for (const p of [].concat(paths)) mem.delete(p);
  },
};
Object.assign(process.env, { CABINE_CHAVE: "chave-teste", CRON_SECRET: "cron-teste", CABINE_URL: "https://cabinedophill.phillcassiano.com" });

function chamar(mod, { method = "GET", url = "/", headers = {}, body } = {}) {
  const req = Readable.from(body == null ? [] : [body]);
  Object.assign(req, { method, url, headers: Object.assign({ host: "x" }, headers) });
  return new Promise((resolve) => {
    const res = { headers: {}, statusCode: 200, setHeader(k, v) { this.headers[k.toLowerCase()] = v; }, end(d) { resolve({ status: this.statusCode, headers: this.headers, body: d }); } };
    Promise.resolve(require("../api/" + mod)(req, res)).catch((e) => resolve({ status: 500, body: String(e) }));
  });
}
const J = (r) => JSON.parse(r.body);
const previa = Buffer.concat([Buffer.from([0xff, 0xd8]), Buffer.alloc(100, 1)]);
const final = Buffer.concat([Buffer.from([0xff, 0xd8]), Buffer.alloc(5000, 2)]);
const enviar = (extra = {}) => chamar("upload", { method: "POST", url: "/api/upload?evento=Casamento%20R%26M&instagram=%40phill.teste&estudio=Phill", headers: Object.assign({ "x-cabine-chave": "chave-teste", "x-previa-tamanho": String(previa.length), "x-tipo": "image/jpeg" }, extra), body: Buffer.concat([previa, final]) });
const H = 3600 * 1000;

(async () => {
  let r = await enviar({ "x-cabine-chave": "errada" });
  assert.strictEqual(r.status, 401);

  r = await enviar();
  assert.strictEqual(r.status, 200, r.body);
  const { id, url } = J(r);
  assert.strictEqual(url, "https://cabinedophill.phillcassiano.com/f/" + id);
  assert.strictEqual(mem.get(`f/${id}/final.jpg`).ttl, 30, "nunca aberta: some em 30 dias");

  // Antes de abrir a página não conta prazo.
  r = await chamar("baixar", { url: `/api/baixar?id=${id}` });
  assert.strictEqual(r.status, 200, "baixa direto, sem cadastro");
  assert.ok(Buffer.from(r.body).equals(final));
  assert.match(r.headers["content-disposition"], /attachment; filename="cabine-.*\.jpg"/);
  assert.ok(!mem.has(`f/${id}/aberto.json`));

  // Abre a página: começa a contar 24 h.
  r = await chamar("foto", { url: "/api/foto?id=" + id });
  assert.deepStrictEqual([J(r).instagram, J(r).evento, J(r).gif], ["phill.teste", "Casamento R&M", false]);
  assert.strictEqual(Date.parse(J(r).expira) - relogio, 24 * H);
  r = await chamar("img", { url: "/api/img?id=" + id });
  assert.ok(Buffer.from(r.body).equals(previa));

  // Reabrir não reinicia o prazo.
  relogio += 5 * H;
  r = await chamar("foto", { url: "/api/foto?id=" + id });
  assert.strictEqual(Date.parse(J(r).expira) - (relogio - 5 * H), 24 * H);

  // Outra foto, nunca aberta, para a faxina não levar.
  const outra = J(await enviar()).id;

  // 24 h depois da primeira abertura: some e os arquivos são apagados.
  relogio += 19 * H;
  r = await chamar("baixar", { url: `/api/baixar?id=${id}` });
  assert.strictEqual(r.status, 404);
  assert.ok(![...mem.keys()].some((k) => k.startsWith(`f/${id}/`)), "apagou tudo da foto");
  r = await chamar("foto", { url: "/api/foto?id=" + id });
  assert.strictEqual(r.status, 404);

  // Faxina: a aberta há 24 h vai embora, a nunca aberta fica.
  const terceira = J(await enviar()).id;
  await chamar("foto", { url: "/api/foto?id=" + terceira });
  relogio += 25 * H;
  r = await chamar("limpar", { headers: { authorization: "Bearer errado" } });
  assert.strictEqual(r.status, 401);
  r = await chamar("limpar", { headers: { authorization: "Bearer cron-teste" } });
  assert.strictEqual(J(r).apagadas, 1);
  assert.ok(![...mem.keys()].some((k) => k.startsWith(`f/${terceira}/`)));
  assert.ok(mem.has(`f/${outra}/final.jpg`));

  // GIF
  const gif = Buffer.concat([Buffer.from("GIF89a"), Buffer.alloc(300, 3)]);
  r = await chamar("upload", { method: "POST", url: "/api/upload", headers: { "x-cabine-chave": "chave-teste", "x-previa-tamanho": String(previa.length), "x-tipo": "image/gif" }, body: Buffer.concat([previa, gif]) });
  assert.strictEqual(r.status, 200);
  assert.ok(mem.has(`f/${J(r).id}/final.gif`));
  console.log("ok: fluxo da cabine online");
})().catch((e) => {
  console.error(e);
  process.exit(1);
});
