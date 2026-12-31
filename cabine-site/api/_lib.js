// Peças comuns da Cabine online: armazenamento (Vercel Blob privado), ids, chaves e respostas.
const crypto = require("crypto");

/** Fotos somem sozinhas depois de 30 dias; os cadastros ficam. */
const DIAS_FOTO = 30;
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

/** Senha de download da foto (liberada depois do cadastro). */
function ficha(id) {
  return crypto.createHmac("sha256", process.env.CABINE_SEGREDO || "").update("baixar:" + id).digest("base64url").slice(0, 22);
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

module.exports = { DIAS_FOTO, MAX_BYTES, store, put, read, list, novoId, idValido, iguais, ficha, json, corpo, corpoJson, query, limpa, arroba };
