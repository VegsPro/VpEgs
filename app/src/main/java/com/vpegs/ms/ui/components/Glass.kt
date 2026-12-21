package com.vpegs.ms.ui.components

import androidx.compose.animation.core.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.vpegs.ms.data.Protocol
import com.vpegs.ms.data.ServerNode
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.ui.theme.LocalGlassEnabled
import androidx.compose.ui.unit.dp

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val glassOn = LocalGlassEnabled.current
    val shape = RoundedCornerShape(20.dp)
    // Light themes need dark translucent glass; dark themes use light frost
    val bg = when {
        glassOn && GlassIsLight -> Color.White.copy(alpha = 0.72f)
        glassOn -> Color.White.copy(alpha = 0.08f)
        else -> GlassSurfaceHigh
    }
    val border = when {
        glassOn && GlassIsLight -> Color.Black.copy(alpha = 0.10f)
        glassOn -> Color.White.copy(alpha = 0.16f)
        else -> GlassBorder
    }
    var mod = modifier
        .clip(shape)
        .background(bg)
        .border(1.dp, border, shape)
    if (onClick != null) mod = mod.clickable(onClick = onClick)
    Column(mod.padding(16.dp), content = content)
}

@Composable
fun ProtocolBadge(p: Protocol) {
    val c = Color(p.color)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = c.copy(0.15f),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.copy(0.35f))
    ) {
        Text(p.display, Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium, color = c, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
    }
}

@Composable
fun TrafficBadge(label: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = GlassPrimary.copy(0.18f),
        border = androidx.compose.foundation.BorderStroke(1.dp, GlassPrimary.copy(0.4f))
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            color = GlassPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        )
    }
}

