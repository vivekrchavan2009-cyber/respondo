package com.respondo.app.audio

import android.content.Context
import android.media.*
import android.net.Uri
import android.os.*
import com.respondo.app.core.DiagLog
import com.respondo.app.data.AppSettings
import com.respondo.app.data.AudioOutputPref
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * What actually happened on the last playback. Routing, engine progress and volume are reported separately:
 * a granted audio focus or a routed device never means "audible".
 */
data class RouteStatus(
    val requested: String = "None yet",
    val actual: String? = null,
    val confirmed: Boolean = false,
    val note: String = "No alarm, test or preview has played yet.",
    val fallbackAttempted: Boolean = false,
    val fallbackSucceeded: Boolean = false,
    val at: Long = 0L,
    val playback: String = "",
    val playbackOk: Boolean? = null,
    val volume: String = "",
    val error: String? = null,
)

class AlarmController(private val ctx: Context) {
    private val am = ctx.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var player: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var writer: LoopWriter? = null
    private var currentMethod = ""
    private var wakeLock: PowerManager.WakeLock? = null
    private var savedVolume = -1
    private var wantedVolume = 0.8f
    private var isPreview = false
    private var probeBase: Long? = null
    private val stopRunnable = Runnable { stop() }

    val status = MutableStateFlow(RouteStatus())
    val focus = MutableStateFlow("Not requested yet")
    val playingFlow = MutableStateFlow(false)
    val isPlaying: Boolean get() = playingFlow.value
    val isAlarmPlaying: Boolean get() = playingFlow.value && !isPreview
    private var focusRequest: AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> focus.value = "Held"
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                if (playingFlow.value) focus.value = "Taken by another app (e.g. a call) — alarm keeps playing"
        }
    }

    private val vibrator: Vibrator by lazy {
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }

    private val attrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    @Synchronized
    fun start(s: AppSettings, timeoutMs: Long) = startInternal(s, timeoutMs, preview = false)

    /** Short audible preview of one sound through the selected output; refused while a real alarm is sounding. */
    @Synchronized
    fun preview(s: AppSettings, soundId: String) {
        if (isAlarmPlaying) return
        startInternal(s.copy(soundId = soundId), 6000L, preview = true)
    }

    /** TEST ALARM: the real pipeline (selected sound, output, volume AND vibration) for 10 seconds. */
    @Synchronized
    fun test(s: AppSettings) {
        if (isAlarmPlaying) return
        startInternal(s, 10_000L, preview = true, vibrateInPreview = true)
    }

    private fun startInternal(s: AppSettings, timeoutMs: Long, preview: Boolean, vibrateInPreview: Boolean = false) {
        stopInternal(releaseFocus = false)
        DiagLog.log("ALARM", "start requested: preview=$preview sound=${s.soundId} output=${s.outputPref} volume=${(s.alarmVolume * 100).toInt()}% vibration=${s.vibration} timeout=${timeoutMs / 1000}s")
        isPreview = preview
        wantedVolume = s.alarmVolume
        main.removeCallbacks(stopRunnable)

        savedVolume = try { am.getStreamVolume(AudioManager.STREAM_ALARM) } catch (_: Exception) { -1 }
        applyAlarmVolume("before playback")
        requestFocus()

        val (device, requestedLabel, preNote) = chooseDevice(s.outputPref)
        val preFallback = s.outputPref == AudioOutputPref.HEADPHONES && device?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        val (soundId, soundNote) = resolveSound(s.soundId)
        if (soundNote != null) DiagLog.log("ALARM", soundNote)

        val failures = mutableListOf<String>()
        val method = startPlayback(soundId, device, failures)
        if (method == null) {
            val msg = failures.joinToString("; ")
            DiagLog.log("ERROR", "every playback method failed: $msg")
            DiagLog.captureAudioLogcat("playback failure")
            status.value = RouteStatus(requestedLabel, null, false, "Playback did not start by any method.", at = System.currentTimeMillis(),
                playback = "FAILED", playbackOk = false, error = msg)
            restoreVolume()
            abandonFocus()
            isPreview = false
            return
        }
        currentMethod = method
        if (failures.isNotEmpty()) {
            DiagLog.log("ERROR", "recovered after failed attempts: ${failures.joinToString("; ")}")
            DiagLog.captureAudioLogcat("failed attempts before success")
        }

        if (s.vibration && (!preview || vibrateInPreview)) startVibration(s.batteryMode.vibrationPattern)
        if (s.batteryMode.explicitWakeLock && !preview) acquireWakeLock(timeoutMs + 10_000)
        playingFlow.value = true
        status.value = RouteStatus(requestedLabel, null, false, "Checking where Android routed the audio…", at = System.currentTimeMillis(),
            playback = "Checking…",
            error = listOfNotNull(soundNote, if (failures.isNotEmpty()) "Recovered after failed attempts: ${failures.joinToString("; ")}" else null).joinToString(" ").ifBlank { null })
        DiagLog.log("ALARM", "playback started; waiting to verify route and progress")
        main.postDelayed(stopRunnable, if (preview) timeoutMs else timeoutMs + 2000)
        main.postDelayed({
            // Per-device volume: re-apply once the stream is actually on its output device.
            applyAlarmVolume("after routing")
            verifyRoute(requestedLabel, device, preNote, fallback = preFallback)
            scheduleProbe()
        }, 400)
    }

    @Synchronized
    fun stop() = stopInternal()

    // ---------- volume (alarm stream only; independent of media / notification volume) ----------

    private fun applyAlarmVolume(why: String) {
        try {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            if (am.isStreamMute(AudioManager.STREAM_ALARM)) am.adjustStreamVolume(AudioManager.STREAM_ALARM, AudioManager.ADJUST_UNMUTE, 0)
            am.setStreamVolume(AudioManager.STREAM_ALARM, (max * wantedVolume).roundToInt().coerceIn(1, max), 0)
            DiagLog.log("ALARM", "alarm stream volume ($why): ${am.getStreamVolume(AudioManager.STREAM_ALARM)}/$max muted=${am.isStreamMute(AudioManager.STREAM_ALARM)}")
        } catch (e: Exception) {
            DiagLog.log("ERROR", "could not set alarm volume ($why): $e")
        }
    }

    private fun volumeText(): String = try {
        val v = am.getStreamVolume(AudioManager.STREAM_ALARM); val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        "Alarm volume $v/$max${if (am.isStreamMute(AudioManager.STREAM_ALARM)) " (MUTED)" else ""} — separate from media and notification volume"
    } catch (_: Exception) { "Alarm volume unavailable" }

    // ---------- audio focus ----------

    private fun requestFocus() {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs).setAcceptsDelayedFocusGain(false).setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(focusListener, main).build()
        val old = focusRequest
        val result = try { am.requestAudioFocus(req) } catch (_: Exception) { AudioManager.AUDIOFOCUS_REQUEST_FAILED }
        focusRequest = req
        old?.let { try { am.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
        DiagLog.log("ALARM", "audio focus request result=$result (1 = granted)")
        focus.value = if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) "Granted — other media apps were asked to pause (this does not mean the alarm is audible)"
        else "Not granted by Android — alarm plays anyway; other audio may continue"
    }

    private fun abandonFocus() {
        val req = focusRequest ?: return
        try { am.abandonAudioFocusRequest(req) } catch (_: Exception) {}
        focusRequest = null
        focus.value = "Released — other apps may resume (depends on the app)"
    }

    private fun stopInternal(releaseFocus: Boolean = true) {
        DiagLog.log("ALARM", "stop (wasPlaying=${playingFlow.value}, releaseFocus=$releaseFocus)")
        main.removeCallbacks(stopRunnable)
        releasePlayers()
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
        try { @Suppress("DEPRECATION") vibrator.vibrate(effect, attrs) } catch (e: Exception) { DiagLog.log("ERROR", "vibration failed: $e") }
    }

    private fun acquireWakeLock(ms: Long) {
        val pm = ctx.getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "respondo:alarm").also { it.acquire(ms) }
    }

    // ---------- sound resolution ----------

    /** A missing or unreadable device sound must never mean a silent alarm: fall back to the built-in siren. */
    private fun resolveSound(id: String): Pair<String, String?> {
        if (!id.startsWith("system:")) return id to null
        val uri = Uri.parse(id.removePrefix("system:"))
        val ok = try { ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false } catch (_: Exception) { false }
        return if (ok) id to null
        else "builtin:siren" to "The selected device sound could not be opened (deleted or permission lost); played the built-in Siren instead."
    }

    // ---------- playback engines (tried in order; every failure is recorded, none is hidden) ----------

    private data class Cfg(val rate: Int, val channels: Int)

    private class LoopWriter(private val t: AudioTrack, private val pcm: ShortArray) : Thread("respondo-alarm-writer") {
        @Volatile var running = true
        override fun run() {
            var pos = 0
            while (running) {
                val n = t.write(pcm, pos, minOf(4096, pcm.size - pos))
                if (n < 0) { DiagLog.log("ERROR", "AudioTrack.write returned error $n"); break }
                if (n == 0) { try { sleep(5) } catch (_: InterruptedException) {} }
                pos = (pos + n) % pcm.size
            }
        }
    }

    private fun attempt(failures: MutableList<String>, name: String, block: () -> Unit): Boolean = try {
        block(); DiagLog.log("AUDIO", "$name: started"); true
    } catch (e: Throwable) {
        releasePlayers()
        failures += "$name: ${e.message ?: e.javaClass.simpleName}"
        DiagLog.log("ERROR", "$name FAILED: ${e.stackTraceToString().take(1500)}")
        false
    }

    private fun startPlayback(soundId: String, device: AudioDeviceInfo?, failures: MutableList<String>): String? {
        logOutputCapabilities(device)
        val isSystem = soundId.startsWith("system:")
        val synthId = if (isSystem) "siren" else soundId.removePrefix("builtin:")
        if (isSystem && attempt(failures, "MediaPlayer(device sound)") { startMediaPlayer(null, Uri.parse(soundId.removePrefix("system:")), device) })
            return "MediaPlayer (device sound)"
        for (cfg in buildCfgs(device)) {
            if (attempt(failures, "AudioTrack ${cfg.rate} Hz ${if (cfg.channels == 2) "stereo" else "mono"}") { startStreamTrack(synthId, cfg, device) })
                return "AudioTrack ${cfg.rate} Hz ${if (cfg.channels == 2) "stereo" else "mono"}"
        }
        if (attempt(failures, "MediaPlayer(generated WAV)") { startMediaPlayer(wavFile(synthId), null, device) }) return "MediaPlayer (generated WAV)"
        if (attempt(failures, "System alarm ringtone") { startRingtone() }) return "System alarm tone (routing not controllable)"
        return null
    }

    /** Rates the output actually reports first; AudioTrack MODE_STREAM with default flags is what music players use on Bluetooth. */
    private fun buildCfgs(device: AudioDeviceInfo?): List<Cfg> {
        val native = try { AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_ALARM) } catch (_: Exception) { 48000 }
        var rates = listOf(native, 48000, 44100).distinct()
        val supported = device?.sampleRates?.toList().orEmpty()
        if (supported.isNotEmpty()) {
            val ok = rates.filter { it in supported }
            DiagLog.log("AUDIO", "target ${device?.let { AudioMonitor.describe(it) }} reports sample rates $supported; usable from our list: $ok")
            rates = ok.ifEmpty { supported.filter { it in 8000..192000 }.take(2) }
        }
        return rates.flatMap { listOf(Cfg(it, 2), Cfg(it, 1)) }.take(5)
    }

    private fun startStreamTrack(synthId: String, cfg: Cfg, device: AudioDeviceInfo?) {
        val mask = if (cfg.channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val min = AudioTrack.getMinBufferSize(cfg.rate, mask, AudioFormat.ENCODING_PCM_16BIT)
        DiagLog.log("AUDIO", "AudioTrack attempt: rate=${cfg.rate} channels=${cfg.channels} mask=$mask encoding=PCM_16BIT mode=STREAM usage=ALARM minBuffer=$min bufferUsed=${min * 4}")
        if (min <= 0) throw IllegalStateException("getMinBufferSize returned $min: this rate/channel configuration is not supported")
        val pcm = SoundSynth.build(synthId, cfg.rate, cfg.channels)
        val t = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(cfg.rate).setChannelMask(mask).build())
            .setBufferSizeInBytes(min * 4)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        if (t.state != AudioTrack.STATE_INITIALIZED) throw IllegalStateException("AudioTrack state=${t.state} (0 = uninitialised) after build")
        t.setVolume(1f)
        val accepted = t.setPreferredDevice(device)
        DiagLog.log("AUDIO", "AudioTrack created: state=${t.state} bufferFrames=${t.bufferSizeInFrames} preferredDeviceAccepted=$accepted")
        t.play()
        if (t.playState != AudioTrack.PLAYSTATE_PLAYING) throw IllegalStateException("AudioTrack playState=${t.playState} after play()")
        writer = LoopWriter(t, pcm).also { it.start() }
    }

    private fun startMediaPlayer(file: File?, uri: Uri?, device: AudioDeviceInfo?) {
        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(attrs)
        if (file != null) mp.setDataSource(file.absolutePath) else mp.setDataSource(ctx, uri!!)
        mp.isLooping = true
        mp.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK)
        mp.setOnErrorListener { _, what, extra ->
            DiagLog.log("ERROR", "MediaPlayer error what=$what extra=$extra")
            status.value = status.value.copy(error = "Media player error ($what/$extra)", playbackOk = false)
            true
        }
        mp.prepare()
        DiagLog.log("AUDIO", "MediaPlayer decoded source: duration=${mp.duration} ms")
        if (mp.duration <= 0) throw IllegalStateException("source decoded with duration ${mp.duration}")
        val accepted = mp.setPreferredDevice(device)
        DiagLog.log("AUDIO", "MediaPlayer preferredDeviceAccepted=$accepted")
        mp.start()
        if (!mp.isPlaying) throw IllegalStateException("MediaPlayer did not enter the playing state")
    }

    private fun startRingtone() {
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: throw IllegalStateException("no default alarm or ringtone sound on this device")
        val r = RingtoneManager.getRingtone(ctx, uri) ?: throw IllegalStateException("ringtone could not be created")
        ringtone = r
        r.audioAttributes = attrs
        r.isLooping = true
        r.volume = 1f
        r.play()
        if (!r.isPlaying) throw IllegalStateException("ringtone did not start")
    }

    private fun wavFile(id: String): File {
        val f = File(ctx.cacheDir, "alarm_$id.wav")
        if (!f.exists() || f.length() < 1000) {
            val rate = 44100
            val pcm = SoundSynth.build(id, rate, 1)
            val bb = ByteBuffer.allocate(44 + pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("RIFF".toByteArray()); bb.putInt(36 + pcm.size * 2); bb.put("WAVE".toByteArray())
            bb.put("fmt ".toByteArray()); bb.putInt(16); bb.putShort(1); bb.putShort(1); bb.putInt(rate); bb.putInt(rate * 2); bb.putShort(2); bb.putShort(16)
            bb.put("data".toByteArray()); bb.putInt(pcm.size * 2)
            pcm.forEach { bb.putShort(it) }
            f.writeBytes(bb.array())
        }
        return f
    }

    private fun releasePlayers() {
        writer?.running = false
        try { track?.stop() } catch (_: Exception) {}
        try { writer?.join(300) } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        track = null; writer = null
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
        try { ringtone?.stop() } catch (_: Exception) {}
        ringtone = null
    }

    private fun logOutputCapabilities(target: AudioDeviceInfo?) {
        try {
            DiagLog.log("AUDIO", "mixer native rate=${am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)} Hz, alarm-stream native rate=${AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_ALARM)} Hz; target=${target?.let { AudioMonitor.describe(it) } ?: "system default"}")
            outputs().forEach { d ->
                DiagLog.log("AUDIO", "output ${AudioMonitor.describe(d)} type=${d.type} rates=${d.sampleRates.toList()} channelCounts=${d.channelCounts.toList()} channelMasks=${d.channelMasks.toList()} encodings=${d.encodings.toList()}")
            }
        } catch (e: Exception) { DiagLog.log("ERROR", "could not read output capabilities: $e") }
    }

    // ---------- routing ----------

    private fun outputs(): List<AudioDeviceInfo> = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

    /**
     * Never targets Bluetooth SCO (call audio): it is a narrow voice link that carries nothing when no call is active,
     * so an alarm sent there is silent. Headphones means wired / USB / Bluetooth media (A2DP) / LE audio.
     */
    private fun chooseDevice(pref: AudioOutputPref): Triple<AudioDeviceInfo?, String, String> {
        val devs = outputs()
        val speaker = devs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        return when (pref) {
            AudioOutputPref.AUTOMATIC -> Triple(null, "Automatic (system decides)", "")
            AudioOutputPref.SPEAKER -> Triple(speaker, "Phone speaker", if (speaker == null) "No built-in speaker device found." else "")
            AudioOutputPref.HEADPHONES -> {
                val hp = AudioMonitor.pickAlarmHeadphone(devs)
                if (hp != null) Triple(hp, "Headphones", "")
                else {
                    val scoOnly = devs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                    Triple(speaker, "Headphones",
                        if (scoOnly) "Only Bluetooth call audio is connected, which is not used for alarms; using the phone speaker."
                        else "No headphones connected; using the phone speaker.")
                }
            }
        }
    }

    private fun verifyRoute(requested: String, device: AudioDeviceInfo?, preNote: String, fallback: Boolean) {
        val routed: AudioDeviceInfo? = synchronized(this) {
            try { track?.routedDevice ?: player?.routedDevice } catch (_: Exception) { null }
        }
        val actual = routed?.let { AudioMonitor.describe(it) }
        val confirmed = routed != null && (device == null || routed.type == device.type)
        val note = (when {
            !isPlaying -> "Playback ended before routing could be checked."
            routed == null -> "Android did not report the active output; routing could not be confirmed."
            device != null && routed.type != device.type -> "Requested $requested but Android routed audio to $actual. Forced routing was not honoured on this device."
            device != null -> "Route confirmed: $actual."
            else -> "The system chose: $actual."
        } + " " + preNote).trim()
        DiagLog.log("ALARM", "route check: requested=$requested actual=$actual confirmed=$confirmed playing=$isPlaying fallback=$fallback")
        status.value = status.value.copy(
            requested = requested, actual = actual, confirmed = confirmed && isPlaying, note = note,
            fallbackAttempted = fallback, fallbackSucceeded = fallback && confirmed && isPlaying, at = System.currentTimeMillis(),
        )
        if (isPlaying && routed?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
            DiagLog.log("ALARM", "routed to Bluetooth call audio (SCO) - inaudible for alarms; switching to speaker")
            fallbackToSpeaker("Bluetooth call audio")
        }
    }

    /** Progress check: are frames/time actually advancing? This proves the engine is consuming audio, not that it is audible. */
    private fun progress(): Long? = try { track?.playbackHeadPosition?.toLong() ?: player?.currentPosition?.toLong() ?: ringtone?.let { if (it.isPlaying) 1L else 0L } } catch (_: Exception) { null }

    private fun scheduleProbe() {
        probeBase = progress()
        main.postDelayed({ finishProbe() }, 900)
    }

    @Synchronized
    private fun finishProbe() {
        if (!isPlaying) return
        val now = progress()
        val base = probeBase
        val t = track; val p = player
        val (ok, text) = when {
            t != null && t.playState != AudioTrack.PLAYSTATE_PLAYING -> false to "STALLED: the audio track is not in the playing state."
            p != null && !p.isPlaying -> false to "STALLED: the media player stopped by itself."
            ringtone != null -> (ringtone?.isPlaying == true) to (if (ringtone?.isPlaying == true) "System alarm tone is playing (its output cannot be inspected)." else "STALLED: the system ringtone stopped.")
            now == null || base == null -> null to "Playback running; progress could not be read."
            now == base -> false to "STALLED: no audio frames were consumed in the last second."
            else -> true to "Android is consuming the audio. It cannot tell us whether it is audible — if you hear nothing, check the route and alarm volume."
        }
        val vol = volumeText()
        val silentVolume = try { am.getStreamVolume(AudioManager.STREAM_ALARM) == 0 } catch (_: Exception) { false }
        DiagLog.log("ALARM", "playback probe: ok=$ok base=$base now=$now | $vol")
        status.value = status.value.copy(
            playback = if (silentVolume) "Alarm volume is 0 — nothing will be heard." else "Via $currentMethod. $text",
            playbackOk = if (silentVolume) false else ok, volume = vol,
        )
    }

    /** Called when the output disappears or resolves to call audio during playback: try the built-in speaker, then verify honestly. */
    @Synchronized
    fun fallbackToSpeaker(lostDevice: String) {
        if (!isPlaying) return
        val speaker = outputs().firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        if (speaker == null) {
            status.value = status.value.copy(requested = "Phone speaker", actual = null, confirmed = false,
                note = "$lostDevice unavailable; no built-in speaker device available to switch to.",
                fallbackAttempted = true, fallbackSucceeded = false, at = System.currentTimeMillis())
            return
        }
        val accepted = try { (track?.setPreferredDevice(speaker) ?: player?.setPreferredDevice(speaker)) ?: false } catch (_: Exception) { false }
        DiagLog.log("ALARM", "speaker fallback requested after $lostDevice: accepted=$accepted")
        main.postDelayed({
            applyAlarmVolume("after fallback")
            val routed = synchronized(this) { try { track?.routedDevice ?: player?.routedDevice } catch (_: Exception) { null } }
            val ok = routed?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER && isPlaying
            DiagLog.log("ALARM", "speaker fallback result: routed=${routed?.let { AudioMonitor.describe(it) }} confirmed=$ok")
            status.value = status.value.copy(
                requested = "Phone speaker (fallback: $lostDevice)", actual = routed?.let { AudioMonitor.describe(it) }, confirmed = ok,
                note = if (ok) "Fallback confirmed: audio is now routed to the phone speaker."
                else if (!accepted) "The system rejected the request to switch to the phone speaker."
                else "Switch requested, but Android did not confirm the phone speaker.",
                fallbackAttempted = true, fallbackSucceeded = ok, at = System.currentTimeMillis(),
            )
            scheduleProbe()
        }, 500)
    }
}
