package com.respondo.app.ui

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.respondo.app.core.Scheduler

data class PermInfo(
    val notifications: Boolean, val exactAlarms: Boolean, val batteryUnrestricted: Boolean,
    val fullScreen: Boolean, val sms: Boolean,
)

fun readPerms(ctx: Context): PermInfo {
    val pm = ctx.getSystemService(PowerManager::class.java)
    val nm = ctx.getSystemService(NotificationManager::class.java)
    return PermInfo(
        notifications = NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
        exactAlarms = Scheduler.canScheduleExact(ctx),
        batteryUnrestricted = pm.isIgnoringBatteryOptimizations(ctx.packageName),
        fullScreen = if (Build.VERSION.SDK_INT >= 34) nm.canUseFullScreenIntent() else true,
        sms = ContextCompat.checkSelfPermission(ctx, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED,
    )
}

data class BatteryInfo(val level: Int, val charging: Boolean, val saverOn: Boolean, val dozing: Boolean)

fun readBattery(ctx: Context): BatteryInfo {
    val bm = ctx.getSystemService(BatteryManager::class.java)
    val pm = ctx.getSystemService(PowerManager::class.java)
    return BatteryInfo(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY), bm.isCharging, pm.isPowerSaveMode, pm.isDeviceIdleMode)
}

/** Read once and again on resume; no polling. */
@Composable
fun rememberBattery(): BatteryInfo {
    val ctx = LocalContext.current
    var b by remember { mutableStateOf(readBattery(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { b = readBattery(ctx) }
    return b
}

@Composable
fun rememberPerms(): PermInfo {
    val ctx = LocalContext.current
    var p by remember { mutableStateOf(readPerms(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { p = readPerms(ctx) }
    return p
}

private fun Context.launchSafely(i: Intent) {
    try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (e: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

object SystemSettings {
    fun exactAlarm(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 31) ctx.launchSafely(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")))
    }
    fun notifications(ctx: Context) =
        ctx.launchSafely(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
    fun batteryUsage(ctx: Context) = ctx.launchSafely(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
    fun appInfo(ctx: Context) = ctx.launchSafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
    fun battery(ctx: Context) = ctx.launchSafely(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    fun fullScreen(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 34) ctx.launchSafely(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${ctx.packageName}")))
    }
}
