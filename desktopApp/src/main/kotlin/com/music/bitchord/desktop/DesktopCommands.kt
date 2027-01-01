package com.music.bitchord.desktop

import com.music.bitchord.data.model.durationMillis
import java.util.Locale

/**
 * Routes launcher/socket commands to the running app.
 *
 * Transport commands that arrive during startup (before the background host composes and calls
 * [bind]) are queued and replayed as soon as the service is available, so
 * `bitchord-desktop-revived --play-pause` works even while MedoForMusic is still starting.
 */
internal object DesktopCommands {
    private class Handlers(
        val onPlay: () -> Unit,
        val onPause: () -> Unit,
        val onPlayPause: () -> Unit,
        val onNext: () -> Unit,
        val onPrevious: () -> Unit,
        val onQuit: () -> Unit,
        val status: () -> String,
    )

    private val lock = Any()
    private var handlers: Handlers? = null
    private val pending = ArrayDeque<DesktopCliAction>()

    fun bind(service: DesktopPlaybackService, onQuit: () -> Unit) {
        val bound = Handlers(
            onPlay = service::play,
            onPause = service::pause,
            onPlayPause = service::togglePlayPause,
            onNext = service::next,
            onPrevious = service::previous,
            onQuit = onQuit,
            status = { statusFrom(service) },
        )
        val queued = synchronized(lock) {
            handlers = bound
            val drained = pending.toList()
            pending.clear()
            drained
        }
        queued.forEach { dispatch(it, bound) }
    }

    fun unbind() {
        synchronized(lock) { handlers = null }
    }

    fun handle(raw: String): String {
        val action = DesktopCliAction.fromWire(raw) ?: return "ERR unknown command"
        return handle(action)
    }

    fun handle(action: DesktopCliAction): String = when (action) {
        DesktopCliAction.SHOW -> {
            DesktopWindowVisibility.raise()
            "OK"
        }
        DesktopCliAction.TOGGLE -> {
            DesktopWindowVisibility.toggle()
            "OK"
        }
        DesktopCliAction.HIDE -> {
            DesktopWindowVisibility.hide()
            "OK"
        }
        DesktopCliAction.BACKGROUND -> "OK"
        DesktopCliAction.STATUS -> status()
        else -> {
            val bound = synchronized(lock) {
                val current = handlers
                if (current == null) {
                    pending.addLast(action)
                    null
                } else {
                    current
                }
            }
            if (bound != null) dispatch(action, bound) else "OK"
        }
    }

    private fun dispatch(action: DesktopCliAction, handlers: Handlers): String = runCatching {
        when (action) {
            DesktopCliAction.PLAY_PAUSE -> handlers.onPlayPause()
            DesktopCliAction.PLAY -> handlers.onPlay()
            DesktopCliAction.PAUSE -> handlers.onPause()
            DesktopCliAction.NEXT -> handlers.onNext()
            DesktopCliAction.PREVIOUS -> handlers.onPrevious()
            DesktopCliAction.QUIT -> handlers.onQuit()
            else -> Unit
        }
        "OK"
    }.getOrElse { failure ->
        DesktopTrackLog.log("command ${action.wireName} failed: ${failure.javaClass.simpleName}")
        "ERR ${failure.message ?: "command failed"}"
    }

    private fun status(): String {
        val header = buildString {
            append("MedoForMusic ").append(DesktopCli.version())
            append(" (pid ").append(ProcessHandle.current().pid()).append(")")
            append("\nwindow: ")
            if (DesktopWindowVisibility.visible.value) {
                append("visible")
                if (DesktopWindowVisibility.focused.value || DesktopHyprland.isMainWindowActive()) append(", focused")
            } else {
                append("hidden")
            }
        }
        val details = synchronized(lock) { handlers }?.status?.invoke() ?: "playback: starting"
        return "$header\n$details"
    }

    private fun statusFrom(service: DesktopPlaybackService): String = buildString {
        val state = service.engine.state.value
        val song = service.selectedSong.value ?: state.song
        val queue = service.liveQueue.value
        val playback = when {
            state.isPlaying -> "Playing"
            state.isLoading || state.awaitingAudio -> "Loading"
            song != null && state.error == null -> "Paused"
            else -> "Stopped"
        }
        append("playback: ").append(playback)
        if (song != null) {
            append("\ntrack: ").append(song.title)
            if (song.artist.isNotBlank()) append(" — ").append(song.artist)
            val duration = state.durationMs.takeIf { it > 0L } ?: song.durationText.durationMillis()
            append("\nposition: ").append(formatTime(state.positionMs))
            if (duration > 0L) append(" / ").append(formatTime(duration))
        } else {
            append("\ntrack: (none)")
        }
        append("\nqueue: ")
        if (queue.songs.isEmpty()) append("empty") else append("${queue.index + 1}/${queue.songs.size}")
    }

    private fun formatTime(ms: Long): String {
        val seconds = ms.coerceAtLeast(0L) / 1000L
        val hours = seconds / 3600L
        val minutes = (seconds % 3600L) / 60L
        val secs = seconds % 60L
        return if (hours > 0L) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.ROOT, "%d:%02d", minutes, secs)
        }
    }
}
