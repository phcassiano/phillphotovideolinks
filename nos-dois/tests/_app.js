// Carrega trechos marcados do app (index.html) para testar no Node, sem navegador.
const fs = require("fs");
const path = require("path");
const SITE = path.join(__dirname, "..", "site");
const html = () => fs.readFileSync(path.join(SITE, "index.html"), "utf8");
function block(name, exportsList) {
  const src = html();
  const a = src.indexOf(`/* @${name}:inicio`), b = src.indexOf(`/* @${name}:fim */`);
  if (a < 0 || b < 0) throw new Error(`bloco @${name} não encontrado no index.html`);
  // eslint-disable-next-line no-new-func
  return new Function(`${src.slice(a, b)}\nreturn {${exportsList.join(",")}};`)();
}
module.exports = { block, html, SITE };
