package com.vpegs.ms.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpegs.ms.BuildConfig
import com.vpegs.ms.labs.ConsoleLine
import com.vpegs.ms.labs.ServerModConsole
import com.vpegs.ms.viewmodel.MainViewModel
import kotlinx.coroutines.launch

private val Bg = Color(0xFF080B10)
private val TextMain = Color(0xFFD7DEE9)
private val Prompt = Color(0xFF55B9F2)
private val Ok = Color(0xFF55D68B)
private val Warn = Color(0xFFF4C66A)
private val Err = Color(0xFFFF626D)
private val Dim = Color(0xFF8793A5)

@Composable
fun ServerModScreen(vm: MainViewModel, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as? android.app.Activity
    val scope = rememberCoroutineScope()
    val kb = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var input by remember { mutableStateOf("") }
    val lines = remember { mutableStateListOf<ConsoleLine>() }
    val listState = rememberLazyListState()
    val cmdHistory = remember { mutableStateListOf<String>() }
    var histIdx by remember { mutableIntStateOf(-1) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(Unit) {
        lines += ConsoleLine("VpEgs Terminal [${BuildConfig.VERSION_NAME}]", ConsoleLine.Kind.Sys)
        lines += ConsoleLine("MstrLabs ServerMod", ConsoleLine.Kind.Sys)
        lines += ConsoleLine("System initialized.", ConsoleLine.Kind.Normal)
        lines += ConsoleLine("", ConsoleLine.Kind.Normal)
        lines += ConsoleLine("Type .help to list available commands.", ConsoleLine.Kind.Dim)
        lines += ConsoleLine("", ConsoleLine.Kind.Normal)
        val s = vm.selectedServer
        if (vm.connState.name.contains("CONNECT") && s != null) {
            lines += ConsoleLine("VPN: ${vm.connState}", ConsoleLine.Kind.Ok)
            lines += ConsoleLine("Server: ${s.flag} ${s.name}", ConsoleLine.Kind.Normal)
            lines += ConsoleLine("Ping: ${s.latencyMs ?: "—"} ms", ConsoleLine.Kind.Normal)
            lines += ConsoleLine("", ConsoleLine.Kind.Normal)
        }
        try { focus.requestFocus() } catch (_: Exception) {}
    }

    LaunchedEffect(vm.consoleVpnAction) {
        if (vm.consoleVpnAction != null) vm.consumeConsoleVpnAction(activity)
    }

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }

    fun colorOf(k: ConsoleLine.Kind) = when (k) {
        ConsoleLine.Kind.Cmd -> Ok
        ConsoleLine.Kind.Ok -> Ok
        ConsoleLine.Kind.Warn -> Warn
        ConsoleLine.Kind.Err -> Err
        ConsoleLine.Kind.Sys -> Prompt
        ConsoleLine.Kind.Dim -> Dim
        ConsoleLine.Kind.Normal -> TextMain
    }

    fun updateSuggestions(text: String) {
        val t = text.trim().lowercase()
        if (t.isEmpty() || !t.startsWith(".")) {
            suggestions = emptyList()
            return
        }
        val all = listOf(
            ".help", ".version", ".clear", ".exit", ".status", ".info", ".history", ".date", ".uptime",
            ".vpn status", ".vpn start", ".vpn stop", ".vpn restart", ".vpn current", ".vpn test", ".vpn test full",
            ".servers list", ".servers current", ".servers best", ".servers scan", ".servers select",
            ".autoswitch on", ".autoswitch off", ".autoswitch status", ".autoswitch scan",
            ".subscription list", ".subscription update", ".system", ".system memory", ".system battery",
            ".stats", ".diagnostic", ".logs", ".battery guide"
        )
        suggestions = all.filter { it.startsWith(t) }.take(6)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .windowInsetsPadding(WindowInsets.systemBars)
            .imePadding()
    ) {
        // Output fills remaining space above IME
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { focus.requestFocus(); kb?.show() })
                }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
            contentPadding = PaddingValues(bottom = 4.dp)
        ) {
            itemsIndexed(lines) { _, line ->
                if (line.text.isEmpty()) {
                    Spacer(Modifier.height(6.dp))
                } else {
                    Text(
                        text = line.text,
                        color = colorOf(line.kind),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 17.sp
                    )
                }
            }
        }

        if (suggestions.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0E1520))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                suggestions.forEach { s ->
                    Text(
                        s,
                        color = Dim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .pointerInput(s) {
                                detectTapGestures(onTap = {
                                    input = s
                                    updateSuggestions(s)
                                })
                            }
                    )
                }
            }
        }

        // Input line — always above keyboard via imePadding on parent
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color(0xFF0A0E14))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "vpegs@server:~$ ",
                color = Prompt,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp
            )
            BasicTextField(
                value = input,
                onValueChange = {
                    input = it
                    updateSuggestions(it)
                },
                textStyle = TextStyle(
                    color = Ok,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp
                ),
                cursorBrush = SolidColor(Ok),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    val cmd = input.trim()
                    if (cmd.isEmpty()) return@KeyboardActions
                    lines += ConsoleLine("vpegs@server:~$ $cmd", ConsoleLine.Kind.Cmd)
                    cmdHistory.add(0, cmd)
                    if (cmdHistory.size > 80) cmdHistory.removeAt(cmdHistory.lastIndex)
                    histIdx = -1
                    input = ""
                    suggestions = emptyList()
                    scope.launch {
                        val out = ServerModConsole.execute(cmd, vm, ctx)
                        for (o in out) {
                            when (o.text) {
                                "__CLEAR__" -> lines.clear()
                                "__EXIT__" -> onExit()
                                else -> lines += o
                            }
                        }
                        while (lines.size > 800) lines.removeAt(0)
                    }
                }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focus)
            )
        }
    }
}
