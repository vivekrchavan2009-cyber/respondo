package com.respondo.app.core

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import androidx.room.Room
import com.respondo.app.audio.AlarmController
import com.respondo.app.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The monitoring state machine. All transitions run under one mutex, are persisted, and bump [SessionState.seq]
 * so any previously scheduled alarm or late tick is recognised as stale and ignored.
 *
 *  IDLE -> MONITORING -> GRACE -> ALARM -> MONITORING (after dismiss / timeout)
 *  MONITORING <-> PAUSED;   GRACE --acknowledge--> MONITORING;   any --stop--> IDLE
 */
class MonitorEngine(
    private val app: Application,
    private val scope: CoroutineScope,
    private val alarm: AlarmController,
) {
    private val store = SessionStore(app)
    val settingsRepo = SettingsRepository(app)
    private val db = Room.databaseBuilder(app, AppDb::class.java, "respondo.db").build()
    val dao: EventDao = db.events()

    val state = MutableStateFlow(runBlocking { store.load() })
    private val mutex = Mutex()

    private fun SessionState.withDeadline(ms: Long) =
        copy(bootCount = Timing.boot, endElapsed = Timing.elapsed() + ms, endWall = Timing.wall() + ms)

    private suspend fun log(type: EventType, detail: String = "", sid: Long = state.value.sessionId) {
        dao.insert(EventEntity(ts = Timing.wall(), type = type.name, sessionId = sid, detail = detail))
    }

    /** Persist the new state and bring AlarmManager in line with it. */
    private suspend fun commit(s: SessionState) {
        state.value = s
        store.save(s)
        when (s.phase) {
            Phase.MONITORING, Phase.GRACE, Phase.ALARM -> Scheduler.schedule(app, s.seq, s.endElapsed)
            else -> Scheduler.cancel(app)
        }
    }

    fun ensureServiceIfActive() {
        if (state.value.phase != Phase.IDLE) ensureService()
    }

    private fun ensureService() {
        try {
            ContextCompat.startForegroundService(app, Intent(app, MonitorService::class.java))
        } catch (e: Exception) {
            // Background-start restrictions: AlarmManager still delivers deadlines, only the persistent notification is affected.
        }
    }

    // ---------- user actions ----------

    suspend fun start(mode: Mode): Boolean = mutex.withLock {
        val cur = state.value
        if (cur.phase != Phase.IDLE) return@withLock false
        val st = settingsRepo.current()
        val interval = (if (mode == Mode.SLEEP) st.sleepIntervalMin else st.generalIntervalMin) * 60_000L
        val grace = (if (mode == Mode.SLEEP) st.sleepGraceSec else st.generalGraceSec) * 1000L
        val s = SessionState(
            phase = Phase.MONITORING, mode = mode, seq = cur.seq + 1, sessionId = Timing.wall(),
            startedAtWall = Timing.wall(), intervalMs = interval, graceMs = grace, alarmMs = st.alarmDurationSec * 1000L,
        ).withDeadline(interval)
        commit(s)
        log(EventType.SESSION_STARTED, "${mode.label} mode, every ${humanDuration(interval)}, grace ${humanDuration(grace)}")
        ensureService()
        true
    }

    suspend fun pause() = mutex.withLock {
        val s = state.value
        if (s.phase != Phase.MONITORING) return@withLock
        commit(s.copy(phase = Phase.PAUSED, seq = s.seq + 1, pausedRemainingMs = s.remainingMs()))
        log(EventType.SESSION_PAUSED, "${humanDuration(s.remainingMs())} remaining")
    }

    suspend fun resume() = mutex.withLock {
        val s = state.value
        if (s.phase != Phase.PAUSED) return@withLock
        commit(s.copy(phase = Phase.MONITORING, seq = s.seq + 1).withDeadline(s.pausedRemainingMs))
        log(EventType.SESSION_RESUMED)
        ensureService()
    }

    suspend fun reset() = mutex.withLock {
        val s = state.value
        when (s.phase) {
            Phase.MONITORING -> commit(s.copy(seq = s.seq + 1).withDeadline(s.intervalMs))
            Phase.PAUSED -> commit(s.copy(seq = s.seq + 1, pausedRemainingMs = s.intervalMs))
            else -> return@withLock
        }
        log(EventType.SESSION_RESET, "Countdown restarted at ${humanDuration(s.intervalMs)}")
    }

    suspend fun stop() = mutex.withLock {
        val s = state.value
        if (s.phase == Phase.IDLE) return@withLock
        alarm.stop()
        Notifier.cancel(app, Notifier.ID_CHECKIN)
        Notifier.cancel(app, Notifier.ID_ALARM)
        commit(SessionState(seq = s.seq + 1, mode = s.mode))
        log(EventType.SESSION_STOPPED,
            "${s.checkInsOk} check-ins, ${s.missed} missed, ran ${humanDuration(Timing.wall() - s.startedAtWall)}", s.sessionId)
    }

    /** "I'M OKAY". Only valid during the grace period; during an alarm it acts as a dismissal. */
    suspend fun acknowledge() {
        if (state.value.phase == Phase.ALARM) { dismissAlarm(); return }
        mutex.withLock {
            val s = state.value
            if (s.phase != Phase.GRACE) return@withLock
            Notifier.cancel(app, Notifier.ID_CHECKIN)
            commit(s.copy(phase = Phase.MONITORING, seq = s.seq + 1, checkInsOk = s.checkInsOk + 1).withDeadline(s.intervalMs))
            log(EventType.CHECK_IN_OK)
        }
    }

    suspend fun dismissAlarm() = mutex.withLock {
        val s = state.value
        if (s.phase != Phase.ALARM) return@withLock
        alarm.stop()
        Notifier.cancel(app, Notifier.ID_ALARM)
        commit(s.copy(phase = Phase.MONITORING, seq = s.seq + 1).withDeadline(s.intervalMs))
        log(EventType.ALARM_DISMISSED, "Monitoring continues")
    }

    // ---------- deadlines ----------

    /** Called by the service ticker every second as a backup to AlarmManager. */
    fun tick() {
        val s = state.value
        if (s.phase == Phase.MONITORING || s.phase == Phase.GRACE || s.phase == Phase.ALARM) {
            if (s.remainingMs() <= 0) scope.launch { onDeadline(s.seq) }
        }
    }

    suspend fun onDeadline(expectedSeq: Long) {
        mutex.withLock {
            val s = state.value
            if (s.seq != expectedSeq) return@withLock                       // stale schedule or already handled
            if (s.phase != Phase.MONITORING && s.phase != Phase.GRACE && s.phase != Phase.ALARM) return@withLock
            val rem = s.remainingMs()
            if (rem > 1500) { Scheduler.schedule(app, s.seq, Timing.elapsed() + rem); return@withLock }
            val late = if (Timing.boot != -1 && s.bootCount == Timing.boot) Timing.elapsed() - s.endElapsed else 0L
            if (late > 30_000) {
                log(EventType.DELAYED_EVENT, "A ${s.phase.name.lowercase()} deadline was handled ${humanDuration(late)} late. " +
                    "Android battery restrictions (Doze, Battery Saver or manufacturer limits) may be delaying scheduled events.")
            }
            val st = settingsRepo.current()
            when (s.phase) {
                Phase.MONITORING -> {
                    commit(s.copy(phase = Phase.GRACE, seq = s.seq + 1).withDeadline(s.graceMs))
                    log(EventType.CHECK_IN_DUE, "Grace period ${humanDuration(s.graceMs)}")
                    Notifier.showCheckIn(app, s.graceMs, st.checkInSound)
                }
                Phase.GRACE -> {
                    val n = s.copy(phase = Phase.ALARM, seq = s.seq + 1, missed = s.missed + 1).withDeadline(s.alarmMs)
                    commit(n)
                    log(EventType.MISSED_CHECK_IN, "No acknowledgement within the grace period")
                    log(EventType.ALARM_ACTIVATED)
                    Notifier.cancel(app, Notifier.ID_CHECKIN)
                    Notifier.showAlarm(app)
                    alarm.start(st, s.alarmMs)
                    notifyContact(st)
                }
                Phase.ALARM -> {
                    alarm.stop()
                    Notifier.cancel(app, Notifier.ID_ALARM)
                    commit(s.copy(phase = Phase.MONITORING, seq = s.seq + 1).withDeadline(s.intervalMs))
                    log(EventType.ALARM_TIMEOUT, "Alarm stopped automatically; monitoring continues")
                }
                else -> {}
            }
        }
    }

    // ---------- recovery ----------

    /** Boot / app-update recovery. After a real reboot the elapsed-time deadline is meaningless, so wall-clock is used. */
    suspend fun restoreAfterRestart() {
        mutex.withLock {
            val s = state.value
            if (s.phase == Phase.IDLE) return@withLock
            if (s.phase == Phase.PAUSED) { ensureService(); return@withLock }
            if (s.bootCount == Timing.boot && Timing.boot != -1) {      // same boot (app update): just re-arm
                Scheduler.schedule(app, s.seq, s.endElapsed)
                ensureService()
                return@withLock
            }
            val st = settingsRepo.current()
            val rem = s.endWall - Timing.wall()
            log(EventType.REBOOT_RECOVERY, "Device restarted while ${s.phase.name.lowercase()}")
            when {
                s.phase == Phase.MONITORING && rem > 0 -> commit(s.copy(seq = s.seq + 1).withDeadline(rem))
                s.phase == Phase.MONITORING || s.phase == Phase.GRACE -> {
                    // Deadline passed while the phone was off: give a full grace period from now rather than alarming instantly.
                    commit(s.copy(phase = Phase.GRACE, seq = s.seq + 1).withDeadline(s.graceMs))
                    Notifier.showCheckIn(app, s.graceMs, st.checkInSound)
                }
                s.phase == Phase.ALARM -> {
                    commit(s.copy(seq = s.seq + 1).withDeadline(s.alarmMs))
                    Notifier.showAlarm(app)
                    alarm.start(st, s.alarmMs)
                }
            }
            ensureService()
        }
    }

    /** Service (re)start: if the process died during an alarm, bring the sound back. */
    suspend fun resumeAlarmIfNeeded() {
        mutex.withLock {
            val s = state.value
            if (s.phase == Phase.ALARM && !alarm.isPlaying && s.remainingMs() > 0) {
                alarm.start(settingsRepo.current(), s.remainingMs())
            }
        }
    }

    // ---------- trusted contact ----------

    private suspend fun notifyContact(st: AppSettings) {
        if (!st.contactEnabled || !st.contactConsent || st.contactNumber.isBlank()) return
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            log(EventType.CONTACT_FAILED, "SMS permission not granted")
            return
        }
        try {
            val sms = if (Build.VERSION.SDK_INT >= 31) app.getSystemService(SmsManager::class.java)
            else @Suppress("DEPRECATION") SmsManager.getDefault()
            val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            val text = "RESPONDO alert: the person who added you as a trusted contact did not respond to a check-in " +
                "and their alarm sounded at $time. This is an automated message from a personal check-in app, not an emergency service."
            sms.sendMultipartTextMessage(st.contactNumber, null, sms.divideMessage(text), null, null)
            log(EventType.CONTACT_NOTIFIED, "SMS handed to the system for ${st.contactName.ifBlank { st.contactNumber }} (delivery not confirmed)")
        } catch (e: Exception) {
            log(EventType.CONTACT_FAILED, e.message ?: "SMS failed")
        }
    }
}
