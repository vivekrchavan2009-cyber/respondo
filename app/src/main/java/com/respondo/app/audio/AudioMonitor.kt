package com.respondo.app.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.respondo.app.data.BatteryMode
import com.respondo.app.data.Phase
import kotlinx.coroutines.flow.MutableStateFlow

data class OutputDevice(val id: Int, val label: String, val headphone: Boolean)
data class AudioEvent(val ts: Long, val text: String)

/**
 * Listens for audio-device changes only while that information is useful:
 * the app is visible, an alarm is sounding, or (Balanced/Standard) a session is running.
 */
class AudioMonitor(ctx: Context, private val alarm: AlarmController) {
    private val am = ctx.getSystemService(AudioManager::class.java)
    val outputs = MutableStateFlow<List<OutputDevice>>(emptyList())
    val events = MutableStateFlow<List<AudioEvent>>(emptyList())

    private var registered = false
    private var suppressInitial = false
    private var uiVisible = false
    private var phase = Phase.IDLE
    private var mode = BatteryMode.BALANCED

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            val quiet = suppressInitial   // the first callback after registering just lists existing devices
            suppressInitial = false
            refresh()
            if (!quiet) added.filter { isRelevant(it) }.forEach { push("Connected: ${describe(it)}") }
        }

        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            refresh()
            removed.filter { isRelevant(it) }.forEach { push("Disconnected: ${describe(it)}") }
            val lost = removed.firstOrNull { isAlarmCapableHeadphone(it) }
            if (lost != null && alarm.isPlaying) {
                push("Alarm playing: attempting switch to phone speaker")
                alarm.fallbackToSpeaker(describe(lost))
            }
        }
    }

    @Synchronized
    fun update(ui: Boolean? = null, phase: Phase? = null, mode: BatteryMode? = null) {
        ui?.let { uiVisible = it }
        phase?.let { this.phase = it }
        mode?.let { this.mode = it }
        val needed = uiVisible || this.phase == Phase.ALARM || (this.phase != Phase.IDLE && this.mode != BatteryMode.POWER_SAVER)
        if (needed && !registered) {
            suppressInitial = true
            am.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
            registered = true
            refresh()
        } else if (!needed && registered) {
            am.unregisterAudioDeviceCallback(callback)
            registered = false
        }
    }

    private fun push(text: String) {
        events.value = (listOf(AudioEvent(System.currentTimeMillis(), text)) + events.value).take(12)
    }

    private fun refresh() {
        outputs.value = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { isRelevant(it) }
            .map { OutputDevice(it.id, describe(it), isHeadphone(it)) }
    }

    companion object {
        private val headphoneTypes = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
        )

        fun isHeadphone(d: AudioDeviceInfo) = d.type in headphoneTypes

        /** Bluetooth SCO is call audio: never an alarm target. */
        fun isAlarmCapableHeadphone(d: AudioDeviceInfo) = isHeadphone(d) && d.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO

        /** Best media-capable headphone output: wired, USB, LE audio, then Bluetooth A2DP. */
        fun pickAlarmHeadphone(devs: List<AudioDeviceInfo>): AudioDeviceInfo? {
            val order = listOf(
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_HEARING_AID,
            )
            return order.firstNotNullOfOrNull { t -> devs.firstOrNull { it.type == t } }
        }
        fun isRelevant(d: AudioDeviceInfo) = isHeadphone(d) || d.type in setOf(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_HDMI,
        )

        fun typeLabel(d: AudioDeviceInfo) = when (d.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone speaker"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headphones"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth audio"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth call audio (not used for alarms)"
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE audio"
            AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB audio"
            AudioDeviceInfo.TYPE_HEARING_AID -> "Hearing aid"
            AudioDeviceInfo.TYPE_HDMI -> "HDMI"
            else -> "Audio output"
        }

        fun describe(d: AudioDeviceInfo): String {
            val name = d.productName?.toString().orEmpty()
            val label = typeLabel(d)
            return if (name.isBlank() || d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || d.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) label else "$label ($name)"
        }
    }
}
