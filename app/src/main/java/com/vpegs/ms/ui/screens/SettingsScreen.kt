package com.vpegs.ms.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vpegs.ms.BuildConfig
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.data.Prefs
import com.vpegs.ms.ui.components.GlassCard
import com.vpegs.ms.ui.components.GlassSwitch
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel
import com.vpegs.ms.vpn.VpnControlService

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 120.dp)
    ) {
        Text("Настройки", style = MaterialTheme.typography.titleLarge, color = GlassText)
        Spacer(Modifier.height(12.dp))

        SettingsFolder(ctx, "main", "Основные", Icons.Outlined.Star, defaultExpanded = true) {
            SettingsRowSwitch("HWID в запросах подписки", vm.sendHwid) {
                vm.updateSendHwid(it)
            }
            SettingsRowSwitch("Автоподключение VPN", vm.autoConnect) {
                vm.updateAutoConnect(it)
            }
            SettingsRowSwitch("Только в незащищённых сетях", vm.autoConnectUntrustedOnly) {
                vm.updateAutoConnectUntrustedOnly(it)
            }
            SettingsRowSwitch("Автоподключение после «Лучший»", vm.autoConnectBest) {
                vm.autoConnectBest = it
                Prefs.saveAutoConnectBest(ctx, it)
            }
        }

        SettingsFolder(ctx, "conn", "Подключение", Icons.Outlined.VpnKey) {
            SettingsRowSwitch("Kill Switch", vm.killSwitch) { vm.updateKillSwitch(it) }
            SettingsRowSwitch("Блокировать IPv6", vm.blockIpv6) { vm.updateBlockIpv6(it) }
            SettingsRowSwitch("DNS через VPN", vm.forceVpnDns) { vm.updateForceVpnDns(it) }
            SettingsRowSwitch("Локальный прокси (LAN)", vm.localProxyLan) { vm.updateLocalProxyLan(it) }
            SettingsRowSwitch("Мониторинг здоровья", vm.healthMonitorOn) { vm.updateHealthMonitor(it) }
            SettingsRowSwitch("DDNS refresh", vm.ddnsRefresh) { vm.updateDdnsRefresh(it) }
            Text("Доверенные Wi‑Fi (SSID через запятую)", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
            OutlinedTextField(
                value = vm.trustedWifiSsids,
                onValueChange = { vm.updateTrustedWifiText(it) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Home, Office") },
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            Text("Кнопка в шторке", style = MaterialTheme.typography.titleSmall, color = GlassText)
            SettingsRowSwitch("При включении — лучший сервер", vm.tileUseBest) {
                vm.tileUseBest = it
                Prefs.saveTileSettings(ctx, it, vm.tileShowSubtitle, vm.tileNotifyPick, vm.tileOnlyFavorites, vm.tileMaxPingMs)
            }
            SettingsRowSwitch("Подзаголовок на плитке", vm.tileShowSubtitle) {
                vm.tileShowSubtitle = it
                Prefs.saveTileSettings(ctx, vm.tileUseBest, it, vm.tileNotifyPick, vm.tileOnlyFavorites, vm.tileMaxPingMs)
            }
            SettingsRowSwitch("Уведомление о подборе (плитка)", vm.tileNotifyPick) {
                vm.tileNotifyPick = it
                Prefs.saveTileSettings(ctx, vm.tileUseBest, vm.tileShowSubtitle, it, vm.tileOnlyFavorites, vm.tileMaxPingMs)
            }
            SettingsRowSwitch("Только избранные для плитки", vm.tileOnlyFavorites) {
                vm.tileOnlyFavorites = it
                Prefs.saveTileSettings(ctx, vm.tileUseBest, vm.tileShowSubtitle, vm.tileNotifyPick, it, vm.tileMaxPingMs)
            }
        }

        SettingsFolder(ctx, "servers", "Серверы", Icons.Outlined.Dns) {
            Text("Интервал среднего пинга: ${vm.pingSeconds} с", style = MaterialTheme.typography.bodyMedium, color = GlassText)
            Slider(
                value = vm.pingSeconds.toFloat(),
                onValueChange = { vm.updatePingSeconds(it.toInt()) },
                valueRange = 1f..15f,
                steps = 13
            )
            SettingsRowSwitch("Показывать протокол", vm.showServerProtocol) { vm.updateShowServerProtocol(it) }
            SettingsRowSwitch("Показывать IP у сервера", vm.showServerIp) { vm.updateShowServerIp(it) }
            SettingsRowSwitch("Базовые сервера ⭐ VpEgs Config", vm.showBuiltinServers) {
                vm.updateShowBuiltin(it)
            }
            Text(
                "«Лучший»: RU-серверы и набор подписок настраиваются долгим нажатием на кнопку на главной.",
                style = MaterialTheme.typography.labelMedium,
                color = GlassTextMuted
            )
        }

        SettingsFolder(ctx, "subs", "Подписки", Icons.Outlined.CloudDownload) {
            SettingsRowSwitch("Фоновое автообновление", vm.bgUpdateEnabled) {
                vm.updateBgUpdateEnabled(it)
            }
            Text("Интервал фона: ${vm.bgUpdateHours} ч", style = MaterialTheme.typography.bodyMedium, color = GlassText)
            Slider(
                value = vm.bgUpdateHours.toFloat().coerceIn(1f, 48f),
                onValueChange = { vm.updateBgUpdateHours(it.toInt().coerceIn(1, 48)) },
                valueRange = 1f..48f
            )
            SettingsRowSwitch("HWID в запросах", vm.sendHwid) { vm.updateSendHwid(it) }
            Text(
                "Индивидуальные overrides подписок — через ✏ на карточке подписки.",
                style = MaterialTheme.typography.labelMedium,
                color = GlassTextMuted
            )
        }

        SettingsFolder(ctx, "notif", "Уведомления", Icons.Outlined.Notifications) {
            SettingsRowSwitch("Расширенное уведомление VPN", vm.notifEnabled) {
                vm.notifEnabled = it
                Prefs.saveNotifEnabled(ctx, it)
                if (it) VpnControlService.start(ctx) else {
                    try {
                        ctx.stopService(Intent(ctx, VpnControlService::class.java))
                    } catch (_: Exception) {}
                }
            }
            Text("Режим", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("always" to "Всегда", "connected" to "Только ON", "off" to "Выкл").forEach { (id, label) ->
                    FilterChip(
                        selected = vm.notifMode == id,
                        onClick = {
                            vm.notifMode = id
                            Prefs.saveNotifMode(ctx, id)
                            if (id != "off" && vm.notifEnabled) VpnControlService.start(ctx)
                        },
                        label = { Text(label) }
                    )
                }
            }
            SettingsRowSwitch("Название сервера", vm.notifShowServer) {
                vm.notifShowServer = it; Prefs.saveNotifShowServer(ctx, it)
            }
            SettingsRowSwitch("Актуальный пинг", vm.notifShowPing) {
                vm.notifShowPing = it; Prefs.saveNotifShowPing(ctx, it)
            }
            SettingsRowSwitch("Скорость", vm.notifShowSpeed) {
                vm.notifShowSpeed = it; Prefs.saveNotifShowSpeed(ctx, it)
            }
            SettingsRowSwitch("Время сессии", vm.notifShowDuration) {
                vm.notifShowDuration = it; Prefs.saveNotifShowDuration(ctx, it)
            }
            SettingsRowSwitch("Кнопка Старт/Стоп", vm.notifBtnToggle) {
                vm.notifBtnToggle = it; Prefs.saveNotifBtnToggle(ctx, it)
            }
            SettingsRowSwitch("Кнопка «Лучший»", vm.notifBtnBest) {
                vm.notifBtnBest = it; Prefs.saveNotifBtnBest(ctx, it)
            }
            SettingsRowSwitch("Живой пинг в фоне", vm.livePingEnabled) {
                vm.livePingEnabled = it; Prefs.saveLivePingEnabled(ctx, it)
            }
            if (vm.livePingEnabled) {
                Text("Интервал пинга: ${vm.livePingIntervalSec} с", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                Slider(
                    value = vm.livePingIntervalSec.toFloat(),
                    onValueChange = {
                        vm.livePingIntervalSec = it.toInt().coerceIn(5, 120)
                        Prefs.saveLivePingInterval(ctx, vm.livePingIntervalSec)
                    },
                    valueRange = 5f..120f
                )
            }
            SettingsRowSwitch("Восстановить уведомление после перезагрузки", vm.bootRestoreNotif) {
                vm.bootRestoreNotif = it; Prefs.saveBootRestoreNotif(ctx, it)
            }
            SettingsRowSwitch("Восстановить VPN после перезагрузки", vm.bootRestoreVpn) {
                vm.bootRestoreVpn = it; Prefs.saveBootRestoreVpn(ctx, it)
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = {
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        try {
                            ctx.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                }
                            )
                        } catch (_: Exception) {
                            ctx.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.parse("package:${ctx.packageName}")
                                }
                            )
                        }
                    } else {
                        VpnControlService.start(ctx)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Открыть системные уведомления")
            }
        }

        SettingsFolder(ctx, "ui", "Интерфейс", Icons.Outlined.Palette) {
            SettingsRowClick(
                title = "Иконка приложения",
                subtitle = "Сменить значок на рабочем столе"
            ) { vm.openAppIconPicker = true }
            Text("Тема", style = MaterialTheme.typography.bodyLarge, color = GlassText)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppThemeId.entries.chunked(2).forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        row.forEach { id ->
                            val selected = vm.themeId == id
                            val p = paletteFor(id)
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) GlassPrimary.copy(0.2f) else GlassSurfaceHigh)
                                    .border(
                                        1.5.dp,
                                        if (selected) GlassPrimary else GlassBorder,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { vm.updateThemeId(id) }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier.size(12.dp).clip(CircleShape).background(p.primary)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        id.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = GlassText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            SettingsRowSwitch("Тактильный отклик", vm.hapticsEnabled) {
                vm.updateHapticsEnabled(it)
            }
            SettingsRowSwitch("Glass-эффекты", vm.glassEffect) {
                vm.updateGlassEffect(it)
            }
        }


        SettingsFolder(ctx, "mstrlabs", "MstrLabs", Icons.Outlined.Science, defaultExpanded = false) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GlassDanger.copy(alpha = 0.12f))
                    .border(1.dp, GlassDanger.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Outlined.WarningAmber, null, tint = GlassDanger, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "MstrLabs — экспериментальная лаборатория VpEgs. Функции в стадии тестирования. Возможны сбои, лишняя нагрузка и несовместимость. Используйте на свой страх и риск. Каждую функцию можно отключить.",
                    style = MaterialTheme.typography.labelMedium,
                    color = GlassText
                )
            }
            Spacer(Modifier.height(10.dp))
            Text("Экспериментальные технологии", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
            Spacer(Modifier.height(6.dp))

            LabsToggle(
                title = "VIX Turbo Engine",
                subtitle = "Анализ задержки и скорости текущего VPN (без смены ядра)",
                checked = vm.labsTurbo,
                status = if (vm.labsTurbo) com.vpegs.ms.labs.TurboEngine.lastNote else "Выкл",
                onChange = { vm.updateLabsTurbo(it) }
            )
            LabsToggle(
                title = "Smart Server Selection",
                subtitle = "«Лучший» учитывает пинг, джиттер и потери, не только min RTT",
                checked = vm.labsSmart,
                status = if (vm.labsSmart) "Активна для кнопки Лучший" else "Выкл",
                onChange = { vm.updateLabsSmart(it) }
            )
            LabsToggle(
                title = "Advanced Network Diagnostics",
                subtitle = "Проверка TUN / SOCKS / DNS / интернет через VPN",
                checked = vm.labsDiag,
                status = vm.labsDiagStatus.ifBlank { if (vm.labsDiag) "Готова" else "Выкл" },
                onChange = { vm.updateLabsDiag(it) },
                extra = {
                    if (vm.labsDiag) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { vm.runLabsDiagnostics() },
                            enabled = !vm.labsDiagRunning,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (vm.labsDiagRunning) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (vm.labsDiagRunning) "Проверка…" else "Запустить диагностику")
                        }
                        if (vm.labsDiagDetail.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(vm.labsDiagDetail, style = MaterialTheme.typography.labelSmall, color = GlassTextMuted)
                        }
                    }
                }
            )
            LabsToggle(
                title = "Prism Download Engine",
                subtitle = "Параллельная загрузка файлов (HTTP Range). Не ускоряет чужой трафик",
                checked = vm.labsPrism,
                status = if (vm.labsPrism) "Доступен API загрузки" else "Выкл",
                onChange = { vm.updateLabsPrism(it) }
            )
            LabsToggle(
                title = "Adaptive Connection Optimizer",
                subtitle = "Мониторинг качества; советы без автосмены сервера",
                checked = vm.labsAdaptive,
                status = if (vm.labsAdaptive) com.vpegs.ms.labs.AdaptiveOptimizer.lastAdvice else "Выкл",
                onChange = { vm.updateLabsAdaptive(it) }
            )

            // AutoSwitch
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(GlassSurfaceHigh.copy(alpha = 0.35f))
                    .padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("AutoSwitch", color = GlassText, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Автовыбор сервера по качеству. OFF по умолчанию.",
                            color = GlassTextMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Switch(checked = vm.labsAutoSwitch, onCheckedChange = { vm.updateLabsAutoSwitch(it) })
                }
                if (vm.labsAutoSwitch) {
                    Spacer(Modifier.height(6.dp))
                    Text(com.vpegs.ms.labs.AutoSwitchEngine.status, color = GlassAccent, style = MaterialTheme.typography.labelSmall)
                    Text(
                        "Интервал ${com.vpegs.ms.labs.AutoSwitchPrefs.intervalSec(ctx)}с · порог ${com.vpegs.ms.labs.AutoSwitchPrefs.thresholdMs(ctx)}мс · cooldown ${com.vpegs.ms.labs.AutoSwitchPrefs.cooldownSec(ctx)}с",
                        color = GlassTextMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("Интервал (сек)", color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(15, 30, 60, 120, 300).forEach { sec ->
                            FilterChip(
                                selected = com.vpegs.ms.labs.AutoSwitchPrefs.intervalSec(ctx) == sec,
                                onClick = {
                                    com.vpegs.ms.labs.AutoSwitchPrefs.setIntervalSec(ctx, sec)
                                    if (vm.labsAutoSwitch) vm.startAutoSwitchEngine()
                                },
                                label = { Text("${sec}s") }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Мин. преимущество (мс)", color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(15, 25, 40, 60).forEach { ms ->
                            FilterChip(
                                selected = com.vpegs.ms.labs.AutoSwitchPrefs.thresholdMs(ctx) == ms,
                                onClick = { com.vpegs.ms.labs.AutoSwitchPrefs.setThresholdMs(ctx, ms) },
                                label = { Text("$ms") }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Область", color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("all" to "Все", "current_sub" to "Подписка", "favorites" to "Избранные").forEach { (id, title) ->
                            FilterChip(
                                selected = com.vpegs.ms.labs.AutoSwitchPrefs.scope(ctx) == id,
                                onClick = { com.vpegs.ms.labs.AutoSwitchPrefs.setScope(ctx, id) },
                                label = { Text(title) }
                            )
                        }
                    }
                }
            }

            // ServerMod
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(GlassSurfaceHigh.copy(alpha = 0.35f))
                    .padding(12.dp)
            ) {
                Text("ServerMod", color = GlassText, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Консоль управления VpEgs (Termux-стиль, без shell).",
                    color = GlassTextMuted,
                    style = MaterialTheme.typography.labelSmall
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { vm.openServerMod = true },
                    colors = ButtonDefaults.buttonColors(containerColor = GlassPrimary),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Открыть консоль") }
            }

            // UltraPack
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(GlassSurfaceHigh.copy(alpha = 0.35f))
                    .padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("UltraPack", color = GlassText, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Экспериментальная целостность/обслуживание упакованных ресурсов. OFF по умолчанию.",
                            color = GlassTextMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Switch(checked = vm.labsUltraPack, onCheckedChange = { vm.updateLabsUltraPack(it) })
                }
                if (vm.labsUltraPack) {
                    Spacer(Modifier.height(6.dp))
                    Text(vm.ultraPackStatus, color = GlassAccent, style = MaterialTheme.typography.labelSmall)
                    if (vm.ultraPackDetail.isNotBlank()) {
                        Text(vm.ultraPackDetail, color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { vm.runUltraPackVerify() },
                        enabled = !vm.ultraPackBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (vm.ultraPackBusy) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (vm.ultraPackBusy) "Проверка…" else "Проверить целостность")
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    vm.openServerMod = false
                    vm.disableAllLabs()
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = GlassDanger)
            ) {
                Text("Отключить все экспериментальные функции")
            }
        }

        SettingsFolder(ctx, "extra", "Дополнительно", Icons.Outlined.Extension) {
            Text("Импорт и шифрование", style = MaterialTheme.typography.titleSmall, color = GlassText)
            Text(
                "Импорт конфигов — через «+» в Подписках или вставку текста. Секреты в SecureStore.",
                style = MaterialTheme.typography.labelMedium,
                color = GlassTextMuted
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { vm.checkForAppUpdate(ctx) },
                enabled = !vm.updateChecking && !vm.updateDownloading,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (vm.updateChecking || vm.updateDownloading) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    when {
                        vm.updateDownloading -> "Загрузка…"
                        vm.updateChecking -> "Проверка…"
                        else -> "Проверить обновление"
                    }
                )
            }
            Text("Версия ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", color = GlassTextMuted)
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                    try {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/VegsPro/VpEgs")))
                    } catch (_: Exception) {}
                }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Code, null, tint = GlassPrimary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("GitHub", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("VegsPro/VpEgs", style = MaterialTheme.typography.labelMedium, color = GlassAccent)
                }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                    try {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/mstrblock")))
                    } catch (_: Exception) {}
                }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Send, null, tint = GlassPrimary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Telegram", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("@mstrblock", style = MaterialTheme.typography.labelMedium, color = GlassAccent)
                }
            }
        }

        SettingsFolder(ctx, "dev", "Для разработчиков", Icons.Outlined.BugReport) {
            Text(
                "Диагностика. Не для повседневного использования.",
                style = MaterialTheme.typography.labelMedium,
                color = GlassTextMuted
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = {
                    val text = DebugLog.snapshot()
                    val cm = ctx.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("VpEgs debug", text))
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Скопировать debug-журнал") }
            OutlinedButton(
                onClick = { DebugLog.clear() },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Очистить журнал") }
            Text(
                "VPN connected=${com.vpegs.ms.vpn.VpEgsVpnService.isConnected} · " +
                    "control=${VpnControlService.isRunning} · " +
                    "pkg=${ctx.packageName}",
                style = MaterialTheme.typography.labelSmall,
                color = GlassTextMuted
            )
            Text(
                "Build ${BuildConfig.VERSION_NAME} / ${BuildConfig.VERSION_CODE} / ${BuildConfig.BUILD_TYPE}",
                style = MaterialTheme.typography.labelSmall,
                color = GlassTextMuted
            )
        }
    }
}

