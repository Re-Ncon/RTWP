package com.rtwp.app.engine

import android.util.Base64
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class WsHandshakeException(val code: Int, val location: String, msg: String) : IOException(msg) {
    val isRedirect get() = code in 300..399
}

/**
 * Минимальный WebSocket-клиент (RFC 6455) поверх TLS.
 * Подключаемся к конкретному IP, но с SNI/Host = домен — так IP можно брать
 * из DoH, а не из системного DNS.
 */
class WsConn private constructor(private val sock: Socket) {
    private val input = DataInputStream(BufferedInputStream(sock.inputStream, 64 * 1024))
    private val output = BufferedOutputStream(sock.outputStream, 64 * 1024)
    private val writeLock = Any()
    @Volatile var closed = false
        private set
    @Volatile var lastActivity = System.currentTimeMillis()

    companion object {
        private val rnd = SecureRandom()

        /** Для фронтинга сертификат не проверяем: MTProto внутри и так зашифрован до Telegram. */
        private val trustAll: SSLSocketFactory by lazy {
            val tm = object : javax.net.ssl.X509TrustManager {
                override fun checkClientTrusted(c: Array<java.security.cert.X509Certificate>?, a: String?) {}
                override fun checkServerTrusted(c: Array<java.security.cert.X509Certificate>?, a: String?) {}
                override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
            }
            javax.net.ssl.SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }.socketFactory
        }

        fun insecureFactory(): SSLSocketFactory = trustAll

        /**
         * @param sni если задан — TLS идёт с этим SNI (domain fronting), а Host остаётся [host].
         */
        /** ws:// по порту 80 без TLS: нет SNI, по которому режут домены. MTProto внутри и так зашифрован. */
        fun connectPlain(ip: String, host: String, path: String, timeoutMs: Int): WsConn {
            val raw = Socket()
            try {
                raw.tcpNoDelay = true
                raw.keepAlive = true
                raw.connect(InetSocketAddress(InetAddress.getByName(ip), 80), timeoutMs)
                raw.soTimeout = timeoutMs
                val ws = WsConn(raw)
                ws.handshake(host, path)
                raw.soTimeout = 0
                return ws
            } catch (e: Exception) {
                try { raw.close() } catch (_: Exception) {}
                throw e
            }
        }

