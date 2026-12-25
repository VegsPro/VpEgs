package com.vpegs.ms.ui.screens

import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel

@Composable
fun HomeScreen(vm: MainViewModel) {
    val ctx = LocalContext.current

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

    // Reactive: homeLayout change after Save immediately rebuilds UI
    key(vm.homeLayout) {
        HomeScreenContent(
            vm = vm,
            layout = vm.homeLayout,
            editMode = false
        )
    }

    if (vm.showBestSettings) {
        BestSettingsDialog(vm)
    }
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