@Composable
private fun SettingsFolder(
    ctx: android.content.Context,
    key: String,
    title: String,
    icon: ImageVector,
    defaultExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by remember {
        mutableStateOf(Prefs.loadSettingsExpanded(ctx, key, defaultExpanded))
    }
    val rot by animateFloatAsState(if (expanded) 180f else 0f, label = "arrow")
    Spacer(Modifier.height(8.dp))
    GlassCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable {
                    expanded = !expanded
                    Prefs.saveSettingsExpanded(ctx, key, expanded)
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = GlassPrimary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = GlassText,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.Outlined.ExpandMore,
                null,
                tint = GlassTextMuted,
                modifier = Modifier.rotate(rot)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(Modifier.padding(top = 8.dp), content = content)
        }
    }
}

@Composable
private fun SettingsRowSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            color = GlassText,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium
        )
        GlassSwitch(checked = checked, onCheckedChange = onChange)
    }
}





@Composable
private fun SettingsRowClick(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp)
    ) {
        Text(title, color = GlassText, style = MaterialTheme.typography.bodyLarge)
        Text(subtitle, color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
    }
}


@Composable
private fun LabsToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    status: String,
    onChange: (Boolean) -> Unit,
    extra: @Composable (() -> Unit)? = null
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(GlassSurfaceHigh.copy(alpha = 0.35f))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = GlassText, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
            }
            Switch(checked = checked, onCheckedChange = onChange)
        }
        Spacer(Modifier.height(4.dp))
        Text(status, style = MaterialTheme.typography.labelSmall, color = if (checked) GlassAccent else GlassTextMuted)
        extra?.invoke()
    }
}
