package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.RichTipSpec
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.store_restored
import com.gpo.yoin.desktop.res.store_show_file
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.dlna.DlnaCast
import com.gpo.yoin.desktop.dlna.FakeDlnaRenderer
import com.gpo.yoin.desktop.dlna.device
import com.gpo.yoin.desktop.player.RoutingDesktopPlayer
import com.gpo.yoin.desktop.spotify.SpotifyConnectPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.TrackRatingScale
import com.gpo.yoin.symbols.YoinSymbols
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every surface of the popup system in light and dark, in a window built like the prototype's (an album page's songs,
 * the bar), with the prototype's violet seed: PNGs for the before / after and the side-by-sides. Each also checks
 * where the surface sits (the queue and devices popovers on their keys, the tip under the rows it rings, the tooltip
 * over its key).
 */
@OptIn(ExperimentalTestApi::class)
class PopupShotsUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        subsonic = FakeSubsonicServer()
        val now = Instant.now()
        listOf(
            Triple("pl-night", "Night drive", 0L), Triple("pl-rain", "雨天适合", 1L), Triple("pl-city", "City pop finds", 3L),
            Triple("pl-focus", "Focus · deep work", 8L), Triple("pl-circles", "Circles · 2025", 9L),
        ).forEach { (id, name, days) ->
            subsonic.playlists[id] = FakeSubsonicServer.Playlist(name, "demo", java.util.concurrent.CopyOnWriteArrayList(List(days.toInt() * 7 + 12) { "x$it" } + if (id == "pl-rain") listOf(SONG) else emptyList()), now.minus(days, ChronoUnit.DAYS).toString())
        }
    }

    @AfterTest
    fun tearDown() {
        subsonic.close()
        renderers.forEach { it.close() }
        castScope.cancel()
        Locale.setDefault(savedLocale)
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private val titles = listOf("潮汐表", "北岸", "灯塔", "Glass Orchard", "夜航", "Night Ferry", "雾港", "Soda Light")

    /** DLNA renderers on the "network" of the devices shots (in-process, [FakeDlnaRenderer]). */
    private val renderers = mutableListOf<FakeDlnaRenderer>()
    private val castScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun app(cast: Boolean = false): Pair<YoinApp, List<TrackItem>> {
        val tracks = titles.mapIndexed { i, t ->
            TrackItem(
                DesktopTrack("al-yehang-t${i + 1}", DesktopSource.SUBSONIC, t, "林间", "夜航", null, 200_000L + i * 7_000, streamUrl = "${subsonic.url}/rest/stream?id=al-yehang-t${i + 1}"),
                number = i + 1, albumId = "al-yehang",
            )
        }
        subsonic.starred += SONG
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo"), Account("applemusic", AccountKind.APPLE_MUSIC, "Apple Music")),
                activeAccountId = "nav",
            )
        }
        store.settings { it.copy(volume = 0.68f, playMode = PlayMode.REPEAT_ALL.name, panelOpen = false, albumTipShown = true) }
        listOf(0 to 8.4f, 1 to 7.9f, 2 to 9.2f, 4 to 8.8f, 5 to 7.1f).forEach { (i, v) ->
            store.putRating(LocalRating("nav", "subsonic", tracks[i].track.id, v, TrackRatingScale.serverStars(v)))
        }
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(queue = tracks.map { it.track }, index = 2, isPlaying = true, positionMs = 36_000, positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 247_000),
        )
        val app = YoinApp(
            store, secrets, NoTokens,
            if (cast) {
                RoutingDesktopPlayer(
                    player, SpotifyConnectPlayer(castScope),
                    DlnaCast(castScope, discovery = { renderers.map { it.device() } }, pollMs = 250),
                )
            } else {
                player
            },
        )
        app.knowItems(tracks)
        return app to tracks
    }

    @Composable
    private fun Harness(app: YoinApp, tracks: List<TrackItem>, dark: Boolean) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                val labels = menuLabels()
                val scope = rememberCoroutineScope()
                val m = ShellLayout.compute(W.toFloat(), false, false)
                val c = MaterialTheme.colorScheme
                Box(Modifier.fillMaxSize().background(c.surfaceContainer)) {
                    Column(Modifier.fillMaxSize()) {
                        TitleRow(app, m)
                        Column(
                            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).clip(YoinShapeTokens.ExtraLarge)
                                .background(Brush.linearGradient(listOf(lerpTo(c.surfaceContainerLowest, c.primaryContainer, 0.42f), c.surfaceContainerLowest)))
                                .testTag(PAGE).padding(horizontal = 24.dp, vertical = 20.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(96.dp).clip(YoinShapeTokens.Small).background(Brush.linearGradient(listOf(c.tertiary, c.primary)))
                                        .popAnchor(app, Anchors.ALBUM_COVER).menuTargetRing(app, ALBUM.key, YoinShapeTokens.Small).testTag(COVER)
                                        .contextMenu({ app.openMenu(it) }) { at -> itemMenu(app, labels, at, ALBUM, scope) },
                                )
                                Column(Modifier.padding(start = 20.dp)) {
                                    Text("Album", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                                    Text("夜航", style = MaterialTheme.typography.headlineMedium, color = c.onSurface)
                                    Text("林间 · Album · 2024", style = MaterialTheme.typography.bodyLarge, color = c.onSurface)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                                tracks.forEachIndexed { i, t ->
                                    Row(
                                        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).menuTargetRing(app, t.key, RoundedCornerShape(12.dp))
                                            .then(if (i == 0) Modifier.popAnchor(app, Anchors.ALBUM_ROWS) else Modifier)
                                            .testTag(row(i)).contextMenu({ app.openMenu(it) }) { at -> trackMenu(app, labels, at, t, tracks, i) }
                                            .padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("${i + 1}", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(end = 20.dp))
                                        Text(t.track.title, style = MaterialTheme.typography.bodyLarge, color = if (i == 2) c.primary else c.onSurface, modifier = Modifier.weight(1f))
                                        app.ratingOf(t)?.let { Text(String.format(Locale.ROOT, "%.1f", it), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant) }
                                    }
                                }
                            }
                        }
                        BottomBar(app, m)
                    }
                    PopupLayer(app)
                }
            }
        }
    }

    private fun shot(name: String, setup: YoinApp.() -> Unit = {}, cast: Boolean = false, block: DesktopComposeUiTest.(YoinApp, List<TrackItem>, String) -> Unit) {
        for (dark in listOf(false, true)) {
            val (app, tracks) = app(cast)
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, tracks, dark) }
                frames(1200)
                app.setup()
                block(app, tracks, if (dark) "dark" else "light")
                ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "popup-$name-${if (dark) "dark" else "light"}.png"))
                // A speaker the shot cast to stops before the next one.
                app.dlna?.let { c -> runBlocking { c.stop() } }
            }
        }
    }

    private fun DesktopComposeUiTest.frames(ms: Long = 600) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(6)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(120) {
            if (ok()) return
            frames(50)
            Thread.sleep(20)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    private fun DesktopComposeUiTest.bounds(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.let {
        androidx.compose.ui.geometry.Rect(it.left / SCALE, it.top / SCALE, it.right / SCALE, it.bottom / SCALE)
    }

    private fun DesktopComposeUiTest.rightClick(tag: String, x: Float = 0.3f) {
        onNodeWithTag(tag).performMouseInput { moveTo(Offset(width * x, center.y)); press(MouseButton.Secondary); release(MouseButton.Secondary) }
        frames(500)
    }

    @Test
    fun playlistPopover() = shot("playlist") { app, tracks, _ ->
        app.popover = Popover.AddToPlaylist(com.gpo.yoin.desktop.app.PlaylistTarget.of(tracks[2]), Anchors.HEART, presetToggles = listOf("pl-night"))
        until("listed") { exists(PlaylistTags.row("pl-night")) }
        frames(1200)
    }

    @Test
    fun playlistPopoverSearching() = shot("playlist-search") { app, tracks, _ ->
        app.popover = Popover.AddToPlaylist(com.gpo.yoin.desktop.app.PlaylistTarget.of(tracks[1]), Anchors.HEART)
        until("listed") { exists(PlaylistTags.row("pl-city")) }
        onNodeWithTag(PlaylistTags.SEARCH).performTextInput("ci")
        frames(800)
    }

    @Test
    fun trackMenuWithSubmenu() = shot("menu") { app, _, _ ->
        rightClick(row(1), 0.25f)
        onNodeWithTag(MenuTags.row("Add to playlist")).performMouseInput { moveTo(center) }
        frames(500)
        until("the submenu's playlists") { exists(PlaylistTags.row("pl-night")) }
        frames(800)
        assertTrue(app.menu?.target == app.itemFor(app.playback.value.queue[1]).key)
    }

    @Test
    fun albumMenuDestructive() = shot("menu-album") { _, _, _ ->
        rightClick(COVER, 0.7f)
        onNodeWithTag(MenuTags.row("Clear album scores…")).performMouseInput { moveTo(center) }
        frames(600)
    }

    @Test
    fun accountMenu() = shot("account") { app, _, _ ->
        app.openMenu(accountMenu(app, "Add account", "Edit Home", "Settings"))
        frames(800)
        val menu = bounds(MenuTags.MENU)
        val avatar = app.anchors.getValue(Anchors.AVATAR).let { androidx.compose.ui.geometry.Rect(it.left / SCALE, it.top / SCALE, it.right / SCALE, it.bottom / SCALE) }
        assertTrue(abs(menu.right - avatar.right) < 1.5f && abs(menu.top - (avatar.bottom + 6f)) < 1.5f, "below the avatar, end-aligned: $menu / $avatar")
    }

    @Test
    fun devicesPopover() = shot("devices") { app, _, _ ->
        app.togglePopover(Popover.Devices())
        frames(900)
        val pop = bounds(DevicesTags.SURFACE)
        val key = app.anchors.getValue(Anchors.DEVICES).let { androidx.compose.ui.geometry.Rect(it.left / SCALE, it.top / SCALE, it.right / SCALE, it.bottom / SCALE) }
        assertTrue(abs(pop.center.x - key.center.x) < 1.5f, "centred on the Devices key")
        assertTrue(abs(pop.bottom - (H - ShellLayout.BAR_BAND + ShellLayout.BAR_FRAME - 8f)) < 1.5f, "8 above the bar")
    }

    /** Play on, a Navidrome account with two DLNA speakers found (Android's Subsonic Devices rows). */
    @Test
    fun devicesPopoverDlna() = shot("devices-dlna", setup = { renderers() }, cast = true) { app, _, _ ->
        app.togglePopover(Popover.Devices())
        until("speakers found") { exists(DevicesTags.renderer("uuid:living")) && exists(DevicesTags.renderer("uuid:study")) }
        frames(900)
        assertTrue(exists(DevicesTags.DLNA_SECTION))
        val pop = bounds(DevicesTags.SURFACE)
        val key = app.anchors.getValue(Anchors.DEVICES).let { androidx.compose.ui.geometry.Rect(it.left / SCALE, it.top / SCALE, it.right / SCALE, it.bottom / SCALE) }
        assertTrue(abs(pop.center.x - key.center.x) < 1.5f, "centred on the Devices key")
        assertTrue(abs(pop.bottom - (H - ShellLayout.BAR_BAND + ShellLayout.BAR_FRAME - 8f)) < 1.5f, "8 above the bar")
    }

    /** Play on while the living-room speaker plays: it is current (Casting, its volume), this computer offers the way back. */
    @Test
    fun devicesPopoverCasting() = shot("devices-casting", setup = { renderers() }, cast = true) { app, _, _ ->
        val living = renderers.first().device()
        app.castTo(living)
        until("casting") { app.onDlna }
        app.togglePopover(Popover.Devices())
        until("the speaker is current") { exists(DevicesTags.renderer("uuid:living")) }
        frames(900)
        assertEquals("Living Room", app.playback.value.playingOn)
    }

    private fun renderers() {
        if (renderers.isEmpty()) {
            renderers += FakeDlnaRenderer(name = "Living Room", udn = "uuid:living")
            renderers += FakeDlnaRenderer(name = "书房音箱", udn = "uuid:study", withVolume = false)
        }
    }

    @Test
    fun queuePopover() = shot("queue") { app, tracks, _ ->
        app.playNext(tracks[6])
        app.togglePopover(Popover.Queue())
        frames(900)
        val pop = bounds(QueueTags.CARD)
        assertTrue(abs(pop.width - 380f) < 1f)
    }

    @Test
    fun confirmDialog() = shot("confirm-signout") { app, _, _ ->
        app.dialog = com.gpo.yoin.desktop.app.ConfirmSpec(
            "Sign out of Navidrome · demo?", "Yoin removes this account and its sign-in from this Mac. You can sign in again at any time.",
            "Sign out", "Cancel", icon = YoinSymbols.Logout, objectTitle = "Navidrome · demo", objectSubtitle = subsonic.url,
        ) {}
        frames(900)
    }

    @Test
    fun toasts() = shot("toasts") { app, tracks, _ ->
        app.showSnack("Score cleared · 灯塔", "Undo", tracks[2].track.coverUrl) {}
        frames(400)
        app.showSnack("Added to Night drive and 1 more", "Undo") {}
        frames(1500)
    }

    /** Mac 0.8 WP2: the notice after a damaged store.json was set aside and the last backup loaded. */
    @Test
    fun storeRecoveredNotice() = shot("store-recovered") { app, _, _ ->
        val (text, action) = kotlinx.coroutines.runBlocking {
            org.jetbrains.compose.resources.getString(Res.string.store_restored) to
                org.jetbrains.compose.resources.getString(Res.string.store_show_file)
        }
        app.showSnack(text, action, holdMs = YoinApp.NOTICE_MS) {}
        frames(1500)
    }

    @Test
    fun richTipAndTooltip() = shot("tip") { app, _, _ ->
        app.tip = RichTipSpec(
            Anchors.ALBUM_ROWS, "Tip", "Songs answer three ways",
            listOf("Click" to "open its scrapbook page", "Double-click" to "play from here", "Right-click" to "everything else"),
            "Also in", "Got it",
        )
        frames(900)
        val ring = bounds(TipTags.RING)
        val card = bounds(TipTags.CARD)
        assertTrue(card.top >= ring.bottom + 9f, "under the rows it rings: $ring / $card")
        // A tooltip with its key caps over the bar's Focus key.
        onNodeWithTag(BarTags.HEART).performMouseInput { moveTo(center) }
        frames(800)
    }

    @Test
    fun shortcutsSheet() = shot("shortcuts", { overlay = Overlay.Shortcuts }) { _, _, _ ->
        frames(900)
        onNodeWithTag(OverlayTags.FILTER).performTextInput("play")
        frames(400)
    }

    @Test
    fun editHomeLargeDialog() = shot("edithome", { overlay = Overlay.EditHome }) { app, _, _ ->
        frames(900)
        // A large dialog's scrim doesn't close it.
        onNodeWithTag(OverlayTags.SCRIM).performMouseInput { moveTo(Offset(30f, 30f)); press(); release() }
        frames(300)
        assertEquals(Overlay.EditHome, app.overlay)
    }

    private companion object {
        const val SCALE = 2f
        const val W = 1440
        const val H = 900
        const val SEED = 0xFF6750A4.toInt()
        const val SONG = "al-yehang-t3"
        const val PAGE = "shots.page"
        const val COVER = "shots.cover"
        fun row(i: Int) = "shots.row.$i"
        val ALBUM = LibraryItem("al-yehang", ItemKind.ALBUM, DesktopSource.SUBSONIC, "夜航", "林间", year = 2024)
    }
}
