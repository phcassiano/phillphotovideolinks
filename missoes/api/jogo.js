// Missões Brasília: guarda as missões de cada jogo no Redis (Upstash pelo Vercel Marketplace, ou qualquer REDIS_URL).
// Uma rota: POST /api/jogo com {op, ...}. Dois papéis: "mestre" (cria/edita/apaga) e "jogador" (vê e conclui).
const crypto = require("crypto");
const net = require("net");
const tls = require("tls");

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

const ID_RE = /^[a-f0-9]{16}$/;
const KEY_RE = /^[a-f0-9]{40}$/;
const MID_RE = /^[a-z0-9]{6,24}$/;
const CATS = new Set(["encomenda","compras","mercado","comida","farmacia","posto","banco","presente","romance","casa","trabalho","saude","lazer","outro"]);
const MAX_MISSIONS = 300;
const CODE_ALPHA = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // sem 0/O, 1/I
const newCode = () => [...crypto.randomBytes(8)].map((x) => CODE_ALPHA[x % 32]).join("");
const clientIp = (req) => String(req.headers["x-forwarded-for"] || "").split(",")[0].trim() || "anon";
const K = (id, s) => `ms:${id}:${s}`;

// Limites por IP: códigos errados e criação de jogos bloqueiam por 1 hora.
async function limited(st, kind, ip, max) { const [n] = await redis(st, ["GET", `ms:lim:${kind}:${ip}`]); return Number(n || 0) >= max; }
async function hit(st, kind, ip) { const k = `ms:lim:${kind}:${ip}`; await redis(st, ["INCR", k], ["EXPIRE", k, "3600"]); }

const str = (v, max) => String(v == null ? "" : v).replace(/[\u0000-\u001f\u007f]/g, (c) => (c === "\n" ? c : " ")).trim().slice(0, max);
const day = (v) => (/^\d{4}-\d{2}-\d{2}$/.test(String(v || "")) ? String(v) : "");
function cleanMission(m, old) {
  if (!m || typeof m !== "object") return null;
  const lat = Number(m.lat), lng = Number(m.lng);
  const title = str(m.title, 80);
  if (!title || !isFinite(lat) || !isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) return null;
  return {
    id: MID_RE.test(String(m.id || "")) ? m.id : crypto.randomBytes(6).toString("hex"),
    title,
    desc: str(m.desc, 1500),
    address: str(m.address, 240),
    lat: Math.round(lat * 1e6) / 1e6,
    lng: Math.round(lng * 1e6) / 1e6,
    cat: CATS.has(m.cat) ? m.cat : "outro",
    reward: str(m.reward, 80),
    points: Math.max(0, Math.min(100000, Math.round(Number(m.points) || 0))),
    due: day(m.due),
    unlock: day(m.unlock),
    createdAt: old ? old.createdAt : Date.now(),
    updatedAt: Date.now(),
    done: old ? !!old.done : false,
    doneAt: old ? old.doneAt || null : null,
    note: old ? old.note || "" : "",
  };
}

// Brasília (UTC-3): uma missão "liberada em" fica trancada até a data chegar no horário local.
const todayBR = () => new Date(Date.now() - 3 * 3600000).toISOString().slice(0, 10);
function forPlayer(m) {
  if (m.unlock && m.unlock > todayBR()) return { id: m.id, locked: true, unlock: m.unlock, title: "Missão secreta", cat: m.cat, lat: m.lat, lng: m.lng, points: m.points, due: m.due, done: false };
  return m;
}

async function auth(st, id, key) {
  if (!ID_RE.test(String(id || "")) || !KEY_RE.test(String(key || ""))) return null;
  const h = sha(key);
  const [adm, ply] = await redis(st, ["GET", K(id, "adm")], ["HGET", K(id, "ply"), h]);
  if (adm && sameHash(adm, h)) return "mestre";
  if (ply) return "jogador";
  return null;
}
async function readAll(st, id) {
  const [v, name, code, h] = await redis(st, ["GET", K(id, "v")], ["GET", K(id, "name")], ["GET", K(id, "code")], ["HGETALL", K(id, "m")]);
  const list = [];
  if (Array.isArray(h)) for (let i = 1; i < h.length; i += 2) { try { list.push(JSON.parse(h[i])); } catch {} }
  else if (h && typeof h === "object") for (const k in h) { try { list.push(JSON.parse(h[k])); } catch {} }
  list.sort((a, b) => (a.done - b.done) || String(a.due || "9").localeCompare(String(b.due || "9")) || a.createdAt - b.createdAt);
  return { v: Number(v || 0), name: name || "", code: code || "", missions: list };
}

