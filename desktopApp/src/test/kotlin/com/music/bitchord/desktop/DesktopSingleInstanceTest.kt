package com.music.bitchord.desktop

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DesktopSingleInstanceTest {
    @Test fun primaryAnswersForwardedCommandsAndClientOnlyActionsNeverBecomePrimary() {
        val dir = Files.createTempDirectory("bitchord-single-instance-test")
        try {
            // Client-only commands must not start the application when no owner exists.
            assertEquals(
                DesktopSingleInstance.Acquire.NotRunning,
                DesktopSingleInstance.acquire(
                    action = DesktopCliAction.STATUS.wireName,
                    allowPrimary = false,
                    dir = dir,
                ),
            )

            val primary = DesktopSingleInstance.acquire(
                action = DesktopCliAction.SHOW.wireName,
                allowPrimary = true,
                onCommand = { command -> "REPLY:$command" },
                dir = dir,
            )
            assertEquals(DesktopSingleInstance.Acquire.Primary, primary)
            val portFile = dir.resolve("instance.port")
            assertTrue(Files.isRegularFile(portFile), "the listening port must be published")

            // FileLock is owned per JVM, so a second acquire in this process behaves like another
            // BitChord process: it fails to claim the lock and forwards over the loopback socket.
            val forwarded = DesktopSingleInstance.acquire(
                action = DesktopCliAction.STATUS.wireName,
                allowPrimary = true,
                onCommand = { error("the client must not run the handler") },
                dir = dir,
            )
            val response = assertIs<DesktopSingleInstance.Acquire.Forwarded>(forwarded)
            assertEquals("REPLY:STATUS", response.response)

            // A client-only command also forwards (never takes ownership) while the app runs.
            val hide = DesktopSingleInstance.acquire(
                action = DesktopCliAction.HIDE.wireName,
                allowPrimary = false,
                onCommand = { command -> "REPLY:$command" },
                dir = dir,
            )
            val hideResponse = assertIs<DesktopSingleInstance.Acquire.Forwarded>(hide)
            assertEquals("REPLY:HIDE", hideResponse.response)
        } finally {
            DesktopSingleInstance.release()
        }
        assertFalse(Files.exists(dir.resolve("instance.port")), "release removes the published port file")
        // While no process owns the instance, client-only commands still never become primary.
        try {
            assertEquals(
                DesktopSingleInstance.Acquire.NotRunning,
                DesktopSingleInstance.acquire(
                    action = DesktopCliAction.QUIT.wireName,
                    allowPrimary = false,
                    dir = dir,
                ),
            )
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
