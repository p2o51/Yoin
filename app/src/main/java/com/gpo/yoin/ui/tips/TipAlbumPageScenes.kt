package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.PlayMenuItem
import com.gpo.yoin.ui.detail.AlbumLinkPickerContent
import com.gpo.yoin.ui.detail.AlbumLinkPickerRow
import com.gpo.yoin.ui.detail.AlbumLinkPickerState
import com.gpo.yoin.ui.experience.topBarsPadding
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.gpo.yoin.ui.component.BarPlaySplitActions
import com.gpo.yoin.ui.component.YoinButtonGroup
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.ArtistDetailScreen
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.rememberCoverColorScheme
import kotlinx.coroutines.delay

/*
 * The album page's own tips on the real album page (AlbumDetailScreen) and the real artist page
 * (ArtistDetailScreen), hosted by [DemoDetailHost], under the detail pose of the real bar.
 */

/**
 * Jump to an artist: on the album page the artist name under the title is a link; a tap and the artist's
 * page comes in from the side with their albums — the one this was, and the other.
 */
@Composable
internal fun AlbumArtistLinkDemo(playing: Boolean) {
    val album = DemoAlbums[0]
    val covers = demoCoverUrls()
    val content = remember(covers) { demoAlbumPageContent(0, covers[0], review = DemoArtistReview) }
    val artist = remember(covers) { demoArtistPageContent(album, covers) }
    var onArtist by remember { mutableStateOf(false) }
    DemoPhone(playing = playing, script = {
        onArtist = false
        delay(1_100)
        moveTo(ArtistNameFx, ArtistNameFy)
        delay(350)
        tap { onArtist = true }
        lift()
        delay(3_000)
    }) {
        DemoDetailHost {
            AnimatedContent(
                targetState = onArtist,
                transitionSpec = {
                    if (targetState) {
                        (YoinMotion.slideInHorizontally(YoinMotionRole.Expressive) { it / 3 } + YoinMotion.fadeIn(YoinMotionRole.Standard)) togetherWith
                            (YoinMotion.slideOutHorizontally(YoinMotionRole.Standard) { -it / 6 } + YoinMotion.fadeOut(YoinMotionRole.Standard))
                    } else {
                        YoinMotion.fadeIn(YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(YoinMotionRole.Standard)
                    }
                },
                label = "albumArtistLink",
                modifier = Modifier.fillMaxSize(),
            ) { artistShown ->
                if (artistShown) {
                    ArtistDetailScreen(
                        uiState = artist,
                        onBackClick = { onArtist = false },
                        onAlbumClick = { onArtist = false },
                        onRetry = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    AlbumDetailScreen(
                        uiState = content,
                        onBackClick = {},
                        onSongClick = {},
                        onToggleStar = {},
                        onRetry = {},
                        onOpenArtistPage = { onArtist = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        DemoDetailBar(cover = covers[0])
    }
}

/** The detail pose of the real bar, its Play in the page's cover colour, as a detail window draws it. */
@Composable
internal fun BoxScope.DemoDetailBar(cover: String?, modifier: Modifier = Modifier) {
    val scheme = rememberCoverColorScheme(cover) ?: MaterialTheme.colorScheme
    YoinButtonGroup(
        selectedSection = YoinSection.HOME,
        currentTrackId = null,
        currentTrackTitle = null,
        currentTrackArtist = null,
        currentTrackCoverArtUrl = null,
        isPlaybackReady = false,
        connectionErrorMessage = null,
        chromeProgress = { 1f },
        playSplitActions = BarPlaySplitActions(
            playContainer = scheme.primary,
            playContent = scheme.onPrimary,
            onPlay = {},
            onShuffle = {},
            menuItems = {},
        ),
        onHomeClick = {},
        onNowPlayingClick = {},
        onLibraryClick = {},
        modifier = modifier.align(Alignment.BottomCenter),
    )
}

private const val DemoArtistReview = "Late summer, windows down." // i18n-allow: demo note words

/** Where the album header's artist name sits on the demo screen (fractions of it). */
private const val ArtistNameFx = 0.22f
private const val ArtistNameFy = 0.068f


/**
 * Link duplicate albums: on the album page ▾ beside Play holds Link to…; it lists the albums you left
 * records on, the likely other versions first. A pick links the two, and this page now shows that copy's
 * score, review and last play — notes and ratings are shared across both.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AlbumLinksDemo(playing: Boolean) {
    val covers = demoCoverUrls()
    var menu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var linked by remember { mutableStateOf(false) }
    val bare = remember(covers) { demoAlbumPageContent(0, covers[0]) }
    val shown = remember(bare, linked) {
        if (linked) {
            bare.copy(
                userRating = 8.6f,
                userReview = DemoLinkedReview,
                lastPlayedAt = DemoLinkedPlayedAt,
            )
        } else {
            bare
        }
    }
    val pickerState = remember(covers) { demoLinkPickerState(covers) }
    val likelyRowPx = with(LocalDensity.current) { LikelyRowFromFoot.toPx() }
    DemoPhone(playing = playing, script = {
        menu = false
        picker = false
        linked = false
        delay(1_000)
        moveTo(PlayMenuFx, PlayMenuFy)
        delay(250)
        tap { menu = true }
        delay(650)
        moveTo("linkTo", fx = 0.4f)
        delay(250)
        tap {
            menu = false
            picker = true
        }
        delay(1_300)
        moveTo("linkPicker", fx = 0.45f, fy = 1f, dy = -likelyRowPx)
        delay(300)
        tap {
            picker = false
            linked = true
        }
        lift()
        delay(3_200)
    }) {
        DemoDetailHost {
            AlbumDetailScreen(
                uiState = shown,
                onBackClick = {},
                onSongClick = {},
                onToggleStar = {},
                onRetry = {},
                modifier = Modifier.fillMaxSize(),
            )
        }
        DemoDetailBar(cover = covers[0])
        // ▾'s menu, drawn in the phone (the app's is a popup window of its own), over the Play split.
        AnimatedVisibility(
            visible = menu,
            enter = YoinMotion.fadeIn(YoinMotionRole.Standard) +
                YoinMotion.scaleIn(YoinMotionRole.Expressive, initialScale = 0.9f, transformOrigin = TransformOrigin(0f, 1f)),
            exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = DemoMenuLift),
        ) {
            DropdownMenuGroup(shapes = MenuDefaults.groupShapes(), shadowElevation = MenuDefaults.ShadowElevation) {
                val close = { menu = false }
                PlayMenuItem(stringResource(R.string.cmp_play_menu_shuffle), YoinSymbols.Shuffle, close) {}
                PlayMenuItem(stringResource(R.string.detail_menu_play_next), YoinSymbols.SkipNext, close) {}
                PlayMenuItem(stringResource(R.string.detail_menu_add_to_queue), YoinSymbols.Queue, close) {}
                Box(modifier = Modifier.demoTarget("linkTo")) {
                    PlayMenuItem(stringResource(R.string.detail_menu_link_album), YoinSymbols.Link, close) { picker = true }
                }
            }
        }
        DemoPhoneSheet(open = picker, onDismiss = { picker = false }, modifier = Modifier.demoTarget("linkPicker")) {
            AlbumLinkPickerContent(
                state = pickerState,
                onQueryChange = {},
                onPick = {
                    picker = false
                    linked = true
                },
            )
        }
    }
}

/** A bottom sheet in the phone (a modal sheet is a window of its own): scrim, handle, [content]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BoxScope.DemoPhoneSheet(
    open: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable ColumnScope.() -> Unit,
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
            color = color,
            modifier = modifier.fillMaxWidth().topBarsPadding().padding(top = 24.dp).demoSheetFoot(color),
        ) {
            Column {
                BottomSheetDefaults.DragHandle(modifier = Modifier.align(Alignment.CenterHorizontally))
                content()
            }
        }
    }
}

/** Link to…'s list for Harbour Lights: its deluxe edition first (a likely match), then another of hers. */
private fun demoLinkPickerState(covers: List<String>) = AlbumLinkPickerState(
    rows = listOf(
        AlbumLinkPickerRow(
            albumId = "subsonic:tip-al0-deluxe",
            name = "${DemoAlbums[0].name} (Deluxe Edition)", // i18n-allow: demo album name
            artist = DemoAlbums[0].artist,
            year = 2025,
            coverUrl = covers[0],
            notes = 3,
            ratings = 1,
            plays = 12,
            likely = true,
        ),
        AlbumLinkPickerRow(
            albumId = "subsonic:tip-al4",
            name = DemoAlbums[4].name,
            artist = DemoAlbums[4].artist,
            year = 2023,
            coverUrl = covers[4],
            notes = 2,
            ratings = 4,
            plays = 30,
            likely = false,
        ),
        AlbumLinkPickerRow(
            albumId = "subsonic:tip-al2",
            name = DemoAlbums[2].name,
            artist = DemoAlbums[2].artist,
            year = 2022,
            coverUrl = covers[2],
            notes = 1,
            ratings = 2,
            plays = 8,
            likely = false,
        ),
    ),
)

private const val DemoLinkedReview = "Bought the vinyl at the harbour market." // i18n-allow: demo note words

/** The linked copy's last play: a fixed moment, so the page reads the same every loop. */
private val DemoLinkedPlayedAt = System.currentTimeMillis() - 2 * 86_400_000L

/** ▾ beside Play on the bar, and the likely row in the picker (fractions). */
private const val PlayMenuFx = 0.42f
private const val PlayMenuFy = 0.93f
/** The likely row's middle above the picker sheet's foot (the rows under it are fixed). */
private val LikelyRowFromFoot = 242.dp

/** The menu's foot above the bar's top. */
private val DemoMenuLift = 92.dp
