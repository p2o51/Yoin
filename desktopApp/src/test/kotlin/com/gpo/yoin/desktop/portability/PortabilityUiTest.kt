package com.gpo.yoin.desktop.portability

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.SettingsPage
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.shell.LocalMainWidth
import com.gpo.yoin.desktop.shell.PopupLayer
import com.gpo.yoin.desktop.sync.MacSyncDomain
import com.gpo.yoin.desktop.sync.NoteKeys
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.transfer.MatchTrack
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Settings › Backup and migration in the real composables, light and dark, PNGs to -Dyoin.shots: the section with its
 * one-time tip, Download all data written (the Save dialog stubbed), a phone backup's import review then its outcome,
 * and Transfer Memories from one server to another (source, target, summary, review with an unsure song, done).
 */
@OptIn(ExperimentalTestApi::class)
class PortabilityUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private val tmp: Path = Files.createTempDirectory("yoin-port-ui")
    private var savedLocale: Locale = Locale.getDefault()
    private val savedSave = PortabilityFiles.chooseSave
    private val savedOpen = PortabilityFiles.chooseOpen

    private val golden: File by lazy {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
        File(root, "shared/src/commonTest/resources/golden")
    }

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(savedLocale)
        PortabilityFiles.chooseSave = savedSave
        PortabilityFiles.chooseOpen = savedOpen
        tmp.toFile().deleteRecursively()
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private class Catalog : MemoryCatalog {
        override suspend fun searchTracks(query: String): List<CatalogTrack> = when {
            "Harbor Song" in query -> listOf(CatalogTrack(MatchTrack("subsonic:x-1", "Harbor Song", "Kiri Ono", "Paper Lanterns", 213, null), "subsonic", "x-al"))
            "Ferry" in query -> listOf(
                CatalogTrack(MatchTrack("subsonic:x-2", "Ferry", "Kiri Ono", "Paper Lanterns", 201, null), "subsonic", "x-al"),
                CatalogTrack(MatchTrack("subsonic:x-9", "Ferry (Live)", "Kiri Ono", "Live at the Pier", 206, null), "subsonic", "x-live"),
            )
            else -> emptyList()
        }

        override suspend fun searchAlbums(query: String): List<CatalogAlbum> = emptyList()
        override fun close() {}
    }

    private fun app(tipShown: Boolean = true): YoinApp {
        val store = LocalStore(null)
        val harbor = TrackSnapshot("tr-1", DesktopSource.SUBSONIC, "Harbor Song", "Kiri Ono", album = "Paper Lanterns", albumId = "al-1", durationMs = 214_000)
        val ferry = TrackSnapshot("tr-2", DesktopSource.SUBSONIC, "Ferry (Live)", "Kiri Ono", album = "Paper Lanterns", albumId = "al-1", durationMs = 199_000)
        val ghost = TrackSnapshot("tr-3", DesktopSource.SUBSONIC, "Nowhere Tune", "Nobody", album = "Lost", albumId = "al-3", durationMs = 120_000)
        store.update {
            it.copy(
                accounts = listOf(
                    Account("a1", AccountKind.SUBSONIC, "Navidrome · music.example.com", "https://music.example.com", "alice", createdAt = 1_000),
                    Account("b1", AccountKind.SUBSONIC, "Navidrome · home.example.net", "https://home.example.net", "alice", createdAt = 2_000),
                ),
                activeAccountId = "b1",
                notes = mapOf(
                    NoteKeys.track("subsonic", "tr-1") to listOf(Note("n-1", atMs = 30_000, text = "the bridge", createdAt = 5_000, accountId = "a1", title = "Harbor Song", artist = "Kiri Ono")),
                    NoteKeys.track("subsonic", "tr-2") to listOf(Note("n-2", text = "crowd sings", createdAt = 5_100, accountId = "a1", title = "Ferry (Live)", artist = "Kiri Ono")),
                    NoteKeys.track("subsonic", "tr-3") to listOf(Note("n-3", text = "who is this", createdAt = 5_200, accountId = "a1", title = "Nowhere Tune", artist = "Nobody")),
                ),
                localRatings = listOf(LocalRating("a1", "subsonic", "tr-1", 9f, 0, updatedAt = 6_000)),
                albumRatings = listOf(AlbumRatingRecord("a1", "subsonic", "al-1", 8f, "Rainy day record.", 6_100, 6_100)),
                plays = listOf(PlayRecord(harbor, "a1", 7_000), PlayRecord(ferry, "a1", 7_100), PlayRecord(ghost, "a1", 7_200)),
            )
        }
        store.settings { it.copy(volume = 0f, albumTipShown = true, libraryTipShown = true, backupTipShown = tipShown) }
        return YoinApp(store, InMemorySecretStore(), NoTokens, FakeDesktopPlayer()).also { a -> a.memoryCatalogFor = { Catalog() } }
    }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean, page: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Box(Modifier.fillMaxSize().padding(8.dp).clip(YoinShapeTokens.ExtraLarge).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                        CompositionLocalProvider(LocalMainWidth provides (W - 16).toFloat()) { page() }
                    }
                    PopupLayer(app)
                }
            }
        }
    }

    private fun DesktopComposeUiTest.frames(ms: Long = 600) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(5)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.until(what: String, timeoutMs: Long = 10_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out waiting for $what")
            frames(100)
        }
    }

    private fun DesktopComposeUiTest.has(tag: String) = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun DesktopComposeUiTest.hasWords(text: String) = onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    /** Scrolls Settings to [tag] (the section is last on the page); scrolling needs the clock running. */
    private fun DesktopComposeUiTest.scrollTo(tag: String) {
        mainClock.autoAdvance = true
        onNodeWithTag(tag).performScrollTo()
        waitForIdle()
        mainClock.autoAdvance = false
        frames(300)
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        frames(300)
    }

    private fun DesktopComposeUiTest.shoot(name: String) {
        frames(500)
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    private fun modes(block: (dark: Boolean, mode: String) -> Unit) {
        for (dark in listOf(false, true)) block(dark, if (dark) "dark" else "light")
    }

    @Test
    fun settingsSection_showsItsTipOnce() = modes { dark, mode ->
        val app = app(tipShown = false)
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Harness(app, dark) { SettingsPage(app) } }
            until("the section") { has(PortabilityTags.SETTINGS_SECTION) }
            scrollTo(PortabilityTags.SETTINGS_SECTION)
            until("the tip") { app.tip?.anchor == Anchors.SETTINGS_BACKUP }
            assertTrue(hasWords("Transfer Memories"))
            shoot("port-settings-tip-$mode")
            app.tip!!.onDismiss()
            app.tip = null
            frames()
            assertTrue(app.store.data.value.settings.backupTipShown)
            shoot("port-settings-$mode")
        }
    }

    @Test
    fun tip_waitsUntilTheSectionIsOnScreen() {
        val app = app(tipShown = false)
        // A short window: the section starts below the fold.
        runDesktopComposeUiTest((W * SCALE).toInt(), (SHORT * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Harness(app, dark = false) { SettingsPage(app) } }
            until("the section") { has(PortabilityTags.SETTINGS_SECTION) }
            frames(1500)
            assertNull(app.tip, "no tip while the section is below the fold")
            scrollTo(PortabilityTags.SETTINGS_SECTION)
            until("the tip") { app.tip?.anchor == Anchors.SETTINGS_BACKUP }
        }
    }

    @Test
    fun backup_exportsThenImportsAPhoneBackup() = modes { dark, mode ->
        val app = app()
        val written = tmp.resolve("yoin-backup-$mode.zip")
        PortabilityFiles.chooseSave = { _, _ -> written }
        PortabilityFiles.chooseOpen = { File(golden, "backup-export-ios.zip").toPath() }
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Harness(app, dark) { SettingsPage(app) } }
            until("the section") { has(PortabilityTags.EXPORT_ROW) }
            scrollTo(PortabilityTags.EXPORT_ROW)
            click(PortabilityTags.EXPORT_ROW)
            until("exported") { ((app.overlay as? Overlay.Backup)?.flow?.state?.value is BackupStep.Exported) }
            assertTrue(Files.size(written) > 0)
            shoot("port-export-done-$mode")
            click(PortabilityTags.PRIMARY)
            assertEquals(null, app.overlay)

            scrollTo(PortabilityTags.IMPORT_ROW)
            click(PortabilityTags.IMPORT_ROW)
            until("review") { ((app.overlay as? Overlay.Backup)?.flow?.state?.value is BackupStep.Review) }
            shoot("port-import-review-$mode")
            click(PortabilityTags.PRIMARY)
            until("imported") { ((app.overlay as? Overlay.Backup)?.flow?.state?.value is BackupStep.Imported) }
            shoot("port-import-done-$mode")
        }
    }

    @Test
    fun transfer_matchesReviewsAndCopies() = modes { dark, mode ->
        val app = app()
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Harness(app, dark) { SettingsPage(app) } }
            until("the section") { has(PortabilityTags.TRANSFER_ROW) }
            scrollTo(PortabilityTags.TRANSFER_ROW)
            click(PortabilityTags.TRANSFER_ROW)
            val flow = assertNotNull((app.overlay as? Overlay.Transfer)?.flow)
            until("sources") { flow.state.value.step == TransferStep.Source }
            click(PortabilityTags.account("local:a1"))
            shoot("port-transfer-source-$mode")
            click(PortabilityTags.PRIMARY)
            click(PortabilityTags.account("local:b1"))
            shoot("port-transfer-target-$mode")
            click(PortabilityTags.PRIMARY)
            until("summary") { flow.state.value.step == TransferStep.Summary && flow.state.value.draft != null }
            shoot("port-transfer-summary-$mode")
            click(PortabilityTags.PRIMARY)
            until("review") { flow.state.value.step == TransferStep.Review }
            shoot("port-transfer-review-$mode")
            click(PortabilityTags.PRIMARY)
            until("done") { flow.state.value.step == TransferStep.Done }
            shoot("port-transfer-done-$mode")
            assertEquals("the bridge", MacSyncDomain(app.store).notes("b1").single { it.trackId == "x-1" }.content)
            click(PortabilityTags.PRIMARY)
            until("closed") { app.overlay == null }
        }
    }

    private companion object {
        const val W = 1280
        const val H = 820
        const val SHORT = 400
        const val SCALE = 2f
        const val SEED = 0xFF6750A4.toInt()
    }
}
