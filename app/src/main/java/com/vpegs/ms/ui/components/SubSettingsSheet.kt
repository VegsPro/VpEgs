package com.vpegs.ms.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vpegs.ms.core.Haptics
import com.vpegs.ms.data.Prefs
import com.vpegs.ms.data.Subscription
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubSettingsSheet(vm: MainViewModel, sub: Subscription, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var custom by remember {
        mutableStateOf(
            try {
                JSONObject(Prefs.loadSubOverrides(ctx)).optJSONObject(sub.id)?.optBoolean("custom", false) == true
            } catch (_: Exception) { false }
        )
    }
    var autoUpdate by remember { mutableStateOf(sub.autoUpdate) }
    var interval by remember {
        mutableIntStateOf(
            try {
                JSONObject(Prefs.loadSubOverrides(ctx)).optJSONObject(sub.id)?.optInt("intervalHours", sub.updateIntervalHours)
                    ?: sub.updateIntervalHours
            } catch (_: Exception) { sub.updateIntervalHours }
        )
    }
    var pingAfter by remember {
        mutableStateOf(
            try {
                JSONObject(Prefs.loadSubOverrides(ctx)).optJSONObject(sub.id)?.optBoolean("pingAfter", true) ?: true
            } catch (_: Exception) { true }
        )
    }
    var updateOnLaunch by remember {
        mutableStateOf(
            try {
                JSONObject(Prefs.loadSubOverrides(ctx)).optJSONObject(sub.id)?.optBoolean("updateOnLaunch", true) ?: true
            } catch (_: Exception) { true }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = GlassSurfaceHigh,
        contentColor = GlassText
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text("Настройки подписки", style = MaterialTheme.typography.titleLarge, color = GlassText, fontWeight = FontWeight.SemiBold)
            Text(sub.name, style = MaterialTheme.typography.bodyMedium, color = GlassTextMuted)
            Spacer(Modifier.height(16.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Индивидуальные настройки", color = GlassText)
                    Text(
                        if (custom) "Свои параметры" else "Как в приложении (по умолчанию)",
                        style = MaterialTheme.typography.labelMedium,
                        color = GlassTextMuted
                    )
                }
                Switch(
                    checked = custom,
                    onCheckedChange = {
                        Haptics.perform(ctx, Haptics.Kind.TOGGLE)
                        custom = it
                        if (!it) vm.resetSubOverride(sub.id)
                    }
                )
            }
            Spacer(Modifier.height(12.dp))
            if (custom) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Автообновление", color = GlassText, modifier = Modifier.weight(1f))
                    Switch(checked = autoUpdate, onCheckedChange = {
                        Haptics.perform(ctx, Haptics.Kind.TOGGLE)
                        autoUpdate = it
                    })
                }
                Spacer(Modifier.height(8.dp))
                Text("Интервал: $interval ч", color = GlassTextMuted, style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = interval.toFloat(),
                    onValueChange = { interval = it.toInt().coerceIn(1, 48) },
                    valueRange = 1f..48f,
                    steps = 46
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Обновлять при запуске", color = GlassText, modifier = Modifier.weight(1f))
                    Switch(checked = updateOnLaunch, onCheckedChange = {
                        Haptics.perform(ctx, Haptics.Kind.TOGGLE)
                        updateOnLaunch = it
                    })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Пинг после обновления", color = GlassText, modifier = Modifier.weight(1f))
                    Switch(checked = pingAfter, onCheckedChange = {
                        Haptics.perform(ctx, Haptics.Kind.TOGGLE)
                        pingAfter = it
                    })
                }
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        Haptics.perform(ctx, Haptics.Kind.SUCCESS)
                        vm.applySubOverride(sub.id, autoUpdate, interval, pingAfter)
                        try {
                            val obj = JSONObject(Prefs.loadSubOverrides(ctx))
                            val entry = obj.optJSONObject(sub.id) ?: JSONObject()
                            entry.put("updateOnLaunch", updateOnLaunch)
                            entry.put("custom", true)
                            obj.put(sub.id, entry)
                            Prefs.saveSubOverrides(ctx, obj.toString())
                        } catch (_: Exception) {}
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = GlassPrimary)
                ) { Text("Сохранить") }
            }
            TextButton(
                onClick = {
                    Haptics.perform(ctx, Haptics.Kind.WARNING)
                    vm.resetSubOverride(sub.id)
                    custom = false
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Вернуть по умолчанию", color = GlassDanger) }
        }
    }
}
