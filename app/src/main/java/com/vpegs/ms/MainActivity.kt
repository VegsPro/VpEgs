package com.vpegs.ms

import android.content.Intent

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.toArgb
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.*
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vpegs.ms.ui.screens.*
import com.vpegs.ms.ui.theme.*
import com.vpegs.ms.viewmodel.MainViewModel
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

/** Space reserved so list items can scroll above the floating tab. */
val BottomBarContentPad = 108.dp

class MainActivity : ComponentActivity() {
    private var appVm: MainViewModel? = null
    private val notifPermissionLauncher =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
            val vm = appVm ?: return@registerForActivityResult
            if (granted || android.os.Build.VERSION.SDK_INT < 33) {
                vm.pendingNotifServiceStart = false
                try { com.vpegs.ms.vpn.VpnControlService.start(applicationContext) } catch (_: Exception) {}
            } else {
                vm.pendingNotifServiceStart = false
                // denied — VPN still works, notif stays off until settings
                com.vpegs.ms.data.Prefs.saveNotifEnabled(applicationContext, false)
                vm.notifEnabled = false
            }
        }


    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val runBest = intent.getBooleanExtra("run_best", false)
        val autoConnect = intent.getBooleanExtra("auto_connect", false)
        if (runBest) appVm?.selectBestServer(this)
        else if (autoConnect) appVm?.prepareAndToggle(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Handle notification actions
        val runBest = intent?.getBooleanExtra("run_best", false) == true
        val autoConnect = intent?.getBooleanExtra("auto_connect", false) == true
        setContent {
            val vm: MainViewModel = viewModel()
            LaunchedEffect(Unit) {
                appVm = vm
                vm.load(applicationContext)
            }
            // Apply theme synchronously on every recomposition so colors update immediately
            // Theme without key() — keeps current screen (e.g. Settings) on change
            val themeId = vm.themeId
            val palette = paletteFor(themeId)
            applyPalette(palette)
            val view = LocalView.current
            SideEffect {
                val window = (view.context as android.app.Activity).window
                window.statusBarColor = palette.bg.toArgb()
                window.navigationBarColor = palette.bg.toArgb()
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = palette.isLight
            }

            MaterialTheme(
                colorScheme = if (palette.isLight) {
                    lightColorScheme(
                        background = palette.bg,
                        surface = palette.surface,
                        primary = palette.primary,
                        onBackground = palette.text,
                        onSurface = palette.text
                    )
                } else {
                    darkColorScheme(
                        background = palette.bg,
                        surface = palette.surface,
                        primary = palette.primary,
                        onBackground = palette.text,
                        onSurface = palette.text
                    )
                }
            ) {
                LaunchedEffect(runBest, autoConnect) {
                    if (runBest || autoConnect) {
                        kotlinx.coroutines.delay(500)
                        if (runBest) vm.selectBestServer(this@MainActivity)
                        else if (autoConnect) vm.prepareAndToggle(this@MainActivity)
                    }
                }
                LaunchedEffect(vm.connState) {
                    if (vm.connState == com.vpegs.ms.data.ConnState.CONNECTED) {
                        vm.onVpnConnectedUi()
                    } else if (vm.connState == com.vpegs.ms.data.ConnState.DISCONNECTED) {
                        com.vpegs.ms.vpn.VpnControlService.refresh(applicationContext)
                    }
                }
                if (vm.showNotifPrompt) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { vm.dismissNotifPrompt() },
                        title = { androidx.compose.material3.Text("Уведомление VpEgs") },
                        text = {
                            androidx.compose.material3.Text(
                                "Хотите видеть постоянное уведомление для управления VPN (Старт / Стоп / Лучший)?"
                            )
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = {
                                vm.acceptNotifPrompt()
                                if (android.os.Build.VERSION.SDK_INT >= 33) {
                                    notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    try { com.vpegs.ms.vpn.VpnControlService.start(applicationContext) } catch (_: Exception) {}
                                    vm.pendingNotifServiceStart = false
                                }
                            }) { androidx.compose.material3.Text("Включить") }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(onClick = { vm.dismissNotifPrompt() }) {
                                androidx.compose.material3.Text("Не сейчас")
                            }
                        }
                    )
                }
                VpEgsApp(vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        appVm?.onAppForeground()
    }
}

sealed class Screen(val route: String, val title: String, val icon: ImageVector) {
    data object Home : Screen("home", "Главная", Icons.Filled.Home)
    data object Servers : Screen("servers", "Серверы", Icons.Outlined.Dns)
    data object Subs : Screen("subs", "Подписки", Icons.Outlined.Subscriptions)
    data object Apps : Screen("apps", "Прилож.", Icons.Outlined.Apps)
    data object Settings : Screen("settings", "Настр.", Icons.Filled.Settings)
}

