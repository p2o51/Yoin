package com.gpo.yoin.desktop

import com.gpo.yoin.desktop.res.yoin_app_icon
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.WindowPlacement
import com.gpo.yoin.desktop.about.AboutContent
import com.gpo.yoin.desktop.about.LicensesContent
import com.gpo.yoin.desktop.about.OssCatalog
import com.gpo.yoin.desktop.app.WindowCommands
import com.gpo.yoin.desktop.app.WindowFrame
import com.gpo.yoin.desktop.app.WindowFrames
import com.gpo.yoin.desktop.res.app_about_title
import com.gpo.yoin.desktop.res.licenses_title
import com.gpo.yoin.desktop.shell.MacMenuBar
import com.gpo.yoin.desktop.shell.handleSideWindowShortcut
import com.gpo.yoin.desktop.theme.ReduceMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.gpo.yoin.desktop.app.SingleInstance
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.KeychainSecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.image.rememberCoverSeed
import com.gpo.yoin.desktop.musickit.AppleMusicTokens
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.already_running_body
import com.gpo.yoin.desktop.res.already_running_title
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
import kotlinx.coroutines.runBlocking
import kotlin.system.exitProcess
import org.jetbrains.compose.resources.getString

fun main(args: Array<String>) {
    // YOI-61: the mouse wheel scrolls per notch, at once (Compose desktop otherwise animates each notch for up to
    // 100 ms); a trackpad's precise deltas were already direct. Read by DesktopScrollConfig, before any window.
    System.setProperty("compose.scrolling.smooth.enabled", "false")
    // Before anything touches AWT: the menu bar is macOS's own (MacMenuBar), and the app menu says Yoin under
    // `gradle run` too (the packaged app's name comes from its bundle).
    System.setProperty("apple.laf.useScreenMenuBar", "true")
    System.setProperty("apple.awt.application.name", "Yoin")
    // Windows: Yoin's AppUserModelID before any window, so the media flyout, lock screen and taskbar name it "Yoin"
    // with its icon (through the MSI's shortcut), not "Yoin.exe" (YOI-80). A no-op elsewhere and under `gradle run`.
    val appId = WindowsAppIdentity.apply()
    // Errors and crashes go to ~/Library/Logs/Yoin Desktop/yoin.log, redacted (CrashLog).
    com.gpo.yoin.desktop.app.CrashLog.install()
    appId?.let { com.gpo.yoin.desktop.app.CrashLog.info("app", "AppUserModelID ${WindowsAppIdentity.APP_ID}: $it") }
    // Yoin.exe --selftest [--audible]: the Windows player's headless check (VlcSelfTest), then quit. No window, no
    // app data, so it also runs beside an open Yoin.
    if (com.gpo.yoin.desktop.player.VlcSelfTest.wanted(args)) {
        exitProcess(com.gpo.yoin.desktop.player.VlcSelfTest.run(args))
    }
    // -Dyoin.dev.latency=1: input → first changed frame (YOI-61; development only).
    com.gpo.yoin.desktop.app.LatencyProbe.install()
    // YOI-61 phase 2: hover prefetch holds its reads while the user scrolls; scroll bars follow macOS's style.
    com.gpo.yoin.desktop.app.ScrollActivity.install()
    com.gpo.yoin.desktop.theme.ScrollbarMode.refresh()
    // One Yoin per data dir: a second launch brings the first to the front (or says it's running) and quits.
    val storeFile = LocalStore.defaultFile()
    var bringToFront: () -> Unit = {}
    val instance = when (val o = SingleInstance.acquire(storeFile.parent) { bringToFront() }) {
        is SingleInstance.Outcome.Primary -> o.instance
        SingleInstance.Outcome.HandedOff -> {
            com.gpo.yoin.desktop.app.CrashLog.info("instance", "already running: brought the other window to the front")
            exitProcess(0)
        }
        SingleInstance.Outcome.Refused -> {
            com.gpo.yoin.desktop.app.CrashLog.warn("instance", "already running and not answering: quit")
            alreadyRunning()
            exitProcess(1)
        }
    }
    // VoiceOver reads Yoin's scores as their words ("7.3"), not a percentage of the slider (YOI-140); macOS only.
    MacSliderValues.install()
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
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + com.gpo.yoin.desktop.app.CrashLog.coroutineHandler)
    // Spotify plays in the Spotify app or on a Connect speaker; Yoin drives it (SpotifyConnectPlayer).
    var appRef: YoinApp? = null
    val store = LocalStore(storeFile)
    // Settings › Play through Spotify in the background (Mac): starts the Spotify app hidden when there's nowhere to
    // play. Against a fake Spotify server the fake is told instead (never the real app); elsewhere nothing runs.
    val spotifyBackground = com.gpo.yoin.desktop.spotify.SpotifyBackground(
        scope = appScope,
        host = if (SpotifyAuthConfig.isFake) FakeServerSpotifyApp else com.gpo.yoin.desktop.spotify.MacSpotifyAppHost.orNone(),
        enabled = { store.data.value.settings.spotifyBackground },
        yoinInputAgeS = YoinInput::ageSeconds,
    )
    YoinInput.install()
    val spotify = SpotifyConnectPlayer(appScope, visible = { appRef?.windowVisible != false }, background = spotifyBackground)
    // The Keychain on the Mac, DPAPI-encrypted files on Windows; elsewhere (Linux, not packaged yet) only for this run.
    val secrets = when {
        com.gpo.yoin.desktop.app.DevHooks.usesMemorySecrets -> com.gpo.yoin.desktop.data.InMemorySecretStore()
        // Another data folder (a test copy beside the installed app) keeps its sign-ins under a Keychain service of its own.
        DesktopOs.isMac -> KeychainSecretStore(KeychainSecretStore.serviceFor(storeFile.parent, DesktopOs.dataDir()))
        DesktopOs.isWindows -> com.gpo.yoin.desktop.data.DpapiSecretStore(storeFile.parent.resolve("secrets"))
        else -> com.gpo.yoin.desktop.data.InMemorySecretStore()
    }
    // Cloud sync with Android (Google Drive appDataFolder); off until the user turns it on in Settings.
    val cloudSync = com.gpo.yoin.desktop.sync.MacCloudSync(
        store = store,
        secrets = secrets,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.gpo.yoin.desktop.app.CrashLog.coroutineHandler),
        // Against a fake Google (development) the sign-in page is followed here instead of in a browser.
        openUrl = { url -> if (com.gpo.yoin.desktop.sync.GoogleAuthConfig.isFake) followFakeGoogle(url) { appRef?.handleOpenUri(it) } else openInBrowser(url) },
        syncDir = com.gpo.yoin.desktop.sync.MacCloudSync.defaultSyncDir(),
        backupDir = com.gpo.yoin.desktop.sync.MacCloudSync.defaultBackupDir(),
    )
    // Downloads next to store.json (in %LOCALAPPDATA% on Windows, moved there once from a roaming %APPDATA%\Yoin);
    // the audio cache with the other caches (not backed up, not roamed).
    val downloads = com.gpo.yoin.desktop.offline.DesktopDownloads(
        com.gpo.yoin.desktop.offline.DesktopDownloads.migrateDownloads(
            from = storeFile.parent.resolve("Downloads"),
            to = com.gpo.yoin.desktop.offline.DesktopDownloads.defaultDownloadsDir(storeFile),
        ),
        com.gpo.yoin.desktop.offline.DesktopDownloads.defaultCacheDir(com.gpo.yoin.desktop.data.LibraryCache.defaultDir()),
    )
    // DLNA speakers on the network for Navidrome / Subsonic songs (Android's DlnaManager); discovery only when the
    // Play on popover asks.
    val routing = RoutingDesktopPlayer(player, spotify, com.gpo.yoin.desktop.dlna.DlnaCast(appScope))
    // Sing (karaoke with the vocal separated on this Mac): the Swift player only; none on Windows yet.
    val sing = com.gpo.yoin.desktop.player.sing.DesktopSing.create(
        mac = player as? com.gpo.yoin.desktop.player.MacDesktopPlayer,
        playback = routing.state,
        downloads = downloads,
        cacheRoot = com.gpo.yoin.desktop.data.LibraryCache.defaultDir(),
        scope = appScope,
        onSpeaker = { routing.onDlna },
    )
    val app = YoinApp(
        store = store,
        secrets = secrets,
        appleTokens = AppleMusicTokens,
        player = routing,
        sing = sing,
        scope = appScope,
        openUrl = ::openInBrowser,
        launchSpotify = ::launchSpotifyApp,
        openSoundSettings = ::openSoundSettings,
        cloudSync = cloudSync,
        revealFile = ::revealInFinder,
        downloads = downloads,
        // Open in Spotify shows Spotify: a hidden start stops keeping it hidden.
        openExternal = { url -> spotifyBackground.stopHiding(); openServicePage(url) },
        // Library's lists and covers are kept in the cache folder: a launch shows the last library at once.
        libraryCache = com.gpo.yoin.desktop.data.LibraryCache(com.gpo.yoin.desktop.data.LibraryCache.defaultDir()),
        // Audio files put in the Inbox are copied beside the store (Inbox phase 2).
        inboxAudioDir = storeFile.parent.resolve("inbox-audio"),
        // …and its screenshots and photos (YOI-97).
        inboxImageDir = storeFile.parent.resolve("inbox-images"),
    )
    com.gpo.yoin.desktop.image.CoverImages.useDiskCache(com.gpo.yoin.desktop.data.LibraryCache.defaultDir().resolve("covers"))
    appRef = app
    bringToFront = { app.windows.showMain() }
    // yoin://auth/spotify/callback and Google's com.googleusercontent.apps.…:/oauthredirect come back here
    // (CFBundleURLTypes in the app's Info.plist). Windows registers no scheme: its sign-ins come back to a loopback
    // listener instead (auth/LoopbackRedirect.kt).
    runCatching {
        val desktop = java.awt.Desktop.getDesktop()
        if (desktop.isSupported(java.awt.Desktop.Action.APP_OPEN_URI)) desktop.setOpenURIHandler { e -> app.handleOpenUri(e.uri.toString()) }
    }
    Runtime.getRuntime().addShutdownHook(
        Thread {
            app.store.flush()
            instance.close()
        },
    )
    cloudSync.start()
    com.gpo.yoin.desktop.app.DevHooks.start(app)
    shell(app)
}

