package com.gpo.yoin.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Yoin's AppUserModelID (YOI-80): set only by the packaged app on Windows, and the same id as the MSI's shortcuts. */
class WindowsAppIdentityTest {
    @Test
    fun should_doNothing_when_notWindowsOrNotPackaged() {
        assertNull(WindowsAppIdentity.apply(windows = false, packaged = true))
        assertNull(WindowsAppIdentity.apply(windows = true, packaged = false))
        // Tests run unpackaged (no jpackage launcher): the real call is a no-op too, on any OS.
        assertNull(WindowsAppIdentity.apply())
    }

    @Test
    fun should_stampTheSameIdOnTheMsiShortcuts_asTheAppGivesItself() {
        // build.gradle.kts hands its windowsAppId to scripts/windows/msi-app-id.ps1; the two must never drift apart.
        val build = File("build.gradle.kts").readText()
        assertTrue(build.contains("val windowsAppId = \"${WindowsAppIdentity.APP_ID}\""), "build.gradle.kts stamps ${WindowsAppIdentity.APP_ID}")
        assertTrue(File("../scripts/windows/msi-app-id.ps1").isFile)
    }

    @Test
    fun should_keepAStableReverseDomainId() {
        // An AppUserModelID: at most 128 characters, no spaces, dotted (Company.Product…). Changing it orphans pinned icons.
        assertEquals("com.gpo.yoin.Yoin", WindowsAppIdentity.APP_ID)
        assertTrue(WindowsAppIdentity.APP_ID.length <= 128 && ' ' !in WindowsAppIdentity.APP_ID)
    }
}
