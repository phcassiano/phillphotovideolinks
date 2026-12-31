(function () {
  var id = (location.pathname.match(/\/f\/([A-Za-z0-9]{12})/) || [])[1];
  var $ = function (x) { return document.getElementById(x); };
  var chave = "cabine:" + id;
  var info = null;
  var seguiu = false;

  function erro(t) { $("erro").textContent = t || ""; }
  function pronto(r) {
    $("trava").classList.add("oculto");
    $("pronto").classList.remove("oculto");
    $("selo").textContent = r.gif ? "GIF em alta" : "Alta qualidade";
    $("img").src = r.ver;
    $("baixar").href = r.baixar;
    $("baixar").setAttribute("download", r.arquivo);
    if (info && info.instagram) $("perfil").href = "https://instagram.com/" + info.instagram; else $("perfil").classList.add("oculto");
    $("compartilhar").onclick = function () {
      fetch(r.ver).then(function (x) { return x.blob(); }).then(function (b) {
        var f = new File([b], r.arquivo, { type: b.type });
        if (navigator.canShare && navigator.canShare({ files: [f] })) return navigator.share({ files: [f] });
        location.href = r.baixar;
      }).catch(function () {});
    };
  }
  function podeLiberar() { $("liberar").disabled = !(seguiu || !(info && info.instagram)); }

  if (!id) { $("titulo").textContent = "Link incompleto"; $("trava").classList.add("oculto"); return; }

  try { var salvo = JSON.parse(localStorage.getItem(chave) || "null"); } catch (e) { salvo = null; }

  fetch("/api/foto?id=" + id).then(function (r) { return r.json().then(function (j) { return { ok: r.ok, j: j }; }); }).then(function (x) {
    if (!x.ok) { $("titulo").textContent = "Foto não encontrada"; $("evento").textContent = x.j.erro || ""; $("trava").classList.add("oculto"); document.querySelector(".foto").classList.add("oculto"); return; }
    info = x.j;
    if (info.estudio) $("marca").textContent = "Cabine de Fotos · " + info.estudio;
    if (info.gif) $("titulo").textContent = "Seu GIF da cabine";
    $("evento").textContent = info.evento || "";
    $("img").src = "/api/img?id=" + id;
    if (info.instagram) {
      $("seguir").href = "https://instagram.com/" + info.instagram;
      $("seguir").textContent = "Seguir @" + info.instagram;
      $("textoSeguir").textContent = "Siga @" + info.instagram + " no Instagram";
    } else {
      $("seguir").parentNode.parentNode.classList.add("oculto");
      $("n2").textContent = "1";
    }
    if (info.estudio) $("textoAceite").textContent = "Aceito receber minhas fotos e novidades de " + info.estudio + " pelo WhatsApp. Posso pedir para sair quando quiser.";
    if (salvo && salvo.baixar) return pronto(salvo);
    podeLiberar();
  }).catch(function () { $("titulo").textContent = "Sem conexão"; $("evento").textContent = "Tente abrir o link de novo."; });

  $("seguir").addEventListener("click", function () {
    seguiu = true;
    $("n1").classList.add("ok");
    $("n1").textContent = "✓";
    podeLiberar();
  });

  $("form").addEventListener("submit", function (e) {
    e.preventDefault();
    erro("");
    var nome = $("nome").value.trim();
    var zap = $("zap").value.replace(/\D/g, "");
    if (nome.length < 2) return erro("Escreva o seu nome.");
    if (zap.length < 10) return erro("Confira o WhatsApp com DDD.");
    if (!$("aceite").checked) return erro("Marque o aceite para continuar.");
    $("liberar").disabled = true;
    $("liberar").textContent = "Liberando…";
    fetch("/api/liberar", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ id: id, nome: nome, whatsapp: zap, instagram: $("ig").value, aceite: true, seguiu: seguiu }),
    }).then(function (r) { return r.json().then(function (j) { return { ok: r.ok, j: j }; }); }).then(function (x) {
      if (!x.ok) throw new Error(x.j.erro || "Não deu certo. Tente de novo.");
      try { localStorage.setItem(chave, JSON.stringify(x.j)); } catch (e) {}
      pronto(x.j);
    }).catch(function (err) {
      erro(err.message || "Sem conexão. Tente de novo.");
      $("liberar").textContent = "Liberar minha foto";
      podeLiberar();
    });
  });
})();
