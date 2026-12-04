package com.gpo.yoin.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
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
import com.gpo.yoin.desktop.player.RoutingDesktopPlayer
import com.gpo.yoin.desktop.player.createDesktopPlayer
import com.gpo.yoin.desktop.spotify.SpotifyAuthConfig
import com.gpo.yoin.desktop.spotify.SpotifyConnectPlayer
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
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // Spotify plays in the Spotify app or on a Connect speaker; Yoin drives it (SpotifyConnectPlayer).
    var appRef: YoinApp? = null
    val spotify = SpotifyConnectPlayer(appScope, visible = { appRef?.windowVisible != false })
    val app = YoinApp(
        store = LocalStore(LocalStore.defaultFile()),
        secrets = if (com.gpo.yoin.desktop.app.DevHooks.usesMemorySecrets) com.gpo.yoin.desktop.data.InMemorySecretStore() else KeychainSecretStore(),
        appleTokens = AppleMusicTokens,
        player = RoutingDesktopPlayer(player, spotify),
        scope = appScope,
        openUrl = ::openInBrowser,
        launchSpotify = ::launchSpotifyApp,
    )
    appRef = app
    // yoin://auth/spotify/callback comes back here (CFBundleURLTypes in the app's Info.plist).
    runCatching {
        val desktop = java.awt.Desktop.getDesktop()
        if (desktop.isSupported(java.awt.Desktop.Action.APP_OPEN_URI)) desktop.setOpenURIHandler { e -> app.handleOpenUri(e.uri.toString()) }
    }
    Runtime.getRuntime().addShutdownHook(Thread { app.store.flush() })
    com.gpo.yoin.desktop.app.DevHooks.start(app)
    shell(app)
}

/** Spotify's sign-in page in the default browser. */
private fun openInBrowser(url: String) {
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
        .onFailure { ProcessBuilder("/usr/bin/open", url).start() }
}

/**
 * Opens the Spotify app (`open -b com.spotify.client`) — only from the user's click on Open Spotify. Against a fake
 * Spotify server (development) it never touches the real app: the fake is told instead, and adds a device.
 */
private fun launchSpotifyApp() {
    if (SpotifyAuthConfig.isFake) {
        Thread {
            runCatching {
                val c = java.net.URI(SpotifyAuthConfig.apiBase() + "/_dev/open-spotify").toURL().openConnection() as java.net.HttpURLConnection
                c.requestMethod = "POST"
                c.responseCode
            }
            System.err.println("yoin.spotify: fake server — would open com.spotify.client")
        }.start()
        return
    }
    runCatching { ProcessBuilder("/usr/bin/open", "-b", "com.spotify.client").start() }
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
        // Spotify is read every second only while the window is on screen.
        LaunchedEffect(state) { snapshotFlow { state.isMinimized }.collect { app.windowVisible = !it } }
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
