package com.respondo.app.ui.screens

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.respondo.app.audio.SoundSynth
import com.respondo.app.data.AudioOutputPref
import com.respondo.app.ui.MainViewModel
import com.respondo.app.ui.components.*
import com.respondo.app.ui.theme.LocalRC
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SoundsScreen(vm: MainViewModel) {
    val rc = LocalRC.current
    val ctx = LocalContext.current
    val st by vm.settings.collectAsStateWithLifecycle()
    val route by vm.route.collectAsStateWithLifecycle()
    val focus by vm.focus.collectAsStateWithLifecycle()
    val outputs by vm.outputs.collectAsStateWithLifecycle()
    val events by vm.audioEvents.collectAsStateWithLifecycle()
    val playing by vm.previewing.collectAsStateWithLifecycle()
    var previewId by remember { mutableStateOf<String?>(null) }
    if (!playing) previewId = null

    val systemTitle = remember(st.soundId) {
        if (st.soundId.startsWith("system:")) runCatching { RingtoneManager.getRingtone(ctx, Uri.parse(st.soundId.removePrefix("system:"))).getTitle(ctx) }.getOrNull() else null
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) r.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            else @Suppress("DEPRECATION") r.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) vm.edit { it.copy(soundId = "system:$uri") }
        }
    }

    DisposableEffect(Unit) { onDispose { vm.stopPreview() } }

    ScreenColumn("Sounds") {
        GlassCard {
            CardTitle("Test alarm", "Plays your selected sound for 10 seconds through the selected output, at your alarm volume, with vibration. Change the output below and test again.")
            Spacer(Modifier.height(10.dp))
            NeonButton(if (playing && previewId == null) "STOP TEST" else "TEST ALARM",
                { if (playing) { vm.stopPreview(); previewId = null } else vm.testAlarm() },
                Modifier.fillMaxWidth(), color = rc.warn, height = 52.dp)
        }

        GlassCard {
            CardTitle("Alarm sound", "Tap a sound to select it. The play button gives a short preview at your alarm volume.")
            Spacer(Modifier.height(8.dp))
            SoundSynth.all.forEach { b ->
                val id = "builtin:${b.id}"
                SoundRow(b.label, b.description, st.soundId == id, previewId == id,
                    onSelect = { vm.edit { it.copy(soundId = id) } },
                    onPreview = { if (previewId == id) { vm.stopPreview(); previewId = null } else { previewId = id; vm.preview(id) } })
            }
            val sysSelected = st.soundId.startsWith("system:")
            SoundRow("Device sound", systemTitle ?: "Choose any alarm tone or ringtone on this phone", sysSelected, sysSelected && previewId == st.soundId,
                onSelect = {
                    picker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_RINGTONE)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Alarm sound")
                    })
                },
                onPreview = if (sysSelected) ({ if (previewId == st.soundId) { vm.stopPreview(); previewId = null } else { previewId = st.soundId; vm.preview(st.soundId) } }) else null)
        }

        GlassCard {
            SliderRow("Alarm volume", st.alarmVolume, { v -> vm.edit { it.copy(alarmVolume = v) } }, "${(st.alarmVolume * 100).roundToInt()}%")
            Text("Sets the phone's alarm-stream volume while an alarm or preview plays, then restores your previous level.", color = rc.dim, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            SwitchRow("Vibration", "Vibrate during an alarm", st.vibration) { v -> vm.edit { it.copy(vibration = v) } }
        }

        GlassCard {
            CardTitle("Audio output", "Where the alarm should play. Android may override this on some devices.")
            Spacer(Modifier.height(10.dp))
            ChipRow { AudioOutputPref.values().forEach { p -> Chip(p.label, st.outputPref == p, { vm.edit { it.copy(outputPref = p) } }) } }
        }

        GlassCard {
            CardTitle("Audio device status")
            Spacer(Modifier.height(8.dp))
            SectionLabel("Connected outputs")
            if (outputs.isEmpty()) Text("No outputs reported.", color = rc.dim, fontSize = 13.sp)
            outputs.forEach { Text("${if (it.headphone) "🎧" else "🔈"}  ${it.label}", color = rc.text, fontSize = 14.sp, modifier = Modifier.padding(vertical = 2.dp)) }
            Spacer(Modifier.height(12.dp))
            SectionLabel("Last playback route")
            Text("Requested: ${route.requested}", color = rc.text, fontSize = 13.sp)
            if (route.actual != null) Text("Actual: ${route.actual}", color = rc.text, fontSize = 13.sp)
            Text(route.note, color = if (route.confirmed) rc.ok else rc.dim, fontSize = 13.sp, lineHeight = 18.sp)
            if (route.playback.isNotBlank()) Text(route.playback, color = when (route.playbackOk) { true -> rc.ok; false -> rc.danger; null -> rc.dim }, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
            if (route.volume.isNotBlank()) Text(route.volume, color = rc.dim, fontSize = 12.sp)
            route.error?.let { Text("Problem: $it", color = rc.danger, fontSize = 13.sp, lineHeight = 18.sp) }
            if (route.fallbackAttempted) Text(
                if (route.fallbackSucceeded) "Speaker fallback: confirmed" else "Speaker fallback: attempted, NOT confirmed",
                color = if (route.fallbackSucceeded) rc.ok else rc.warn, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(12.dp))
            SectionLabel("Audio focus (music apps)")
            Text(focus, color = rc.text, fontSize = 13.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(12.dp))
            SectionLabel("Connection changes")
            if (events.isEmpty()) Text("None since the app started.", color = rc.dim, fontSize = 13.sp)
            events.forEach {
                Text("${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(it.ts))}  ${it.text}", color = rc.dim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 1.dp))
            }
        }
    }
}

@Composable
private fun SoundRow(title: String, sub: String, selected: Boolean, previewing: Boolean, onSelect: () -> Unit, onPreview: (() -> Unit)?) {
    val rc = LocalRC.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onSelect).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onSelect, colors = RadioButtonDefaults.colors(selectedColor = rc.accent, unselectedColor = rc.dim))
        Column(Modifier.weight(1f)) {
            Text(title, color = rc.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(sub, color = rc.dim, fontSize = 12.sp, maxLines = 2)
        }
        if (onPreview != null) NeonButton(if (previewing) "STOP" else "PLAY", onPreview, color = rc.accent, filled = false, height = 36.dp, fontSize = 11.sp)
    }
}
