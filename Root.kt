package com.respondo.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.respondo.app.ui.components.AuroraBackground
import com.respondo.app.ui.screens.*
import com.respondo.app.ui.theme.LocalRC
import com.respondo.app.ui.theme.LocalUiPower
import com.respondo.app.ui.theme.UiPower
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home), HISTORY("History", Icons.Filled.History),
    SOUNDS("Sounds", Icons.Filled.MusicNote), SETTINGS("Settings", Icons.Filled.Settings),
}

@Composable
fun RespondoRoot(vm: MainViewModel) {
    val rc = LocalRC.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val perms = rememberPerms()
    val st by vm.settings.collectAsStateWithLifecycle()
    val foreground = rememberIsForeground()
    CompositionLocalProvider(LocalUiPower provides UiPower(foreground && st.batteryMode.animateUi)) {
    AuroraBackground {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                NavigationBar(
                    containerColor = rc.bg.copy(alpha = 0.82f),
                    modifier = Modifier.border(1.dp, Brush.horizontalGradient(listOf(Color.Transparent, rc.accent.copy(alpha = 0.35f), Color.Transparent)), androidx.compose.ui.graphics.RectangleShape),
                ) {
                    Tab.values().forEachIndexed { i, t ->
                        NavigationBarItem(
                            selected = tab == i, onClick = { tab = i },
                            icon = { Icon(t.icon, contentDescription = t.label) },
                            label = { Text(t.label, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = rc.bg, selectedTextColor = rc.accent,
                                indicatorColor = rc.accent, unselectedIconColor = rc.dim, unselectedTextColor = rc.dim,
                            ),
                        )
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (Tab.values()[tab]) {
                    Tab.HOME -> HomeScreen(vm, perms) { tab = Tab.SETTINGS.ordinal }
                    Tab.HISTORY -> HistoryScreen(vm)
                    Tab.SOUNDS -> SoundsScreen(vm)
                    Tab.SETTINGS -> SettingsScreen(vm, perms)
                }
            }
        }
    }
    }
}
