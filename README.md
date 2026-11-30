<div align="center">

<img src="docs/logo.svg" width="120" alt="RTWP"/>

# RTWP

**Локальный прокси Telegram для Android через WebSocket и защищённый DNS**

[![Release](https://img.shields.io/github/v/release/Re-Ncon/RTWP?style=for-the-badge&color=2AABEE)](https://github.com/Re-Ncon/RTWP/releases/latest)
![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/100%25-Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/license-GPLv3-blue?style=for-the-badge)

[**⬇ Скачать APK**](https://github.com/Re-Ncon/RTWP/releases/latest) · [**💛 Поддержать**](https://yoomoney.ru/to/4100119699007103)

</div>

---

## Зачем я это сделал

Я пользовался [tg-ws-proxy-android](https://github.com/amurcanov/tg-ws-proxy-android), но у меня он перестал подключаться. Начал разбираться и нашёл три причины:

1. **WebSocket-пинги убивают соединение.** Сервер Telegram сразу закрывает WS, если получает ping-фрейм. Я это проверил: без пинга соединение живёт ~90 с, с пингом закрывается ровно на первом из них. А в оригинале как раз шлётся «мобильный» keepalive-пинг.
2. **DNS отдаёт заблокированные адреса.** `kws2.web.telegram.org` резолвится в IP, который у провайдера закрыт, а рабочий фронт Telegram (`149.154.167.220`) при этом доступен.
3. **Публичные Cloudflare-домены режутся по SNI.** Все 20 доменов из открытого списка блокируются при TLS-рукопожатии, хотя сам Cloudflare открывается.

Поэтому я написал своё приложение **с нуля на чистом Kotlin**, без нативных библиотек. Каждую из этих проблем я проверил на реальной сети и закрыл.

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
    R -- "3. WSS через свой Cloudflare-домен" --> CF["Cloudflare Worker"] --> DC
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
    A["Новое подключение к DCn"] --> B{"Прямой WS<br/>не на паузе?"}
    B -- да --> C["149.154.167.220 + IP из DoH<br/>(заблокированные IP пропускаются)"]
    C -- ok --> OK(["✅ мост открыт"])
    C -- нет --> F["Фронтинг: SNI sprinthost.ru<br/>(DC2 / DC4)"]
    F -- ok --> OK
    F -- нет --> P1["прямой WS на паузу 60 с"]
    B -- нет --> CFQ
    P1 --> CFQ{"Cloudflare включён<br/>и не на паузе?"}
    CFQ -- да --> CF["kwsN.#lt;домен#gt;/apiws"]
    CF -- ok --> OK
    CF -- "3 неудачи" --> P2["CF на паузу 5 мин"]
    CFQ -- нет --> TCP
    P2 --> TCP["TCP к IP датацентра"]
    TCP -- ok --> OK
    TCP -- нет --> X(["❌ закрыть, Telegram попробует снова"])
```

Неработающие маршруты я ставлю на паузу, чтобы Telegram не ждал по 30 секунд таймаутов при каждом подключении.

## Возможности

- ▶️ Кнопки **Старт / Стоп**. Прокси работает в фоне, как foreground-сервис с уведомлением.
- ✈️ **«Применить в Telegram»** в один тап через ссылку `tg://proxy`.
- 🔒 **DoH**: адреса берутся через Cloudflare 1.1.1.1 и Google 8.8.8.8 по HTTPS, а не у провайдера.
- ☁️ Запасной маршрут через **свой Cloudflare-воркер**: бесплатный `имя.workers.dev` или свой домен.
- 🩺 **Диагностика сети** в один тап: видно, что именно режет оператор.
- 📋 **Лог** с фильтром «только ошибки» и копированием.
- 🔄 **Проверка обновлений** прямо в приложении через GitHub Releases.
- 🪶 **~1 МБ**, без NDK и нативных библиотек, Android 7.0+.

## Установка

1. Скачай `RTWP-x.y.z.apk` из [последнего релиза](https://github.com/Re-Ncon/RTWP/releases/latest) и установи.
2. Открой RTWP и нажми **Старт**.
3. Нажми **Применить в Telegram** и подтверди прокси.
4. Если в Telegram остался старый прокси на `127.0.0.1:1443` с другим секретом, удали его: в логе будет подсказка «Неверный секрет».

## Мобильный интернет и свой воркер

На мобильном интернете я упёрся в жёсткую фильтрацию. Вот что показала диагностика на моём операторе:

| Что | Wi-Fi (домашний провайдер) | Мобильный (LTE) |
|---|---|---|
| Адреса Telegram (`149.154.x.x`) | ✅ только `149.154.167.220` | ❌ все закрыты |
| IP Cloudflare | ✅ | ✅ |
| TLS к Cloudflare с обычным именем | ✅ | ✅ |
| Публичные домены воркеров из оригинала | ❌ режутся по SNI | ❌ |
| DoH 1.1.1.1 / 8.8.8.8 | ✅ | ✅ |

Вывод: оператор блокирует **конкретные известные домены**, а Cloudflare целиком не трогает. Поэтому решает **свой воркер**, о котором никто не знает. Это бесплатно и занимает минут пять:

```mermaid
flowchart LR
    TG["📱 Telegram"] --> R["RTWP"] -- "WSS имя.workers.dev" --> W["☁️ твой Worker"] -- "WSS kwsN.web.telegram.org" --> DC[("Telegram")]
```

1. Зарегистрируйся на [dash.cloudflare.com](https://dash.cloudflare.com), бесплатного тарифа хватит.
2. **Workers & Pages → Create → Worker**, дай любое неприметное имя и нажми **Deploy**.
3. **Edit code**: вставь содержимое [`cloudflare/worker.js`](cloudflare/worker.js) и снова нажми **Deploy**.
4. Скопируй адрес вида `имя.аккаунт.workers.dev`.
5. В RTWP: **Настройки → Свой CF-воркер**, вставь адрес, затем **Стоп → Старт**.
6. Нажми **Диагностика сети**. В логе должно появиться `CF …: ✅ WebSocket работает`.

> Не публикуй адрес своего воркера: публичные адреса быстро попадают в блок-листы. Через воркер работают все датацентры, включая DC1/3/5.

## Ограничения

- Без своего воркера на некоторых сетях недоступны **DC1, DC3 и DC5**: прямые адреса заблокированы, а фронт `149.154.167.220` обслуживает только DC2 и DC4. На мобильном интернете без воркера может не работать вообще ничего.
- Бесплатный тариф Cloudflare Workers даёт 100 000 запросов в день. Одному человеку этого хватает с запасом.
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
| `engine/WsConn.kt` | WebSocket-клиент поверх TLS (SNI, фронтинг) |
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

Идея и протокол основаны на [Flowseal/tg-ws-proxy](https://github.com/Flowseal/tg-ws-proxy) и [amurcanov/tg-ws-proxy-android](https://github.com/amurcanov/tg-ws-proxy-android). Спасибо авторам!

Распространяется под лицензией **GPLv3**, см. [LICENSE](LICENSE).