@Composable
fun VpEgsApp(vm: MainViewModel) {
    val items = listOf(Screen.Home, Screen.Servers, Screen.Subs, Screen.Apps, Screen.Settings)
    var route by rememberSaveable { mutableStateOf(Screen.Home.route) }
    val hazeState = remember { HazeState() }
    val glassOn = vm.glassEffect

    CompositionLocalProvider(
        LocalGlassEnabled provides glassOn,
        LocalHazeState provides hazeState
    ) {
        // Full-screen theme bg under status bar (no gray strip)
        Box(
            Modifier
                .fillMaxSize()
                .background(GlassBg)
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .then(if (glassOn) Modifier.hazeSource(state = hazeState) else Modifier)
            ) {
                // Single active tab composition — state is in ViewModel (scroll/search/expanded)
                // Crossfade avoids composing 5 heavy screens at once (was the lag source)
                androidx.compose.animation.Crossfade(
                    targetState = if (vm.openServerMod) "server_mod" else route,
                    animationSpec = tween(220),
                    label = "tabs",
                    modifier = Modifier.fillMaxSize()
                ) { r ->
                    key(r) {
                        when (r) {
                            "server_mod" -> ServerModScreen(vm) { vm.openServerMod = false }
                            Screen.Home.route -> HomeScreen(vm)
                            Screen.Servers.route -> ServersScreen(vm)
                            Screen.Subs.route -> SubscriptionsScreen(vm)
                            Screen.Apps.route -> AppsScreen(vm)
                            Screen.Settings.route -> {
                                if (vm.openAppIconPicker) {
                                    AppIconScreen(vm) { vm.openAppIconPicker = false }
                                } else {
                                    SettingsScreen(vm)
                                }
                            }
                            else -> HomeScreen(vm)
                        }
                    }
                }
            }

            if (!vm.openServerMod) {
                GlassBottomBar(
                    items = items,
                    currentRoute = route,
                    glassOn = glassOn,
                    hazeState = hazeState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    onSelect = { s -> route = s.route }
                )
            }

            AnimatedVisibility(
                visible = vm.showHwidPrompt,
                enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 3 },
                exit = fadeOut(tween(180)) + slideOutVertically(tween(240)) { it / 3 },
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f))
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) { vm.dismissHwidPrompt() }
                ) {
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 88.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (GlassIsLight) Color.White else GlassSurfaceHigh)
                            .border(1.dp, GlassBorder, RoundedCornerShape(20.dp))
                            .padding(16.dp)
                            .animateEnterExit(
                                enter = slideInVertically(tween(320)) { it } + fadeIn(tween(280)),
                                exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(160))
                            )
                    ) {
                        Text(
                            "Серверов 0, попробуйте включить HWID",
                            style = MaterialTheme.typography.titleMedium,
                            color = GlassText
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Панель вернула заглушку вместо списка серверов. Включите отправку HWID и подписка обновится автоматически.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = GlassTextMuted
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Отправка HWID", color = GlassText)
                                Text("Для привязки к устройству", color = GlassTextMuted, style = MaterialTheme.typography.labelMedium)
                            }
                            Switch(
                                checked = vm.sendHwid,
                                onCheckedChange = { on ->
                                    if (on) vm.enableHwidAndRefresh()
                                    else vm.updateSendHwid(false)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = GlassPrimary
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassBottomBar(
    items: List<Screen>,
    currentRoute: String?,
    glassOn: Boolean,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    onSelect: (Screen) -> Unit
) {
    val shape = RoundedCornerShape(32.dp)
    val barStyle = if (GlassIsLight) HazeStyle(
        backgroundColor = Color.White.copy(alpha = 0.55f),
        tints = listOf(
            HazeTint(Color.White.copy(alpha = 0.35f)),
            HazeTint(GlassPrimary.copy(alpha = 0.10f)),
            HazeTint(Color.Black.copy(alpha = 0.04f)),
        ),
        blurRadius = 48.dp,
    ) else HazeStyle(
        backgroundColor = Color(0xFF0B1220).copy(alpha = 0.55f),
        tints = listOf(
            HazeTint(Color.White.copy(alpha = 0.18f)),
            HazeTint(GlassPrimary.copy(alpha = 0.12f)),
            HazeTint(Color(0xFF020617).copy(alpha = 0.25f)),
        ),
        blurRadius = 48.dp,
    )

    val barMod = modifier
        .fillMaxWidth()
        .height(72.dp)
        .clip(shape)
        .then(
            if (glassOn) {
                val under = if (GlassIsLight) Color.White.copy(alpha = 0.78f) else Color(0xCC0B1220)
                val edge = if (GlassIsLight) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.22f)
                Modifier
                    .background(under, shape)
                    .hazeEffect(state = hazeState, style = barStyle)
                    .border(1.dp, edge, shape)
            } else {
                Modifier
                    .background(GlassSurface)
                    .border(1.dp, GlassBorder, shape)
            }
        )

    Row(
        barMod.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        items.forEach { s ->
            val selected = currentRoute == s.route
            val bg by animateColorAsState(
                if (selected) GlassPrimary.copy(alpha = 0.25f) else Color.Transparent,
                tween(220),
                label = "navBg"
            )
            val tint by animateColorAsState(
                if (selected) GlassPrimary else GlassTextMuted,
                tween(220),
                label = "navTint"
            )
            val interaction = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(vertical = 8.dp, horizontal = 2.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(bg)
                    .clickable(indication = null, interactionSource = interaction) { onSelect(s) },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(s.icon, s.title, tint = tint, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(
                        s.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = tint,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
