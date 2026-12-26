package com.vpegs.ms.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpegs.ms.labs.ConsoleLine
import com.vpegs.ms.labs.ServerModConsole
import com.vpegs.ms.viewmodel.MainViewModel
import kotlinx.coroutines.launch

private val TermBg = Color(0xFF0A0A0A)
private val TermGreen = Color(0xFF4ADE80)
private val TermCyan = Color(0xFF38BDF8)
private val TermWhite = Color(0xFFE5E5E5)
private val TermYellow = Color(0xFFFBBF24)
private val TermRed = Color(0xFFF87171)

@Composable
fun ServerModScreen(vm: MainViewModel, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as? android.app.Activity
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    val lines = remember { mutableStateListOf<ConsoleLine>() }
    val listState = rememberLazyListState()
    val history = remember { mutableStateListOf<String>() }
    var histIdx by remember { mutableIntStateOf(-1) }

    LaunchedEffect(Unit) {
        lines += ConsoleLine("VpEgs console", ConsoleLine.Kind.Sys)
        lines += ConsoleLine(".help - list of commands", ConsoleLine.Kind.Normal)
        lines += ConsoleLine(".exit - enter normal mode", ConsoleLine.Kind.Normal)
    }

    // Handle VPN actions requested from console
    LaunchedEffect(vm.consoleVpnAction) {
        if (vm.consoleVpnAction != null) {
            vm.consumeConsoleVpnAction(activity)
        }
    }

    fun colorOf(k: ConsoleLine.Kind) = when (k) {
        ConsoleLine.Kind.Cmd -> TermGreen
        ConsoleLine.Kind.Ok -> TermGreen
        ConsoleLine.Kind.Warn -> TermYellow
        ConsoleLine.Kind.Err -> TermRed
        ConsoleLine.Kind.Sys -> TermCyan
        ConsoleLine.Kind.Normal -> TermWhite
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(TermBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(10.dp)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(lines.size) { i ->
                val line = lines[i]
                Text(
                    line.text,
                    color = colorOf(line.kind),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("vpegs#console $ ", color = TermCyan, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            BasicTextField(
                value = input,
                onValueChange = { input = it },
                textStyle = TextStyle(color = TermGreen, fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                cursorBrush = SolidColor(TermGreen),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    val cmd = input.trim()
                    if (cmd.isEmpty()) return@KeyboardActions
                    lines += ConsoleLine("vpegs#console $ $cmd", ConsoleLine.Kind.Cmd)
                    history.add(0, cmd)
                    histIdx = -1
                    input = ""
                    scope.launch {
                        val out = ServerModConsole.execute(cmd, vm, ctx)
                        for (o in out) {
                            when (o.text) {
                                "__CLEAR__" -> lines.clear()
                                "__EXIT__" -> onExit()
                                else -> lines += o
                            }
                        }
                        listState.animateScrollToItem((lines.size - 1).coerceAtLeast(0))
                    }
                }),
                modifier = Modifier.weight(1f)
            )
        }
    }
}
