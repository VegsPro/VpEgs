package com.vpegs.ms.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.vpegs.ms.core.AppIconManager
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel
import com.vpegs.ms.vpn.VpnControlService

@Composable
fun AppIconScreen(vm: MainViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var selected by remember { mutableStateOf(AppIconManager.currentId(ctx)) }
    var applying by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val current = AppIconManager.styleById(selected)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 120.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Outlined.ArrowBack, "Назад", tint = GlassText)
            }
            Column(Modifier.weight(1f)) {
                Text("Иконка приложения", style = MaterialTheme.typography.titleLarge, color = GlassText)
                Text("Выберите внешний вид VpEgs", style = MaterialTheme.typography.labelMedium, color = GlassTextMuted)
            }
        }
        Spacer(Modifier.height(16.dp))

        // Large preview
        Box(
            Modifier
                .fillMaxWidth()
                .height(140.dp),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(current.previewRes),
                contentDescription = current.title,
                modifier = Modifier
                    .size(108.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .border(2.dp, GlassPrimary.copy(0.5f), RoundedCornerShape(24.dp)),
                contentScale = ContentScale.Crop
            )
        }
        Text(
            current.title,
            style = MaterialTheme.typography.titleMedium,
            color = GlassPrimary,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        Spacer(Modifier.height(16.dp))

        // 3x3 grid
        val styles = AppIconManager.STYLES
        for (row in styles.chunked(3)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                row.forEach { style ->
                    val isSelected = style.id == selected
                    val scale by animateFloatAsState(
                        if (isSelected) 1.05f else 1f,
                        animationSpec = tween(180),
                        label = "iconScale"
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .scale(scale)
                            .clip(RoundedCornerShape(16.dp))
                            .background(GlassSurfaceHigh.copy(0.4f))
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) GlassPrimary else GlassBorder,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable { selected = style.id; message = null }
                            .padding(10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(style.previewRes),
                            contentDescription = style.title,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Crop
                        )
                        if (isSelected) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(GlassPrimary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Outlined.Check, null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
                // pad incomplete row
                repeat(3 - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (selected == AppIconManager.currentId(ctx)) {
            Text(
                "Используется",
                color = GlassAccent,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(8.dp))
        }

        Button(
            onClick = {
                applying = true
                message = null
                val ok = AppIconManager.applyIcon(ctx, selected)
                applying = false
                message = if (ok) {
                    try {
                        VpnControlService.refreshNotificationIcon(ctx)
                    } catch (_: Exception) {}
                    vm.appIconId = selected
                    "Иконка применена. На части лаунчеров смена может появиться через несколько секунд."
                } else {
                    "Не удалось сменить иконку"
                }
            },
            enabled = !applying,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = GlassPrimary),
            shape = RoundedCornerShape(12.dp)
        ) {
            if (applying) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                Spacer(Modifier.width(8.dp))
            }
            Text("Применить")
        }
        message?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = GlassTextMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
