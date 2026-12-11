const test = require("node:test");
const assert = require("node:assert/strict");
const { setup } = require("./_server.js");

async function newSpace(call) {
  const c = await call({ op: "create" });
  assert.equal(c.status, 200);
  const codes = await call({ op: "codes", id: c.id, key: c.key });
  return { id: c.id, key: c.key, codes: codes.codes };
}
const dump = (mem) => [...mem.kv.entries()].map(([k, v]) => k + "=" + (v instanceof Map ? JSON.stringify([...v]) : JSON.stringify(v))).join("\n");

test("código de entrada: entra com o código, e o banco não guarda código nem chave em texto puro", async () => {
  const { call, mem } = setup();
  const sp = await newSpace(call);
  assert.match(sp.codes.a, /^[A-Z2-9]{8}$/);
  const j = await call({ op: "join", code: sp.codes.b.slice(0, 4) + "-" + sp.codes.b.slice(4).toLowerCase() });
  assert.equal(j.status, 200); assert.equal(j.id, sp.id); assert.equal(j.key, sp.key); assert.equal(j.slot, "b");
  const all = dump(mem);
  for (const secret of [sp.key, sp.codes.a, sp.codes.b]) assert.ok(!all.includes(secret), "segredo em texto puro no banco");
  // os códigos continuam os mesmos quando pedidos de novo
  const again = await call({ op: "codes", id: sp.id, key: sp.key });
  assert.deepEqual(again.codes, sp.codes);
});

test("gerar outro código invalida o antigo", async () => {
  const { call } = setup();
  const sp = await newSpace(call);
  const r = await call({ op: "codes", id: sp.id, key: sp.key, regen: "b" });
  assert.notEqual(r.codes.b, sp.codes.b); assert.equal(r.codes.a, sp.codes.a);
  assert.equal((await call({ op: "join", code: sp.codes.b })).status, 404);
  assert.equal((await call({ op: "join", code: r.codes.b })).status, 200);
});

test("códigos no formato antigo continuam valendo e são convertidos", async () => {
  const { call, mem } = setup();
  const c = await call({ op: "create" });
  mem.run(["SET", "nd:code:ABCD2345", JSON.stringify({ id: c.id, key: c.key, slot: "b" })]);
  mem.run(["SET", `nd:${c.id}:code:b`, "ABCD2345"]);
  const j = await call({ op: "join", code: "ABCD-2345" });
  assert.equal(j.status, 200); assert.equal(j.key, c.key);
  assert.equal(mem.run(["GET", "nd:code:ABCD2345"]), null, "registro antigo apagado");
  assert.equal((await call({ op: "join", code: "ABCD2345" })).status, 200, "mesmo código segue valendo");
  const codes = await call({ op: "codes", id: c.id, key: c.key });
  assert.equal(codes.codes.b, "ABCD2345");
});

test("força bruta no código: bloqueia depois de 30 erros do mesmo IP", async () => {
  const { call } = setup();
  for (let i = 0; i < 30; i++) assert.equal((await call({ op: "join", code: "ZZZZZZZ" + "23456789"[i % 8] }, "9.9.9.9")).status, 404);
  assert.equal((await call({ op: "join", code: "ZZZZZZZ2" }, "9.9.9.9")).status, 429);
  assert.equal((await call({ op: "join", code: "ZZZZZZZ2" }, "9.9.9.8")).status, 404, "outro IP não é bloqueado");
});

test("folha de recuperação: vale uma vez e o servidor só guarda o hash", async () => {
  const { call, mem } = setup();
  const sp = await newSpace(call);
  const r = await call({ op: "recoveryCreate", id: sp.id, key: sp.key, slot: "a" });
  assert.match(r.code, /^([A-Z2-9]{5}-){3}[A-Z2-9]{5}$/);
  assert.ok(!dump(mem).includes(r.code.replace(/-/g, "")));
  const st = await call({ op: "devices", id: sp.id, key: sp.key });
  assert.deepEqual(st.recovery, { a: true, b: false });
  const ok = await call({ op: "recover", code: r.code.toLowerCase() });
  assert.equal(ok.status, 200); assert.equal(ok.key, sp.key); assert.equal(ok.slot, "a");
  assert.equal((await call({ op: "recover", code: r.code })).status, 404, "uso único");
  assert.deepEqual((await call({ op: "devices", id: sp.id, key: sp.key })).recovery, { a: false, b: false });
});

test("nova folha substitui a anterior", async () => {
  const { call } = setup();
  const sp = await newSpace(call);
  const r1 = await call({ op: "recoveryCreate", id: sp.id, key: sp.key, slot: "b" });
  const r2 = await call({ op: "recoveryCreate", id: sp.id, key: sp.key, slot: "b" });
  assert.equal((await call({ op: "recover", code: r1.code })).status, 404);
  assert.equal((await call({ op: "recover", code: r2.code })).status, 200);
});

