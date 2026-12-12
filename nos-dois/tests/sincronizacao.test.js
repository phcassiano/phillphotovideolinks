// Sincronização entre os dois aparelhos: só o que mudou, sem perder gravações simultâneas,
// e avisos agendados sem duplicar.
const test = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("crypto");
const { setup } = require("./_server.js");

async function newSpace(call) {
  const c = await call({ op: "create" });
  assert.equal(c.status, 200);
  return { id: c.id, key: c.key };
}
const w = (call, sp, op, col, doc, data) => call({ op, id: sp.id, key: sp.key, col, doc, data });
const fakeSub = (n) => { const e = crypto.createECDH("prime256v1"); e.generateKeys();
  return { endpoint: "https://fcm.googleapis.com/fcm/send/teste-" + n, keys: { p256dh: e.getPublicKey("base64url"), auth: crypto.randomBytes(16).toString("base64url") } }; };

test("sincronização manda só o que mudou desde a última versão (e os apagados como null)", async () => {
  const { call } = setup();
  const sp = await newSpace(call);
  await w(call, sp, "put", "tasks", "t1", { title: "Lavar a louça" });
  await w(call, sp, "put", "tasks", "t2", { title: "Mercado" });
  const full = await call({ op: "get", id: sp.id, key: sp.key, since: 0 });
  assert.ok(full.data && full.data.tasks.t1 && !full.delta, "primeira vez baixa tudo");
  await w(call, sp, "merge", "tasks", "t1", { done: true });
  await w(call, sp, "put", "lists", "l1", { title: "Feira" });
  await call({ op: "del", id: sp.id, key: sp.key, col: "tasks", doc: "t2" });
  const d = await call({ op: "get", id: sp.id, key: sp.key, since: full.v });
  assert.ok(d.delta && !d.data, "depois, só a diferença");
  assert.deepEqual(d.delta, { tasks: { t1: { title: "Lavar a louça", done: true }, t2: null }, lists: { l1: { title: "Feira" } } });
  assert.equal(d.v, full.v + 3);
  const same = await call({ op: "get", id: sp.id, key: sp.key, since: d.v });
  assert.equal(same.changed, false);
});

test("espaço antigo (sem histórico de mudanças) recebe tudo uma vez e depois passa para a diferença", async () => {
  const { call, mem } = setup();
  const sp = await newSpace(call);
  await w(call, sp, "put", "tasks", "t1", { title: "A" });
  mem.kv.delete(`nd:${sp.id}:chg`); mem.kv.delete(`nd:${sp.id}:chgmin`); // como era antes desta versão
  await w(call, sp, "put", "tasks", "t2", { title: "B" });
  mem.kv.delete(`nd:${sp.id}:chgmin`);
  const r = await call({ op: "get", id: sp.id, key: sp.key, since: 1 });
  assert.ok(r.data && r.data.tasks.t1 && r.data.tasks.t2, "sem histórico confiável: tudo");
  await w(call, sp, "put", "tasks", "t3", { title: "C" });
  const d = await call({ op: "get", id: sp.id, key: sp.key, since: r.v });
  assert.deepEqual(d.delta, { tasks: { t3: { title: "C" } } });
});

test("gravação pela metade (marca antes da versão) já aparece na consulta: nada se perde por ordem de chegada", async () => {
  const { call, mem } = setup();
  const sp = await newSpace(call);
  await w(call, sp, "put", "tasks", "t1", { title: "A" });
  const r = await call({ op: "get", id: sp.id, key: sp.key, since: 0 });
  // simula outra gravação no meio: item gravado e marcado, versão ainda não incrementada
  mem.run(["HSET", `nd:${sp.id}:data`, "tasks/t9", JSON.stringify({ title: "no meio" })]);
  mem.run(["ZADD", `nd:${sp.id}:chg`, "9000000000000000", "tasks/t9"]);
  mem.run(["INCR", `nd:${sp.id}:v`]);
  const d = await call({ op: "get", id: sp.id, key: sp.key, since: r.v });
  assert.deepEqual(d.delta.tasks.t9, { title: "no meio" });
});

test("duas pessoas mexendo no mesmo item ao mesmo tempo: os campos dos dois ficam", async () => {
  const { call } = setup();
  const sp = await newSpace(call);
  await w(call, sp, "put", "meta", "couple", { a: { name: "Lucas" }, b: { name: "Bia" } });
  const fields = Array.from({ length: 12 }, (_, i) => "f" + i);
  const res = await Promise.all(fields.map((f, i) => w(call, sp, "merge", "meta", "couple", { prefs: { [f]: i } })));
  res.forEach((r) => assert.equal(r.status, 200));
  const g = await call({ op: "get", id: sp.id, key: sp.key, since: 0 });
  assert.equal(Object.keys(g.data.meta.couple.prefs).length, 12, "nenhum campo perdido");
  assert.equal(g.data.meta.couple.a.name, "Lucas");
  assert.equal(new Set(res.map((r) => r.v)).size, 12, "cada gravação tem a sua versão");
});

