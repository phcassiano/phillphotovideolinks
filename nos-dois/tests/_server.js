// Roda a função /api/space no Node com um Redis em memória (imitando a API REST do Upstash).
const path = require("path");
function memRedis() {
  const kv = new Map(), exp = new Map();
  const alive = (k) => { if (exp.has(k) && exp.get(k) <= Date.now()) { kv.delete(k); exp.delete(k); } return kv.has(k); };
  const hash = (k) => { if (!alive(k)) kv.set(k, new Map()); return kv.get(k); };
  const zset = (k) => { if (!alive(k)) kv.set(k, new Map()); return kv.get(k); };
  const sorted = (k) => [...kv.get(k)].sort((x, y) => x[1] - y[1] || (x[0] < y[0] ? -1 : 1));
  const run = ([cmd, ...a]) => {
    cmd = String(cmd).toUpperCase(); a = a.map(String);
    switch (cmd) {
      case "GET": return alive(a[0]) ? kv.get(a[0]) : null;
      case "SET": {
        const [k, v, ...opt] = a; const up = opt.map((o) => o.toUpperCase());
        if (up.includes("NX") && alive(k)) return null;
        kv.set(k, v); exp.delete(k);
        const ex = up.indexOf("EX"), px = up.indexOf("PX");
        if (ex >= 0) exp.set(k, Date.now() + Number(opt[ex + 1]) * 1000);
        if (px >= 0) exp.set(k, Date.now() + Number(opt[px + 1]));
        return "OK";
      }
      case "DEL": { let n = 0; for (const k of a) if (alive(k)) { kv.delete(k); exp.delete(k); n++; } return n; }
      case "INCR": { const n = Number(alive(a[0]) ? kv.get(a[0]) : 0) + 1; kv.set(a[0], String(n)); return n; }
      case "EXPIRE": if (alive(a[0])) exp.set(a[0], Date.now() + Number(a[1]) * 1000); return 1;
      case "HSET": { const h = hash(a[0]); h.set(a[1], a[2]); return 1; }
      case "HGET": return alive(a[0]) ? (kv.get(a[0]).get(a[1]) ?? null) : null;
      case "HGETALL": return alive(a[0]) ? [...kv.get(a[0])].flat() : [];
      case "HDEL": { if (!alive(a[0])) return 0; let n = 0; for (const f of a.slice(1)) if (kv.get(a[0]).delete(f)) n++; return n; }
      case "HEXISTS": return alive(a[0]) && kv.get(a[0]).has(a[1]) ? 1 : 0;
      case "HLEN": return alive(a[0]) ? kv.get(a[0]).size : 0;
      case "LPUSH": { if (!alive(a[0])) kv.set(a[0], []); kv.get(a[0]).unshift(...a.slice(1).reverse()); return kv.get(a[0]).length; }
      case "LTRIM": { if (alive(a[0])) kv.set(a[0], kv.get(a[0]).slice(Number(a[1]), Number(a[2]) + 1)); return "OK"; }
      case "LRANGE": return alive(a[0]) ? kv.get(a[0]).slice(Number(a[1]), Number(a[2]) + 1) : [];
      case "MGET": return a.map((k) => (alive(k) ? kv.get(k) : null));
      case "HMGET": return a.slice(1).map((f) => (alive(a[0]) ? (kv.get(a[0]).get(f) ?? null) : null));
      case "ZADD": { const z = zset(a[0]); const had = z.has(a[2]); z.set(a[2], Number(a[1])); return had ? 0 : 1; }
      case "ZREM": { if (!alive(a[0])) return 0; let n = 0; for (const m of a.slice(1)) if (kv.get(a[0]).delete(m)) n++; if (!kv.get(a[0]).size) kv.delete(a[0]); return n; }
      case "ZCARD": return alive(a[0]) ? kv.get(a[0]).size : 0;
      case "ZRANGEBYSCORE": {
        if (!alive(a[0])) return [];
        const bound = (x, lo) => { if (x === "+inf") return [Infinity, false]; if (x === "-inf") return [-Infinity, false]; return x.startsWith("(") ? [Number(x.slice(1)), true] : [Number(x), false]; };
        const [min, minEx] = bound(a[1]), [max, maxEx] = bound(a[2]);
        let out = sorted(a[0]).filter(([, sc]) => (minEx ? sc > min : sc >= min) && (maxEx ? sc < max : sc <= max)).map(([m]) => m);
        const li = a.map((x) => x.toUpperCase()).indexOf("LIMIT"); if (li > 0) out = out.slice(Number(a[li + 1]), Number(a[li + 1]) + Number(a[li + 2]));
        return out;
      }
      case "ZRANGE": { if (!alive(a[0])) return []; const all = sorted(a[0]); const st = Number(a[1]), en = Number(a[2]) < 0 ? all.length + Number(a[2]) : Number(a[2]);
        const part = all.slice(st, en + 1); return a.map((x) => x.toUpperCase()).includes("WITHSCORES") ? part.flatMap(([m, sc]) => [m, String(sc)]) : part.map(([m]) => m); }
      case "ZREMRANGEBYRANK": { if (!alive(a[0])) return 0; const all = sorted(a[0]); const part = all.slice(Number(a[1]), Number(a[2]) + 1); part.forEach(([m]) => kv.get(a[0]).delete(m)); return part.length; }
      default: throw new Error("comando não imitado: " + cmd);
    }
  };
  return { kv, run };
}
function setup(env = {}) {
  const mem = memRedis();
  const sent = [], pushes = [];
  Object.assign(process.env, { UPSTASH_REDIS_REST_URL: "http://redis.test", UPSTASH_REDIS_REST_TOKEN: "t" }, env);
  global.fetch = async (url, opts) => {
    if (String(url).startsWith("http://redis.test")) {
      const cmds = JSON.parse(opts.body);
      return { ok: true, json: async () => cmds.map((c) => ({ result: mem.run(c) })) };
    }
    if (String(url).startsWith("https://api.resend.com")) { sent.push(JSON.parse(opts.body)); return { ok: true, json: async () => ({}) }; }
    if (String(url).startsWith("https://fcm.googleapis.com/fcm/send/teste-")) { pushes.push(String(url)); return { ok: true, status: 201, text: async () => "" }; }
    throw new Error("rede bloqueada no teste: " + url);
  };
  const file = path.join(__dirname, "..", "site", "api", "space.js");
  delete require.cache[require.resolve(file)];
  const handler = require(file);
  let ipN = 1;
  const call = async (body, ip) => {
    let status = 200, out;
    const res = { setHeader() {}, status(c) { status = c; return this; }, json(o) { out = o; return this; } };
    await handler({ method: "POST", body, headers: { "x-real-ip": ip || "10.0.0." + ipN, host: "nos-dois.test" } }, res);
    return { status, ...out, _http: status };
  };
  return { call, mem, sent, pushes, handler, newIp: () => "10.0.1." + ipN++ };
}
module.exports = { setup };
