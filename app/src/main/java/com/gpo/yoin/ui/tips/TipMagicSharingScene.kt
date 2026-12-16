package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.AggregateState
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.data.shareelsewhere.ServiceSlot
import com.gpo.yoin.data.shareelsewhere.ShareCandidate
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereMatcher
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereServices
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.data.shareelsewhere.ShareSubject
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.detail.TrackMenuQuickAction
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.settings.MusicLinksPageBody
import com.gpo.yoin.ui.settings.SettingsBackButton
import com.gpo.yoin.ui.settings.SettingsHeadline
import com.gpo.yoin.ui.settings.SettingsPageBackground
import com.gpo.yoin.ui.shareelsewhere.RepickContent
import com.gpo.yoin.ui.shareelsewhere.ShareElsewhereActions
import com.gpo.yoin.ui.shareelsewhere.ShareElsewhereContent
import com.gpo.yoin.ui.shareelsewhere.ShareSheetTop
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.delay

/**
 * Magic links & sharing (#438), both ways, on the real parts: an album page's song sheet, the Share elsewhere
 * panel (ShareElsewhereContent over a made-up search: the song.link banner, a tile per app), a tile's re-pick
 * (RepickContent), Settings › Smart assist › Magic links & sharing (MusicLinksPageBody) and Open in Yoin's card.
 *
 * 1. Hold a song → its sheet; hold Share → the panel rises.
 * 2. The panel: song.link's one link on top, the apps' tiles below.
 * 3. A tile's Share (that app's link to the share sheet).
 * 4. A tile's Search → its re-pick; another result goes on the tile.
 * 5. Settings: QQ Music and NetEase picked as the friends' apps; the panel again, those two first.
 * 6. A friend's link copied: the clipboard card over Library, Open in Yoin, the album's page.
 */