@Composable
fun LatencyText(ms: Int?) {
    when {
        ms == null -> Text("—", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
        ms < 0 -> Text("н/д", style = MaterialTheme.typography.labelMedium, color = GlassDanger)
        else -> {
            val c = when {
                ms < 80 -> GlassAccent
                ms < 180 -> GlassWarning
                else -> GlassDanger
            }
            Text("${ms} ms", style = MaterialTheme.typography.labelMedium, color = c, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun ServerRow(server: ServerNode, onClick: () -> Unit, onFav: () -> Unit) {
    val selected = server.isSelected
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) GlassPrimary.copy(0.12f) else GlassSurfaceHigh)
            .border(1.dp, if (selected) GlassPrimary.copy(0.5f) else GlassBorder, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(server.flag, fontSize = 26.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(server.name, style = MaterialTheme.typography.titleMedium, color = GlassText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProtocolBadge(server.protocol)
                    val mult = com.vpegs.ms.core.SubMeta.trafficMultiplier(server.name)
                    if (mult != null) TrafficBadge(mult)
                }
                Spacer(Modifier.width(8.dp))
                LatencyText(server.latencyMs)
            }
        }
        IconButton(onClick = onFav) {
            Icon(if (server.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder, null,
                tint = if (server.isFavorite) GlassWarning else GlassTextMuted)
        }
    }
}

@Composable
fun GlassPowerButton(connected: Boolean, connecting: Boolean, onClick: () -> Unit) {
    val active = connected || connecting
    val ring = when {
        connected -> GlassAccent
        connecting -> GlassPrimary
        else -> GlassTextMuted
    }
    val targetScale = when {
        connecting -> 0.94f
        connected -> 1.03f
        else -> 1f
    }
    val btnScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = targetScale,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.7f,
            stiffness = 300f
        ),
        label = "btnScale"
    )
    val fillAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (connected) 0.18f else if (connecting) 0.1f else 0.04f,
        animationSpec = androidx.compose.animation.core.tween(350),
        label = "fill"
    )
    val elev by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (connected) 12f else if (connecting) 4f else 2f,
        animationSpec = androidx.compose.animation.core.tween(300),
        label = "elev"
    )
    // Soft pulse only when connected
    val inf = rememberInfiniteTransition(label = "pulse")
    val pulse by inf.animateFloat(
        0.9f, 1.08f,
        infiniteRepeatable(
            tween(if (connected) 1600 else 12_000, easing = EaseInOut),
            RepeatMode.Reverse
        ),
        label = "pulse"
    )
    Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
        // Outer glow ring
        Box(
            Modifier
                .size(168.dp)
                .scale(if (connected) pulse else 1f)
                .background(
                    Brush.radialGradient(
                        listOf(ring.copy(alpha = if (active) 0.28f else 0.06f), Color.Transparent)
                    ),
                    CircleShape
                )
        )
        Surface(
            onClick = onClick,
            modifier = Modifier
                .size(132.dp)
                .scale(btnScale),
            shape = CircleShape,
            color = GlassSurfaceHigh.copy(alpha = 0.95f),
            border = androidx.compose.foundation.BorderStroke(
                width = if (connected) 2.5.dp else 1.5.dp,
                brush = Brush.sweepGradient(
                    listOf(ring, ring.copy(0.35f), ring.copy(0.15f), ring)
                )
            ),
            shadowElevation = elev.dp
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(ring.copy(alpha = fillAlpha), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.animation.AnimatedContent(
                    targetState = when {
                        connecting -> "…"
                        connected -> "ON"
                        else -> "OFF"
                    },
                    transitionSpec = {
                        (fadeIn(tween(180)) + scaleIn(initialScale = 0.85f)) togetherWith
                            (fadeOut(tween(120)) + scaleOut(targetScale = 0.9f))
                    },
                    label = "powerLabel"
                ) { label ->
                    if (connecting) {
                        CircularProgressIndicator(
                            Modifier.size(40.dp),
                            color = GlassPrimary,
                            strokeWidth = 3.dp
                        )
                    } else {
                        Text(
                            label,
                            style = MaterialTheme.typography.displayLarge,
                            color = if (connected) GlassAccent else GlassTextMuted,
                            fontWeight = FontWeight.Bold,
                            fontSize = 32.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun ActionChip(
    label: String,
    loading: Boolean = false,
    accent: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val bg = if (accent) GlassPrimary.copy(0.2f) else GlassSurfaceHigh
    val border = if (accent) GlassPrimary.copy(0.5f) else GlassBorder
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = androidx.compose.foundation.BorderStroke(1.dp, border),
        modifier = Modifier
            .height(44.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = GlassPrimarySoft)
            else Text(label, style = MaterialTheme.typography.labelLarge, color = GlassText)
        }
    }
}

@Composable
fun StatPill(title: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(GlassSurfaceHigh)
            .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
        Spacer(Modifier.height(4.dp))
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                (fadeIn(tween(160)) + slideInVertically { it / 5 }) togetherWith
                    (fadeOut(tween(100)) + slideOutVertically { -it / 6 })
            },
            label = "statPill"
        ) { v ->
            Text(v, style = MaterialTheme.typography.titleMedium, color = GlassText, fontWeight = FontWeight.SemiBold)
        }
    }
}


@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val glassOn = LocalGlassEnabled.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = if (glassOn) GlassPrimary.copy(0.45f) else GlassPrimary.copy(0.65f),
            checkedBorderColor = if (glassOn) Color.White.copy(0.35f) else GlassPrimary.copy(0.8f),
            uncheckedThumbColor = if (glassOn) Color.White.copy(0.9f) else GlassTextMuted,
            uncheckedTrackColor = if (glassOn) Color.White.copy(0.08f) else GlassSurfaceHigh,
            uncheckedBorderColor = if (glassOn) Color.White.copy(0.2f) else GlassBorder
        )
    )
}

@Composable
fun GlassProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    label: String? = null
) {
    val anim by androidx.compose.animation.core.animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = androidx.compose.animation.core.tween(420),
        label = "progress"
    )
    Column(modifier.fillMaxWidth()) {
        if (!label.isNullOrBlank()) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
            Spacer(Modifier.height(6.dp))
        }
        if (progress <= 0.02f && !label.isNullOrBlank()) {
            // Indeterminate-style thin pulse when percent unknown
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = GlassPrimary,
                trackColor = GlassBorder.copy(alpha = 0.5f)
            )
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(GlassBorder.copy(alpha = 0.5f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(anim)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            Brush.horizontalGradient(listOf(GlassPrimary, GlassAccent))
                        )
                )
            }
        }
    }
}
