package com.vpegs.ms.core

import android.os.SystemClock
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Happ-inspired delay testing:
 * - TCP RTT to endpoint (not VPN quality)
 * - Never reports 0 ms as success
 * - Suspicious sub-5ms on public endpoints are re-checked
 */
object PingEngine {

    data class Result(
        val tcpMs: Int?,          // null = unreachable
        val status: Status
    ) {
        enum class Status { OK, TIMEOUT, ERROR, SUSPICIOUS, UNCHECKED }
    }

    private val active = AtomicInteger(0)

    fun tcpPing(host: String, port: Int, timeoutMs: Int = 3000): Result {
        if (host.isBlank() || port <= 0 || port > 65535) {
            return Result(null, Result.Status.ERROR)
        }
        // Never probe loopback as "server"
        if (host == "127.0.0.1" || host == "::1" || host.equals("localhost", true)) {
            return Result(null, Result.Status.ERROR)
        }
        return try {
            active.incrementAndGet()
            val t0 = SystemClock.elapsedRealtime()
            Socket().use { s ->
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(host, port), timeoutMs)
            }
            var ms = (SystemClock.elapsedRealtime() - t0).toInt()
            if (ms <= 0) ms = 1
            // Sub-5ms to public internet is rare; re-probe once
            if (ms < 5 && !isPrivateHost(host)) {
                val t1 = SystemClock.elapsedRealtime()
                try {
                    Socket().use { s ->
                        s.tcpNoDelay = true
                        s.connect(InetSocketAddress(host, port), timeoutMs)
                    }
                    ms = (SystemClock.elapsedRealtime() - t1).toInt().coerceAtLeast(1)
                } catch (_: Exception) {
                    return Result(null, Result.Status.TIMEOUT)
                }
                if (ms < 5) {
                    // Keep value but mark suspicious so ranking can deprioritize
                    return Result(ms, Result.Status.SUSPICIOUS)
                }
            }
            Result(ms, Result.Status.OK)
        } catch (_: Exception) {
            Result(null, Result.Status.TIMEOUT)
        } finally {
            active.decrementAndGet()
        }
    }

    /**
     * Latency for UI/sort: null = unknown/down; never 0.
     * Suspicious results still return ms but callers may filter.
     */
    fun tcpMsOrNull(host: String, port: Int, timeoutMs: Int = 3000): Int? =
        tcpPing(host, port, timeoutMs).tcpMs

    suspend fun probeMany(
        targets: List<Pair<String, Pair<String, Int>>>, // id to host:port
        parallelism: Int = 8,
        timeoutMs: Int = 3000
    ): Map<String, Result> = withContext(Dispatchers.IO) {
        val sem = Semaphore(parallelism.coerceIn(1, 16))
        coroutineScope {
            targets.map { (id, hp) ->
                async {
                    sem.withPermit {
                        id to tcpPing(hp.first, hp.second, timeoutMs)
                    }
                }
            }.awaitAll().toMap()
        }
    }

    private fun isPrivateHost(host: String): Boolean {
        if (host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("127.")) return true
        if (host.startsWith("172.")) {
            val second = host.substringAfter('.').substringBefore('.').toIntOrNull() ?: return false
            return second in 16..31
        }
        return false
    }
}
