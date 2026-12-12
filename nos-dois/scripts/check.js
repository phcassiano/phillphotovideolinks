// Verificações rápidas do Nós Dois (sem dependências). Uso: npm run check  |  npm run check:prod
// --prod: falha se faltarem os dados do responsável (Privacidade e Termos).
const fs = require("fs");
const path = require("path");
const root = path.join(__dirname, "..");
const site = path.join(root, "site");
const prod = process.argv.includes("--prod");
let fail = 0;
const ok = (m) => console.log("  ok  " + m);
const bad = (m) => { fail++; console.log("  ERRO " + m); };
const warn = (m) => console.log("  AVISO " + m);

const a = fs.readFileSync(path.join(site, "index.html"), "utf8");
const b = fs.readFileSync(path.join(root, "index.html"), "utf8");
a === b ? ok("nos-dois/index.html é cópia de nos-dois/site/index.html") : bad("nos-dois/index.html diferente de site/index.html (copie: cp site/index.html index.html)");

for (const f of ["index.html", "privacidade.html", "termos.html", "admin.html"]) {
  const html = fs.readFileSync(path.join(site, f), "utf8");
  const ph = html.match(/\[(nome completo|CPF|e-mail de contato)[^\]]*\]/);
  ph ? bad(`${f}: texto provisório visível: ${ph[0]}`) : ok(`${f}: sem textos provisórios entre colchetes`);
  const scripts = [...html.matchAll(/<script>([\s\S]*?)<\/script>/g)].map((m) => m[1]);
  scripts.forEach((js, i) => { try { new Function(js); } catch (e) { bad(`${f}: script ${i + 1} com erro de sintaxe: ${e.message}`); } });
}

const LEGAL = require(path.join(site, "legal.js"));
if (LEGAL.completo) ok("dados do responsável preenchidos em site/legal.js");
else (prod ? bad : warn)(`faltam dados do responsável em nos-dois/site/legal.js: ${LEGAL.faltando.join(", ")}. As páginas mostram um aviso neutro até lá.`);

const sw = fs.readFileSync(path.join(site, "sw.js"), "utf8");
const swVer = (sw.match(/const VER = "(\d+)"/) || [])[1];
const appVer = (fs.readFileSync(path.join(site, "index.html"), "utf8").match(/const APP_VER = "(\d+)"/) || [])[1];
swVer ? ok("service worker com versão de cache") : bad("sw.js sem VER");
swVer && swVer === appVer ? ok(`versão do app igual à do service worker (${appVer})`) : bad(`APP_VER do index.html (${appVer}) diferente do VER do sw.js (${swVer}): suba os dois juntos`);
try { new Function(fs.readFileSync(path.join(site, "extra.js"), "utf8")); ok("extra.js sem erro de sintaxe"); } catch (e) { bad("extra.js com erro de sintaxe: " + e.message); }
try { new Function(sw); ok("sw.js sem erro de sintaxe"); } catch (e) { bad("sw.js com erro de sintaxe: " + e.message); }

console.log(fail ? `\n${fail} problema(s).` : "\nTudo certo.");
process.exit(fail ? 1 : 0);
