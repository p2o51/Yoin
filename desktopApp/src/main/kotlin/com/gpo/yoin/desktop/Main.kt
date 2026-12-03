package com.gpo.yoin.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

fun main() {
    // Headless MusicKit check from inside the packaged app: -Dyoin.musickitSelfTest=<catalog song id>.
    com.gpo.yoin.desktop.musickit.AppleMusicBridge.setting("yoin.musickitSelfTest")?.let { songId ->
        Thread { com.gpo.yoin.desktop.musickit.AppleMusicBridge.selfTest(songId) }.start()
    }
    // Hidden end-to-end check of the Mac player (MusicKit → AVQueuePlayer, Now Playing): YOIN_PLAYERSELFTEST=1.
    if (com.gpo.yoin.desktop.mac.YoinMac.setting("yoin.playerSelfTest") != null) {
        com.gpo.yoin.desktop.player.PlayerSelfTest.start()
    }
    shell()
}

private fun shell() = application {
    val state = rememberWindowState(
        size = DpSize(1440.dp, 900.dp),
        position = WindowPosition.PlatformDefault,
    )
    Window(onCloseRequest = ::exitApplication, state = state, title = "Yoin") {
        // Let Compose draw under the macOS title bar, like the Android desktop
        // caption (DesktopCaption.kt): the rail starts at the window top.
        window.rootPane.putClientProperty("apple.awt.fullWindowContent", true)
        window.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
        window.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
        YoinDesktopShell()
    }
}
