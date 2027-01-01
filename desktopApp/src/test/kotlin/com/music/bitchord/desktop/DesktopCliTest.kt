package com.music.bitchord.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopCliTest {
    @Test fun noArgumentsMeansShow() {
        assertEquals(DesktopLaunchRequest.Run(null), DesktopCli.parse(emptyArray()))
    }

    @Test fun parsesEveryLauncherActionAndAliases() {
        val cases = mapOf(
            "--background" to DesktopCliAction.BACKGROUND,
            "--hidden" to DesktopCliAction.BACKGROUND,
            "-b" to DesktopCliAction.BACKGROUND,
            "--toggle" to DesktopCliAction.TOGGLE,
            "-t" to DesktopCliAction.TOGGLE,
            "--show" to DesktopCliAction.SHOW,
            "--open" to DesktopCliAction.SHOW,
            "--hide" to DesktopCliAction.HIDE,
            "--play-pause" to DesktopCliAction.PLAY_PAUSE,
            "--playpause" to DesktopCliAction.PLAY_PAUSE,
            "--toggle-play" to DesktopCliAction.PLAY_PAUSE,
            "--play" to DesktopCliAction.PLAY,
            "--pause" to DesktopCliAction.PAUSE,
            "--next" to DesktopCliAction.NEXT,
            "--skip" to DesktopCliAction.NEXT,
            "--previous" to DesktopCliAction.PREVIOUS,
            "--prev" to DesktopCliAction.PREVIOUS,
            "--quit" to DesktopCliAction.QUIT,
            "--exit" to DesktopCliAction.QUIT,
            "--status" to DesktopCliAction.STATUS,
        )
        for ((flag, expected) in cases) {
            assertEquals(DesktopLaunchRequest.Run(expected), DesktopCli.parse(arrayOf(flag)), flag)
        }
    }

    @Test fun parsesBareWireNamesUsedByWidgets() {
        assertEquals(DesktopLaunchRequest.Run(DesktopCliAction.TOGGLE), DesktopCli.parse(arrayOf("toggle")))
        assertEquals(DesktopLaunchRequest.Run(DesktopCliAction.PLAY_PAUSE), DesktopCli.parse(arrayOf("play_pause")))
        assertEquals(DesktopLaunchRequest.Run(DesktopCliAction.SHOW), DesktopCli.parse(arrayOf("show")))
        // A bare token after a known flag still wins, while unknown words leave the action alone.
        assertEquals(
            DesktopLaunchRequest.Run(DesktopCliAction.TOGGLE),
            DesktopCli.parse(arrayOf("--show", "toggle", "https://example.invalid")),
        )
        assertEquals(
            DesktopLaunchRequest.Run(null),
            DesktopCli.parse(arrayOf("toggle-me-not", "https://example.invalid")),
        )
    }

    @Test fun helpAndVersionShortCircuit() {
        assertEquals(DesktopLaunchRequest.Help, DesktopCli.parse(arrayOf("--help")))
        assertEquals(DesktopLaunchRequest.Help, DesktopCli.parse(arrayOf("-h")))
        assertEquals(DesktopLaunchRequest.Help, DesktopCli.parse(arrayOf("-?")))
        assertEquals(DesktopLaunchRequest.Version, DesktopCli.parse(arrayOf("--version")))
        assertEquals(DesktopLaunchRequest.Version, DesktopCli.parse(arrayOf("-v")))
        assertEquals(DesktopLaunchRequest.Help, DesktopCli.parse(arrayOf("--toggle", "--help")))
    }

    @Test fun ignoresUnknownArgumentsAndIsCaseInsensitive() {
        assertEquals(
            DesktopLaunchRequest.Run(DesktopCliAction.TOGGLE),
            DesktopCli.parse(arrayOf("--some-future-flag", "  --TOGGLE  ", "file:///tmp/x")),
        )
        val run = DesktopCli.parse(arrayOf("--unknown", "code")) as DesktopLaunchRequest.Run
        assertEquals(null, run.action)
    }

    @Test fun classifiesClientOnlyAndHiddenTransportActions() {
        assertTrue(DesktopCliAction.HIDE.requiresRunningApp)
        assertTrue(DesktopCliAction.QUIT.requiresRunningApp)
        assertTrue(DesktopCliAction.STATUS.requiresRunningApp)
        assertFalse(DesktopCliAction.SHOW.requiresRunningApp)
        assertFalse(DesktopCliAction.TOGGLE.requiresRunningApp)
        assertFalse(DesktopCliAction.BACKGROUND.requiresRunningApp)
        assertTrue(DesktopCliAction.BACKGROUND.startsHidden)
        assertTrue(DesktopCliAction.PLAY_PAUSE.startsHidden)
        assertTrue(DesktopCliAction.NEXT.startsHidden)
        assertFalse(DesktopCliAction.SHOW.startsHidden)
        assertFalse(DesktopCliAction.TOGGLE.startsHidden)
        assertTrue(DesktopCliAction.NEXT.isTransport)
        assertFalse(DesktopCliAction.STATUS.isTransport)
        assertFalse(DesktopCliAction.BACKGROUND.isTransport)
    }

    @Test fun wireNamesRoundTrip() {
        for (action in DesktopCliAction.entries) {
            assertEquals(action, DesktopCliAction.fromWire(action.wireName))
            assertEquals(action, DesktopCliAction.fromWire(" ${action.wireName.lowercase()} "))
        }
        assertEquals(null, DesktopCliAction.fromWire(""))
        assertEquals(null, DesktopCliAction.fromWire("EXEC rm -rf"))
    }
}
