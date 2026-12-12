package com.gpo.yoin.desktop.player

/** Whether the app runs on macOS (the Swift player) rather than Windows or Linux (libVLC). */
private val isMacOs: Boolean get() = com.gpo.yoin.desktop.DesktopOs.isMac

/**
 * The app's player: on the Mac [MacDesktopPlayer] when libYoinMacPlayer.dylib is loaded (the Swift library built or
 * bundled); on Windows and Linux [VlcDesktopPlayer] when libVLC loads (bundled with the Windows app, or installed).
 * Else [FakeDesktopPlayer] (silent) when [fallbackToFake], else null.
 */
fun createDesktopPlayer(fallbackToFake: Boolean = true): DesktopPlayer? {
    val player = if (isMacOs) {
        JnaMacPlayerNative.loadOrNull()?.let(::MacDesktopPlayer)
    } else {
        // vlcj is only on the classpath off the Mac; a build without it falls back like a missing libVLC.
        try {
            VlcDesktopPlayer.createOrNull()
        } catch (e: LinkageError) {
            System.err.println("[DesktopPlayer] vlcj not on the classpath: $e")
            null
        }
    }
    return player ?: if (fallbackToFake) {
        System.err.println("[DesktopPlayer] no native player (${if (isMacOs) "libYoinMacPlayer.dylib" else "libVLC"} not loaded); using the silent FakeDesktopPlayer")
        FakeDesktopPlayer()
    } else {
        null
    }
}
