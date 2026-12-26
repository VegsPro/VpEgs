package com.vpegs.ms.ui.screens
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vpegs.ms.data.ConnState
import com.vpegs.ms.ui.components.*
import com.vpegs.ms.ui.components.AnimatedBytes
import com.vpegs.ms.ui.components.AnimatedSpeed
import com.vpegs.ms.ui.components.AnimatedText
import com.vpegs.ms.ui.components.rememberSmoothProgress
import com.vpegs.ms.core.Haptics
import androidx.compose.ui.platform.LocalView
import com.vpegs.ms.ui.components.GlassProgressBar
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel

@Composable
fun HomeScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val connected = vm.connState == ConnState.CONNECTED || vm.connState == ConnState.NO_INTERNET
    val connecting = vm.connState == ConnState.CONNECTING || vm.connState == ConnState.DISCONNECTING
    val server = vm.selectedServer
    val sub = server?.let { s -> vm.subscriptions.find { it.id == s.subscriptionId } }

    LaunchedEffect(vm.connState) {
        // Auto IP on connect / disconnect
        kotlinx.coroutines.delay(400)
        vm.refreshPublicIp()
    }
    // Sync ON/OFF with real system VPN every second
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            vm.refreshVpnPresence(ctx)
        }
    }

Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = 120.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {

        if (vm.showUpdateBanner) {
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Доступна новая версия",
                            style = MaterialTheme.typography.titleMedium,
                            color = GlassText
                        )
                        Text(
                            if (vm.updateDownloading)
                                "Скачивание… ${(vm.updateProgress * 100).toInt()}%"
                            else if (vm.updateDownloaded)
                                "Установка займёт ~5 секунд · v${vm.updateVersionName.ifBlank { vm.updateVersionCode.toString() }}"
                            else
                                "Появилась версия на GitHub",
                            style = MaterialTheme.typography.labelMedium,
                            color = GlassTextMuted
                        )
                        if (vm.updateDownloading) {
                            Spacer(Modifier.height(8.dp))
                            GlassProgressBar(vm.updateProgress)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionChip(
                                label = "Обновить",
                                loading = vm.updateDownloading || !vm.updateDownloaded,
                                accent = true,
                                onClick = {
                                    if (vm.updateDownloaded) {
                                        activity?.let { vm.installUpdate(it) }
                                    }
                                }
                            )
                        }
                    }
                    IconButton(onClick = { vm.dismissUpdateBanner(ctx) }) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Закрыть",
                            tint = GlassTextMuted
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        val err = vm.lastError?.takeIf { msg ->
            val m = msg.lowercase()
            // Hide soft probe / adblock reconnect noise — status line is enough
            "туннель есть" !in m &&
                "нет интернета через" !in m &&
                "недоступен" !in m &&
                "переподключен" !in m &&
                "реклама:" !in m
        }
        if (!err.isNullOrBlank()) {
            Text(err, color = GlassDanger, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(8.dp))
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

        Spacer(Modifier.height(16.dp))
        val view = LocalView.current
        GlassPowerButton(connected, connecting) {
            Haptics.perform(view, if (connected) Haptics.Kind.MEDIUM else Haptics.Kind.SUCCESS)
            activity?.let { vm.prepareAndToggle(it) }
        }
        Spacer(Modifier.height(20.dp))

        // Server card
        if (server != null) {
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(server.flag, style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(server.name, style = MaterialTheme.typography.titleMedium, color = GlassText)
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ProtocolBadge(server.protocol)
                            val mult = com.vpegs.ms.core.SubMeta.trafficMultiplier(server.name)
                            if (mult != null) {
                                Spacer(Modifier.width(6.dp))
                                com.vpegs.ms.ui.components.TrafficBadge(mult)
                            }
                            Spacer(Modifier.width(8.dp))
                            LatencyText(server.latencyMs ?: vm.lastPingMs)
                        }
                    }
                    if (connected) Icon(Icons.Outlined.Speed, null, tint = GlassAccent)
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        // Subscription traffic bar
        if (sub != null && sub.totalBytes > 0) {
            GlassCard(Modifier.fillMaxWidth()) {
                val used = sub.uploadBytes + sub.downloadBytes
                val progress = (used.toFloat() / sub.totalBytes).coerceIn(0f, 1f)
                Text(sub.name, style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        formatHomeTraffic(used) + " / " + formatHomeTraffic(sub.totalBytes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = GlassText
                    )
                    if (sub.expireAt > 0) {
                        Text(
                            com.vpegs.ms.core.SubMeta.formatRemaining(sub.expireAt),
                            style = MaterialTheme.typography.labelMedium,
                            color = GlassAccent
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                val smoothP = rememberSmoothProgress(progress)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(GlassBorder)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(smoothP.value)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (smoothP.value > 0.9f) GlassDanger else GlassPrimary)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        // Public IP (fetched via SOCKS when VPN on)
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Текущий IP", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                    AnimatedText(
                        text = when {
                            vm.ipLoading -> "определение…"
                            !vm.publicIp.isNullOrBlank() -> vm.publicIp!!
                            else -> "н/д"
                        },
                        color = GlassText,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (!vm.ipLoading && !vm.publicIpCountry.isNullOrBlank()) {
                        Text(
                            "${vm.publicIpFlag} ${vm.publicIpCountry}".trim(),
                            style = MaterialTheme.typography.labelMedium,
                            color = GlassTextMuted
                        )
                    }
                }
                TextButton(onClick = { vm.refreshPublicIp() }) {
                    Text("Обновить", color = GlassPrimary)
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Buttons row — separate from IP card
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ActionChip(label = "Пинг", loading = vm.isPinging, onClick = { vm.pingCurrent() })
            ActionChip(label = "Обновить", loading = false, onClick = { vm.refreshCurrentServer() })
            ActionChip(
                "Лучший",
                vm.isScanningBest,
                accent = true,
                onClick = { vm.selectBestServer(activity) },
                onLongClick = { vm.showBestSettings = true }
            )
            ActionChip(
                label = "🏳️ БС",
                loading = vm.whitelistChecking,
                onClick = { vm.checkRussianWhitelist() }
            )
        }
        if (vm.whitelistStatus != null || vm.whitelistChecking) {
            Spacer(Modifier.height(10.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                val title = when (vm.whitelistStatus) {
                    "active" -> "Белые списки: похоже включены"
                    "inactive" -> "Белые списки: не обнаружены"
                    "no_network" -> "Нет сети для проверки"
                    "error" -> "Ошибка проверки"
                    else -> "Проверка белых списков…"
                }
                val color = when (vm.whitelistStatus) {
                    "active" -> GlassWarning
                    "inactive" -> GlassAccent
                    "no_network", "error" -> GlassDanger
                    else -> GlassTextMuted
                }
                Text(title, style = MaterialTheme.typography.titleSmall, color = color)
                if (vm.whitelistDetail.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(vm.whitelistDetail, style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
            }
        }

        if (vm.showBestSettings) {
            BestSettingsDialog(vm)
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = vm.workProgress > 0f || vm.workStatus.isNotBlank(),
            enter = androidx.compose.animation.expandVertically(
                animationSpec = androidx.compose.animation.core.tween(280)
            ) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)),
            exit = androidx.compose.animation.shrinkVertically(
                animationSpec = androidx.compose.animation.core.tween(220)
            ) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180))
        ) {
            Column {
                Spacer(Modifier.height(12.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    GlassProgressBar(vm.workProgress, label = vm.workStatus.ifBlank { null })
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        androidx.compose.animation.AnimatedVisibility(
            visible = connected,
            enter = androidx.compose.animation.expandVertically(tween(280)) + fadeIn(tween(220)),
            exit = androidx.compose.animation.shrinkVertically(tween(200)) + fadeOut(tween(160))
        ) {
            Column(Modifier.fillMaxWidth()) {
                // Traffic row: ↑ total | ↓ total | speed
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(GlassSurfaceHigh.copy(alpha = if (GlassIsLight) 0.55f else 0.45f))
                        .border(1.dp, GlassBorder.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                        .padding(vertical = 14.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatsCell(
                        icon = { Icon(Icons.Outlined.ArrowUpward, null, tint = GlassAccent, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.weight(1f)
                    ) {
                        AnimatedBytes(
                            bytes = vm.stats.uploadBytes,
                            color = GlassText,
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(GlassBorder.copy(alpha = 0.5f))
                    )
                    StatsCell(
                        icon = { Icon(Icons.Outlined.ArrowDownward, null, tint = GlassAccent, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.weight(1f)
                    ) {
                        AnimatedBytes(
                            bytes = vm.stats.downloadBytes,
                            color = GlassText,
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(GlassBorder.copy(alpha = 0.5f))
                    )
                    StatsCell(
                        icon = { Icon(Icons.Outlined.Speed, null, tint = GlassAccent, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.weight(1f)
                    ) {
                        AnimatedText(
                            text = combinedSpeed(vm.stats.speedUp, vm.stats.speedDown),
                            color = GlassText,
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                // Session time row
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(GlassSurfaceHigh.copy(alpha = if (GlassIsLight) 0.55f else 0.45f))
                        .border(1.dp, GlassBorder.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Schedule, null, tint = GlassAccent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Время", color = GlassTextMuted, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.weight(1f))
                    AnimatedText(
                        text = vm.fmtDuration(vm.stats.durationSec),
                        color = GlassText,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = !connected && !connecting,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(140))
        ) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text(
                    "Нажмите кнопку для подключения\n«Лучший» выберет сервер с минимальным пингом",
                    style = MaterialTheme.typography.bodyMedium,
                    color = GlassTextMuted
                )
            }
        }
    }
}

private fun formatHomeTraffic(b: Long): String = when {
    b >= 1_099_511_627_776 -> "%.1f TB".format(b / 1_099_511_627_776.0)
    b >= 1_073_741_824 -> "%.1f GB".format(b / 1_073_741_824.0)
    b >= 1_048_576 -> "%.0f MB".format(b / 1_048_576.0)
    else -> "$b B"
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
                        Text(
                            "Выкл — не брать серверы с признаками RU",
                            style = MaterialTheme.typography.labelSmall,
                            color = GlassTextMuted
                        )
                    }
                    Switch(checked = allowRu, onCheckedChange = { allowRu = it })
                }
                HorizontalDivider(color = GlassBorder)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Сервера всех подписок", color = GlassText)
                        Text(
                            "Выкл — только отмеченные ниже",
                            style = MaterialTheme.typography.labelSmall,
                            color = GlassTextMuted
                        )
                    }
                    Switch(checked = allSubs, onCheckedChange = { allSubs = it })
                }
                if (!allSubs) {
                    Text("Подписки", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                    vm.subscriptions.forEach { sub ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = if (sub.id in selected) selected - sub.id else selected + sub.id
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = sub.id in selected,
                                onCheckedChange = {
                                    selected = if (it) selected + sub.id else selected - sub.id
                                }
                            )
                            Text(sub.name, color = GlassText, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.saveBestSettings(allowRu, allSubs, selected) }) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = { vm.showBestSettings = false }) { Text("Отмена") }
        }
    )
}


@Composable
private fun StatsCell(
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        icon()
        Spacer(Modifier.height(6.dp))
        content()
    }
}

private fun combinedSpeed(up: String, down: String): String {
    // Prefer download speed as primary live metric (matches reference single speed)
    return down.ifBlank { up }.ifBlank { "0 B/s" }
}
