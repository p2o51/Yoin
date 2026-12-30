package com.gpo.yoin.ui.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.source.applemusic.AppleMusicNameRegion
import com.gpo.yoin.data.backup.PlaylistBackupStore
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiTier
import com.gpo.yoin.data.sync.SyncAccountStatus
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.HomeAccountSwitcherDialog
import com.gpo.yoin.ui.home.HomeBubbleTip
import com.gpo.yoin.ui.memories.MemoryOtherProfile
import com.gpo.yoin.ui.memories.MemorySwitchGate
import com.gpo.yoin.ui.memories.MemorySwitchNotice
import com.gpo.yoin.ui.settings.ai.AiSettingsLinks
import com.gpo.yoin.ui.settings.ai.AiSettingsPageBody
import com.gpo.yoin.ui.settings.ai.AiSettingsState
import com.gpo.yoin.ui.settings.ai.AiSettingsStateActions
import com.gpo.yoin.ui.settings.applemusic.AppleMusicNameRegionContent
import com.gpo.yoin.ui.settings.backup.PlaylistBackupRoute
import com.gpo.yoin.ui.settings.backup.PlaylistBackupViewModel
import com.gpo.yoin.ui.settings.backup.RestoreReviewFixtures
import com.gpo.yoin.ui.settings.sync.CloudSyncOnActions
import com.gpo.yoin.ui.settings.sync.CloudSyncOnContent
import com.gpo.yoin.ui.settings.sync.CloudSyncSamples
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.InMemoryTipReadStore
import com.gpo.yoin.ui.tips.LocalTipReadStore
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Review renders of what moves in Settings and in Home's account notice (not a check: skipped unless
 * YOIN_RENDER_OUT names a folder). Each spot starts at rest, is tapped (or its state flips), and every second
 * frame (32 ms) is drawn until it stands still: `<YOIN_RENDER_OUT>/<spot>/<spot>-NN.png`, 00 being the rest
 * before the tap. A sheet's window is drawn over the page's.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersSettings'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w400dp-h800dp-notnight-mdpi")
class MotionRendersSettings {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionSettings")

    // Downloads' list and switch over plain state: the page itself needs the app's container.
    private var albums by mutableStateOf(listOf("Blue Rev", "Antisocialites", "Glass Orchard"))
    private var mobileData by mutableStateOf(false)

    @Test fun downloadsRemove() = spot("downloads-remove", { Downloads() }) {
        rule.onNodeWithContentDescription("Remove Antisocialites").performClick()
    }

    @Test fun downloadsRemoveLast() {
        albums = listOf("Blue Rev")
        spot("downloads-last", { Downloads() }) {
            rule.onNodeWithContentDescription("Remove Blue Rev").performClick()
        }
    }

    @Test fun downloadsRemoveLastTwo() {
        albums = listOf("Blue Rev", "Antisocialites")
        spot("downloads-last-two", { Downloads() }, midway = 3 to { albums = emptyList() }) {
            rule.onNodeWithContentDescription("Remove Blue Rev").performClick()
        }
    }

    @Test fun downloadsRemoveAll() = spot("downloads-remove-all", { Downloads() }) { albums = emptyList() }

    @Test fun downloadsMobileData() = spot("downloads-mobile-data", { Downloads() }) {
        rule.onNodeWithText("Download using mobile data").performClick()
    }

    @Test fun rowsTurnRound() = spot("rows-turn-round", { Downloads() }, midway = 5 to { albums = listOf("Blue Rev", "Antisocialites", "Glass Orchard") }) {
        albums = listOf("Glass Orchard")
    }

    @Test fun rowsReorder() = spot("rows-reorder", { Downloads() }) {
        albums = listOf("Glass Orchard", "Blue Rev", "Antisocialites")
    }

    @Test fun rowComes() = spot("row-comes", { Downloads() }) {
        albums = listOf("Blue Rev", "Alvvays", "Antisocialites", "Glass Orchard")
    }

    @Test fun tipsMarkAllUnread() {
        val store = InMemoryTipReadStore(HomeBubbleTip.available().toSet())
        spot(
            "tips-unread",
            { CompositionLocalProvider(LocalTipReadStore provides store) { TipsPageContent() } },
            before = { rule.onNodeWithText("Mark all as unread", substring = true, ignoreCase = true).performScrollTo() },
        ) {
            rule.onNodeWithText("Mark all as unread", substring = true, ignoreCase = true).performClick()
        }
    }

