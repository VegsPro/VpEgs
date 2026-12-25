package com.vpegs.ms.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.vpegs.ms.data.HomeElementType
import com.vpegs.ms.data.HomeLayoutConfig
import com.vpegs.ms.data.HomeSizeMode
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel

private enum class EditorSheet { None, Elements, Appearance, Size }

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

    Scaffold(
        containerColor = GlassBg,
        topBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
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
                    Icon(
                        Icons.Outlined.Undo, null,
                        tint = if (undoStack.isNotEmpty()) GlassPrimary else GlassTextMuted
                    )
                }
                IconButton(onClick = { redo() }, enabled = redoStack.isNotEmpty()) {
                    Icon(
                        Icons.Outlined.Redo, null,
                        tint = if (redoStack.isNotEmpty()) GlassPrimary else GlassTextMuted
                    )
                }
            }
        },
        bottomBar = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .background(GlassSurface.copy(alpha = 0.95f))
                    .border(1.dp, GlassBorder)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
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
                    ToolBtn("Элементы", Icons.Outlined.List) { sheet = EditorSheet.Elements }
                    ToolBtn("Вид", Icons.Outlined.Palette) {
                        if (selectedId != null) sheet = EditorSheet.Appearance
                    }
                    ToolBtn("Размер", Icons.Outlined.PhotoSizeSelectLarge) {
                        if (selectedId != null) sheet = EditorSheet.Size
                    }
                    Button(
                        onClick = { vm.saveHomeEditor() },
                        colors = ButtonDefaults.buttonColors(containerColor = GlassPrimary),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) { Text("Готово") }
                }
            }
        }
    ) { pad ->
        // SAME renderer as HomeScreen — temporary draft config
        Box(Modifier.fillMaxSize().padding(pad)) {
            HomeScreenContent(
                vm = vm,
                layout = draft,
                editMode = true,
                selectedId = selectedId,
                onSelect = { selectedId = it },
                onReorder = { from, to ->
                    val visible = draft.sortedVisible().toMutableList()
                    if (from !in visible.indices || to !in visible.indices) return@HomeScreenContent
                    val item = visible.removeAt(from)
                    visible.add(to, item)
                    // Merge: re-order all elements by new visible order, keep hidden at end
                    val hidden = draft.elements.filter { !it.visible }
                    val newEls = visible.mapIndexed { i, e -> e.copy(order = i) } +
                        hidden.mapIndexed { i, e -> e.copy(order = visible.size + i) }
                    applyDraft(draft.copy(elements = newEls))
                }
            )
        }
    }

    if (sheet != EditorSheet.None) {
        ModalBottomSheet(
            onDismissRequest = { sheet = EditorSheet.None },
            containerColor = GlassSurface
        ) {
            when (sheet) {
                EditorSheet.Elements -> {
                    Text(
                        "Элементы",
                        style = MaterialTheme.typography.titleMedium,
                        color = GlassText,
                        modifier = Modifier.padding(16.dp)
                    )
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 400.dp)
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
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(titleOf(el.type), color = GlassText, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = el.visible,
                                    onCheckedChange = { v ->
                                        if (!v && el.type in setOf(
                                                HomeElementType.POWER,
                                                HomeElementType.STATUS
                                            )
                                        ) return@Switch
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
                            HorizontalDivider(color = GlassBorder.copy(0.4f))
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
                EditorSheet.Appearance -> {
                    val el = selected
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (el == null) {
                            Text("Выберите элемент на экране", color = GlassTextMuted)
                        } else {
                            Text(titleOf(el.type), color = GlassText, style = MaterialTheme.typography.titleMedium)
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
                            Text("Скругление ${el.cornerRadius}", color = GlassTextMuted)
                            Slider(
                                value = el.cornerRadius.toFloat(),
                                onValueChange = { v ->
                                    // live preview without undo spam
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
                    Spacer(Modifier.height(20.dp))
                }
                EditorSheet.Size -> {
                    val el = selected
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (el == null) {
                            Text("Выберите элемент", color = GlassTextMuted)
                        } else {
                            Text("Размер: ${titleOf(el.type)}", color = GlassText)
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
                    Spacer(Modifier.height(20.dp))
                }
                else -> {}
            }
        }
    }
}

@Composable
private fun ToolBtn(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(icon, null, tint = GlassPrimary, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = GlassTextMuted)
    }
}

private fun titleOf(t: HomeElementType): String = when (t) {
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
