const test = require("node:test");
const assert = require("node:assert/strict");
const { block } = require("./_app.js");
const D = block("datas", ["TZ","isoOf","hhmm","addDays","addMonths","diff","weekdayOf","daysTogether","zonedToUtc","validIso","toBR","parseBR","maskBR","parseHM","maskHM","parseMY","toMY","fmt","fmtNum","fmtWhen"]);

test("dd/mm/aaaa: 02/03 é 2 de março, nunca 3 de fevereiro", () => {
  assert.equal(D.parseBR("02/03/2026"), "2026-03-02");
  assert.equal(D.parseBR("2/3/2026"), "2026-03-02");
  assert.equal(D.toBR("2026-03-02"), "02/03/2026");
  assert.equal(D.parseBR("12/25/2026"), null, "formato americano é recusado (não existe mês 25)");
  assert.equal(D.parseBR("2026-03-02"), null, "ISO digitado não é aceito no campo");
});

test("datas inválidas e bissextos", () => {
  assert.equal(D.parseBR("31/04/2026"), null);
  assert.equal(D.parseBR("29/02/2026"), null);
  assert.equal(D.parseBR("29/02/2028"), "2028-02-29");
  assert.equal(D.parseBR("00/01/2026"), null);
  assert.equal(D.parseBR("15/13/2026"), null);
  assert.equal(D.parseBR(""), null);
  assert.equal(D.validIso("2026-02-30"), false);
});

test("máscara enquanto digita", () => {
  assert.equal(D.maskBR("2"), "2");
  assert.equal(D.maskBR("0203"), "02/03");
  assert.equal(D.maskBR("02032026"), "02/03/2026");
  assert.equal(D.maskBR("02/03/20261"), "02/03/2026");
  assert.equal(D.maskHM("2130"), "21:30");
  assert.equal(D.parseHM("7"), "07:00");
  assert.equal(D.parseHM("21h30"), "21:30");
  assert.equal(D.parseHM("24:00"), null);
  assert.equal(D.parseMY("3/2027"), "2027-03");
  assert.equal(D.toMY("2027-03"), "03/2027");
});

test("virada de mês e de ano", () => {
  assert.equal(D.addDays("2026-12-31", 1), "2027-01-01");
  assert.equal(D.addDays("2027-01-01", -1), "2026-12-31");
  assert.equal(D.addDays("2028-02-28", 1), "2028-02-29");
  assert.equal(D.addMonths("2026-01-31", 1), "2026-02-28");
  assert.equal(D.addMonths("2026-12-15", 1), "2027-01-15");
  assert.equal(D.addMonths("2026-03-31", -1), "2026-02-28");
  assert.equal(D.addMonths("2026-12-10", 12), "2027-12-10");
  assert.equal(D.weekdayOf("2026-12-11"), 5); // sexta-feira
});

test("dias juntos", () => {
  assert.equal(D.daysTogether("2026-12-10", "2026-12-11"), 1);
  assert.equal(D.daysTogether("2025-12-11", "2026-12-11"), 365);
  assert.equal(D.daysTogether("2027-12-11", "2028-12-11"), 366, "ano bissexto");
  assert.equal(D.daysTogether("2026-12-31", "2027-01-01"), 1, "virada de ano");
  assert.equal(D.daysTogether("2026-12-20", "2026-12-11"), 0, "data futura não dá número negativo");
  assert.equal(D.daysTogether("", "2026-12-11"), 0);
});

test("o 'hoje' é o de São Paulo, qualquer que seja o fuso do aparelho", () => {
  // 02:30 UTC de 1º/jan = 23:30 de 31/dez em São Paulo
  assert.equal(D.isoOf(new Date("2027-01-01T02:30:00Z")), "2026-12-31");
  assert.equal(D.isoOf(new Date("2027-01-01T03:00:00Z")), "2027-01-01");
  assert.equal(D.hhmm("2027-01-01T02:30:00Z"), "23:30");
});

test("hora marcada em São Paulo vira o instante certo", () => {
  assert.equal(D.zonedToUtc("2026-12-24", "22:00").toISOString(), "2026-12-25T01:00:00.000Z");
  assert.equal(D.zonedToUtc("2026-12-31", "23:59").toISOString(), "2027-01-01T02:59:00.000Z");
  assert.equal(D.isoOf(D.zonedToUtc("2026-03-01", "00:00")), "2026-03-01");
});

test("formatação em pt-BR não volta um dia", () => {
  assert.equal(D.fmt("2026-03-02", { day: "2-digit", month: "2-digit", year: "numeric" }), "02/03/2026");
  assert.equal(D.fmtNum(Date.parse("2027-01-01T02:30:00Z")), "31/12/2026");
  assert.match(D.fmt("2026-01-01"), /1 de jan/);
});