@Composable
internal fun MagicSharingDemo(playing: Boolean) {
    val covers = demoCoverUrls()
    val album = DemoAlbums[1]
    val cover = covers[1]
    val density = LocalDensity.current
    // A tile's two buttons on its top line (ShareElsewhereTiles: 16dp inset, 44dp buttons 6dp apart), from its top-right.
    val centrePx = with(density) { TileButtonCentre.toPx() }
    val searchPx = with(density) { (TileButtonCentre + TileButtonPitch).toPx() }
    val friendsTopPx = with(density) { FriendsGroupTop.toPx() }

    var step by remember { mutableIntStateOf(0) }
    val sheet = remember { mutableStateOf(false) }
    val panel = remember { mutableStateOf(false) }
    var repick by remember { mutableStateOf<YoinMusicLinkService?>(null) }
    var picks by remember { mutableStateOf(emptyMap<YoinMusicLinkService, ShareCandidate>()) }
    var friends by remember { mutableStateOf(emptyList<YoinMusicLinkService>()) }
    var settings by remember { mutableStateOf(false) }
    var incoming by remember { mutableStateOf(false) }
    var card by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    val settingsScroll = rememberScrollState()
    var settingsHeightPx by remember { mutableIntStateOf(1) }

    val search = remember(covers) { demoShareSearch(covers) }
    val state = remember(search, picks, friends) { search.state(friends).copy(picks = picks) }
    val actions = remember {
        ShareElsewhereActions(
            onRepick = { repick = it },
            onPick = { service, candidate -> picks = picks + (service to candidate) },
        )
    }
    val track = remember(cover) { demoTrack(SharedRow, album, cover) }
    val baseQuick = demoSongSheetQuickActions(nowPlaying = false)
    val shareHoldLabel = stringResource(R.string.share_elsewhere_entry)
    val quickActions = remember(baseQuick, shareHoldLabel) {
        baseQuick.mapIndexed { i, action ->
            if (i != baseQuick.lastIndex) {
                action
            } else {
                // Share: a tap is the plain share; a hold opens the panel, the sheet going down first.
                TrackMenuQuickAction(
                    label = action.label,
                    icon = action.icon,
                    keepsOpen = action.keepsOpen,
                    onLongClick = {
                        sheet.value = false
                        panel.value = true
                    },
                    longClickLabel = shareHoldLabel,
                    onClick = {},
                )
            }
        }
    }
    val groups = demoSongSheetRows(withGoToAlbum = false)

    DemoSteps(step = step, lines = MagicSharingSteps) {
        DemoPhone(playing = playing, script = {
            step = 0
            sheet.value = false
            panel.value = false
            repick = null
            picks = emptyMap()
            friends = emptyList()
            settings = false
            incoming = false
            card = false
            opened = false
            settingsScroll.scrollTo(0)
            delay(700)
            // 1. Hold a song, then hold Share in its sheet.
            moveTo("row$SharedRow", fx = 0.45f)
            hold { sheet.value = true }
            delay(900)
            moveTo("trackMenuQuick3")
            hold {
                sheet.value = false
                panel.value = true
            }
            lift()
            // 2. The panel: song.link on top, a tile per app.
            step = 1
            delay(2_200)
            // 3. A tile's Share sends that app's own link.
            step = 2
            moveTo("shareTile-AppleMusic", fx = 1f, fy = 0f, dx = -centrePx, dy = centrePx)
            delay(250)
            tap {}
            delay(1_300)
            // 4. A tile's Search: its results, another one picked.
            step = 3
            moveTo("shareTile-Spotify", fx = 1f, fy = 0f, dx = -searchPx, dy = centrePx)
            delay(250)
            tap { repick = YoinMusicLinkService.Spotify }
            delay(1_200)
            moveTo("repickRow1", fx = 0.85f)
            delay(250)
            tap {
                search.candidates(YoinMusicLinkService.Spotify).getOrNull(1)?.let { other ->
                    picks = picks + (YoinMusicLinkService.Spotify to other)
                }
                repick = null
            }
            lift()
            delay(1_700)
            // 5. Friends' apps in Settings, then the panel with them first.
            step = 4
            panel.value = false
            settings = true
            delay(900)
            val group = at("friendApp-AppleMusic", fy = 0f).y * settingsHeightPx
            settingsScroll.animateScrollBy(group - friendsTopPx, tween(900))
            delay(300)
            moveTo("friendApp-QQMusic", fx = 0.85f)
            delay(200)
            tap { friends = friends + YoinMusicLinkService.QQMusic }
            delay(450)
            moveTo("friendApp-NetEaseMusic", fx = 0.85f)
            delay(200)
            tap { friends = friends + YoinMusicLinkService.NetEaseMusic }
            lift()
            delay(1_000)
            settings = false
            panel.value = true
            delay(2_200)
            // 6. A friend's link, copied: the card, then the album in Yoin.
            step = 5
            panel.value = false
            incoming = true
            delay(700)
            card = true
            delay(1_300)
            moveTo("openInCard", fx = OpenButtonFx, fy = OpenButtonFy)
            delay(300)
            tap {
                card = false
                opened = true
            }
            lift()
            delay(2_600)
        }) {
            DemoAlbumPage(album = album, cover = cover, onLongPressRow = { sheet.value = true })
            DemoSongSheet(
                open = sheet.value,
                onDismiss = { sheet.value = false },
                track = track,
                coverUrl = cover,
                groups = groups,
                quickActions = quickActions,
            )
            DemoShareSheet(open = panel.value, onDismiss = { panel.value = false }, fullHeight = true) {
                ShareElsewhereContent(state = state, actions = actions, bottomPadding = 12.dp)
            }
            val repicking = repick
            DemoShareSheet(open = repicking != null, onDismiss = { repick = null }, fullHeight = false) {
                // The last service picked stays while the sheet goes down.
                var shown by remember { mutableStateOf(YoinMusicLinkService.Spotify) }
                if (repicking != null) shown = repicking
                RepickContent(
                    service = shown,
                    state = state,
                    onSearch = {},
                    onPick = { candidate ->
                        picks = picks + (shown to candidate)
                        repick = null
                    },
                    onRetry = {},
                    bottomPadding = 12.dp,
                )
            }
            AnimatedVisibility(
                visible = settings,
                enter = YoinMotion.slideInHorizontally(YoinMotionRole.Expressive) { it / 3 } + YoinMotion.fadeIn(YoinMotionRole.Standard),
                exit = YoinMotion.slideOutHorizontally(YoinMotionRole.Standard) { it / 3 } + YoinMotion.fadeOut(YoinMotionRole.Standard),
                modifier = Modifier.matchParentSize(),
            ) {
                DemoMagicLinksSettings(
                    friends = friends,
                    onToggle = { service -> friends = if (service in friends) friends - service else friends + service },
                    scroll = settingsScroll,
                    modifier = Modifier.onSizeChanged { settingsHeightPx = it.height.coerceAtLeast(1) },
                )
            }
            AnimatedVisibility(
                visible = incoming,
                enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
                exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
                modifier = Modifier.matchParentSize(),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    DemoOpenInScene(
                        card = card,
                        opened = opened,
                        onOpen = {
                            card = false
                            opened = true
                        },
                        onDismiss = { card = false },
                        onBack = { opened = false },
                    )
                }
            }
        }
    }
}