    @Test fun cloudReconnected() {
        var state by mutableStateOf(CloudSyncSamples.needsReauth(Now))
        spot("cloud-reconnected", {
            CloudSyncOnContent(
                state = state,
                now = Now,
                turningOn = false,
                deleting = false,
                summary = CloudSyncSamples.summary,
                files = CloudSyncSamples.files(Now),
                removing = emptySet(),
                preparingTransfer = null,
                actions = CloudSyncOnActions(),
            )
        }) { state = CloudSyncSamples.upToDate(Now) }
    }

    /** The only account that did not sync starts to: its group goes whole, and it opens among the synced ones. */
    @Test fun cloudStartSyncing() = notSyncing("cloud-start-syncing", comes = false)

    /** The other way round: the group opens. */
    @Test fun cloudStopSyncing() = notSyncing("cloud-stop-syncing", comes = true)

    private fun notSyncing(name: String, comes: Boolean) {
        val with = CloudSyncSamples.proto(Now)
        val without = with.copy(accounts = with.accounts.map { it.copy(status = SyncAccountStatus.Syncing) })
        var state by mutableStateOf(if (comes) without else with)
        spot(
            name,
            {
                CloudSyncOnContent(
                    state = state,
                    now = Now,
                    turningOn = false,
                    deleting = false,
                    summary = null,
                    files = null,
                    removing = emptySet(),
                    preparingTransfer = null,
                    actions = CloudSyncOnActions(),
                )
            },
            before = { rule.onNodeWithText("Turn off on this device").performScrollTo() },
            // Every frame: the label's words are only there for a few.
            stepMs = 16L,
        ) { state = if (comes) with else without }
    }

    @Test fun aiTier() {
        val state = mutableStateOf(AiSettingsState(AiProviderPrefs(provider = AiProvider.Gemini, tier = AiTier.Good), geminiKey = "AIza-sample", targetLanguage = "English"))
        val actions = AiSettingsStateActions(state)
        spot("ai-tier", { AiPage(state.value, actions) }) { actions.setTier(AiTier.Best) }
    }

    @Test fun aiProvider() {
        val state = mutableStateOf(AiSettingsState(AiProviderPrefs(provider = AiProvider.Gemini, tier = AiTier.Good), geminiKey = "AIza-sample", targetLanguage = "English"))
        val actions = AiSettingsStateActions(state)
        spot("ai-provider", { AiPage(state.value, actions) }) { actions.setProvider(AiProvider.Qwen) }
    }

    /** Back to a service with two tiers: the choice opens again. */
    @Test fun aiProviderBack() {
        val state = mutableStateOf(AiSettingsState(AiProviderPrefs(provider = AiProvider.Qwen, tier = AiTier.Good), geminiKey = "AIza-sample", targetLanguage = "English"))
        val actions = AiSettingsStateActions(state)
        spot("ai-provider-back", { AiPage(state.value, actions) }) { actions.setProvider(AiProvider.Gemini) }
    }

    @Test fun aiProviderCustom() {
        val state = mutableStateOf(AiSettingsState(AiProviderPrefs(provider = AiProvider.Gemini, tier = AiTier.Good), geminiKey = "AIza-sample", targetLanguage = "English"))
        val actions = AiSettingsStateActions(state)
        spot("ai-provider-custom", { AiPage(state.value, actions) }) { actions.setProvider(AiProvider.Custom) }
    }

    @Test fun regionPicked() {
        var region by mutableStateOf<AppleMusicNameRegion>(AppleMusicNameRegion.Japan)
        spot(
            "region-picked",
            { AppleMusicNameRegionContent(selected = region, onSelect = { region = it }) },
            before = { rule.onNodeWithText("Japan", substring = true).performClick() },
        ) { rule.onAllNodesWithText("South Korea", substring = true).onLast().performClick() }
    }

    @Test fun accountNoticeCancelled() {
        val gate = MemorySwitchGate(seen = { false }, markSeen = {})
        spot(
            "account-notice",
            {
                Downloads()
                MemorySwitchNotice(gate)
            },
            before = {
                gate.request(MemoryOtherProfile("p2", "Navidrome"), "Blue Rev", opensAlbum = true) {}
            },
        ) { rule.onAllNodesWithText("Cancel").onFirst().performClick() }
    }

