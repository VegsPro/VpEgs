package com.vpegs.ms.labs

import android.content.Context
import android.os.SystemClock
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.data.Prefs
import com.vpegs.ms.vpn.VpEgsVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object MstrLabsPrefs {
    fun turbo(ctx: Context) = Prefs.mstrLabsTurbo(ctx)
    fun setTurbo(ctx: Context, v: Boolean) = Prefs.setMstrLabsTurbo(ctx, v)

    fun smartSelect(ctx: Context) = Prefs.mstrLabsSmart(ctx)
    fun setSmartSelect(ctx: Context, v: Boolean) = Prefs.setMstrLabsSmart(ctx, v)

    fun diagnostics(ctx: Context) = Prefs.mstrLabsDiag(ctx)
    fun setDiagnostics(ctx: Context, v: Boolean) = Prefs.setMstrLabsDiag(ctx, v)

    fun prism(ctx: Context) = Prefs.mstrLabsPrism(ctx)
    fun setPrism(ctx: Context, v: Boolean) = Prefs.setMstrLabsPrism(ctx, v)

    fun adaptive(ctx: Context) = Prefs.mstrLabsAdaptive(ctx)
    fun setAdaptive(ctx: Context, v: Boolean) {
        Prefs.setMstrLabsAdaptive(ctx, v)
        if (v) AdaptiveOptimizer.start() else AdaptiveOptimizer.stop()
    }

    fun disableAll(ctx: Context) {
        Prefs.mstrLabsDisableAll(ctx)
        AdaptiveOptimizer.stop()
        PrismDownloadEngine.cancel()
        DebugLog.i("mstrlabs: all off")
    }
}

data class DiagResult(
    val socksLocal: Boolean = false,
    val socksMs: Int = -1,
    val remoteTcp: Boolean = false,
    val remoteMs: Int = -1,
    val dnsOk: Boolean = false,
    val dnsMs: Int = -1,
    val internetViaVpn: Boolean = false,
    val internetMs: Int = -1,
    val tunActive: Boolean = false,
    val summary: String = ""
)

object AdvancedNetworkDiagnostics {
    suspend fun run(ctx: Context): DiagResult = withContext(Dispatchers.IO) {
        val tun = VpEgsVpnService.isConnected
        var socksOk = false
        var socksMs = -1
        val t0 = SystemClock.elapsedRealtime()
        try {
            Socket().use { s ->
                s.soTimeout = 2500
                s.connect(InetSocketAddress("127.0.0.1", 10808), 2500)
                socksOk = true
                socksMs = (SystemClock.elapsedRealtime() - t0).toInt()
            }
        } catch (_: Exception) {}

        var remoteOk = false
        var remoteMs = -1
        if (socksOk) {
            val tr = SystemClock.elapsedRealtime()
            try {
                val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", 10808))
                Socket(proxy).use { s ->
                    s.soTimeout = 4000
                    s.connect(InetSocketAddress("1.1.1.1", 443), 4000)
                    remoteOk = true
                    remoteMs = (SystemClock.elapsedRealtime() - tr).toInt()
                }
            } catch (_: Exception) {}
        }

        var dnsOk = false
        var dnsMs = -1
        val td = SystemClock.elapsedRealtime()
        try {
            val addrs = java.net.InetAddress.getAllByName("one.one.one.one")
            dnsOk = addrs.isNotEmpty()
            dnsMs = (SystemClock.elapsedRealtime() - td).toInt()
        } catch (_: Exception) {}

        var netOk = false
        var netMs = -1
        if (socksOk) {
            val tn = SystemClock.elapsedRealtime()
            try {
                val client = OkHttpClient.Builder()
                    .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", 10808)))
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build()
                val resp = client.newCall(
                    Request.Builder().url("https://cp.cloudflare.com/generate_204").get().build()
                ).execute()
                netOk = resp.code in 200..299 || resp.code == 204
                resp.close()
                netMs = (SystemClock.elapsedRealtime() - tn).toInt()
            } catch (_: Exception) {}
        }

        val summary = buildString {
            append(if (tun) "TUN↑ " else "TUN↓ ")
            append(if (socksOk) "SOCKS↑${socksMs}ms " else "SOCKS↓ ")
            append(if (remoteOk) "REMOTE↑${remoteMs}ms " else "REMOTE↓ ")
            append(if (dnsOk) "DNS↑${dnsMs}ms " else "DNS↓ ")
            append(if (netOk) "NET↑${netMs}ms" else "NET↓")
        }
        DebugLog.i("mstrlabs diag: $summary")
        DiagResult(socksOk, socksMs, remoteOk, remoteMs, dnsOk, dnsMs, netOk, netMs, tun, summary)
    }
}

object SmartServerSelector {
    data class Score(val latencyMs: Int, val lossEstimate: Float, val score: Double)