        fun connect(ip: String, host: String, path: String, timeoutMs: Int, sni: String? = null): WsConn {
            val raw = Socket()
            try {
                raw.tcpNoDelay = true
                raw.keepAlive = true
                raw.connect(InetSocketAddress(InetAddress.getByName(ip), 443), timeoutMs)
                val tlsName = sni ?: host
                val factory = if (sni != null) trustAll else SSLSocketFactory.getDefault() as SSLSocketFactory
                val ssl = factory.createSocket(raw, tlsName, 443, true) as SSLSocket
                val p = ssl.sslParameters
                p.serverNames = listOf(SNIHostName(tlsName))
                ssl.sslParameters = p
                ssl.soTimeout = timeoutMs
                ssl.startHandshake()
                if (sni == null && !HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) {
                    ssl.close()
                    throw IOException("TLS: сертификат не для $host")
                }
                val ws = WsConn(ssl)
                ws.handshake(host, path)
                ssl.soTimeout = 0
                return ws
            } catch (e: Exception) {
                try { raw.close() } catch (_: Exception) {}
                throw e
            }
        }
    }

    private fun handshake(host: String, path: String) {
        val keyBytes = ByteArray(16).also { rnd.nextBytes(it) }
        val key = Base64.encodeToString(keyBytes, Base64.NO_WRAP)
        val req = "GET $path HTTP/1.1\r\n" +
            "Host: $host\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Key: $key\r\n" +
            "Sec-WebSocket-Version: 13\r\n" +
            "Sec-WebSocket-Protocol: binary\r\n\r\n"
        output.write(req.toByteArray(Charsets.US_ASCII))
        output.flush()

        val head = StringBuilder()
        var matched = 0
        val tail = "\r\n\r\n"
        while (matched < 4) {
            val c = input.read()
            if (c < 0) throw IOException("WS: соединение закрыто при рукопожатии")
            head.append(c.toChar())
            matched = if (c.toChar() == tail[matched]) matched + 1 else if (c == '\r'.code) 1 else 0
            if (head.length > 16384) throw IOException("WS: слишком длинный ответ")
        }
        val lines = head.split("\r\n")
        val status = lines.firstOrNull().orEmpty()
        val code = status.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
        if (code != 101) {
            val loc = lines.firstOrNull { it.startsWith("location:", true) }
                ?.substringAfter(':')?.trim().orEmpty()
            throw WsHandshakeException(code, loc, "WS: $status")
        }
    }

    fun send(data: ByteArray) = sendBatch(listOf(data))

    fun sendBatch(parts: List<ByteArray>) {
        synchronized(writeLock) {
            for (p in parts) writeFrame(0x2, p)
            output.flush()
        }
        lastActivity = System.currentTimeMillis()
    }

    fun sendPing() {
        synchronized(writeLock) {
            writeFrame(0x9, ByteArray(0))
            output.flush()
        }
    }

    private fun writeFrame(opcode: Int, data: ByteArray) {
        val len = data.size
        output.write(0x80 or opcode)
        when {
            len < 126 -> output.write(0x80 or len)
            len < 65536 -> {
                output.write(0x80 or 126)
                output.write(len ushr 8); output.write(len and 0xFF)
            }
            else -> {
                output.write(0x80 or 127)
                for (i in 7 downTo 0) output.write(((len.toLong() ushr (8 * i)) and 0xFF).toInt())
            }
        }
        val mask = ByteArray(4).also { rnd.nextBytes(it) }
        output.write(mask)
        val masked = ByteArray(len)
        for (i in 0 until len) masked[i] = (data[i].toInt() xor mask[i and 3].toInt()).toByte()
        output.write(masked)
    }

    /** Следующее бинарное сообщение или null, если сервер закрыл соединение. */
    fun recv(): ByteArray? {
        var acc: java.io.ByteArrayOutputStream? = null
        while (true) {
            val b0 = input.read()
            if (b0 < 0) return null
            val b1 = input.readUnsignedByte()
            val fin = b0 and 0x80 != 0
            val opcode = b0 and 0x0F
            val masked = b1 and 0x80 != 0
            var len = (b1 and 0x7F).toLong()
            if (len == 126L) len = input.readUnsignedShort().toLong()
            else if (len == 127L) len = input.readLong()
            if (len < 0 || len > 16L * 1024 * 1024) throw IOException("WS: кривая длина фрейма $len")
            val mask = if (masked) ByteArray(4).also { input.readFully(it) } else null
            val payload = ByteArray(len.toInt())
            input.readFully(payload)
            if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
            lastActivity = System.currentTimeMillis()

            when (opcode) {
                0x8 -> {
                    closed = true
                    return null
                }
                0x9 -> {
                    synchronized(writeLock) { writeFrame(0xA, payload); output.flush() }
                    continue
                }
                0xA -> continue
                0x0, 0x1, 0x2 -> {
                    if (fin && acc == null) return payload
                    if (acc == null) acc = java.io.ByteArrayOutputStream()
                    acc.write(payload)
                    if (fin) return acc.toByteArray()
                }
                else -> continue
            }
        }
    }

    fun close() {
        if (closed) {
            try { sock.close() } catch (_: Exception) {}
            return
        }
        closed = true
        try {
            synchronized(writeLock) { writeFrame(0x8, byteArrayOf(0x03, 0xE8.toByte())); output.flush() }
        } catch (_: Exception) {}
        try { sock.close() } catch (_: Exception) {}
    }
}
