package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.SearchFieldEnd
import com.gpo.yoin.ui.component.SearchPlaceholder
import com.gpo.yoin.ui.component.YoinButtonGroup
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.home.HomeAccountButton
import com.gpo.yoin.ui.home.HomeAccountSwitcherDialog
import com.gpo.yoin.ui.home.homeAccountRowTag
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibrarySearchChipRow
import com.gpo.yoin.ui.library.LibrarySearchFilter
import com.gpo.yoin.ui.library.LibrarySearchScope
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.library.SearchResultsContent
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.settings.ProfileCard
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Library's search in another account (YOI-146), a song playing: the search opens out of its pill, a word typed
 * finds this account's results; the avatar in its corner opens the account card, another account picked there is
 * searched for the same word, the song still playing. Left with the other one picked, the app switches to it: its
 * Library, its avatar, nothing playing. The loop's start brings the first account back.
 */
@Composable
internal fun SearchOtherAccountDemo(playing: Boolean) {
    val covers = demoCoverUrls()
    val active = DemoAccounts[0]
    val other = remember { DemoAccounts.first { it.provider == ProviderKind.SPOTIFY } }
    val here = rememberDemoCollection(active)
    // In an order of its own, so the switch shows on the shelf.
    val there = rememberDemoCollection(other).let { remember(it) { it.copy(allItems = it.allItems?.reversed()) } }
    val found = remember(covers) { mapOf(active.id to demoFoundHere(covers), other.id to demoFoundThere(covers)) }
    val query = rememberTextFieldState()
    val scope = rememberCoroutineScope()
    var searchOpen by remember { mutableStateOf(false) }
    var keyboard by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    // The account in use; the one searched, and the one whose results are listed (null: none yet).
    var inUse by remember { mutableStateOf(active.id) }
    var picked by remember { mutableStateOf(active.id) }
    var listed by remember { mutableStateOf<String?>(null) }
    var cardOpen by remember { mutableStateOf(false) }
    // The song goes on until the account is switched, and is there again as the loop starts.
    var progress by remember { mutableFloatStateOf(0.32f) }
    LaunchedEffect(playing) {
        while (playing) {
            delay(PlaybackTickMs)
            progress = (progress + PlaybackTickMs / (DemoSongSeconds * 1_000f)) % 1f
        }
    }
    val openSearch: () -> Unit = {
        searchOpen = true
        keyboard = true
    }
    // The app switches once search is gone: to the account searched, playback stopped, the field emptied.
    val leave: () -> Unit = {
        searchOpen = false
        keyboard = false
        if (picked != inUse) {
            scope.launch {
                delay(SwitchMs)
                inUse = picked
                query.clearText()
                listed = null
            }
        }
    }
    val pick: (String) -> Unit = { id ->
        picked = id
        if (query.text.isNotEmpty()) {
            scope.launch {
                listed = null
                searching = true
                delay(SearchMs)
                listed = id
                searching = false
            }
        }
    }
    DemoPhone(playing = playing, script = {
        cardOpen = false
        picked = active.id
        inUse = active.id
        leave()
        query.clearText()
        listed = null
        searching = false
        delay(600)
        moveTo("librarySearchPill", fx = 0.4f)
        delay(200)
        tap(openSearch)
        delay(500)
        for (i in 1..DemoQuery.length) {
            query.setTextAndPlaceCursorAtEnd(DemoQuery.take(i))
            // The app searches as the word is typed.
            searching = true
            delay(110)
        }
        moveTo("searchKey")
        delay(100)
        tap {
            keyboard = false
            listed = active.id
            searching = false
        }
        delay(1_100)
        // Another account, on the card the avatar opens.
        moveTo("searchAvatar")
        delay(150)
        tap { cardOpen = true }
        delay(700)
        moveTo(homeAccountRowTag(other.id), fx = 0.4f)
        delay(200)
        tap {
            pick(other.id)
            cardOpen = false
        }
        delay(1_800)
        // Search left: the app goes over to the account searched.
        moveTo("searchBack")
        delay(150)
        tap(leave)
        lift()
        delay(1_600)
    }) {
        val targets = LocalDemoTargets.current
        // The song playing, in the account it plays in; none once the app is in the other one.
        val nowPlaying = remember(covers) { demoTrack(1, DemoAlbums[1], covers[1]) }
        val song = nowPlaying.takeIf { inUse == active.id }
        // The first account's Library lies over the other one's: it fades off it on the switch, and back over it.
        DemoAccountLibrary(library = there, account = other, inUse = inUse == other.id, songId = null, playing = false)
        AnimatedVisibility(
            visible = inUse == active.id,
            enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
            exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
            modifier = Modifier.matchParentSize(),
        ) {
            DemoAccountLibrary(
                library = here,
                account = active,
                inUse = inUse == active.id,
                songId = nowPlaying.id.toString(),
                playing = playing,
            )
        }
        // The pill opens M3's full-screen search, a window of its own: the phone's opens in its place.
        Box(
            modifier = Modifier
                .topBarsPadding()
                .fillMaxWidth()
                .padding(end = PillEndReserve)
                .height(PillBand)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(pass = PointerEventPass.Initial).consume()
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                        openSearch()
                    }
                },
        )
        YoinButtonGroup(
            selectedSection = YoinSection.LIBRARY,
            currentTrackId = song?.id?.toString(),
            currentTrackTitle = song?.title,
            currentTrackArtist = song?.artist,
            currentTrackCoverArtUrl = covers[1].takeIf { song != null },
            isPlaybackReady = song != null,
            connectionErrorMessage = null,
            playbackProgress = if (song != null) progress else 0f,
            isPlaying = playing && song != null,
            onHomeClick = {},
            onNowPlayingClick = {},
            onLibraryClick = {},
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        // As the switcher has them: the account picked leads, the others below it (the one in use among them).
        val cards = remember(picked) { DemoAccounts.map { it.copy(isActive = it.id == picked) } }
        DemoSearchSurface(
            open = searchOpen,
            pill = {
                val a = targets?.fraction("librarySearchPill", 0f, 0f, 0f, 0f)
                val b = targets?.fraction("librarySearchPill", 1f, 1f, 0f, 0f)
                if (a == null || b == null) null else Rect(a, b)
            },
            keyboard = keyboard,
            onSearchKey = { keyboard = false },
            query = query,
            searching = searching,
            onBack = leave,
            account = cards.first { it.isActive },
            cards = cards,
            cardOpen = cardOpen,
            onCardOpenChange = { cardOpen = it },
            onPick = pick,
            catalogScope = LibrarySearchScope.SpotifyGlobal.takeIf { picked == other.id },
        ) {
            SearchResultsContent(
                searchResults = listed?.let(found::get),
                isSearching = searching && listed == null,
                resultsQuery = DemoQuery,
                activeSongId = nowPlaying.id.toString(),
                isPlaying = playing,
                notedSongIds = emptySet(),
                onArtistClick = {},
                onAlbumClick = {},
                onPlaylistClick = {},
                onSongClick = { _, _, _ -> },
                onSongLongClick = null,
                coverArtUrlBuilder = null,
                profileId = picked,
            )
        }
    }
}

