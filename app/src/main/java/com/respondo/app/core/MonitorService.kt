package com.respondo.app.core

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.respondo.app.RespondoApp
import com.respondo.app.data.Phase
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * Foreground service that exists only while a session exists. Deadlines come from AlarmManager (event-driven);
 * the optional safety-net tick runs only in Standard battery mode.
 */
class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as RespondoApp
        val engine = app.engine
        val n = Notifier.foreground(this, engine.state.value)
        if (Build.VERSION.SDK_INT >= 34) startForeground(Notifier.ID_FG, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(Notifier.ID_FG, n)

        if (job == null) {
            val modeFlow = engine.settingsRepo.flow.map { it.batteryMode }.distinctUntilChanged()
            job = scope.launch {
                launch {
                    combine(engine.state, modeFlow) { s, m -> s to m }
                        .distinctUntilChangedBy { (s, m) -> Triple(s.phase, s.endWall, m) }   // re-post only when something visible changes
                        .collect { (s, m) ->
                            if (s.phase == Phase.IDLE) {
                                stopForeground(STOP_FOREGROUND_REMOVE)
                                stopSelf()
                            } else {
                                getSystemService(NotificationManager::class.java).notify(Notifier.ID_FG, Notifier.foreground(this@MonitorService, s, m))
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

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
