// Nós Dois: partes carregadas só quando alguém abre (retrospectiva, livro, família, cofre e demonstração).
// Usa as funções e o estado globais do index.html. Não rode sozinho.

/* ----- Retrospectiva: slides desenhados em canvas ----- */
function retroSlides(d){
  const s = [{type:"cover"}];
  if(d.both) s.push({type:"num", eyebrow:"Pergunta do dia", n:d.both, label: d.both === 1 ? "dia em que os dois responderam" : "dias em que os dois responderam", extra: d.sint ? `🫶 ${pl(d.sint,"vez","vezes")} vocês pensaram igual` : "Cada resposta, um pedacinho de vocês."});
  const tt = d.tasks.a + d.tasks.b; if(tt) s.push({type:"versus", eyebrow:"A casa", n:tt, label: tt === 1 ? "tarefa feita" : "tarefas feitas"});
  const th = d.th.a + d.th.b; if(th) s.push({type:"num", eyebrow:"Gratidão", n:th, label: th === 1 ? "obrigado trocado" : "obrigados trocados", extra:"❤ Reconhecer também é cuidar."});
  const duo = [[d.polls, d.polls === 1 ? "decisão combinada" : "decisões combinadas"], [d.dates, d.dates === 1 ? "encontro a dois" : "encontros a dois"]].filter(([n]) => n > 0);
  if(duo.length) s.push({type:"duo", eyebrow:"Juntos", items:duo});
  if(d.word) s.push({type:"word", eyebrow:"A palavra do mês"});
  if(d.medals.length) s.push({type:"medals", eyebrow:"Desafios"});
  s.push({type:"end"});
  return s;
}
function rr(ctx, x, y, w, h, r){ ctx.beginPath(); ctx.moveTo(x + r, y); ctx.arcTo(x + w, y, x + w, y + h, r); ctx.arcTo(x + w, y + h, x, y + h, r); ctx.arcTo(x, y + h, x, y, r); ctx.arcTo(x, y, x + w, y, r); ctx.closePath(); }
function wrapLines(ctx, text, maxW){ const words = String(text).split(" "), lines = []; let cur = "";
  words.forEach(w => { const tryL = cur ? cur + " " + w : w; if(ctx.measureText(tryL).width > maxW && cur){ lines.push(cur); cur = w; } else cur = tryL; }); if(cur) lines.push(cur); return lines; }
