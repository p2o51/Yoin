package com.gpo.yoin.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.KeychainSecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.image.rememberCoverSeed
import com.gpo.yoin.desktop.musickit.AppleMusicTokens
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.createDesktopPlayer
import com.gpo.yoin.desktop.shell.LocalTitleBar
import com.gpo.yoin.desktop.shell.ShellLayout
import com.gpo.yoin.desktop.shell.TitleBarBridge
import com.gpo.yoin.desktop.shell.YoinShell
import com.gpo.yoin.desktop.shell.handleShortcut
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.desktop.theme.YoinVioletSeed
import java.awt.Dimension
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

fun main() {
    // Headless MusicKit check from inside the packaged app: -Dyoin.musickitSelfTest=<catalog song id>.
    com.gpo.yoin.desktop.musickit.AppleMusicBridge.setting("yoin.musickitSelfTest")?.let { songId ->
        Thread { com.gpo.yoin.desktop.musickit.AppleMusicBridge.selfTest(songId) }.start()
    }
    // Hidden end-to-end check of the Mac player (MusicKit → AVQueuePlayer, Now Playing): YOIN_PLAYERSELFTEST=1.
    if (com.gpo.yoin.desktop.mac.YoinMac.setting("yoin.playerSelfTest") != null) {
        com.gpo.yoin.desktop.player.PlayerSelfTest.start()
    }
    // -Dyoin.fakePlayer=1: the silent player even where the Swift library loads (UI work, screenshots).
    val player = if (com.gpo.yoin.desktop.app.DevHooks.setting("yoin.fakePlayer") != null) {
        FakeDesktopPlayer(scope = CoroutineScope(SupervisorJob() + Dispatchers.Default))
    } else {
        createDesktopPlayer() ?: FakeDesktopPlayer(scope = CoroutineScope(SupervisorJob() + Dispatchers.Default))
    }
    val app = YoinApp(
        store = LocalStore(LocalStore.defaultFile()),
        secrets = if (com.gpo.yoin.desktop.app.DevHooks.usesMemorySecrets) com.gpo.yoin.desktop.data.InMemorySecretStore() else KeychainSecretStore(),
        appleTokens = AppleMusicTokens,
        player = player,
    )
    Runtime.getRuntime().addShutdownHook(Thread { app.store.flush() })
    com.gpo.yoin.desktop.app.DevHooks.start(app)
    shell(app)
}

private fun shell(app: YoinApp) = application {
    val w = com.gpo.yoin.desktop.app.DevHooks.setting("yoin.windowWidth")?.toIntOrNull() ?: 1440
    val h = com.gpo.yoin.desktop.app.DevHooks.setting("yoin.windowHeight")?.toIntOrNull() ?: 900
    val state = rememberWindowState(size = DpSize(w.dp, h.dp), position = WindowPosition.PlatformDefault)
    Window(
        onCloseRequest = { app.shutdown(); exitApplication() },
        state = state,
        title = "Yoin",
    ) {
        // Compose draws under the title bar; the top row is the title bar (TitleBar.kt).
        window.rootPane.putClientProperty("apple.awt.fullWindowContent", true)
        window.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
        window.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
        window.minimumSize = Dimension(ShellLayout.MIN_WINDOW_W.toInt(), ShellLayout.MIN_WINDOW_H.toInt())
        val bridge = remember { TitleBarBridge(window) }
        // The shortcuts at AWT level: they work whatever Compose node (or none) holds focus.
        DisposableEffect(Unit) {
            val kfm = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
            val dispatcher = java.awt.KeyEventDispatcher { e ->
                e.component?.let { javax.swing.SwingUtilities.getWindowAncestor(it) ?: it as? java.awt.Window } == window && handleShortcut(app, e)
            }
            kfm.addKeyEventDispatcher(dispatcher)
            onDispose { kfm.removeKeyEventDispatcher(dispatcher) }
        }
        val playing by app.playback.collectAsState()
        val store by app.store.data.collectAsState()
        val seed = rememberCoverSeed(playing.current?.coverUrl) ?: YoinVioletSeed
        val mode = runCatching { ThemeMode.valueOf(store.settings.themeMode) }.getOrDefault(ThemeMode.SYSTEM)
        YoinDesktopTheme(seed, mode) {
            CompositionLocalProvider(LocalTitleBar provides bridge) {
                YoinShell(app)
            }
        }
    }
}
