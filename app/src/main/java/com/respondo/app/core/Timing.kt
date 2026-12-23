package com.respondo.app.core

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.respondo.app.data.Phase
import com.respondo.app.data.SessionState
import java.util.Locale

/**
 * Time handling: within one boot we count down against elapsedRealtime (immune to wall-clock edits);
 * after a reboot elapsedRealtime restarts, so we fall back to the stored wall-clock deadline.
 */
object Timing {
    @Volatile var boot: Int = -1
    fun init(ctx: Context) { boot = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1) }
    fun elapsed(): Long = SystemClock.elapsedRealtime()
    fun wall(): Long = System.currentTimeMillis()
}

fun SessionState.remainingMs(): Long {
    val r = when (phase) {
        Phase.IDLE -> 0L
        Phase.PAUSED -> pausedRemainingMs
        else -> if (Timing.boot != -1 && bootCount == Timing.boot) endElapsed - Timing.elapsed() else endWall - Timing.wall()
    }
    return r.coerceAtLeast(0L)
}

fun formatCountdown(ms: Long): String {
    val total = (ms + 999) / 1000
    val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
}

fun humanDuration(ms: Long): String {
    val mins = ms / 60_000
    return when {
        mins < 1 -> "${ms / 1000}s"
        mins < 60 -> "${mins} min"
        else -> "${mins / 60} h ${mins % 60} min"
    }
}
