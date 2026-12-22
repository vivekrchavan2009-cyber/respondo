package com.respondo.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.respondo.app.data.EventEntity
import com.respondo.app.data.EventType
import com.respondo.app.ui.MainViewModel
import com.respondo.app.ui.components.*
import com.respondo.app.ui.theme.LocalRC
import com.respondo.app.ui.theme.RC
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Filter(val label: String, val types: Set<EventType>?) {
    ALL("All", null),
    CHECKINS("Check-ins", setOf(EventType.CHECK_IN_DUE, EventType.CHECK_IN_OK, EventType.MISSED_CHECK_IN)),
    ALARMS("Alarms", setOf(EventType.ALARM_ACTIVATED, EventType.ALARM_DISMISSED, EventType.ALARM_TIMEOUT, EventType.CONTACT_NOTIFIED, EventType.CONTACT_FAILED)),
    SESSIONS("Sessions", setOf(EventType.SESSION_STARTED, EventType.SESSION_STOPPED, EventType.SESSION_PAUSED, EventType.SESSION_RESUMED, EventType.SESSION_RESET, EventType.REBOOT_RECOVERY, EventType.DELAYED_EVENT)),
}

private fun style(t: EventType, rc: RC): Pair<String, Color> = when (t) {
    EventType.SESSION_STARTED -> "Session started" to rc.accent
    EventType.SESSION_STOPPED -> "Session stopped" to rc.dim
    EventType.SESSION_PAUSED -> "Session paused" to rc.accent2
    EventType.SESSION_RESUMED -> "Session resumed" to rc.accent2
    EventType.SESSION_RESET -> "Countdown reset" to rc.warn
    EventType.CHECK_IN_DUE -> "Check-in requested" to rc.warn
    EventType.CHECK_IN_OK -> "Checked in — I'm okay" to rc.ok
    EventType.MISSED_CHECK_IN -> "Missed check-in" to rc.danger
    EventType.ALARM_ACTIVATED -> "Alarm activated" to rc.danger
    EventType.ALARM_DISMISSED -> "Alarm dismissed" to rc.ok
    EventType.ALARM_TIMEOUT -> "Alarm timed out" to rc.warn
    EventType.CONTACT_NOTIFIED -> "Trusted contact messaged" to rc.accent
    EventType.CONTACT_FAILED -> "Trusted contact not reached" to rc.danger
    EventType.REBOOT_RECOVERY -> "Recovered after restart" to rc.accent2
    EventType.DELAYED_EVENT -> "Scheduled event delayed" to rc.warn
}

@Composable
fun HistoryScreen(vm: MainViewModel) {
    val rc = LocalRC.current
    val events by vm.events.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf(Filter.ALL) }
    var confirmClear by remember { mutableStateOf(false) }

    val ok = events.count { it.type == EventType.CHECK_IN_OK.name }
    val missed = events.count { it.type == EventType.MISSED_CHECK_IN.name }
    val alarms = events.count { it.type == EventType.ALARM_ACTIVATED.name }
    val sessions = events.count { it.type == EventType.SESSION_STARTED.name }
    val shown = events.filter { e -> filter.types == null || runCatching { EventType.valueOf(e.type) }.getOrNull() in filter.types!! }

    ScreenColumn("History") {
        GlassCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Stat("CHECK-INS", ok, rc.ok); Stat("MISSED", missed, rc.danger); Stat("ALARMS", alarms, rc.warn); Stat("SESSIONS", sessions, rc.accent)
            }
        }
        ChipRow { Filter.values().forEach { f -> Chip(f.label, filter == f, { filter = f }) } }

        if (shown.isEmpty()) {
            GlassCard { CardTitle("Nothing here yet", "Check-ins, missed check-ins, alarms and sessions will be recorded here.") }
        } else {
            val dayFmt = SimpleDateFormat("EEEE, d MMM", Locale.getDefault())
            var lastDay = ""
            shown.forEach { e ->
                val day = dayFmt.format(Date(e.ts))
                if (day != lastDay) { lastDay = day; SectionLabel(day) }
                EventRow(e)
            }
            NeonButton("CLEAR HISTORY", { confirmClear = true }, Modifier.fillMaxWidth(), color = rc.danger, filled = false, height = 46.dp, fontSize = 12.sp)
        }
    }
    if (confirmClear) ConfirmDialog("Clear history?", "All recorded events will be permanently deleted.", "CLEAR", { confirmClear = false }) { confirmClear = false; vm.clearHistory() }
}

@Composable
private fun Stat(label: String, n: Int, color: Color) {
    val rc = LocalRC.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        GlowText(n.toString(), color, 28.sp, FontWeight.Light)
        Text(label, color = rc.dim, fontSize = 9.sp, letterSpacing = 1.5.sp)
    }
}

@Composable
private fun EventRow(e: EventEntity) {
    val rc = LocalRC.current
    val type = runCatching { EventType.valueOf(e.type) }.getOrNull() ?: return
    val (title, color) = style(type, rc)
    GlassCard(padding = 14.dp, borderTint = color) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.padding(top = 5.dp).size(10.dp).clip(CircleShape).background(color))
            Column(Modifier.weight(1f)) {
                Text(title, color = rc.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (e.detail.isNotBlank()) Text(e.detail, color = rc.dim, fontSize = 12.sp, lineHeight = 17.sp)
            }
            Text(SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(e.ts)), color = rc.dim, fontSize = 12.sp)
        }
    }
}