test("recado com hora marcada: o aviso sai na hora, uma vez só; reagendar troca, cancelar tira", async () => {
  const { call, mem, pushes } = setup({ CRON_SECRET: "c".repeat(24) });
  const sp = await newSpace(call);
  assert.equal((await call({ op: "subscribe", id: sp.id, key: sp.key, slot: "b", sub: fakeSub("b1") })).status, 200);
  const at = Date.now() + 60_000;
  const s1 = await call({ op: "notify", id: sp.id, key: sp.key, to: "b", title: "Recado de Lucas", body: "Bom dia", view: "home", tag: "rec", at });
  assert.equal(s1.scheduled, true); assert.equal(pushes.length, 0, "não avisa antes da hora");
  // reagendar o mesmo recado troca o anterior
  await call({ op: "notify", id: sp.id, key: sp.key, to: "b", title: "Recado de Lucas", body: "Boa tarde", view: "home", tag: "rec", at: at + 1000 });
  assert.equal(mem.run(["ZCARD", "nd:sched"]), 1);
  const { runScheduled, storage } = require("../site/api/space.js");
  assert.equal((await runScheduled(storage(), "https://x.test", Date.now())).sent, 0);
  const r = await runScheduled(storage(), "https://x.test", at + 2000);
  assert.equal(r.sent, 1); assert.equal(pushes.length, 1);
  assert.equal((await runScheduled(storage(), "https://x.test", at + 5000)).sent, 0, "não duplica");
  // cancelar
  await call({ op: "notify", id: sp.id, key: sp.key, to: "b", title: "x", body: "y", tag: "rec", at: Date.now() + 90_000 });
  await call({ op: "notifyCancel", id: sp.id, key: sp.key, to: "b", tag: "rec" });
  assert.equal(mem.run(["ZCARD", "nd:sched"]), 0);
});

test("/api/cron só roda com o segredo certo", async () => {
  const { pushes } = setup({ CRON_SECRET: "s".repeat(24) });
  const file = require.resolve("../site/api/cron.js"); delete require.cache[file];
  const cron = require(file);
  const run = async (auth) => { let st = 0, out; await cron({ headers: { authorization: auth, host: "x.test" } }, { setHeader() {}, status(c) { st = c; return this; }, json(o) { out = o; return this; } }); return { st, out }; };
  assert.equal((await run("")).st, 401);
  assert.equal((await run("Bearer errado")).st, 401);
  const ok = await run("Bearer " + "s".repeat(24));
  assert.equal(ok.st, 200); assert.equal(typeof ok.out.due, "number");
  assert.equal(pushes.length, 0);
});

test("apagar o espaço tira histórico de mudanças e avisos agendados", async () => {
  const { call, mem } = setup();
  const sp = await newSpace(call);
  await w(call, sp, "put", "tasks", "t1", { title: "A" });
  await call({ op: "notify", id: sp.id, key: sp.key, to: "b", title: "x", body: "y", tag: "rec", at: Date.now() + 90_000 });
  assert.equal((await call({ op: "wipe", id: sp.id, key: sp.key })).status, 200);
  const left = [...mem.kv.keys()].filter((k) => !/^nd:(stats|lim|rate|vapid)/.test(k));
  assert.deepEqual(left, [], "sobrou: " + left.join(", "));
});

test("erro do app vira log sem e-mail, código ou número longo, e com limite por IP", async () => {
  const { call } = setup();
  const logs = []; const orig = console.error; console.error = (x) => logs.push(String(x));
  try {
    const r = await call({ op: "clientError", msg: "TypeError em casal@exemplo.com código ABCD2345EFGH6789XYZW tel 11999990000", where: "tela", src: "index.html:120:5", view: "home", ver: "10" }, "10.9.9.9");
    assert.equal(r.status, 200);
    const line = logs.find((l) => l.includes("erro_app"));
    assert.ok(line, "registrou");
    assert.ok(!line.includes("casal@exemplo.com") && !line.includes("ABCD2345EFGH6789XYZW") && !line.includes("11999990000"), line);
    const o = JSON.parse(line); assert.equal(o.tela, "home"); assert.equal(o.src, "index.html:120:5");
    for (let i = 0; i < 40; i++) await call({ op: "clientError", msg: "x" + i }, "10.9.9.9");
    assert.ok(logs.filter((l) => l.includes("erro_app")).length <= 30, "limite por IP");
  } finally { console.error = orig; }
});