/**
 * A fake Google's authorize page (scripts/mac/mock_google_oauth.py), followed without a browser: its 302 to the
 * client's URL scheme goes to the same handler macOS calls. Never used against the real Google.
 */
private fun followFakeGoogle(url: String, handle: (String) -> Unit) {
    Thread {
        runCatching {
            val c = java.net.URI(url).toURL().openConnection() as java.net.HttpURLConnection
            c.instanceFollowRedirects = false
            val location = c.getHeaderField("Location")
            c.disconnect()
            // Off the Mac it redirects to the loopback listener: GET it, as the browser would.
            if (location != null) {
                if (com.gpo.yoin.desktop.auth.LoopbackRedirect.isLoopback(location)) com.gpo.yoin.desktop.auth.LoopbackRedirect.deliver(location) else handle(location)
            }
        }.onFailure { System.err.println("yoin.google: fake sign-in page failed: ${it.message}") }
    }.start()
}

/** Another Yoin holds the data dir and didn't answer: say so (a dialog; stderr when there is no screen). */
private fun alreadyRunning() {
    val (title, text) = runBlocking { getString(Res.string.already_running_title) to getString(Res.string.already_running_body) }
    if (java.awt.GraphicsEnvironment.isHeadless()) {
        System.err.println("$title $text")
        return
    }
    runCatching { javax.swing.JOptionPane.showMessageDialog(null, text, title, javax.swing.JOptionPane.INFORMATION_MESSAGE) }
}

