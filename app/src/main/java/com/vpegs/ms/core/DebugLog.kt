package com.vpegs.ms.core

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * In-memory + file debug journal for support. Thread-safe, ring buffer.
 */
object DebugLog {
    private const val MAX_LINES = 400
    private const val FILE = "vpegs_debug.log"
    private val lines = CopyOnWriteArrayList<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())
    @Volatile private var appCtx: Context? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        try {
            val f = file(ctx)
            if (f.exists()) {
                val old = f.readLines().takeLast(200)
                lines.clear()
                lines.addAll(old)
            }
        } catch (_: Exception) {}
        i("DebugLog init")
    }

    fun i(msg: String) = add("I", msg)
    fun w(msg: String) = add("W", msg)
    fun e(msg: String, t: Throwable? = null) =
        add("E", if (t != null) "$msg · ${t.javaClass.simpleName}: ${t.message}" else msg)

    private fun add(level: String, msg: String) {
        val line = "${fmt.format(Date())} $level $msg"
        lines.add(line)
        while (lines.size > MAX_LINES) {
            try { lines.removeAt(0) } catch (_: Exception) { break }
        }
        try {
            val ctx = appCtx ?: return
            file(ctx).appendText(line + "\n")
            // trim file if huge
            val f = file(ctx)
            if (f.length() > 256_000) {
                val keep = f.readLines().takeLast(MAX_LINES)
                f.writeText(keep.joinToString("\n") + "\n")
            }
        } catch (_: Exception) {}
    }

    fun snapshot(): String = lines.joinToString("\n")
    fun tail(n: Int = 40): List<String> = lines.takeLast(n.coerceAtLeast(1))

    fun clear(ctx: Context? = appCtx) {
        lines.clear()
        try { ctx?.let { file(it).writeText("") } } catch (_: Exception) {}
        i("log cleared")
    }

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)
}
