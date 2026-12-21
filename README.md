# RESPONDO — Your response matters.

A native Android app (Kotlin, Jetpack Compose, Material 3) that periodically asks you to confirm you are okay.
If you don't respond, a grace-period countdown starts; if that also expires, an alarm sounds.

> **Not a guaranteed emergency-response system.** It cannot contact emergency services and can fail if the phone is
> off, out of battery, or restricted by the manufacturer.

## Project status — read this first

This source was written without access to the Android SDK or Gradle, so **it has not been compiled, run, or tested**.
Only syntax (Kotlin parse + XML well-formedness) was checked. Expect to fix a few compile errors on first build.
Nothing below should be treated as working until you have run the checklist at the bottom on a real device.

## Build

**Android Studio (recommended):** File ▸ Open this folder, let Gradle sync (JDK 17, Android SDK 34), then Run ▸ app.
APK output: `app/build/outputs/apk/debug/app-debug.apk`.

**Command line:** with Gradle 8.9+ and the Android SDK installed: `gradle :app:assembleDebug`
(the Gradle wrapper jar is not included; run `gradle wrapper --gradle-version 8.9` once to add it).

**GitHub Actions:** push to GitHub; `.github/workflows/build-apk.yml` builds the debug APK and uploads it as an artifact.

Install: enable USB debugging, `adb install -r app-debug.apk`, or copy the APK to the phone.
Requires Android 9 (API 28) or newer.

## Architecture

| Area | Files |
|---|---|
| State machine (single source of truth, mutex-guarded, persisted) | `core/MonitorEngine.kt` |
| Time handling (elapsedRealtime within a boot, wall clock after reboot) | `core/Timing.kt` |
| Deadlines (one AlarmManager slot + 1 s service ticker as backup) | `core/Scheduler.kt`, `core/MonitorService.kt` |
| Notifications / actions / full-screen intents | `core/Notifier.kt`, `core/Receivers.kt` |
| Alarm sound, vibration, volume, routing | `audio/AlarmController.kt`, `audio/SoundSynth.kt` |
| Output device status & disconnect handling | `audio/AudioMonitor.kt` |
| Settings (DataStore), history (Room) | `data/` |
| UI (Home, History, Sounds, Settings) | `ui/` |

Flow: `MONITORING` → (interval ends) → `GRACE` (check-in notification + I'M OKAY) → (grace ends) → `ALARM`.
I'M OKAY returns to `MONITORING` with a fresh interval. Every transition bumps a sequence number; scheduled deadlines
carry it, so stale alarms, double fires and post-acknowledge/stop alarms are ignored.

### Behaviour decisions you may want to change
- "CHECK-IN REQUIRED" and "GRACE PERIOD" are shown together: the grace countdown starts the moment the interval ends.
- Pause is available only while `MONITORING`; Reset only while `MONITORING`/`PAUSED`. Neither can acknowledge a check-in.
- After an alarm is dismissed or times out, monitoring **continues** with a new interval (use STOP to end the session).
- After a reboot: if the deadline passed while the phone was off, a full grace period starts from boot instead of alarming instantly.
- Audio fallback is only reported as successful when Android's `routedDevice` confirms the speaker; otherwise the UI says so.
- Trusted contact SMS needs explicit consent (dialog) plus the SMS permission; message is handed to the SMS service, delivery is not confirmed. No location is sent.

## Manual test checklist (none of these have been run)
Use short intervals (Custom → 1 minute, grace 1 minute) while testing.

- [ ] Start → countdown runs; notification shows chronometer
- [ ] Lock screen / screen off / switch apps; check-in prompt still arrives on time
- [ ] I'M OKAY (in app and from notification) → new interval, no alarm afterwards
- [ ] Ignore check-in → grace → alarm sounds, vibrates; DISMISS silences it
- [ ] Leave alarm alone → stops after configured duration; monitoring continues
- [ ] Pause / Resume keeps remaining time; Reset restarts; Stop asks confirmation and cancels everything
- [ ] Swipe app away from recents mid-session; deadlines still fire
- [ ] Reboot mid-session → session recovers (note: some phones block boot receivers without auto-start permission)
- [ ] Alarm on Bluetooth headphones, then switch them off → check Sounds ▸ Audio device status for the honest result
- [ ] Deny notification / exact-alarm permissions → warning cards appear, app does not crash

## Battery Guardian (added)
Three modes in Settings ▸ Battery Guardian: **Balanced** (default), **Power Saver**, **Standard**. No mode disables monitoring.
Deadlines are exact AlarmManager alarms in every mode; there is no polling in Balanced/Power Saver (Standard adds a 5 s safety-net tick and a short alarm wake-lock).
The UI ticker/animations stop when the app is backgrounded (and entirely in Power Saver), the audio-device listener only runs when useful,
and the foreground notification is re-posted only when something visible changes (static text in Power Saver).
Settings shows Android's battery readings, and History records a "Scheduled event delayed" entry when a deadline is handled >30 s late
(Doze, Battery Saver, OEM limits). It does not measure RESPONDO's own consumption and does not promise zero drain.

## Music compatibility / audio focus (added)
When an alarm (or a sound preview) starts, RESPONDO requests transient audio focus with `USAGE_ALARM` attributes so Spotify / YouTube Music etc. are asked to pause,
and the alarm stream volume is set from your alarm-volume setting (previous level restored afterwards). Focus is released when the alarm is dismissed,
times out or the session stops, so other apps *may* resume — each app decides. If Android refuses focus (e.g. during a call) the alarm still plays and the Sounds tab says so.
Headphone/Bluetooth disconnects during an alarm trigger a speaker fallback that is only reported as successful when Android confirms the routed device.

### Added to the manual test checklist (not run)
- [ ] Play Spotify/YouTube Music, let an alarm fire: music pauses, alarm is audible; dismiss → music resumes (or doesn't — note which apps)
- [ ] Same with Bluetooth headphones connected: where does the alarm play? Then turn the headphones off mid-alarm; check Sounds ▸ Audio device status
- [ ] Wired headphones unplugged mid-alarm
- [ ] Battery modes: switch each mode mid-session; confirm notification and that check-ins still arrive on time with screen off
