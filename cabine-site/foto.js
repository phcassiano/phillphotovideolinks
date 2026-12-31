(function () {
  var id = (location.pathname.match(/\/f\/([A-Za-z0-9]{12})/) || [])[1];
  var $ = function (x) { return document.getElementById(x); };
  function sumiu(t) {
    $("titulo").textContent = "Foto não encontrada";
    $("evento").textContent = t || "";
    $("moldura").classList.add("oculto");
    $("acoes").classList.add("oculto");
  }
  if (!id) return sumiu("O link está incompleto.");

  fetch("/api/foto?id=" + id).then(function (r) { return r.json().then(function (j) { return { ok: r.ok, j: j }; }); }).then(function (x) {
    if (!x.ok) return sumiu(x.j.erro);
    var info = x.j;
    var baixar = "/api/baixar?id=" + id;
    var ver = baixar + "&ver=1";
    if (info.estudio) $("marca").textContent = "Cabine de Fotos · " + info.estudio;
    if (info.gif) { $("titulo").textContent = "Seu GIF da cabine"; $("baixar").textContent = "Baixar GIF"; }
    $("evento").textContent = info.evento || "";
    // GIF: mostra o próprio GIF animado; foto: a prévia leve, e o botão baixa a original.
    $("img").src = info.gif ? ver : "/api/img?id=" + id;
    $("baixar").href = baixar;
    $("baixar").setAttribute("download", info.arquivo);
    if (info.expira) {
      var h = Math.max(1, Math.round((Date.parse(info.expira) - Date.now()) / 3600000));
      $("prazo").textContent = "Salve agora: esta foto é apagada em " + (h >= 23 ? "24 horas" : h + (h === 1 ? " hora" : " horas")) + ".";
    }
    if (info.instagram) {
      $("seguir").href = "https://instagram.com/" + info.instagram;
      $("seguir").textContent = "Siga @" + info.instagram + " no Instagram";
      $("seguir").classList.remove("oculto");
    }
    $("compartilhar").onclick = function () {
      fetch(ver).then(function (r) { return r.blob(); }).then(function (b) {
        var f = new File([b], info.arquivo, { type: b.type });
        if (navigator.canShare && navigator.canShare({ files: [f] })) return navigator.share({ files: [f] });
        location.href = baixar;
      }).catch(function () {});
    };
  }).catch(function () { sumiu("Sem conexão. Tente abrir o link de novo."); });
})();
