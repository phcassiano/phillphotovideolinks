// Peças comuns da Cabine online: armazenamento (Vercel Blob privado), ids, chaves e respostas.
const crypto = require("crypto");

/** Foto nunca aberta some sozinha em 30 dias; depois de aberta, some em 24 h. */
const DIAS_FOTO = 30;
const PRAZO_ABERTA_MS = 24 * 60 * 60 * 1000;
const MAX_BYTES = 4 * 1024 * 1024;

// Trocável nos testes por um armazenamento em memória.
const store = {
  impl: null,
  sdk() {
    return this.impl || require("@vercel/blob");
  },
};

async function put(path, data, contentType, ttlDays) {
  const opts = { access: "private", addRandomSuffix: false, allowOverwrite: false, contentType };
  if (ttlDays) opts.ttlDays = ttlDays;
  return store.sdk().put(path, data, opts);
}

/** Lê um arquivo privado inteiro; null se não existir. */
async function read(path) {
  const r = await store.sdk().get(path, { access: "private" }).catch((e) => {
    if (e && /not.?found/i.test(e.name + e.message)) return null;
    throw e;
  });
  if (!r) return null;
  const chunks = [];
  for await (const c of r.stream) chunks.push(Buffer.from(c));
  return { data: Buffer.concat(chunks), type: (r.blob && r.blob.contentType) || r.headers?.get?.("content-type") || "application/octet-stream" };
}

async function list(prefix) {
  const out = [];
  let cursor;
  do {
    const r = await store.sdk().list({ prefix, cursor, limit: 1000 });
    out.push(...r.blobs);
    cursor = r.hasMore ? r.cursor : undefined;
  } while (cursor);
  return out;
}

function novoId() {
  // 12 caracteres base62: impossível de adivinhar e curto o bastante para o QR.
  const abc = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
  const b = crypto.randomBytes(12);
  return Array.from(b, (x) => abc[x % abc.length]).join("");
}

const idValido = (id) => typeof id === "string" && /^[A-Za-z0-9]{12}$/.test(id);

function iguais(a, b) {
  const x = Buffer.from(String(a || ""));
  const y = Buffer.from(String(b || ""));
  return x.length === y.length && x.length > 0 && crypto.timingSafeEqual(x, y);
}

/** Apaga todos os arquivos de uma foto. */
async function apagar(id) {
  const blobs = await list(`f/${id}/`);
  if (blobs.length) await store.sdk().del(blobs.map((b) => b.url || b.pathname));
}

/**
 * Dados da foto se ela ainda vale; null se não existe ou se já passou 24 h da primeira abertura
 * (aí apaga na hora). [abrir]: marca agora como a primeira abertura, se ainda não foi aberta.
 */
async function vigente(id, abrir = false, agora = Date.now()) {
  const m = await read(`f/${id}/meta.json`);
  if (!m) return null;
  const meta = JSON.parse(m.data.toString("utf8"));
  let aberto = await read(`f/${id}/aberto.json`);
  if (!aberto && abrir) {
    await put(`f/${id}/aberto.json`, JSON.stringify({ quando: new Date(agora).toISOString() }), "application/json", DIAS_FOTO).catch(() => null);
    aberto = await read(`f/${id}/aberto.json`);
  }
  if (aberto) {
    meta.aberto = JSON.parse(aberto.data.toString("utf8")).quando;
    meta.expira = new Date(Date.parse(meta.aberto) + PRAZO_ABERTA_MS).toISOString();
    if (agora >= Date.parse(meta.expira)) {
      await apagar(id).catch((e) => console.error("apagar", id, e));
      return null;
    }
  }
  return meta;
}

/** Varre o armazenamento e apaga as fotos abertas há mais de 24 h. Devolve quantas apagou. */
async function varrer(agora = Date.now()) {
  const blobs = await list("f/");
  const vencidas = new Set();
  for (const b of blobs) {
    if (!b.pathname.endsWith("/aberto.json")) continue;
    const quando = b.uploadedAt ? new Date(b.uploadedAt).getTime() : NaN;
    if (agora - quando >= PRAZO_ABERTA_MS) vencidas.add(b.pathname.split("/")[1]);
  }
  const alvo = blobs.filter((b) => vencidas.has(b.pathname.split("/")[1]));
  if (alvo.length) await store.sdk().del(alvo.map((b) => b.url || b.pathname));
  return vencidas.size;
}

function json(res, status, body) {
  res.statusCode = status;
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.setHeader("Cache-Control", "no-store");
  res.end(JSON.stringify(body));
}

async function corpo(req, limite = MAX_BYTES + 512 * 1024) {
  const chunks = [];
  let total = 0;
  for await (const c of req) {
    total += c.length;
    if (total > limite) throw Object.assign(new Error("grande demais"), { status: 413 });
    chunks.push(c);
  }
  return Buffer.concat(chunks);
}

async function corpoJson(req) {
  if (req.body && typeof req.body === "object" && !Buffer.isBuffer(req.body)) return req.body;
  const raw = await corpo(req, 64 * 1024);
  try {
    return JSON.parse(raw.toString("utf8") || "{}");
  } catch (e) {
    return {};
  }
}

function query(req) {
  return new URL(req.url, "http://x").searchParams;
}

const limpa = (s, n) => String(s || "").replace(/[\u0000-\u001f<>]/g, "").trim().slice(0, n);
const arroba = (s) => limpa(s, 40).replace(/^@+/, "").replace(/[^A-Za-z0-9._]/g, "");

module.exports = { DIAS_FOTO, PRAZO_ABERTA_MS, MAX_BYTES, store, put, read, list, novoId, idValido, iguais, apagar, vigente, varrer, json, corpo, corpoJson, query, limpa, arroba };
