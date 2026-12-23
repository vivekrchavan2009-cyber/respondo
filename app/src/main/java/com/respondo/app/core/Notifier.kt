package com.respondo.app.core

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import com.respondo.app.MainActivity
import com.respondo.app.R
import com.respondo.app.data.BatteryMode
import com.respondo.app.data.Phase
import com.respondo.app.data.SessionState

object Notifier {
    const val CH_MONITOR = "monitor"
    const val CH_CHECKIN = "checkin"
    const val CH_CHECKIN_QUIET = "checkin_quiet"
    const val CH_ALARM = "alarm_v2"
    const val ID_FG = 1
    const val ID_CHECKIN = 2
    const val ID_ALARM = 3
    const val ACTION_ACK = "com.respondo.app.ACK"
    const val ACTION_DISMISS = "com.respondo.app.DISMISS"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_MONITOR, "Monitoring status", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Persistent notification while a monitoring session is running"; setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_CHECKIN, "Check-in requests", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Asks you to confirm that you are okay"
        })
        nm.createNotificationChannel(NotificationChannel(CH_CHECKIN_QUIET, "Check-in requests (silent)", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Check-in requests without a notification sound"; setSound(null, null)
        })
        nm.deleteNotificationChannel("alarm")   // old silent channel; channel sound cannot be changed after creation
        nm.createNotificationChannel(NotificationChannel(CH_ALARM, "Alarm", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Shown while the alarm is active. Plays the system alarm tone once as a backup to the app's own looping alarm."
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            enableVibration(true); lockscreenVisibility = Notification.VISIBILITY_PUBLIC; setBypassDnd(true)
        })
    }

    private fun openApp(ctx: Context): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("alert", true)
        return PendingIntent.getActivity(ctx, 10, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun action(ctx: Context, act: String, code: Int): PendingIntent {
        val i = Intent(ctx, ActionReceiver::class.java).setAction(act)
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun foreground(ctx: Context, s: SessionState, mode: BatteryMode = BatteryMode.BALANCED): Notification {
        val fmt = java.text.SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm:ss" else "hh:mm:ss a", java.util.Locale.getDefault())
        val at = fmt.format(java.util.Date(s.endWall))
        val active = s.phase == Phase.MONITORING || s.phase == Phase.GRACE || s.phase == Phase.ALARM
        val overdue = active && s.remainingMs() <= 0
        val live = mode.liveCounterNotification && active && !overdue
        val (title, text) = if (overdue) {
            "Waiting for scheduled event" to "Was due at $at. Android has not delivered it yet — open RESPONDO."
        } else when (s.phase) {
            Phase.MONITORING -> "Monitoring active" to "Next check-in at $at"
            Phase.GRACE -> "Check-in required" to "Tap I'M OKAY before the alarm at $at"
            Phase.ALARM -> "ALARM ACTIVE" to "Alarm auto-stops at $at"
            Phase.PAUSED -> "Monitoring paused" to "Open RESPONDO to resume"
            Phase.IDLE -> "RESPONDO" to "Idle"
        }
        val b = NotificationCompat.Builder(ctx, CH_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_respondo)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(openApp(ctx))
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (live) b.setShowWhen(true).setWhen(s.endWall).setUsesChronometer(true).setChronometerCountDown(true)
        else b.setShowWhen(false)
        if (s.phase == Phase.GRACE) b.addAction(0, "I'M OKAY", action(ctx, ACTION_ACK, 20))
        if (s.phase == Phase.ALARM) b.addAction(0, "DISMISS", action(ctx, ACTION_DISMISS, 21))
        return b.build()
    }

    fun showCheckIn(ctx: Context, graceMs: Long, withSound: Boolean) {
        val n = NotificationCompat.Builder(ctx, if (withSound) CH_CHECKIN else CH_CHECKIN_QUIET)
            .setSmallIcon(R.drawable.ic_stat_respondo)
            .setContentTitle("Are you okay?")
            .setContentText("Confirm now or the alarm will start when the grace period ends.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(false).setOngoing(true)
            .setTimeoutAfter(graceMs)
            .setContentIntent(openApp(ctx))
            .setFullScreenIntent(openApp(ctx), true)
            .addAction(0, "I'M OKAY", action(ctx, ACTION_ACK, 20))
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(ID_CHECKIN, n)
    }

    fun showAlarm(ctx: Context) {
        val n = NotificationCompat.Builder(ctx, CH_ALARM)
            .setSmallIcon(R.drawable.ic_stat_respondo)
            .setContentTitle("RESPONDO ALARM")
            .setContentText("A check-in was missed. Tap to open and dismiss.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(openApp(ctx))
            .setFullScreenIntent(openApp(ctx), true)
            .addAction(0, "DISMISS", action(ctx, ACTION_DISMISS, 21))
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(ID_ALARM, n)
    }

    fun cancel(ctx: Context, id: Int) = ctx.getSystemService(NotificationManager::class.java).cancel(id)
}
