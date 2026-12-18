package com.gpo.yoin.desktop

import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The OS the desktop app runs on, and what differs by it: where data, caches and logs live, and the shortcut key (⌘ on
 * the Mac, Ctrl on Windows and Linux). The Mac is the reference platform; Windows is in progress (docs/windows.md).
 */
object DesktopOs {
    private val name = System.getProperty("os.name").orEmpty()
    val isMac: Boolean = name.startsWith("Mac")
    val isWindows: Boolean = name.startsWith("Windows")

    /** The modifier menu shortcuts use: ⌘ on the Mac, Ctrl elsewhere. */
    val shortcutMask: Int = if (isMac) InputEvent.META_DOWN_MASK else InputEvent.CTRL_DOWN_MASK

    /** [e] has the shortcut modifier (⌘ / Ctrl) down. */
    fun isShortcutDown(e: KeyEvent): Boolean = if (isMac) e.isMetaDown else e.isControlDown

    private val home: String get() = System.getProperty("user.home")

    private fun env(key: String): String? = System.getenv(key)?.takeIf { it.isNotBlank() }

    /** Settings, accounts, notes: ~/Library/Application Support/Yoin Desktop, %APPDATA%\Yoin, ~/.local/share/Yoin. */
    fun dataDir(): Path = when {
        isMac -> Paths.get(home, "Library", "Application Support", "Yoin Desktop")
        isWindows -> Paths.get(env("APPDATA") ?: Paths.get(home, "AppData", "Roaming").toString(), "Yoin")
        else -> Paths.get(env("XDG_DATA_HOME") ?: Paths.get(home, ".local", "share").toString(), "Yoin")
    }

    /**
     * Big data that stays on this computer (downloads): the [dataDir] on the Mac and Linux, %LOCALAPPDATA%\Yoin on
     * Windows, where %APPDATA% is the roaming profile a domain may copy between machines.
     */
    fun localDataDir(): Path = if (isWindows) Paths.get(localAppData(), "Yoin") else dataDir()

    /** Caches: ~/Library/Caches/Yoin Desktop, %LOCALAPPDATA%\Yoin\Cache, ~/.cache/Yoin. */
    fun cacheDir(): Path = when {
        isMac -> Paths.get(home, "Library", "Caches", "Yoin Desktop")
        isWindows -> Paths.get(localAppData(), "Yoin", "Cache")
        else -> Paths.get(env("XDG_CACHE_HOME") ?: Paths.get(home, ".cache").toString(), "Yoin")
    }

    /** Logs: ~/Library/Logs/Yoin Desktop, %LOCALAPPDATA%\Yoin\Logs, ~/.local/state/Yoin/logs. */
    fun logDir(): Path = when {
        isMac -> Paths.get(home, "Library", "Logs", "Yoin Desktop")
        isWindows -> Paths.get(localAppData(), "Yoin", "Logs")
        else -> Paths.get(env("XDG_STATE_HOME") ?: Paths.get(home, ".local", "state").toString(), "Yoin", "logs")
    }

    private fun localAppData(): String = env("LOCALAPPDATA") ?: Paths.get(home, "AppData", "Local").toString()
}
