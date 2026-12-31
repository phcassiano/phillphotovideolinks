(function () {
  var $ = function (x) { return document.getElementById(x); };
  var dados = [];
  var senha = sessionStorage.getItem("cabine:senha") || "";
  function td(t, href) {
    var c = document.createElement("td");
    if (href) { var a = document.createElement("a"); a.href = href; a.target = "_blank"; a.rel = "noopener"; a.textContent = t; c.appendChild(a); } else c.textContent = t;
    return c;
  }
  function carregar() {
    $("erro").textContent = "";
    fetch("/api/leads", { headers: { "X-Senha": senha } }).then(function (r) { return r.json().then(function (j) { return { ok: r.ok, j: j }; }); }).then(function (x) {
      if (!x.ok) { sessionStorage.removeItem("cabine:senha"); $("entrar").classList.remove("oculto"); $("lista").classList.add("oculto"); $("erro").textContent = x.j.erro || "Erro"; return; }
      sessionStorage.setItem("cabine:senha", senha);
      dados = x.j.leads;
      $("entrar").classList.add("oculto");
      $("lista").classList.remove("oculto");
      $("resumo").textContent = dados.length + " cadastro(s)";
      var tb = $("linhas");
      tb.textContent = "";
      dados.forEach(function (l) {
        var tr = document.createElement("tr");
        tr.appendChild(td(new Date(l.quando).toLocaleString("pt-BR")));
        tr.appendChild(td(l.nome));
        var msg = encodeURIComponent("Oi, " + l.nome.split(" ")[0] + "! Aqui é da cabine de fotos" + (l.evento ? " do " + l.evento : "") + ".");
        tr.appendChild(td("+" + l.whatsapp, "https://wa.me/" + l.whatsapp + "?text=" + msg));
        tr.appendChild(l.instagram ? td("@" + l.instagram, "https://instagram.com/" + l.instagram) : td(""));
        tr.appendChild(td(l.evento || ""));
        tr.appendChild(td(l.seguiu ? "tocou" : ""));
        tb.appendChild(tr);
      });
    }).catch(function () { $("erro").textContent = "Sem conexão."; });
  }
  $("entrar").addEventListener("submit", function (e) { e.preventDefault(); senha = $("senha").value; carregar(); });
  $("atualizar").onclick = carregar;
  $("csv").onclick = function () {
    var q = function (s) { return '"' + String(s == null ? "" : s).replace(/"/g, '""') + '"'; };
    var linhas = [["quando", "nome", "whatsapp", "instagram", "evento", "tocou_em_seguir"].join(";")].concat(dados.map(function (l) {
      return [l.quando, l.nome, l.whatsapp, l.instagram, l.evento, l.seguiu ? "sim" : "não"].map(q).join(";");
    }));
    var a = document.createElement("a");
    a.href = URL.createObjectURL(new Blob(["\ufeff" + linhas.join("\r\n")], { type: "text/csv" }));
    a.download = "cadastros-cabine.csv";
    a.click();
  };
  if (senha) carregar();
})();