/** [account]'s Library. The one not in use keeps its parts' names to itself: the touch goes to the other. */
@Composable
private fun DemoAccountLibrary(library: LibraryUiState.Content, account: ProfileCard, inUse: Boolean, songId: String?, playing: Boolean) {
    CompositionLocalProvider(LocalDemoTargets provides LocalDemoTargets.current.takeIf { inUse }) {
        LibraryContent(
            uiState = library,
            activeSongId = songId,
            isPlaying = playing,
            onTabSelected = {},
            onSearchQueryChanged = {},
            onClearSearch = {},
            onNavigateToSettings = {},
            onArtistClick = {},
            onAlbumClick = {},
            onPlaylistClick = {},
            onSongClick = {},
            onRetry = {},
            coverArtUrlBuilder = null,
            headerAction = { HomeAccountButton(card = account, onClick = {}, modifier = it) },
            inbox = DemoInboxSlot,
            allGridState = rememberLazyGridState(),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * M3's ExpandedFullScreenSearchBar (a dialog window in the app) drawn on the phone: its surface grows out of the
 * pill's own bounds on the search bar's springs, the field from the pill's width to the page's, the rest coming in
 * with it. What it holds is Library's own: the M3 field, the account avatar in the corner and its card, the chips.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BoxScope.DemoSearchSurface(
    open: Boolean,
    pill: () -> Rect?,
    keyboard: Boolean,
    onSearchKey: () -> Unit,
    query: TextFieldState,
    searching: Boolean,
    onBack: () -> Unit,
    account: ProfileCard,
    cards: List<ProfileCard>,
    cardOpen: Boolean,
    onCardOpenChange: (Boolean) -> Unit,
    onPick: (String) -> Unit,
    catalogScope: LibrarySearchScope?,
    results: @Composable () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    // SearchBarState's own.
    val expand = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val collapse = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(open) { if (open) progress.animateTo(1f, expand) else progress.animateTo(0f, collapse) }
    val shown by remember { derivedStateOf { progress.value > 0.02f } }
    if (!shown && !open) return
    var keyboardHeight by remember { mutableStateOf(0) }
    val keyboardShown by animateDpAsState(
        targetValue = if (keyboard && open) with(LocalDensity.current) { keyboardHeight.toDp() } else 0.dp,
        animationSpec = YoinMotion.spatialSpring(),
        label = "demoSearchKeyboard",
    )
    // The card and the avatar changing hands, as HomeAccountSwitcherHost keeps them.
    var cardShown by remember { mutableStateOf(false) }
    var avatarUp by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    if (cardOpen) cardShown = true
    val color = SearchBarDefaults.colors().containerColor
    Layout(
        contents = listOf<@Composable () -> Unit>(
            {
                Surface(
                    color = color,
                    shape = RoundedCornerShape(PillCorner * (1f - progress.value.coerceIn(0f, 1f))),
                    modifier = Modifier.fillMaxSize(),
                    content = {},
                )
            },
            {
                Box {
                    DemoSearchField(query = query, open = open, searching = searching, onBack = onBack)
                    if (open) {
                        HomeAccountButton(
                            card = account,
                            onClick = { onCardOpenChange(true) },
                            hidden = cardShown && avatarUp,
                            onAvatarPositioned = { anchor = it },
                            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).demoTarget("searchAvatar"),
                        )
                    }
                }
            },
            {
                Column {
                    HorizontalDivider(color = SearchBarDefaults.colors().dividerColor)
                    var filter by remember { mutableStateOf(LibrarySearchFilter.All) }
                    LibrarySearchChipRow(
                        catalogScope = catalogScope,
                        selectedScope = LibrarySearchScope.CurrentLibrary,
                        onScopeSelected = {},
                        // Subsonic's search has no playlists (searchFiltersFor).
                        filters = LibrarySearchFilter.entries.filter { it != LibrarySearchFilter.Playlists || catalogScope != null },
                        selectedFilter = filter,
                        onFilterSelected = { filter = it },
                        extra = null,
                        onExtraSelected = {},
                        fillCanvas = false,
                        showInbox = true,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    // The surface yields to the keyboard.
                    Box(Modifier.weight(1f).padding(bottom = keyboardShown.coerceAtLeast(0.dp))) { results() }
                }
            },
            // As tall as the status bar: the field comes down clear of it as the surface opens.
            { Box(Modifier.topBarsPadding()) },
        ),
        modifier = Modifier.matchParentSize(),
    ) { (surface, field, content, statusBar), constraints ->
        val p = progress.value.coerceIn(0f, 1f)
        val screen = constraints
        val from = pill()?.let {
            Rect(it.left * screen.maxWidth, it.top * screen.maxHeight, it.right * screen.maxWidth, it.bottom * screen.maxHeight)
        } ?: Rect(0f, 0f, screen.maxWidth.toFloat(), SearchBarDefaults.InputFieldHeight.toPx())
        val width = lerp(from.width, screen.maxWidth.toFloat(), p).roundToInt()
        val height = lerp(from.height, screen.maxHeight.toFloat(), p).roundToInt()
        val left = lerp(from.left, 0f, p).roundToInt()
        val top = lerp(from.top, 0f, p).roundToInt()
        val pad = (8.dp.toPx() * p).roundToInt()
        val inset = pad + (statusBar.first().measure(Constraints()).height * p).roundToInt()
        val surfacePlaceable = surface.first().measure(Constraints.fixed(width, height))
        val fieldPlaceable = field.first().measure(Constraints.fixed(width, from.height.roundToInt()))
        val fieldBottom = inset + fieldPlaceable.height + pad
        val contentPlaceable = content.first().measure(Constraints.fixed(width, (height - fieldBottom).coerceAtLeast(0)))
        layout(screen.maxWidth, screen.maxHeight) {
            surfacePlaceable.place(left, top)
            fieldPlaceable.place(left, top + inset)
            contentPlaceable.placeWithLayer(left, top + fieldBottom) { alpha = p }
        }
    }
    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .onSizeChanged { keyboardHeight = it.height }
            .graphicsLayer { translationY = (size.height - keyboardShown.toPx()).coerceAtLeast(0f) },
    ) {
        DemoKeyboard(clip = "", clipShown = false, onClip = {}, onSearch = onSearchKey)
    }
    if (cardShown) {
        HomeAccountSwitcherDialog(
            visible = cardOpen,
            anchor = anchor,
            cards = cards,
            onRequestClose = { onCardOpenChange(false) },
            onDismissed = {
                avatarUp = false
                cardShown = false
            },
            onSwitch = { card, _ ->
                onPick(card.id)
                onCardOpenChange(false)
            },
            onManageAccounts = {},
            onAddAccount = {},
            onOpenSettings = {},
            onEditHome = null,
            onAvatarTaken = { avatarUp = true },
            onAvatarHandedBack = { avatarUp = false },
            inPlace = true,
        )
    }
}

/** Library's search field as its surface has it (LibraryScreen's inputField), taking no focus on the demo phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DemoSearchField(query: TextFieldState, open: Boolean, searching: Boolean, onBack: () -> Unit) {
    SearchBarDefaults.InputField(
        state = query,
        onSearch = {},
        expanded = open,
        onExpandedChange = {},
        placeholder = { SearchPlaceholder(stringResource(R.string.library_search_placeholder_library)) },
        leadingIcon = {
            if (open) {
                IconButton(onClick = onBack, modifier = Modifier.demoTarget("searchBack").handPointer()) {
                    Icon(imageVector = YoinSymbols.Back, contentDescription = null)
                }
            } else {
                Icon(imageVector = YoinSymbols.Search, contentDescription = null)
            }
        },
        trailingIcon = {
            if (query.text.isNotEmpty()) SearchFieldEnd(searching = searching, onClear = {})
        },
        modifier = Modifier
            .focusProperties { canFocus = false }
            .fillMaxWidth()
            .padding(end = if (open) SearchAvatarReserve else 0.dp),
    )
}

private fun demoFound(album: DemoAlbum, id: String, name: String, cover: String, provider: (String) -> MediaId) = Album(
    id = provider(id),
    name = name,
    artist = album.artist,
    artistId = null,
    coverArt = CoverRef.Url(cover),
    songCount = 10,
    durationSec = null,
    year = 2024,
    genre = null,
)

/** What "light" finds in the account in use. */
private fun demoFoundHere(covers: List<String>) = SearchResults(
    tracks = listOf(demoTrack(0, DemoAlbums[0], covers[0])),
    albums = listOf(demoFound(DemoAlbums[0], "tip-found-0", DemoAlbums[0].name, covers[0], MediaId::subsonic)),
)

/** And in the other one: its own songs and album. */
private fun demoFoundThere(covers: List<String>): SearchResults {
    fun song(index: Int, title: String, album: Int): Track = demoTrack(index, DemoAlbums[album], covers[album])
        .copy(id = MediaId.spotify("tip-there-$index"), title = title)
    return SearchResults(
        tracks = listOf(
            song(1, "First Light", 3), // i18n-allow: demo song name
            song(2, "City Light", 5), // i18n-allow: demo song name
        ),
        albums = listOf(demoFound(DemoAlbums[5], "tip-found-5", "Winter Light", covers[5], MediaId::spotify)), // i18n-allow: demo album name
    )
}

private const val DemoQuery = "light"

/** How long an account takes to answer. */
private const val SearchMs = 550L

/** Search closing back into its pill, before the app goes over to the account it was left in. */
private const val SwitchMs = 500L
private const val DemoSongSeconds = 203
private const val PlaybackTickMs = 250L

/** M3's SearchBarCornerRadius: half the field's height. */
private val PillCorner = 28.dp

/** Library's header band and the corner the avatar keeps in it; the same corner in the search surface. */
private val PillBand = 64.dp
internal val PillEndReserve = 72.dp
private val SearchAvatarReserve = 56.dp
