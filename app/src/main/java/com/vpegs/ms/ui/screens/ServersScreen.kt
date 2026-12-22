@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.vpegs.ms.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Reorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.vpegs.ms.data.ServerNode
import com.vpegs.ms.data.Subscription
import com.vpegs.ms.ui.components.ProtocolBadge
import com.vpegs.ms.ui.components.TrafficBadge
import com.vpegs.ms.ui.components.ServerDetailSheet
import com.vpegs.ms.core.Haptics
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel
import com.vpegs.ms.viewmodel.ServerSort
import kotlin.math.roundToInt

private sealed class ServerListItem {
    data class Header(val sub: Subscription, val count: Int, val expanded: Boolean) : ServerListItem()
    data class Row(val server: ServerNode) : ServerListItem()
}

@Composable
fun ServersScreen(vm: MainViewModel) {
    // Remembered across keep-alive tab switches
    val listState = rememberLazyListState()
    var sortMenu by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    // Structure groups without expanded state — expand only rebuilds flat rows
    val groups = remember(
        vm.servers.size,
        vm.subscriptions.size,
        vm.serverSort,
        vm.showOnlyFavorites,
        vm.showBuiltinServers,
        vm.searchQuery,
        vm.servers.count { it.isFavorite }
    ) {
        try {
            loadError = null
            vm.serversBySubscription()
        } catch (e: Exception) {
            loadError = e.message ?: "Ошибка списка"
            emptyList()
        }
    }

    val flat = remember(groups, vm.expandedSubIds) {
        try {
            buildList {
                for ((sub, nodes) in groups) {
                    val exp = sub.id in vm.expandedSubIds
                    add(ServerListItem.Header(sub, nodes.size, exp))
                    if (exp) nodes.forEach { add(ServerListItem.Row(it)) }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    // Deduplicate keys for LazyColumn safety
    val keyedFlat = remember(flat) {
        val seen = HashSet<String>()
        flat.mapIndexed { index, item ->
            val base = when (item) {
                is ServerListItem.Header -> "h-${item.sub.id}"
                is ServerListItem.Row -> "s-${item.server.id}"
            }
            val key = if (seen.add(base)) base else "$base#$index"
            key to item
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = 8.dp)) {
        ServerDetailHost(vm)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Серверы", style = MaterialTheme.typography.titleLarge, color = GlassText, modifier = Modifier.weight(1f))
            IconButton(onClick = { vm.reorderSubsMode = !vm.reorderSubsMode }) {
                Icon(
                    Icons.Default.Reorder,
                    contentDescription = "Порядок",
                    tint = if (vm.reorderSubsMode) GlassPrimary else GlassTextMuted
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        AnimatedVisibility(
            visible = vm.reorderSubsMode,
            enter = expandVertically(tween(220)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(150))
        ) {
            Column {
                Text(
                    "Зажмите ☰ и перетащите подписку",
                    style = MaterialTheme.typography.labelMedium,
                    color = GlassTextMuted
                )
                Spacer(Modifier.height(8.dp))
                DragReorderSubsList(vm)
            }
        }

        if (vm.reorderSubsMode) return@Column

        OutlinedTextField(
            value = vm.searchQuery,
            onValueChange = { vm.updateSearch(it) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Поиск по региону / протоколу…", color = GlassTextMuted) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = GlassTextMuted) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = GlassPrimary,
                unfocusedBorderColor = GlassBorder,
                focusedTextColor = GlassText,
                unfocusedTextColor = GlassText
            )
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Сортировка", color = GlassTextMuted, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.width(8.dp))
            Box {
                OutlinedButton(onClick = { sortMenu = true }) {
                    Text(vm.serverSort.title, color = GlassText)
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    ServerSort.entries.forEach { sort ->
                        DropdownMenuItem(
                            text = { Text(sort.title) },
                            onClick = {
                                vm.serverSort = sort
                                sortMenu = false
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = vm.showOnlyFavorites,
                onClick = { vm.showOnlyFavorites = !vm.showOnlyFavorites },
                label = { Text("★") }
            )
        }

        // Subscription / ping progress (same workStatus as ViewModel)
        val status = vm.workStatus
        val progress = vm.workProgress
        AnimatedVisibility(visible = status.isNotBlank()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(GlassSurface.copy(alpha = 0.55f))
                    .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(status, color = GlassText, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f).let { if (it <= 0.02f) 0.08f else it } },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = GlassPrimary,
                    trackColor = GlassBorder
                )
            }
        }

        if (loadError != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                "Часть данных повреждена и пропущена: $loadError",
                color = GlassWarning,
                style = MaterialTheme.typography.labelMedium
            )
        }

        Spacer(Modifier.height(8.dp))

        if (keyedFlat.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Нет серверов", color = GlassTextMuted)
            }
            return@Column
        }

        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(0.dp),
            contentPadding = PaddingValues(bottom = 120.dp)
        ) {
            items(
                items = keyedFlat,
                key = { it.first },
                contentType = {
                    when (it.second) {
                        is ServerListItem.Header -> "header"
                        is ServerListItem.Row -> "row"
                    }
                }
            ) { (_, item) ->
                Box(Modifier.animateItem()) {
                when (item) {
                    is ServerListItem.Header -> SubHeader(
                        sub = item.sub,
                        count = item.count,
                        expanded = item.expanded,
                        isPinging = vm.pingingIds.isNotEmpty() &&
                            vm.servers.any { it.subscriptionId == item.sub.id && it.id in vm.pingingIds },
                        onToggle = { vm.toggleSubExpanded(item.sub.id) },
                        onRefresh = { vm.refreshSubscription(item.sub.id) },
                        onPing = { vm.pingSubscriptionServers(item.sub.id) }
                    )
                    is ServerListItem.Row -> RegionRow(
                        server = item.server,
                        selected = item.server.id == vm.selectedServer?.id,
                        showProtocol = vm.showServerProtocol,
                        showIp = vm.showServerIp,
                        isPinging = item.server.id in vm.pingingIds,
                        onSelect = {
                            vm.selectServer(item.server)
                        },
                        onLong = { vm.openServerDetail(item.server) },
                        onFav = { vm.toggleFavorite(item.server.id) }
                    )
                }
                }
            }
        }
    }
}

@Composable
private fun DragReorderSubsList(vm: MainViewModel) {
    val density = LocalDensity.current
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val itemHeightPx = with(density) { 64.dp.toPx() }
    val list = vm.subscriptions

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(list, key = { _, s -> s.id }) { index, sub ->
            val isDrag = draggingId == sub.id
            Row(
                Modifier
                    .fillMaxWidth()
                    .zIndex(if (isDrag) 1f else 0f)
                    .graphicsLayer {
                        translationY = if (isDrag) dragOffsetY else 0f
                        shadowElevation = if (isDrag) 12f else 0f
                    }
                    .clip(RoundedCornerShape(14.dp))
                    .background(GlassSurfaceHigh.copy(alpha = if (isDrag) 0.85f else 0.55f))
                    .border(1.dp, if (isDrag) GlassPrimary else GlassBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "☰",
                    color = GlassTextMuted,
                    fontSize = 20.sp,
                    modifier = Modifier.pointerInput(sub.id, index, list.size) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                draggingId = sub.id
                                dragOffsetY = 0f
                            },
                            onDragEnd = {
                                val from = list.indexOfFirst { it.id == draggingId }
                                if (from >= 0) {
                                    val delta = (dragOffsetY / itemHeightPx).roundToInt()
                                    val to = (from + delta).coerceIn(0, list.lastIndex)
                                    if (from != to) vm.moveSubscription(from, to)
                                }
                                draggingId = null
                                dragOffsetY = 0f
                            },
                            onDragCancel = {
                                draggingId = null
                                dragOffsetY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragOffsetY += dragAmount.y
                            }
                        )
                    }
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(sub.name, color = GlassText, fontWeight = FontWeight.Medium, maxLines = 1)
                    Text("${sub.serversCount} серверов", color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun SubHeader(
    sub: Subscription,
    count: Int,
    expanded: Boolean,
    isPinging: Boolean,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
    onPing: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(GlassSurfaceHigh.copy(alpha = 0.55f))
            .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(sub.name, color = GlassText, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$count серверов", color = GlassTextMuted, style = MaterialTheme.typography.labelSmall)
            val ann = try {
                com.vpegs.ms.core.SubMeta.decodeHeader(sub.announce)
            } catch (_: Exception) {
                ""
            }
            if (ann.isNotBlank() && !ann.startsWith("base64:", ignoreCase = true)) {
                Text(
                    ann.trim().trimEnd('.').trimEnd('…').trimEnd('.'),
                    color = GlassAccent.copy(0.9f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Clip
                )
            }
        }
        if (isPinging) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = GlassPrimary)
            Spacer(Modifier.width(6.dp))
        }
        IconButton(onClick = onPing, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Speed, null, tint = GlassPrimary, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Update, null, tint = GlassPrimary, modifier = Modifier.size(18.dp))
        }
        Icon(
            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            null,
            tint = GlassTextMuted
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun RegionRow(
    server: ServerNode,
    selected: Boolean,
    showProtocol: Boolean,
    showIp: Boolean,
    isPinging: Boolean,
    onSelect: () -> Unit,
    onLong: () -> Unit = {},
    onFav: () -> Unit
) {
    val view = androidx.compose.ui.platform.LocalView.current
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.01f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "selScale"
    )
    val dead = server.latencyMs != null && (server.latencyMs ?: 0) < 0
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .scale(scale)
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    selected -> GlassPrimary.copy(alpha = 0.14f)
                    dead -> GlassSurfaceHigh.copy(alpha = 0.35f)
                    else -> GlassSurfaceHigh.copy(alpha = 0.45f)
                }
            )
            .border(
                1.dp,
                if (selected) GlassPrimary.copy(alpha = 0.55f) else GlassBorder,
                RoundedCornerShape(14.dp)
            )
            .combinedClickable(
                onClick = {
                    Haptics.perform(view, Haptics.Kind.MEDIUM)
                    onSelect()
                },
                onLongClick = {
                    Haptics.perform(view, Haptics.Kind.LIGHT)
                    onLong()
                }
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .alpha(if (dead) 0.7f else 1f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(server.flag.ifBlank { "🌐" }, fontSize = 20.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    server.name.ifBlank { server.address.ifBlank { "Server" } },
                    style = MaterialTheme.typography.bodyLarge,
                    color = when {
                        dead -> GlassTextMuted
                        selected -> GlassPrimary
                        else -> GlassText
                    },
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                AnimatedVisibility(visible = selected, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                    Text("  ✓", color = GlassPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
            if (showIp) {
                val ip = server.exitIp.ifBlank { server.address }
                if (ip.isNotBlank()) {
                    Text(ip, style = MaterialTheme.typography.labelSmall, color = GlassTextMuted, maxLines = 1)
                }
            }
            if (showProtocol) {
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProtocolBadge(server.protocol)
                    val mult = try {
                        com.vpegs.ms.core.SubMeta.trafficMultiplier(server.name)
                    } catch (_: Exception) {
                        null
                    }
                    if (mult != null) TrafficBadge(mult)
                }
            }
        }
        AnimatedContent(
            targetState = when {
                isPinging -> "ping"
                dead -> "dead"
                server.latencyMs != null -> "ms:${server.latencyMs}"
                else -> "none"
            },
            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
            label = "lat"
        ) { st ->
            when {
                st == "ping" -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = GlassPrimary)
                st == "dead" -> Text("не отвечает", style = MaterialTheme.typography.labelSmall, color = GlassDanger)
                st.startsWith("ms:") -> {
                    val ms = st.removePrefix("ms:").toIntOrNull() ?: 0
                    val c = when {
                        ms < 80 -> GlassAccent
                        ms < 200 -> GlassWarning
                        else -> GlassDanger
                    }
                    Text("$ms ms", style = MaterialTheme.typography.labelMedium, color = c, fontWeight = FontWeight.Medium)
                }
                else -> Spacer(Modifier.width(8.dp))
            }
        }
        Spacer(Modifier.width(6.dp))
        IconButton(onClick = onFav, modifier = Modifier.size(32.dp)) {
            Icon(
                if (server.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                null,
                tint = if (server.isFavorite) GlassWarning else GlassTextMuted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun ServerDetailHost(vm: MainViewModel) {
    val target = vm.serverDetailTarget ?: return
    val cfg = try {
        // configs not exposed; use rawConfig
        target.rawConfig
    } catch (_: Exception) { null }
    ServerDetailSheet(
        server = target,
        configJson = cfg,
        onDismiss = { vm.closeServerDetail() },
        onRename = { vm.renameServer(target.id, it) },
        onSelect = { vm.selectServer(target) }
    )
}