function drawRetro(ctx, d, sl, idx, total, lt, exporting){
  const W = 1080, H = 1920, e = x => 1 - Math.pow(1 - Math.min(1, Math.max(0, x)), 3), dark = sl.type === "cover" || sl.type === "end";
  const g = ctx.createLinearGradient(0, 0, W, H);
  if(dark){ g.addColorStop(0, "#16846B"); g.addColorStop(1, "#0B4F40"); } else { g.addColorStop(0, "#CFEBDF"); g.addColorStop(.5, "#EEF6F2"); g.addColorStop(1, "#FBDCC9"); }
  ctx.fillStyle = g; ctx.fillRect(0, 0, W, H);
  const blob = (x, y, r, c) => { const rg = ctx.createRadialGradient(x, y, 0, x, y, r); rg.addColorStop(0, c); rg.addColorStop(1, "rgba(255,255,255,0)"); ctx.fillStyle = rg; ctx.fillRect(x - r, y - r, r * 2, r * 2); };
  blob(160 + Math.sin(lt * .6) * 60, 300, 420, dark ? "rgba(95,212,182,.35)" : "rgba(159,224,198,.7)"); blob(920, 1600 + Math.cos(lt * .5) * 60, 480, dark ? "rgba(255,195,166,.25)" : "rgba(255,195,166,.7)");
  if(!exporting) for(let i = 0; i < total; i++){ const bw = (W - 96) / total, x = 48 + i * bw, w = bw - 10, f = i < idx ? 1 : i === idx ? Math.min(1, lt / SLIDE_S) : 0;
    ctx.fillStyle = dark ? "rgba(255,255,255,.3)" : "rgba(31,43,40,.15)"; rr(ctx, x, 56, w, 8, 4); ctx.fill(); if(f > 0){ ctx.fillStyle = dark ? "#FFFFFF" : "#13785F"; rr(ctx, x, 56, Math.max(8, w * f), 8, 4); ctx.fill(); } }
  const fg = dark ? "#F4FBF8" : "#1F2B28", sub = dark ? "#D7F0E7" : "#4C5C57", acc = dark ? "#FFC3A6" : "#13785F", coral = dark ? "#FFC3A6" : "#C24A2A";
  ctx.textAlign = "center"; ctx.textBaseline = "alphabetic";
  const text = (s, y, size, weight, color, delay = 0, maxW = 920) => { const a = e((lt - delay) / .6); ctx.globalAlpha = a; ctx.fillStyle = color; ctx.font = `${weight} ${size}px Poppins, Inter, system-ui, sans-serif`;
    const lines = wrapLines(ctx, s, maxW); lines.forEach((l, i) => ctx.fillText(l, W / 2, y + i * size * 1.15 + (1 - a) * 50)); ctx.globalAlpha = 1; return lines.length; };
  const count = (n, delay = .3) => Math.round(n * e((lt - delay) / 1.4));
  const rings = (cx, cy, r, w, a) => { ctx.globalAlpha = a; ctx.lineWidth = w; ctx.strokeStyle = "#FFFFFF"; ctx.beginPath(); ctx.arc(cx - r * .54, cy, r, 0, Math.PI * 2); ctx.stroke(); ctx.strokeStyle = "#FFC3A6"; ctx.beginPath(); ctx.arc(cx + r * .54, cy, r, 0, Math.PI * 2); ctx.stroke(); ctx.globalAlpha = 1; };
  const A = nameOf("a"), B = nameOf("b");
  if(sl.type === "cover"){
    rings(W / 2, 620, 120 * (.85 + .15 * e(lt / .8)), 34, e(lt / .6));
    text("O nosso", 930, 70, 600, sub, .3); text(cap1(d.mon), 1090, 160, 700, acc, .5); text(`${A} & ${B}`, 1240, 56, 600, fg, .8); text(String(d.year), 1330, 40, 500, sub, 1);
  } else if(sl.type === "num"){
    text(sl.eyebrow.toUpperCase(), 520, 40, 700, acc, 0); text(nf(count(sl.n)), 960, 300, 700, fg, .1); const nl = text(sl.label, 1100, 60, 600, fg, .5, 860); text(sl.extra, 1150 + nl * 70, 46, 500, coral, 1, 860);
  } else if(sl.type === "versus"){
    text(sl.eyebrow.toUpperCase(), 460, 40, 700, acc, 0); text(nf(count(sl.n)), 820, 280, 700, fg, .1); text(sl.label, 930, 58, 600, fg, .4);
    const max = Math.max(1, d.tasks.a, d.tasks.b);
    [["a", A, "#2BB592", 1130], ["b", B, "#F2785C", 1310]].forEach(([s, name, col, y], i) => { const a = e((lt - .8 - i * .2) / .6);
      ctx.globalAlpha = a; ctx.textAlign = "left"; ctx.fillStyle = fg; ctx.font = `600 46px Poppins, Inter, sans-serif`; ctx.fillText(name, 110, y);
      ctx.textAlign = "right"; ctx.fillText(nf(count(d.tasks[s], .8)), 970, y); ctx.textAlign = "center";
      ctx.fillStyle = "rgba(31,43,40,.12)"; rr(ctx, 110, y + 26, 860, 34, 17); ctx.fill(); ctx.fillStyle = col; rr(ctx, 110, y + 26, Math.max(34, 860 * d.tasks[s] / max * e((lt - 1) / 1.2)), 34, 17); ctx.fill(); ctx.globalAlpha = 1; });
    const win = d.tasks.a === d.tasks.b ? "Empate perfeito 🤝" : `Quem mais fez: ${d.tasks.a > d.tasks.b ? A : B} 💪`; text(win, 1560, 50, 600, coral, 1.8);
  } else if(sl.type === "duo"){
    text(sl.eyebrow.toUpperCase(), 440, 40, 700, acc, 0);
    sl.items.forEach(([n, l], i) => { text(nf(count(n, .2 + i * .4)), 820 + i * 480, 240, 700, fg, .2 + i * .4); text(l, 920 + i * 480, 54, 600, i ? coral : acc, .5 + i * .4); });
  } else if(sl.type === "word"){
    text(sl.eyebrow.toUpperCase(), 620, 40, 700, acc, 0);
    ctx.font = `700 180px Poppins, sans-serif`; const size = Math.min(180, Math.floor(180 * 900 / Math.max(1, ctx.measureText(`“${d.word}”`).width)));
    text(`“${d.word}”`, 1000, size, 700, fg, .3, 2000); text("a mais repetida nas respostas de vocês", 1160, 48, 500, sub, .8, 820);
  } else if(sl.type === "medals"){
    text(sl.eyebrow.toUpperCase(), 460, 40, 700, acc, 0); text("Missões cumpridas a dois", 560, 58, 600, fg, .2);
    d.medals.slice(0, 3).forEach((m, i) => { text(m.medal[0], 860 + i * 300, 150, 400, fg, .5 + i * .3); text(`${m.def.title} · ${m.medal[1]}`, 940 + i * 300, 44, 600, sub, .6 + i * .3); });
  } else {
    rings(W / 2, 520, 90, 26, e(lt / .6));
    text("Um mês de nós dois.", 860, 92, 700, fg, .2, 900); text("E o próximo começa agora.", 1120, 50, 500, sub, .7);
    text("Feito com Nós Dois", 1560, 44, 600, acc, 1.1); text("nos-dois.phillcassiano.com", 1640, 42, 600, sub, 1.3);
  }
}
function openRetro(m){
  const d = retroData(m); if(!retroHasData(d)){ toast(`Ainda não há o que mostrar de ${monthOnly(m)}. Usem o app juntos e voltem depois!`); return; }
  retro = {d, slides:retroSlides(d), i:0, t0:performance.now()};
  const box = document.getElementById("retro"); box.hidden = false;
  try{ document.fonts.load("700 100px Poppins"); }catch(e){}
  cancelAnimationFrame(retro.raf || 0); tickRetro(); chime("win");
}
function tickRetro(){
  if(!retro) return;
  let lt = (performance.now() - retro.t0) / 1000;
  if(lt > SLIDE_S && retro.i < retro.slides.length - 1){ retro.i++; retro.t0 = performance.now(); lt = 0; }
  if(reduceMotion()) lt = Math.max(lt, 3);
  const cv = document.getElementById("retroCv"); drawRetro(cv.getContext("2d"), retro.d, retro.slides[retro.i], retro.i, retro.slides.length, Math.min(lt, SLIDE_S));
  retro.raf = requestAnimationFrame(tickRetro);
}
function closeRetro(){ if(retro) cancelAnimationFrame(retro.raf); retro = null; document.getElementById("retro").hidden = true; }
function stepRetro(k){ if(!retro) return; retro.i = Math.max(0, Math.min(retro.slides.length - 1, retro.i + k)); retro.t0 = performance.now(); }
async function shareRetro(){
  if(!retro) return;
  const c = document.createElement("canvas"); c.width = 1080; c.height = 1920;
  drawRetro(c.getContext("2d"), retro.d, retro.slides[retro.i], retro.i, retro.slides.length, 99, true);
  const blob = await new Promise(r => c.toBlob(r, "image/png")); if(!blob){ toast("Não deu para gerar a imagem."); return; }
  const file = new File([blob], `nos-dois-${retro.d.m}-${retro.i + 1}.png`, {type:"image/png"});
  try{ if(navigator.canShare && navigator.canShare({files:[file]})){ await navigator.share({files:[file], title:"O nosso mês", text:"A retrospectiva do nosso mês no Nós Dois 💚"}); return; } }
  catch(e){ if(e && e.name === "AbortError") return; }
  const a = document.createElement("a"); a.href = URL.createObjectURL(blob); a.download = file.name; document.body.appendChild(a); a.click();
  setTimeout(() => { URL.revokeObjectURL(a.href); a.remove(); }, 800); toast("Imagem salva. É só postar nos stories!");
}

