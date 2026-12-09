package com.vpegs.ms.core

import android.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Decode subscription headers and format traffic / expiry for UI. */
object SubMeta {

    /** Normalize expire to epoch millis (handles sec or ms). */
    fun expireMillis(expireAt: Long): Long {
        if (expireAt <= 0L) return 0L
        // Unix seconds until ~year 2286 fit in < 1e10
        return if (expireAt < 10_000_000_000L) expireAt * 1000L else expireAt
    }

    /**
     * Human remaining time: years / months / days / hours as needed.
     * Years only if ≥ 12 months left; months if ≥ 30 days; etc.
     */
    fun formatRemaining(expireAt: Long): String {
        val end = expireMillis(expireAt)
        if (end <= 0L) return ""
        var sec = ((end - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
        if (sec <= 0L) return "истекла"

        val years = sec / (365L * 86400L)
        sec %= (365L * 86400L)
        val months = sec / (30L * 86400L)
        sec %= (30L * 86400L)
        val days = sec / 86400L
        sec %= 86400L
        val hours = sec / 3600L

        val parts = mutableListOf<String>()
        when {
            years >= 1L -> {
                parts += "${years}г"
                if (months > 0) parts += "${months}мес"
                if (days > 0 && years < 3) parts += "${days}д"
            }
            months >= 1L -> {
                parts += "${months}мес"
                if (days > 0) parts += "${days}д"
                if (hours > 0 && months < 3) parts += "${hours}ч"
            }
            days >= 1L -> {
                parts += "${days}д"
                if (hours > 0) parts += "${hours}ч"
            }
            else -> {
                if (hours > 0) parts += "${hours}ч"
                val mins = (sec % 3600L) / 60L
                if (mins > 0 || parts.isEmpty()) parts += "${mins}м"
            }
        }
        return "ещё " + parts.joinToString(" ")
    }

    fun formatExpireDate(expireAt: Long): String {
        val end = expireMillis(expireAt)
        if (end <= 0L) return ""
        val fmt = java.text.SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
        return "до ${fmt.format(java.util.Date(end))}"
    }

    /** Decode announce / profile-title (plain or base64:…). */
    fun decodeHeader(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val s = raw.trim()
        val payload = when {
            s.startsWith("base64:", ignoreCase = true) -> s.substring(7).trim()
            looksLikeBase64(s) -> s
            else -> return s
        }
        return try {
            val bytes = Base64.decode(payload, Base64.DEFAULT)
            val text = String(bytes, Charsets.UTF_8).trim()
            if (text.isNotEmpty() && text.any { it.isLetter() || it in " \n\t.,!?—" }) text else s
        } catch (_: Exception) {
            s
        }
    }

    private fun looksLikeBase64(s: String): Boolean {
        if (s.length < 16 || s.length % 4 != 0) return false
        if (s.any { it.isWhitespace() }) return false
        return s.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
    }

    /** Extract traffic multiplier like x8 / х10 from server name. */
    fun trafficMultiplier(name: String): String? {
        val m = Regex("""[xхXХ]\s*(\d{1,3})""", RegexOption.IGNORE_CASE).find(name) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: return null
        if (n < 2) return null
        return "x$n"
    }
}
