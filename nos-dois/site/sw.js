// Nós Dois: guarda a "casca" do app para abrir mesmo sem internet. Nunca guarda /api.
// VER precisa ser igual ao APP_VER do index.html (o npm run check confere).
const VER = "10";
const CACHE = "nos-dois-v" + VER;
const SHELL = ["/", "/extra.js?v=" + VER, "/manifest.webmanifest", "/icon.svg", "/icons/icon-192.png", "/icons/icon-512.png", "/icons/badge-96.png"];
self.addEventListener("install", (e) => { e.waitUntil(caches.open(CACHE).then((c) => c.addAll(SHELL.map((u) => new Request(u, { cache: "reload" }))))); self.skipWaiting(); });
self.addEventListener("activate", (e) => {
  e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim()));
});
// Página: tenta a rede primeiro (ninguém fica preso numa versão antiga). Em rede ruim, depois de 4 s
// mostra a cópia guardada e a resposta da rede, quando chegar, atualiza a cópia para a próxima vez.
const NAV_WAIT = 4000;
function navigate(req) {
  const net = fetch(req).then((r) => { if (r.ok) { const cp = r.clone(); caches.open(CACHE).then((c) => c.put("/", cp)); } return r; });
  net.catch(() => {}); // evita erro solto quando a cópia guardada já respondeu
  const slow = new Promise((ok) => setTimeout(ok, NAV_WAIT)).then(() => caches.match("/"));
  return Promise.race([net, slow.then((r) => r || net)]).then((r) => r || net).catch(() => caches.match("/").then((r) => r || net));
}
self.addEventListener("fetch", (e) => {
  const u = new URL(e.request.url);
  if (e.request.method !== "GET" || u.origin !== location.origin || u.pathname.startsWith("/api/")) return;
  if (e.request.mode === "navigate") {
    // Só a casca do app ("/") vai para o cache; /admin, /privacidade e /termos nunca tomam o lugar dela.
    if (u.pathname !== "/" && u.pathname !== "/index.html") return;
    e.respondWith(navigate(e.request));
    return;
  }
  e.respondWith(caches.match(e.request).then((r) => r || fetch(e.request).then((res) => {
    // partes que o app baixa depois (extra.js de outra versão, ícones) também ficam para o modo sem internet
    if (res.ok && (u.pathname === "/extra.js" || u.pathname.startsWith("/icons/"))) { const cp = res.clone(); caches.open(CACHE).then((c) => c.put(e.request, cp)); }
    return res;
  })));
});

// Avisos: quando o outro responde, deixa recado, vota… o servidor manda um push cifrado.
// Se o app estiver aberto na tela, só pede para ele sincronizar (o pop-up aparece lá dentro).
self.addEventListener("push", (e) => {
  let d = {}; try { d = e.data ? e.data.json() : {}; } catch (_) { d = { body: e.data ? e.data.text() : "" }; }
  e.waitUntil(self.clients.matchAll({ type: "window", includeUncontrolled: true }).then((cs) => {
    const vis = cs.filter((c) => c.visibilityState === "visible");
    if (vis.length) { vis.forEach((c) => c.postMessage({ type: "nd-sync" })); return; }
    return self.registration.showNotification(d.title || "Nós Dois", {
      body: d.body || "Tem novidade no espaço de vocês.",
      icon: "/icons/icon-192.png",
      badge: "/icons/badge-96.png",
      tag: d.tag || "nos-dois",
      renotify: true,
      data: { view: d.view || "home" },
    });
  }));
});
self.addEventListener("notificationclick", (e) => {
  e.notification.close();
  const view = (e.notification.data && e.notification.data.view) || "home";
  e.waitUntil(self.clients.matchAll({ type: "window", includeUncontrolled: true }).then((cs) => {
    const c = cs.find((x) => new URL(x.url).origin === location.origin);
    if (c) { c.postMessage({ type: "nd-open", view }); return c.focus(); }
    return self.clients.openWindow("/#ver-" + encodeURIComponent(view));
  }));
});
