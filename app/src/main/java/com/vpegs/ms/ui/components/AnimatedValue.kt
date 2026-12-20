package com.vpegs.ms.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Smooth text swap for status strings (IP, labels).
 */
@Composable
fun AnimatedText(
    text: String,
    color: Color,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    fontWeight: FontWeight? = null,
    modifier: Modifier = Modifier
) {
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (fadeIn(tween(180)) + slideInVertically { it / 4 }) togetherWith
                (fadeOut(tween(120)) + slideOutVertically { -it / 5 })
        },
        label = "animText",
        modifier = modifier
    ) { t ->
        Text(t, color = color, style = style, fontWeight = fontWeight)
    }
}

/**
 * Animated numeric counter with unit suffix (MB, KB/s, ms).
 * Skips animation when delta is tiny to avoid flicker on high-rate traffic.
 */
@Composable
fun AnimatedBytes(
    bytes: Long,
    color: Color,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    fontWeight: FontWeight = FontWeight.SemiBold,
    modifier: Modifier = Modifier
) {
    val formatted = remember(bytes) { formatBytesLocal(bytes) }
    AnimatedContent(
        targetState = formatted,
        transitionSpec = {
            (fadeIn(tween(160)) + slideInVertically { it / 5 }) togetherWith
                (fadeOut(tween(100)) + slideOutVertically { -it / 6 })
        },
        label = "bytes",
        modifier = modifier
    ) { t ->
        Text(t, color = color, style = style, fontWeight = fontWeight, textAlign = TextAlign.Center)
    }
}

@Composable
fun AnimatedSpeed(
    bytesPerSec: Long,
    color: Color,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    modifier: Modifier = Modifier
) {
    val formatted = remember(bytesPerSec) { formatSpeedLocal(bytesPerSec) }
    AnimatedContent(
        targetState = formatted,
        transitionSpec = {
            fadeIn(tween(140)) togetherWith fadeOut(tween(100))
        },
        label = "speed",
        modifier = modifier
    ) { t ->
        Text(t, color = color, style = style, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
fun AnimatedMs(
    ms: Int?,
    color: Color,
    style: TextStyle = MaterialTheme.typography.labelMedium,
    modifier: Modifier = Modifier
) {
    val label = when {
        ms == null -> "—"
        ms < 0 -> "н/д"
        else -> "$ms ms"
    }
    AnimatedContent(
        targetState = label,
        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(100)) },
        label = "ms",
        modifier = modifier
    ) { t ->
        Text(t, color = color, style = style, fontWeight = FontWeight.Medium)
    }
}

/** Smooth progress 0..1 without resetting to 0. */
@Composable
fun rememberSmoothProgress(target: Float, durationMs: Int = 500): State<Float> {
    val anim = remember { Animatable(target.coerceIn(0f, 1f)) }
    LaunchedEffect(target) {
        anim.animateTo(target.coerceIn(0f, 1f), tween(durationMs))
    }
    return anim.asState()
}

private fun formatBytesLocal(b: Long): String {
    if (b < 1024) return "$b B"
    val kb = b / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}

private fun formatSpeedLocal(bps: Long): String {
    if (bps < 1024) return "$bps B/s"
    val kb = bps / 1024.0
    if (kb < 1024) return "${kb.roundToInt()} KB/s"
    return String.format("%.1f MB/s", kb / 1024.0)
}
