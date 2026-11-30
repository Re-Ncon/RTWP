package com.rtwp.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.net.ConnectivityManager
import android.net.Network
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.rtwp.app.engine.AppLog
import com.rtwp.app.engine.Doh
import com.rtwp.app.engine.ProxyEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class ProxyService : Service() {
    private var engine: ProxyEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    companion object {
        private const val CHANNEL = "rtwp_proxy"
        private const val NOTIF_ID = 1
        private const val ACTION_STOP = "com.rtwp.app.STOP"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running

        fun start(ctx: Context) =
            ContextCompat.startForegroundService(ctx, Intent(ctx, ProxyService::class.java))

        fun stop(ctx: Context) =
            ctx.startService(Intent(ctx, ProxyService::class.java).setAction(ACTION_STOP))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        val s = Settings(this)
        startInForeground(s.port)
        if (engine == null) {
            Doh.enabled = s.useDoh
            val e = ProxyEngine(s.port, s.secret, s.useCloudflare, s.customCfDomain)
            try {
                e.start()
                engine = e
                _running.value = true
                acquireWakeLock()
                watchNetwork()
            } catch (ex: Exception) {
                AppLog.e("Не удалось открыть порт ${s.port}: ${ex.message}")
                shutdown()
            }
        }
        return START_STICKY
    }

    private fun startInForeground(port: Int) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Работа прокси", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ProxyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_proxy)
            .setContentTitle("RTWP работает")
            .setContentText("127.0.0.1:$port")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Остановить", stop)
            .build()
        ServiceCompat.startForeground(
            this, NOTIF_ID, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
    }

    private fun acquireWakeLock() {
        if (wakeLock != null) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RTWP::proxy").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    /** Wi-Fi ↔ мобильный: у сетей разные блокировки, подбираем способ заново. */
    private fun watchNetwork() {
        if (netCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java)
        var current: Network? = null
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val prev = current
                current = network
                if (prev != null && prev != network) engine?.onNetworkChanged()
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            netCallback = cb
        } catch (e: Exception) {
            AppLog.w("Не удалось следить за сменой сети: ${e.message}")
        }
    }

    private fun unwatchNetwork() {
        netCallback?.let {
            try { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } catch (_: Exception) {}
        }
        netCallback = null
    }

    private fun shutdown() {
        unwatchNetwork()
        engine?.stop()
        engine = null
        _running.value = false
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        unwatchNetwork()
        engine?.stop()
        engine = null
        _running.value = false
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}