/* ----- Livro do casal ----- */
function bookHtml(){
  const e = esc, c = C() || {}, A = nameOf("a"), B = nameOf("b"), t = today();
  const days = c.start ? diff(c.start, t) : 0;
  const both = [...new Set(Object.values(S.answers).map(a => a.date))].filter(bothDone).sort().reverse();
  const sint = new Set(sintoniaDays());
  const photo = s => { const p = safeImg(photoOf(s)); return p ? `<img class="ph" src="${e(p)}" alt="">` : `<div class="ph ini">${e(initial(s))}</div>`; };
  const done = s => Object.values(S.tasks).reduce((n, x) => n + ((x.done && x.doneBy === s) ? 1 : 0) + (x.log || []).filter(l => l.by === s).length, 0);
  const polls = Object.values(S.polls).filter(q => q.votes && q.votes.a != null && q.votes.a === q.votes.b);
  const answers = [...both.filter(d => sint.has(d)), ...both.filter(d => !sint.has(d))].slice(0, 60).sort().reverse();
  const recs = ["a","b"].map(s => [s, S.meta["recado_" + s]]).filter(([, r]) => r && r.text);
  const dates = Object.values(S.dates).sort((x, y) => x.date < y.date ? -1 : 1);
  const kids = Object.entries(S.kids);
  const medals = chFinished().map(ch => ({def:chDef(ch.k), m:medalOf(chDays(ch).filter(d => chDayDone(ch, d)).length), start:ch.start}));
  return `<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Livro de ${e(A)} & ${e(B)}</title>
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Poppins:wght@500;600;700&family=Inter:wght@400;500;600&display=swap">
<style>
@page{size:A5;margin:14mm}
*{box-sizing:border-box}body{margin:0;font:12.5pt/1.55 Inter,system-ui,sans-serif;color:#1F2B28;background:#EAF4EF}
.bar{position:sticky;top:0;display:flex;gap:10px;justify-content:center;padding:12px;background:#14201D;z-index:2}
.bar button{font:600 15px Inter,sans-serif;border:0;border-radius:999px;padding:12px 22px;background:#2BB592;color:#06231B}
.page{background:#FFFFFF;max-width:148mm;margin:14px auto;padding:16mm 14mm;break-after:page;page-break-after:always;border-radius:6px}
.cover{background:linear-gradient(150deg,#16846B,#0B4F40);color:#F4FBF8;text-align:center;min-height:190mm;display:flex;flex-direction:column;justify-content:center;gap:10mm}
h1,h2{font-family:Poppins,sans-serif;margin:0;letter-spacing:-.02em}h1{font-size:30pt;line-height:1.05}h2{font-size:17pt;margin-bottom:6mm;color:#13785F}
.sub{opacity:.85}.phs{display:flex;justify-content:center;gap:6mm}.ph{width:28mm;height:28mm;border-radius:50%;object-fit:cover;border:3px solid #FFC3A6}
.ini{display:grid;place-items:center;background:#FFC3A6;color:#0B4F40;font:700 18pt Poppins,sans-serif}
.nums{display:grid;grid-template-columns:1fr 1fr;gap:4mm}.n{background:#EEF6F2;border-radius:4mm;padding:4mm}.n b{display:block;font:700 18pt Poppins,sans-serif;color:#13785F}.n span{font-size:10pt;color:#4C5C57}
.q{break-inside:avoid;margin:0 0 6mm;padding-bottom:4mm;border-bottom:1px solid #DCE9E3}.q .d{font-size:9pt;color:#5E6E69}.q .t{font-weight:600;margin:1mm 0}.q p{margin:1mm 0}.tag{display:inline-block;font-size:8.5pt;font-weight:700;color:#C24A2A;background:#FCE5D8;border-radius:99px;padding:0 6px}
.who{font-weight:600;color:#13785F}.rec{font:500 14pt Poppins,sans-serif;background:#FFF4EE;border-radius:4mm;padding:5mm;margin-bottom:4mm}
ul{padding-left:5mm}li{margin-bottom:1.5mm}.end{text-align:center;color:#4C5C57}
@media print{body{background:#fff}.bar{display:none}.page{margin:0;max-width:none;border-radius:0;padding:0}.cover{min-height:180mm;padding:10mm}}
</style></head><body>
<div class="bar"><button onclick="window.print()">Salvar em PDF / Imprimir</button></div>
<section class="page cover"><div class="phs">${photo("a")}${photo("b")}</div><h1>${e(A)} & ${e(B)}</h1>
<div class="sub">${c.start ? `Juntos desde ${e(fmt(c.start, {day:"numeric", month:"long", year:"numeric"}))}` : ""}</div><div class="sub">O livro de nós dois · ${e(fmt(t, {month:"long", year:"numeric"}))}</div></section>
<section class="page"><h2>Os nossos números</h2><div class="nums">
<div class="n"><b>${nf(days)}</b><span>dias juntos</span></div><div class="n"><b>${nf(both.length)}</b><span>perguntas respondidas pelos dois</span></div>
<div class="n"><b>${nf(sint.size)}</b><span>vezes que pensamos igual</span></div><div class="n"><b>${nf(polls.length)}</b><span>decisões combinadas</span></div>
<div class="n"><b>${nf(done("a"))}</b><span>tarefas feitas por ${e(A)}</span></div><div class="n"><b>${nf(done("b"))}</b><span>tarefas feitas por ${e(B)}</span></div>
<div class="n"><b>${nf(Object.values(S.dates).filter(d => d.type === "encontro").length)}</b><span>encontros a dois</span></div><div class="n"><b>${nf(Object.values(S.wishes).filter(w => w.got).length)}</b><span>desejos realizados</span></div>
</div></section>
${answers.length ? `<section class="page"><h2>As nossas respostas</h2>${answers.map(d => { const a = ans(d, "a"), b = ans(d, "b");
  return `<div class="q"><div class="d">${e(fmt(d, {day:"numeric", month:"long", year:"numeric"}))} ${sint.has(d) ? `<span class="tag">🫶 pensamos igual</span>` : ""}</div><div class="t">${e(a.q || b.q || "")}</div><p><span class="who">${e(A)}:</span> ${e(a.text)}</p><p><span class="who">${e(B)}:</span> ${e(b.text)}</p></div>`; }).join("")}</section>` : ""}
${recs.length ? `<section class="page"><h2>Recados na tela</h2>${recs.map(([s, r]) => `<div class="rec">“${e(r.text)}”<div class="d" style="font:400 10pt Inter,sans-serif;color:#5E6E69;margin-top:2mm">— ${e(nameOf(s))}</div></div>`).join("")}</section>` : ""}
${dates.length ? `<section class="page"><h2>As nossas datas</h2><ul>${dates.map(d => `<li><b>${e(fmt(d.date, {day:"numeric", month:"long", year: d.yearly ? undefined : "numeric"}))}</b> · ${e(d.title)}</li>`).join("")}</ul></section>` : ""}
${kids.length ? `<section class="page"><h2>A nossa família</h2>${kids.map(([id, k]) => { const js = Object.values(S.journal).filter(j => j.kidId === id).sort((x, y) => x.date < y.date ? -1 : 1);
  return `<div class="q"><div class="t" style="font:600 14pt Poppins,sans-serif">${e(k.name)}</div><div class="d">Nasceu em ${e(fmt(k.birth, {day:"numeric", month:"long", year:"numeric"}))}</div>${js.length ? `<ul>${js.map(j => `<li><b>${e(fmt(j.date, {day:"numeric", month:"short", year:"numeric"}))}</b> · ${e(j.text)}</li>`).join("")}</ul>` : ""}</div>`; }).join("")}</section>` : ""}
${medals.length ? `<section class="page"><h2>Desafios cumpridos</h2><ul>${medals.map(m => `<li>${m.m[0]} <b>${e(m.def.title)}</b> · ${e(m.m[1])} · ${e(fmt(m.start, {month:"long", year:"numeric"}))}</li>`).join("")}</ul></section>` : ""}
<section class="page end"><h2>Continua…</h2><p>Esta história ainda está sendo escrita, um dia de cada vez.</p><p style="font-size:9pt;margin-top:12mm">Feito com Nós Dois</p></section>
</body></html>`;
}
function makeBook(){
  const url = URL.createObjectURL(new Blob([bookHtml()], {type:"text/html"}));
  const a = document.createElement("a"); a.href = url; a.target = "_blank"; a.rel = "noopener"; document.body.appendChild(a); a.click();
  setTimeout(() => { a.remove(); URL.revokeObjectURL(url); }, 60000); burst("confetti", 40); toast("O livro abriu numa nova aba 📖");
}

