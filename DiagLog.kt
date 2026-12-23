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
}
