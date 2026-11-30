package com.rtwp.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rtwp.app.engine.AppLog
import com.rtwp.app.engine.Diagnostics
import com.rtwp.app.engine.Level
import com.rtwp.app.engine.ProxyEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.material3.CardDefaults

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent { RtwpTheme { Screen() } }
    }
}

private val Brand = Color(0xFF2AABEE)

@Composable
fun RtwpTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Brand)
        else -> lightColorScheme(primary = Brand)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun Screen() {
    val ctx = LocalContext.current
    val settings = remember { Settings(ctx) }
    val running by ProxyService.running.collectAsState()
    val logs by AppLog.lines.collectAsState()

    var port by remember { mutableStateOf(settings.port.toString()) }
    var useCf by remember { mutableStateOf(settings.useCloudflare) }
    var useDoh by remember { mutableStateOf(settings.useDoh) }
    var cfDomain by remember { mutableStateOf(settings.customCfDomain) }
    var secret by remember { mutableStateOf(settings.secret) }
    var errorsOnly by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var activeConns by remember { mutableIntStateOf(0) }
    var diagRunning by remember { mutableStateOf(false) }

    LaunchedEffect(running) {
        while (running) { activeConns = ProxyEngine.activeConnections(); delay(1000) }
        activeConns = 0
    }

    var update by remember { mutableStateOf<Release?>(null) }
    var updateStatus by remember { mutableStateOf("") }
    var checkTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(checkTick) {
        updateStatus = "Проверяю…"
        val res = withContext(Dispatchers.IO) { runCatching { Updater.check() } }
        update = res.getOrNull()
        updateStatus = when {
            res.isFailure -> "Не удалось проверить обновления"
            update == null -> "Последняя версия"
            else -> ""
        }
    }

    fun open(url: String) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {
            Toast.makeText(ctx, "Нет браузера", Toast.LENGTH_SHORT).show()
        }
    }

    fun applyInTelegram() {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(settings.tgLink())))
        } catch (e: ActivityNotFoundException) {
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(settings.httpsLink())))
            } catch (_: Exception) {
                Toast.makeText(ctx, "Telegram не найден", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun copy(text: String, what: String) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText(what, text))
        Toast.makeText(ctx, "$what скопирован", Toast.LENGTH_SHORT).show()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("RTWP", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(
                    "v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }
            Text(
                "Локальный прокси Telegram через WebSocket + защищённый DNS",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            update?.let { u ->
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Доступна версия ${u.version}", fontWeight = FontWeight.SemiBold)
                        if (u.notes.isNotBlank()) Text(
                            u.notes.take(400),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(onClick = { open(u.apkUrl ?: u.pageUrl) }) { Text("Скачать APK") }
                    }
                }
            }

            // --- Статус ---
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(12.dp).background(
                                if (running) Color(0xFF34C759) else Color(0xFF8E8E93), CircleShape
                            )
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                if (running) "Работает" else "Остановлен",
                                fontWeight = FontWeight.SemiBold, fontSize = 18.sp
                            )
                            Text(
                                if (running) "127.0.0.1:${settings.port} · соединений: $activeConns"
                                else "Нажми «Старт», затем «Применить в Telegram»",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Button(
                        onClick = { if (running) ProxyService.stop(ctx) else ProxyService.start(ctx) },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        colors = if (running) ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        ) else ButtonDefaults.buttonColors()
                    ) { Text(if (running) "Стоп" else "Старт", fontSize = 17.sp) }
                    OutlinedButton(
                        onClick = { applyInTelegram() },
                        enabled = running,
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) { Text("Применить в Telegram") }
                }
            }

            // --- Настройки ---
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Настройки", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showSettings = !showSettings }) {
                            Text(if (showSettings) "Скрыть" else "Показать")
                        }
                    }
                    if (showSettings) {
                        if (running) Text(
                            "Изменения применятся после перезапуска прокси",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        SwitchRow(
                            "Защищённый DNS (DoH)",
                            "Адреса серверов через Cloudflare 1.1.1.1 / Google 8.8.8.8 по HTTPS",
                            useDoh
                        ) { useDoh = it; settings.useDoh = it }
                        SwitchRow(
                            "Обход через Cloudflare",
                            "Если прямое WS-подключение к Telegram заблокировано",
                            useCf
                        ) { useCf = it; settings.useCloudflare = it }
                        if (useCf) OutlinedTextField(
                            value = cfDomain,
                            onValueChange = { cfDomain = it.trim(); settings.customCfDomain = cfDomain },
                            label = { Text("Свой CF-воркер: имя.workers.dev или домен") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = port,
                            onValueChange = { v ->
                                port = v.filter(Char::isDigit).take(5)
                                port.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { settings.port = it }
                            },
                            label = { Text("Порт (1024–65535)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Секрет", style = MaterialTheme.typography.labelMedium)
                        Text(secret, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { settings.regenerateSecret(); secret = settings.secret }) {
                                Text("Новый секрет")
                            }
                            OutlinedButton(onClick = { copy(settings.httpsLink(), "Ссылка") }) {
                                Text("Копировать ссылку")
                            }
                        }
                    }
                }
            }

            // --- Лог ---
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Лог", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        FilterChip(
                            selected = errorsOnly,
                            onClick = { errorsOnly = !errorsOnly },
                            label = { Text("Только ошибки") }
                        )
                    }
                    val shown = logs.filter { !errorsOnly || it.level >= Level.WARN }.takeLast(150)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 80.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small)
                            .padding(8.dp)
                    ) {
                        if (shown.isEmpty()) Text(
                            "Пусто",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                        shown.asReversed().forEach { l ->
                            Text(
                                l.format(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                color = when (l.level) {
                                    Level.ERROR -> MaterialTheme.colorScheme.error
                                    Level.WARN -> Color(0xFFE0A000)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            copy(logs.joinToString("\n") { it.format() }, "Лог")
                        }) { Text("Копировать") }
                        OutlinedButton(onClick = { AppLog.clear() }) { Text("Очистить") }
                    }
                    OutlinedButton(
                        onClick = {
                            if (!diagRunning) {
                                diagRunning = true
                                Thread {
                                    try { Diagnostics.run(settings.customCfDomain) } finally { diagRunning = false }
                                }.start()
                            }
                        },
                        enabled = !diagRunning,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (diagRunning) "Диагностика идёт…" else "Диагностика сети") }
                }
            }

            // --- О проекте ---
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("О проекте", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { open(Updater.REPO_URL) }) { Text("GitHub") }
                        Button(onClick = { open(Updater.DONATE_URL) }) { Text("Поддержать") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            updateStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { checkTick++ }) { Text("Проверить обновления") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
