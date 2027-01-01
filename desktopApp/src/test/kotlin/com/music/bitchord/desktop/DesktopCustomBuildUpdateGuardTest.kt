package com.music.bitchord.desktop

import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopCustomBuildUpdateGuardTest {
    @Test fun customBuildFlagDisablesUpstreamDiscoveryAndInstallation() {
        val previousFlag = System.getProperty(DesktopUpdateService.CUSTOM_BUILD_PROPERTY)
        val previousVersion = System.getProperty("bitchord.version")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val dir = Files.createTempDirectory("bitchord-custom-update-test")
        try {
            System.setProperty(DesktopUpdateService.CUSTOM_BUILD_PROPERTY, "true")
            assertTrue(DesktopUpdateService.isCustomBuild)

            var discoverCalls = 0
            val service = DesktopUpdateService(
                installation = UpdateInstallation(UpdateFormat.APPIMAGE),
                discover = { _, _ -> discoverCalls++; null },
                scope = scope,
                directory = dir,
            )
            assertFalse(service.canAutoInstall)

            service.startup()
            assertEquals(UpdatePhase.IDLE, service.state.value.phase)

            service.check()
            assertEquals(UpdatePhase.UNSUPPORTED, service.state.value.phase)
            assertTrue(service.state.value.error.orEmpty().contains("custom", ignoreCase = true))
            assertEquals(0, discoverCalls)

            service.install(onExit = { error("a custom build must never trigger the update installer") })
            assertEquals(UpdatePhase.UNSUPPORTED, service.state.value.phase)

            // The -hypr version suffix also marks the fork build when the property is absent.
            System.clearProperty(DesktopUpdateService.CUSTOM_BUILD_PROPERTY)
            System.setProperty("bitchord.version", "1.11.1-hypr")
            assertTrue(DesktopUpdateService.isCustomBuild)

            System.setProperty("bitchord.version", "1.11.1")
            assertFalse(DesktopUpdateService.isCustomBuild)
        } finally {
            restore(DesktopUpdateService.CUSTOM_BUILD_PROPERTY, previousFlag)
            restore("bitchord.version", previousVersion)
            scope.cancel()
            dir.toFile().deleteRecursively()
        }
    }

    private fun restore(key: String, value: String?) {
        if (value == null) System.clearProperty(key) else System.setProperty(key, value)
    }
}
