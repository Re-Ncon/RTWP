// RTWP — Cloudflare Worker, который пробрасывает WebSocket к Telegram.
//
// Поддерживает два вида адресов:
//   wss://<имя>.<аккаунт>.workers.dev/apiws?dc=2&m=0   (бесплатно, без своего домена)
//   wss://kws2.<твой-домен>/apiws                     (свой домен с маршрутом *.<домен>/*)
//
// Обычные запросы (без Upgrade: websocket) получают безобидный ответ,
// чтобы адрес выглядел как пустой сайт.

export default {
  async fetch(request) {
    const url = new URL(request.url);

    if ((request.headers.get("Upgrade") || "").toLowerCase() !== "websocket") {
      return new Response("OK", { headers: { "content-type": "text/plain" } });
    }

    let dc = url.searchParams.get("dc");
    let media = url.searchParams.get("m") === "1";
    const m = url.hostname.match(/^kws(\d+)(-1)?\./);
    if (m) {
      dc = m[1];
      media = !!m[2];
    }
    if (dc === "203") dc = "2";
    if (!/^[1-5]$/.test(dc || "")) {
      return new Response("bad dc", { status: 400 });
    }

    const path = url.pathname.endsWith("_test") ? "/apiws_test" : "/apiws";
    const target = `https://kws${dc}${media ? "-1" : ""}.web.telegram.org${path}`;

    const headers = new Headers(request.headers);
    headers.delete("host");
    return fetch(target, { method: "GET", headers });
  },
};
