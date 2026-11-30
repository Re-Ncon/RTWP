package com.rtwp.app.engine

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket

/**
 * Диагностика сети: что доступно для Telegram на текущем подключении.
 * Пишет результаты в лог. Запускать в фоновом потоке.
 */
object Diagnostics {
    private const val T = 4000

    fun run(customCf: String) {
        AppLog.i("── Диагностика сети ──")
        tcp("Telegram фронт WS", "149.154.167.220")
        tcp("Telegram DC2", "149.154.167.51")
        tcp("Telegram DC4", "149.154.167.91")
        tcp("Telegram DC1", "149.154.175.50")
        tcp("Cloudflare (IP)", "104.16.132.229")

        val doh = runCatching { Doh.resolve("kws2.web.telegram.org") }.getOrDefault(emptyList())
        AppLog.i(if (doh.isNotEmpty()) "DoH: OK (kws2 → ${doh.first()})" else "DoH: не работает")

        tls("TLS kws2 (прямой)", "149.154.167.220", "kws2.web.telegram.org")
        tls("TLS фронтинг sprinthost.ru", "149.154.167.220", "sprinthost.ru")
        tls("TLS cloudflare.com", "104.16.132.229", "cloudflare.com")
        // Пропускает ли оператор «чужой» SNI на IP Cloudflare (признак белого списка по SNI)
        tls("TLS SNI=random.example на CF", "104.16.132.229", "rtwp-test-${System.nanoTime() % 100000}.example.com")

        val custom = CfDomains.normalize(customCf)
        if (custom.isEmpty()) AppLog.i("Свой CF-воркер не указан")
        val cf = (listOfNotNull(custom.ifEmpty { null }) + CfDomains.defaults().take(3))
        for (d in cf) {
            val (host, path) = CfDomains.endpoint(d, 2, false)
            val ip = runCatching { Doh.resolve(host).firstOrNull() }.getOrNull()
            if (ip == null) { AppLog.w("CF ${CfDomains.mask(d)}: нет DNS"); continue }
            for (plain in listOf(true, false)) {
                val mode = if (plain) "http" else "https"
                try {
                    (if (plain) WsConn.connectPlain(ip, host, path, T) else WsConn.connect(ip, host, path, T)).close()
                    AppLog.i("CF ${CfDomains.mask(d)} $mode: ✅ WebSocket работает")
                } catch (e: Exception) {
                    AppLog.w("CF ${CfDomains.mask(d)} $mode: ❌ ${short(e)}")
                }
            }
        }
        AppLog.i("── Диагностика завершена ──")
    }

    private fun tcp(name: String, ip: String) {
        val t0 = System.currentTimeMillis()
        try {
            Socket().use { it.connect(InetSocketAddress(InetAddress.getByName(ip), 443), T) }
            AppLog.i("$name ($ip): ✅ ${System.currentTimeMillis() - t0}мс")
        } catch (e: Exception) {
            AppLog.w("$name ($ip): ❌ ${short(e)}")
        }
    }

    /** Только TLS-рукопожатие, сертификат не проверяем — важно, пропускает ли сеть. */
    private fun tls(name: String, ip: String, sni: String) {
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(InetAddress.getByName(ip), 443), T)
            val ssl = WsConn.insecureFactory().createSocket(raw, sni, 443, true) as SSLSocket
            val p = ssl.sslParameters
            p.serverNames = listOf(SNIHostName(sni))
            ssl.sslParameters = p
            ssl.soTimeout = T
            ssl.startHandshake()
            AppLog.i("$name: ✅")
            ssl.close()
        } catch (e: Exception) {
            AppLog.w("$name: ❌ ${short(e)}")
        } finally {
            try { raw.close() } catch (_: Exception) {}
        }
    }

    private fun short(e: Exception): String =
        (e.javaClass.simpleName + (e.message?.let { ": " + it.take(60) } ?: ""))
}
