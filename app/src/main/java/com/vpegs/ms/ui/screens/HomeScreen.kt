package com.vpegs.ms.ui.screens

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vpegs.ms.core.Haptics
import com.vpegs.ms.data.ConnState
import com.vpegs.ms.data.HomeElementConfig
import com.vpegs.ms.data.HomeElementType
import com.vpegs.ms.data.HomeSizeMode
import com.vpegs.ms.ui.components.GlassCard
import com.vpegs.ms.ui.components.GlassPowerButton
import com.vpegs.ms.ui.components.GlassProgressBar
import com.vpegs.ms.ui.components.LatencyText
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel

@Composable
fun HomeScreen(vm: MainViewModel) {
    if (vm.homeEditorOpen) {
        HomeEditorScreen(vm)
        return
    }
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val view = LocalView.current
    val connected = vm.connState == ConnState.CONNECTED || vm.connState == ConnState.NO_INTERNET
    val connecting = vm.connState == ConnState.CONNECTING || vm.connState == ConnState.DISCONNECTING
    val server = vm.selectedServer
    val sub = server?.let { s -> vm.subscriptions.find { it.id == s.subscriptionId } }

    LaunchedEffect(vm.connState) {
        kotlinx.coroutines.delay(400)
        vm.refreshPublicIp()
    }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            vm.refreshVpnPresence(ctx)
        }
    }

    val elements = remember(vm.homeLayout) { vm.homeLayout.sortedVisible() }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = 120.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { vm.openHomeEditor() }) {
                Icon(Icons.Outlined.DashboardCustomize, null, tint = GlassPrimary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Настроить", color = GlassPrimary)
            }
        }

        elements.forEach { el ->
            key(el.id) {
                HomeElementSlot(
                    el = el,
                    vm = vm,
                    connected = connected,
                    connecting = connecting,
                    activity = activity,
                    view = view,
                    subName = sub?.name,
                    subTraffic = sub?.let {
                        formatSubTraffic(it.downloadBytes, it.uploadBytes, it.totalBytes)
                    }
                )
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (vm.showBestSettings) {
        BestSettingsDialog(vm)
    }
}

@Composable
private fun HomeElementSlot(
    el: HomeElementConfig,
    vm: MainViewModel,
    connected: Boolean,
    connecting: Boolean,
    activity: Activity?,
    view: android.view.View,
    subName: String?,
    subTraffic: String?
) {
    val pad = when (el.sizeMode) {
        HomeSizeMode.COMPACT -> 8.dp
        HomeSizeMode.LARGE -> 18.dp
        else -> 14.dp
    }
    val content: @Composable () -> Unit = {
        when (el.type) {
            HomeElementType.UPDATE_BANNER -> {
                if (vm.showUpdateBanner) UpdateBannerBlock(vm, activity)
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
                    Haptics.perform(view, if (connected) Haptics.Kind.MEDIUM else Haptics.Kind.SUCCESS)
                    activity?.let { vm.prepareAndToggle(it) }
                }
            }
            HomeElementType.ACTIONS -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionChip("Пинг", loading = vm.isPinging) { vm.pingCurrent() }
                    ActionChip("Обновить", loading = false) { vm.refreshCurrentServer() }
                    ActionChip("Лучший", loading = vm.isScanningBest, accent = true) {
                        if (vm.isScanningBest) return@ActionChip
                        vm.selectBestServer(activity)
                    }
                }
            }
            HomeElementType.SERVER -> {
                val s = vm.selectedServer
                if (s != null) {
                    Column(Modifier.fillMaxWidth()) {
                        if (el.showTitle) {
                            Text("Сервер", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                        }
                        Text(
                            "${s.flag} ${s.name}",
                            style = MaterialTheme.typography.titleMedium,
                            color = GlassText,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "${s.protocol.name} · ${s.address}:${s.port}",
                            style = MaterialTheme.typography.labelSmall,
                            color = GlassTextMuted
                        )
                    }
                } else {
                    Text("Сервер не выбран", color = GlassTextMuted)
                }
            }
            HomeElementType.PING -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (el.showTitle) Text("Пинг  ", color = GlassTextMuted)
                    LatencyText(vm.selectedServer?.latencyMs ?: vm.lastPingMs)
                }
            }
            HomeElementType.IP -> {
                Column {
                    if (el.showTitle) Text("IP", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                    Text(
                        (vm.publicIp ?: "—"),
                        style = MaterialTheme.typography.titleMedium,
                        color = GlassText
                    )
                    if ((vm.publicIpCountry ?: "").isNotBlank()) {
                        Text((vm.publicIpCountry ?: ""), style = MaterialTheme.typography.labelSmall, color = GlassTextMuted)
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
                StatPill("↑", vm.fmtBytes(vm.stats.uploadBytes), Modifier.fillMaxWidth(), el.showTitle)
            }
            HomeElementType.STATS_DOWN -> {
                StatPill("↓", vm.fmtBytes(vm.stats.downloadBytes), Modifier.fillMaxWidth(), el.showTitle)
            }
            HomeElementType.SPEED_UP -> {
                StatPill("Скор. ↑", vm.stats.speedUp, Modifier.fillMaxWidth(), el.showTitle)
            }
            HomeElementType.SPEED_DOWN -> {
                StatPill("Скор. ↓", vm.stats.speedDown, Modifier.fillMaxWidth(), el.showTitle)
            }
            HomeElementType.DURATION -> {
                StatPill(
                    "Время",
                    vm.fmtDuration(vm.sessionDurationSec()),
                    Modifier.fillMaxWidth(),
                    el.showTitle
                )
            }
            HomeElementType.BEST_HINT -> {
                AnimatedVisibility(
                    visible = !connected && !connecting,
                    enter = fadeIn(tween(220)),
                    exit = fadeOut(tween(140))
                ) {
                    Text(
                        "Нажмите кнопку для подключения\n«Лучший» выберет сервер с минимальным пингом",
                        style = MaterialTheme.typography.bodyMedium,
                        color = GlassTextMuted
                    )
                }
            }
        }
    }

    // Skip empty optional blocks
    if (el.type == HomeElementType.UPDATE_BANNER && !vm.showUpdateBanner) return
    if (el.type == HomeElementType.SUB_TRAFFIC && subTraffic.isNullOrBlank()) return
    if (el.type == HomeElementType.BEST_HINT && (connected || connecting)) return

    if (el.backgroundEnabled || el.borderEnabled) {
        GlassCard(Modifier.fillMaxWidth()) {
            Box(Modifier.padding(pad), contentAlignment = Alignment.Center) { content() }
        }
    } else {
        Box(Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun UpdateBannerBlock(vm: MainViewModel, activity: Activity?) {
    val ctx = LocalContext.current
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text("Доступна новая версия", style = MaterialTheme.typography.titleMedium, color = GlassText)
            Text(
                when {
                    vm.updateDownloading -> "Скачивание… ${(vm.updateProgress * 100).toInt()}%"
                    vm.updateDownloaded -> "Установка · v${vm.updateVersionName.ifBlank { vm.updateVersionCode.toString() }}"
                    else -> "Появилась версия на GitHub"
                },
                style = MaterialTheme.typography.labelMedium,
                color = GlassTextMuted
            )
            if (vm.updateDownloading) {
                Spacer(Modifier.height(8.dp))
                GlassProgressBar(vm.updateProgress)
            }
            Spacer(Modifier.height(10.dp))
            ActionChip(
                label = "Обновить",
                loading = vm.updateDownloading || !vm.updateDownloaded,
                accent = true,
                onClick = { if (vm.updateDownloaded) activity?.let { vm.installUpdate(it) } }
            )
        }
        IconButton(onClick = { vm.dismissUpdateBanner(ctx) }) {
            Icon(Icons.Outlined.Close, "Закрыть", tint = GlassTextMuted)
        }
    }
}

@Composable
private fun StatPill(label: String, value: String, modifier: Modifier = Modifier, showTitle: Boolean = true) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showTitle) Text(label, color = GlassTextMuted, style = MaterialTheme.typography.labelMedium)
        Text(value, color = GlassText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ActionChip(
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

private fun formatSubTraffic(down: Long, up: Long, total: Long): String {
    if (total <= 0 && down <= 0 && up <= 0) return ""
    fun fmt(b: Long): String = when {
        b >= 1_099_511_627_776 -> "%.1f TB".format(b / 1_099_511_627_776.0)
        b >= 1_073_741_824 -> "%.1f GB".format(b / 1_073_741_824.0)
        b >= 1_048_576 -> "%.0f MB".format(b / 1_048_576.0)
        else -> "$b B"
    }
    return if (total > 0) "${fmt(down + up)} / ${fmt(total)}" else fmt(down + up)
}

@Composable
private fun BestSettingsDialog(vm: MainViewModel) {
    var allowRu by remember { mutableStateOf(vm.bestAllowRu) }
    var allSubs by remember { mutableStateOf(vm.bestAllSubs) }
    var selected by remember { mutableStateOf(vm.bestSubIds.toSet()) }
    AlertDialog(
        onDismissRequest = { vm.showBestSettings = false },
        title = { Text("Настройки «Лучший»") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Использовать сервера в РФ", color = GlassText)
                        Text("Выкл — не брать серверы с признаками RU", style = MaterialTheme.typography.labelSmall, color = GlassTextMuted)
                    }
                    Switch(checked = allowRu, onCheckedChange = { allowRu = it })
                }
                HorizontalDivider(color = GlassBorder)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Сервера всех подписок", color = GlassText)
                        Text("Выкл — только отмеченные ниже", style = MaterialTheme.typography.labelSmall, color = GlassTextMuted)
                    }
                    Switch(checked = allSubs, onCheckedChange = { allSubs = it })
                }
                if (!allSubs) {
                    Text("Подписки", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                    vm.subscriptions.forEach { sub ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                selected = if (sub.id in selected) selected - sub.id else selected + sub.id
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = sub.id in selected,
                                onCheckedChange = { selected = if (it) selected + sub.id else selected - sub.id }
                            )
                            Text(sub.name, color = GlassText, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.saveBestSettings(allowRu, allSubs, selected) }) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = { vm.showBestSettings = false }) { Text("Отмена") }
        }
    )
}
