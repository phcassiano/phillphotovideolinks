const test = require("node:test");
const assert = require("node:assert/strict");
const path = require("path");
const { setup } = require("./_server.js");
const SECRET = "segredo-de-teste-1234567890";
const ENV = { NOS_DOIS_PAY_PROVIDER: "fake", NOS_DOIS_PAY_WEBHOOK_SECRET: SECRET, VERCEL_ENV: "preview" };
const { hmac } = require("../site/api/_pay.js");

function webhookCaller() {
  const file = path.join(__dirname, "..", "site", "api", "pagamento.js");
  delete require.cache[require.resolve(file)];
  const handler = require(file);
  return async (obj, sig) => {
    const raw = JSON.stringify(obj); let status = 200, out;
    const req = { method: "POST", headers: { "x-fake-signature": sig === undefined ? hmac(SECRET, raw) : sig }, async *[Symbol.asyncIterator]() { yield Buffer.from(raw); } };
    const res = { setHeader() {}, status(c) { status = c; return this; }, json(o) { out = o; return this; } };
    await handler(req, res);
    return { status, ...out };
  };
}
async function space(call, mem, planObj) {
  const c = await call({ op: "create" });
  if (planObj) mem.run(["SET", `nd:${c.id}:plan`, JSON.stringify(planObj)]);
  return c;
}

test("sem gateway configurado, o checkout manda para o Pix manual", async () => {
  const { call } = setup({ NOS_DOIS_PAY_PROVIDER: "" });
  const sp = await space(call);
  const r = await call({ op: "checkout", id: sp.id, key: sp.key, plan: "y" });
  assert.equal(r.status, 503); assert.equal(r.manual, true);
  const ping = await call({ op: "ping" });
  assert.equal(ping.features.pay, false); assert.deepEqual(ping.prices, { m: 990, y: 6990 });
});

test("o adaptador de teste nunca liga em produção", async () => {
  const { call } = setup({ ...ENV, VERCEL_ENV: "production" });
  assert.equal((await call({ op: "ping" })).features.pay, false);
});

test("checkout Pix: gera cobrança, webhook confirma e libera na hora (idempotente)", async () => {
  const { call, mem } = setup(ENV);
  const hook = webhookCaller();
  const sp = await space(call, mem, { createdAt: 0, trialEnds: 1 });
  const ch = await call({ op: "checkout", id: sp.id, key: sp.key, plan: "y" });
  assert.equal(ch.status, "pending"); assert.match(ch.ref, /^p[a-f0-9]{20}$/); assert.equal(ch.cents, 6990); assert.match(ch.copyPaste, /TESTE-NOS-DOIS/);
  const again = await call({ op: "checkout", id: sp.id, key: sp.key, plan: "y" });
  assert.equal(again.ref, ch.ref, "reaproveita a cobrança pendente");
  assert.equal((await call({ op: "payStatus", id: sp.id, key: sp.key, ref: ch.ref })).status, "pending");
  const pid = "fake_" + ch.ref;
  assert.equal((await hook({ eventId: "ev1", providerId: pid, status: "paid" }, "assinatura-errada")).status, 401);
  const ok = await hook({ eventId: "ev1", providerId: pid, status: "paid" });
  assert.equal(ok.status, 200);
  const dup = await hook({ eventId: "ev1", providerId: pid, status: "paid" });
  assert.equal(dup.duplicate, true);
  const other = await hook({ eventId: "ev2", providerId: pid, status: "paid" }); // outro evento, mesma cobrança
  assert.equal(other.status, 200);
  const st = await call({ op: "payStatus", id: sp.id, key: sp.key, ref: ch.ref });
  assert.equal(st.status, "paid"); assert.equal(st.plan.status, "premium");
  const days = (st.plan.premiumUntil - Date.now()) / 864e5;
  assert.ok(days > 360 && days < 367, "um ano só, não dois: " + days);
  const hist = await call({ op: "payments", id: sp.id, key: sp.key });
  assert.equal(hist.payments.length, 1); assert.equal(hist.payments[0].status, "paid"); assert.equal(hist.payments[0].copyPaste, undefined);
});

test("se o webhook atrasar, a consulta do app confirma na fonte", async () => {
  const { call, mem } = setup(ENV);
  const hook = webhookCaller();
  const sp = await space(call, mem, { createdAt: 0, trialEnds: 1 });
  const ch = await call({ op: "checkout", id: sp.id, key: sp.key, plan: "m" });
  // gateway muda o estado (o aviso "perdido" tem assinatura válida mas é de outro evento ainda não ligado)
  require("../site/api/_pay.js").ADAPTERS.fake.verifyWebhook({ headers: { "x-fake-signature": hmac(SECRET, JSON.stringify({ eventId: "x", providerId: "fake_" + ch.ref, status: "paid" })) } }, JSON.stringify({ eventId: "x", providerId: "fake_" + ch.ref, status: "paid" }));
  const st = await call({ op: "payStatus", id: sp.id, key: sp.key, ref: ch.ref });
  assert.equal(st.status, "paid"); assert.equal(st.via, "consulta"); assert.equal(st.plan.status, "premium");
  assert.equal((await hook({ eventId: "tarde", providerId: "fake_" + ch.ref, status: "paid" })).status, 200);
  const days = (st.plan.premiumUntil - Date.now()) / 864e5;
  const after = await call({ op: "payStatus", id: sp.id, key: sp.key, ref: ch.ref });
  assert.equal(after.plan.premiumUntil, st.plan.premiumUntil, "webhook atrasado não soma de novo");
  assert.ok(days > 27 && days < 32);
});

test("cobrança de um espaço não aparece em outro", async () => {
  const { call, mem } = setup(ENV);
  const a = await space(call, mem, { createdAt: 0, trialEnds: 1 });
  const b = await space(call, mem, { createdAt: 0, trialEnds: 1 });
  const ch = await call({ op: "checkout", id: a.id, key: a.key, plan: "m" });
  assert.equal((await call({ op: "payStatus", id: b.id, key: b.key, ref: ch.ref })).status, 404);
});

test("código de ativação manual entra no histórico e soma ao plano", async () => {
  const { call, mem } = setup(ENV);
  const sp = await space(call, mem, { createdAt: 0, trialEnds: 1 });
  mem.run(["SET", "nd:act:NDABCD2345", JSON.stringify({ months: 1, createdAt: 0 })]);
  const r = await call({ op: "redeem", id: sp.id, key: sp.key, code: "ND-ABCD-2345" });
  assert.equal(r.status, 200); assert.equal(r.plan.status, "premium");
  const hist = await call({ op: "payments", id: sp.id, key: sp.key });
  assert.equal(hist.payments[0].via, "codigo"); assert.equal(hist.payments[0].cents, 990);
});

test("apagar tudo desliga os pagamentos do espaço, mas guarda o registro da compra", async () => {
  const { call, mem } = setup(ENV);
  const hook = webhookCaller();
  const sp = await space(call, mem, { createdAt: 0, trialEnds: 1 });
  const ch = await call({ op: "checkout", id: sp.id, key: sp.key, plan: "m" });
  await hook({ eventId: "e", providerId: "fake_" + ch.ref, status: "paid" });
  await call({ op: "wipe", id: sp.id, key: sp.key });
  const rec = JSON.parse(mem.run(["GET", `nd:pay:${ch.ref}`]));
  assert.equal(rec.space, null); assert.equal(rec.status, "paid"); assert.equal(rec.copyPaste, undefined);
  const left = [...mem.kv.keys()].filter((k) => k.includes(sp.id));
  assert.deepEqual(left, []);
});
