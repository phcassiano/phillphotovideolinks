// Roda a função /api/space no Node com um Redis em memória (imitando a API REST do Upstash).
const path = require("path");
function memRedis() {
  const kv = new Map(), exp = new Map();
  const alive = (k) => { if (exp.has(k) && exp.get(k) <= Date.now()) { kv.delete(k); exp.delete(k); } return kv.has(k); };
  const hash = (k) => { if (!alive(k)) kv.set(k, new Map()); return kv.get(k); };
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
      default: throw new Error("comando não imitado: " + cmd);
    }
  };
  return { kv, run };
}
function setup(env = {}) {
  const mem = memRedis();
  const sent = [];
  Object.assign(process.env, { UPSTASH_REDIS_REST_URL: "http://redis.test", UPSTASH_REDIS_REST_TOKEN: "t" }, env);
  global.fetch = async (url, opts) => {
    if (String(url).startsWith("http://redis.test")) {
      const cmds = JSON.parse(opts.body);
      return { ok: true, json: async () => cmds.map((c) => ({ result: mem.run(c) })) };
    }
    if (String(url).startsWith("https://api.resend.com")) { sent.push(JSON.parse(opts.body)); return { ok: true, json: async () => ({}) }; }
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
  return { call, mem, sent, newIp: () => "10.0.1." + ipN++ };
}
module.exports = { setup };
