package com.vpegs.ms.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import com.vpegs.ms.data.HomeElementConfig
import com.vpegs.ms.data.HomeElementType
import com.vpegs.ms.data.HomeLayoutConfig
import com.vpegs.ms.data.HomeSizeMode
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel

private enum class EditorSheet { None, Elements, Appearance, Size, Layers }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeEditorScreen(vm: MainViewModel) {
    val draft = vm.homeEditorDraft ?: vm.homeLayout
    var selectedId by remember { mutableStateOf<String?>(null) }
    var sheet by remember { mutableStateOf(EditorSheet.None) }
    var undoStack by remember { mutableStateOf(listOf<HomeLayoutConfig>()) }
    var redoStack by remember { mutableStateOf(listOf<HomeLayoutConfig>()) }

    fun pushUndo() {
        val cur = vm.homeEditorDraft ?: return
        undoStack = (undoStack + cur).takeLast(30)
        redoStack = emptyList()
    }

    fun applyDraft(newCfg: HomeLayoutConfig) {
        pushUndo()
        vm.homeEditorDraft = newCfg.copy(presetId = "custom")
    }

    fun undo() {
        val prev = undoStack.lastOrNull() ?: return
        val cur = vm.homeEditorDraft
        undoStack = undoStack.dropLast(1)
        if (cur != null) redoStack = redoStack + cur
        vm.homeEditorDraft = prev
    }

    fun redo() {
        val next = redoStack.lastOrNull() ?: return
        val cur = vm.homeEditorDraft
        redoStack = redoStack.dropLast(1)
        if (cur != null) undoStack = undoStack + cur
        vm.homeEditorDraft = next
    }

    val selected = draft.elements.find { it.id == selectedId }
    val visibleSorted = remember(draft) { draft.sortedAll() }

