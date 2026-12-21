package com.respondo.app.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.sessionDs by preferencesDataStore("session")
private val Context.settingsDs by preferencesDataStore("settings")

private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
    runCatching { enumValueOf<T>(this ?: "") }.getOrDefault(default)

class SessionStore(private val ctx: Context) {
    private object K {
        val phase = stringPreferencesKey("phase"); val mode = stringPreferencesKey("mode")
        val seq = longPreferencesKey("seq"); val sid = longPreferencesKey("sid")
        val started = longPreferencesKey("started"); val interval = longPreferencesKey("interval")
        val grace = longPreferencesKey("grace"); val alarm = longPreferencesKey("alarm")
        val boot = intPreferencesKey("boot"); val endE = longPreferencesKey("endE")
        val endW = longPreferencesKey("endW"); val paused = longPreferencesKey("paused")
        val ok = intPreferencesKey("ok"); val missed = intPreferencesKey("missed")
    }

    suspend fun load(): SessionState {
        val p = ctx.sessionDs.data.first()
        return SessionState(
            phase = p[K.phase].toEnum(Phase.IDLE), mode = p[K.mode].toEnum(Mode.GENERAL),
            seq = p[K.seq] ?: 0, sessionId = p[K.sid] ?: 0, startedAtWall = p[K.started] ?: 0,
            intervalMs = p[K.interval] ?: 0, graceMs = p[K.grace] ?: 0, alarmMs = p[K.alarm] ?: 0,
            bootCount = p[K.boot] ?: -1, endElapsed = p[K.endE] ?: 0, endWall = p[K.endW] ?: 0,
            pausedRemainingMs = p[K.paused] ?: 0, checkInsOk = p[K.ok] ?: 0, missed = p[K.missed] ?: 0,
        )
    }

    suspend fun save(s: SessionState) {
        ctx.sessionDs.edit { p ->
            p[K.phase] = s.phase.name; p[K.mode] = s.mode.name; p[K.seq] = s.seq; p[K.sid] = s.sessionId
            p[K.started] = s.startedAtWall; p[K.interval] = s.intervalMs; p[K.grace] = s.graceMs
            p[K.alarm] = s.alarmMs; p[K.boot] = s.bootCount; p[K.endE] = s.endElapsed
            p[K.endW] = s.endWall; p[K.paused] = s.pausedRemainingMs; p[K.ok] = s.checkInsOk; p[K.missed] = s.missed
        }
    }
}

class SettingsRepository(private val ctx: Context) {
    private object K {
        val mode = stringPreferencesKey("mode"); val gi = intPreferencesKey("gi"); val gg = intPreferencesKey("gg")
        val si = intPreferencesKey("si"); val sg = intPreferencesKey("sg"); val ad = intPreferencesKey("ad")
        val vol = floatPreferencesKey("vol"); val sound = stringPreferencesKey("sound")
        val out = stringPreferencesKey("out"); val vib = booleanPreferencesKey("vib")
        val clock = stringPreferencesKey("clock"); val theme = stringPreferencesKey("theme")
        val cis = booleanPreferencesKey("cis"); val ce = booleanPreferencesKey("ce")
        val cc = booleanPreferencesKey("cc"); val cn = stringPreferencesKey("cn"); val cnum = stringPreferencesKey("cnum"); val bm = stringPreferencesKey("bm")
    }

    private fun Preferences.toSettings() = AppSettings(
        mode = this[K.mode].toEnum(Mode.GENERAL),
        generalIntervalMin = this[K.gi] ?: 30, generalGraceSec = this[K.gg] ?: 180,
        sleepIntervalMin = this[K.si] ?: 120, sleepGraceSec = this[K.sg] ?: 300,
        alarmDurationSec = this[K.ad] ?: 120, alarmVolume = this[K.vol] ?: 0.8f,
        soundId = this[K.sound] ?: "builtin:siren", outputPref = this[K.out].toEnum(AudioOutputPref.AUTOMATIC),
        vibration = this[K.vib] ?: true, clock = this[K.clock].toEnum(ClockFormat.H24),
        theme = this[K.theme].toEnum(AppTheme.CYAN), checkInSound = this[K.cis] ?: true,
        contactEnabled = this[K.ce] ?: false, contactConsent = this[K.cc] ?: false,
        contactName = this[K.cn] ?: "", contactNumber = this[K.cnum] ?: "",
        batteryMode = this[K.bm].toEnum(BatteryMode.BALANCED),
    )

    val flow: Flow<AppSettings> = ctx.settingsDs.data.map { it.toSettings() }
    suspend fun current(): AppSettings = flow.first()

    suspend fun edit(transform: (AppSettings) -> AppSettings) {
        ctx.settingsDs.edit { p ->
            val n = transform(p.toSettings())
            p[K.mode] = n.mode.name; p[K.gi] = n.generalIntervalMin; p[K.gg] = n.generalGraceSec
            p[K.si] = n.sleepIntervalMin; p[K.sg] = n.sleepGraceSec; p[K.ad] = n.alarmDurationSec
            p[K.vol] = n.alarmVolume; p[K.sound] = n.soundId; p[K.out] = n.outputPref.name
            p[K.vib] = n.vibration; p[K.clock] = n.clock.name; p[K.theme] = n.theme.name
            p[K.cis] = n.checkInSound; p[K.ce] = n.contactEnabled; p[K.cc] = n.contactConsent
            p[K.cn] = n.contactName; p[K.cnum] = n.contactNumber; p[K.bm] = n.batteryMode.name
        }
    }
}