/* ----- Família (tela) ----- */
function familia(){
  const c = C(); const sts = stages();
  const parts = [];
  if(!sts.length || (sts.length===1 && sts[0]==="nao")){
    parts.push(`<section class="card stack"><h3>Filhos não estão nos planos agora?</h3><p class="muted">Tudo bem. Se isso mudar, ou se vocês quiserem conversar sobre o assunto, ativem uma das opções abaixo.</p>
      <div class="seg">${["planejando","esperando","temos"].map(k=>`<button class="btn sm ghost" data-act="addStage" data-v="${k}">${STAGES[k]}</button>`).join("")}</div></section>`);
  }
  if(hasStage("esperando")) parts.push(pregnancySection());
  if(hasStage("temos")) parts.push(kidsSection());
  if(hasStage("temos") && youngKids().length) parts.push(routineSection());
  if(hasStage("planejando")) parts.push(planningSection());
  if(hasStage("planejando") || hasStage("esperando")) parts.push(namesSection());
  if(hasStage("temos")){
    const kt = Object.values(S.tasks).filter(t=>t.cat==="Filhos" && !t.done);
    const ca = kt.filter(t=>t.who==="a").length, cb = kt.filter(t=>t.who==="b").length, cx = kt.filter(t=>t.who==="ambos").length;
    parts.push(`<div class="section"><div class="row"><h2>Cuidados divididos</h2></div>
      <section class="card stack">
        <p class="small muted">Tarefas abertas na categoria Filhos: levar e buscar, consultas, vacinas, reuniões da escola.</p>
        <div class="row num" style="gap:14px;flex-wrap:wrap"><span class="row" style="gap:6px">${avatar("a","sm")} ${ca}</span><span class="row" style="gap:6px">${avatar("b","sm")} ${cb}</span><span class="row" style="gap:6px">${pair(true)} ${cx}</span></div>
        <div class="row" style="gap:8px;flex-wrap:wrap"><button class="btn sm" data-act="newTask" data-cat="Filhos">${ic("plus")} Tarefa dos filhos</button><button class="btn sm ghost" data-act="go" data-v="tarefas">Ver tarefas</button></div>
      </section></div>`);
    const ldn = lastDateNight(); const since = ldn ? diff(ldn,today()) : null;
    parts.push(`<div class="section"><div class="row"><h2>Momento a dois</h2></div><section class="card stack">
      <p>${since===null ? "Vocês ainda não registraram um encontro só dos dois." : since===0 ? "Hoje é dia de encontro a dois." : `Último encontro só de vocês: há ${pl(since,"dia","dias")}.`}</p>
      <p class="small muted">Com filhos, o casal precisa de tempo marcado na agenda. Uma noite por mês já faz diferença.</p>
      <div class="row" style="gap:8px;flex-wrap:wrap"><button class="btn sm" data-act="newDate" data-type="encontro">${ic("cal")} Marcar encontro</button><button class="btn sm ghost" data-act="go" data-v="ideias">Ideias</button></div>
    </section></div>`);
  }
  return `
  <div class="top"><div><h1>Nossa <em class="acc">família</em></h1><p class="sub">${sts.filter(s=>s!=="nao").map(s=>STAGES[s]).join(" · ") || "Do jeito de vocês"}</p></div>
    <button class="iconbtn" data-act="go" data-v="ajustes" aria-label="Mudar fase da família">${ic("gear")}</button></div>
  <div class="stack" style="gap:0">${parts.join("")}</div>`;
}
function pregnancySection(){
  const c = C(); const pg = pregnancy();
  if(!pg) return `<section class="hero stack"><span class="eyebrow">Esperando um bebê</span><h2>Quando o bebê deve chegar?</h2>
    <form class="inline" data-form="setDue">${dateIn({id:"dueIn", name:"due", required:true, min:today(), label:"Data prevista do parto"})}<button class="btn" type="submit">Salvar</button></form>
    <p class="small muted">Com a data prevista, o app mostra a semana da gestação e a contagem regressiva.</p></section>`;
  const cons = upcoming().filter(e=>e.type==="consulta" && !e.auto).slice(0,3);
  const enx = Object.entries(S.lists).find(([,l])=>l.title===TEMPLATES.enxoval.title);
  let enxTxt = ""; if(enx){ const its = Object.values(S.items).filter(i=>i.listId===enx[0]); enxTxt = `${its.filter(i=>i.done).length} de ${its.length} itens`; }
  return `<section class="hero stack" style="gap:12px">
    <div class="row between"><span class="eyebrow">Esperando um bebê</span><span class="tag acc">${pg.tri}</span></div>
    <div class="week"><span class="big num">Semana ${Math.min(pg.w,42)}</span><span class="muted num">+ ${pl(pg.d,"dia","dias")}</span></div>
    <p>Do tamanho de <b>${pg.fruit}</b>, mais ou menos.</p>
    <div class="bar" role="img" aria-label="${Math.round(pg.pct)}% da gestação"><i class="fx" style="width:${pg.pct}%"></i></div>
    <div class="row between small muted num"><span>${pg.left>=0?`Faltam ${pl(pg.left,"dia","dias")}`:`Passou ${pl(-pg.left,"dia","dias")} da data`}</span><span>Previsão: ${fmt(c.dueDate)}</span></div>
  </section>
  <div class="grid2" style="margin-top:12px">
    <button class="tile" data-act="newDate" data-type="consulta"><span class="ic">${ic("cal")}${ic("plus")}</span><span class="eyebrow">Consultas</span><b>${cons[0]?esc(cons[0].title):"Nenhuma marcada"}</b><span class="small muted">${cons[0]?inDaysText(cons[0].inDays):"Marcar consulta"}</span></button>
    <button class="tile" data-act="${enx?"openList":"tpl"}" data-id="${enx?enx[0]:""}" data-v="enxoval"><span class="ic">${ic("baby")}${ic("chev")}</span><span class="eyebrow">Enxoval</span><b>${enx?enxTxt:"Criar lista"}</b><span class="small muted">${enx?"Ver lista":"Com itens sugeridos"}</span></button>
  </div>`;
}

