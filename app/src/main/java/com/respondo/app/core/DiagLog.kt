package com.respondo.app.core

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Timestamped diagnostic log, kept on-device only (files/diag.log, capped). Viewable and shareable from Settings. */
object DiagLog {
    private var file: File? = null
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun init(ctx: Context) { file = File(ctx.filesDir, "diag.log") }

    fun hm(ms: Long): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(ms))

    @Synchronized
    fun log(stage: String, msg: String) {
        val line = "${fmt.format(Date())} $stage: $msg"
        Log.i("RESPONDO", line)
        val f = file ?: return
        try {
            f.appendText(line + "\n")
            if (f.length() > 300_000) f.writeText(f.readText().takeLast(150_000).substringAfter('\n'))
        } catch (_: Exception) {}
    }

    @Synchronized
    fun readTail(maxChars: Int): String = try { file?.readText()?.takeLast(maxChars) ?: "" } catch (_: Exception) { "" }

    @Synchronized
    fun clear() { try { file?.writeText("") } catch (_: Exception) {} }

    fun snapshot(ctx: Context, why: String) {
        val pm = ctx.getSystemService(PowerManager::class.java)
        val bucket = try { ctx.getSystemService(android.app.usage.UsageStatsManager::class.java).appStandbyBucket } catch (_: Exception) { -1 }
        log("ENV", "$why | ${Build.MANUFACTURER} ${Build.MODEL} Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | " +
            "notifications=${NotificationManagerCompat.from(ctx).areNotificationsEnabled()} exactAlarms=${Scheduler.canScheduleExact(ctx)} " +
            "batteryUnrestricted=${pm.isIgnoringBatteryOptimizations(ctx.packageName)} dozing=${pm.isDeviceIdleMode} batterySaver=${pm.isPowerSaveMode} standbyBucket=$bucket (10 active, 20 working set, 30 frequent, 40 rare, 45 restricted)")
    }

    /**
     * Native AudioTrack/AudioFlinger/MediaPlayer errors go to logcat, not to Kotlin exceptions. Those lines come from this app's own
     * process, which an app is allowed to read, so copy the relevant ones into this log.
     */
    fun captureAudioLogcat(reason: String) {
        Thread {
            try {
                val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", "500"))
                val lines = p.inputStream.bufferedReader().readLines()
                p.waitFor()
                val keys = listOf("AudioTrack", "AudioFlinger", "AudioSystem", "AudioPolicy", "MediaPlayer", "A2dp", "Bluetooth", "AudioAttributes")
                val rel = lines.filter { l -> keys.any { l.contains(it, ignoreCase = true) } }.takeLast(40)
                log("LOGCAT", "$reason - ${rel.size} audio-related lines from this app's own log:\n" + rel.joinToString("\n"))
            } catch (e: Exception) {
                log("LOGCAT", "could not read logcat: $e")
            }
        }.start()
    }
}
