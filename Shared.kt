package com.respondo.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.respondo.app.ui.components.Chip
import com.respondo.app.ui.components.NeonButton
import com.respondo.app.ui.theme.LocalRC

@Composable
fun ScreenColumn(title: String, content: @Composable ColumnScope.() -> Unit) {
    val rc = LocalRC.current
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (title.isNotEmpty()) Text(title, color = rc.text, fontSize = 28.sp, fontWeight = FontWeight.Light, letterSpacing = 1.sp)
        content()
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun CardTitle(text: String, sub: String? = null) {
    val rc = LocalRC.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text, color = rc.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (sub != null) Text(sub, color = rc.dim, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

@Composable
fun SwitchRow(title: String, sub: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    val rc = LocalRC.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Box(Modifier.weight(1f).padding(end = 12.dp)) { CardTitle(title, sub) }
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = rc.accent, checkedThumbColor = rc.bg))
    }
}

@Composable
fun SliderRow(label: String, value: Float, onChange: (Float) -> Unit, valueText: String) {
    val rc = LocalRC.current
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = rc.text, fontSize = 14.sp)
            Text(valueText, color = rc.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Slider(value, onChange, colors = SliderDefaults.colors(thumbColor = rc.accent, activeTrackColor = rc.accent, inactiveTrackColor = rc.dim.copy(alpha = 0.3f)))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipRow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** Preset chips plus a "Custom" chip that opens a number dialog. Values are in the picker's own unit. */
@Composable
fun PresetPicker(
    presets: List<Pair<Int, String>>, value: Int, unitLabel: String, range: IntRange, onChange: (Int) -> Unit,
) {
    var dialog by remember { mutableStateOf(false) }
    val isCustom = presets.none { it.first == value }
    ChipRow {
        presets.forEach { (v, label) -> Chip(label, value == v, { onChange(v) }) }
        Chip(if (isCustom) "Custom: $value $unitLabel" else "Custom", isCustom, { dialog = true })
    }
    if (dialog) NumberDialog("Custom value", unitLabel, if (isCustom) value else presets.first().first, range, { dialog = false }) { onChange(it); dialog = false }
}

@Composable
fun NumberDialog(title: String, unit: String, initial: Int, range: IntRange, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val rc = LocalRC.current
    var text by remember { mutableStateOf(initial.toString()) }
    val v = text.toIntOrNull()
    val ok = v != null && v in range
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = rc.bg2,
        title = { Text(title, color = rc.text) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.filter(Char::isDigit).take(5) }, singleLine = true,
                label = { Text("$unit (${range.first}–${range.last})") }, isError = !ok,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { TextButton(onClick = { if (ok) onConfirm(v!!) }, enabled = ok) { Text("Save", color = rc.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = rc.dim) } },
    )
}

val IntervalPresets = listOf(15 to "15 min", 30 to "30 min", 60 to "1 hour", 120 to "2 hours")
val GracePresets = listOf(60 to "1 min", 180 to "3 min", 300 to "5 min", 600 to "10 min")
val AlarmPresets = listOf(30 to "30 s", 60 to "1 min", 120 to "2 min", 300 to "5 min")

@Composable
fun IntervalPicker(valueMin: Int, onChange: (Int) -> Unit) = PresetPicker(IntervalPresets, valueMin, "minutes", 1..1440, onChange)

/** Grace stored in seconds; custom entry is in minutes for simplicity. */
@Composable
fun GracePicker(valueSec: Int, onChange: (Int) -> Unit) {
    var dialog by remember { mutableStateOf(false) }
    val isCustom = GracePresets.none { it.first == valueSec }
    ChipRow {
        GracePresets.forEach { (v, label) -> Chip(label, valueSec == v, { onChange(v) }) }
        Chip(if (isCustom) "Custom: ${valueSec / 60} min" else "Custom", isCustom, { dialog = true })
    }
    if (dialog) NumberDialog("Grace period", "minutes", maxOf(1, valueSec / 60), 1..60, { dialog = false }) { onChange(it * 60); dialog = false }
}

@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val rc = LocalRC.current
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = rc.bg2,
        title = { Text(title, color = rc.text) }, text = { Text(body, color = rc.dim) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = rc.danger, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = rc.dim) } },
    )
}
