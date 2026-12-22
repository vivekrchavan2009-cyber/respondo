package com.respondo.app.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.respondo.app.RespondoApp
import kotlinx.coroutines.launch

private fun BroadcastReceiver.runAsync(ctx: Context, block: suspend (RespondoApp) -> Unit) {
    val app = ctx.applicationContext as RespondoApp
    val pending = goAsync()
    app.appScope.launch {
        try { block(app) } catch (e: Exception) { DiagLog.log("ERROR", "receiver block failed: ${e}") } finally { pending.finish() }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pm = ctx.getSystemService(PowerManager::class.java)
        when (intent.action) {
            Scheduler.ACTION_SELFTEST -> {
                val planned = intent.getLongExtra("planned", 0L)
                DiagLog.log("SELFTEST", "delivery test fired at ${DiagLog.hm(Timing.wall())}, planned ${DiagLog.hm(planned)}, late by ${(Timing.wall() - planned) / 1000}s; dozing=${pm.isDeviceIdleMode} saver=${pm.isPowerSaveMode}")
            }
            Scheduler.ACTION -> {
                val seq = intent.getLongExtra("seq", -1)
                DiagLog.log("RECV", "deadline broadcast received seq=$seq dozing=${pm.isDeviceIdleMode} saver=${pm.isPowerSaveMode}")
                runAsync(ctx) { app ->
                    app.engine.onDeadline(seq)
                    app.engine.ensureServiceIfActive()
                }
            }
        }
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        DiagLog.log("RECV", "notification action ${intent.action}")
        runAsync(ctx) { app ->
            when (intent.action) {
                Notifier.ACTION_ACK -> app.engine.acknowledge()
                Notifier.ACTION_DISMISS -> app.engine.dismissAlarm()
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        DiagLog.log("RECV", "${intent.action} received; restoring session")
        runAsync(ctx) { app -> app.engine.restoreAfterRestart() }
    }
}
