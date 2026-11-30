package com.rtwp.app

import android.content.Context
import com.rtwp.app.engine.toHex
import java.security.SecureRandom

class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("rtwp", Context.MODE_PRIVATE)

    var port: Int
        get() = p.getInt("port", 1443)
        set(v) = p.edit().putInt("port", v).apply()

    var secret: String
        get() = p.getString("secret", null) ?: newSecret().also { secret = it }
        set(v) = p.edit().putString("secret", v).apply()

    var useCloudflare: Boolean
        get() = p.getBoolean("cf", true)
        set(v) = p.edit().putBoolean("cf", v).apply()

    var useDoh: Boolean
        get() = p.getBoolean("doh", true)
        set(v) = p.edit().putBoolean("doh", v).apply()

    var customCfDomain: String
        get() = p.getString("cf_domain", "") ?: ""
        set(v) = p.edit().putString("cf_domain", v).apply()

    fun regenerateSecret() { secret = newSecret() }

    /** Ссылка на прокси: dd-префикс = padded intermediate. */
    fun tgLink(): String = "tg://proxy?server=127.0.0.1&port=$port&secret=dd$secret"
    fun httpsLink(): String = "https://t.me/proxy?server=127.0.0.1&port=$port&secret=dd$secret"

    companion object {
        fun newSecret(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHex()
    }
}
