package com.music.bitchord.adhan

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Re-arms the next adhan after events that invalidate a previously scheduled
 * alarm: reboot, a clock change, a time-zone change, or an app update.
 */
class AdhanBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> {
                val app = context.applicationContext
                AdhanSettings.init(app)
                AdhanScheduler.reschedule(app)
            }
        }
    }
}
