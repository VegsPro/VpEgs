package com.vpegs.ms.ui.screens

import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vpegs.ms.BuildConfig
import com.vpegs.ms.ui.components.GlassCard
import com.vpegs.ms.ui.components.GlassSwitch
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel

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

        Text("Оформление", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Тема", style = MaterialTheme.typography.bodyLarge, color = GlassText)
            Spacer(Modifier.height(10.dp))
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
                                        Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(p.primary)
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
        }

        Spacer(Modifier.height(12.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Glass-эффект", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text(
                        "Размытие фона (Haze). Выключите на слабых устройствах",
                        style = MaterialTheme.typography.labelMedium,
                        color = GlassTextMuted
                    )
                }
                GlassSwitch(
                    checked = vm.glassEffect,
                    onCheckedChange = { vm.updateGlassEffect(it) }
                )
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Отправка HWID", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text(
                        "Для подписок с привязкой к устройству. По умолчанию выкл.",
                        style = MaterialTheme.typography.labelMedium,
                        color = GlassTextMuted
                    )
                    if (vm.sendHwid) {
                        Text(
                            "ID: ${com.vpegs.ms.core.HwidHelper.shortId(ctx)}…",
                            style = MaterialTheme.typography.labelSmall,
                            color = GlassAccent
                        )
                    }
                }
                GlassSwitch(
                    checked = vm.sendHwid,
                    onCheckedChange = { vm.updateSendHwid(it) }
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("Безопасность и сеть", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Kill Switch", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("При обрыве VPN — не пускать трафик в открытую сеть (маркер + блок до реконнекта)", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.killSwitch, onCheckedChange = { vm.updateKillSwitch(it) })
            }
            Spacer(Modifier.height(12.dp)); HorizontalDivider(color = GlassBorder); Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Блок IPv6", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Режет IPv6-утечки, если сервер без IPv6", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.blockIpv6, onCheckedChange = { vm.updateBlockIpv6(it) })
            }
            Spacer(Modifier.height(12.dp)); HorizontalDivider(color = GlassBorder); Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("DNS только через VPN", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Снижает DNS-утечки к провайдеру", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.forceVpnDns, onCheckedChange = { vm.updateForceVpnDns(it) })
            }
            Spacer(Modifier.height(12.dp)); HorizontalDivider(color = GlassBorder); Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Мониторинг туннеля", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Проверка SOCKS / handshake · ${vm.tunnelHealthText}", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.healthMonitorOn, onCheckedChange = { vm.updateHealthMonitor(it) })
            }
            Spacer(Modifier.height(12.dp)); HorizontalDivider(color = GlassBorder); Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("DDNS / смена IP endpoint", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Периодически учитывать новый IP хоста (для DDNS)", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.ddnsRefresh, onCheckedChange = { vm.updateDdnsRefresh(it) })
            }
            Spacer(Modifier.height(12.dp)); HorizontalDivider(color = GlassBorder); Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Локальный SOCKS (LAN)", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("127.0.0.1:10808 или 0.0.0.0:10808 для других устройств (осторожно)", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.localProxyLan, onCheckedChange = { vm.updateLocalProxyLan(it) })
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("Автоподключение", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-connect", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Подключать VPN при появлении сети", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.autoConnect, onCheckedChange = { vm.updateAutoConnect(it) })
            }
            Spacer(Modifier.height(12.dp)); HorizontalDivider(color = GlassBorder); Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Только недоверенный Wi‑Fi", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Не трогать SSID из белого списка", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.autoConnectUntrustedOnly, onCheckedChange = { vm.updateAutoConnectUntrustedOnly(it) })
            }
            Spacer(Modifier.height(12.dp))
            Text("Доверенные Wi‑Fi (SSID через запятую)", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = vm.trustedWifiSsids,
                onValueChange = { vm.updateTrustedWifiText(it) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Home, Office") },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = GlassPrimary,
                    unfocusedBorderColor = GlassBorder,
                    focusedTextColor = GlassText,
                    unfocusedTextColor = GlassText,
                    cursorColor = GlassPrimary
                )
            )
        }

        Spacer(Modifier.height(16.dp))
        Text("Импорт и шифрование", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text(
                "Конфиги дополнительно пишутся в EncryptedSharedPreferences (Android Keystore). " +
                    "Импорт: Подписки → вставка ссылки/JSON/QR. WireGuard/AmneziaWG сохраняются, но туннель пока через Xray.",
                style = MaterialTheme.typography.labelMedium,
                color = GlassTextMuted
            )
        }


        Spacer(Modifier.height(16.dp))
        Text("Кнопка в шторке", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("При включении — лучший сервер", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text(
                        "Как «Лучший»: фильтры РФ / подписки, уведомление «Подбор сервера…»",
                        style = MaterialTheme.typography.labelMedium,
                        color = GlassTextMuted
                    )
                }
                GlassSwitch(
                    checked = vm.tileUseBest,
                    onCheckedChange = { vm.saveTileSettings(useBest = it) }
                )
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Подзаголовок на плитке", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Имя сервера / Вкл·Выкл", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(
                    checked = vm.tileShowSubtitle,
                    onCheckedChange = { vm.saveTileSettings(showSubtitle = it) }
                )
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Уведомление о подборе", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Системное «Подбор сервера…»", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(
                    checked = vm.tileNotifyPick,
                    onCheckedChange = { vm.saveTileSettings(notifyPick = it) }
                )
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Только избранные", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Плитка ищет лучший среди ★", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(
                    checked = vm.tileOnlyFavorites,
                    onCheckedChange = { vm.saveTileSettings(onlyFavorites = it) }
                )
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(Modifier.height(12.dp))
            Text("Макс. пинг для плитки", style = MaterialTheme.typography.bodyLarge, color = GlassText)
            Text(
                if (vm.tileMaxPingMs <= 0) "Без ограничения"
                else "Не брать серверы медленнее ${vm.tileMaxPingMs} ms",
                style = MaterialTheme.typography.labelMedium,
                color = GlassTextMuted
            )
            Slider(
                value = vm.tileMaxPingMs.toFloat().coerceIn(0f, 500f),
                onValueChange = { vm.saveTileSettings(maxPingMs = it.toInt()) },
                valueRange = 0f..500f,
                steps = 9,
                colors = SliderDefaults.colors(
                    thumbColor = GlassAccent,
                    activeTrackColor = GlassPrimary
                )
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("выкл", color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
                Text("500 ms", color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("Пинг", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text(
                "Средний пинг за ${vm.pingSeconds} с",
                style = MaterialTheme.typography.bodyLarge,
                color = GlassText
            )
            Text(
                "Несколько замеров, показывается среднее",
                style = MaterialTheme.typography.labelMedium,
                color = GlassTextMuted
            )
            Spacer(Modifier.height(8.dp))
            Slider(
                value = vm.pingSeconds.toFloat(),
                onValueChange = { vm.updatePingSeconds(it.toInt()) },
                valueRange = 1f..15f,
                steps = 13,
                colors = SliderDefaults.colors(
                    thumbColor = GlassAccent,
                    activeTrackColor = GlassPrimary
                )
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("1 с", color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
                Text("15 с", color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
            }
        }


        Spacer(Modifier.height(16.dp))
        Text("Серверы", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Протокол у сервера", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Бейдж VLESS / Reality и т.д.", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.showServerProtocol, onCheckedChange = { vm.updateShowServerProtocol(it) })
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("IP у сервера", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Флаг + адрес, например 🇫🇷 1.2.3.4", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.showServerIp, onCheckedChange = { vm.updateShowServerIp(it) })
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("Подписки", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Базовые сервера", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("VpEgs Config ⭐", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.showBuiltinServers, onCheckedChange = { vm.updateShowBuiltin(it) })
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Update, null, tint = GlassPrimary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Автообновление при запуске", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Обновлять подписки при открытии", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.autoUpdateOnLaunch, onCheckedChange = { vm.updateAutoUpdateOnLaunch(it) })
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(Modifier.height(12.dp))
            Text("Интервал автообновления (ч)", style = MaterialTheme.typography.bodyLarge, color = GlassText)
            Text("Для подписок с включённым авто", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
            Slider(
                value = vm.bgUpdateHours.toFloat(),
                onValueChange = { vm.updateBgUpdateHours(it.toInt()) },
                valueRange = 1f..24f,
                steps = 22,
                colors = SliderDefaults.colors(thumbColor = GlassAccent, activeTrackColor = GlassPrimary)
            )
            Text("${vm.bgUpdateHours} ч", color = GlassPrimary, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Фоновое обновление", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Даже когда приложение закрыто", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                GlassSwitch(checked = vm.bgUpdateEnabled, onCheckedChange = { vm.updateBgUpdateEnabled(it) })
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("Обновление", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            val ctx = LocalContext.current
            val act = ctx as? android.app.Activity
            Text(
                "Текущая: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.bodyMedium,
                color = GlassText
            )

            when {
                vm.updateDownloading -> {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Скачивание ${vm.updateVersionName.ifBlank { vm.updateVersionCode.toString() }}… ${(vm.updateProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = GlassTextMuted
                    )
                    Spacer(Modifier.height(8.dp))
                    com.vpegs.ms.ui.components.GlassProgressBar(vm.updateProgress)
                }
                vm.updateAvailable && vm.updateDownloaded -> {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Готово: ${vm.updateVersionName.ifBlank { vm.updateVersionCode.toString() }}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = GlassText
                    )
                    Text(
                        "APK в кеше · можно установить",
                        style = MaterialTheme.typography.labelMedium,
                        color = GlassTextMuted
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { act?.let { vm.installUpdate(it) } },
                            colors = ButtonDefaults.buttonColors(containerColor = GlassPrimary)
                        ) { Text("Установить") }
                        OutlinedButton(
                            onClick = { vm.checkForAppUpdate(ctx.applicationContext) },
                            enabled = !vm.updateChecking,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = GlassText)
                        ) {
                            if (vm.updateChecking) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = GlassPrimary)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (vm.updateChecking) "Проверка…" else "Проверить снова")
                        }
                    }
                }
                vm.updateAvailable -> {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Доступна ${vm.updateVersionName.ifBlank { vm.updateVersionCode.toString() }}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = GlassText
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { vm.checkForAppUpdate(ctx.applicationContext) },
                        colors = ButtonDefaults.buttonColors(containerColor = GlassPrimary)
                    ) { Text("Скачать") }
                }
                else -> {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { vm.checkForAppUpdate(ctx.applicationContext) },
                        enabled = !vm.updateChecking,
                        colors = ButtonDefaults.buttonColors(containerColor = GlassPrimary)
                    ) {
                        if (vm.updateChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = GlassText
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Проверка…")
                        } else {
                            Text("Проверить обновление")
                        }
                    }
                    if (vm.workStatus.isNotBlank() &&
                        (vm.workStatus.contains("актуальн", ignoreCase = true) ||
                            vm.workStatus.contains("обновлен", ignoreCase = true) ||
                            vm.workStatus.contains("Не удалось", ignoreCase = true))
                    ) {
                        Spacer(Modifier.height(6.dp))
                        Text(vm.workStatus, style = MaterialTheme.typography.labelMedium, color = GlassAccent)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))


        Text("Отладка", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text(
                "Журнал действий и ошибок. Скопируйте и отправьте в поддержку.",
                style = MaterialTheme.typography.labelMedium,
                color = GlassTextMuted
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val log = com.vpegs.ms.core.DebugLog.snapshot()
                        val cm = ctx.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("VpEgs debug", log.ifBlank { "(пусто)" }))
                        android.widget.Toast.makeText(ctx, "Журнал скопирован", android.widget.Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GlassPrimary)
                ) { Text("Копировать журнал") }
                OutlinedButton(onClick = {
                    com.vpegs.ms.core.DebugLog.clear(ctx)
                    android.widget.Toast.makeText(ctx, "Очищено", android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("Очистить") }
            }
        }
        Spacer(Modifier.height(16.dp))



        Text("Управление и уведомления", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        val nctx = androidx.compose.ui.platform.LocalContext.current
        GlassCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Расширенное уведомление VPN", color = GlassText)
                    Text("Сервер, пинг и кнопки в шторке", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                Switch(checked = vm.notifEnabled, onCheckedChange = {
                    vm.notifEnabled = it
                    com.vpegs.ms.data.Prefs.saveNotifEnabled(nctx, it)
                })
            }
            if (vm.notifEnabled) {
                Spacer(Modifier.height(8.dp))
                SettingsRowSwitch("Показывать сервер", vm.notifShowServer) {
                    vm.notifShowServer = it; com.vpegs.ms.data.Prefs.saveNotifShowServer(nctx, it)
                }
                SettingsRowSwitch("Показывать пинг", vm.notifShowPing) {
                    vm.notifShowPing = it; com.vpegs.ms.data.Prefs.saveNotifShowPing(nctx, it)
                }
                SettingsRowSwitch("Кнопка Старт/Стоп", vm.notifBtnToggle) {
                    vm.notifBtnToggle = it; com.vpegs.ms.data.Prefs.saveNotifBtnToggle(nctx, it)
                }
                SettingsRowSwitch("Кнопка «Лучший»", vm.notifBtnBest) {
                    vm.notifBtnBest = it; com.vpegs.ms.data.Prefs.saveNotifBtnBest(nctx, it)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Режим уведомления", color = GlassTextMuted, style = MaterialTheme.typography.labelMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("always" to "Всегда", "connected" to "Только ON", "off" to "Выкл").forEach { (id, label) ->
                    FilterChip(
                        selected = vm.notifMode == id,
                        onClick = {
                            vm.notifMode = id
                            com.vpegs.ms.data.Prefs.saveNotifMode(nctx, id)
                            if (id != "off" && vm.notifEnabled) com.vpegs.ms.vpn.VpnControlService.start(nctx)
                        },
                        label = { Text(label) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            SettingsRowSwitch("Восстановить уведомление после перезагрузки", vm.bootRestoreNotif) {
                vm.bootRestoreNotif = it
                com.vpegs.ms.data.Prefs.saveBootRestoreNotif(nctx, it)
            }
            SettingsRowSwitch("Восстановить VPN после перезагрузки", vm.bootRestoreVpn) {
                vm.bootRestoreVpn = it
                com.vpegs.ms.data.Prefs.saveBootRestoreVpn(nctx, it)
            }
            SettingsRowSwitch("Автоподключение после «Лучший»", vm.autoConnectBest) {
                vm.autoConnectBest = it; com.vpegs.ms.data.Prefs.saveAutoConnectBest(nctx, it)
            }
            SettingsRowSwitch("Живой пинг в фоне", vm.livePingEnabled) {
                vm.livePingEnabled = it; com.vpegs.ms.data.Prefs.saveLivePingEnabled(nctx, it)
            }
            if (vm.livePingEnabled) {
                Text("Интервал пинга: ${vm.livePingIntervalSec} с", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                Slider(
                    value = vm.livePingIntervalSec.toFloat(),
                    onValueChange = {
                        vm.livePingIntervalSec = it.toInt().coerceIn(5, 120)
                        com.vpegs.ms.data.Prefs.saveLivePingInterval(nctx, vm.livePingIntervalSec)
                    },
                    valueRange = 5f..120f
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("Обратная связь", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Тактильный отклик", style = MaterialTheme.typography.bodyLarge, color = GlassText)
                    Text("Вибрация при нажатиях", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
                }
                Switch(
                    checked = vm.hapticsEnabled,
                    onCheckedChange = { vm.updateHapticsEnabled(it) }
                )
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { vm.restoreRuDomains() }) {
                Text("Восстановить базовые RU-домены", color = GlassPrimary)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("О VpEgs", style = MaterialTheme.typography.titleMedium, color = GlassText)
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Info(Icons.Outlined.Info, "Версия", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            Info(Icons.Outlined.Security, "Конфиденциальность", "Данные только на устройстве")
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        try {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/VegsPro/VpEgs"))
                            )
                        } catch (_: Exception) {}
                    }
                    .padding(vertical = 8.dp),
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
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        try {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/mstrblock"))
                            )
                        } catch (_: Exception) {}
                    }
                    .padding(vertical = 8.dp),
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
    }
}

@Composable
private fun Info(icon: ImageVector, title: String, sub: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = GlassPrimary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = GlassText)
            Text(sub, style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
        }
    }
}


@Composable
private fun SettingsRowSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = GlassText, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
