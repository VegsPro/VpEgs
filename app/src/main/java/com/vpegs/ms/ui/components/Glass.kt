package com.vpegs.ms.ui.components

import androidx.compose.animation.core.*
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
    if (ms == null) return
    val c = when { ms < 50 -> GlassAccent; ms < 100 -> GlassWarning; else -> GlassDanger }
    Text("${ms} ms", style = MaterialTheme.typography.labelMedium, color = c, fontWeight = FontWeight.Medium)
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
    // Light pulse only while connected — no infinite work when OFF
    val active = connected || connecting
    val inf = rememberInfiniteTransition(label = "p")
    val animScale by inf.animateFloat(
        1f, if (active) 1.04f else 1f,
        infiniteRepeatable(tween(if (active) 1200 else 10_000, easing = EaseInOut), RepeatMode.Reverse),
        label = "s"
    )
    val animGlow by inf.animateFloat(
        if (active) 0.25f else 0.08f,
        if (connected) 0.5f else 0.12f,
        infiniteRepeatable(tween(if (active) 1400 else 10_000), RepeatMode.Reverse),
        label = "g"
    )
    val scale = if (active) animScale else 1f
    val glow = if (active) animGlow else 0.08f
    val ring = when {
        connected -> GlassAccent
        connecting -> GlassPrimarySoft
        else -> GlassTextMuted
    }
    Box(Modifier.size(170.dp), contentAlignment = Alignment.Center) {
        if (active) {
            Box(
                Modifier
                    .size(170.dp)
                    .scale(scale)
                    .background(Brush.radialGradient(listOf(ring.copy(glow), Color.Transparent)), CircleShape)
            )
        }
        Surface(
            onClick = onClick,
            Modifier.size(128.dp),
            shape = CircleShape,
            color = if (connected) GlassAccent.copy(0.12f) else GlassSurfaceHigh,
            border = androidx.compose.foundation.BorderStroke(
                2.dp,
                Brush.linearGradient(listOf(ring, ring.copy(0.35f)))
            ),
            shadowElevation = if (connected) 8.dp else 2.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (connecting) CircularProgressIndicator(Modifier.size(44.dp), color = GlassPrimary, strokeWidth = 3.dp)
                else Text(
                    if (connected) "ON" else "OFF",
                    style = MaterialTheme.typography.displayLarge,
                    color = if (connected) GlassAccent else GlassTextMuted,
                    fontWeight = FontWeight.Bold,
                    fontSize = 30.sp
                )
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
        Text(value, style = MaterialTheme.typography.titleMedium, color = GlassText, fontWeight = FontWeight.SemiBold)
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
    Column(modifier.fillMaxWidth()) {
        if (!label.isNullOrBlank()) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
            Spacer(Modifier.height(6.dp))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(GlassBorder.copy(alpha = 0.5f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        Brush.horizontalGradient(listOf(GlassPrimary, GlassAccent))
                    )
            )
        }
    }
}
