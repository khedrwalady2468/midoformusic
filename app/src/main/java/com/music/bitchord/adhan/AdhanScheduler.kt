package com.music.bitchord.adhan

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.music.bitchord.data.adhan.Adhan
import java.time.ZonedDateTime

/**
 * Arms the single alarm that starts the next prayer's adhan, using the same
 * offline Egyptian General Authority calculation as the desktop build.
 *
 * The alarm is exact when the system allows it and inexact otherwise; the
 * receiver tolerates Doze's delay and re-arms for the prayer after the one
 * that fired. It is re-created on boot and on clock/time-zone changes by
 * [AdhanBootReceiver].
 */
object AdhanScheduler {
    const val ACTION_ADHAN = "com.music.bitchord.adhan.FIRE"
    const val EXTRA_PRAYER = "prayer"
    private const val REQUEST_CODE = 4201

    fun reschedule(context: Context) {
        val app = context.applicationContext
        AdhanSettings.init(app)
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val baseIntent = Intent(app, AdhanAlarmReceiver::class.java).setAction(ACTION_ADHAN)
        val cancelIntent = PendingIntent.getBroadcast(
            app,
            REQUEST_CODE,
            baseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarms.cancel(cancelIntent)

        if (!AdhanSettings.enabled.value) return
        if (AdhanSettings.audioUri.value.isBlank()) return
        val prayers = AdhanSettings.prayers.value
        if (prayers.isEmpty()) return

        val next = Adhan.nextPrayer(
            now = ZonedDateTime.now(),
            location = AdhanSettings.location.value,
            enabled = prayers,
        ) ?: return
        val triggerAt = next.second.toInstant().toEpochMilli()
        val fireIntent = baseIntent.putExtra(EXTRA_PRAYER, next.first.name)
        val firePending = PendingIntent.getBroadcast(
            app,
            REQUEST_CODE,
            fireIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val exact = hasExactAlarmAccess(app)
        runCatching {
            if (exact) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, firePending)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, firePending)
            }
        }.onFailure {
            runCatching { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, firePending) }
        }
    }

    /** API 31+ may withhold exact alarms until the user grants the special access. */
    fun hasExactAlarmAccess(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    /** The system screen where the listener grants exact-alarm access; null below API 31. */
    fun requestExactAlarmSettingsIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return Intent(
            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