/* ----- Família (seções) ----- */
function routineSection(){
  const nw = nightWho(); const t = today();
  const logs = Object.entries(S.logs).map(([id,l])=>({...l,id})).filter(l=>l.at && isoOf(new Date(l.at))===t).sort((a,b)=>a.at<b.at?1:-1);
  const last = k => logs.find(l=>l.type===k);
  const count = (k,s) => logs.filter(l=>l.type===k && (!s || l.by===s)).length;
  const ago = iso => { const m = Math.round((Date.now()-new Date(iso))/60000); return m<60 ? `há ${m} min` : `há ${Math.floor(m/60)}h${pad(m%60)}`; };
  return `<div class="section"><div class="row"><h2>Rotina do bebê</h2></div>
    <section class="hero stack" style="gap:10px">
      <div class="row between"><span class="eyebrow row" style="gap:6px">${ic("moon")} Plantão desta noite</span>${nw?`<span class="tag acc">alterna todo dia</span>`:""}</div>
      ${nw ? `<div class="row" style="gap:10px">${avatar(nw)}<div class="grow"><b style="font-size:18px">${nw===me?"Você":esc(nameOf(nw))}</b><p class="small muted">${nw===me?`Amanhã é a vez de ${esc(nameOf(other(me)))}.`:"Amanhã é a sua vez."} Quem está de plantão acorda primeiro; o outro dorme.</p></div></div>
        <div class="row" style="gap:8px;flex-wrap:wrap"><button class="btn sm ghost" data-act="swapNight">Trocar hoje</button></div>`
      : `<p class="small">Combinem quem acorda à noite. O app alterna todo dia e lembra de quem é a vez.</p><div class="row" style="gap:8px;flex-wrap:wrap">${["a","b"].map(s=>`<button class="btn sm ${s===me?"":"ghost"}" data-act="startNight" data-s="${s}">Hoje: ${s===me?"eu":esc(nameOf(s))}</button>`).join("")}</div>`}
    </section>
    <section class="card stack">
      <span class="eyebrow">Registrar agora</span>
      <div class="logbtns">${Object.entries(LOG_TYPES).map(([k,[l,i]])=>`<button data-act="logBaby" data-v="${k}">${ic(i)}<span>${l}</span></button>`).join("")}</div>
      <div class="stack" style="gap:4px">${Object.entries(LOG_TYPES).filter(([k])=>count(k)).map(([k,[l]])=>{ const x = last(k); return `<div class="row between small num"><span><b>${l}</b>: ${count(k)} hoje (${esc(nameOf("a"))} ${count(k,"a")} · ${esc(nameOf("b"))} ${count(k,"b")})</span><span class="muted">última ${hhmm(x.at)}, ${ago(x.at)}</span></div>`; }).join("") || `<p class="small muted">Toque num botão para registrar. Os dois veem na hora quem fez e há quanto tempo.</p>`}</div>
      ${logs.length ? `<details><summary>Registros de hoje (${logs.length})</summary><div style="margin-top:8px">${logs.slice(0,12).map(l=>`<div class="namerow"><span class="grow small num">${hhmm(l.at)} · ${LOG_TYPES[l.type]?LOG_TYPES[l.type][0]:esc(l.type)} · ${esc(label(l.by))}</span><button class="hbtn" data-act="delLog" data-id="${l.id}" aria-label="Apagar registro">${ic("trash")}</button></div>`).join("")}</div></details>` : ""}
    </section></div>`;
}
function kidsSection(){
  const ks = Object.entries(S.kids).sort((a,b)=>a[1].birth<b[1].birth?-1:1);
  return `<div class="section"><div class="row"><h2>Filhos</h2><button class="btn sm ghost" data-act="newKid">${ic("plus")} Adicionar</button></div>
    ${ks.length ? `<div class="card stack">${ks.map(([id,k],i)=>{ const born = diff(k.birth,today())>=0; const n = born ? nextYearly(k.birth) : null;
        const notes = Object.values(S.journal).filter(j=>j.kidId===id).length;
        return `${i?'<div class="hr"></div>':""}<button class="kid" data-act="openKid" data-id="${id}"><span class="ini">${esc((k.name[0]||"?").toUpperCase())}</span>
          <span class="grow"><b style="font-size:16px">${esc(k.name)}</b><br><span class="small muted">${esc(ageText(k.birth))}${n?` · aniversário ${n.inDays===0?"hoje!":inDaysText(n.inDays).toLowerCase()}`:""}</span><br><span class="small muted">${pl(notes,"marco registrado","marcos registrados")}</span></span>${ic("chev")}</button>`; }).join("")}</div>`
      : `<div class="card empty"><p>Adicionem os filhos para acompanhar idade, aniversários e os primeiros marcos.</p><button class="btn sm" data-act="newKid">${ic("plus")} Adicionar filho(a)</button></div>`}
  </div>`;
}
function planningSection(){
  const c = C(); const talks = S.meta.talks || {}; const done = TALKS.filter(([k])=>talks[k]).length;
  const g = c.goal || {}; const pct = g.target ? Math.min(100, (g.saved||0)/g.target*100) : 0;
  return `<div class="section"><div class="row"><h2>Antes de aumentar a família</h2><span class="small muted num">${done}/${TALKS.length}</span></div>
    <section class="card" style="padding-block:4px">${TALKS.map(([k,l])=>`<div class="task ${talks[k]?"done":""}"><button class="chk ${talks[k]?"on":""}" data-act="toggleTalk" data-v="${k}" aria-label="${talks[k]?"Desmarcar":"Marcar como conversado"}: ${esc(l)}">${ic("tick")}</button><div class="grow"><div class="t">${esc(l)}</div></div></div>`).join("")}</section>
    <p class="small muted">Marquem quando já tiverem conversado sobre cada tema. Não precisa ter resposta definitiva.</p>
  </div>
  <div class="section"><div class="row"><h2>Reserva para o bebê</h2><button class="btn sm ghost" data-act="editGoal">${ic("pencil")} ${g.target?"Atualizar":"Definir meta"}</button></div>
    <section class="card stack">${g.target ? `<div class="row between num"><b style="font-family:var(--display);font-size:24px;font-weight:500">${money(g.saved)}</b><span class="muted">de ${money(g.target)}</span></div><div class="bar"><i class="fx" style="width:${pct}%"></i></div><span class="small muted num">${Math.round(pct)}% guardado</span>`
      : `<p class="muted">Definam quanto querem guardar para os primeiros meses: enxoval, consultas e a licença.</p>`}</section>
  </div>`;
}
function namesSection(){
  const ns = Object.entries(S.names).map(([id,n])=>({...n,id,match:!!(n.likes&&n.likes.a&&n.likes.b)})).sort((a,b)=>(b.match-a.match)||((a.at||"")<(b.at||"")?-1:1));
  const matches = ns.filter(n=>n.match).length;
  return `<div class="section"><div class="row"><h2>Nomes</h2>${matches?`<span class="tag ok">${pl(matches,"combinação","combinações")}</span>`:""}</div>
    <section class="card stack">
      <p class="small muted">Cada um curte os nomes de que gosta. Quando os dois curtem o mesmo, vira uma combinação.</p>
      <form class="inline" data-form="addName"><input type="text" id="newName" name="name" required maxlength="40" placeholder="Sugerir um nome" aria-label="Sugerir um nome"><button class="btn" type="submit" aria-label="Adicionar nome">${ic("plus")}</button></form>
      <div>${ns.length ? ns.map(n=>`<div class="namerow"><span class="n">${esc(n.name)}</span>${n.match?`<span class="tag ok">Combinou</span>`:""}
        ${["a","b"].map(s=>`<button class="hbtn ${s} ${n.likes&&n.likes[s]?"on":""}" ${s===me?`data-act="likeName" data-id="${n.id}"`:"disabled"} aria-label="${s===me?(n.likes&&n.likes[s]?"Descurtir":"Curtir"):`${esc(nameOf(s))} ${n.likes&&n.likes[s]?"curtiu":"ainda não curtiu"}`} ${esc(n.name)}" aria-pressed="${!!(n.likes&&n.likes[s])}">${ic("heart")}</button>`).join("")}
        <button class="hbtn" data-act="delName" data-id="${n.id}" aria-label="Remover ${esc(n.name)}">${ic("trash")}</button></div>`).join("")
        : `<div class="empty"><p>Nenhum nome ainda.</p></div>`}</div>
    </section></div>`;
}

