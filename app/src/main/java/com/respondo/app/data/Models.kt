package com.respondo.app.data

enum class Phase { IDLE, MONITORING, GRACE, ALARM, PAUSED }
enum class Mode(val label: String) { GENERAL("General"), SLEEP("Sleep") }
enum class AudioOutputPref(val label: String) { AUTOMATIC("Automatic"), HEADPHONES("Headphones"), SPEAKER("Phone speaker") }
enum class ClockFormat { H12, H24 }
enum class AppTheme(val label: String) { CYAN("Cyan"), VIOLET("Violet"), EMERALD("Emerald") }

/** Battery Guardian profiles. No profile ever turns monitoring off; they only change how much extra background work the app does. */
enum class BatteryMode(val label: String, val summary: String, val detail: String) {
    BALANCED(
        "Balanced", "Normal monitoring with sensible savings",
        "No background polling: the app sleeps until Android fires the next deadline. A wake-lock is held only while an alarm is actually sounding, then released. UI animation stops when the app is in the background.",
    ),
    POWER_SAVER(
        "Power Saver", "Least background activity, same schedule",
        "Everything in Balanced, plus: static notification text (no live counter), no UI animation at all, lighter alarm vibration pattern, and the audio-device listener only runs during an alarm or while the app is open. Scheduled deadlines are still exact.",
    ),
    STANDARD(
        "Standard", "Normal functionality, no extra power measures",
        "Adds a 5-second safety-net check while the service runs Uses somewhat more battery than the other modes.",
    );

    /** Interval of the optional safety-net tick; null = event-driven only. */
    val backupTickerMs: Long? get() = if (this == STANDARD) 5_000L else null
    val animateUi: Boolean get() = this != POWER_SAVER
    val explicitWakeLock: Boolean get() = true // alarm-only, bounded by the alarm duration
    val liveCounterNotification: Boolean get() = this != POWER_SAVER
    val vibrationPattern: LongArray get() = if (this == POWER_SAVER) longArrayOf(0, 500, 1500) else longArrayOf(0, 700, 400, 700, 400)
}

enum class EventType {
    SESSION_STARTED, SESSION_STOPPED, SESSION_PAUSED, SESSION_RESUMED, SESSION_RESET,
    CHECK_IN_DUE, CHECK_IN_OK, MISSED_CHECK_IN,
    ALARM_ACTIVATED, ALARM_DISMISSED, ALARM_TIMEOUT,
    CONTACT_NOTIFIED, CONTACT_FAILED, REBOOT_RECOVERY, DELAYED_EVENT
}

/** Persisted monitoring state. Every transition increments [seq]; scheduled alarms carry the seq they were made for. */
data class SessionState(
    val phase: Phase = Phase.IDLE,
    val mode: Mode = Mode.GENERAL,
    val seq: Long = 0,
    val sessionId: Long = 0,
    val startedAtWall: Long = 0,
    val intervalMs: Long = 0,
    val graceMs: Long = 0,
    val alarmMs: Long = 0,
    val bootCount: Int = -1,
    val endElapsed: Long = 0,
    val endWall: Long = 0,
    val pausedRemainingMs: Long = 0,
    val checkInsOk: Int = 0,
    val missed: Int = 0,
)

data class AppSettings(
    val mode: Mode = Mode.GENERAL,
    val generalIntervalMin: Int = 30,
    val generalGraceSec: Int = 180,
    val sleepIntervalMin: Int = 120,
    val sleepGraceSec: Int = 300,
    val alarmDurationSec: Int = 120,
    val alarmVolume: Float = 0.8f,
    val soundId: String = "builtin:siren",
    val outputPref: AudioOutputPref = AudioOutputPref.AUTOMATIC,
    val vibration: Boolean = true,
    val clock: ClockFormat = ClockFormat.H24,
    val theme: AppTheme = AppTheme.CYAN,
    val batteryMode: BatteryMode = BatteryMode.BALANCED,
    val checkInSound: Boolean = true,
    val contactEnabled: Boolean = false,
    val contactConsent: Boolean = false,
    val contactName: String = "",
    val contactNumber: String = "",
) {
    val intervalMin get() = if (mode == Mode.SLEEP) sleepIntervalMin else generalIntervalMin
    val graceSec get() = if (mode == Mode.SLEEP) sleepGraceSec else generalGraceSec
}
