package com.vpegs.ms.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vpegs.ms.core.Haptics
import com.vpegs.ms.data.Protocol
import com.vpegs.ms.data.ServerNode
import com.vpegs.ms.ui.theme.*
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerDetailSheet(
    server: ServerNode,
    configJson: String?,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onSelect: () -> Unit
) {
    val ctx = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showSecrets by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(server.name) }
    val fields = remember(configJson, server) { extractFields(server, configJson) }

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
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(server.flag.ifBlank { "🌐" }, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(server.name, style = MaterialTheme.typography.titleLarge, color = GlassText, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${server.protocol.display} · ${server.address}:${server.port}",
                        style = MaterialTheme.typography.labelMedium,
                        color = GlassTextMuted
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = rename,
                onValueChange = { rename = it },
                label = { Text("Отображаемое имя") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = GlassPrimary,
                    unfocusedBorderColor = GlassBorder,
                    focusedTextColor = GlassText,
                    unfocusedTextColor = GlassText
                )
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        Haptics.perform(ctx, Haptics.Kind.SUCCESS)
                        onRename(rename)
                        Toast.makeText(ctx, "Имя сохранено", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GlassPrimary)
                ) { Text("Сохранить имя") }
                OutlinedButton(onClick = {
                    Haptics.perform(ctx, Haptics.Kind.MEDIUM)
                    onSelect()
                    onDismiss()
                }) { Text("Выбрать") }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Параметры", style = MaterialTheme.typography.titleMedium, color = GlassText, modifier = Modifier.weight(1f))
                TextButton(onClick = { showSecrets = !showSecrets }) {
                    Text(if (showSecrets) "Скрыть секреты" else "Показать секреты", color = GlassAccent)
                }
            }
            fields.forEach { (k, v) ->
                val secret = k.contains("uuid", true) || k.contains("password", true) ||
                    k.contains("pass", true) || k.contains("key", true) || k.contains("pbk", true)
                val display = if (secret && !showSecrets && v.isNotBlank()) "••••••••" else v.ifBlank { "—" }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(GlassSurface)
                        .border(1.dp, GlassBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(k, style = MaterialTheme.typography.labelSmall, color = GlassTextMuted)
                        Text(display, style = MaterialTheme.typography.bodyMedium, color = GlassText)
                    }
                    TextButton(onClick = {
                        val cm = ctx.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText(k, v))
                        Haptics.perform(ctx, Haptics.Kind.LIGHT)
                        Toast.makeText(ctx, "Скопировано", Toast.LENGTH_SHORT).show()
                    }) { Text("Копир.", color = GlassPrimary) }
                }
            }
        }
    }
}

private fun extractFields(server: ServerNode, configJson: String?): List<Pair<String, String>> {
    val out = mutableListOf(
        "Host" to server.address,
        "Port" to server.port.toString(),
        "Protocol" to server.protocol.display,
        "Subscription" to server.subscriptionId,
        "ID" to server.id
    )
    if (server.latencyMs != null) out += "Ping" to if (server.latencyMs!! < 0) "н/д" else "${server.latencyMs} ms"
    val raw = configJson?.ifBlank { server.rawConfig } ?: server.rawConfig
    if (raw.isBlank()) return out
    try {
        if (raw.trimStart().startsWith("{")) {
            val o = JSONObject(raw)
            // Xray outbound style
            val outs = o.optJSONArray("outbounds")
            val first = outs?.optJSONObject(0)
            val settings = first?.optJSONObject("settings") ?: o.optJSONObject("settings")
            val vnext = settings?.optJSONArray("vnext")?.optJSONObject(0)
            val users = vnext?.optJSONArray("users")?.optJSONObject(0)
            val stream = first?.optJSONObject("streamSettings") ?: o.optJSONObject("streamSettings")
            val reality = stream?.optJSONObject("realitySettings")
            val tls = stream?.optJSONObject("tlsSettings")
            fun add(k: String, v: String?) { if (!v.isNullOrBlank()) out += k to v }
            add("UUID", users?.optString("id") ?: settings?.optString("id"))
            add("Flow", users?.optString("flow"))
            add("Encryption", users?.optString("encryption"))
            add("Network", stream?.optString("network"))
            add("Security", stream?.optString("security"))
            add("SNI", reality?.optString("serverName") ?: tls?.optString("serverName"))
            add("Fingerprint", reality?.optString("fingerprint") ?: tls?.optString("fingerprint"))
            add("Public Key", reality?.optString("publicKey"))
            add("Short ID", reality?.optJSONArray("shortIds")?.optString(0) ?: reality?.optString("shortId"))
            add("SpiderX", reality?.optString("spiderX"))
            add("Method", settings?.optString("method"))
            add("Password", settings?.optString("password") ?: users?.optString("password"))
        } else if (raw.startsWith("vless://") || raw.startsWith("vmess://") ||
            raw.startsWith("trojan://") || raw.startsWith("ss://")
        ) {
            out += "Link" to raw.take(80) + if (raw.length > 80) "…" else ""
        }
    } catch (_: Exception) {}
    return out.distinctBy { it.first }
}
