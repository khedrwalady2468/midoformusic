package com.music.bitchord.adhan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.music.bitchord.R
import com.music.bitchord.playback.PlaybackService
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Plays the listener's chosen adhan file at prayer time.
 *
 * A foreground service because the phone is usually asleep in a pocket or on
 * a table when the time arrives, and playback must outlive both the alarm
 * broadcast that started it and the screen being off. When the file finishes,
 * it optionally resumes whatever MedoForMusic was playing before the alarm.
 */
class AdhanService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var focusRequest: AudioFocusRequest? = null
    private var resumeAfter = false
    private var ending = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prayer = intent?.getStringExtra(EXTRA_PRAYER).orEmpty()
        resumeAfter = intent?.getBooleanExtra(EXTRA_RESUME, false) ?: false
        promote(prayer)

        if (intent?.action != ACTION_PLAY) {
            stopSelf()
            return START_NOT_STICKY
        }
        val uriString = AdhanSettings.audioUri.value
        if (uriString.isBlank()) {
            finishPlayback()
            return START_NOT_STICKY
        }

        releasePlayer()
        ending = false
        requestFocus()
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            mp.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setDataSource(this, Uri.parse(uriString))
            mp.setOnPreparedListener { started ->
                runCatching { started.start() }.onFailure { finishPlayback() }
            }
            mp.setOnCompletionListener { finishPlayback() }
            mp.setOnErrorListener { _, _, _ ->
                finishPlayback()
                true
            }
            mp.prepareAsync()
        } catch (_: Throwable) {
            finishPlayback()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        releasePlayer()
        abandonFocus()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    private fun promote(prayer: String) {
        val text = if (prayer.isBlank()) "Prayer time" else "$prayer prayer time"
        val notification = buildNotification(text)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type) }
    }

    private fun buildNotification(text: String): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val contentIntent = launch?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle("Adhan")
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Adhan",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Playing the adhan at prayer times"
                setShowBadge(false)
            },
        )
    }

    private fun requestFocus() {
        val manager = getSystemService(AudioManager::class.java) ?: return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .build()
        focusRequest = request
        runCatching { manager.requestAudioFocus(request) }
    }

    private fun abandonFocus() {
        val request = focusRequest ?: return
        focusRequest = null
        runCatching { getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(request) }
    }

    private fun releasePlayer() {
        val mp = player ?: return
        player = null
        runCatching { mp.setOnPreparedListener(null) }
        runCatching { mp.setOnCompletionListener(null) }
        runCatching { mp.setOnErrorListener(null) }
        runCatching { if (mp.isPlaying) mp.stop() }
        runCatching { mp.release() }
    }

    /** Called once when the file ends, fails, or was never playable. */
    private fun finishPlayback() {
        if (ending) return
        ending = true
        releasePlayer()
        abandonFocus()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        if (resumeAfter && AdhanSettings.resumeAfter.value) {
            resumeMusic()
        } else {
            stopSelf()
        }
    }

    /**
     * Binds the playback session the same way the home-screen widget does:
     * binding is allowed from the background, and `play()` starts the paused
     * queue where it was left. The service stays alive until the binding has
     * settled so the process is not torn down between request and playback.
     */
    private fun resumeMusic() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        val released = AtomicBoolean(false)
        fun release() {
            if (!released.compareAndSet(false, true)) return
            runCatching { MediaController.releaseFuture(future) }
            stopSelf()
        }
        future.addListener(
            {
                val controller = runCatching { future.get() }.getOrNull()
                if (controller != null && controller.mediaItemCount > 0) {
                    runCatching {
                        if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
                        controller.play()
                    }
                }
                handler.postDelayed({ release() }, RESUME_SETTLE_MS)
            },
            ContextCompat.getMainExecutor(this),
        )
        handler.postDelayed({ release() }, RESUME_GIVE_UP_MS)
    }

    companion object {
        const val ACTION_PLAY = "com.music.bitchord.adhan.PLAY"
        const val EXTRA_PRAYER = "prayer_label"
        const val EXTRA_RESUME = "resume_after"
        private const val CHANNEL_ID = "adhan"
        private const val NOTIFICATION_ID = 4202
        private const val RESUME_SETTLE_MS = 2_000L
        private const val RESUME_GIVE_UP_MS = 6_000L
    }
}
