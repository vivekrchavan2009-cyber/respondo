package com.respondo.app.core

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import com.respondo.app.RespondoApp
import com.respondo.app.data.BatteryMode
import com.respondo.app.data.Phase
import com.respondo.app.data.SessionState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * Foreground service that exists only while a session exists. Deadlines are delivered by AlarmManager.
 * Extra in-process safety nets (neither is polling): one watchdog timer set for the current deadline, and a check
 * whenever the screen turns on. Neither can fire while the CPU is in deep sleep; the AlarmManager alarm does that job.
 */
class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private var job: Job? = null
    private lateinit var engine: MonitorEngine
    private var lastMode = BatteryMode.BALANCED

    private val watchdog = Runnable {
        val s = engine.state.value
        DiagLog.log("SERVICE", "watchdog fired in-process (phase=${s.phase}, remaining=${s.remainingMs()}ms); checking deadline")
        engine.tick()
        repost(s)
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            DiagLog.log("SERVICE", "${i.action} received; checking for overdue deadlines")
            engine.tick()
            repost(engine.state.value)
        }
    }

    private fun repost(s: SessionState) {
        if (s.phase != Phase.IDLE) getSystemService(NotificationManager::class.java).notify(Notifier.ID_FG, Notifier.foreground(this, s, lastMode))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        engine = (application as RespondoApp).engine
        ContextCompat.registerReceiver(
            this, screenReceiver,
            IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        DiagLog.log("SERVICE", "onCreate")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as RespondoApp
        DiagLog.log("SERVICE", "onStartCommand phase=${engine.state.value.phase}")
        try {
            val n = Notifier.foreground(this, engine.state.value)
            if (Build.VERSION.SDK_INT >= 34) startForeground(Notifier.ID_FG, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(Notifier.ID_FG, n)
            DiagLog.log("SERVICE", "startForeground OK")
        } catch (e: Exception) {
            DiagLog.log("ERROR", "startForeground FAILED: $e")
            stopSelf()
            return START_NOT_STICKY
        }

        if (job == null) {
            val modeFlow = engine.settingsRepo.flow.map { it.batteryMode }.distinctUntilChanged()
            job = scope.launch {
                launch {
                    combine(engine.state, modeFlow) { s, m -> s to m }
                        .distinctUntilChangedBy { (s, m) -> Triple(s.phase, s.endWall, m) }
                        .collect { (s, m) ->
                            lastMode = m
                            handler.removeCallbacks(watchdog)
                            if (s.phase == Phase.IDLE) {
                                DiagLog.log("SERVICE", "session idle; stopping service")
                                stopForeground(STOP_FOREGROUND_REMOVE)
                                stopSelf()
                            } else {
                                repost(s)
                                DiagLog.log("SERVICE", "notification updated phase=${s.phase} deadline=${DiagLog.hm(s.endWall)}")
                                if (s.phase != Phase.PAUSED) handler.postDelayed(watchdog, s.remainingMs() + 1500)
                            }
                        }
                }
                launch {
                    modeFlow.collectLatest { m ->
                        val every = m.backupTickerMs
                        if (every != null) while (isActive) { delay(every); engine.tick() }
                    }
                }
            }
        }
        app.appScope.launch { engine.resumeAlarmIfNeeded() }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        DiagLog.log("SERVICE", "app swiped from recents; service keeps running")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        DiagLog.log("SERVICE", "onDestroy")
        handler.removeCallbacks(watchdog)
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        scope.cancel()
        super.onDestroy()
    }
}