/** Shows [path] selected in a Finder window (the store notice's Show in Finder; Explorer on Windows) — only from that click. */
private fun revealInFinder(path: java.nio.file.Path) {
    runCatching {
        when {
            DesktopOs.isMac -> ProcessBuilder("/usr/bin/open", "-R", path.toString()).start()
            DesktopOs.isWindows -> ProcessBuilder("explorer.exe", "/select,", path.toString()).start()
            else -> java.awt.Desktop.getDesktop().open(path.parent.toFile())
        }
    }
}

/** Spotify's sign-in page in the default browser. */
private fun openInBrowser(url: String) {
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
        .onFailure { if (DesktopOs.isMac) runCatching { ProcessBuilder("/usr/bin/open", url).start() } }
}

/**
 * Open in Spotify / Apple Music (Android's ACTION_VIEW on the page's link, which the service's app takes): an
 * open.spotify.com page goes to the Spotify app as its `spotify:` URI when the app is installed, else to the browser;
 * a music.apple.com page goes to the browser, which hands it to Music. Against the fake Spotify server nothing opens.
 */
private fun openServicePage(url: String) {
    if (SpotifyAuthConfig.isFake && url.startsWith("https://open.spotify.com/")) {
        System.err.println("yoin.spotify: fake server — would open $url")
        return
    }
    val spotify = Regex("^https://open\\.spotify\\.com/(album|artist|playlist|track)/([A-Za-z0-9]+)").find(url)
    Thread {
        val viaApp = spotify != null && DesktopOs.isMac && runCatching {
            ProcessBuilder("/usr/bin/open", "-b", "com.spotify.client", "spotify:${spotify.groupValues[1]}:${spotify.groupValues[2]}")
                .redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
        if (!viaApp) openInBrowser(url)
    }.start()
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
    runCatching {
        if (DesktopOs.isMac) ProcessBuilder("/usr/bin/open", "-b", "com.spotify.client").start() else java.awt.Desktop.getDesktop().browse(java.net.URI("spotify:"))
    }
}

/**
 * The Spotify app for background playback against a fake Spotify server (development): "starting" it posts the fake's
 * `/_dev/open-spotify` (adds this Mac's device), so the real Spotify app is never launched or hidden.
 */
private object FakeServerSpotifyApp : com.gpo.yoin.desktop.spotify.SpotifyAppHost {
    override val supported = true
    override fun installed() = true
    override fun launchHidden(): com.gpo.yoin.desktop.spotify.SpotifyAppLaunch {
        launchSpotifyApp()
        System.err.println("yoin.spotify: fake server — would start com.spotify.client hidden")
        return com.gpo.yoin.desktop.spotify.SpotifyAppLaunch.STARTED
    }
    override fun state(): com.gpo.yoin.desktop.spotify.SpotifyAppState? = null
    override fun hide() = Unit
    override fun secondsSinceUserInput() = Double.POSITIVE_INFINITY
}

/**
 * When Yoin's own windows last got a click or key press (an AWT listener), so background playback can tell a click in
 * Yoin from a Dock click on Spotify ([com.gpo.yoin.desktop.spotify.SpotifyHideRule]).
 */
private object YoinInput {
    @Volatile
    private var lastNanos = 0L

    fun ageSeconds(): Double = if (lastNanos == 0L) Double.POSITIVE_INFINITY else (System.nanoTime() - lastNanos) / 1e9

    fun install() {
        if (java.awt.GraphicsEnvironment.isHeadless()) return
        runCatching {
            java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(
                { e ->
                    if (e.id == java.awt.event.MouseEvent.MOUSE_PRESSED || e.id == java.awt.event.KeyEvent.KEY_PRESSED) lastNanos = System.nanoTime()
                },
                java.awt.AWTEvent.MOUSE_EVENT_MASK or java.awt.AWTEvent.KEY_EVENT_MASK,
            )
        }
    }
}

/** macOS's Sound settings (the Devices popover's AirPlay & Bluetooth hand-off) — only from that click. */
private fun openSoundSettings() {
    runCatching {
        if (DesktopOs.isMac) {
            ProcessBuilder("/usr/bin/open", "x-apple.systempreferences:com.apple.Sound-Settings.extension").start()
        } else if (DesktopOs.isWindows) {
            java.awt.Desktop.getDesktop().browse(java.net.URI("ms-settings:sound"))
        }
    }
}

/** Opens [dir] in Finder (Help › Show Error Log in Finder): the log file selected when there is one. Only from that click. */
private fun showLogFolder(dir: java.nio.file.Path) {
    runCatching {
        java.nio.file.Files.createDirectories(dir)
        val log = dir.resolve("yoin.log")
        if (java.nio.file.Files.exists(log)) revealInFinder(log) else java.awt.Desktop.getDesktop().open(dir.toFile())
    }
}

/** The window under [e]'s component. */
private fun windowOf(e: java.awt.event.KeyEvent): java.awt.Window? =
    e.component?.let { javax.swing.SwingUtilities.getWindowAncestor(it) ?: it as? java.awt.Window }

/**
 * The title bar / taskbar icon off the Mac (Windows showed Java's cup, YOI-75); the Mac's comes from the app bundle.
 */
@androidx.compose.runtime.Composable
private fun windowIcon(): androidx.compose.ui.graphics.painter.Painter? =
    if (DesktopOs.isMac) null else org.jetbrains.compose.resources.painterResource(com.gpo.yoin.desktop.res.Res.drawable.yoin_app_icon)

/** Compose draws under a transparent title bar (the About and licenses windows, like the main one's top row). */
private fun java.awt.Window.fullContent() {
    (this as? javax.swing.RootPaneContainer)?.rootPane?.apply {
        putClientProperty("apple.awt.fullWindowContent", true)
        putClientProperty("apple.awt.transparentTitleBar", true)
        putClientProperty("apple.awt.windowTitleVisible", false)
    }
}

@OptIn(kotlinx.coroutines.FlowPreview::class)
private fun shell(app: YoinApp) = application {
    val devW = com.gpo.yoin.desktop.app.DevHooks.setting("yoin.windowWidth")?.toIntOrNull()
    val devH = com.gpo.yoin.desktop.app.DevHooks.setting("yoin.windowHeight")?.toIntOrNull()
    val fixedSize = devW != null || devH != null
    // Where the window was left, on the display it was on (Settings.windowFrames); a dev size wins and isn't kept.
    val restored = remember {
        if (fixedSize) {
            null
        } else {
            val settings = app.store.data.value.settings
            WindowFrames.restore(settings.windowFrames, settings.windowScreen, WindowFrames.screens(), ShellLayout.MIN_WINDOW_W.toInt(), ShellLayout.MIN_WINDOW_H.toInt())
        }
    }
    val state = rememberWindowState(
        size = restored?.let { DpSize(it.width.dp, it.height.dp) } ?: DpSize((devW ?: 1440).dp, (devH ?: 900).dp),
        position = restored?.let { WindowPosition(it.x.dp, it.y.dp) } ?: WindowPosition(Alignment.Center),
    )
    // Closing the main window hides it and the music keeps playing (as Music.app does); the Dock icon, Window › Yoin
    // (⌘0) or a second launch bring it back; ⌘Q quits.
    var mainShown by remember { mutableStateOf(true) }
    var mainWindow by remember { mutableStateOf<java.awt.Window?>(null) }
    var aboutWindow by remember { mutableStateOf<java.awt.Window?>(null) }
    var licensesWindow by remember { mutableStateOf<java.awt.Window?>(null) }
    var aboutFront by remember { mutableStateOf(0) }
    var licensesFront by remember { mutableStateOf(0) }
    val menuBar = remember { MacMenuBar(app) }
    val windows = remember {
        object : WindowCommands {
            override val mainShown: Boolean get() = mainShown

            override fun showMain() {
                mainShown = true
                state.isMinimized = false
                javax.swing.SwingUtilities.invokeLater {
                    mainWindow?.let { w ->
                        w.isVisible = true
                        w.toFront()
                        w.requestFocus()
                    }
                    runCatching { java.awt.Desktop.getDesktop().requestForeground(true) }
                }
            }

            private fun hideMain() {
                mainShown = false
                app.store.flush()
            }

            private fun keyWindow(): java.awt.Window? = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow

            override fun closeKeyWindow() {
                when (keyWindow()) {
                    aboutWindow -> app.aboutOpen = false
                    licensesWindow -> app.licensesOpen = false
                    mainWindow -> hideMain()
                    else -> Unit
                }
            }

            override fun minimizeKeyWindow() {
                val w = keyWindow() ?: return
                if (w == mainWindow) state.isMinimized = true else (w as? java.awt.Frame)?.extendedState = java.awt.Frame.ICONIFIED
            }

            override fun zoomKeyWindow() {
                val w = keyWindow() ?: return
                if (w == mainWindow) {
                    state.placement = if (state.placement == WindowPlacement.Maximized) WindowPlacement.Floating else WindowPlacement.Maximized
                } else if (w == licensesWindow) {
                    (w as? java.awt.Frame)?.let { f -> f.extendedState = if (f.extendedState and java.awt.Frame.MAXIMIZED_BOTH != 0) java.awt.Frame.NORMAL else java.awt.Frame.MAXIMIZED_BOTH }
                }
            }

            override fun bringAllToFront() {
                listOfNotNull(licensesWindow, aboutWindow, mainWindow.takeIf { mainShown }).forEach { it.toFront() }
                runCatching { java.awt.Desktop.getDesktop().requestForeground(true) }
            }

            override fun showAbout() {
                app.aboutOpen = true
                aboutFront++
            }

            override fun showLicenses() {
                app.licensesOpen = true
                licensesFront++
            }

            override fun showLogs() = showLogFolder(com.gpo.yoin.desktop.app.CrashLog.defaultDir())

            override fun openHelp() = openInBrowser(com.gpo.yoin.desktop.about.YOIN_DOCS)

            override fun sendEditKey(keyCode: Int, shift: Boolean) {
                val owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner ?: return
                var mods = DesktopOs.shortcutMask
                if (shift) mods = mods or java.awt.event.KeyEvent.SHIFT_DOWN_MASK
                val now = System.currentTimeMillis()
                owner.dispatchEvent(java.awt.event.KeyEvent(owner, java.awt.event.KeyEvent.KEY_PRESSED, now, mods, keyCode, java.awt.event.KeyEvent.CHAR_UNDEFINED))
                owner.dispatchEvent(java.awt.event.KeyEvent(owner, java.awt.event.KeyEvent.KEY_RELEASED, now, mods, keyCode, java.awt.event.KeyEvent.CHAR_UNDEFINED))
            }
        }
    }
    app.windows = windows
    // macOS's app menu (About Yoin, Settings…, Quit Yoin), the Dock icon (a click reopens the window; its menu plays),
    // and the bar macOS shows while no Yoin window is open.
    DisposableEffect(Unit) {
        runCatching {
            val desktop = java.awt.Desktop.getDesktop()
            if (desktop.isSupported(java.awt.Desktop.Action.APP_ABOUT)) desktop.setAboutHandler { windows.showAbout() }
            if (desktop.isSupported(java.awt.Desktop.Action.APP_PREFERENCES)) {
                desktop.setPreferencesHandler {
                    windows.showMain()
                    app.nav.go(com.gpo.yoin.desktop.app.Route.Settings)
                }
            }
            if (desktop.isSupported(java.awt.Desktop.Action.APP_QUIT_HANDLER)) {
                desktop.setQuitHandler { _, response ->
                    app.shutdown()
                    response.performQuit()
                }
            }
            if (desktop.isSupported(java.awt.Desktop.Action.APP_EVENT_REOPENED)) {
                desktop.addAppEventListener(java.awt.desktop.AppReopenedListener { windows.showMain() })
            }
            if (desktop.isSupported(java.awt.Desktop.Action.APP_MENU_BAR)) desktop.setDefaultMenuBar(menuBar.create())
        }.onFailure { com.gpo.yoin.desktop.app.CrashLog.warn("menu", "app menu handlers: ${it.message}") }
        runCatching {
            if (java.awt.Taskbar.isTaskbarSupported() && java.awt.Taskbar.getTaskbar().isSupported(java.awt.Taskbar.Feature.MENU)) {
                java.awt.Taskbar.getTaskbar().menu = menuBar.createDockMenu()
            }
        }
        onDispose { }
    }
    LaunchedEffect(Unit) { menuBar.watch() }
    // Reduce motion: read again whenever a Yoin window comes forward and every few seconds.
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(5_000)
            ReduceMotion.refresh()
            com.gpo.yoin.desktop.theme.ScrollbarMode.refresh()
        }
    }
    // The shortcuts at AWT level: they work whatever Compose node (or none) holds focus. The main window takes them
    // all (handleShortcut); the About and licenses windows the window and playback chords (handleSideWindowShortcut).
    DisposableEffect(Unit) {
        val kfm = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
        val dispatcher = java.awt.KeyEventDispatcher { e ->
            when (windowOf(e)) {
                null -> false
                mainWindow -> handleShortcut(app, e)
                aboutWindow, licensesWindow -> handleSideWindowShortcut(app, e)
                else -> false
            }
        }
        kfm.addKeyEventDispatcher(dispatcher)
        onDispose { kfm.removeKeyEventDispatcher(dispatcher) }
    }
    // YOI-61 phase 4: collect only the two slices the window root needs (playing cover URL + theme mode) so
    // routine clicks (libraryOpens), volume drags, play/pause, plays and ratings never recompose the window root.
    val coverUrl by remember(app) { app.playback.map { it.current?.coverUrl }.distinctUntilChanged() }
        .collectAsState(app.playback.value.current?.coverUrl)
    val themeModeName by remember(app) { app.store.data.map { it.settings.themeMode }.distinctUntilChanged() }
        .collectAsState(app.store.data.value.settings.themeMode)
    val seed = rememberCoverSeed(coverUrl) ?: YoinVioletSeed
    val mode = remember(themeModeName) { runCatching { ThemeMode.valueOf(themeModeName) }.getOrDefault(ThemeMode.SYSTEM) }
    androidx.compose.runtime.SideEffect { com.gpo.yoin.desktop.app.LatencyProbe.count("shell.root") }
    Window(
        onCloseRequest = {
            if (DesktopOs.isMac) {
                // The red button and ⌘W hide the window; playback goes on (Quit is ⌘Q).
                mainShown = false
                app.store.flush()
            } else {
                // Windows and Linux have no app menu's Quit or Dock icon to come back from: closing the window quits.
                app.shutdown()
                exitApplication()
            }
        },
        visible = mainShown,
        state = state,
        title = "Yoin",
        icon = windowIcon(),
    ) {
        // Compose draws under the title bar; the top row is the title bar (TitleBar.kt).
        window.rootPane.putClientProperty("apple.awt.fullWindowContent", true)
        window.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
        window.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
        window.minimumSize = Dimension(ShellLayout.MIN_WINDOW_W.toInt(), ShellLayout.MIN_WINDOW_H.toInt())
        val bridge = remember { TitleBarBridge(window) }
        DisposableEffect(Unit) {
            mainWindow = window
            com.gpo.yoin.desktop.app.LatencyProbe.window = window
            // Windows' media flyout and media keys (System Media Transport Controls) belong to this window; nothing elsewhere.
            com.gpo.yoin.desktop.player.SystemMediaControls.attachWindow(window)
            // Windows: no menu bar under the title bar (51, YOI-75: Windows apps don't have one). Every command is a
            // shortcut (handled at AWT level, handleShortcut), a control in the window or in Settings (About, licenses,
            // error log). The Mac keeps its menu bar.
            val bar = if (DesktopOs.isMac) menuBar.create().also { window.jMenuBar = it } else null
            onDispose {
                mainWindow = null
                bar?.let(menuBar::release)
            }
        }
        // A second launch of Yoin brings this window to the front (SingleInstance).
        DisposableEffect(Unit) {
            app.bringToFront = { javax.swing.SwingUtilities.invokeLater { windows.showMain() } }
            onDispose { app.bringToFront = {} }
        }
        // Cloud sync's triggers (Android: the app coming to the foreground / going to the background); Reduce motion is
        // read again when the window comes forward (the user may have just changed it in System Settings).
        DisposableEffect(Unit) {
            val focus = object : java.awt.event.WindowAdapter() {
                override fun windowGainedFocus(e: java.awt.event.WindowEvent) {
                    ReduceMotion.refresh()
                    com.gpo.yoin.desktop.theme.ScrollbarMode.refresh()
                    app.cloudSync?.foreground()
                }
                override fun windowLostFocus(e: java.awt.event.WindowEvent) { app.cloudSync?.background() }
            }
            window.addWindowFocusListener(focus)
            onDispose { window.removeWindowFocusListener(focus) }
        }
        // Spotify is read every second only while the window is on screen.
        LaunchedEffect(state) { snapshotFlow { state.isMinimized || !mainShown }.collect { app.windowVisible = !it } }
        // The frame, kept per display once the window settles (not for a dev size).
        if (!fixedSize) {
            LaunchedEffect(state) {
                snapshotFlow { Triple(state.position, state.size, state.placement) }
                    .debounce(600)
                    .collect { (p, size, placement) ->
                        if (placement != WindowPlacement.Floating || state.isMinimized || p !is WindowPosition.Absolute) return@collect
                        val frame = WindowFrame(p.x.value.roundToInt(), p.y.value.roundToInt(), size.width.value.roundToInt(), size.height.value.roundToInt())
                        val settings = app.store.data.value.settings
                        WindowFrames.remember(settings.windowFrames, frame, WindowFrames.screens())?.let { (frames, screen) ->
                            if (frames != settings.windowFrames || screen != settings.windowScreen) {
                                app.store.settings { it.copy(windowFrames = frames, windowScreen = screen) }
                            }
                        }
                    }
            }
        }
        YoinDesktopTheme(seed, mode) {
            WindowsChromeColors(window)
            CompositionLocalProvider(LocalTitleBar provides bridge) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                    YoinShell(app)
                    com.gpo.yoin.desktop.app.LatencyProbe.Overlay(app)
                }
            }
        }
    }
    if (app.aboutOpen) {
        Window(
            onCloseRequest = { app.aboutOpen = false },
            state = rememberWindowState(size = DpSize(380.dp, 540.dp), position = WindowPosition(Alignment.Center)),
            title = runBlocking { getString(Res.string.app_about_title) },
            resizable = false,
            icon = windowIcon(),
        ) {
            DisposableEffect(Unit) {
                window.fullContent()
                aboutWindow = window
                // The Mac's menu bar follows the key window, so each window carries it; on Windows it's the main
                // window's alone (a menu bar inside the About box looked broken, YOI-75).
                val bar = if (DesktopOs.isMac) menuBar.create().also { window.jMenuBar = it } else null
                onDispose {
                    aboutWindow = null
                    bar?.let(menuBar::release)
                }
            }
            LaunchedEffect(aboutFront) { window.toFront() }
            YoinDesktopTheme(seed, mode) {
                WindowsChromeColors(window)
                AboutContent(openLicenses = windows::showLicenses, openUrl = ::openInBrowser)
            }
        }
    }
    if (app.licensesOpen) {
        Window(
            onCloseRequest = { app.licensesOpen = false },
            state = rememberWindowState(size = DpSize(900.dp, 640.dp), position = WindowPosition(Alignment.Center)),
            title = runBlocking { getString(Res.string.licenses_title) },
            icon = windowIcon(),
        ) {
            DisposableEffect(Unit) {
                window.fullContent()
                window.minimumSize = Dimension(640, 420)
                licensesWindow = window
                val bar = if (DesktopOs.isMac) menuBar.create().also { window.jMenuBar = it } else null
                onDispose {
                    licensesWindow = null
                    bar?.let(menuBar::release)
                }
            }
            LaunchedEffect(licensesFront) { window.toFront() }
            val components = remember { OssCatalog.all() }
            YoinDesktopTheme(seed, mode) {
                WindowsChromeColors(window)
                LicensesContent(components, openUrl = ::openInBrowser, initial = app.licensesInitial)
            }
        }
    }
}