    @Test fun accountCardClosed() {
        var visible by mutableStateOf(true)
        val account = ProfileCard("a", "qa", "music.example.com", ProviderKind.SUBSONIC, isActive = true)
        val other = ProfileCard("b", "Spotify", null, ProviderKind.SPOTIFY, isActive = false, avatarShape = 1)
        spot(
            "account-card",
            {
                HomeAccountSwitcherDialog(
                    visible = visible,
                    anchor = Rect(340f, 30f, 372f, 62f),
                    cards = listOf(account, other),
                    onRequestClose = {},
                    onDismissed = {},
                    onSwitch = { _, _ -> },
                    onManageAccounts = {},
                    onAddAccount = {},
                    onOpenSettings = {},
                    onEditHome = {},
                    inPlace = true,
                )
            },
            bare = true,
            // Every frame: what went missing did for one.
            stepMs = 16L,
        ) { visible = false }
    }

    @Test fun restoreDone() {
        val fixtures = RestoreReviewFixtures
        val store = mockk<PlaylistBackupStore>(relaxed = true)
        every { store.observe("b1") } returns MutableStateFlow(fixtures.backup)
        val viewModel = PlaylistBackupViewModel(
            backupId = "b1",
            store = store,
            restoreTargets = flowOf(listOf(fixtures.target)),
            match = { _, _, _, _ -> error("unreachable") },
            create = { _, _, _ -> error("not expected") },
        )
        spot(
            "restore-closed",
            { PlaylistBackupRoute(viewModel = viewModel, onBackClick = {}) },
            bare = true,
            before = {
                viewModel.openRestore()
                viewModel.restoreTo(fixtures.target)
            },
        ) { viewModel.dismissSheet() }
    }

    @Composable
    private fun AiPage(state: AiSettingsState, actions: AiSettingsStateActions) =
        AiSettingsPageBody(state = state, actions = actions, links = AiSettingsLinks())

    @Composable
    private fun Downloads() {
        Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
            SettingsSegments {
                item {
                    SettingsItem(
                        icon = YoinSymbols.Download,
                        title = "Download using mobile data",
                        summary = if (mobileData) null else "Off: downloads wait for Wi-Fi, and carry on by themselves when it is back.",
                        onClick = { mobileData = !mobileData },
                        trailing = { Switch(checked = mobileData, onCheckedChange = null) },
                    )
                }
            }
            SettingsGroup(title = "Downloaded") {
                if (albums.isEmpty()) {
                    item(key = "empty") { Text("Nothing downloaded yet", modifier = Modifier.padding(16.dp)) }
                }
                albums.forEach { album ->
                    item(key = album) {
                        SettingsItem(
                            icon = YoinSymbols.Album,
                            title = album,
                            summary = "Alvvays",
                            summaryDetail = "14 songs",
                            onClick = {},
                            trailing = {
                                IconButton(onClick = { albums = albums - album }) {
                                    Icon(YoinSymbols.Close, contentDescription = "Remove $album")
                                }
                            },
                        )
                    }
                }
            }
            SettingsGroup(title = "Below") { item { SettingsItem(icon = YoinSymbols.Storage, title = "The next group") } }
        }
    }

    /**
     * [before] sets the spot up, [act] is what is watched; [midway] a second change so many shots in. [bare]: the
     * content is a whole page of its own.
     */
    private fun spot(
        name: String,
        content: @Composable () -> Unit,
        before: () -> Unit = {},
        midway: Pair<Int, () -> Unit>? = null,
        bare: Boolean = false,
        stepMs: Long = ShotMs,
        act: () -> Unit,
    ) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", root != null)
        val dir = File(root, name).apply {
            deleteRecursively()
            mkdirs()
        }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 400, heightDp = 800) {
                    ProvideYoinMotionRole(YoinMotionRole.Standard) {
                        if (bare) {
                            content()
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .verticalScroll(rememberScrollState())
                                    .padding(16.dp),
                            ) { content() }
                        }
                    }
                }
            }
        }
        settle()
        rule.mainClock.autoAdvance = true
        before()
        settle()
        save(dir, name, 0)
        act()
        var last: Bitmap? = null
        var still = 0
        var shot = 0
        while (shot < MaxShots && still < 4) {
            shot++
            if (shot == midway?.first) midway.second()
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeBy(stepMs)
            val bitmap = save(dir, name, shot)
            still = if (last?.sameAs(bitmap) == true && (midway == null || shot > midway.first)) still + 1 else 0
            last = bitmap
        }
    }

    private fun settle() {
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_500L)
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    /** The page, and the sheet over it: a dialog window of its own, which Robolectric doesn't compose with the page. */
    private fun save(dir: File, name: String, shot: Int): Bitmap {
        val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.draw(Canvas(bitmap))
        Goldens.saveRender(bitmap, File(dir, "%s-%02d.png".format(name, shot)), golden = null)
        return bitmap
    }

    private companion object {
        const val ShotMs = 32L
        const val MaxShots = 40
        const val Now = Goldens.FixedNow
    }
}
