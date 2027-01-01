package com.music.bitchord.desktop

import java.util.Locale

/** Commands a launcher, shortcut or shell widget can send to MedoForMusic. */
internal enum class DesktopCliAction(val wireName: String) {
    SHOW("SHOW"),
    TOGGLE("TOGGLE"),
    HIDE("HIDE"),
    BACKGROUND("BACKGROUND"),
    PLAY_PAUSE("PLAY_PAUSE"),
    PLAY("PLAY"),
    PAUSE("PAUSE"),
    NEXT("NEXT"),
    PREVIOUS("PREVIOUS"),
    QUIT("QUIT"),
    STATUS("STATUS");

    /** Client-only actions must never start the application just to report or change nothing. */
    val requiresRunningApp: Boolean
        get() = this == HIDE || this == QUIT || this == STATUS

    val isTransport: Boolean
        get() = this == PLAY_PAUSE || this == PLAY || this == PAUSE || this == NEXT || this == PREVIOUS

    /** Background and transport commands avoid mapping the main window on first launch. */
    val startsHidden: Boolean
        get() = this == BACKGROUND || isTransport

    companion object {
        fun fromWire(raw: String): DesktopCliAction? {
            val token = raw.trim().uppercase(Locale.ROOT)
            return entries.firstOrNull { it.wireName == token }
        }
    }
}

internal sealed interface DesktopLaunchRequest {
    data object Help : DesktopLaunchRequest
    data object Version : DesktopLaunchRequest
    data class Run(val action: DesktopCliAction?) : DesktopLaunchRequest
}

internal object DesktopCli {
    const val USAGE: String = """Usage: bitchord-desktop-revived [OPTION]

Control the running MedoForMusic window and playback. Without an option, shows or
raises the main window, starting MedoForMusic when it is not already running.

Options:
  (no option)              Show and focus the main window
  -b, --background         Start hidden in the background (no-op when running)
      --hidden             Alias for --background
  -t, --toggle             Show/focus the window, or hide it when already focused
      --show, --open       Show and focus the main window
      --hide               Hide the main window to the tray
      --play-pause         Toggle play/pause (starts hidden in the background)
      --play               Resume playback (starts hidden in the background)
      --pause              Pause playback (starts hidden in the background)
      --next, --skip       Next track (starts hidden in the background)
      --previous, --prev   Previous track (starts hidden in the background)
      --status             Print player and window status
      --quit, --exit       Quit MedoForMusic completely
  -h, --help               Show this help
  -v, --version            Show the version"""

    fun version(): String = DesktopUpdateChecker.currentVersion

    fun parse(args: Array<String>): DesktopLaunchRequest {
        var action: DesktopCliAction? = null
        for (raw in args) {
            when (raw.trim().lowercase(Locale.ROOT)) {
                "--help", "-h", "-?" -> return DesktopLaunchRequest.Help
                "--version", "-v", "-V" -> return DesktopLaunchRequest.Version
                "--background", "--hidden", "-b" -> action = DesktopCliAction.BACKGROUND
                "--toggle", "-t" -> action = DesktopCliAction.TOGGLE
                "--show", "--open" -> action = DesktopCliAction.SHOW
                "--hide" -> action = DesktopCliAction.HIDE
                "--play-pause", "--playpause", "--toggle-play" -> action = DesktopCliAction.PLAY_PAUSE
                "--play" -> action = DesktopCliAction.PLAY
                "--pause" -> action = DesktopCliAction.PAUSE
                "--next", "--skip" -> action = DesktopCliAction.NEXT
                "--previous", "--prev" -> action = DesktopCliAction.PREVIOUS
                "--quit", "--exit" -> action = DesktopCliAction.QUIT
                "--status" -> action = DesktopCliAction.STATUS
                // Accept bare wire names too ("toggle", "play_pause", ...), which the bar pill and
                // other desktop widgets use; unknown arguments (URLs, future flags) are ignored.
                else -> DesktopCliAction.fromWire(raw)?.let { action = it }
            }
        }
        return DesktopLaunchRequest.Run(action)
    }
}
