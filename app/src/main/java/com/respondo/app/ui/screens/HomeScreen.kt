package com.respondo.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.respondo.app.core.Timing
import com.respondo.app.core.formatCountdown
import com.respondo.app.core.humanDuration
import com.respondo.app.core.remainingMs
import com.respondo.app.data.*
import com.respondo.app.ui.MainViewModel
import com.respondo.app.ui.rememberIsForeground
import com.respondo.app.ui.PermInfo
import com.respondo.app.ui.SystemSettings
import com.respondo.app.ui.components.*
import com.respondo.app.ui.theme.LocalRC
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(vm: MainViewModel, perms: PermInfo, openSettings: () -> Unit) {
    val rc = LocalRC.current
    val ctx = LocalContext.current
    val s by vm.session.collectAsStateWithLifecycle()
    val st by vm.settings.collectAsStateWithLifecycle()

    var now by remember { mutableLongStateOf(Timing.wall()) }
    val foreground = rememberIsForeground()
    // Ticks once per second, aligned to the second, and only while the app is visible.
    LaunchedEffect(foreground) { if (foreground) while (true) { now = Timing.wall(); delay(1000 - (now % 1000) + 15) } }
    val remaining = remember(now, s) { s.remainingMs() }

    var confirmStop by remember { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.start() }

    val phaseColor = when (s.phase) {
        Phase.IDLE -> rc.dim; Phase.MONITORING -> rc.accent; Phase.GRACE -> rc.warn
        Phase.ALARM -> rc.danger; Phase.PAUSED -> rc.accent2
    }
    val statusLabel = when (s.phase) {
        Phase.IDLE -> "IDLE"; Phase.MONITORING -> "MONITORING"; Phase.GRACE -> "CHECK-IN REQUIRED · GRACE PERIOD"
        Phase.ALARM -> "ALARM ACTIVE"; Phase.PAUSED -> "PAUSED"
    }
    val caption = when (s.phase) {
        Phase.IDLE -> "READY · ${humanDuration(st.intervalMin * 60_000L)} INTERVAL"
        Phase.MONITORING -> "NEXT CHECK-IN IN"; Phase.GRACE -> "ALARM STARTS IN"
        Phase.ALARM -> "ALARM AUTO-STOPS IN"; Phase.PAUSED -> "PAUSED WITH"
    }
    val total = when (s.phase) {
        Phase.MONITORING, Phase.PAUSED -> s.intervalMs; Phase.GRACE -> s.graceMs; Phase.ALARM -> s.alarmMs; Phase.IDLE -> 1L
    }.coerceAtLeast(1L)
    val progress = if (s.phase == Phase.IDLE) 1f else remaining.toFloat() / total
    val shownMs = if (s.phase == Phase.IDLE) st.intervalMin * 60_000L else remaining

    fun startWithPermission() {
        if (Build.VERSION.SDK_INT >= 33 && !perms.notifications) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.start()
    }

    ScreenColumn("") {
        // header
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RespondoLogo()
                Column {
                    Text("RESPONDO", color = rc.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                    Text("Your response matters.", color = rc.dim, fontSize = 11.sp)
                }
            }
        }
        StatusPill(statusLabel, phaseColor, pulse = s.phase == Phase.GRACE || s.phase == Phase.ALARM || s.phase == Phase.MONITORING)

        // clock
        GlassCard {
            val pattern = if (st.clock == ClockFormat.H24) "HH:mm:ss" else "hh:mm:ss a"
            val time = SimpleDateFormat(pattern, Locale.getDefault()).format(Date(now))
            val date = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date(now))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                GlowText(time, rc.accent, 38.sp, FontWeight.Light, spacing = 2.sp)
                Text(date.uppercase(), color = rc.dim, fontSize = 12.sp, letterSpacing = 2.sp)
            }
        }

        // countdown
        GlassCard(borderTint = phaseColor) {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val side = minOf(maxWidth, 330.dp)
                CountdownRing(progress, phaseColor, pulse = s.phase == Phase.GRACE || s.phase == Phase.ALARM, modifier = Modifier.size(side)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 36.dp)) {
                        Text(caption, color = rc.dim, fontSize = 11.sp, letterSpacing = 2.sp, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        GlowText(formatCountdown(shownMs), if (s.phase == Phase.IDLE) rc.text.copy(alpha = 0.7f) else phaseColor, (side.value * 0.2f).sp, FontWeight.ExtraLight)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                InfoCell("NEXT CHECK-IN", if (s.phase == Phase.MONITORING) SimpleDateFormat(if (st.clock == ClockFormat.H24) "HH:mm" else "hh:mm a", Locale.getDefault()).format(Date(now + remaining)) else "—")
                InfoCell("MODE", s.mode.label.takeIf { s.phase != Phase.IDLE } ?: st.mode.label)
                InfoCell("CHECK-INS", if (s.phase == Phase.IDLE) "—" else "${s.checkInsOk} ok · ${s.missed} missed")
            }
            if (s.phase != Phase.IDLE) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Session since ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(s.startedAtWall))} · every ${humanDuration(s.intervalMs)} · grace ${humanDuration(s.graceMs)}",
                    color = rc.dim, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }

        // primary action
        when (s.phase) {
            Phase.GRACE -> NeonButton("I'M OKAY", { vm.acknowledge() }, Modifier.fillMaxWidth(), color = rc.ok, height = 84.dp, fontSize = 26.sp)
            Phase.ALARM -> NeonButton("DISMISS ALARM", { vm.dismissAlarm() }, Modifier.fillMaxWidth(), color = rc.danger, height = 84.dp, fontSize = 22.sp)
            else -> {}
        }

        // session setup
        if (s.phase == Phase.IDLE) {
            GlassCard {
                CardTitle("Session setup", "Check-in interval for the selected mode. Grace period: ${humanDuration(st.graceSec * 1000L)}.")
                Spacer(Modifier.height(10.dp))
                ChipRow {
                    Mode.values().forEach { m -> Chip("${m.label} mode", st.mode == m, { vm.setMode(m) }) }
                }
                Spacer(Modifier.height(10.dp))
                IntervalPicker(st.intervalMin) { v -> vm.edit { if (it.mode == Mode.SLEEP) it.copy(sleepIntervalMin = v) else it.copy(generalIntervalMin = v) } }
            }
        }

        // controls
        GlassCard {
            SectionLabel("Control panel")
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val idle = s.phase == Phase.IDLE
                NeonButton("START", { startWithPermission() }, Modifier.weight(1f), color = rc.ok, enabled = idle, height = 48.dp, fontSize = 12.sp)
                if (s.phase == Phase.PAUSED)
                    NeonButton("RESUME", { vm.resume() }, Modifier.weight(1f), color = rc.accent, height = 48.dp, fontSize = 12.sp)
                else
                    NeonButton("PAUSE", { vm.pause() }, Modifier.weight(1f), color = rc.accent, enabled = s.phase == Phase.MONITORING, filled = false, height = 48.dp, fontSize = 12.sp)
                NeonButton("RESET", { vm.reset() }, Modifier.weight(1f), color = rc.warn, enabled = s.phase == Phase.MONITORING || s.phase == Phase.PAUSED, filled = false, height = 48.dp, fontSize = 12.sp)
                NeonButton("STOP", { confirmStop = true }, Modifier.weight(1f), color = rc.danger, enabled = !idle, filled = false, height = 48.dp, fontSize = 12.sp)
            }
        }

        // reliability warnings
        val issues = buildList {
            if (!perms.notifications) add(Triple("Notifications are blocked", "Check-in prompts and the status notification will not appear.") { SystemSettings.notifications(ctx) })
            if (!perms.exactAlarms) add(Triple("Exact alarms not allowed", "Deadlines may fire late. Allow “Alarms & reminders” for RESPONDO.") { SystemSettings.exactAlarm(ctx) })
            if (!perms.fullScreen) add(Triple("Full-screen alerts not allowed", "The screen will not wake automatically for a check-in.") { SystemSettings.fullScreen(ctx) })
        }
        issues.forEach { (title, body, fix) ->
            GlassCard(borderTint = rc.warn) {
                CardTitle(title, body)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton("FIX", fix, color = rc.warn, height = 40.dp, fontSize = 12.sp)
                    NeonButton("SETTINGS", openSettings, color = rc.dim, filled = false, height = 40.dp, fontSize = 12.sp)
                }
            }
        }
    }

    if (confirmStop) ConfirmDialog(
        "Stop monitoring?", "The session will end and any pending check-in or alarm will be cancelled. Nobody will be alerted while monitoring is stopped.", "STOP SESSION",
        { confirmStop = false }) { confirmStop = false; vm.stop() }
}

@Composable
private fun InfoCell(label: String, value: String) {
    val rc = LocalRC.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = rc.dim, fontSize = 10.sp, letterSpacing = 1.5.sp)
        Text(value, color = rc.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
