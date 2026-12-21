package com.respondo.app.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.respondo.app.RespondoApp
import kotlinx.coroutines.launch

private fun BroadcastReceiver.runAsync(ctx: Context, block: suspend (RespondoApp) -> Unit) {
    val app = ctx.applicationContext as RespondoApp
    val pending = goAsync()
    app.appScope.launch {
        try { block(app) } finally { pending.finish() }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Scheduler.ACTION) return
        val seq = intent.getLongExtra("seq", -1)
        runAsync(ctx) { app ->
            app.engine.onDeadline(seq)
            app.engine.ensureServiceIfActive()
        }
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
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
        runAsync(ctx) { app -> app.engine.restoreAfterRestart() }
    }
}
