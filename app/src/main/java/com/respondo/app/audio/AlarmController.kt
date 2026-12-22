package com.respondo.app.audio

import android.content.Context
import android.media.*
import com.respondo.app.core.DiagLog
import android.net.Uri
import android.os.*
import com.respondo.app.data.AppSettings
import com.respondo.app.data.AudioOutputPref
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.roundToInt

/** Result of the last routing attempt. Only reports success when Android confirms the routed device. */
data class RouteStatus(
    val requested: String = "None yet",
    val actual: String? = null,
    val confirmed: Boolean = false,
    val note: String = "No alarm or preview has played yet.",
    val fallbackAttempted: Boolean = false,
    val fallbackSucceeded: Boolean = false,
    val at: Long = 0L,
)

class AlarmController(private val ctx: Context) {
    private val am = ctx.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var savedVolume = -1
    private var isPreview = false
    private val stopRunnable = Runnable { stop() }

    val status = MutableStateFlow(RouteStatus())
    val focus = MutableStateFlow("Not requested yet")
    private var focusRequest: AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> focus.value = "Held"
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                if (playingFlow.value) focus.value = "Taken by another app (e.g. a call) — alarm keeps playing"
        }
    }
    val playingFlow = MutableStateFlow(false)
    val isPlaying: Boolean get() = playingFlow.value
    val isAlarmPlaying: Boolean get() = playingFlow.value && !isPreview

    private val vibrator: Vibrator by lazy {
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }

    @Synchronized
    fun start(s: AppSettings, timeoutMs: Long) = startInternal(s, timeoutMs, preview = false)

    /** Short audible test; refused while a real alarm is sounding. */
    @Synchronized
    fun preview(s: AppSettings, soundId: String) {
        if (isAlarmPlaying) return
        startInternal(s.copy(soundId = soundId), 6000L, preview = true)
    }

    private fun startInternal(s: AppSettings, timeoutMs: Long, preview: Boolean) {
        stopInternal(releaseFocus = false)
        DiagLog.log("ALARM", "start requested: preview=$preview sound=${s.soundId} output=${s.outputPref} volume=${(s.alarmVolume * 100).toInt()}% vibration=${s.vibration} timeout=${timeoutMs / 1000}s")
        isPreview = preview
        main.removeCallbacks(stopRunnable)

        try {
            savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            am.setStreamVolume(AudioManager.STREAM_ALARM, (max * s.alarmVolume).roundToInt().coerceIn(1, max), 0)
        } catch (_: Exception) { savedVolume = -1 }

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        requestFocus(attrs)
        val (device, requestedLabel, preNote) = chooseDevice(s.outputPref)

        try {
            if (s.soundId.startsWith("system:")) {
                val mp = MediaPlayer()
                mp.setAudioAttributes(attrs)
                mp.setDataSource(ctx, Uri.parse(s.soundId.removePrefix("system:")))
                mp.isLooping = true
                mp.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK) // held by the framework only while playing
                mp.prepare()
                mp.setPreferredDevice(device)
                mp.start()
                player = mp
            } else {
                val data = SoundSynth.build(s.soundId.removePrefix("builtin:"))
                val t = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SoundSynth.SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(data.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_POWER_SAVING)
                    .build()
                t.write(data, 0, data.size)
                t.setLoopPoints(0, data.size, -1)
                t.setPreferredDevice(device)
                t.play()
                track = t
            }
        } catch (e: Exception) {
            DiagLog.log("ERROR", "alarm playback FAILED to start: $e")
            status.value = RouteStatus(requestedLabel, null, false, "Could not start playback: ${e.message}", at = System.currentTimeMillis())
            restoreVolume()
            abandonFocus()
            return
        }

        if (s.vibration && !preview) startVibration(s.batteryMode.vibrationPattern)
        if (s.batteryMode.explicitWakeLock && !preview) acquireWakeLock(timeoutMs + 10_000)
        playingFlow.value = true
        DiagLog.log("ALARM", "playback started (audio track/player running, vibration=${s.vibration && !preview})")
        main.postDelayed(stopRunnable, if (preview) timeoutMs else timeoutMs + 2000)
        main.postDelayed({ verifyRoute(requestedLabel, device, preNote, fallback = false) }, 400)
    }

    @Synchronized
    fun stop() = stopInternal()

    /**
     * Ask other apps (Spotify, YouTube Music, …) to pause while the alarm sounds. The alarm plays even if focus is
     * refused (for example during a phone call), and the result is reported honestly in the UI.
     */
    private fun requestFocus(attrs: AudioAttributes) {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs).setAcceptsDelayedFocusGain(false).setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(focusListener, main).build()
        val old = focusRequest
        val result = try { am.requestAudioFocus(req) } catch (_: Exception) { AudioManager.AUDIOFOCUS_REQUEST_FAILED }
        focusRequest = req
        old?.let { try { am.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
        DiagLog.log("ALARM", "audio focus request result=$result (1 = granted)")
        focus.value = if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) "Granted — other media apps were asked to pause"
        else "Not granted by Android — alarm plays anyway; other audio may continue"
    }

    /** Releasing focus is what lets other apps resume; whether they do is up to each app. */
    private fun abandonFocus() {
        val req = focusRequest ?: return
        try { am.abandonAudioFocusRequest(req) } catch (_: Exception) {}
        focusRequest = null
        focus.value = "Released — other apps may resume (depends on the app)"
    }

    private fun stopInternal(releaseFocus: Boolean = true) {
        DiagLog.log("ALARM", "stop (wasPlaying=${playingFlow.value}, releaseFocus=$releaseFocus)")
        main.removeCallbacks(stopRunnable)
        try { track?.stop() } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        track = null
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
        try { vibrator.cancel() } catch (_: Exception) {}
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null
        if (playingFlow.value) restoreVolume()
        playingFlow.value = false
        isPreview = false
        if (releaseFocus) abandonFocus()
    }

    private fun restoreVolume() {
        if (savedVolume >= 0) {
            try { am.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0) } catch (_: Exception) {}
            savedVolume = -1
        }
    }

    private fun startVibration(pattern: LongArray) {
        val effect = VibrationEffect.createWaveform(pattern, 0)
        val a = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        try { @Suppress("DEPRECATION") vibrator.vibrate(effect, a) } catch (_: Exception) {}
    }

    private fun acquireWakeLock(ms: Long) {
        val pm = ctx.getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "respondo:alarm").also { it.acquire(ms) }
    }

    // ---------- routing ----------

    private fun outputs(): List<AudioDeviceInfo> = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

    private fun chooseDevice(pref: AudioOutputPref): Triple<AudioDeviceInfo?, String, String> {
        val devs = outputs()
        return when (pref) {
            AudioOutputPref.AUTOMATIC -> Triple(null, "Automatic (system decides)", "")
            AudioOutputPref.SPEAKER -> {
                val sp = devs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                Triple(sp, "Phone speaker", if (sp == null) "No built-in speaker device found." else "")
            }
            AudioOutputPref.HEADPHONES -> {
                val hp = devs.firstOrNull { AudioMonitor.isHeadphone(it) }
                Triple(hp, "Headphones", if (hp == null) "No headphones connected; system default used." else "")
            }
        }
    }

    private fun verifyRoute(requested: String, device: AudioDeviceInfo?, preNote: String, fallback: Boolean) {
        val routed: AudioDeviceInfo? = synchronized(this) {
            try { track?.routedDevice ?: player?.routedDevice } catch (_: Exception) { null }
        }
        val actual = routed?.let { AudioMonitor.describe(it) }
        val confirmed = routed != null && (device == null || routed.type == device.type)
        val note = when {
            !isPlaying -> "Playback ended before routing could be checked."
            routed == null -> "Android did not report the active output; routing could not be confirmed. $preNote".trim()
            device != null && routed.type != device.type -> "Requested $requested but Android routed audio to $actual. Forced routing was not honoured on this device."
            device != null -> "Confirmed: audio is playing on $actual."
            else -> "Audio is playing on $actual (chosen by the system). $preNote".trim()
        }
        DiagLog.log("ALARM", "route check: requested=$requested actual=$actual confirmed=$confirmed playing=$isPlaying")
        status.value = RouteStatus(requested, actual, confirmed && isPlaying, note, fallback, fallback && confirmed && isPlaying, System.currentTimeMillis())
    }

    /** Called when an output device disappears during an alarm: try the built-in speaker, then verify honestly. */
    @Synchronized
    fun fallbackToSpeaker(lostDevice: String) {
        if (!isAlarmPlaying) return
        val speaker = outputs().firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        if (speaker == null) {
            status.value = RouteStatus("Phone speaker", null, false, "$lostDevice disconnected; no built-in speaker device available to switch to.",
                fallbackAttempted = true, at = System.currentTimeMillis())
            return
        }
        val accepted = try { (track?.setPreferredDevice(speaker) ?: player?.setPreferredDevice(speaker)) ?: false } catch (_: Exception) { false }
        main.postDelayed({
            verifyRoute("Phone speaker (fallback after $lostDevice disconnected)", speaker,
                if (accepted) "" else "The system rejected the routing request.", fallback = true)
        }, 500)
    }
}
