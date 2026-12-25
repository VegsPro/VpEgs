package com.vpegs.ms.ui.screens

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.vpegs.ms.core.Haptics
import com.vpegs.ms.data.ConnState
import com.vpegs.ms.data.HomeElementConfig
import com.vpegs.ms.data.HomeElementType
import com.vpegs.ms.data.HomeLayoutConfig
import com.vpegs.ms.data.HomeSizeMode
import com.vpegs.ms.ui.components.GlassCard
import com.vpegs.ms.ui.components.GlassPowerButton
import com.vpegs.ms.ui.components.GlassProgressBar
import com.vpegs.ms.ui.components.LatencyText
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel

/**
 * Shared home body. Normal tab + editor both call this with the same layout config.
 * [editMode]: selection, long-press reorder; VPN power is no-op in editor.
 */
@Composable
fun HomeScreenContent(
    vm: MainViewModel,
    layout: HomeLayoutConfig,
    editMode: Boolean = false,
    selectedId: String? = null,
    onSelect: (String) -> Unit = {},
    onReorder: (from: Int, to: Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val view = LocalView.current
    val connected = vm.connState == ConnState.CONNECTED || vm.connState == ConnState.NO_INTERNET
    val connecting = vm.connState == ConnState.CONNECTING || vm.connState == ConnState.DISCONNECTING
    val server = vm.selectedServer
    val sub = server?.let { s -> vm.subscriptions.find { it.id == s.subscriptionId } }
    val elements = remember(layout) { layout.sortedVisible() }

    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val itemH = with(density) { 80.dp.toPx() }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = if (editMode) 16.dp else 120.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        elements.forEachIndexed { index, el ->
            key(el.id) {
                val isSel = editMode && el.id == selectedId
                val isDrag = editMode && el.id == draggingId
                val shape = RoundedCornerShape(el.cornerRadius.coerceIn(4, 28).dp)
                val pad = when (el.sizeMode) {
                    HomeSizeMode.COMPACT -> 8.dp
                    HomeSizeMode.LARGE -> 18.dp
                    else -> 14.dp
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDrag) 2f else 0f)
                        .graphicsLayer {
                            if (isDrag) {
                                translationY = dragOffset
                                shadowElevation = 14f
                                scaleX = 1.02f
                                scaleY = 1.02f
                            }
                        }
                        .then(
                            if (isSel) Modifier.border(2.dp, GlassPrimary, shape)
                            else Modifier
                        )
                        .then(
                            if (editMode) {
                                Modifier
                                    .pointerInput(el.id, elements) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                draggingId = el.id
                                                onSelect(el.id)
                                                dragOffset = 0f
                                            },
                                            onDragCancel = { draggingId = null; dragOffset = 0f },
                                            onDragEnd = {
                                                val from = elements.indexOfFirst { it.id == draggingId }
                                                val shift = (dragOffset / itemH).toInt()
                                                val to = (from + shift).coerceIn(0, elements.lastIndex)
                                                if (from >= 0 && to != from) onReorder(from, to)
                                                draggingId = null
                                                dragOffset = 0f
                                            },
                                            onDrag = { c, a -> c.consume(); dragOffset += a.y }
                                        )
                                    }
                                    .clickable { onSelect(el.id) }
                            } else Modifier
                        )
                ) {
                    HomeElementBody(
                        el = el,
                        vm = vm,
                        connected = connected,
                        connecting = connecting,
                        activity = activity,
                        view = view,
                        server = server,
                        subName = sub?.name,
                        subTraffic = sub?.let {
                            formatHomeSubTraffic(it.downloadBytes, it.uploadBytes, it.totalBytes)
                        },
                        editMode = editMode,
                        shape = shape,
                        contentPad = pad
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun HomeElementBody(
    el: HomeElementConfig,
    vm: MainViewModel,
    connected: Boolean,
    connecting: Boolean,
    activity: Activity?,
    view: android.view.View,
    server: com.vpegs.ms.data.ServerNode?,
    subName: String?,
    subTraffic: String?,
    editMode: Boolean,
    shape: RoundedCornerShape,
    contentPad: androidx.compose.ui.unit.Dp
) {
    // Skip empty optional content
    when (el.type) {
        HomeElementType.UPDATE_BANNER -> if (!vm.showUpdateBanner) return
        HomeElementType.SUB_TRAFFIC -> if (subTraffic.isNullOrBlank()) return
        HomeElementType.BEST_HINT -> if (connected || connecting) return
        HomeElementType.STATS_UP, HomeElementType.STATS_DOWN,
        HomeElementType.SPEED_UP, HomeElementType.SPEED_DOWN,
        HomeElementType.DURATION -> if (!connected && !editMode) return
        else -> {}
    }

    val useCard = el.backgroundEnabled || el.borderEnabled
    val body: @Composable () -> Unit = {
        when (el.type) {
            HomeElementType.UPDATE_BANNER -> {
                if (vm.showUpdateBanner) {
                    val ctx = LocalContext.current
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text("Доступна новая версия", style = MaterialTheme.typography.titleMedium, color = GlassText)
                            Text(
                                when {
                                    vm.updateDownloading -> "Скачивание… ${(vm.updateProgress * 100).toInt()}%"
                                    vm.updateDownloaded -> "Готово к установке"
                                    else -> "Обновление на GitHub"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = GlassTextMuted
                            )
                            if (vm.updateDownloading) {
                                Spacer(Modifier.height(8.dp))
                                GlassProgressBar(vm.updateProgress)
                            }
                            Spacer(Modifier.height(10.dp))
                            if (!editMode) {
                                ActionChipHome("Обновить", accent = true, loading = vm.updateDownloading || !vm.updateDownloaded) {
                                    if (vm.updateDownloaded) activity?.let { vm.installUpdate(it) }
                                }
                            }
                        }
                        if (!editMode) {
                            IconButton(onClick = { vm.dismissUpdateBanner(ctx) }) {
                                Icon(Icons.Outlined.Close, null, tint = GlassTextMuted)
                            }
                        }
                    }
                }
            }
            HomeElementType.STATUS -> {
                val err = vm.lastError?.takeIf { msg ->
                    val m = msg.lowercase()
                    "туннель есть" !in m && "нет интернета через" !in m &&
                        "недоступен" !in m && "переподключен" !in m && "реклама:" !in m
                }
                if (!err.isNullOrBlank()) {
                    Text(err, color = GlassDanger, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    when (vm.connState) {
                        ConnState.CONNECTED -> "Подключено"
                        ConnState.NO_INTERNET -> "Подключено · слабый отклик"
                        ConnState.CONNECTING -> "Подключение…"
                        ConnState.DISCONNECTING -> "Отключение…"
                        else -> "Отключено"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (connected) GlassAccent else GlassTextMuted
                )
            }
            HomeElementType.POWER -> {
                GlassPowerButton(connected, connecting) {
                    if (editMode) return@GlassPowerButton
                    Haptics.perform(view, if (connected) Haptics.Kind.MEDIUM else Haptics.Kind.SUCCESS)
                    activity?.let { vm.prepareAndToggle(it) }
                }
            }
            HomeElementType.ACTIONS -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionChipHome("Пинг", loading = vm.isPinging) {
                        if (!editMode) vm.pingCurrent()
                    }
                    ActionChipHome("Обновить") {
                        if (!editMode) vm.refreshCurrentServer()
                    }
                    ActionChipHome("Лучший", accent = true, loading = vm.isScanningBest) {
                        if (!editMode) vm.selectBestServer(activity)
                    }
                }
            }
            HomeElementType.SERVER -> {
                if (server != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(server.flag, style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            if (el.showTitle) {
                                Text("Сервер", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                            }
                            Text(server.name, style = MaterialTheme.typography.titleMedium, color = GlassText)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "${server.protocol.name} · ${server.address}",
                                style = MaterialTheme.typography.labelSmall,
                                color = GlassTextMuted
                            )
                        }
                        LatencyText(server.latencyMs)
                    }
                } else {
                    Text("Сервер не выбран", color = GlassTextMuted)
                }
            }
            HomeElementType.PING -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (el.showTitle) Text("Пинг  ", color = GlassTextMuted)
                    LatencyText(server?.latencyMs)
                }
            }
            HomeElementType.IP -> {
                Column {
                    if (el.showTitle) {
                        Text("IP", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                    }
                    Text(vm.publicIp ?: "—", style = MaterialTheme.typography.titleMedium, color = GlassText)
                    val country = vm.publicIpCountry
                    if (!country.isNullOrBlank()) {
                        Text(
                            "${vm.publicIpFlag} $country".trim(),
                            style = MaterialTheme.typography.labelSmall,
                            color = GlassTextMuted
                        )
                    }
                }
            }
            HomeElementType.SUB_TRAFFIC -> {
                if (!subTraffic.isNullOrBlank()) {
                    Column {
                        if (el.showTitle) {
                            Text(subName ?: "Подписка", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                        }
                        Text(subTraffic, color = GlassText)
                    }
                }
            }
            HomeElementType.STATS_UP -> {
                StatPillHome("↑", vm.fmtBytes(vm.stats.uploadBytes), el.showTitle)
            }
            HomeElementType.STATS_DOWN -> {
                StatPillHome("↓", vm.fmtBytes(vm.stats.downloadBytes), el.showTitle)
            }
            HomeElementType.SPEED_UP -> {
                StatPillHome("Скор. ↑", vm.stats.speedUp, el.showTitle)
            }
            HomeElementType.SPEED_DOWN -> {
                StatPillHome("Скор. ↓", vm.stats.speedDown, el.showTitle)
            }
            HomeElementType.DURATION -> {
                StatPillHome("Время", vm.fmtDuration(vm.sessionDurationSec()), el.showTitle)
            }
            HomeElementType.BEST_HINT -> {
                Text(
                    "Нажмите кнопку для подключения\n«Лучший» выберет сервер с минимальным пингом",
                    style = MaterialTheme.typography.bodyMedium,
                    color = GlassTextMuted
                )
            }
        }
    }

    if (useCard) {
        GlassCard(Modifier.fillMaxWidth()) {
            Box(Modifier.padding(contentPad), contentAlignment = Alignment.Center) { body() }
        }
    } else {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) { body() }
    }
}

