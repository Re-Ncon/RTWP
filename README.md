<div align="center">

<img src="docs/logo.png" width="160" alt="RTWP"/>

# RTWP

**Локальный прокси Telegram для Android через WebSocket и защищённый DNS**

[![Release](https://img.shields.io/github/v/release/Re-Ncon/RTWP?style=for-the-badge&color=2AABEE)](https://github.com/Re-Ncon/RTWP/releases/latest)
![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/100%25-Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/license-GPLv3-blue?style=for-the-badge)

[**⬇ Скачать APK**](https://github.com/Re-Ncon/RTWP/releases/latest) · [**💛 Поддержать**](https://yoomoney.ru/to/4100119699007103)

</div>

---

## Как это работает

```mermaid
flowchart LR
    TG["📱 Telegram"] -- "MTProto (obfuscated2)<br/>127.0.0.1:1443" --> RTWP
    subgraph RTWP["RTWP на телефоне"]
        direction TB
        HS["Рукопожатие<br/>и выбор DC"] --> R{"Маршрут"}
    end
    R -- "1. WSS kwsN.web.telegram.org" --> DC[("☁️ Telegram DC")]
    R -- "2. WSS с фронтингом SNI" --> DC
    R -- "3. WS через Cloudflare (http / https)" --> CF["Cloudflare"] --> DC
    R -- "4. TCP напрямую" --> DC
    DOH["🔒 DoH<br/>1.1.1.1 · 8.8.8.8"] -. "адреса серверов" .-> R
```

Для Telegram RTWP выглядит как обычный MTProto-прокси. Сам трафик уходит дальше как WebSocket по HTTPS, то есть так же, как его отправляет веб-версия Telegram. Со стороны провайдера это обычный HTTPS к `web.telegram.org`.

### Что происходит с одним соединением

```mermaid
sequenceDiagram
    autonumber
    participant T as Telegram
    participant P as RTWP
    participant D as DoH (1.1.1.1)
    participant S as kws2.web.telegram.org
    T->>P: 64 байта рукопожатия (зашифрованы секретом)
    P->>P: расшифровка → протокол + номер DC
    P->>D: где kws2? (HTTPS)
    D-->>P: IP-адреса
    P->>S: TLS + WebSocket Upgrade (/apiws)
    S-->>P: 101 Switching Protocols
    P->>S: новое obfuscated2-рукопожатие
    loop пока открыто
        T->>P: данные
        P->>S: перешифровка, 1 MTProto-пакет = 1 WS-фрейм
        S-->>P: ответ
        P-->>T: перешифровка обратно
    end
```

### Порядок выбора маршрута

```mermaid
flowchart TD
    A["Новое подключение к DCn"] --> B{"Прямой путь<br/>не на паузе?"}
    B -- да --> C["149.154.167.220 + IP из DoH<br/>2 попытки по 3 с"]
    C -- ok --> OK(["✅ мост открыт"])
    C -- "таймаут" --> P1["прямой путь на паузу 5 мин"]
    C -- "другая ошибка" --> F["Фронтинг: SNI sprinthost.ru<br/>(DC2 / DC4)"]
    F -- ok --> OK
    F -- нет --> P1
    B -- нет --> CFQ
    P1 --> CFQ{"Cloudflare включён?"}
    CFQ -- да --> CF["kwsN.домен через Cloudflare<br/>способом, найденным автоподбором"]
    CF -- ok --> OK
    CF -- "3 неудачи" --> RE["подобрать способ заново"]
    CFQ -- нет --> TCP["TCP к IP датацентра"]
    RE --> TCP
    TCP -- ok --> OK
    TCP -- нет --> X(["❌ закрыть, Telegram попробует снова"])
```

Неработающие маршруты я ставлю на паузу, чтобы Telegram не ждал таймаутов при каждом подключении.

## Возможности

- ▶️ Кнопки **Старт / Стоп**. Прокси работает в фоне, как foreground-сервис с уведомлением.
- ✈️ **«Применить в Telegram»** в один тап через ссылку `tg://proxy`.
- 🔒 **DoH**: адреса берутся через Cloudflare 1.1.1.1 и Google 8.8.8.8 по HTTPS, а не у провайдера.
- ☁️ **Обход через Cloudflare**: работает на мобильном интернете с «белыми списками» и открывает все датацентры.
- 🤖 **Автоподбор способа** при запуске и при смене сети (Wi-Fi ↔ мобильный): RTWP сам находит, что пропускает твой оператор.
- 🛡️ **Приёмы обхода DPI без root** (по мотивам ByeDPI) — как запасной вариант, если обычный способ режут.
- 🩺 **Диагностика сети** в один тап: видно, что именно режет оператор и какой способ реально работает.
- 📋 **Лог** с понятными ошибками, фильтром «только ошибки» и копированием.
- 🔄 **Проверка обновлений** прямо в приложении через GitHub Releases.
- 🪶 **~1 МБ**, без NDK и нативных библиотек, Android 7.0+.

## Установка

1. Скачай `RTWP-x.y.z.apk` из [последнего релиза](https://github.com/Re-Ncon/RTWP/releases/latest) и установи.
2. Открой RTWP и нажми **Старт**.
3. Нажми **Применить в Telegram** и подтверди прокси.
4. Если в Telegram остался старый прокси на `127.0.0.1:1443` с другим секретом, удали его: в логе будет подсказка «Неверный секрет».

## Мобильный интернет

На мобильном интернете операторы фильтруют жёстко («белые списки»): все адреса Telegram закрыты. Открытым остаётся Cloudflare, и RTWP идёт через него. Вот как это выглядит по операторам:

| Оператор | Работает | Способ |
|---|---|---|
| Tele2 | ✅ | `http` |
| МТС | ✅ | `http` |
| Билайн | ✅ | `http` |
| МегаФон | ❌ пока нет | режет и HTTPS, и HTTP по имени домена |

```mermaid
flowchart LR
    TG["📱 Telegram"] --> R["RTWP"] -- "ws:// kwsN.домен" --> CF["☁️ Cloudflare"] --> DC[("Telegram DC1–5")]
```

Через Cloudflare доступны **все датацентры, включая DC1/3/5**, так что медиа грузится и там, где напрямую не открывается. Трафик при этом не становится открытым: внутри идёт MTProto, а он зашифрован до самого Telegram.

### Автоподбор

Одни операторы режут HTTPS, другие — HTTP, третьи — всё подряд. Поэтому при запуске (и при каждой смене сети) RTWP перебирает способы и запоминает первый рабочий:

```mermaid
flowchart LR
    S(["Старт / смена сети"]) --> A["http"] --> B["https"] --> C["http + split / oob / disorder"] --> D["https + disoob / oob"] --> E["…"]
    A -. "работает" .-> OK(["✅ запомнить"])
    B -. "работает" .-> OK
    C -. "работает" .-> OK
    D -. "работает" .-> OK
```

**Как проверяется способ.** Мало того, что соединение установилось: RTWP отправляет в Telegram пакет на **16 КБ** и ждёт ответа сервера. На своём опыте я понял, зачем это нужно. Некоторые операторы пропускают подключение и мелкие запросы, а соединение, которое показалось им подозрительным, **замораживают после первых килобайт**. Telegram в таком случае бесконечно висит на «Подключение…». Проверка на 16 КБ такие способы отсеивает.

**Почему обычный способ идёт первым.** Приёмы обхода DPI делают трафик «странным», а странный трафик операторы как раз и душат. На Tele2 так и было: с приёмами крупные отправки замерзали, а обычный HTTP проходил целиком. Поэтому приёмы — только запасной вариант.

<details>
<summary>Какие приёмы обхода DPI есть (без root)</summary>

Все приёмы режут первый запрос (HTTP-заголовок `Host` или TLS ClientHello) посередине имени сайта, чтобы фильтр его не узнал:

| Приём | Что делает |
|---|---|
| `split` | два TCP-пакета вместо одного; в HTTP ещё и `hOsT:` в смешанном регистре |
| `oob` | между кусками — 1 «срочный» байт (TCP urgent): сервер его выбрасывает, фильтр — нет |
| `disorder` | первый кусок уходит с TTL=1 и теряется по дороге; телефон переотправит его уже после второго |
| `disoob` | `disorder` + `oob` |
| `tlsrec` | для HTTPS ClientHello дополнительно делится на две TLS-записи |

Идеи взяты из [ByeDPI](https://github.com/hufrea/byedpi) — он тоже работает на Android без root.

</details>

Идею с Cloudflare-доменами и HTTP-режимом я взял у [Flowseal/tg-ws-proxy](https://github.com/Flowseal/tg-ws-proxy).

<details>
<summary>Свой Cloudflare-воркер (необязательно)</summary>

Публичные домены — общие на всех, и их могут заблокировать. На этот случай можно сделать свой воркер: бесплатно и минут за пять.

1. Зарегистрируйся на [dash.cloudflare.com](https://dash.cloudflare.com).
2. **Workers & Pages → Create → Worker**, дай любое неприметное имя и нажми **Deploy**.
3. **Edit code**: вставь [`cloudflare/worker.js`](cloudflare/worker.js) и снова нажми **Deploy**.
4. В RTWP: **Настройки → Свой CF-воркер**, вставь адрес `имя.аккаунт.workers.dev`, затем **Стоп → Старт**.
5. Нажми **Диагностика сети** и проверь, что в логе есть `✅ Telegram отвечает`.

Не публикуй адрес своего воркера.

</details>

## Ограничения

- **МегаФон** пока не поддерживается: там режут и HTTPS, и HTTP по имени домена, а приёмы обхода не помогли. Выход — свой Cloudflare-воркер или домен, которых нет в публичных списках.
- Публичные Cloudflare-домены общие на всех и могут перестать работать. На этот случай есть свой воркер (см. выше).
- Это прокси только для Telegram, не VPN.

## Сборка

Нужны JDK 21 и Android SDK (platform 35, build-tools 35).

```powershell
.\gradlew.bat assembleRelease
```

Для подписи релиза нужен `local.properties`:

```properties
sdk.dir=C\:\\path\\to\\Android\\Sdk
RTWP_KEYSTORE=rtwp-release.jks
RTWP_KEYSTORE_PASSWORD=...
RTWP_KEY_ALIAS=rtwp
RTWP_KEY_PASSWORD=...
```

<details>
<summary>Структура проекта</summary>

| Файл | Что делает |
|---|---|
| `engine/ProxyEngine.kt` | сервер, рукопожатие, выбор маршрута, мост |
| `engine/WsConn.kt` | WebSocket-клиент (ws:// и wss://, фронтинг) |
| `engine/TlsConn.kt` | TLS через SSLEngine — чтобы резать ClientHello |
| `engine/Desync.kt` | приёмы обхода DPI и список способов для автоподбора |
| `engine/MtprotoPing.kt` | проверка способа: 16 КБ до Telegram и ответ |
| `engine/Diagnostics.kt` | «Диагностика сети» |
| `engine/Doh.kt` | DNS-over-HTTPS |
| `engine/Crypto.kt` | AES-256-CTR, разбиение на MTProto-пакеты |
| `engine/CfDomains.kt` | Cloudflare-домены |
| `ProxyService.kt` | foreground-сервис |
| `MainActivity.kt` | интерфейс на Jetpack Compose |
| `Updater.kt` | проверка обновлений через GitHub Releases |

</details>

## Поддержать

Если RTWP тебе помог и хочется сказать спасибо, буду рад любой сумме 💛

**[Поддержать через ЮMoney](https://yoomoney.ru/to/4100119699007103)**: можно картой любого банка или из кошелька.

## Благодарности и лицензия

Идея и протокол основаны на [Flowseal/tg-ws-proxy](https://github.com/Flowseal/tg-ws-proxy) и [amurcanov/tg-ws-proxy-android](https://github.com/amurcanov/tg-ws-proxy-android), приёмы обхода DPI — на [ByeDPI](https://github.com/hufrea/byedpi). Спасибо авторам!

Распространяется под лицензией **GPLv3**, см. [LICENSE](LICENSE).