/* ----- Cofre (tela) ----- */
let vaultShowCode = null;
function cofre(){
  const pn = nameOf(other(me)); const meta = S.meta.vault;
  if(!meta) return `${topBack("Cofre", "Documentos que só vocês dois veem")}
    <section class="card stack"><p class="muted">Guardem aqui o que não pode se perder: documentos, senhas, números importantes.</p><button class="btn block" data-act="vaultIntro">Ativar</button></section>`;
  if(!lsGet(vaultSlot())) return `${topBack("Cofre", "Documentos que só vocês dois veem")}
    <form class="card stack" data-form="vaultUnlock"><h3>Abrir o cofre neste celular</h3><p class="small muted">Digite o código do cofre. ${meta.by===me?"É o código que apareceu quando você ativou.":`Peça para ${esc(pn)}: apareceu quando o cofre foi ativado.`}</p>
      <input type="text" id="vaultCode" name="code" required autocomplete="off" autocapitalize="characters" placeholder="ABCD-EFGH-…" style="text-transform:uppercase;letter-spacing:.06em">
      <button class="btn block" type="submit">Abrir</button></form>`;
  if(!vaultKey){ loadVaultKey().then(()=>decryptVault()); }
  else decryptVault();
  const items = Object.entries(S.vault).map(([id,it])=>({id, it, plain: vaultPlain[id+":"+it.iv]})).sort((a,b)=>(a.it.at||"")<(b.it.at||"")?1:-1);
  return `${topBack("Cofre", "Cifrado neste celular. Nem o servidor consegue ler.")}
  <div class="stack">${items.length ? items.map(({id,it,plain})=>{ const img = plain && safeImg(plain.photo);
    return `<section class="card stack" style="gap:8px"><div class="row between"><b style="font-size:16px">${plain?esc(plain.title||"Sem título"):"Abrindo…"}</b><button class="hbtn" data-act="delVault" data-id="${id}" aria-label="Apagar item">${ic("trash")}</button></div>${plain&&plain.text?`<p class="small" style="white-space:pre-wrap;overflow-wrap:anywhere">${esc(plain.text)}</p>`:""}${img?`<img class="photo" src="${esc(img)}" alt="Imagem guardada">`:""}<span class="small muted">${esc(label(it.by))} · ${esc(fmt((it.at||new Date().toISOString()).slice(0,10),{day:"numeric",month:"short",year:"numeric"}))}</span></section>`; }).join("")
    : emptyBox("shield","Cofre vazio","Foto do RG, certidões, apólice do seguro, senhas: o que for guardado aqui é cifrado antes de sair do celular.")}</div>
  <button class="btn ghost block" style="margin-top:14px" data-act="vaultLock">${ic("lock")} Trancar neste celular</button>
  <button class="btn fab" data-act="newVault">${ic("plus")} Guardar</button>`;
}