@Composable
private fun StatPillHome(label: String, value: String, showTitle: Boolean) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showTitle) Text(label, color = GlassTextMuted, style = MaterialTheme.typography.labelMedium)
        Text(value, color = GlassText, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun ActionChipHome(
    label: String,
    loading: Boolean = false,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    val bg = if (accent) GlassPrimary.copy(alpha = 0.25f) else GlassSurfaceHigh.copy(alpha = 0.5f)
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = bg,
        modifier = Modifier.height(40.dp)
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = GlassPrimary)
                Spacer(Modifier.width(6.dp))
            } else if (label == "Пинг") {
                Icon(Icons.Outlined.Speed, null, tint = GlassAccent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(label, color = if (accent) GlassPrimary else GlassText)
        }
    }
}

private fun formatHomeSubTraffic(down: Long, up: Long, total: Long): String {
    if (total <= 0 && down <= 0 && up <= 0) return ""
    fun fmt(b: Long): String = when {
        b >= 1_099_511_627_776 -> "%.1f TB".format(b / 1_099_511_627_776.0)
        b >= 1_073_741_824 -> "%.1f GB".format(b / 1_073_741_824.0)
        b >= 1_048_576 -> "%.0f MB".format(b / 1_048_576.0)
        else -> "$b B"
    }
    return if (total > 0) "${fmt(down + up)} / ${fmt(total)}" else fmt(down + up)
}
