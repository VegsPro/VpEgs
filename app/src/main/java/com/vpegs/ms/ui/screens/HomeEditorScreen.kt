package com.vpegs.ms.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.vpegs.ms.data.HomeElementConfig
import com.vpegs.ms.data.HomeElementType
import com.vpegs.ms.data.HomeLayoutConfig
import com.vpegs.ms.data.HomeSizeMode
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel

@Composable
fun HomeEditorScreen(vm: MainViewModel) {
    val draft = vm.homeEditorDraft ?: vm.homeLayout
    val list = remember(draft) { draft.sortedAll() }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val itemH = with(density) { 56.dp.toPx() }
    val listState = rememberLazyListState()

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 100.dp)
    ) {
        Text("Редактор главного экрана", style = MaterialTheme.typography.titleLarge, color = GlassText)
        Text("Удерживайте строку, чтобы переместить", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
        Spacer(Modifier.height(10.dp))

        // Presets
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "standard" to "Стандарт",
                "minimal" to "Минимум",
                "stats_focus" to "Статистика",
                "compact" to "Компакт"
            ).forEach { (id, title) ->
                FilterChip(
                    selected = draft.presetId == id,
                    onClick = { vm.applyHomePreset(id) },
                    label = { Text(title) }
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f)
        ) {
            itemsIndexed(list, key = { _, e -> e.id }) { index, el ->
                val isDrag = draggingId == el.id
                val selected = selectedId == el.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDrag) 2f else 0f)
                        .graphicsLayer {
                            translationY = if (isDrag) dragOffset else 0f
                            shadowElevation = if (isDrag) 10f else 0f
                        }
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            when {
                                selected -> GlassPrimary.copy(0.18f)
                                el.visible -> GlassSurfaceHigh.copy(0.45f)
                                else -> GlassSurfaceHigh.copy(0.2f)
                            }
                        )
                        .border(
                            1.dp,
                            if (selected) GlassPrimary else GlassBorder,
                            RoundedCornerShape(12.dp)
                        )
                        .pointerInput(el.id, list) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    draggingId = el.id
                                    dragOffset = 0f
                                },
                                onDragCancel = {
                                    draggingId = null
                                    dragOffset = 0f
                                },
                                onDragEnd = {
                                    val from = list.indexOfFirst { it.id == draggingId }
                                    val shift = (dragOffset / itemH).toInt()
                                    val to = (from + shift).coerceIn(0, list.lastIndex)
                                    if (from >= 0 && to != from) {
                                        val mutable = list.toMutableList()
                                        val item = mutable.removeAt(from)
                                        mutable.add(to, item)
                                        vm.updateHomeDraft { cfg ->
                                            cfg.copy(
                                                elements = mutable.mapIndexed { i, e -> e.copy(order = i) },
                                                presetId = "custom"
                                            )
                                        }
                                    }
                                    draggingId = null
                                    dragOffset = 0f
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                }
                            )
                        }
                        .clickable { selectedId = el.id }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("☰", color = GlassTextMuted)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(elementTitle(el.type), color = GlassText)
                        Text(el.type.name, style = MaterialTheme.typography.labelSmall, color = GlassTextMuted)
                    }
                    IconButton(
                        onClick = {
                            vm.updateHomeDraft { cfg ->
                                cfg.copy(
                                    elements = cfg.elements.map {
                                        if (it.id == el.id) it.copy(visible = !it.visible) else it
                                    },
                                    presetId = "custom"
                                )
                            }
                        }
                    ) {
                        Icon(
                            if (el.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                            null,
                            tint = if (el.visible) GlassPrimary else GlassTextMuted
                        )
                    }
                }
            }
        }

        // Selected element options
        val sel = list.find { it.id == selectedId }
        if (sel != null) {
            Spacer(Modifier.height(8.dp))
            Text("Параметры: ${elementTitle(sel.type)}", color = GlassText, style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(HomeSizeMode.COMPACT, HomeSizeMode.NORMAL, HomeSizeMode.LARGE).forEach { sm ->
                    FilterChip(
                        selected = sel.sizeMode == sm,
                        onClick = {
                            vm.updateHomeDraft { cfg ->
                                cfg.copy(
                                    elements = cfg.elements.map {
                                        if (it.id == sel.id) it.copy(sizeMode = sm) else it
                                    },
                                    presetId = "custom"
                                )
                            }
                        },
                        label = { Text(sm.name.lowercase()) }
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Фон", color = GlassTextMuted, modifier = Modifier.weight(1f))
                Switch(
                    checked = sel.backgroundEnabled,
                    onCheckedChange = { v ->
                        vm.updateHomeDraft { cfg ->
                            cfg.copy(
                                elements = cfg.elements.map {
                                    if (it.id == sel.id) it.copy(backgroundEnabled = v) else it
                                },
                                presetId = "custom"
                            )
                        }
                    }
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Заголовок", color = GlassTextMuted, modifier = Modifier.weight(1f))
                Switch(
                    checked = sel.showTitle,
                    onCheckedChange = { v ->
                        vm.updateHomeDraft { cfg ->
                            cfg.copy(
                                elements = cfg.elements.map {
                                    if (it.id == sel.id) it.copy(showTitle = v) else it
                                },
                                presetId = "custom"
                            )
                        }
                    }
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.cancelHomeEditor() }, modifier = Modifier.weight(1f)) {
                Text("Отмена")
            }
            OutlinedButton(onClick = { vm.resetHomeLayout() }, modifier = Modifier.weight(1f)) {
                Text("Сброс")
            }
            Button(
                onClick = { vm.saveHomeEditor() },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = GlassPrimary)
            ) {
                Text("Сохранить")
            }
        }
    }
}

private fun elementTitle(t: HomeElementType): String = when (t) {
    HomeElementType.STATUS -> "Статус VPN"
    HomeElementType.POWER -> "Кнопка подключения"
    HomeElementType.SERVER -> "Карточка сервера"
    HomeElementType.PING -> "Пинг"
    HomeElementType.IP -> "IP и страна"
    HomeElementType.SUB_TRAFFIC -> "Трафик подписки"
    HomeElementType.STATS_UP -> "Отправлено"
    HomeElementType.STATS_DOWN -> "Получено"
    HomeElementType.SPEED_UP -> "Скорость ↑"
    HomeElementType.SPEED_DOWN -> "Скорость ↓"
    HomeElementType.DURATION -> "Время подключения"
    HomeElementType.UPDATE_BANNER -> "Обновление приложения"
    HomeElementType.BEST_HINT -> "Подсказка"
    HomeElementType.ACTIONS -> "Кнопки действий"
}