/* ----- Demonstração ----- */
function startDemo(){
  savedReal = {S, mode, me, view};
  mode = "demo"; me = "a"; view = "home"; const t = today();
  const D = blank();
  D.meta.couple = {a:{name:"Lucas"}, b:{name:"Bia"}, start:"2016-03-12", stages:["esperando","temos"], dueDate:addDays(t,128), goal:{target:15000, saved:9200}};
  D.meta.ideas = {i36:true, irede:true};
  D.meta.talks = {};
  D.kids.k1 = {name:"Theo", birth:addDays(t,-(4*365+70))};
  D.journal.j1 = {kidId:"k1", text:"Andou de bicicleta sem rodinha pela primeira vez", date:addDays(t,-9), by:"b"};
  D.journal.j2 = {kidId:"k1", text:"Primeiro dia na escola nova", date:addDays(t,-60), by:"a"};
  /* @demo:inicio — perguntas e respostas da demo, sempre combinando (índice 0 = ontem) */
  const DEMO_QA = [
    ["O que você gostaria que a gente fizesse mais vezes?","Viajar só nós dois de novo","Acampar de novo, mesmo reclamando do frio"],
    ["Que dia de chuva com a gente você nunca esqueceu?","Aquela tarde de chuva na praia, presos no quiosque","A mudança pro primeiro apartamento, encharcados e rindo"],
    ["O que você quer fazer no próximo fim de semana?","Uma viagem só nós dois para a praia","Viagem pra praia, só nós dois!"],
    ["O que eu faço que te faz rir mesmo quando você não quer?","Quando você erra a letra da música e canta mais alto ainda","Suas caretas quando eu estou de cara fechada"],
    ["Em que situação você se sente mais seguro(a) comigo?","Desde que você segurou minha mão no hospital","Quando você me esperou na saída da prova, mesmo com chuva"],
    ["Como você imagina os nossos fins de semana em família?","Você cozinhando no domingo e o Theo ajudando","A mesa cheia de amigos e criança correndo pela casa"],
    ["Que hábito novo você quer que a gente comece como casal?","Tomar café juntos antes de pegar o celular","Ler um pouco antes de dormir, lado a lado"],
    ["O que você admira em mim que nunca me disse?","A paciência com que você ensinou o Theo a pedalar","O jeito que você conta história pro Theo, fazendo as vozes"],
    ["Que noite nossa você gostaria de reviver?","O casamento da Carol, dançando até fecharem o salão","A noite da formatura da minha irmã"],
    ["Como seria a nossa viagem dos sonhos, sem limite de dinheiro?","Portugal de carro, com as crianças","Japão, na época das cerejeiras"],
    ["Em que momento você mais sentiu orgulho de nós dois?","Quando a gente reformou a casa sem brigar (muito)","No ano difícil, quando a gente foi parceiro em tudo"],
    ["Como você quer que a gente divida as noites mal dormidas?","Uma noite cada, e quem dormiu faz o café","Revezar: uma noite cada, e no fim de semana a gente negocia"],
    ["Que programa simples você toparia fazer hoje à noite?","Um café na padaria antes de todo mundo acordar","Caminhar no parque sem pressa"]
  ];
  const DEMO_TODAY = ["Que casa você imagina para a gente daqui a dez anos?","Uma casa clara, com horta, e o quarto do bebê pertinho do nosso."];
  const DEMO_YEAR = ["Que dia comum com a gente você lembra com carinho?","Quando a gente dançou na cozinha sem música nenhuma.","O dia em que você me buscou na chuva sem eu pedir."];
  /* @demo:fim */
  const qOf = q => { const f = QUESTIONS.find(x => x[1] === q); return {q, theme: f ? f[0] : ""}; };
  const putQA = (d, q, a, b) => { const o = qOf(q); if(a) D.answers[`${d}_a`] = {date:d, slot:"a", text:a, ...o}; if(b) D.answers[`${d}_b`] = {date:d, slot:"b", text:b, ...o}; };
  DEMO_QA.forEach(([q,a,b], k) => putQA(addDays(t,-(k+1)), q, a, b));
  putQA(t, DEMO_TODAY[0], null, DEMO_TODAY[1]);
  putQA(addDays(t,-364), ...DEMO_YEAR);
  const tk = (title, who, due, cat, extra={}) => ({title, who, due, cat, repeat:"", done:false, ...extra});
  D.tasks = {
    t1:tk("Comprar fraldas tamanho G para o Theo","b",t,"Compras"),
    t2:tk("Marcar ultrassom morfológico","a",addDays(t,2),"Filhos"),
    t3:tk("Buscar o Theo na natação","a",t,"Filhos",{repeat:"semanal"}),
    t4:tk("Pagar a conta de luz","ambos",addDays(t,5),"Contas"),
    t5:tk("Montar o berço","ambos",addDays(t,30),"Casa"),
    t6:tk("Lavar o carro","b",addDays(t,-1),"Casa"),
    d1:tk("Levar o lixo reciclável","a","", "Casa",{done:true, doneAt:t, doneBy:"a"}),
    d2:tk("Reunião da escola","b","", "Filhos",{done:true, doneAt:t, doneBy:"b"}),
    d3:tk("Fazer o mercado da semana","b","", "Compras",{done:true, doneAt:t, doneBy:"b"}),
    d4:tk("Trocar a lâmpada da varanda","a","", "Casa",{done:true, doneAt:t, doneBy:"a"})
  };
  D.lists.l1 = {title:"Mercado", at:"1"}; D.lists.l2 = {title:"Enxoval do bebê", at:"2"};
  ["Banana","Iogurte do Theo","Café","Pão de forma","Tomate"].forEach((x,i)=>D.items["m"+i] = {listId:"l1", text:x, done:i<2, at:String(i)});
  TEMPLATES.enxoval.items.forEach((x,i)=>D.items["e"+i] = {listId:"l2", text:x, done:i<6, at:String(i)});
  D.dates.dd1 = {title:"Jantar de aniversário de casamento", date:addDays(t,18), type:"encontro", yearly:false};
  D.dates.dd2 = {title:"Consulta pré-natal", date:addDays(t,6), type:"consulta", yearly:false};
  D.dates.dd3 = {title:"Cinema só nós dois", date:addDays(t,-26), type:"encontro", yearly:false};
  D.dates.dd4 = {title:"Aniversário da Bia", date:"1991-"+addDays(t,40).slice(5), type:"aniversario", yearly:true};
  D.wishes = {w1:{who:"b", text:"Aula de cerâmica", note:"Ateliê perto do trabalho", got:false, at:"1"}, w2:{who:"a", text:"Fone sem fio", note:"", got:false, at:"2"}, w3:{who:"b", text:"Um dia de spa", note:"", got:false, at:"3"}, w4:{who:"a", text:"Livro novo do autor preferido", note:"", got:true, at:"4"}};
  D.names = {n1:{name:"Helena", likes:{a:true,b:true}, at:"1"}, n2:{name:"Alice", likes:{a:true}, at:"2"}, n3:{name:"Cecília", likes:{b:true}, at:"3"}, n4:{name:"Antônio", likes:{a:true,b:true}, at:"4"}, n5:{name:"Davi", likes:{b:true}, at:"5"}};
  D.meta.couple.night = {base:t, who:"b"}; D.meta.couple.tone = "leve";
  D.tasks.d2.thanks = {a:addDays(t,-1)}; D.tasks.d1.thanks = {b:addDays(t,-2)};
  D.challenges = {c1:{k:"elogios", start:addDays(t,-2), checks:{[addDays(t,-2)]:{a:true,b:true}, [addDays(t,-1)]:{a:true,b:true}, [t]:{b:true}}, by:"b"},
    c0:{k:"jantar", start:addDays(t,-40), checks:Object.fromEntries([0,1,2,3,4,5,6].map(i=>[addDays(t,-40+i), {a:true}])), by:"a"}};
  const now = Date.now(); [["mamada",35,"b"],["fralda",80,"a"],["mamada",190,"a"],["sono",240,"b"],["fralda",300,"b"]].forEach(([k,m,s],i)=>{ const at = new Date(now - m*60000); if(isoOf(at)===t) D.logs["g"+i] = {type:k, at:at.toISOString(), by:s}; });
  D.kids.k2 = {name:"Lia", birth:addDays(t,-150)};
  const mo = monthOf(t);
  D.bills = {b1:{title:"Mercado da semana", amount:312.4, paidBy:"a", owner:"casal", category:"Mercado", date:addDays(t,-2), settled:false, at:"3"}, b2:{title:"Farmácia do Theo", amount:86, paidBy:"b", owner:"casal", category:"Filhos", date:addDays(t,-1), settled:false, at:"4"},
    b3:{title:"Aluguel", amount:2200, paidBy:"a", owner:"casal", category:"Moradia", date:[`${mo}-05`, t].sort()[0], settled:false, fixedId:"f1", month:mo, at:"1"}, b4:{title:"Tênis de corrida", amount:349.9, paidBy:"a", owner:"a", category:"Lazer", date:addDays(t,-4), settled:false, at:"5"},
    b5:{title:"Curso de cerâmica", amount:280, paidBy:"b", owner:"b", category:"Lazer", date:addDays(t,-6), settled:false, at:"6"}, b6:{title:"Gasolina", amount:180, paidBy:"b", owner:"casal", category:"Transporte", date:addDays(t,-3), settled:false, at:"7"}};
  D.fixed = {f1:{title:"Aluguel", amount:2200, dueDay:5, owner:"casal", category:"Moradia", paid:{[mo]:"b3"}, at:"1"}, f2:{title:"Escola do Theo", amount:1450, dueDay:8, owner:"casal", category:"Filhos", paid:{}, at:"2"},
    f3:{title:"Luz", amount:215, dueDay:Math.min(28, Number(t.slice(8))+2), owner:"casal", category:"Contas", paid:{}, at:"3"}, f4:{title:"Internet", amount:120, dueDay:20, owner:"casal", category:"Contas", paid:{}, at:"4"}, f5:{title:"Celular da Bia", amount:59.9, dueDay:25, owner:"b", category:"Contas", paid:{}, at:"5"}};
  D.meta.recado_b = {text:"Boa sorte na reunião hoje. Te amo ❤", photo:null, at:new Date().toISOString()};
  D.about = {b:{birthday:"1991-"+addDays(t,40).slice(5), shirt:"M", pants:"38", shoe:"36", ring:"14", food:"Comida japonesa", sweet:"Brigadeiro de pistache", flower:"Girassol", dislike:"Perfume doce, surpresa em público", allergy:"Camarão", love:"Tempo junto, sem celular"}};
  D.polls = {p1:{question:"Aonde a gente vai no sábado?", options:["Parque com o Theo","Cinema","Ficar em casa"], votes:{b:0}, by:"b", at:"2"}, p2:{question:"Pintar o quarto do bebê de verde?", options:["Sim","Não"], votes:{a:0,b:0}, by:"a", at:"1"}};
  D.notes = {n1:{title:"Wi-fi de casa", text:"Rede: CasaLucasBia\nSenha: girassol2016", pinned:true, by:"a", at:addDays(t,-12)+"T10:00:00.000Z"}, n2:{title:"Receita do bolo da vó", text:"3 ovos, 2 xícaras de farinha, 1 de açúcar, 1 de leite morno…", pinned:false, by:"b", at:addDays(t,-3)+"T18:00:00.000Z"}};
  D.plans = {pl1:{title:"Preparar o quarto do bebê", when:addMonths(t,3).slice(0,7), steps:[{t:"Escolher a cor",done:true},{t:"Comprar o berço",done:false},{t:"Montar o guarda-roupa",done:false}], by:"b", at:"1"}};
  D.capsules = {c1:{text:"Para o Theo ler quando fizer 10 anos.", openAt:addDays(t,365*5), to:"ambos", by:"a", seen:{}, at:"1"}};
  D.cards = {k1:{name:"Plano de saúde da Bia", number:"0 123 456789 00-1", note:"Carência cumprida", color:"#2E7A58", by:"b", at:"1"}};
  D.recipes = {r1:{...STARTER_RECIPES[0], by:"b", at:"1"}, r2:{...STARTER_RECIPES[2], by:"a", at:"2"}, r3:{...STARTER_RECIPES[3], by:"b", at:"3"}};
  { const ws = mealWeekStart(0); D.meals[addDays(ws,0)] = {l:{t:"Marmita de frango",r:""}, d:{t:"",r:"r2"}}; D.meals[addDays(ws,2)] = {d:{t:"",r:"r1"}}; D.meals[addDays(ws,4)] = {d:{t:"Pizza no sofá 🍕",r:""}}; D.meals[addDays(ws,5)] = {l:{t:"",r:"r3"}}; D.meals[t] = {...(D.meals[t]||{}), d:{t:"",r:"r1"}}; }
  D.contacts = {ct1:{name:"Dra. Paula", role:"Pediatra do Theo", phone:"(11) 98888-1234", cat:"saude", by:"b", at:"1"}, ct2:{name:"Seu Antônio", role:"Eletricista", phone:"(11) 97777-5678", cat:"servicos", by:"a", at:"2"}, ct3:{name:"Escola Pequeno Príncipe", role:"Secretaria", phone:"(11) 3333-4444", cat:"criancas", by:"b", at:"3"}, ct4:{name:"Portaria", role:"Prédio", phone:"(11) 3222-1100", cat:"casa", by:"a", at:"4"}};
  { const ago = m => new Date(Date.now() - m*60000).toISOString();
    D.feed = {f1:{at:ago(12), by:"b", key:"done", view:"tarefas", text:"concluiu “Lavar a louça”", n:1}, f2:{at:ago(40), by:"b", key:"items", view:"listas", text:"adicionou 4 itens à lista “Mercado”", n:4}, f3:{at:ago(95), by:"a", key:"meal", view:"cardapio", text:"mexeu no cardápio da semana", n:1}, f4:{at:ago(60*26), by:"b", key:"poll", view:"decidir", text:"quer decidir com você: “Aonde a gente vai no sábado?”", n:1}, f5:{at:ago(60*28), by:"a", key:"ct", view:"contatos", text:"salvou o contato “Seu Antônio”", n:1}, f6:{at:ago(60*50), by:"b", key:"date", view:"datas", text:"marcou uma data: “Consulta pré-natal”", n:1}}; }
  S = D; COLS.forEach(c=>loaded.add(c)); schedule();
}

window.__ndExtra = true;
