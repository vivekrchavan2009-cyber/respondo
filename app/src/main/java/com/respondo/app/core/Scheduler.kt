package com.respondo.app.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.respondo.app.MainActivity

object Scheduler {
    const val ACTION = "com.respondo.app.DEADLINE"
    const val ACTION_SELFTEST = "com.respondo.app.SELFTEST"

    private fun pi(ctx: Context, seq: Long): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java).setAction(ACTION).putExtra("seq", seq)
        return PendingIntent.getBroadcast(ctx, 1001, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun canScheduleExact(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }

    /**
     * Preferred: setAlarmClock(). It is the alarm type Android exempts from Doze deferral and from the
     * "once per ~9 minutes" limit that applies to setExactAndAllowWhileIdle. It needs exact-alarm permission
     * (USE_EXACT_ALARM is auto-granted on Android 13+). Without it we can only use an inexact alarm, which Doze may delay
     * by minutes or hours — that case is logged loudly.
     */
    private fun arm(ctx: Context, triggerElapsed: Long, p: PendingIntent, label: String) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val delay = triggerElapsed - Timing.elapsed()
        val triggerWall = Timing.wall() + delay
        run {
            try {
                val show = PendingIntent.getActivity(
                    ctx, 11, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerWall, show), p)
                DiagLog.log("SCHED", "$label armed with setAlarmClock for ${DiagLog.hm(triggerWall)} (in ${delay / 1000}s); exactAlarmPermission=${canScheduleExact(ctx)}")
                return
            } catch (e: SecurityException) {
                DiagLog.log("SCHED", "$label setAlarmClock refused: ${e.message}")
            }
        }
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerElapsed, p)
        DiagLog.log("SCHED", "WARNING $label armed INEXACT for ~${DiagLog.hm(triggerWall)} (in ${delay / 1000}s): exact alarms are NOT permitted, so Android may delay it by minutes or hours in Doze")
    }

    fun schedule(ctx: Context, seq: Long, triggerElapsed: Long) = arm(ctx, triggerElapsed, pi(ctx, seq), "deadline seq=$seq")

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val p = pi(ctx, 0)
        am.cancel(p)
        p.cancel()
        DiagLog.log("SCHED", "pending deadline cancelled")
    }

    /** Delivery test: schedules a harmless alarm that only writes to the diagnostic log when it arrives. */
    fun scheduleSelfTest(ctx: Context, delayMs: Long) {
        val planned = Timing.wall() + delayMs
        val i = Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_SELFTEST).putExtra("planned", planned)
        val p = PendingIntent.getBroadcast(ctx, 1002, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        arm(ctx, Timing.elapsed() + delayMs, p, "self-test")
    }
}
