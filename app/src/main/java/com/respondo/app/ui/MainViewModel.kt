package com.respondo.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.respondo.app.RespondoApp
import com.respondo.app.data.AppSettings
import com.respondo.app.data.EventEntity
import com.respondo.app.data.Mode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val a = app as RespondoApp
    val session = a.engine.state
    val settings: StateFlow<AppSettings> = a.engine.settingsRepo.flow.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val events: StateFlow<List<EventEntity>> = a.engine.dao.observe().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val outputs = a.audioMonitor.outputs
    val audioEvents = a.audioMonitor.events
    val route = a.alarm.status
    val focus = a.alarm.focus
    val previewing = a.alarm.playingFlow

    fun start() = viewModelScope.launch { a.engine.start(settings.value.mode) }
    fun pause() = viewModelScope.launch { a.engine.pause() }
    fun resume() = viewModelScope.launch { a.engine.resume() }
    fun reset() = viewModelScope.launch { a.engine.reset() }
    fun stop() = viewModelScope.launch { a.engine.stop() }
    fun acknowledge() = viewModelScope.launch { a.engine.acknowledge() }
    fun dismissAlarm() = viewModelScope.launch { a.engine.dismissAlarm() }
    fun clearHistory() = viewModelScope.launch { a.engine.dao.clear() }

    fun edit(transform: (AppSettings) -> AppSettings) = viewModelScope.launch { a.engine.settingsRepo.edit(transform) }
    fun setMode(m: Mode) = edit { it.copy(mode = m) }

    fun preview(soundId: String) { a.alarm.preview(settings.value, soundId) }
    fun testAlarm() { a.alarm.test(settings.value) }
    fun stopPreview() { if (!a.alarm.isAlarmPlaying) a.alarm.stop() }
}