    fun score(samplesMs: List<Int>): Score {
        if (samplesMs.isEmpty()) return Score(-1, 1f, 99999.0)
        val ok = samplesMs.filter { it > 0 }
        val loss = 1f - ok.size.toFloat() / samplesMs.size
        val avg = if (ok.isEmpty()) 9999.0 else ok.average()
        val jitter = if (ok.size >= 2) {
            ok.zipWithNext { a, b -> kotlin.math.abs(a - b) }.average()
        } else 0.0
        val s = avg + jitter * 0.5 + loss * 2000.0
        return Score(if (ok.isEmpty()) -1 else avg.toInt(), loss, s)
    }
}

object TurboEngine {
    @Volatile var lastLatencyMs: Int = -1
    @Volatile var lastSpeedHint: String = "—"
    @Volatile var lastNote: String = "Выключен"

    fun onSample(latencyMs: Int, speedUp: String, speedDown: String) {
        lastLatencyMs = latencyMs
        lastSpeedHint = "↑$speedUp ↓$speedDown"
        lastNote = when {
            latencyMs < 0 -> "Нет данных"
            latencyMs < 80 -> "Задержка низкая"
            latencyMs < 180 -> "Задержка средняя"
            else -> "Задержка высокая — смените сервер при необходимости"
        }
    }
}

object AdaptiveOptimizer {
    private val running = AtomicBoolean(false)
    @Volatile var lastAdvice: String = "Выключен"

    fun start() {
        if (!running.compareAndSet(false, true)) return
        lastAdvice = "Мониторинг…"
        DebugLog.i("mstrlabs adaptive: start")
    }

    fun stop() {
        running.set(false)
        lastAdvice = "Выключен"
        DebugLog.i("mstrlabs adaptive: stop")
    }

    fun isRunning() = running.get()

    fun onLatency(ms: Int) {
        if (!running.get()) return
        lastAdvice = when {
            ms < 0 -> "Нет измерения"
            ms < 100 -> "Стабильно"
            ms < 250 -> "Задержка растёт"
            else -> "Рекомендуется другой сервер"
        }
    }
}

object PrismDownloadEngine {
    data class Job(
        val url: String,
        val fileName: String,
        @Volatile var progress: Float = 0f,
        @Volatile var speedBps: Long = 0,
        @Volatile var status: String = "idle",
        @Volatile var segments: Int = 0,
        val cancel: AtomicBoolean = AtomicBoolean(false)
    )

    @Volatile var active: Job? = null

    suspend fun download(url: String, destFile: java.io.File, connections: Int = 4): Job {
        val job = Job(url, destFile.name)
        active = job
        job.status = "starting"
        withContext(Dispatchers.IO) {
            try {
                val client = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .build()
                val head = client.newCall(Request.Builder().url(url).head().build()).execute()
                val len = head.header("Content-Length")?.toLongOrNull() ?: -1L
                val acceptRanges = head.header("Accept-Ranges")?.contains("bytes", true) == true
                head.close()
                if (len <= 0 || !acceptRanges) {
                    job.status = "single"
                    job.segments = 1
                    val resp = client.newCall(Request.Builder().url(url).get().build()).execute()
                    resp.body?.byteStream()?.use { input ->
                        destFile.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            val t0 = SystemClock.elapsedRealtime()
                            while (true) {
                                if (job.cancel.get()) { job.status = "cancelled"; return@withContext }
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                done += n
                                val dt = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1)
                                job.speedBps = done * 1000 / dt
                                if (len > 0) job.progress = (done.toFloat() / len).coerceIn(0f, 1f)
                            }
                        }
                    }
                    resp.close()
                    job.progress = 1f
                    job.status = "done"
                    return@withContext
                }
                val parts = connections.coerceIn(2, 8)
                job.segments = parts
                job.status = "multi"
                val chunk = len / parts
                val tmpParts = (0 until parts).map { java.io.File(destFile.parentFile, "${destFile.name}.part$it") }
                coroutineScope {
                    val tasks = (0 until parts).map { i ->
                        async(Dispatchers.IO) {
                            val start = i * chunk
                            val end = if (i == parts - 1) len - 1 else (start + chunk - 1)
                            val req = Request.Builder().url(url)
                                .header("Range", "bytes=$start-$end").get().build()
                            val resp = client.newCall(req).execute()
                            resp.body?.byteStream()?.use { input ->
                                tmpParts[i].outputStream().use { out ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        if (job.cancel.get()) break
                                        val n = input.read(buf)
                                        if (n <= 0) break
                                        out.write(buf, 0, n)
                                    }
                                }
                            }
                            resp.close()
                        }
                    }
                    tasks.forEach { it.await() }
                }
                if (job.cancel.get()) {
                    job.status = "cancelled"
                    tmpParts.forEach { it.delete() }
                    return@withContext
                }
                destFile.outputStream().use { out ->
                    tmpParts.forEach { p ->
                        p.inputStream().use { it.copyTo(out) }
                        p.delete()
                    }
                }
                job.progress = 1f
                job.status = "done"
            } catch (e: Exception) {
                job.status = "error: ${e.message}"
                DebugLog.e("prism", e)
            }
        }
        return job
    }

    fun cancel() {
        active?.cancel?.set(true)
        active?.status = "cancelled"
    }
}
