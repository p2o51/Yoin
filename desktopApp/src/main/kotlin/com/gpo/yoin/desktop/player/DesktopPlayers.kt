package com.gpo.yoin.desktop.player

/**
 * The app's player: [MacDesktopPlayer] when libYoinMacPlayer.dylib is loaded (a Mac with the Swift
 * library built or bundled), else [FakeDesktopPlayer] (silent) when [fallbackToFake], else null.
 */
fun createDesktopPlayer(fallbackToFake: Boolean = true): DesktopPlayer? =
    JnaMacPlayerNative.loadOrNull()?.let(::MacDesktopPlayer)
        ?: if (fallbackToFake) {
            System.err.println("[DesktopPlayer] libYoinMacPlayer.dylib not loaded; using the silent FakeDesktopPlayer")
            FakeDesktopPlayer()
        } else {
            null
        }