    Scaffold(
        containerColor = GlassBg,
        topBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { vm.cancelHomeEditor() }) {
                    Icon(Icons.Outlined.Close, "Закрыть", tint = GlassText)
                }
                Text(
                    "Редактор главного экрана",
                    style = MaterialTheme.typography.titleMedium,
                    color = GlassText,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { undo() }, enabled = undoStack.isNotEmpty()) {
                    Icon(Icons.Outlined.Undo, "Undo", tint = if (undoStack.isNotEmpty()) GlassPrimary else GlassTextMuted)
                }
                IconButton(onClick = { redo() }, enabled = redoStack.isNotEmpty()) {
                    Icon(Icons.Outlined.Redo, "Redo", tint = if (redoStack.isNotEmpty()) GlassPrimary else GlassTextMuted)
                }
            }
        },
        bottomBar = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .background(GlassSurface.copy(alpha = 0.92f))
                    .border(1.dp, GlassBorder)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                // Presets
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "standard" to "Стандарт",
                        "minimal" to "Минимум",
                        "stats_focus" to "Статистика",
                        "compact" to "Компакт"
                    ).forEach { (id, title) ->
                        FilterChip(
                            selected = draft.presetId == id,
                            onClick = {
                                pushUndo()
                                vm.applyHomePreset(id)
                            },
                            label = { Text(title) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EditorTool("Элементы", Icons.Outlined.List) { sheet = EditorSheet.Elements }
                    EditorTool("Вид", Icons.Outlined.Palette) {
                        if (selectedId != null) sheet = EditorSheet.Appearance
                    }
                    EditorTool("Размер", Icons.Outlined.PhotoSizeSelectLarge) {
                        if (selectedId != null) sheet = EditorSheet.Size
                    }
                    EditorTool("Слои", Icons.Outlined.Layers) { sheet = EditorSheet.Layers }
                    Button(
                        onClick = { vm.saveHomeEditor() },
                        colors = ButtonDefaults.buttonColors(containerColor = GlassPrimary),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) { Text("Готово") }
                }
            }
        }
    ) { pad ->
        // Live preview — reorderable list of real-looking blocks
        var draggingId by remember { mutableStateOf<String?>(null) }
        var dragOffset by remember { mutableFloatStateOf(0f) }
        val density = LocalDensity.current
        val itemH = with(density) { 72.dp.toPx() }

        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            itemsIndexed(visibleSorted, key = { _, e -> e.id }) { index, el ->
                if (!el.visible) return@itemsIndexed
                val isSel = el.id == selectedId
                val isDrag = el.id == draggingId
                val scale by animateFloatAsState(if (isDrag) 1.03f else 1f, label = "scale")
                Box(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDrag) 2f else 0f)
                        .graphicsLayer {
                            translationY = if (isDrag) dragOffset else 0f
                            shadowElevation = if (isDrag) 12f else 0f
                            this.scaleX = scale
                            this.scaleY = scale
                        }
                        .clip(RoundedCornerShape(el.cornerRadius.dp))
                        .then(
                            if (isSel) Modifier.border(2.dp, GlassPrimary, RoundedCornerShape(el.cornerRadius.dp))
                            else Modifier
                        )
                        .pointerInput(el.id, visibleSorted) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    draggingId = el.id
                                    selectedId = el.id
                                    dragOffset = 0f
                                },
                                onDragCancel = { draggingId = null; dragOffset = 0f },
                                onDragEnd = {
                                    val from = visibleSorted.indexOfFirst { it.id == draggingId }
                                    val shift = (dragOffset / itemH).toInt()
                                    val to = (from + shift).coerceIn(0, visibleSorted.lastIndex)
                                    if (from >= 0 && to != from) {
                                        val mutable = visibleSorted.toMutableList()
                                        val item = mutable.removeAt(from)
                                        mutable.add(to, item)
                                        applyDraft(
                                            draft.copy(
                                                elements = draft.elements.map { e ->
                                                    val ni = mutable.indexOfFirst { it.id == e.id }
                                                    if (ni >= 0) e.copy(order = ni) else e
                                                }.sortedBy { it.order }.mapIndexed { i, e -> e.copy(order = i) }
                                            )
                                        )
                                    }
                                    draggingId = null
                                    dragOffset = 0f
                                },
                                onDrag = { c, a -> c.consume(); dragOffset += a.y }
                            )
                        }
                        .clickable { selectedId = el.id }
                ) {
                    EditorPreviewBlock(el, vm)
                }
            }
        }
    }

    if (sheet != EditorSheet.None) {
        ModalBottomSheet(
            onDismissRequest = { sheet = EditorSheet.None },
            containerColor = GlassSurface
        ) {
            when (sheet) {
                EditorSheet.Elements, EditorSheet.Layers -> {
                    Text(
                        "Элементы",
                        style = MaterialTheme.typography.titleMedium,
                        color = GlassText,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .padding(horizontal = 12.dp)
                    ) {
                        items(draft.sortedAll(), key = { it.id }) { el ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedId = el.id
                                        sheet = EditorSheet.None
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(elementTitle(el.type), color = GlassText, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = el.visible,
                                    onCheckedChange = { v ->
                                        // Power/status always visible for safety
                                        if (!v && el.type in setOf(HomeElementType.POWER, HomeElementType.STATUS)) return@Switch
                                        applyDraft(
                                            draft.copy(
                                                elements = draft.elements.map {
                                                    if (it.id == el.id) it.copy(visible = v) else it
                                                }
                                            )
                                        )
                                    }
                                )
                            }
                            HorizontalDivider(color = GlassBorder.copy(alpha = 0.5f))
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
                EditorSheet.Appearance -> {
                    val el = selected
                    if (el == null) {
                        Text("Сначала выберите элемент", color = GlassTextMuted, modifier = Modifier.padding(16.dp))
                    } else {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(elementTitle(el.type), color = GlassText, style = MaterialTheme.typography.titleMedium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Фон", color = GlassText, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = el.backgroundEnabled,
                                    onCheckedChange = { v ->
                                        applyDraft(draft.copy(elements = draft.elements.map {
                                            if (it.id == el.id) it.copy(backgroundEnabled = v) else it
                                        }))
                                    }
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Обводка", color = GlassText, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = el.borderEnabled,
                                    onCheckedChange = { v ->
                                        applyDraft(draft.copy(elements = draft.elements.map {
                                            if (it.id == el.id) it.copy(borderEnabled = v) else it
                                        }))
                                    }
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Заголовок", color = GlassText, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = el.showTitle,
                                    onCheckedChange = { v ->
                                        applyDraft(draft.copy(elements = draft.elements.map {
                                            if (it.id == el.id) it.copy(showTitle = v) else it
                                        }))
                                    }
                                )
                            }
                            Text("Скругление: ${el.cornerRadius}", color = GlassTextMuted)
                            Slider(
                                value = el.cornerRadius.toFloat(),
                                onValueChange = { v ->
                                    vm.homeEditorDraft = draft.copy(
                                        elements = draft.elements.map {
                                            if (it.id == el.id) it.copy(cornerRadius = v.toInt()) else it
                                        },
                                        presetId = "custom"
                                    )
                                },
                                valueRange = 4f..28f
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
                EditorSheet.Size -> {
                    val el = selected
                    if (el == null) {
                        Text("Сначала выберите элемент", color = GlassTextMuted, modifier = Modifier.padding(16.dp))
                    } else {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Размер: ${elementTitle(el.type)}", color = GlassText)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HomeSizeMode.entries.forEach { sm ->
                                    FilterChip(
                                        selected = el.sizeMode == sm,
                                        onClick = {
                                            applyDraft(draft.copy(elements = draft.elements.map {
                                                if (it.id == el.id) it.copy(sizeMode = sm) else it
                                            }))
                                        },
                                        label = { Text(sm.name.lowercase()) }
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
                else -> {}
            }
        }
    }
}

@Composable
private fun EditorTool(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Icon(icon, null, tint = GlassPrimary, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = GlassTextMuted)
    }
}

@Composable
private fun EditorPreviewBlock(el: HomeElementConfig, vm: MainViewModel) {
    val pad = when (el.sizeMode) {
        HomeSizeMode.COMPACT -> 8.dp
        HomeSizeMode.LARGE -> 16.dp
        else -> 12.dp
    }
    val shape = RoundedCornerShape(el.cornerRadius.dp)
    val mod = Modifier
        .fillMaxWidth()
        .then(
            if (el.backgroundEnabled)
                Modifier
                    .background(GlassSurfaceHigh.copy(alpha = 0.5f), shape)
                    .then(if (el.borderEnabled) Modifier.border(1.dp, GlassBorder, shape) else Modifier)
            else Modifier
        )
        .padding(pad)

    Column(mod) {
        when (el.type) {
            HomeElementType.STATUS -> Text(
                when (vm.connState) {
                    com.vpegs.ms.data.ConnState.CONNECTED -> "Подключено"
                    com.vpegs.ms.data.ConnState.CONNECTING -> "Подключение…"
                    else -> "Отключено"
                },
                color = GlassAccent,
                style = MaterialTheme.typography.titleMedium
            )
            HomeElementType.POWER -> Text("●  Кнопка VPN", color = GlassPrimary, style = MaterialTheme.typography.titleLarge)
            HomeElementType.ACTIONS -> Text("Пинг · Обновить · Лучший", color = GlassText)
            HomeElementType.SERVER -> {
                val s = vm.selectedServer
                Text(
                    if (s != null) "${s.flag} ${s.name}" else "Сервер",
                    color = GlassText,
                    style = MaterialTheme.typography.titleMedium
                )
            }
            HomeElementType.IP -> Text("IP  ${vm.publicIp ?: "—"}", color = GlassText)
            HomeElementType.DURATION -> Text("Время  ${vm.fmtDuration(vm.sessionDurationSec())}", color = GlassText)
            HomeElementType.STATS_UP -> Text("↑  ${vm.fmtBytes(vm.stats.uploadBytes)}", color = GlassText)
            HomeElementType.STATS_DOWN -> Text("↓  ${vm.fmtBytes(vm.stats.downloadBytes)}", color = GlassText)
            HomeElementType.SPEED_UP -> Text("Скор. ↑  ${vm.stats.speedUp}", color = GlassText)
            HomeElementType.SPEED_DOWN -> Text("Скор. ↓  ${vm.stats.speedDown}", color = GlassText)
            HomeElementType.SUB_TRAFFIC -> Text("Трафик подписки", color = GlassTextMuted)
            HomeElementType.PING -> Text("Пинг", color = GlassText)
            HomeElementType.UPDATE_BANNER -> Text("Баннер обновления", color = GlassTextMuted)
            HomeElementType.BEST_HINT -> Text("Подсказка", color = GlassTextMuted)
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
    HomeElementType.UPDATE_BANNER -> "Обновление"
    HomeElementType.BEST_HINT -> "Подсказка"
    HomeElementType.ACTIONS -> "Кнопки действий"
}
