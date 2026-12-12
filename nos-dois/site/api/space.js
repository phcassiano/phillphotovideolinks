// Nós Dois: guarda o espaço de cada casal no Upstash Redis (integração do Vercel Marketplace).
// Uma única rota: POST /api/space com {op, ...}. O casal acessa com id + chave secreta (o link de convite).
const crypto = require("crypto");
const net = require("net");
const tls = require("tls");
const push = require("./_push.js");
const LEGAL = require("../legal.js");
const pay = require("./_pay.js");
if (process.env.VERCEL_ENV === "production" && !LEGAL.completo) {
  console.warn(JSON.stringify({ level: "warn", event: "legal_incompleto", faltando: LEGAL.faltando, onde: "nos-dois/site/legal.js" }));
}

const COLS = new Set(["meta","tasks","lists","items","dates","wishes","answers","kids","journal","names","logs","bills","fixed","about","polls","notes","plans","capsules","vault","cards","challenges","recipes","meals","contacts","feed"]);
const ID_RE = /^[a-f0-9]{8,32}$/;
const KEY_RE = /^[a-f0-9]{16,64}$/;
const DOC_RE = /^[A-Za-z0-9_.:-]{1,80}$/;
const MAX_DOC_BYTES = 300000;
const MAX_DOCS = 5000;
const CODE_ALPHA = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // sem 0/O, 1/I
const newCode = () => [...crypto.randomBytes(8)].map((x) => CODE_ALPHA[x % 32]).join("");

