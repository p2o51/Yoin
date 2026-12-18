package com.gpo.yoin.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.WString

/**
 * Yoin's identity to the Windows shell (YOI-80): the AppUserModelID [APP_ID]. Windows names and draws a process's
 * media session (the flyout, the lock screen), taskbar button and notifications after its AppUserModelID; without
 * one it falls back to the executable ("Yoin.exe", with a generic icon).
 *
 * Two halves, which must carry the same id:
 * - the process: [apply], first thing in main, before any window ([SetCurrentProcessExplicitAppUserModelID]);
 * - the Start menu (and desktop) shortcut the MSI installs carries it as its System.AppUserModel.ID property
 *   (scripts/windows/msi-app-id.ps1 adds it to the MSI after jpackage builds it). Windows maps the id to that
 *   shortcut's name ("Yoin") and icon.
 *
 * Only the packaged app sets it (`gradle run` and tests keep java.exe's own identity: no shortcut would name them).
 * Never change [APP_ID] casually: it is what ties the running app to its shortcut, pinned taskbar icons included.
 */
object WindowsAppIdentity {
    /** Yoin for Windows' AppUserModelID; build.gradle.kts stamps the same string on the MSI's shortcuts. */
    const val APP_ID = "com.gpo.yoin.Yoin"

    @Suppress("FunctionName")
    interface Shell32 : Library {
        fun SetCurrentProcessExplicitAppUserModelID(appId: WString): Int
    }

    /** Whether the app runs from its jpackage launcher (Yoin.exe), not `gradle run` or a test. */
    val isPackaged: Boolean get() = System.getProperty("jpackage.app-path") != null

    /**
     * Gives this process [APP_ID] on Windows when packaged; a no-op elsewhere. Returns what happened, for the log:
     * null when nothing was to be done, else "ok" or the failure.
     */
    fun apply(windows: Boolean = DesktopOs.isWindows, packaged: Boolean = isPackaged): String? {
        if (!windows || !packaged) return null
        return runCatching {
            val hr = Native.load("shell32", Shell32::class.java).SetCurrentProcessExplicitAppUserModelID(WString(APP_ID))
            if (hr < 0) "failed: 0x%08X".format(hr) else "ok"
        }.getOrElse { "failed: $it" }
    }
}