/** The six steps' captions (draft copy, pending review). */
internal val MagicSharingSteps = listOf(
    R.string.tip_magic_sharing_step_1,
    R.string.tip_magic_sharing_step_2,
    R.string.tip_magic_sharing_step_3,
    R.string.tip_magic_sharing_step_4,
    R.string.tip_magic_sharing_step_5,
    R.string.tip_magic_sharing_step_6,
)

/**
 * A sheet on the phone as the panel's Activity raises it (M3's modal sheet: the scrim, the rise, the corners,
 * the handle inside the content): [fullHeight] up to under the status bar, else as tall as its content.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.DemoShareSheet(
    open: Boolean,
    onDismiss: () -> Unit,
    fullHeight: Boolean,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = open,
        enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
        exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
        modifier = Modifier.matchParentSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BottomSheetDefaults.ScrimColor)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        visible = open,
        enter = YoinMotion.slideInVertically(YoinMotionRole.Expressive) { it },
        exit = YoinMotion.slideOutVertically(YoinMotionRole.Standard) { it },
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        Surface(
            shape = BottomSheetDefaults.ExpandedShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (fullHeight) Modifier.fillMaxSize() else Modifier)
                .topBarsPadding()
                .padding(top = SheetTop),
        ) {
            ShareSheetTop(clearancePx = { 0f }) { content() }
        }
    }
}

/** Settings › Smart assist › Magic links & sharing, as its page frame lays it out: the back arrow, the title, the page. */
@Composable
private fun DemoMagicLinksSettings(
    friends: List<YoinMusicLinkService>,
    onToggle: (YoinMusicLinkService) -> Unit,
    scroll: androidx.compose.foundation.ScrollState,
    modifier: Modifier = Modifier,
) {
    SettingsPageBackground(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().topBarsPadding()) {
            Row(modifier = Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                SettingsBackButton(onClick = {})
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 120.dp),
            ) {
                SettingsHeadline(title = stringResource(R.string.settings_music_links_title))
                MusicLinksPageBody(
                    enabled = true,
                    onEnabledChange = {},
                    friends = friends,
                    onToggleFriend = onToggle,
                )
            }
        }
    }
}

/**
 * What the panel found for the demo's song (Salt and Glass, The Lanterns, on a Subsonic server): every app
 * answered, song.link's page ready. Candidates go through [ShareElsewhereMatcher] as real results do, so the
 * badges and order are the app's.
 */