module.exports = async (req, res) => {
  res.setHeader("cache-control", "no-store");
  if (req.method !== "POST") return res.status(405).json({ error: "Use POST." });
  let body = req.body || {};
  if (typeof body === "string") { try { body = JSON.parse(body || "{}"); } catch { return res.status(400).json({ error: "JSON inválido." }); } }
  const st = storage();
  if (body.op === "ping") return res.status(200).json({ ok: true, storage: !!st });
  if (!st) return res.status(503).json({ error: "Armazenamento não configurado no Vercel (Storage → Upstash Redis)." });

  try {
    const ip = clientIp(req);

    if (body.op === "create") {
      if (await limited(st, "create", ip, 15)) return res.status(429).json({ error: "Muitos jogos criados. Tente em 1 hora." });
      await hit(st, "create", ip);
      const id = crypto.randomBytes(8).toString("hex");
      const key = crypto.randomBytes(20).toString("hex");
      const code = newCode();
      const [ok] = await redis(st, ["SET", K(id, "adm"), sha(key), "NX"], ["SET", K(id, "v"), "1"], ["SET", K(id, "name"), str(body.name, 40) || "Missões Brasília"], ["SET", K(id, "code"), code], ["SET", `ms:code:${code}`, id]);
      if (ok !== "OK") return res.status(409).json({ error: "Tente de novo." });
      return res.status(200).json({ id, key, code });
    }

    if (body.op === "join") {
      const code = String(body.code || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
      if (code.length !== 8) return res.status(400).json({ error: "O código tem 8 letras e números." });
      if (await limited(st, "join", ip, 30)) return res.status(429).json({ error: "Muitas tentativas. Tente em 1 hora." });
      const [id] = await redis(st, ["GET", `ms:code:${code}`]);
      if (!id) { await hit(st, "join", ip); return res.status(404).json({ error: "Código não encontrado. Confira as letras e números." }); }
      // Cada aparelho que entra ganha a própria chave de jogador (o celular e o computador dele, por exemplo).
      const key = crypto.randomBytes(20).toString("hex");
      await redis(st, ["HSET", K(id, "ply"), sha(key), String(Date.now())]);
      return res.status(200).json({ id, key });
    }

    const role = await auth(st, body.id, body.key);
    if (!role) return res.status(401).json({ error: "Acesso inválido. Entre de novo com o código." });
    const id = body.id;
    const bump = async () => { const [v] = await redis(st, ["INCR", K(id, "v")]); return v; };

    if (body.op === "get") {
      const [v] = await redis(st, ["GET", K(id, "v")]);
      if (body.v && Number(body.v) === Number(v)) return res.status(200).json({ same: true, role });
      const all = await readAll(st, id);
      if (role === "jogador") { all.missions = all.missions.map(forPlayer); delete all.code; }
      return res.status(200).json({ role, ...all });
    }

    if (body.op === "done") {
      const mid = String(body.mid || "");
      if (!MID_RE.test(mid)) return res.status(400).json({ error: "Missão inválida." });
      const [raw] = await redis(st, ["HGET", K(id, "m"), mid]);
      if (!raw) return res.status(404).json({ error: "Essa missão não existe mais." });
      const m = JSON.parse(raw);
      if (role === "jogador" && m.unlock && m.unlock > todayBR()) return res.status(403).json({ error: "Missão ainda trancada." });
      m.done = !!body.done; m.doneAt = m.done ? Date.now() : null;
      if (body.note != null) m.note = str(body.note, 300);
      await redis(st, ["HSET", K(id, "m"), mid, JSON.stringify(m)]);
      return res.status(200).json({ ok: true, v: await bump(), mission: m });
    }

    if (role !== "mestre") return res.status(403).json({ error: "Só quem cria as missões pode fazer isso." });

    if (body.op === "save") {
      const mid = body.mission && MID_RE.test(String(body.mission.id || "")) ? body.mission.id : null;
      const [raw, n] = await redis(st, ["HGET", K(id, "m"), mid || "-"], ["HLEN", K(id, "m")]);
      const old = raw ? JSON.parse(raw) : null;
      if (!old && Number(n) >= MAX_MISSIONS) return res.status(400).json({ error: `Limite de ${MAX_MISSIONS} missões. Apague algumas antigas.` });
      const m = cleanMission(body.mission, old);
      if (!m) return res.status(400).json({ error: "Dê um título e escolha o local no mapa." });
      await redis(st, ["HSET", K(id, "m"), m.id, JSON.stringify(m)]);
      return res.status(200).json({ ok: true, v: await bump(), mission: m });
    }
    if (body.op === "delete") {
      await redis(st, ["HDEL", K(id, "m"), String(body.mid || "")]);
      return res.status(200).json({ ok: true, v: await bump() });
    }
    if (body.op === "clearDone") {
      const all = await readAll(st, id);
      const ids = all.missions.filter((m) => m.done).map((m) => m.id);
      if (ids.length) await redis(st, ["HDEL", K(id, "m"), ...ids]);
      return res.status(200).json({ ok: true, v: await bump(), removed: ids.length });
    }
    if (body.op === "rename") {
      await redis(st, ["SET", K(id, "name"), str(body.name, 40) || "Missões Brasília"]);
      return res.status(200).json({ ok: true, v: await bump() });
    }
    if (body.op === "newCode") {
      // Troca o código e desconecta todos os aparelhos de jogador (ele entra de novo com o código novo).
      const [old] = await redis(st, ["GET", K(id, "code")]);
      const code = newCode();
      await redis(st, ...(old ? [["DEL", `ms:code:${old}`]] : []), ["SET", `ms:code:${code}`, id], ["SET", K(id, "code"), code], ["DEL", K(id, "ply")]);
      return res.status(200).json({ ok: true, code, v: await bump() });
    }
    return res.status(400).json({ error: "Operação desconhecida." });
  } catch (e) {
    console.error(e);
    return res.status(500).json({ error: "Erro no servidor. Tente de novo." });
  }
};