// Aceita Upstash (REST) ou qualquer Redis por URL (ex.: "Redis" oficial do Vercel, que cria kv_REDIS_URL).
function findEnv(re, exclude) {
  const k = Object.keys(process.env).find((k) => re.test(k) && !(exclude && exclude.test(k)) && process.env[k]);
  return k ? process.env[k] : null;
}
function storage() {
  const url = process.env.UPSTASH_REDIS_REST_URL || process.env.KV_REST_API_URL || findEnv(/REST_API_URL$/i) || findEnv(/REDIS_REST_URL$/i);
  const token = process.env.UPSTASH_REDIS_REST_TOKEN || process.env.KV_REST_API_TOKEN || findEnv(/REST_API_TOKEN$/i, /READ_ONLY/i) || findEnv(/REDIS_REST_TOKEN$/i, /READ_ONLY/i);
  if (url && token) return { rest: true, url: url.replace(/\/$/, ""), token };
  const tcp = process.env.REDIS_URL || findEnv(/REDIS_URL$/i) || process.env.KV_URL || findEnv(/^KV_URL$/i);
  if (tcp && /^rediss?:\/\//i.test(tcp)) return { rest: false, url: tcp };
  return null;
}

// Cliente RESP mínimo (sem dependências): uma conexão por requisição, comandos em pipeline.
function encode(args) {
  const parts = [Buffer.from(`*${args.length}\r\n`)];
  for (const a of args) { const b = Buffer.from(String(a)); parts.push(Buffer.from(`$${b.length}\r\n`), b, Buffer.from("\r\n")); }
  return Buffer.concat(parts);
}
function parseReply(buf, i) {
  if (i >= buf.length) return null;
  const e = buf.indexOf("\r\n", i);
  if (e < 0) return null;
  const t = String.fromCharCode(buf[i]), line = buf.toString("utf8", i + 1, e);
  if (t === "+") return [line, e + 2];
  if (t === "-") return [{ __err: line }, e + 2];
  if (t === ":") return [Number(line), e + 2];
  if (t === "_") return [null, e + 2];
  if (t === "$") { const n = Number(line); if (n < 0) return [null, e + 2]; if (buf.length < e + 2 + n + 2) return null; return [buf.toString("utf8", e + 2, e + 2 + n), e + 4 + n]; }
  if (t === "*" || t === "%") {
    let n = Number(line); if (n < 0) return [null, e + 2]; if (t === "%") n *= 2;
    const arr = []; let j = e + 2;
    for (let k = 0; k < n; k++) { const r = parseReply(buf, j); if (!r) return null; arr.push(r[0]); j = r[1]; }
    return [arr, j];
  }
  throw new Error("Resposta Redis inesperada: " + t);
}
function tcpPipeline(urlStr, cmds) {
  const u = new URL(urlStr);
  const pre = [];
  if (u.password) pre.push(u.username && u.username !== "default" ? ["AUTH", decodeURIComponent(u.username), decodeURIComponent(u.password)] : ["AUTH", decodeURIComponent(u.password)]);
  const db = u.pathname.replace("/", ""); if (db) pre.push(["SELECT", db]);
  const all = [...pre, ...cmds];
  return new Promise((resolve, reject) => {
    const opts = { host: u.hostname, port: Number(u.port || 6379) };
    const sock = u.protocol === "rediss:" ? tls.connect({ ...opts, servername: u.hostname }) : net.connect(opts);
    let buf = Buffer.alloc(0); const out = []; let pos = 0; let done = false;
    const finish = (err) => { if (done) return; done = true; clearTimeout(timer); sock.destroy(); err ? reject(err) : resolve(out.slice(pre.length)); };
    const timer = setTimeout(() => finish(new Error("Redis: tempo esgotado")), 8000);
    sock.on(u.protocol === "rediss:" ? "secureConnect" : "connect", () => sock.write(Buffer.concat(all.map(encode))));
    sock.on("data", (d) => {
      buf = Buffer.concat([buf, d]);
      try { let r; while (out.length < all.length && (r = parseReply(buf, pos))) { out.push(r[0]); pos = r[1]; } } catch (e) { return finish(e); }
      if (out.length >= all.length) {
        const authErr = out.slice(0, pre.length).find((x) => x && x.__err);
        finish(authErr ? new Error(authErr.__err) : null);
      }
    });
    sock.on("error", finish);
    sock.on("close", () => { if (!done) finish(new Error("Redis: conexão fechada")); });
  });
}

async function redis(st, ...cmds) {
  if (!st.rest) {
    const res = await tcpPipeline(st.url, cmds);
    return res.map((x) => { if (x && x.__err) throw new Error(x.__err); return x; });
  }
  const r = await fetch(st.url + "/pipeline", {
    method: "POST",
    headers: { Authorization: "Bearer " + st.token, "content-type": "application/json" },
    body: JSON.stringify(cmds),
  });
  if (!r.ok) throw new Error("redis " + r.status);
  const out = await r.json();
  return out.map((i) => { if (i.error) throw new Error(i.error); return i.result; });
}

const sha = (s) => crypto.createHash("sha256").update(s).digest("hex");
function sameHash(a, b) {
  const x = Buffer.from(String(a || "")), y = Buffer.from(String(b || ""));
  return x.length === y.length && crypto.timingSafeEqual(x, y);
}
const BAD_KEYS = new Set(["__proto__", "constructor", "prototype"]);
// Remove chaves que mexeriam no protótipo e recusa objetos fundos demais (dados vindos do cliente).
function cleanData(v, depth = 0) {
  if (depth > 12) throw Object.assign(new Error("fundo demais"), { status: 400 });
  if (Array.isArray(v)) return v.map((x) => cleanData(x, depth + 1));
  if (v && typeof v === "object") { const o = {}; for (const k of Object.keys(v)) if (!BAD_KEYS.has(k)) o[k] = cleanData(v[k], depth + 1); return o; }
  return v;
}
function deepMerge(a, b) {
  const o = Array.isArray(a) ? [...a] : { ...a };
  for (const k in b) {
    if (BAD_KEYS.has(k)) continue;
    const v = b[k];
    o[k] = v && typeof v === "object" && !Array.isArray(v) && a && typeof a[k] === "object" && a[k] && !Array.isArray(a[k]) ? deepMerge(a[k], v) : v;
  }
  return o;
}

// Planos: espaços criados a partir do teste ganham 7 dias com tudo liberado; depois, plano grátis
// (pergunta do dia, tarefas, listas, datas) até ativarem um código. Espaços antigos (sem plano) seguem completos.
const TRIAL_DAYS = 7;
const DAY = 86400000;
const PREMIUM_COLS = new Set(["recipes","meals","bills","fixed","kids","journal","names","logs","about","polls","notes","plans","capsules","vault","cards","wishes"]);
const PREMIUM_META = /^(recado_[ab]|vault)$/;
function planStatus(raw) {
  if (!raw) return { status: "founder" };
  let p = {}; try { p = JSON.parse(raw); } catch {}
  const now = Date.now();
  if (p.premiumUntil && p.premiumUntil > now) return { status: "premium", premiumUntil: p.premiumUntil, trialEnds: p.trialEnds };
  if (p.trialEnds && p.trialEnds > now) return { status: "trial", trialEnds: p.trialEnds };
  return { status: "free", trialEnds: p.trialEnds, premiumUntil: p.premiumUntil || null };
}
const unlocked = (ps) => ps.status !== "free";
function adminOk(given) {
  const want = process.env.NOS_DOIS_ADMIN_KEY || "";
  return want.length >= 10 && sameHash(sha(String(given || "")), sha(want));
}
const clientIp = (req) => String(req.headers["x-real-ip"] || req.headers["x-vercel-forwarded-for"] || req.headers["x-forwarded-for"] || "").split(",")[0].trim() || "anon";
// Limites por IP. Falhas (código errado, senha errada) bloqueiam por 1 hora; criar espaço também tem teto.
// O volume geral (todo pedido, inclusive a sincronização a cada 4 s) tem uma janela de 10 minutos.
const LIMITS = { join: [30, 3600], admin: [10, 3600], redeem: [20, 3600], create: [20, 3600], recover: [10, 3600], mail: [5, 3600], cerr: [30, 3600] };
// Teto global de códigos errados por hora (todas as origens somadas): segura ataques distribuídos.
const GLOBAL_FAIL_MAX = 3000;
const RATE_MAX = 1500, RATE_WINDOW = 600;
const limitKey = (kind, ip) => `nd:lim:${kind}:${ip}`;
async function overLimit(st, kind, ip) { const [n] = await redis(st, ["GET", limitKey(kind, ip)]); return Number(n || 0) >= LIMITS[kind][0]; }
async function countHit(st, kind, ip) { const k = limitKey(kind, ip); await redis(st, ["INCR", k], ["EXPIRE", k, String(LIMITS[kind][1])]); }
const rateCmds = (ip) => { const k = `nd:rate:${ip}:${Math.floor(Date.now() / (RATE_WINDOW * 1000))}`; return [["INCR", k], ["EXPIRE", k, String(RATE_WINDOW + 60)]]; };
const TOO_MANY = { error: "Muitas tentativas. Tente de novo em 1 hora." };
const contactInfo = () => ({
  whatsapp: String(process.env.NOS_DOIS_WHATSAPP || "").replace(/\D/g, "") || null,
  pix: String(process.env.NOS_DOIS_PIX || "").trim() || null,
});

// Chave VAPID do servidor: criada uma vez e guardada no próprio Redis (nada para configurar no Vercel).
let vapidCache = null;
async function vapidKey(st) {
  if (vapidCache) return vapidCache;
  let [v] = await redis(st, ["GET", "nd:vapid"]);
  if (!v) { await redis(st, ["SET", "nd:vapid", JSON.stringify(push.newVapid()), "NX"]); [v] = await redis(st, ["GET", "nd:vapid"]); }
  vapidCache = JSON.parse(v);
  return vapidCache;
}

// ----- Segredos guardados com hash e cifra (primitivas padrão do Node: scrypt, SHA-256, AES-256-GCM) -----
const scryptAsync = (pw, salt) => new Promise((ok, no) => crypto.scrypt(pw, salt, 32, { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 }, (e, k) => (e ? no(e) : ok(k))));
// Índice do código de entrada: scrypt, para que uma cópia vazada do banco não revele os códigos por força bruta.
const codeIndex = async (code) => (await scryptAsync(code, "nos-dois:codigo:v2")).toString("hex");
const kdf = (label, secret) => crypto.createHash("sha256").update(label + ":" + secret).digest();
function seal(text, keyBuf) {
  const iv = crypto.randomBytes(12), c = crypto.createCipheriv("aes-256-gcm", keyBuf, iv);
  const ct = Buffer.concat([c.update(String(text), "utf8"), c.final()]);
  return Buffer.concat([iv, c.getAuthTag(), ct]).toString("base64");
}
function unseal(b64, keyBuf) {
  try {
    const b = Buffer.from(String(b64 || ""), "base64"); if (b.length < 29) return null;
    const d = crypto.createDecipheriv("aes-256-gcm", keyBuf, b.subarray(0, 12)); d.setAuthTag(b.subarray(12, 28));
    return Buffer.concat([d.update(b.subarray(28)), d.final()]).toString("utf8");
  } catch { return null; }
}
const REC_ALPHA = CODE_ALPHA;
const newRecovery = () => [...crypto.randomBytes(20)].map((x) => REC_ALPHA[x % 32]).join(""); // 100 bits
const fmtRecovery = (c) => c.match(/.{1,5}/g).join("-");
const cleanCode = (c) => String(c || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
const DEV_RE = /^[a-z0-9]{8,40}$/;
const EMAIL_RE = /^[^\s@]{1,64}@[^\s@]{1,190}\.[a-z]{2,24}$/i;
const mailOn = () => !!(process.env.RESEND_API_KEY && process.env.NOS_DOIS_EMAIL_FROM && String(process.env.NOS_DOIS_SECRET || "").length >= 32);
const mailIdx = (email) => sha("nos-dois:email:" + String(email).trim().toLowerCase());
const serverKey = () => kdf("nos-dois:servidor", process.env.NOS_DOIS_SECRET || "");
async function sendMail(to, subject, html, text) {
  const r = await fetch("https://api.resend.com/emails", {
    method: "POST",
    headers: { Authorization: "Bearer " + process.env.RESEND_API_KEY, "content-type": "application/json" },
    body: JSON.stringify({ from: process.env.NOS_DOIS_EMAIL_FROM, to: [to], subject, html, text }),
  });
  if (!r.ok) throw new Error("envio de e-mail " + r.status);
}
// ----- Sincronização por diferença -----
// Cada gravação marca o item em nd:<id>:chg (sorted set: item -> versão). O "get" com "since" devolve só
// os itens com versão maior. Antes do INCR a marca vai com CHG_PENDING (maior que qualquer versão):
// assim um "get" que leia no meio da gravação já inclui o item, e nada se perde por ordem de chegada.
const CHG_PENDING = "9000000000000000";
const CHG_KEEP = MAX_DOCS + 1000; // o histórico guarda os itens mais recentes; quem estiver mais atrás baixa tudo
const DELTA_MAX = 600;
async function trimChanges(st, id, v) {
  if (v % 200 !== 0) return;
  const CH = `nd:${id}:chg`;
  const [n] = await redis(st, ["ZCARD", CH]);
  if (n <= CHG_KEEP) return;
  const cut = n - CHG_KEEP - 1;
  const [row] = await redis(st, ["ZRANGE", CH, String(cut), String(cut), "WITHSCORES"]);
  const floor = Array.isArray(row) && row.length > 1 ? Number(row[1]) : 0;
  await redis(st, ["ZREMRANGEBYRANK", CH, "0", String(cut)], ["SET", `nd:${id}:chgmin`, String(floor)]);
}
// Trava curta por item: duas gravações no mesmo item ao mesmo tempo não apagam uma à outra.
async function lockDoc(st, id, field) {
  const k = `nd:${id}:lk:${field}`, tok = crypto.randomBytes(6).toString("hex");
  for (let i = 0; i < 25; i++) {
    const [ok] = await redis(st, ["SET", k, tok, "NX", "PX", "4000"]);
    if (ok) return { k, tok };
    await new Promise((r) => setTimeout(r, 40 + Math.random() * 60));
  }
  return null;
}
// Texto de erro vindo do app: corta, tira e-mails, códigos e números longos (nada que identifique o casal).
function cleanErr(v, n) {
  return String(v || "").slice(0, n).replace(/[^\s@]+@[^\s@]+/g, "[email]").replace(/[A-Za-z0-9_-]{16,}/g, "[…]").replace(/\d{5,}/g, "[#]").replace(/[\u0000-\u001f]/g, " ");
}
const log = (level, event, extra) => console[level === "error" ? "error" : "warn"](JSON.stringify({ level, event, ...(extra || {}) }));

// Código de entrada de cada pessoa: índice com scrypt -> {id, slot, chave cifrada com o próprio código}.
// O espaço guarda o código cifrado com a chave do espaço, para mostrar em Ajustes.
async function storeCode(st, id, key, slot, code) {
  const idx = await codeIndex(code);
  const [ok] = await redis(st, ["SET", `nd:ch:${idx}`, JSON.stringify({ id, slot, k: seal(key, kdf("nos-dois:codigo", code)) }), "NX"]);
  if (ok !== "OK") return false;
  await redis(st, ["SET", `nd:${id}:cp:${slot}`, JSON.stringify({ i: idx, c: seal(code, kdf("nos-dois:ponteiro", key)) })]);
  return true;
}
async function readCodePtr(st, id, key, slot) {
  const [raw] = await redis(st, ["GET", `nd:${id}:cp:${slot}`]);
  let o = null; try { o = raw ? JSON.parse(raw) : null; } catch {}
  if (!o) return null;
  const code = unseal(o.c, kdf("nos-dois:ponteiro", key));
  return code ? { idx: o.i, code } : { idx: o.i, code: null };
}
// Converte um código do formato antigo (texto puro no banco) para o novo, sem mudar o código.
async function migrateLegacyCode(st, id, key, slot) {
  const [legacy] = await redis(st, ["GET", `nd:${id}:code:${slot}`]);
  if (!legacy) return null;
  await storeCode(st, id, key, slot, legacy);
  await redis(st, ["DEL", `nd:code:${legacy}`, `nd:${id}:code:${slot}`]);
  return legacy;
}
async function failHit(st, kind, ip) {
  const g = `nd:lim:fail:${Math.floor(Date.now() / 3600000)}`;
  await redis(st, ["INCR", limitKey(kind, ip)], ["EXPIRE", limitKey(kind, ip), String(LIMITS[kind][1])], ["INCR", g], ["EXPIRE", g, "3700"]);
}
async function globalOver(st) { const [n] = await redis(st, ["GET", `nd:lim:fail:${Math.floor(Date.now() / 3600000)}`]); return Number(n || 0) >= GLOBAL_FAIL_MAX; }
async function checkKey(st, id, key) { const [auth] = await redis(st, ["GET", `nd:${id}:auth`]); return !!auth && sameHash(auth, sha(key)); }
// Tudo o que pertence a um espaço fora do hash de dados (para apagar e para trocar a chave).
async function spaceExtras(st, id) {
  const [cpa, cpb, rca, rcb, mla, mlb, la, lb] = await redis(st, ["GET", `nd:${id}:cp:a`], ["GET", `nd:${id}:cp:b`], ["GET", `nd:${id}:rc:a`], ["GET", `nd:${id}:rc:b`], ["GET", `nd:${id}:ml:a`], ["GET", `nd:${id}:ml:b`], ["GET", `nd:${id}:code:a`], ["GET", `nd:${id}:code:b`]);
  const idx = (raw) => { try { return JSON.parse(raw).i; } catch { return null; } };
  return { cp: [cpa, cpb].map(idx).filter(Boolean), rc: [rca, rcb].filter(Boolean), ml: [mla, mlb].filter(Boolean), legacy: [la, lb].filter(Boolean) };
}
function deviceLabel(s) { return String(s || "").replace(/[^\p{L}\p{N} ·.\-()]/gu, "").slice(0, 40) || "Aparelho"; }

// ----- Pagamento Premium (Pix com ativação imediata). Ver _pay.js -----
// Soma meses ao plano a partir do que vencer por último (hoje, teste ou Premium atual). 31/jan + 1 mês = 28/fev.
function extendUntil(p, months) {
  const base = Math.max(Date.now(), p.premiumUntil || 0, p.trialEnds || 0);
  const until = new Date(base); const day = until.getDate();
  until.setMonth(until.getMonth() + months);
  if (until.getDate() !== day) until.setDate(0);
  return until.getTime();
}
const payPublic = (ref, c) => ({ ref, plan: c.plan, cents: c.cents, months: c.months, status: c.status, via: c.via || "pix", createdAt: c.createdAt, paidAt: c.paidAt || null, expiresAt: c.expiresAt || null });
async function recordPayment(st, id, ref, charge) {
  await redis(st, ["SET", `nd:pay:${ref}`, JSON.stringify(charge)], ["LPUSH", `nd:${id}:pays`, ref], ["LTRIM", `nd:${id}:pays`, "0", "49"]);
}
// Confirma um pagamento uma única vez (o webhook pode chegar repetido, e a consulta do app pode chegar junto).
async function settlePayment(st, ref, via) {
  const LK = `nd:pay:${ref}:lock`;
  const [got] = await redis(st, ["SET", LK, "1", "NX", "PX", "15000"]);
  if (got !== "OK") return { busy: true };
  try {
    const [raw] = await redis(st, ["GET", `nd:pay:${ref}`]);
    let c = null; try { c = raw ? JSON.parse(raw) : null; } catch {}
    if (!c || !c.space) return { missing: true };
    if (c.status === "paid") return { already: true, charge: c };
    const PL = `nd:${c.space}:plan`, SL = `${PL}:lock`;
    for (let i = 0; i < 20; i++) { const [ok] = await redis(st, ["SET", SL, "1", "NX", "PX", "10000"]); if (ok === "OK") break; await new Promise((r) => setTimeout(r, 250)); if (i === 19) return { busy: true }; }
    try {
      const [planRaw] = await redis(st, ["GET", PL]);
      const now = Date.now();
      if (planRaw) {
        let p = {}; try { p = JSON.parse(planRaw); } catch {}
        p.premiumUntil = extendUntil(p, c.months); p.lastPay = ref;
        c = { ...c, status: "paid", paidAt: now, via, premiumUntil: p.premiumUntil };
        await redis(st, ["SET", PL, JSON.stringify(p)], ["SET", `nd:pay:${ref}`, JSON.stringify(c)]);
      } else {
        // casal fundador já tem tudo liberado: registra o pagamento para devolução manual
        c = { ...c, status: "paid", paidAt: now, via, note: "fundador" };
        await redis(st, ["SET", `nd:pay:${ref}`, JSON.stringify(c)]);
      }
      log("warn", "pagamento_confirmado", { plan: c.plan, via });
      return { paid: true, charge: c };
    } finally { await redis(st, ["DEL", SL]).catch(() => {}); }
  } finally { await redis(st, ["DEL", LK]).catch(() => {}); }
}
// Aviso do gateway (POST /api/pagamento). Idempotente: cada evento é processado uma vez.
async function payWebhook(req, res, rawBody) {
  res.setHeader("cache-control", "no-store");
  if (req.method !== "POST") return res.status(405).json({ error: "Use POST." });
  const pv = pay.provider(); const st = storage();
  if (!pv || !st) return res.status(404).json({ error: "Pagamento automático desligado." });
  const ev = await pv.verifyWebhook(req, rawBody);
  if (!ev) { log("warn", "webhook_recusado", { provider: pv.name }); return res.status(401).json({ error: "Assinatura inválida." }); }
  const EK = `nd:payevt:${sha(pv.name + ":" + ev.eventId)}`;
  const [first] = await redis(st, ["SET", EK, "1", "NX", "EX", String(30 * 86400)]);
  if (first !== "OK") return res.status(200).json({ ok: true, duplicate: true });
  try {
    const [ref] = await redis(st, ["GET", `nd:paypid:${ev.providerId}`]);
    if (!ref) return res.status(200).json({ ok: true, ignored: true });
    const status = await pv.getStatus(ev.providerId); // confere na fonte, não no aviso
    if (status === "paid") { const r = await settlePayment(st, ref, "webhook"); if (r.busy) throw new Error("ocupado"); }
    else if (status === "expired" || status === "refunded") {
      const [raw] = await redis(st, ["GET", `nd:pay:${ref}`]); let c = null; try { c = JSON.parse(raw); } catch {}
      if (c && c.status === "pending") await redis(st, ["SET", `nd:pay:${ref}`, JSON.stringify({ ...c, status })]);
    }
    return res.status(200).json({ ok: true });
  } catch (e) {
    await redis(st, ["DEL", EK]).catch(() => {}); // o gateway tenta de novo
    log("error", "webhook_falhou", { provider: pv.name, msg: String(e.message).slice(0, 80) });
    return res.status(500).json({ error: "Tente de novo." });
  }
}

const SCHED = "nd:sched";
const subjectOf = (req) => `https://${String((req.headers || {})["x-forwarded-host"] || (req.headers || {}).host || "nos-dois.app").split(",")[0].trim()}`;
async function sendTo(st, id, to, msg, subject) {
  const P = `nd:${id}:push`;
  const [flat] = await redis(st, ["HGETALL", P]);
  const pairs = Array.isArray(flat) ? flat : Object.entries(flat || {}).flat();
  const subs = [];
  for (let i = 0; i + 1 < pairs.length; i += 2) if (String(pairs[i]).startsWith(to + ":")) { try { subs.push([pairs[i], JSON.parse(pairs[i + 1])]); } catch {} }
  if (!subs.length) return 0;
  const payload = JSON.stringify({ title: msg.title, body: msg.body, view: msg.view, tag: msg.tag });
  const jwk = await vapidKey(st);
  let sent = 0;
  await Promise.all(subs.map(async ([field, sub]) => {
    try {
      const status = await push.send(sub, payload, jwk, subject);
      if (status === 404 || status === 410) await redis(st, ["HDEL", P, field]);
      else if (status < 300) sent++;
    } catch {}
  }));
  return sent;
}
// Avisos agendados que já venceram. Chamado pelo /api/cron (Vercel Cron ou outro agendador com CRON_SECRET).
async function runScheduled(st, subject, now = Date.now()) {
  const [due] = await redis(st, ["ZRANGEBYSCORE", SCHED, "-inf", String(now), "LIMIT", "0", "100"]);
  let sent = 0, done = 0;
  for (const member of due || []) {
    const [removed] = await redis(st, ["ZREM", SCHED, member]); // quem remove é quem envia: sem aviso duplicado
    if (!removed) continue;
    let m = null; try { m = JSON.parse(member); } catch { continue; }
    const [auth] = await redis(st, ["GET", `nd:${m.id}:auth`]);
    if (!auth) continue; // espaço apagado
    done++; sent += await sendTo(st, m.id, m.to, m, subject).catch(() => 0);
  }
  return { due: (due || []).length, done, sent };
}

module.exports = async (req, res) => {
  res.setHeader("cache-control", "no-store");
  if (req.method !== "POST") return res.status(405).json({ error: "Use POST." });
  let body = req.body || {};
  if (typeof body === "string") { try { body = JSON.parse(body || "{}"); } catch { return res.status(400).json({ error: "JSON inválido." }); } }
  const st = storage();
  if (body.op === "ping") return res.status(200).json({ ok: true, storage: !!st, contact: contactInfo(), features: { email: mailOn(), pay: !!pay.provider() }, prices: { m: pay.PRICES.m.cents, y: pay.PRICES.y.cents }, legal: { completo: LEGAL.completo } });
  if (body.op === "clientError") {
    // Erro do app no aparelho de alguém: vira um log estruturado, sem dados pessoais. Nunca falha para quem mandou.
    try {
      const ip = clientIp(req);
      if (st && (await overLimit(st, "cerr", ip))) return res.status(200).json({ ok: true });
      if (st) await countHit(st, "cerr", ip);
      log("error", "erro_app", { msg: cleanErr(body.msg, 160), onde: cleanErr(body.where, 20), src: String(body.src || "").replace(/[^\w.:-]/g, "").slice(0, 40), tela: String(body.view || "").replace(/[^a-z]/g, "").slice(0, 20), ver: String(body.ver || "").replace(/[^\w.]/g, "").slice(0, 10), modo: String(body.mode || "").replace(/[^a-z]/g, "").slice(0, 10) });
    } catch {}
    return res.status(200).json({ ok: true });
  }
  if (!st) return res.status(503).json({ error: "Armazenamento não configurado." });

  try {
    const ip = clientIp(req);
    // A sincronização ("get") conta o volume no mesmo pipeline das leituras; o resto conta aqui.
    if (body.op !== "get") { const [n] = await redis(st, ...rateCmds(ip)); if (n > RATE_MAX) return res.status(429).json({ error: "Muitos pedidos agora. Espere alguns minutos." }); }

    if (body.op === "create") {
      if (await overLimit(st, "create", ip)) return res.status(429).json(TOO_MANY);
      await countHit(st, "create", ip);
      const id = crypto.randomBytes(8).toString("hex");
      const key = crypto.randomBytes(20).toString("hex");
      const now = Date.now();
      // O plano vai no mesmo pipeline da chave: um espaço nunca fica sem plano (o que o tornaria "fundador").
      const [ok] = await redis(st, ["SET", `nd:${id}:auth`, sha(key), "NX"], ["SET", `nd:${id}:v`, "1", "NX"], ["SET", `nd:${id}:plan`, JSON.stringify({ createdAt: now, trialEnds: now + TRIAL_DAYS * DAY }), "NX"]);
      if (ok !== "OK") return res.status(409).json({ error: "Tente de novo." });
      await redis(st, ["INCR", "nd:stats:created"]);
      return res.status(200).json({ id, key });
    }

    if (body.op === "join") {
      const code = String(body.code || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
      if (code.length !== 8) return res.status(400).json({ error: "O código tem 8 letras e números." });
      if (await overLimit(st, "join", ip) || await globalOver(st)) return res.status(429).json(TOO_MANY);
      const idx = await codeIndex(code);
      const [hv, legacy] = await redis(st, ["GET", `nd:ch:${idx}`], ["GET", `nd:code:${code}`]);
      let found = null;
      if (hv) { try { const o = JSON.parse(hv); const key = unseal(o.k, kdf("nos-dois:codigo", code)); if (key) found = { id: o.id, key, slot: o.slot }; } catch {} }
      else if (legacy) {
        try { const o = JSON.parse(legacy); found = { id: o.id, key: o.key, slot: o.slot }; await migrateLegacyCode(st, o.id, o.key, o.slot); } catch {}
      }
      if (found && !(await checkKey(st, found.id, found.key))) found = null; // espaço apagado ou chave trocada
      if (!found) {
        await failHit(st, "join", ip);
        return res.status(404).json({ error: "Código não encontrado. Confira as letras e números." });
      }
      return res.status(200).json(found);
    }

    if (body.op === "admin") {
      if (await overLimit(st, "admin", ip)) return res.status(429).json(TOO_MANY);
      if (!process.env.NOS_DOIS_ADMIN_KEY) return res.status(503).json({ error: "Falta configurar NOS_DOIS_ADMIN_KEY no Vercel." });
      if (!adminOk(body.admin)) { await countHit(st, "admin", ip); return res.status(401).json({ error: "Senha de administrador errada." }); }
      if (body.action === "generate") {
        const months = body.months === 12 ? 12 : 1;
        const n = Math.max(1, Math.min(20, Number(body.count) || 1));
        const note = String(body.note || "").slice(0, 60);
        const out = [];
        for (let i = 0; i < n; i++) {
          for (let tries = 0; tries < 5; tries++) {
            const c = "ND" + newCode();
            const [ok] = await redis(st, ["SET", `nd:act:${c}`, JSON.stringify({ months, note, createdAt: Date.now() }), "NX"]);
            if (ok === "OK") { out.push(c); await redis(st, ["LPUSH", "nd:acts", c], ["LTRIM", "nd:acts", "0", "199"]); break; }
          }
        }
        return res.status(200).json({ codes: out, months });
      }
      // lista: últimos códigos e se já foram usados
      const [list, created] = await redis(st, ["LRANGE", "nd:acts", "0", "49"], ["GET", "nd:stats:created"]);
      const ids = list || [];
      const [vals] = ids.length ? await redis(st, ["MGET", ...ids.map((c) => `nd:act:${c}`)]) : [[]];
      const codes = ids.map((c, i) => {
        let o = {}; try { o = JSON.parse((vals || [])[i] || "{}"); } catch {}
        return { code: c, months: o.months || 1, note: o.note || "", createdAt: o.createdAt || null, usedAt: o.usedAt || null };
      });
      return res.status(200).json({ codes, created: Number(created || 0), legal: { completo: LEGAL.completo, faltando: LEGAL.faltando } });
    }

    if (body.op === "vapid") return res.status(200).json({ key: push.vapidPublic(await vapidKey(st)) });

    // Folha de recuperação: código de uso único (100 bits). Depois de usado, some; o app pede para criar outro.
    if (body.op === "recover") {
      const code = cleanCode(body.code);
      if (code.length !== 20) return res.status(400).json({ error: "O código de recuperação tem 20 letras e números." });
      if (await overLimit(st, "recover", ip) || await globalOver(st)) return res.status(429).json(TOO_MANY);
      const h = sha("nos-dois:rec:" + code);
      const [raw] = await redis(st, ["GET", `nd:rc:${h}`]);
      let o = null; try { o = raw ? JSON.parse(raw) : null; } catch {}
      const key = o && unseal(o.k, kdf("nos-dois:recuperacao", code));
      if (o) await redis(st, ["DEL", `nd:rc:${h}`, `nd:${o.id}:rc:${o.slot}`]);
      if (!o || !key || !(await checkKey(st, o.id, key))) {
        await failHit(st, "recover", ip);
        return res.status(404).json({ error: "Código de recuperação não encontrado, já usado ou de um espaço que não existe mais." });
      }
      return res.status(200).json({ id: o.id, key, slot: o.slot, used: true });
    }

    // E-mail de recuperação (só quando configurado no Vercel). A resposta é sempre a mesma, exista ou não o e-mail.
    if (body.op === "emailLink") {
      if (!mailOn()) return res.status(503).json({ error: "A recuperação por e-mail ainda não está disponível." });
      const email = String(body.email || "").trim().toLowerCase();
      if (!EMAIL_RE.test(email)) return res.status(400).json({ error: "Confira o e-mail." });
      if (await overLimit(st, "mail", ip)) return res.status(429).json(TOO_MANY);
      await countHit(st, "mail", ip);
      const idx = mailIdx(email);
      const per = `nd:lim:mailto:${idx}`;
      const [n] = await redis(st, ["INCR", per], ["EXPIRE", per, "3600"]);
      const [raw] = n <= 3 ? await redis(st, ["GET", `nd:ml:${idx}`]) : [null];
      if (raw) {
        const token = crypto.randomBytes(32).toString("base64url");
        await redis(st, ["SET", `nd:tk:${sha(token)}`, JSON.stringify({ idx }), "EX", "900"]);
        const host = String(req.headers["x-forwarded-host"] || req.headers.host || "").split(",")[0].trim();
        const link = `https://${host}/#recuperar=${token}`;
        try {
          await sendMail(email, "Seu link para voltar ao Nós Dois",
            `<p>Oi! Alguém pediu para entrar no espaço de vocês no Nós Dois com este e-mail.</p><p><a href="${link}">Toque aqui para entrar</a>. O link vale uma vez, por 15 minutos.</p><p>Se não foi você, ignore este e-mail.</p>`,
            `Oi! Para entrar no espaço de vocês no Nós Dois, abra: ${link}\nO link vale uma vez, por 15 minutos. Se não foi você, ignore este e-mail.`);
        } catch (e) { log("error", "email_falhou", { msg: String(e.message).slice(0, 80) }); }
      }
      return res.status(200).json({ ok: true });
    }
    if (body.op === "emailRedeem") {
      const token = String(body.token || "");
      if (!/^[A-Za-z0-9_-]{30,60}$/.test(token)) return res.status(400).json({ error: "Link inválido." });
      if (await overLimit(st, "recover", ip)) return res.status(429).json(TOO_MANY);
      const tk = `nd:tk:${sha(token)}`;
      const [raw] = await redis(st, ["GET", tk]);
      if (raw) await redis(st, ["DEL", tk]); // uso único
      let t = null; try { t = raw ? JSON.parse(raw) : null; } catch {}
      const [mraw] = t ? await redis(st, ["GET", `nd:ml:${t.idx}`]) : [null];
      let m = null; try { m = mraw ? JSON.parse(mraw) : null; } catch {}
      const key = m && unseal(m.k, serverKey());
      if (!m || !key || !(await checkKey(st, m.id, key))) { await failHit(st, "recover", ip); return res.status(404).json({ error: "Este link já foi usado ou venceu. Peça outro." }); }
      return res.status(200).json({ id: m.id, key, slot: m.slot });
    }

    const { id, key } = body;
    if (!ID_RE.test(String(id || "")) || !KEY_RE.test(String(key || ""))) return res.status(401).json({ error: "Link inválido." });
    const [auth] = await redis(st, ["GET", `nd:${id}:auth`]);
    if (!auth || !sameHash(auth, sha(key))) return res.status(404).json({ error: "Espaço não encontrado." });
    const H = `nd:${id}:data`, V = `nd:${id}:v`;

    const PL = `nd:${id}:plan`;
    if (body.op === "get") {
      const CH = `nd:${id}:chg`, CM = `nd:${id}:chgmin`;
      const [v, planRaw, floorRaw, hits] = await redis(st, ["GET", V], ["GET", PL], ["GET", CM], ...rateCmds(ip));
      if (hits > RATE_MAX) return res.status(429).json({ error: "Muitos pedidos agora. Espere alguns minutos." });
      const ver = Number(v || 0); const plan = planStatus(planRaw); const since = Number(body.since || 0);
      if (since === ver) return res.status(200).json({ changed: false, v: ver, plan });
      // Só o que mudou desde "since" (itens apagados vêm como null). Sem histórico suficiente, manda tudo.
      if (floorRaw != null && since > 0 && since < ver && since >= Number(floorRaw)) {
        const [fields] = await redis(st, ["ZRANGEBYSCORE", CH, "(" + since, "+inf"]);
        if (Array.isArray(fields) && fields.length <= DELTA_MAX) {
          const delta = {};
          if (fields.length) {
            const [vals] = await redis(st, ["HMGET", H, ...fields]);
            fields.forEach((f, i) => {
              const [col, doc] = String(f).split("/"); if (!COLS.has(col) || !doc) return;
              let val = null; try { val = vals[i] == null ? null : JSON.parse(vals[i]); } catch { return; }
              (delta[col] = delta[col] || {})[doc] = val;
            });
          }
          return res.status(200).json({ changed: true, v: ver, delta, plan });
        }
      }
      if (floorRaw == null) await redis(st, ["SET", CM, String(ver), "NX"]); // espaços antigos: o histórico começa aqui
      const [flat] = await redis(st, ["HGETALL", H]);
      const data = {};
      const pairs = Array.isArray(flat) ? flat : Object.entries(flat || {}).flat();
      for (let i = 0; i + 1 < pairs.length; i += 2) {
        const [col, doc] = String(pairs[i]).split("/");
        try { (data[col] = data[col] || {})[doc] = JSON.parse(pairs[i + 1]); } catch {}
      }
      return res.status(200).json({ changed: true, v: ver, data, plan });
    }

    if (body.op === "redeem") {
      if (await overLimit(st, "redeem", ip)) return res.status(429).json(TOO_MANY);
      const code = String(body.code || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
      const [raw] = code.length === 10 ? await redis(st, ["GET", `nd:act:${code}`]) : [null];
      let act = null; try { act = raw ? JSON.parse(raw) : null; } catch {}
      if (!act) { await countHit(st, "redeem", ip); return res.status(404).json({ error: "Código de ativação não encontrado. Confira as letras." }); }
      if (act.usedAt) return res.status(409).json({ error: "Este código já foi usado." });
      // Uma ativação por vez em cada espaço: evita que duas ativações simultâneas leiam o mesmo plano e uma se perca.
      const SL = `${PL}:lock`, CL = `nd:act:${code}:lock`;
      const [gotSpace] = await redis(st, ["SET", SL, "1", "NX", "PX", "10000"]);
      if (gotSpace !== "OK") return res.status(409).json({ error: "Outra ativação em andamento. Tente de novo em instantes." });
      // A trava é solta antes de responder: depois da resposta o Vercel pode congelar a função.
      let out;
      try {
        const [planRaw] = await redis(st, ["GET", PL]);
        const [claimed] = planRaw ? await redis(st, ["SET", CL, id, "NX"]) : [null];
        // Sem plano = casal fundador (tudo liberado, sem prazo): gravar um prazo aqui o rebaixaria ao grátis quando vencesse.
        if (!planRaw) out = [409, { error: "Este espaço já tem tudo liberado (casal fundador). Guarde o código." }];
        else if (claimed !== "OK") out = [409, { error: "Este código já foi usado." }];
        else {
          try {
            let p = {}; try { p = JSON.parse(planRaw); } catch {}
            const months = act.months === 12 ? 12 : 1;
            p.premiumUntil = extendUntil(p, months); p.lastCode = code;
            await redis(st, ["SET", PL, JSON.stringify(p)], ["SET", `nd:act:${code}`, JSON.stringify({ ...act, usedAt: Date.now(), space: id })]);
            const plan = months === 12 ? "y" : "m";
            await recordPayment(st, id, "c" + crypto.randomBytes(8).toString("hex"), { space: id, plan, months, cents: pay.PRICES[plan].cents, status: "paid", via: "codigo", createdAt: Date.now(), paidAt: Date.now(), premiumUntil: p.premiumUntil });
            out = [200, { plan: planStatus(JSON.stringify(p)) }];
          } catch (e) { await redis(st, ["DEL", CL]).catch(() => {}); throw e; }
        }
      } finally { await redis(st, ["DEL", SL]).catch(() => {}); }
      return res.status(out[0]).json(out[1]);
    }

    if (body.op === "codes") {
      const out = {};
      for (const slot of ["a", "b"]) {
        let c = await migrateLegacyCode(st, id, key, slot);
        let ptr = await readCodePtr(st, id, key, slot);
        if (ptr && ptr.code) c = ptr.code;
        if (!c || body.regen === slot) {
          if (ptr && ptr.idx) await redis(st, ["DEL", `nd:ch:${ptr.idx}`]);
          c = null;
          for (let tries = 0; tries < 5 && !c; tries++) { const nc = newCode(); if (await storeCode(st, id, key, slot, nc)) c = nc; }
          if (!c) return res.status(500).json({ error: "Tente de novo." });
        }
        out[slot] = c;
      }
      return res.status(200).json({ codes: out });
    }

    const DV = `nd:${id}:dev`;
    const devList = async () => {
      const [flat] = await redis(st, ["HGETALL", DV]);
      const pairs = Array.isArray(flat) ? flat : Object.entries(flat || {}).flat();
      const out = [];
      for (let i = 0; i + 1 < pairs.length; i += 2) { try { out.push({ dev: String(pairs[i]), ...JSON.parse(pairs[i + 1]) }); } catch {} }
      return out.sort((x, y) => (y.seen || 0) - (x.seen || 0));
    };
    // Registro de aparelhos: um identificador aleatório por aparelho, o tipo e o último acesso.
    if (body.op === "hello") {
      const dev = String(body.dev || ""), slot = body.slot === "a" || body.slot === "b" ? body.slot : null;
      if (!DEV_RE.test(dev) || !slot) return res.status(400).json({ error: "Aparelho inválido." });
      const list = await devList(); const cur = list.find((d) => d.dev === dev); const now = Date.now();
      await redis(st, ["HSET", DV, dev, JSON.stringify({ slot, label: deviceLabel(body.label), first: (cur && cur.first) || now, seen: now })]);
      const extra = list.filter((d) => d.dev !== dev).slice(19).map((d) => d.dev);
      if (extra.length) await redis(st, ["HDEL", DV, ...extra]);
      return res.status(200).json({ ok: true });
    }
    if (body.op === "devices" || body.op === "export") {
      const [rca, rcb, mla, mlb, planRaw] = await redis(st, ["GET", `nd:${id}:rc:a`], ["GET", `nd:${id}:rc:b`], ["GET", `nd:${id}:ml:a`], ["GET", `nd:${id}:ml:b`], ["GET", PL]);
      const devices = (await devList()).map((d) => ({ dev: d.dev, slot: d.slot, label: d.label, first: d.first, seen: d.seen }));
      return res.status(200).json({ devices, recovery: { a: !!rca, b: !!rcb }, email: { a: !!mla, b: !!mlb }, emailAvailable: mailOn(), plan: planStatus(planRaw) });
    }
    if (body.op === "forgetDevice") { await redis(st, ["HDEL", DV, String(body.dev || "")]); return res.status(200).json({ ok: true }); }
    if (body.op === "recoveryCreate") {
      const slot = body.slot === "a" || body.slot === "b" ? body.slot : null;
      if (!slot) return res.status(400).json({ error: "Pessoa inválida." });
      const [old] = await redis(st, ["GET", `nd:${id}:rc:${slot}`]);
      if (old) await redis(st, ["DEL", `nd:rc:${old}`]);
      const code = newRecovery(), h = sha("nos-dois:rec:" + code);
      await redis(st, ["SET", `nd:rc:${h}`, JSON.stringify({ id, slot, k: seal(key, kdf("nos-dois:recuperacao", code)), at: Date.now() })], ["SET", `nd:${id}:rc:${slot}`, h]);
      return res.status(200).json({ code: fmtRecovery(code) }); // mostrado uma única vez; o servidor só guarda o hash
    }
    if (body.op === "emailSet" || body.op === "emailRemove") {
      const slot = body.slot === "a" || body.slot === "b" ? body.slot : null;
      if (!slot) return res.status(400).json({ error: "Pessoa inválida." });
      const [old] = await redis(st, ["GET", `nd:${id}:ml:${slot}`]);
      if (body.op === "emailRemove") { if (old) await redis(st, ["DEL", `nd:ml:${old}`, `nd:${id}:ml:${slot}`]); return res.status(200).json({ ok: true }); }
      if (!mailOn()) return res.status(503).json({ error: "A recuperação por e-mail ainda não está disponível." });
      const email = String(body.email || "").trim().toLowerCase();
      if (!EMAIL_RE.test(email)) return res.status(400).json({ error: "Confira o e-mail." });
      const idx = mailIdx(email);
      const [taken] = await redis(st, ["GET", `nd:ml:${idx}`]);
      if (taken) { let t = {}; try { t = JSON.parse(taken); } catch {} if (t.id !== id || t.slot !== slot) return res.status(409).json({ error: "Este e-mail já está ligado a outro espaço ou à outra pessoa." }); }
      if (old && old !== idx) await redis(st, ["DEL", `nd:ml:${old}`]);
      await redis(st, ["SET", `nd:ml:${idx}`, JSON.stringify({ id, slot, k: seal(key, serverKey()) })], ["SET", `nd:${id}:ml:${slot}`, idx]);
      return res.status(200).json({ ok: true });
    }
    // Desconectar todos os outros aparelhos: troca a chave do espaço e os dois códigos de entrada.
    if (body.op === "rotate") {
      const slot = body.slot === "a" || body.slot === "b" ? body.slot : null;
      if (!slot || !DEV_RE.test(String(body.dev || ""))) return res.status(400).json({ error: "Pedido inválido." });
      const ex = await spaceExtras(st, id);
      const newKey = crypto.randomBytes(20).toString("hex");
      const mails = [];
      for (const idx of ex.ml) { const [m] = await redis(st, ["GET", `nd:ml:${idx}`]); if (m) mails.push([idx, JSON.parse(m)]); }
      await redis(st, ["SET", `nd:${id}:auth`, sha(newKey)]);
      await redis(st, ["DEL", ...ex.cp.map((i) => `nd:ch:${i}`), ...ex.rc.map((h) => `nd:rc:${h}`), ...ex.legacy.map((c) => `nd:code:${c}`),
        `nd:${id}:cp:a`, `nd:${id}:cp:b`, `nd:${id}:rc:a`, `nd:${id}:rc:b`, `nd:${id}:code:a`, `nd:${id}:code:b`]);
      for (const [idx, m] of mails) await redis(st, ["SET", `nd:ml:${idx}`, JSON.stringify({ ...m, k: seal(newKey, serverKey()) })]);
      const keep = (await devList()).find((d) => d.dev === body.dev);
      await redis(st, ["DEL", DV]);
      if (keep) await redis(st, ["HSET", DV, keep.dev, JSON.stringify({ slot: keep.slot, label: keep.label, first: keep.first, seen: Date.now() })]);
      log("warn", "chave_trocada", {});
      return res.status(200).json({ key: newKey });
    }

    // ----- Checkout Pix automático -----
    if (body.op === "checkout") {
      const pv = pay.provider();
      if (!pv) return res.status(503).json({ error: "O pagamento automático ainda não está ligado. Use o Pix com código de ativação.", manual: true });
      const planKey = body.plan === "m" ? "m" : "y"; const price = pay.PRICES[planKey];
      const [planRaw, recent] = await redis(st, ["GET", PL], ["LRANGE", `nd:${id}:pays`, "0", "9"]);
      if (!planRaw) return res.status(409).json({ error: "Este espaço já tem tudo liberado (casal fundador)." });
      // Reaproveita uma cobrança pendente do mesmo plano que ainda não venceu (evita QR em dobro).
      for (const ref of recent || []) {
        const [raw] = await redis(st, ["GET", `nd:pay:${ref}`]); let c = null; try { c = JSON.parse(raw); } catch {}
        if (c && c.status === "pending" && c.plan === planKey && c.expiresAt > Date.now() + 120000) return res.status(200).json({ ...payPublic(ref, c), copyPaste: c.copyPaste, qrImage: c.qrImage || null });
      }
      const RL = `nd:${id}:payrl`; const [n] = await redis(st, ["INCR", RL], ["EXPIRE", RL, "3600"]);
      if (n > 10) return res.status(429).json({ error: "Muitas cobranças em pouco tempo. Tente de novo em 1 hora." });
      const ref = "p" + crypto.randomBytes(10).toString("hex");
      let ch;
      try { ch = await pv.createPix({ cents: price.cents, ref, description: `Nós Dois Premium ${price.label}`, expiresInSec: 30 * 60 }); }
      catch (e) { log("error", "checkout_falhou", { provider: pv.name, msg: String(e.message).slice(0, 80) }); return res.status(502).json({ error: "Não deu para gerar o Pix agora. Tente de novo ou use o Pix com código de ativação.", manual: true }); }
      const charge = { space: id, plan: planKey, months: price.months, cents: price.cents, status: "pending", via: "pix", provider: pv.name, providerId: ch.providerId, copyPaste: ch.copyPaste, qrImage: ch.qrImage || null, createdAt: Date.now(), expiresAt: ch.expiresAt };
      await recordPayment(st, id, ref, charge);
      await redis(st, ["SET", `nd:paypid:${ch.providerId}`, ref, "EX", String(90 * 86400)]);
      return res.status(200).json({ ...payPublic(ref, charge), copyPaste: charge.copyPaste, qrImage: charge.qrImage });
    }
    if (body.op === "payStatus") {
      const ref = String(body.ref || "");
      if (!/^p[a-f0-9]{20}$/.test(ref)) return res.status(400).json({ error: "Cobrança inválida." });
      const [raw] = await redis(st, ["GET", `nd:pay:${ref}`]); let c = null; try { c = JSON.parse(raw); } catch {}
      if (!c || c.space !== id) return res.status(404).json({ error: "Cobrança não encontrada." });
      const pv = pay.provider();
      // Se o aviso do gateway atrasar, a consulta do app confirma direto na fonte.
      if (c.status === "pending" && pv && c.provider === pv.name) {
        let stt = "pending"; try { stt = await pv.getStatus(c.providerId); } catch {}
        if (stt === "paid") { const r = await settlePayment(st, ref, "consulta"); if (r.charge) c = r.charge; }
        else if (c.expiresAt < Date.now()) c = { ...c, status: "expired" };
      }
      const [planRaw] = await redis(st, ["GET", PL]);
      return res.status(200).json({ ...payPublic(ref, c), plan: planStatus(planRaw), planKey: c.plan });
    }
    if (body.op === "payments") {
      const [refs] = await redis(st, ["LRANGE", `nd:${id}:pays`, "0", "19"]);
      const vals = refs && refs.length ? (await redis(st, ["MGET", ...refs.map((r) => `nd:pay:${r}`)]))[0] : [];
      const list = (refs || []).map((r, i) => { try { const c = JSON.parse(vals[i]); return payPublic(r, c.status === "pending" && c.expiresAt < Date.now() ? { ...c, status: "expired" } : c); } catch { return null; } }).filter(Boolean);
      return res.status(200).json({ payments: list });
    }

    // Avisos no celular do outro (Web Push). Cada aparelho guarda a própria inscrição.
    const P = `nd:${id}:push`;
    if (body.op === "subscribe") {
      const slot = body.slot === "a" || body.slot === "b" ? body.slot : null;
      if (!slot || !push.validSub(body.sub)) return res.status(400).json({ error: "Inscrição inválida." });
      const sub = { endpoint: String(body.sub.endpoint), keys: { p256dh: String(body.sub.keys.p256dh), auth: String(body.sub.keys.auth) } };
      const [n] = await redis(st, ["HLEN", P]);
      if (n >= 20) return res.status(413).json({ error: "Aparelhos demais." });
      await redis(st, ["HSET", P, `${slot}:${sha(sub.endpoint).slice(0, 24)}`, JSON.stringify(sub)]);
      return res.status(200).json({ ok: true });
    }
    if (body.op === "unsubscribe") {
      const h = sha(String(body.endpoint || "")).slice(0, 24);
      await redis(st, ["HDEL", P, `a:${h}`, `b:${h}`]);
      return res.status(200).json({ ok: true });
    }
    if (body.op === "notify" || body.op === "notifyCancel") {
      const to = body.to === "a" || body.to === "b" ? body.to : null;
      if (!to) return res.status(400).json({ error: "Destino inválido." });
      const clip = (s, n) => String(s || "").slice(0, n);
      const tag = clip(body.tag, 40).replace(/[^\w-]/g, "") || "nos-dois";
      const SK = `nd:${id}:sch:${to}:${tag}`; // um agendado por destino e assunto: reagendar troca o anterior
      if (body.op === "notifyCancel") {
        const [old] = await redis(st, ["GET", SK]);
        if (old) await redis(st, ["ZREM", SCHED, old], ["DEL", SK]);
        return res.status(200).json({ ok: true });
      }
      const RL = `nd:${id}:nrl`;
      const [count] = await redis(st, ["INCR", RL], ["EXPIRE", RL, "3600"]);
      if (count > 200) return res.status(429).json({ error: "Avisos demais por agora." });
      const msg = { title: clip(body.title, 80), body: clip(body.body, 300), view: clip(body.view, 20), tag };
      const at = Number(body.at || 0);
      if (at > Date.now() + 30000) {
        // Recado com hora marcada: o aviso sai na hora certa (pelo /api/cron), não agora.
        if (at > Date.now() + 366 * 864e5) return res.status(400).json({ error: "Data longe demais." });
        const member = JSON.stringify({ id, to, tag, n: crypto.randomBytes(4).toString("hex"), ...msg });
        const [old] = await redis(st, ["GET", SK]);
        await redis(st, ...(old ? [["ZREM", SCHED, old]] : []), ["ZADD", SCHED, String(at), member], ["SET", SK, member, "PX", String(at - Date.now() + 864e5)]);
        return res.status(200).json({ scheduled: true, cron: !!process.env.CRON_SECRET });
      }
      const sent = await sendTo(st, id, to, msg, subjectOf(req));
      return res.status(200).json({ sent });
    }

    if (body.op === "wipe") {
      const ex = await spaceExtras(st, id);
      const [prefs] = await redis(st, ["LRANGE", `nd:${id}:pays`, "0", "49"]);
      for (const ref of prefs || []) {
        const [raw] = await redis(st, ["GET", `nd:pay:${ref}`]); let c = null; try { c = JSON.parse(raw); } catch {}
        if (c) await redis(st, ["SET", `nd:pay:${ref}`, JSON.stringify({ plan: c.plan, months: c.months, cents: c.cents, status: c.status, via: c.via, provider: c.provider || null, providerId: c.providerId || null, createdAt: c.createdAt, paidAt: c.paidAt || null, space: null })]);
      }
      const [schA, schB] = await redis(st, ["GET", `nd:${id}:sch:a:rec`], ["GET", `nd:${id}:sch:b:rec`]);
      for (const m of [schA, schB]) if (m) await redis(st, ["ZREM", SCHED, m]);
      await redis(st, ["DEL", H, V, PL, `${PL}:lock`, `nd:${id}:chg`, `nd:${id}:chgmin`, `nd:${id}:sch:a:rec`, `nd:${id}:sch:b:rec`, `nd:${id}:push`, `nd:${id}:nrl`, `nd:${id}:dev`, `nd:${id}:auth`,
        `nd:${id}:code:a`, `nd:${id}:code:b`, `nd:${id}:cp:a`, `nd:${id}:cp:b`, `nd:${id}:rc:a`, `nd:${id}:rc:b`, `nd:${id}:ml:a`, `nd:${id}:ml:b`,
        `nd:${id}:pays`, `nd:${id}:payrl`, ...ex.legacy.map((c) => `nd:code:${c}`), ...ex.cp.map((i) => `nd:ch:${i}`), ...ex.rc.map((h) => `nd:rc:${h}`), ...ex.ml.map((i) => `nd:ml:${i}`)]);
      return res.status(200).json({ ok: true });
    }

    const { col, doc } = body;
    if (!COLS.has(col) || !DOC_RE.test(String(doc || ""))) return res.status(400).json({ error: "Documento inválido." });
    const field = `${col}/${doc}`;

    const CH = `nd:${id}:chg`;
    if (body.op === "del") {
      const lk = await lockDoc(st, id, field);
      if (!lk) return res.status(503).json({ error: "Muita gente mexendo agora. Tente de novo." });
      const [, , v] = await redis(st, ["HDEL", H, field], ["ZADD", CH, CHG_PENDING, field], ["INCR", V]);
      await redis(st, ["ZADD", CH, String(v), field], ["DEL", lk.k]);
      await trimChanges(st, id, v);
      return res.status(200).json({ v });
    }

    if (body.op === "put" || body.op === "merge") {
      if (PREMIUM_COLS.has(col) || (col === "meta" && PREMIUM_META.test(doc))) {
        const [planRaw] = await redis(st, ["GET", PL]);
        if (!unlocked(planStatus(planRaw))) return res.status(402).json({ error: "Esta parte é do Premium. O teste grátis acabou.", premium: true });
      }
      if (!body.data || typeof body.data !== "object" || Array.isArray(body.data)) return res.status(400).json({ error: "Dados inválidos." });
      let value = cleanData(body.data);
      const lk = await lockDoc(st, id, field);
      if (!lk) return res.status(503).json({ error: "Muita gente mexendo agora. Tente de novo." });
      try {
        const [cur, count] = await redis(st, ["HGET", H, field], ["HLEN", H]);
        if (body.op === "merge") { let base = {}; try { base = cur ? JSON.parse(cur) : {}; } catch {} value = deepMerge(base, value); }
        const json = JSON.stringify(value);
        if (json.length > MAX_DOC_BYTES) return res.status(413).json({ error: "Documento grande demais." });
        if (cur == null && count >= MAX_DOCS) return res.status(413).json({ error: "Espaço cheio." });
        const [, , v] = await redis(st, ["HSET", H, field, json], ["ZADD", CH, CHG_PENDING, field], ["INCR", V]);
        await redis(st, ["ZADD", CH, String(v), field]);
        await trimChanges(st, id, v);
        return res.status(200).json({ v });
      } finally { await redis(st, ["DEL", lk.k]).catch(() => {}); }
    }

    return res.status(400).json({ error: "Operação desconhecida." });
  } catch (e) {
    if (e && e.status === 400) return res.status(400).json({ error: "Dados inválidos." });
    log("error", "erro_servidor", { op: String(body.op || "").slice(0, 20), msg: String((e && e.message) || e).slice(0, 120) });
    return res.status(500).json({ error: "Erro no servidor. Tente de novo em instantes." });
  }
};
module.exports.payWebhook = payWebhook;
module.exports.runScheduled = runScheduled;
module.exports.storage = () => storage();