private class DemoShareSearch(
    private val subject: ShareSubject,
    private val results: Map<YoinMusicLinkService, ServiceResult>,
) {
    fun candidates(service: YoinMusicLinkService): List<ShareCandidate> =
        (results[service] as? ServiceResult.Found)?.candidates.orEmpty()

    /** The panel with [friends] first, as the session builds it. */
    fun state(friends: List<YoinMusicLinkService>): ShareElsewhereState {
        val services = ShareElsewhereServices.forSubject(subject, YoinMusicLinkService.entries.toSet(), friends)
        return ShareElsewhereState(
            subject = subject,
            query = subject.defaultQuery,
            slots = services.map { service ->
                ServiceSlot(
                    service,
                    results[service] ?: ServiceResult.SearchOnWeb(ShareElsewhereServices.webSearchUrl(service, subject.defaultQuery, "us")),
                )
            },
            aggregate = AggregateState.Ready("https://song.link/demo", 14),
            friends = friends.toSet(),
            // The apps with no search of their own (song.link's link, or "Search on …"): last, as the session lays them.
            unsearchable = services.filterTo(mutableSetOf()) { service ->
                (results[service] as? ServiceResult.Found)?.candidates?.all { it.viaAggregate } ?: true
            },
        )
    }
}

private fun demoShareSearch(covers: List<String>): DemoShareSearch {
    val album = DemoAlbums[1]
    val title = DemoTrackTitles[SharedRow]
    val duration = 180 + SharedRow * 23
    val subject = ShareSubject(
        kind = ShareKind.Track,
        title = title,
        artist = album.artist,
        album = album.name,
        durationSec = duration,
        isrc = DemoIsrc,
        coverUrl = covers[1],
        sourceName = "music.home", // i18n-allow: demo server name
    )
    fun c(service: YoinMusicLinkService, album: String, cover: Int, isrc: String? = null, seconds: Int = duration, via: Boolean = false) =
        ShareCandidate(
            service = service,
            kind = ShareKind.Track,
            title = title,
            artist = subject.artist,
            url = "https://example.invalid/${service.name}/$cover",
            album = album,
            durationSec = seconds,
            isrc = isrc,
            artworkUrl = covers[cover],
            viaAggregate = via,
        )
    fun found(vararg candidates: ShareCandidate) =
        ServiceResult.Found(ShareElsewhereMatcher.rank(subject, candidates.toList()))
    val results = mapOf(
        YoinMusicLinkService.AppleMusic to found(c(YoinMusicLinkService.AppleMusic, album.name, 1, DemoIsrc)),
        YoinMusicLinkService.Spotify to found(
            c(YoinMusicLinkService.Spotify, album.name, 1, DemoIsrc),
            c(YoinMusicLinkService.Spotify, DemoAlbums[5].name, 5, seconds = duration + 2),
        ),
        YoinMusicLinkService.QQMusic to found(
            c(YoinMusicLinkService.QQMusic, album.name, 1),
            c(YoinMusicLinkService.QQMusic, DemoAlbums[5].name, 5),
        ),
        YoinMusicLinkService.NetEaseMusic to found(c(YoinMusicLinkService.NetEaseMusic, album.name, 1)),
        YoinMusicLinkService.Deezer to found(c(YoinMusicLinkService.Deezer, album.name, 1, DemoIsrc)),
        YoinMusicLinkService.Tidal to found(c(YoinMusicLinkService.Tidal, album.name, 1, via = true)),
        YoinMusicLinkService.AmazonMusic to found(c(YoinMusicLinkService.AmazonMusic, album.name, 1, via = true)),
    )
    return DemoShareSearch(subject, results)
}

/** The album row the demo holds (Salt and Glass on Paper Moons). */
private const val SharedRow = 2
private const val DemoIsrc = "QZDEM2400302"

/** Air between the status bar and a full-height sheet. */
private val SheetTop = 24.dp

/** A tile's Share button centre, in from its top-right corner both ways (inset + half a button), and the pitch to Search. */
private val TileButtonCentre = 38.dp
private val TileButtonPitch = 50.dp

/** Where the friends' apps group comes to rest on the settings page, from its top (its label in view). */
private val FriendsGroupTop = 150.dp
