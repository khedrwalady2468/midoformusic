package com.music.bitchord.desktop

import java.awt.Frame
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Hyprland focus integration.
 *
 * This desktop runs Hyprland with `misc.focus_on_activate = false`, so AWT's
 * `toFront()`/`requestFocus()` cannot raise an already-mapped window (for example after it was
 * hidden in the tray). Ask the compositor directly and wait until it reports our main window as
 * the active one.
 */
internal object DesktopHyprland {
    private const val FOCUS_ATTEMPTS = 12
    private const val FOCUS_RETRY_MS = 70L
    private const val MAIN_CLASS = "com-music-bitchord-desktop-MainKt"

    private val isHyprland: Boolean by lazy {
        !System.getenv("HYPRLAND_INSTANCE_SIGNATURE").isNullOrBlank() ||
            System.getenv("XDG_CURRENT_DESKTOP").orEmpty()
                .split(':')
                .any { it.equals("Hyprland", ignoreCase = true) }
    }

    suspend fun focusMainWindow(window: Frame) = withContext(Dispatchers.IO) {
        if (!isHyprland || !DesktopPlatform.isLinux) return@withContext
        val pid = ProcessHandle.current().pid()
        val title = runCatching { window.title }.getOrNull().orEmpty()
        repeat(FOCUS_ATTEMPTS) {
            if (!window.isShowing) {
                runCatching { Thread.sleep(FOCUS_RETRY_MS) }
                return@repeat
            }
            if (isActiveWindow(pid, title)) return@withContext
            if (title.isNotBlank()) {
                if (dispatchFocus("title:^${escapeRegex(title)}$")) {
                    if (isActiveWindow(pid, title)) return@withContext
                }
            }
            if (dispatchFocus("class:$MAIN_CLASS")) {
                if (isActiveWindow(pid, title)) return@withContext
            }
            runCatching { Thread.sleep(FOCUS_RETRY_MS) }
        }
    }

    /** True when the compositor reports this process's main window as the active window. */
    fun isMainWindowActive(): Boolean {
        if (!isHyprland || !DesktopPlatform.isLinux) return false
        return isActiveWindow(ProcessHandle.current().pid(), "")
    }

    /**
     * Hyprland 0.56+ can run a Lua config where `hyprctl dispatch` evaluates Lua
     * (`hl.dsp.focus({ window = "..." })`), while older builds accept plain dispatchers
     * (`focuswindow selector`). Try the Lua form first and fall back to the legacy form.
     */
    private fun dispatchFocus(selector: String): Boolean {
        val lua = runCatching {
            runHyprctl("dispatch", "hl.dsp.focus({window = \"${escapeLua(selector)}\"})")
        }.getOrDefault("")
        if (succeeded(lua)) return true
        val legacy = runCatching { runHyprctl("dispatch", "focuswindow", selector) }.getOrDefault("")
        return succeeded(legacy)
    }

    private fun succeeded(output: String): Boolean =
        output.trimStart().startsWith("ok", ignoreCase = true)

    private fun isActiveWindow(pid: Long, expectedTitle: String): Boolean = runCatching {
        val raw = runHyprctl("-j", "activewindow")
        val active = Json.parseToJsonElement(raw).jsonObject
        val activePid = active["pid"]?.jsonPrimitive?.longOrNull ?: return@runCatching false
        val activeTitle = active["title"]?.jsonPrimitive?.contentOrNull
        activePid == pid && (expectedTitle.isBlank() || activeTitle == expectedTitle)
    }.getOrDefault(false)

    private fun runHyprctl(vararg args: String): String {
        val process = ProcessBuilder(listOf("hyprctl") + args)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        if (!process.waitFor(800, TimeUnit.MILLISECONDS)) process.destroyForcibly()
        return output
    }

    private fun escapeRegex(value: String): String = buildString {
        for (char in value) {
            if (char in "\\^$.|?*+()[]{}") append('\\')
            append(char)
        }
    }

    private fun escapeLua(value: String): String = buildString {
        for (char in value) {
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                else -> append(char)
            }
        }
    }
}
