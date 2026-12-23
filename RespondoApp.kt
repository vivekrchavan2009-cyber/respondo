package com.respondo.app

import android.app.Application
import com.respondo.app.audio.AlarmController
import com.respondo.app.audio.AudioMonitor
import com.respondo.app.core.DiagLog
import com.respondo.app.core.MonitorEngine
import com.respondo.app.core.Notifier
import com.respondo.app.core.Timing
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class RespondoApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> DiagLog.log("ERROR", "uncaught coroutine exception: ${e.stackTraceToString().take(1500)}") })
    lateinit var alarm: AlarmController
    lateinit var engine: MonitorEngine
    lateinit var audioMonitor: AudioMonitor

    override fun onCreate() {
        super.onCreate()
        Timing.init(this)
        DiagLog.init(this)
        DiagLog.log("APP", "process started pid=${android.os.Process.myPid()}")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            DiagLog.log("FATAL", "crash on thread ${t.name}: ${e.stackTraceToString().take(1500)}")
            previous?.uncaughtException(t, e)
        }
        Notifier.createChannels(this)
        alarm = AlarmController(this)
        engine = MonitorEngine(this, appScope, alarm)
        audioMonitor = AudioMonitor(this, alarm)
        DiagLog.snapshot(this, "app start")
        engine.state.value.let { DiagLog.log("APP", "restored state phase=${it.phase} seq=${it.seq} deadline=${DiagLog.hm(it.endWall)}") }
        // Event-driven: emits only when the phase or battery mode changes.
        appScope.launch {
            combine(engine.state.map { it.phase }.distinctUntilChanged(), engine.settingsRepo.flow.map { it.batteryMode }.distinctUntilChanged()) { p, m -> p to m }
                .collect { (p, m) -> audioMonitor.update(phase = p, mode = m) }
        }
    }
}
