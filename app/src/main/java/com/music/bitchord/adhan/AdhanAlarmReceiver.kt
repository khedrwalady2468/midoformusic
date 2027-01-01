package com.music.bitchord.adhan

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.music.bitchord.data.adhan.Adhan
import com.music.bitchord.data.adhan.AdhanPrayer
import com.music.bitchord.playback.PlaybackService
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The alarm's landing point: verifies the prayer is really due, pauses music
 * that is playing, and hands the actual audio to [AdhanService].
 *
 * The music is paused through a bound [MediaController] rather than the
 * service being stopped, for the same reason the home-screen widget binds:
 * it is the only supported way to talk to playback from the background, and
 * the paused queue and playhead stay intact for [AdhanService] to resume.
 */
class AdhanAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        AdhanSettings.init(app)

        if (!AdhanSettings.enabled.value || AdhanSettings.audioUri.value.isBlank()) {
            AdhanScheduler.reschedule(app)
            pending.finish()
            return
        }

        val now = ZonedDateTime.now()
        val enabled = AdhanSettings.prayers.value
        val times = Adhan.prayerTimes(now.toLocalDate(), AdhanSettings.location.value)
        fun elapsedSeconds(prayer: AdhanPrayer): Long =
            Duration.between(times.timeOf(prayer).atZone(now.zone), now).seconds

        val named = intent.getStringExtra(AdhanScheduler.EXTRA_PRAYER)
            ?.let { name -> AdhanPrayer.entries.firstOrNull { it.name == name } }
        val prayer = named?.takeIf { it in enabled && elapsedSeconds(it) in EARLY_GRACE_SECONDS..DUE_WINDOW_SECONDS }
            ?: AdhanPrayer.entries.firstOrNull {
                it in enabled && elapsedSeconds(it) in EARLY_GRACE_SECONDS..DUE_WINDOW_SECONDS
            }
        if (prayer == null) {
            AdhanScheduler.reschedule(app)
            pending.finish()
            return
        }

        val key = "${times.date}|${prayer.name}"
        if (AdhanSettings.lastFiredKey(app) == key) {
            AdhanScheduler.reschedule(app)
            pending.finish()
            return
        }
        // Written before playback starts, so a second delivery of the same
        // alarm (or a process restart while the audio runs) cannot double-ring.
        AdhanSettings.setLastFiredKey(app, key)

        val handler = Handler(Looper.getMainLooper())
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        val finished = AtomicBoolean(false)
        var wasPlaying = false

        fun complete() {
            if (!finished.compareAndSet(false, true)) return
            runCatching { MediaController.releaseFuture(future) }
            val serviceIntent = Intent(app, AdhanService::class.java)
                .setAction(AdhanService.ACTION_PLAY)
                .putExtra(AdhanService.EXTRA_PRAYER, prayer.label)
                .putExtra(AdhanService.EXTRA_RESUME, wasPlaying && AdhanSettings.resumeAfter.value)
            try {
                ContextCompat.startForegroundService(app, serviceIntent)
            } catch (_: Throwable) {
                // Some OEM background restrictions refuse a foreground start
                // from an alarm; try a plain start so the audio still plays
                // when the process happens to be alive, then re-arm regardless.
                runCatching { app.startService(serviceIntent) }
            }
            AdhanScheduler.reschedule(app)
            runCatching { pending.finish() }
        }

        future.addListener(
            {
                val controller = runCatching { future.get() }.getOrNull()
                if (controller != null) {
                    wasPlaying = runCatching { controller.playWhenReady || controller.isPlaying }.getOrDefault(false)
                    if (wasPlaying) runCatching { controller.pause() }
                    // Let the pause reach the player before releasing the
                    // binding and starting the adhan service.
                    handler.postDelayed({ complete() }, PAUSE_SETTLE_MS)
                } else {
                    complete()
                }
            },
            ContextCompat.getMainExecutor(app),
        )
        // If no playback session answers, ring anyway rather than lose the
        // prayer to a controller that never connected.
        handler.postDelayed({ complete() }, CONNECT_TIMEOUT_MS)
    }

    private companion object {
        const val EARLY_GRACE_SECONDS = -60L
        /** Alarms can be delayed by Doze; still ring if the prayer began within the hour. */
        const val DUE_WINDOW_SECONDS = 3_600L
        const val PAUSE_SETTLE_MS = 400L
        const val CONNECT_TIMEOUT_MS = 3_500L
    }
}