test("desconectar outros aparelhos troca a chave, os códigos e invalida folhas", async () => {
  const { call } = setup();
  const sp = await newSpace(call);
  await call({ op: "hello", id: sp.id, key: sp.key, slot: "a", dev: "aparelho0001", label: "Android · Chrome" });
  await call({ op: "hello", id: sp.id, key: sp.key, slot: "b", dev: "aparelho0002", label: "iPhone · Safari" });
  const sheet = await call({ op: "recoveryCreate", id: sp.id, key: sp.key, slot: "b" });
  const rot = await call({ op: "rotate", id: sp.id, key: sp.key, slot: "a", dev: "aparelho0001" });
  assert.equal(rot.status, 200); assert.notEqual(rot.key, sp.key);
  assert.equal((await call({ op: "get", id: sp.id, key: sp.key })).status, 404, "chave antiga não abre mais");
  assert.equal((await call({ op: "get", id: sp.id, key: rot.key })).status, 200);
  assert.equal((await call({ op: "join", code: sp.codes.b })).status, 404, "código antigo não vale");
  assert.equal((await call({ op: "recover", code: sheet.code })).status, 404, "folha antiga não vale");
  const codes = await call({ op: "codes", id: sp.id, key: rot.key });
  assert.notEqual(codes.codes.b, sp.codes.b);
  const j = await call({ op: "join", code: codes.codes.b });
  assert.equal(j.key, rot.key);
  const dv = await call({ op: "devices", id: sp.id, key: rot.key });
  assert.deepEqual(dv.devices.map((d) => d.dev), ["aparelho0001"]);
});

test("apagar tudo não deixa nada do espaço no banco", async () => {
  const { call, mem } = setup({ RESEND_API_KEY: "x", NOS_DOIS_EMAIL_FROM: "Nós Dois <oi@exemplo.com>", NOS_DOIS_SECRET: "s".repeat(40) });
  const sp = await newSpace(call);
  await call({ op: "put", id: sp.id, key: sp.key, col: "tasks", doc: "t1", data: { title: "Lavar a louça" } });
  await call({ op: "hello", id: sp.id, key: sp.key, slot: "a", dev: "aparelho0001", label: "Android" });
  await call({ op: "recoveryCreate", id: sp.id, key: sp.key, slot: "a" });
  await call({ op: "emailSet", id: sp.id, key: sp.key, slot: "a", email: "casal@exemplo.com" });
  const w = await call({ op: "wipe", id: sp.id, key: sp.key });
  assert.equal(w.status, 200);
  const left = [...mem.kv.keys()].filter((k) => !/^nd:(stats|lim|rate|vapid)/.test(k));
  assert.deepEqual(left, [], "sobrou: " + left.join(", "));
  assert.equal((await call({ op: "join", code: sp.codes.a })).status, 404);
});

test("e-mail de recuperação: link de uso único, sem revelar se o e-mail existe", async () => {
  const { call, sent } = setup({ RESEND_API_KEY: "x", NOS_DOIS_EMAIL_FROM: "Nós Dois <oi@exemplo.com>", NOS_DOIS_SECRET: "s".repeat(40) });
  const sp = await newSpace(call);
  assert.equal((await call({ op: "ping" })).features.email, true);
  assert.equal((await call({ op: "emailSet", id: sp.id, key: sp.key, slot: "b", email: " Casal@Exemplo.com " })).status, 200);
  const none = await call({ op: "emailLink", email: "outra@exemplo.com" });
  assert.equal(none.status, 200); assert.equal(sent.length, 0);
  const yes = await call({ op: "emailLink", email: "casal@exemplo.com" });
  assert.equal(yes.status, 200); assert.equal(sent.length, 1);
  const token = sent[0].text.match(/#recuperar=([A-Za-z0-9_-]+)/)[1];
  const r = await call({ op: "emailRedeem", token });
  assert.equal(r.status, 200); assert.equal(r.key, sp.key); assert.equal(r.slot, "b");
  assert.equal((await call({ op: "emailRedeem", token })).status, 404, "uso único");
});

test("sem configuração, o e-mail fica desligado", async () => {
  const { call } = setup({ RESEND_API_KEY: "", NOS_DOIS_EMAIL_FROM: "", NOS_DOIS_SECRET: "" });
  assert.equal((await call({ op: "ping" })).features.email, false);
  assert.equal((await call({ op: "emailLink", email: "a@b.com" })).status, 503);
});

test("dados: chaves perigosas são descartadas e o plano grátis bloqueia seções Premium", async () => {
  const { call, mem } = setup();
  const sp = await newSpace(call);
  const bad = JSON.parse('{"title":"x","__proto__":{"admin":true},"sub":{"constructor":{"a":1},"ok":1}}');
  assert.equal((await call({ op: "put", id: sp.id, key: sp.key, col: "tasks", doc: "t1", data: bad })).status, 200);
  const g = await call({ op: "get", id: sp.id, key: sp.key });
  assert.deepEqual(g.data.tasks.t1, { title: "x", sub: { ok: 1 } });
  mem.run(["SET", `nd:${sp.id}:plan`, JSON.stringify({ createdAt: 0, trialEnds: 1 })]);
  assert.equal((await call({ op: "put", id: sp.id, key: sp.key, col: "bills", doc: "b1", data: { title: "Luz" } })).status, 402);
  assert.equal((await call({ op: "put", id: sp.id, key: sp.key, col: "tasks", doc: "t2", data: { title: "ok" } })).status, 200);
});

test("chave errada não abre o espaço", async () => {
  const { call } = setup();
  const sp = await newSpace(call);
  assert.equal((await call({ op: "get", id: sp.id, key: "0".repeat(40) })).status, 404);
  assert.equal((await call({ op: "get", id: sp.id, key: "xyz" })).status, 401);
});
