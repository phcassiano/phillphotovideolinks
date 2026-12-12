// A demo é a vitrine: toda resposta precisa combinar com uma pergunta que existe no app.
const test = require("node:test");
const assert = require("node:assert");
const fs = require("fs");
const path = require("path");
const { html, SITE } = require("./_app.js");

// a demonstração mora no extra.js (carregado só quando alguém abre); as perguntas ficam no index.html
const src = html() + "\n" + fs.readFileSync(path.join(SITE, "extra.js"), "utf8");
const QUESTIONS = new Function(`${src.slice(src.indexOf("const QUESTIONS = ["), src.indexOf("];", src.indexOf("const QUESTIONS = [")) + 2)}\nreturn QUESTIONS;`)();
const a = src.indexOf("/* @demo:inicio"), b = src.indexOf("/* @demo:fim */");
const demo = new Function(`${src.slice(src.indexOf("*/", a) + 2, b)}\nreturn {DEMO_QA, DEMO_TODAY, DEMO_YEAR};`)();
const known = new Set(QUESTIONS.map(q => q[1]));

test("toda pergunta da demo existe no banco de perguntas", () => {
  const all = [...demo.DEMO_QA.map(x => x[0]), demo.DEMO_TODAY[0], demo.DEMO_YEAR[0]];
  for (const q of all) assert.ok(known.has(q), `pergunta fora do banco: ${q}`);
});

test("demo tem 13 dias de respostas, todas preenchidas e sem repetir pergunta", () => {
  assert.strictEqual(demo.DEMO_QA.length, 13);
  for (const [q, x, y] of demo.DEMO_QA) assert.ok(q && x && y, q);
  const qs = [...demo.DEMO_QA.map(x => x[0]), demo.DEMO_TODAY[0], demo.DEMO_YEAR[0]];
  assert.strictEqual(new Set(qs).size, qs.length);
});

test("startDemo não usa mais pergunta sorteada para respostas fixas", () => {
  const s = src.indexOf("function startDemo"), e = src.indexOf("\n}\n", s);
  const body = src.slice(s, e);
  assert.ok(!/questionFor\(/.test(body), "startDemo não deve depender de questionFor");
  assert.ok(!/date:`\$\{mo\}-05`/.test(body), "conta do mês não pode ficar com data futura");
});
