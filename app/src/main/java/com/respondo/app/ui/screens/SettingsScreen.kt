package com.respondo.app.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import android.content.Intent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontFamily
import com.respondo.app.core.DiagLog
import com.respondo.app.core.Scheduler
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.respondo.app.core.humanDuration
import com.respondo.app.data.*
import com.respondo.app.ui.MainViewModel
import com.respondo.app.ui.PermInfo
import com.respondo.app.ui.rememberBattery
import com.respondo.app.ui.SystemSettings
import com.respondo.app.ui.components.*
import com.respondo.app.ui.theme.LocalRC
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(vm: MainViewModel, perms: PermInfo) {
    val rc = LocalRC.current
    val ctx = LocalContext.current
    val st by vm.settings.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val bat = rememberBattery()
    val events by vm.events.collectAsStateWithLifecycle()
    val delayedCount = events.count { it.type == EventType.DELAYED_EVENT.name }
    var consentDialog by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    ScreenColumn("Settings") {
        if (session.phase != Phase.IDLE) {
            GlassCard(borderTint = rc.warn) {
                Text("A session is running. Interval, grace and alarm-duration changes apply to the next session.", color = rc.warn, fontSize = 13.sp)
            }
        }

        GlassCard {
            CardTitle("General mode", "Everyday check-ins.")
            Spacer(Modifier.height(8.dp)); SectionLabel("Interval")
            Spacer(Modifier.height(6.dp)); IntervalPicker(st.generalIntervalMin) { v -> vm.edit { it.copy(generalIntervalMin = v) } }
            Spacer(Modifier.height(12.dp)); SectionLabel("Grace period")
            Spacer(Modifier.height(6.dp)); GracePicker(st.generalGraceSec) { v -> vm.edit { it.copy(generalGraceSec = v) } }
        }
        GlassCard {
            CardTitle("Sleep mode", "Separate configuration for overnight monitoring.")
            Spacer(Modifier.height(8.dp)); SectionLabel("Interval")
            Spacer(Modifier.height(6.dp)); IntervalPicker(st.sleepIntervalMin) { v -> vm.edit { it.copy(sleepIntervalMin = v) } }
            Spacer(Modifier.height(12.dp)); SectionLabel("Grace period")
            Spacer(Modifier.height(6.dp)); GracePicker(st.sleepGraceSec) { v -> vm.edit { it.copy(sleepGraceSec = v) } }
        }

        GlassCard {
            CardTitle("Alarm", "How long it sounds before stopping by itself (monitoring then continues).")
            Spacer(Modifier.height(8.dp))
            PresetPicker(AlarmPresets, st.alarmDurationSec, "seconds", 10..1800) { v -> vm.edit { it.copy(alarmDurationSec = v) } }
            Spacer(Modifier.height(14.dp))
            SliderRow("Alarm volume", st.alarmVolume, { v -> vm.edit { it.copy(alarmVolume = v) } }, "${(st.alarmVolume * 100).roundToInt()}%")
            SwitchRow("Vibration", null, st.vibration) { v -> vm.edit { it.copy(vibration = v) } }
            Spacer(Modifier.height(10.dp))
            SectionLabel("Audio output")
            Spacer(Modifier.height(6.dp))
            ChipRow { AudioOutputPref.values().forEach { p -> Chip(p.label, st.outputPref == p, { vm.edit { it.copy(outputPref = p) } }) } }
            Spacer(Modifier.height(8.dp))
            val soundName = if (st.soundId.startsWith("system:")) "Device sound" else st.soundId.removePrefix("builtin:").replaceFirstChar { it.uppercase() }
            Text("Sound: $soundName — change it in the Sounds tab.", color = rc.dim, fontSize = 12.sp)
        }

        GlassCard {
            CardTitle("Appearance")
            Spacer(Modifier.height(10.dp)); SectionLabel("Theme")
            Spacer(Modifier.height(6.dp))
            ChipRow { AppTheme.values().forEach { t -> Chip(t.label, st.theme == t, { vm.edit { it.copy(theme = t) } }) } }
            Spacer(Modifier.height(12.dp)); SectionLabel("Clock format")
            Spacer(Modifier.height(6.dp))
            ChipRow {
                Chip("24-hour", st.clock == ClockFormat.H24, { vm.edit { it.copy(clock = ClockFormat.H24) } })
                Chip("12-hour", st.clock == ClockFormat.H12, { vm.edit { it.copy(clock = ClockFormat.H12) } })
            }
        }

        GlassCard {
            CardTitle("Notifications")
            Spacer(Modifier.height(8.dp))
            PermRow("Notifications", perms.notifications, "Allowed", "Blocked") { SystemSettings.notifications(ctx) }
            Spacer(Modifier.height(8.dp))
            SwitchRow("Sound on check-in request", "Off = the request arrives silently (the alarm itself is unaffected).", st.checkInSound) { v -> vm.edit { it.copy(checkInSound = v) } }
            Spacer(Modifier.height(8.dp))
            PermRow("Full-screen alerts", perms.fullScreen, "Allowed", "Not allowed") { SystemSettings.fullScreen(ctx) }
        }

        GlassCard {
            CardTitle("Trusted contact", "Optional. If an alarm activates, RESPONDO can send ONE text message to this number. Nothing is ever sent without your consent below, and no location is included.")
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(st.contactName, { v -> vm.edit { it.copy(contactName = v.take(40)) } }, label = { Text("Contact name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(st.contactNumber, { v -> vm.edit { it.copy(contactNumber = v.filter { c -> c.isDigit() || c == '+' }.take(16)) } },
                label = { Text("Phone number") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            Spacer(Modifier.height(8.dp))
            SwitchRow("Notify contact on alarm", if (st.contactConsent) "You consented to sending this message." else "Requires your explicit consent.", st.contactEnabled && st.contactConsent) { on ->
                if (!on) vm.edit { it.copy(contactEnabled = false) }
                else if (st.contactNumber.length < 5) { /* need a number first */ }
                else consentDialog = true
            }
            if (st.contactEnabled && !perms.sms) {
                Spacer(Modifier.height(8.dp))
                PermRow("SMS permission", false, "Granted", "Needed to send") { smsLauncher.launch(Manifest.permission.SEND_SMS) }
            }
            if (st.contactNumber.length < 5) Text("Enter a number to enable.", color = rc.dim, fontSize = 12.sp)
            Text("Messages are handed to your phone's SMS service; delivery is not guaranteed and standard carrier charges may apply.", color = rc.dim, fontSize = 11.sp, lineHeight = 16.sp)
        }

        GlassCard {
            CardTitle("Reliability", "Needed so the countdown keeps running with the screen off or the app closed.")
            Spacer(Modifier.height(8.dp))
            PermRow("Exact alarms", perms.exactAlarms, "Allowed", "Not allowed") { SystemSettings.exactAlarm(ctx) }
            Spacer(Modifier.height(8.dp))
            PermRow("Battery optimisation", perms.batteryUnrestricted, "Unrestricted", "Optimised") { SystemSettings.battery(ctx) }
            Spacer(Modifier.height(10.dp))
            Text(
                "Battery guidance: set RESPONDO to “Unrestricted” / “Don’t optimise”. On Xiaomi, Oppo, Vivo, OnePlus, Huawei and Samsung phones also enable auto-start " +
                    "and disable “put app to sleep” or “adaptive battery” for RESPONDO, and keep the app locked in the recents list. " +
                    "Manufacturers differ; use Test it yourself with a short interval before relying on it.",
                color = rc.dim, fontSize = 12.sp, lineHeight = 17.sp,
            )
        }

        GlassCard {
            CardTitle("Battery Guardian", "Choose how much extra background activity RESPONDO allows. No mode ever turns monitoring off, and none makes RESPONDO free to run.")
            Spacer(Modifier.height(10.dp))
            BatteryMode.values().forEach { m ->
                val sel = st.batteryMode == m
                GlassCard(Modifier.clickable { vm.edit { it.copy(batteryMode = m) } }, borderTint = if (sel) rc.accent else rc.dim, padding = 14.dp) {
                    Row(verticalAlignment = Alignment.Top) {
                        RadioButton(sel, { vm.edit { it.copy(batteryMode = m) } }, colors = RadioButtonDefaults.colors(selectedColor = rc.accent, unselectedColor = rc.dim))
                        Column(Modifier.weight(1f).padding(top = 2.dp)) {
                            Text(m.label + if (m == BatteryMode.BALANCED) "  ·  default" else "", color = rc.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(m.summary, color = rc.dim, fontSize = 12.sp)
                            if (sel) { Spacer(Modifier.height(6.dp)); Text(m.detail, color = rc.dim, fontSize = 12.sp, lineHeight = 17.sp) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Text("Applies immediately to the running session's notification and safety-net check; alarm sound and vibration changes apply from the next alarm.", color = rc.dim, fontSize = 11.sp, lineHeight = 16.sp)
        }

        GlassCard {
            CardTitle("Battery usage")
            Spacer(Modifier.height(8.dp))
            InfoLine("Phone battery", "${bat.level}%" + if (bat.charging) " · charging" else "", rc.text)
            InfoLine("Android Battery Saver", if (bat.saverOn) "On — may delay background work" else "Off", if (bat.saverOn) rc.warn else rc.ok)
            if (bat.dozing) InfoLine("Device idle (Doze)", "Active right now", rc.warn)
            InfoLine("RESPONDO battery setting", if (perms.batteryUnrestricted) "Unrestricted" else "Optimised by Android", if (perms.batteryUnrestricted) rc.ok else rc.warn)
            InfoLine("Exact alarms", if (perms.exactAlarms) "Allowed" else "Not allowed — deadlines can be late", if (perms.exactAlarms) rc.ok else rc.warn)
            InfoLine("Delayed events recorded", if (delayedCount == 0) "None" else "$delayedCount (see History)", if (delayedCount == 0) rc.ok else rc.warn)
            Spacer(Modifier.height(10.dp))
            Text(
                "Where RESPONDO uses power: one persistent notification and a foreground service while a session runs; a brief wake-up for each check-in, grace and alarm deadline; " +
                    "and screen, speaker and vibration only while a check-in or alarm is shown. Between deadlines the app does not poll in Balanced or Power Saver.",
                color = rc.dim, fontSize = 12.sp, lineHeight = 17.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Android can still delay scheduled events: Doze and App Standby, Battery Saver, “optimised” battery settings, a revoked exact-alarm permission, " +
                    "and phone-maker restrictions can all push a check-in or alarm later than planned. RESPONDO records a “Scheduled event delayed” entry in History whenever a deadline is handled " +
                    "more than 30 seconds late. It cannot detect an event that never ran because the app was force-stopped.",
                color = rc.warn, fontSize = 12.sp, lineHeight = 17.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text("The numbers above are readings from Android, not measurements of RESPONDO's own consumption — Android's battery screen shows that figure.", color = rc.dim, fontSize = 11.sp, lineHeight = 16.sp)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeonButton("BATTERY USAGE", { SystemSettings.batteryUsage(ctx) }, color = rc.accent, filled = false, height = 40.dp, fontSize = 11.sp)
                NeonButton("APP INFO", { SystemSettings.appInfo(ctx) }, color = rc.dim, filled = false, height = 40.dp, fontSize = 11.sp)
            }
        }

        GlassCard {
            CardTitle("Diagnostics", "Timestamped log of scheduling, service, state and alarm stages. Stored only on this phone; share it if an alarm misbehaves.")
            Spacer(Modifier.height(10.dp))
            ChipRow {
                NeonButton("VIEW LOG", { showLog = true }, color = rc.accent, filled = false, height = 40.dp, fontSize = 11.sp)
                NeonButton("SHARE LOG", {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, DiagLog.readTail(80_000)), "Share RESPONDO log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }, color = rc.accent, filled = false, height = 40.dp, fontSize = 11.sp)
                NeonButton("60 s DELIVERY TEST", {
                    Scheduler.scheduleSelfTest(ctx, 60_000)
                    android.widget.Toast.makeText(ctx, "Test scheduled. Lock the phone, wait 2 minutes, then view the log.", android.widget.Toast.LENGTH_LONG).show()
                }, color = rc.warn, filled = false, height = 40.dp, fontSize = 11.sp)
                NeonButton("CLEAR", { DiagLog.clear() }, color = rc.danger, filled = false, height = 40.dp, fontSize = 11.sp)
            }
        }

        GlassCard {
            CardTitle("About RESPONDO", "Your response matters.")
            Spacer(Modifier.height(6.dp))
            Text(
                "RESPONDO asks you to confirm you are okay at intervals you choose. If you do not respond, a grace period runs, then an alarm sounds. " +
                    "It is an acknowledgement and alert tool — not a guaranteed emergency-response system. It cannot call emergency services, and it can fail " +
                    "if the phone is off, muted by the system, out of battery, or restricted by the manufacturer. Never rely on it as your only safeguard.",
                color = rc.dim, fontSize = 12.sp, lineHeight = 17.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text("Version 1.0.0", color = rc.dim, fontSize = 12.sp)
        }
    }

    if (showLog) AlertDialog(
        onDismissRequest = { showLog = false }, containerColor = rc.bg2,
        title = { Text("Diagnostic log", color = rc.text) },
        text = {
            val sc = rememberScrollState()
            LaunchedEffect(sc.maxValue) { sc.scrollTo(sc.maxValue) }
            Text(DiagLog.readTail(12_000).ifBlank { "Log is empty." }, color = rc.dim, fontSize = 10.sp, lineHeight = 13.sp,
                fontFamily = FontFamily.Monospace, modifier = Modifier.heightIn(max = 420.dp).verticalScroll(sc))
        },
        confirmButton = { TextButton(onClick = { showLog = false }) { Text("Close", color = rc.accent) } },
    )

    if (consentDialog) ConfirmDialog(
        "Allow sending a message?",
        "If an alarm activates because you did not respond, RESPONDO will send an automated text message to ${st.contactName.ifBlank { st.contactNumber }} saying you missed a check-in. " +
            "You can turn this off at any time.",
        "I CONSENT", { consentDialog = false },
    ) {
        consentDialog = false
        vm.edit { it.copy(contactEnabled = true, contactConsent = true) }
        if (!perms.sms) smsLauncher.launch(Manifest.permission.SEND_SMS)
    }
}

@Composable
private fun PermRow(label: String, ok: Boolean, okText: String, badText: String, fix: () -> Unit) {
    val rc = LocalRC.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text(label, color = rc.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(if (ok) okText else badText, color = if (ok) rc.ok else rc.warn, fontSize = 12.sp)
        }
        NeonButton(if (ok) "REVIEW" else "FIX", fix, color = if (ok) rc.dim else rc.warn, filled = false, height = 36.dp, fontSize = 11.sp)
    }
}

@Composable
private fun InfoLine(label: String, value: String, color: Color) {
    val rc = LocalRC.current
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = rc.dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1.2f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}
