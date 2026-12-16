package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.theme.ShapedStateLayer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import com.gpo.yoin.desktop.app.latencyLive
import com.gpo.yoin.desktop.shell.YoinButton
import com.gpo.yoin.desktop.app.latencyMark
import com.gpo.yoin.desktop.shell.handCursor
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Activity
import com.gpo.yoin.desktop.data.HomeLayouts
import com.gpo.yoin.desktop.data.MacEchoes
import com.gpo.yoin.desktop.data.MacRediscover
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.RediscoverWords
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.rediscoverBand
import com.gpo.yoin.desktop.data.HomeFeed
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.JumpCell
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.OtherAccountPick
import com.gpo.yoin.desktop.res.dialog_cancel
import com.gpo.yoin.desktop.res.home_made_for_you
import com.gpo.yoin.desktop.res.home_other_profiles
import com.gpo.yoin.desktop.res.home_other_switch_body
import com.gpo.yoin.desktop.res.home_other_switch_confirm
import com.gpo.yoin.desktop.res.home_other_switch_title
import com.gpo.yoin.desktop.data.memories.MacMemory
import androidx.compose.ui.platform.testTag
import com.gpo.yoin.desktop.shell.hoverCard
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import org.jetbrains.compose.resources.pluralStringResource
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.BackdropArtwork
import com.gpo.yoin.desktop.ported.component.MemoryMark
import com.gpo.yoin.desktop.ported.component.ScoreCookie
import com.gpo.yoin.desktop.ported.component.ratingLabel
import com.gpo.yoin.desktop.ported.component.rememberBackdropColors
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinContainerShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRounded
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.edit_home
import com.gpo.yoin.desktop.res.home_activities
import com.gpo.yoin.desktop.res.home_jump_back_in
import com.gpo.yoin.desktop.res.home_all_memories
import com.gpo.yoin.desktop.res.mem_card_excerpt_quote
import com.gpo.yoin.desktop.res.mem_empty_title
import com.gpo.yoin.desktop.res.mem_topbar_last_heard
import com.gpo.yoin.desktop.res.memory_ledger_open
import com.gpo.yoin.desktop.res.memory_ledger_scores_label
import com.gpo.yoin.desktop.res.memory_ledger_writings_label
import com.gpo.yoin.desktop.res.home_memories_empty
import com.gpo.yoin.desktop.res.home_playlists
import com.gpo.yoin.desktop.res.home_recently_added
import com.gpo.yoin.desktop.res.home_recently_played
import com.gpo.yoin.desktop.res.echoes_anniversary
import com.gpo.yoin.desktop.res.echoes_card_eyebrow
import com.gpo.yoin.desktop.res.echoes_card_footer
import com.gpo.yoin.desktop.res.echoes_kind_note
import com.gpo.yoin.desktop.res.echoes_kind_rating
import com.gpo.yoin.desktop.res.echoes_kind_review
import com.gpo.yoin.desktop.res.echoes_listened
import com.gpo.yoin.desktop.res.echoes_plays
import com.gpo.yoin.desktop.res.echoes_released_today
import com.gpo.yoin.desktop.res.echoes_title_date_pattern
import com.gpo.yoin.desktop.res.echoes_years_ago
import com.gpo.yoin.desktop.res.home_rediscover_eyebrow_months
import com.gpo.yoin.desktop.res.home_rediscover_eyebrow_years
import com.gpo.yoin.desktop.res.home_rediscover_notes
import com.gpo.yoin.desktop.res.home_rediscover_reviewed
import com.gpo.yoin.desktop.res.home_rediscover_tracks_rated
import com.gpo.yoin.desktop.res.jbi_na
import com.gpo.yoin.desktop.res.kind_album
import com.gpo.yoin.desktop.res.kind_artist
import com.gpo.yoin.desktop.res.kind_playlist
import com.gpo.yoin.desktop.res.n_plays
import com.gpo.yoin.desktop.res.n_minutes
import com.gpo.yoin.desktop.res.n_songs
import com.gpo.yoin.desktop.res.welcome_body
import com.gpo.yoin.desktop.res.welcome_sign_in
import com.gpo.yoin.desktop.res.welcome_title
import com.gpo.yoin.desktop.shell.FailedState
import com.gpo.yoin.desktop.shell.Load
import com.gpo.yoin.desktop.shell.LoadingState
import com.gpo.yoin.desktop.shell.LocalMainWidth
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.SectionTitle
import com.gpo.yoin.desktop.shell.ShellLayout
import com.gpo.yoin.desktop.shell.contextMenu
import com.gpo.yoin.desktop.shell.itemMenu
import com.gpo.yoin.desktop.shell.lerpTo
import com.gpo.yoin.desktop.shell.menuLabels
import androidx.compose.runtime.mutableStateOf
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.shared.echoes.EchoesHomeMode
import com.gpo.yoin.shared.home.HomeFeedRow
import com.gpo.yoin.shared.home.HomeSection
import com.gpo.yoin.shared.home.homeFeedRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import com.gpo.yoin.desktop.app.latencyTarget
import com.gpo.yoin.desktop.res.menu_play
import com.gpo.yoin.desktop.res.home_section_failed
import com.gpo.yoin.desktop.res.home_section_retry
import com.gpo.yoin.desktop.shell.ClickFire
import com.gpo.yoin.desktop.shell.PageScrollbar
import com.gpo.yoin.desktop.shell.desktopClickable

internal data class HomeData(
    val recent: List<LibraryItem>,
    val newest: List<LibraryItem>,
    val frequent: List<LibraryItem>,
    val playlists: List<LibraryItem>,
    /** Reads that failed: their sections say so, the rest of Home shows (YOI-95). */
    val failed: Set<HomeFeed.Part> = emptySet(),
    /** Made For You: the service's playlists for this listener (Apple Music's personal mixes); none elsewhere. */
    val madeForYou: List<LibraryItem> = emptyList(),
)

/**
 * Home's four service reads, each on its own (YOI-95): one that fails — a Spotify app in development mode refused or
 * rate-limited on one endpoint — leaves its sections with a note ([HomeFeed.failedSections]) and is logged with its
 * reason, status and endpoint; Home fails as a page only when every read failed (offline, signed out).
 */
private suspend fun loadHome(app: YoinApp): HomeData? {
    val lib = app.library.value ?: return null
    return coroutineScope {
        suspend fun part(p: HomeFeed.Part, read: suspend () -> List<LibraryItem>): Result<List<LibraryItem>> = try {
            Result.success(read())
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Throwable) {
            com.gpo.yoin.desktop.app.CrashLog.warn("home", "Home ${p.name.lowercase()} read failed: ${com.gpo.yoin.desktop.data.LibraryException.describe(e)}")
            Result.failure(e)
        }
        val recent = async { part(HomeFeed.Part.RECENT) { lib.recentlyPlayed(20) } }
        val newest = async { part(HomeFeed.Part.NEWEST) { lib.recentlyAdded(24) } }
        val frequent = async { part(HomeFeed.Part.FREQUENT) { lib.frequent(20) } }
        val playlists = async { part(HomeFeed.Part.PLAYLISTS) { lib.playlists() } }
        // Made For You is extra: when it can't be read its section just doesn't show (Android's empty row).
        val madeForYou = async {
            try {
                lib.madeForYou()
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Throwable) {
                com.gpo.yoin.desktop.app.CrashLog.warn("home", "Home made-for-you read failed: ${com.gpo.yoin.desktop.data.LibraryException.describe(e)}")
                emptyList()
            }
        }
        val reads = mapOf(HomeFeed.Part.RECENT to recent.await(), HomeFeed.Part.NEWEST to newest.await(), HomeFeed.Part.FREQUENT to frequent.await(), HomeFeed.Part.PLAYLISTS to playlists.await())
        if (reads.values.all { it.isFailure }) throw reads.getValue(HomeFeed.Part.NEWEST).exceptionOrNull()!!
        fun of(p: HomeFeed.Part) = reads.getValue(p).getOrDefault(emptyList())
        HomeData(
            of(HomeFeed.Part.RECENT), of(HomeFeed.Part.NEWEST), of(HomeFeed.Part.FREQUENT), of(HomeFeed.Part.PLAYLISTS),
            failed = reads.filterValues { it.isFailure }.keys,
            madeForYou = madeForYou.await(),
        )
    }
}

/**
 * Home (prototype V1 dkHome, owner's 2026-12-03 changes): no "Home" title or greeting block (the greeting
 * sits by the avatar). Android's sections in the account's layout (Mac 0.8 WP13: :shared HomeLayout, synced with the
 * phone as `home_layout`; Edit Home changes it): Activities, Jump Back In, Recently Added, 回响 / Echoes (Rediscover's
 * slot), Recently Played, Your Playlists, and the Memories deck in All Memories' slot, each in the Mac's own
 * composition; two columns when wide, paired as the layout pairs them.
 */
@Composable
fun HomePage(app: YoinApp) {
    val lib by app.library.collectAsState()
    if (lib == null) {
        Welcome(app)
        return
    }
    val (load, retry) = rememberHomeData(app)
    when (load) {
        Load.Loading -> LoadingState()
        is Load.Failed -> FailedState(load.error, retry)
        is Load.Ready -> load.value?.let { HomeContent(app, it, retry) } ?: Welcome(app)
    }
}

/**
 * Home's lists. YOI-61 phase 2: Home as last read draws at once (Back, ⌘1, leaving the full-screen Library) — with its
 * scroll put back by the shell — and is read again quietly; the new read replaces it
 * only if something changed.
 */
@Composable
internal fun rememberHomeData(app: YoinApp): Pair<Load<HomeData?>, () -> Unit> {
    val epoch = app.libraryEpoch
    var attempt by remember(epoch) { mutableStateOf(0) }
    var load by remember(epoch) {
        mutableStateOf<Load<HomeData?>>((app.keptHome as? Pair<*, *>)?.takeIf { it.first == epoch }?.let { Load.Ready(it.second as HomeData?) } ?: Load.Loading)
    }
    LaunchedEffect(epoch, attempt) {
        val shown = load is Load.Ready
        load = try {
            val home = loadHome(app)
            app.keptHome = epoch to home
            Load.Ready(home)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (shown) load else Load.Failed(e)
        }
    }
    return load to { attempt++; Unit }
}

@Composable
private fun Welcome(app: YoinApp) {
    Column(Modifier.fillMaxSize().padding(48.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(Res.string.welcome_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.displaySmall.copy(fontFamily = googleSansFlexRounded(), fontWeight = FontWeight.SemiBold))
        Text(
            stringResource(Res.string.welcome_body), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
        )
        YoinButton(onClick = { app.nav.go(Route.SignIn) }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.welcome_sign_in)) }
    }
}

/** What Home shows of each section today: whether it has anything (Android's `hasContent` per section). */
private class HomeSections(
    val activities: List<Activity>,
    val jbi: List<JumpCell>,
    val recentlyPlayed: List<LibraryItem>,
    val playlists: List<LibraryItem>,
    val echoes: HomeEchoes?,
    val newest: List<LibraryItem>,
    /** Sections whose read failed: shown with a note rather than hidden. */
    val failed: Set<HomeSection> = emptySet(),
    val madeForYou: List<LibraryItem> = emptyList(),
    val others: List<OtherAccountPick> = emptyList(),
) {
    fun hasContent(s: HomeSection): Boolean = s in failed || hasOwnContent(s)

    fun hasOwnContent(s: HomeSection): Boolean = when (s) {
        HomeSection.Activities -> activities.isNotEmpty()
        HomeSection.JumpBackIn -> jbi.isNotEmpty()
        HomeSection.RecentlyAdded -> newest.isNotEmpty()
        HomeSection.Rediscover -> echoes != null && echoes.mode != EchoesHomeMode.Hidden
        HomeSection.RecentlyPlayed -> recentlyPlayed.isNotEmpty()
        HomeSection.YourPlaylists -> playlists.isNotEmpty()
        HomeSection.MemoryGrid -> true
        HomeSection.MadeForYou -> madeForYou.isNotEmpty()
        HomeSection.OtherProfiles -> others.isNotEmpty()
        // Not drawn on the Mac (HomeLayouts.DRAWN): kept in the layout, shown on the phone.
        HomeSection.LyricHighlight -> false
    }
}

/** A section whose read failed (YOI-95): one quiet line and Try again, where its content would be. */
@Composable
private fun SectionFailedNote(s: HomeSection, retry: () -> Unit) {
    Row(Modifier.testTag(HomeTags.failed(s.id)), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(Res.string.home_section_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(Res.string.home_section_retry), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).desktopClickable(onClickLabel = stringResource(Res.string.home_section_retry)) { retry() }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** 回响's words from the app's strings (Android's resources). */
private object ResourceEchoWords : MacEchoes.Words {
    override suspend fun yearsAgo(years: Int) = getPluralString(Res.plurals.echoes_years_ago, years, years)
    override suspend fun turns(years: Int) = getPluralString(Res.plurals.echoes_anniversary, years, years)
    override suspend fun plays(count: Int) = getPluralString(Res.plurals.echoes_plays, count, count)
    override suspend fun cardEyebrow(years: Int) = getPluralString(Res.plurals.echoes_card_eyebrow, years, years)
    override suspend fun cardFooter(kind: String, year: Int) = getString(Res.string.echoes_card_footer, kind, year)
    override suspend fun kindReview() = getString(Res.string.echoes_kind_review)
    override suspend fun kindNote() = getString(Res.string.echoes_kind_note)
    override suspend fun kindRating() = getString(Res.string.echoes_kind_rating)
    override suspend fun releasedToday() = getString(Res.string.echoes_released_today)
    override suspend fun listened() = getString(Res.string.echoes_listened)
}

private object ResourceRediscoverWords : RediscoverWords {
    override suspend fun monthsAway(months: Int) = getPluralString(Res.plurals.home_rediscover_eyebrow_months, months, months)
    override suspend fun yearsAway(years: Int) = getPluralString(Res.plurals.home_rediscover_eyebrow_years, years, years)
    override suspend fun reviewed() = getString(Res.string.home_rediscover_reviewed)
    override suspend fun notes(count: Int) = getPluralString(Res.plurals.home_rediscover_notes, count, count)
    override suspend fun tracksRated(count: Int) = getPluralString(Res.plurals.home_rediscover_tracks_rated, count, count)
}

/**
 * Today's 回响 (Android `EchoesViewModel` + `HomeRediscoverEngine`'s fallback): the day from the store and the libraries'
 * albums, worded; Rediscover's picks for the account in use (without the albums Recently Added shows).
 */
private suspend fun loadEchoes(app: YoinApp, d: StoreData, lib: MusicLibrary, newest: List<LibraryItem>): HomeEchoes {
    val now = app.clock()
    val today = java.time.Instant.ofEpochMilli(now).atZone(app.zone).toLocalDate()
    val albums = withContext(Dispatchers.IO) { app.echoAlbums() }
    val day = MacEchoes.day(today, MacEchoes.inputs(d, albums, app.zone))
    val copy = MacEchoes.Copy.of(day, ResourceEchoWords)
    val active = d.activeAccount
    fun cover(card: MacEchoes.Card): String? {
        val ref = MacEchoes.AlbumRef.parse(card.albumKey ?: card.songKey) ?: return null
        return if (ref.accountId == active?.id && ref.source == lib.source) lib.coverUrl(card.coverKey, 400) else null
    }
    val covers = (copy.cards + copy.row).associate { it.key to cover(it) }
    val fallback = if (active == null) emptyList() else MacRediscover.shelf(
        d, active, lib.source, albums[active.id].orEmpty(), now,
        excludeAlbumIds = newest.filter { it.kind == ItemKind.ALBUM }.mapTo(HashSet()) { it.id },
    )
    val tiles = fallback.map { f ->
        EchoTileModel(
            key = f.key, title = f.title, subtitle = f.artistName?.takeIf(String::isNotBlank) ?: f.albumName,
            band = rediscoverBand(f, now, ResourceRediscoverWords), coverUrl = lib.coverUrl(f.coverRef, 400),
            song = f.song != null, score = f.score,
        )
    }
    val date = if (copy.cards.isEmpty() && copy.row.isEmpty()) {
        null
    } else {
        val pattern = getString(Res.string.echoes_title_date_pattern)
        today.format(java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.getDefault()))
    }
    return HomeEchoes(copy, date, covers, active?.id, fallback, tiles)
}

/** Only the store fields Home renders: excludes libraryOpens, settings, inbox and pendingScrobbles so clicks/volume never recompose Home. */
private data class HomeStoreKey(
    val activeAccountId: String?,
    val accounts: List<com.gpo.yoin.desktop.data.Account>,
    val plays: List<com.gpo.yoin.desktop.data.PlayRecord>,
    val albumScores: Map<String, Float>,
    val albumRatings: List<com.gpo.yoin.desktop.data.AlbumRatingRecord>,
    val albumNotes: Map<String, List<com.gpo.yoin.desktop.data.Note>>,
    val notes: Map<String, List<com.gpo.yoin.desktop.data.Note>>,
    val localRatings: List<com.gpo.yoin.desktop.data.LocalRating>,
    val homeLayouts: Map<String, com.gpo.yoin.desktop.data.HomeLayoutRecord>,
)

private fun StoreData.homeKey() = HomeStoreKey(
    activeAccountId, accounts, plays, albumScores, albumRatings, albumNotes, notes, localRatings, homeLayouts,
)

@Composable
private fun HomeContent(app: YoinApp, d: HomeData, retry: () -> Unit) {
    SideEffect { com.gpo.yoin.desktop.app.LatencyProbe.count("home") }
    val storeKey by remember(app) { app.store.data.map { it.homeKey() }.distinctUntilChanged() }
        .collectAsState(app.store.data.value.homeKey())
    val store = app.store.data.value
    val feedAlbums by remember(app) { app.libraryFeed.state.map { it.contents?.albums }.distinctUntilChanged() }
        .collectAsState(app.libraryFeed.state.value.contents?.albums)
    val lib = app.library.value ?: return
    val mainW = LocalMainWidth.current
    val two = ShellLayout.homeTwoColumns(mainW)
    SideEffect { app.homeTwoColumns = two }
    // 回响's anniversaries read the library's albums: read them again when they are missing or old (Library's rule).
    LaunchedEffect(lib) { app.libraryFeed.open() }
    val w = mainW - 64f
    val half = if (two) (w - 32f) / 2 else w
    val activities = remember(storeKey.plays, d) { HomeFeed.activities(storeKey.plays, d.recent, d.playlists, { lib.coverUrl(it) }) }
    val jbi = remember(d, storeKey.albumScores, storeKey.albumRatings, storeKey.albumNotes) { HomeFeed.jumpBackIn(d.frequent, d.recent, store.shownAlbumScores, storeKey.albumNotes) }
    // Memories (Mac 0.8 WP16): Android's album Memories, read once a run (their albums' songs for the account in use).
    LaunchedEffect(app.libraryEpoch) { app.memories.open() }
    val recentlyPlayed = remember(d, activities) { HomeFeed.recentlyPlayed(d.recent, activities) }
    val hiddenPlaylists = app.hiddenPlaylists.toSet()
    val playlists = remember(d.playlists, hiddenPlaylists, app.playlistsEpoch) {
        d.playlists.filterNot { it.id in hiddenPlaylists }.map(app::shownPlaylist)
    }
    val dayStamp = remember(app.clock() / 60_000L, app.zone) {
        java.time.Instant.ofEpochMilli(app.clock()).atZone(app.zone).toLocalDate()
    }
    val echoesKey = remember(storeKey, feedAlbums, lib, d.newest, dayStamp) {
        listOf(storeKey, feedAlbums, lib, d.newest, dayStamp)
    }
    @Suppress("UNCHECKED_CAST")
    val keptEchoes = remember(echoesKey) {
        app.keptHomeEchoes?.takeIf { it.first == echoesKey }?.second as? HomeEchoes
    }
    val echoes by produceState<HomeEchoes?>(keptEchoes, echoesKey) {
        if (keptEchoes != null) {
            value = keptEchoes
            return@produceState
        }
        val fresh = withContext(Dispatchers.Default) { loadEchoes(app, app.store.data.value, lib, d.newest) }
        app.keptHomeEchoes = echoesKey to fresh
        value = fresh
    }
    val failedSections = remember(d.failed) { HomeFeed.failedSections(d.failed) }
    // On Your Other Accounts: what the other accounts played here lately (another account's library isn't open, so a
    // cover shows only when its reference is already a URL: Spotify and Apple Music; a Subsonic cover is its backdrop).
    val others = remember(storeKey.plays, storeKey.accounts, storeKey.activeAccountId, dayStamp) {
        HomeFeed.otherAccounts(storeKey.plays, storeKey.accounts, storeKey.activeAccountId, app.clock(), { com.gpo.yoin.desktop.image.ArtworkUrls.asUrl(it, 400) })
    }
    val sections = HomeSections(activities, jbi, recentlyPlayed, playlists, echoes, d.newest, failedSections, d.madeForYou, others)
    // The account's layout (the phone's, through cloud sync), as Home shows it at this width: Android's
    // HomeLayout.forTwoColumn, then the sections this Mac draws that have something today, then the rows the pairs make.
    val layout = remember(storeKey.homeLayouts, storeKey.activeAccountId, storeKey.accounts, two) {
        HomeLayouts.of(store, store.activeAccount?.id).forTwoColumn(two)
    }
    val displayed = layout.enabledSections.filter { it in HomeLayouts.DRAWN && sections.hasContent(it) }
    val rows = homeFeedRows(displayed, layout.pairs, two)
    // Each row's size (Edit Home, Android's S–XL as rows): a pair takes its left half's, as on the phone.
    @Composable
    fun section(s: HomeSection, width: Float, units: Int, modifier: Modifier = Modifier) {
        if (s == HomeSection.Rediscover) {
            echoes?.let { EchoesSection(app, it, width, modifier) }
            return
        }
        val title = stringResource(
            when (s) {
                HomeSection.Activities -> Res.string.home_activities
                HomeSection.JumpBackIn -> Res.string.home_jump_back_in
                HomeSection.RecentlyAdded -> Res.string.home_recently_added
                HomeSection.RecentlyPlayed -> Res.string.home_recently_played
                HomeSection.YourPlaylists -> Res.string.home_playlists
                HomeSection.MadeForYou -> Res.string.home_made_for_you
                HomeSection.OtherProfiles -> Res.string.home_other_profiles
                else -> Res.string.home_all_memories
            },
        )
        Column(modifier) {
            SectionTitle(title, Modifier.height(40.dp))
            Spacer(Modifier.height(8.dp))
            if (s in failedSections && !sections.hasOwnContent(s)) {
                SectionFailedNote(s, retry)
                return@Column
            }
            when (s) {
                HomeSection.Activities -> Activities(app, activities, width, units)
                HomeSection.JumpBackIn -> JumpBackIn(app, jbi, width, units)
                HomeSection.RecentlyAdded -> RecentlyAdded(app, d.newest, width, units)
                HomeSection.RecentlyPlayed -> Shelf(app, recentlyPlayed, rows = units)
                HomeSection.YourPlaylists -> Shelf(app, playlists, rows = units)
                HomeSection.MadeForYou -> Shelf(app, d.madeForYou, rows = units)
                HomeSection.OtherProfiles -> OtherAccountsShelf(app, others, rows = units)
                else -> MemoriesSection(app, width)
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        // YOI-61 phase 4: compose Home sections lazily so Back to Home only builds the rows on screen (cuts Back
        // frame time dramatically instead of eagerly composing all 7 sections + 365-day Memories grid on frame 0).
        val listState = rememberLazyListState()
        val probeId = remember { Any() } // the latency probe: each Home drawn anew counts as a change
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().latencyTarget("home.list")
                .latencyMark("page.content", "home#" + System.identityHashCode(probeId))
                .latencyLive("home.scroll") { listState.firstVisibleItemIndex * 100_000 + listState.firstVisibleItemScrollOffset },
            contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            // Positional items so inserting Echoes at index 0 keeps viewport at top (matching Column scroll semantics).
            items(rows.size) { i ->
                when (val row = rows[i]) {
                    is HomeFeedRow.Halves -> Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                        val units = layout.unitsOf(row)
                        section(row.left, half, units, Modifier.weight(1f))
                        section(row.right, half, units, Modifier.weight(1f))
                    }
                    is HomeFeedRow.Full -> section(row.section, w, layout.unitsOf(row.section))
                }
            }
        }
        PageScrollbar(listState)
        // The compact Edit Home key (owner: Edit Home still needed, in a compact place).
        Box(Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 20.dp)) {
            RoundKey(YoinSymbols.Edit, stringResource(Res.string.edit_home), { app.overlay = Overlay.EditHome }, size = 36.dp, iconSize = 18.dp)
        }
    }
}

// ------------------------------------------------------------------------------------------ pieces

/**
 * A click opens — on the press, never held back for a double-click (YOI-61) — and a right-click opens the menu: every
 * Home, Library, Artist and Search cell. A click on the cover plays ([CoverWithPlay], YOI-95: the cover itself, its
 * shape turning into the triangle under the pointer, instead of 2026-12-07's round hover key). [source]: the cell's
 * hover and press.
 */
@Composable
fun Modifier.itemGestures(
    app: YoinApp,
    item: LibraryItem,
    source: MutableInteractionSource? = null,
    shape: Shape = CellShape,
    outset: Dp = CellOutset,
): Modifier {
    val scope = rememberCoroutineScope()
    val labels = menuLabels()
    // The hover / press layer is the rounded [shape] grown by [outset] around the cell; the cell itself is never
    // clipped to it (YOI-95: the clip shaved the first letter of a card's last line, "LLIT" for "ILLIT").
    val layer = remember(shape, outset) { ShapedStateLayer(shape, outset) }
    return this.latencyTarget("item:" + item.key)
        .prefetchOnHover(app, item)
        .contextMenu({ app.openMenu(it) }) { at -> itemMenu(app, labels, at, item, scope) }
        .desktopClickable(interactionSource = source, indication = layer) { app.open(item) }
}

/**
 * Lets a clipping list (a LazyRow shelf) draw [by] past its edges, where a cell's hover layer reaches ([CellOutset]),
 * while it keeps its place: it is laid out [by] larger on every side and pulled back; give it [by] of content padding.
 */
fun Modifier.bleed(by: Dp): Modifier = layout { m, c ->
    val px = by.roundToPx()
    val grownW = if (c.hasBoundedWidth) c.maxWidth + 2 * px else c.maxWidth
    val grownH = if (c.hasBoundedHeight) c.maxHeight + 2 * px else c.maxHeight
    val p = m.measure(c.copy(minWidth = c.minWidth + 2 * px, maxWidth = grownW, minHeight = c.minHeight + 2 * px, maxHeight = grownH))
    layout(p.width - 2 * px, p.height - 2 * px) { p.place(-px, -px) }
}

/**
 * Reads the album / playlist / artist page behind [item] while the pointer rests on it (YOI-61 phase 2,
 * [com.gpo.yoin.desktop.app.HoverPrefetch]: a 150 ms dwell, cancelled on leaving, held while scrolling, bounded).
 */
@Composable
fun Modifier.prefetchOnHover(app: YoinApp, item: LibraryItem): Modifier {
    if (item.kind == com.gpo.yoin.desktop.data.ItemKind.SONG) return this
    val current by androidx.compose.runtime.rememberUpdatedState(item)
    androidx.compose.runtime.DisposableEffect(item.key) { onDispose { app.hoverPrefetch.exit(current) } }
    return this.pointerInput(item.key) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                when (e.type) {
                    androidx.compose.ui.input.pointer.PointerEventType.Enter -> app.hoverPrefetch.enter(current)
                    androidx.compose.ui.input.pointer.PointerEventType.Exit -> app.hoverPrefetch.exit(current)
                }
            }
        }
    }
}

private val CellShape = RoundedCornerShape(12.dp)

/** How far a cell's hover layer reaches past the cell, so its words never sit on the layer's rounded edge. */
val CellOutset = 6.dp

/**
 * A cell's cover that plays (YOI-95, owner 2026-12-15: no round play key over the cover — "就用那个变成三角形的设计"): for
 * an album or playlist on its Yoin backdrop, pointing at the cover morphs the shape behind it into the rounded Triangle
 * (the rail's hover, Android's press and playing-song shape, [BackdropArtwork] with an interaction source) and a click
 * on the cover plays it (on release); a click anywhere else on the cell (its words) opens it, as before. Return / Space
 * on the focused cover plays too, and VoiceOver reads it as "Play <title>". Songs (their row plays), artists (a plain
 * circle) and covers without a backdrop ([morphs] false: Library's grid, Recently Added's thumbnails) don't play from
 * the cover: the cell opens, Play is in the right-click menu.
 *
 * [cover] gets the interaction source to morph by (null when the cover doesn't play).
 */
@Composable
fun CoverWithPlay(
    app: YoinApp,
    item: LibraryItem,
    modifier: Modifier = Modifier,
    morphs: Boolean = true,
    cover: @Composable (MutableInteractionSource?) -> Unit,
) {
    val plays = morphs && (item.kind == ItemKind.ALBUM || item.kind == ItemKind.PLAYLIST)
    if (!plays) {
        Box(modifier.testTag(HomeTags.cover(item.key))) { cover(null) }
        return
    }
    val scope = rememberCoroutineScope()
    val source = remember { MutableInteractionSource() }
    val label = stringResource(Res.string.menu_play)
    Box(
        modifier.testTag(HomeTags.cover(item.key))
            // The shape is the feedback: no state layer over the cover.
            .desktopClickable(fire = ClickFire.Release, onClickLabel = label, interactionSource = source, indication = null) {
                scope.launch { app.playItem(item) }
            }
            .semantics { contentDescription = "$label ${item.title}" },
    ) { cover(source) }
}

/** Test tags of Home's (and every cell's) pieces. */
object HomeTags {
    fun cover(key: String) = "cell.cover.$key"
    fun failed(sectionId: String) = "home.failed.$sectionId"
    fun other(accountId: String, albumId: String) = "home.other.$accountId.$albumId"
}

@Composable
private fun tintedCard(coverUrl: String?): androidx.compose.ui.graphics.Color {
    val c = rememberBackdropColors(coverUrl)
    return lerpTo(MaterialTheme.colorScheme.surfaceContainerHigh, c.base, 0.32f)
}

@Composable
private fun Activities(app: YoinApp, acts: List<Activity>, width: Float, units: Int = 2) {
    val gap = 12.dp
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        val r1 = acts.take(2)
        // The newest card (year · songs · minutes) takes the wide slot, 3 : 2 (prototype .act-row.r1),
        // though the second never truncates its title.
        ActivitiesFirstRow(
            gap = gap,
            first = { r1.getOrNull(0)?.let { ActivityHero(app, it, Modifier) } },
            second = r1.getOrNull(1)?.let { a -> { ActivityWide(app, a, Modifier) } },
            modifier = Modifier.height(124.dp),
        )
        // Rows (Edit Home's size): 1 the first row, 2 the bento (with the strips when narrow), 3 the strips too.
        val r2 = if (units >= 2) acts.drop(2).take(3) else emptyList()
        if (r2.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap), modifier = Modifier.height(116.dp)) {
                r2.forEachIndexed { i, a ->
                    if (i == 1) ActivityWide(app, a, Modifier.weight(0.46f)) else ActivitySmall(app, a, Modifier.weight(0.27f))
                }
            }
        }
        val strips = acts.drop(5)
        if (strips.isNotEmpty() && (units >= 3 || (units == 2 && width < 700))) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) { strips.take(2).forEach { ActivityStrip(app, it, Modifier.weight(1f)) } }
        }
    }
}

/**
 * Two cards side by side, 3 : 2, but the second widens to its title's natural width (up to half the
 * row) so it is never cut off; without a second card the first takes the row.
 */
@Composable
private fun ActivitiesFirstRow(gap: Dp, first: @Composable () -> Unit, second: (@Composable () -> Unit)?, modifier: Modifier = Modifier) {
    Layout(contents = listOf(first, second ?: {}), modifier = modifier.fillMaxWidth()) { (a, b), c ->
        val h = c.maxHeight
        val g = gap.roundToPx()
        if (b.isEmpty()) {
            val p = a.map { it.measure(Constraints.fixed(c.maxWidth, h)) }
            return@Layout layout(c.maxWidth, h) { p.forEach { it.place(0, 0) } }
        }
        val avail = c.maxWidth - g
        val w2 = activitiesSecondWidth(avail, b.maxOf { it.maxIntrinsicWidth(h) })
        val pa = a.map { it.measure(Constraints.fixed(avail - w2, h)) }
        val pb = b.map { it.measure(Constraints.fixed(w2, h)) }
        layout(c.maxWidth, h) {
            pa.forEach { it.place(0, 0) }
            pb.forEach { it.place(avail - w2 + g, 0) }
        }
    }
}

/** The second card's width in a row [avail] wide (gap taken out): 2/5, or what its title needs, up to half. */
internal fun activitiesSecondWidth(avail: Int, natural: Int): Int = maxOf(avail * 2 / 5, minOf(natural, avail / 2))

@Composable
private fun kindLabel(k: ItemKind) = when (k) {
    ItemKind.ALBUM -> stringResource(Res.string.kind_album)
    ItemKind.PLAYLIST -> stringResource(Res.string.kind_playlist)
    ItemKind.ARTIST -> stringResource(Res.string.kind_artist)
    ItemKind.SONG -> ""
}

@Composable
private fun ActivityHero(app: YoinApp, a: Activity, modifier: Modifier) {
    val it = a.item
    val hover = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxSize().clip(YoinContainerShapes.Card).background(tintedCard(it.coverUrl)).itemGestures(app, it, hover).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverWithPlay(app, it) { m -> BackdropArtwork(it.coverUrl, it.kind, size = 92.dp, interactionSource = m) }
        Column(Modifier.padding(start = 14.dp)) {
            timeAgo(a.atMs)?.let { t -> Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(it.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            it.subtitle?.let { s -> Text(s, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                it.year?.let { y -> Text("$y", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)) }
                it.songCount?.let { n -> Text(stringResource(Res.string.n_songs, n), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelMedium) }
                it.durationSec?.takeIf { d -> d >= 60 }?.let { d -> Text(stringResource(Res.string.n_minutes, d / 60), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}

@Composable
private fun ActivityWide(app: YoinApp, a: Activity, modifier: Modifier) {
    val it = a.item
    val hover = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxSize().clip(YoinContainerShapes.Card).background(tintedCard(it.coverUrl)).itemGestures(app, it, hover).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverWithPlay(app, it) { m -> BackdropArtwork(it.coverUrl, it.kind, size = 84.dp, interactionSource = m) }
        Column(Modifier.padding(start = 14.dp)) {
            timeAgo(a.atMs)?.let { t -> Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(it.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (it.kind == ItemKind.ALBUM) it.subtitle.orEmpty() else kindLabel(it.kind),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            )
        }
    }
}

@Composable
private fun ActivitySmall(app: YoinApp, a: Activity, modifier: Modifier) {
    val it = a.item
    val hover = remember { MutableInteractionSource() }
    Column(modifier.fillMaxSize().clip(YoinContainerShapes.Card).background(tintedCard(it.coverUrl)).itemGestures(app, it, hover).padding(12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            CoverWithPlay(app, it) { m -> BackdropArtwork(it.coverUrl, it.kind, size = 48.dp, interactionSource = m) }
            Column(Modifier.padding(start = 8.dp)) {
                Text(kindLabel(it.kind), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelSmall)
                timeAgo(a.atMs)?.let { t -> Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(it.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ActivityStrip(app: YoinApp, a: Activity, modifier: Modifier) {
    val it = a.item
    Row(
        modifier.clip(RoundedCornerShape(50)).background(tintedCard(it.coverUrl)).itemGestures(app, it).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(it.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
        it.subtitle?.let { s -> Text(" $s", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
        Spacer(Modifier.weight(1f))
        timeAgo(a.atMs)?.let { t -> Text(t, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelSmall) }
    }
}

/** Jump Back In (Android HomeGridJbi): covers on backdrop shapes; marked ones get the wide card with score, day and note. */
@Composable
private fun JumpBackIn(app: YoinApp, cells: List<JumpCell>, width: Float, units: Int = 4) {
    val cols = ShellLayout.gridColumns(width, 112f, 12f).coerceIn(4, 8)
    val cell = (width - 12f * (cols - 1)) / cols
    val px = minOf(112f, cell * 0.92f)
    val na = stringResource(Res.string.jbi_na)
    // As many rows as Edit Home's size asks (1–4).
    val rows = remember(cells, cols, units) { packJumpRows(cells, cols).take(units.coerceAtLeast(1)) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (c, span) ->
                    val wd = (cell * span + 12f * (span - 1)).dp
                    val hover = remember { MutableInteractionSource() }
                    Row(Modifier.width(wd).itemGestures(app, c.item, hover)) {
                        Column(Modifier.width(cell.dp)) {
                            CoverWithPlay(app, c.item) { m ->
                                BackdropArtwork(c.item.coverUrl, c.item.kind, size = px.dp, mark = if (c.score != null) MemoryMark.SOLID else null, interactionSource = m)
                            }
                            Text(c.item.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                            Text(c.item.subtitle.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (span == 2) {
                            Column(Modifier.padding(start = 12.dp, top = 4.dp).weight(1f)) {
                                // The score is set in the regular weight; no score (N/A) is in the secondary
                                // text colour instead of the primary (YOI-101).
                                val ink = if (c.score == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        c.score?.let { ratingLabel(it) } ?: na,
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontWeight = FontWeight.Normal,
                                        ).withTabularFigures(),
                                        color = ink,
                                    )
                                    c.atMs?.let { Text(monthDay(it), style = MaterialTheme.typography.labelSmall, color = ink, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp)) }
                                }
                                Text(
                                    c.note ?: listOfNotNull(c.item.year?.toString(), c.item.playCount?.let { stringResource(Res.string.n_plays, it) }).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Jump Back In's rows over [cols] grid columns: a wide cell takes two, and becomes a plain cover when it
 * no longer fits its row (so no row is left with a hole at its end).
 */
fun packJumpRows(cells: List<JumpCell>, cols: Int): List<List<Pair<JumpCell, Int>>> {
    val rows = ArrayList<List<Pair<JumpCell, Int>>>()
    var row = ArrayList<Pair<JumpCell, Int>>()
    var used = 0
    for (c in cells) {
        var span = if (c.wide) 2 else 1
        if (used + span > cols) {
            if (span == 2 && used + 1 == cols) span = 1 else { rows += row; row = ArrayList(); used = 0 }
        }
        row += c to span
        used += span
        if (used == cols) { rows += row; row = ArrayList(); used = 0 }
    }
    if (row.isNotEmpty()) rows += row
    return rows
}

/** Recently Added (prototype ra-shelf): two rows of compact tiles, then the rest as shelf covers. */
@Composable
private fun RecentlyAdded(app: YoinApp, items: List<LibraryItem>, width: Float, units: Int = 2) {
    // Two columns can pair it as a half: the tiles take what fits beside a shelf of at least one cover.
    val cols = when {
        width >= 1100 -> 4
        width >= 800 -> 3
        width >= 560 -> 2
        else -> 1
    }
    // One or two rows of tiles (Edit Home's size).
    val tiles = items.take(cols * units.coerceIn(1, 2))
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.width((cols * 200).dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            tiles.chunked(cols).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { a ->
                        val hover = remember { MutableInteractionSource() }
                        Row(Modifier.width(190.dp).itemGestures(app, a, hover, shape = RoundedCornerShape(10.dp), outset = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            CoverWithPlay(app, a, morphs = false) { CoverImage(a.coverUrl, Modifier.size(52.dp), YoinArtworkShapes.Thumb, requestSize = 104.dp) }
                            Column(Modifier.padding(start = 10.dp)) {
                                Text(a.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(a.subtitle.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        Shelf(app, items.drop(tiles.size), Modifier.weight(1f))
    }
}

/**
 * A horizontal shelf of covers on their backdrops; [rows] (Edit Home's size, 1–2) stacks that many rows that scroll
 * together.
 */
@Composable
fun Shelf(app: YoinApp, items: List<LibraryItem>, modifier: Modifier = Modifier, size: Dp = 88.dp, rows: Int = 1) {
    ShelfRows(items, { it.key }, modifier, size, rows) { a ->
        val hover = remember { MutableInteractionSource() }
        Column(Modifier.width(size + 8.dp).itemGestures(app, a, hover)) {
            CoverWithPlay(app, a) { m -> BackdropArtwork(a.coverUrl, a.kind, size = size, interactionSource = m) }
            Text(a.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Text(
                when {
                    a.kind != ItemKind.PLAYLIST -> a.subtitle.orEmpty()
                    else -> a.songCount?.let { stringResource(Res.string.n_songs, it) } ?: a.subtitle.orEmpty()
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A shelf's lane: one LazyRow, or [rows] rows scrolling together (a horizontal grid as tall as its rows). */
@Composable
private fun <T> ShelfRows(items: List<T>, key: (T) -> Any, modifier: Modifier, size: Dp, rows: Int, cell: @Composable (T) -> Unit) {
    val padding = PaddingValues(start = CellOutset, end = 12.dp + CellOutset, top = CellOutset, bottom = CellOutset)
    if (rows <= 1 || items.size <= 1) {
        LazyRow(modifier.bleed(CellOutset), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = padding) {
            items(items, key = key) { cell(it) }
        }
        return
    }
    // A cell: the cover's backdrop (size + 8), then two lines of bodySmall.
    val lineH = with(androidx.compose.ui.platform.LocalDensity.current) { MaterialTheme.typography.bodySmall.lineHeight.toDp() }
    val cellH = size + 8.dp + 6.dp + lineH * 2
    val gap = 12.dp
    androidx.compose.foundation.lazy.grid.LazyHorizontalGrid(
        androidx.compose.foundation.lazy.grid.GridCells.Fixed(rows),
        modifier.bleed(CellOutset).height(cellH * rows + gap * (rows - 1) + CellOutset * 2),
        contentPadding = padding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        items(items.size, key = { key(items[it]) }) { cell(items[it]) }
    }
}

/**
 * On Your Other Accounts (Android's row): albums another account here played lately, each with its account's name.
 * They are that account's: a click asks before switching to it (Android's one notice: what's playing stops), then
 * plays the album there.
 */
@Composable
private fun OtherAccountsShelf(app: YoinApp, picks: List<OtherAccountPick>, size: Dp = 88.dp, rows: Int = 1) {
    ShelfRows(picks, { it.account.id + "/" + it.item.key }, Modifier, size, rows) { p ->
        val a = p.item
        Column(
            Modifier.width(size + 8.dp).testTag(HomeTags.other(p.account.id, a.id))
                .desktopClickable(onClickLabel = a.title) { app.launch { askToPlayOnOtherAccount(app, p) } },
        ) {
            BackdropArtwork(a.coverUrl, a.kind, size = size)
            Text(a.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Text(p.account.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Android's notice before playing another account's album: switch to it (what's playing stops), then play. */
internal suspend fun askToPlayOnOtherAccount(app: YoinApp, p: OtherAccountPick) {
    app.dialog = com.gpo.yoin.desktop.app.ConfirmSpec(
        title = getString(Res.string.home_other_switch_title, p.account.label),
        body = getString(Res.string.home_other_switch_body, p.item.title),
        confirm = getString(Res.string.home_other_switch_confirm),
        cancel = getString(Res.string.dialog_cancel),
        icon = YoinSymbols.Album,
        objectTitle = p.item.title,
        objectSubtitle = p.item.subtitle,
        objectCover = p.item.coverUrl,
        onConfirm = {
            app.switchAccount(p.account.id)
            app.launch { app.playItem(p.item) }
        },
    )
}

/**
 * All Memories' slot (Mac 0.8 WP16): the Memories deck — Android's album Memories, fanned like poker cards (owner
 * 2026-12-03 23:57: while the pointer is idle the top card goes to the back every few seconds; hovering holds the deck)
 * — whose top card opens Memories on it, and Android's All Memories card: the count of memories written (or scores) over
 * the wall, which opens All Memories.
 */
internal data class MemoriesStoreKey(
    val activeAccountId: String?,
    val accounts: List<com.gpo.yoin.desktop.data.Account>,
    val notes: Map<String, List<com.gpo.yoin.desktop.data.Note>>,
    val albumNotes: Map<String, List<com.gpo.yoin.desktop.data.Note>>,
    val localRatings: List<com.gpo.yoin.desktop.data.LocalRating>,
    val albumRatings: List<com.gpo.yoin.desktop.data.AlbumRatingRecord>,
    val albumMemoryTitles: List<com.gpo.yoin.desktop.data.AlbumTitleRecord>,
    val memoryCopies: List<com.gpo.yoin.desktop.data.MemoryCopyRecord>,
)

internal fun StoreData.memoriesKey() = MemoriesStoreKey(
    activeAccountId, accounts, notes, albumNotes, localRatings, albumRatings, albumMemoryTitles, memoryCopies,
)

@Composable
private fun MemoriesSection(app: YoinApp, width: Float) {
    val storeKey by remember(app) { app.store.data.map { it.memoriesKey() }.distinctUntilChanged() }
        .collectAsState(app.store.data.value.memoriesKey())
    val store = app.store.data.value
    val language = remember { appProseLanguage() }
    val pool = app.memories.pool
    val cards = remember(pool, storeKey) { pool.orEmpty().take(5).mapNotNull { app.memories.resolve(store, it.ref.key, language) } }
    @Suppress("UNCHECKED_CAST")
    val keptEntries = remember(storeKey) {
        app.keptMemoryLedger?.takeIf { it.first == storeKey }?.second as? List<com.gpo.yoin.shared.memory.MemoryLedgerEntry>
    }
    val entries by produceState<List<com.gpo.yoin.shared.memory.MemoryLedgerEntry>?>(keptEntries, storeKey) {
        if (keptEntries != null) {
            value = keptEntries
            return@produceState
        }
        val fresh = withContext(Dispatchers.IO) { com.gpo.yoin.desktop.data.memories.MacMemoryLedger.entries(app.store.data.value, app.echoAlbums()) }
        app.keptMemoryLedger = storeKey to fresh
        value = fresh
    }
    val wide = width >= 720f
    val wall = @Composable { m: Modifier -> entries?.let { AllMemoriesCard(app, it, m) } }
    if (wide) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Box(Modifier.weight(1f)) { MemoriesDeck(app, cards) }
            wall(Modifier.width(minOf(360f, width * 0.42f).dp))
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            MemoriesDeck(app, cards)
            wall(Modifier.fillMaxWidth())
        }
    }
}

/** Android's All Memories card on Home: "12 memories written" (or "N scores") and the wall; the whole card opens All Memories. */
@Composable
private fun AllMemoriesCard(app: YoinApp, entries: List<com.gpo.yoin.shared.memory.MemoryLedgerEntry>, modifier: Modifier) {
    val today = com.gpo.yoin.desktop.data.memories.MemoryDates.localDate(app.clock(), app.zone)
    val grid = remember(entries, today) { com.gpo.yoin.desktop.data.memories.buildMemoryGrid(entries, today, app.zone, java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek) }
    val stats = remember(entries) { com.gpo.yoin.desktop.data.memories.memoryLedgerStats(entries) }
    val writings = stats.writings
    val label = stringResource(Res.string.memory_ledger_open)
    Column(
        modifier.testTag(HomeMemoriesTags.ALL).hoverCard(RoundedCornerShape(28.dp), MaterialTheme.colorScheme.surfaceContainerLow) { app.nav.go(Route.MemoryLedger) }
            .semantics { contentDescription = label }.padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            val n = if (writings > 0) writings else entries.size
            Text("%,d".format(n), style = MaterialTheme.typography.headlineMedium.withTabularFigures().copy(fontFamily = googleSansFlexRounded(), fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(8.dp))
            Text(
                if (writings > 0) pluralStringResource(Res.plurals.memory_ledger_writings_label, n) else pluralStringResource(Res.plurals.memory_ledger_scores_label, n),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        if (entries.isEmpty()) {
            Text(stringResource(Res.string.mem_empty_title), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            MemoryWall(app, grid, picked = null, maxWidth = 320.dp, onPick = null)
        }
    }
}

object HomeMemoriesTags {
    const val DECK = "home.memories.deck"
    const val ALL = "home.memories.all"
    fun card(i: Int) = "home.memories.card.$i"
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
private fun MemoriesDeck(app: YoinApp, cards: List<MacMemory>) {
    if (cards.isEmpty()) {
        Text(
            stringResource(if (app.memories.pool == null) Res.string.home_memories_empty else Res.string.mem_empty_title),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    var top by remember(cards.size) { mutableIntStateOf(0) }
    var lastMove by remember { mutableLongStateOf(0L) }
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    LaunchedEffect(cards.size, hovered) {
        while (true) {
            delay(3_600)
            if (!hovered && System.currentTimeMillis() - lastMove > 2_500) top = (top + 1) % cards.size
        }
    }
    val cardW = 168.dp
    val cardH = 224.dp
    val shown = minOf(cards.size, 5)
    val current = cards[top % cards.size]
    Row(
        Modifier.fillMaxWidth().heightIn(min = cardH + 32.dp).testTag(HomeMemoriesTags.DECK).onPointerEvent(PointerEventType.Move) { lastMove = System.currentTimeMillis() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(cardW + 96.dp).height(cardH + 32.dp).hoverable(source), contentAlignment = Alignment.Center) {
            for (depth in shown - 1 downTo 0) {
                val i = (top + depth) % cards.size
                val c = cards[i]
                val rot by animateFloatAsState(listOf(0f, -6f, 6f, -11f, 11f)[depth], YoinMotion.spatialSpring())
                val dx by animateFloatAsState(listOf(0f, -26f, 26f, -46f, 46f)[depth], YoinMotion.spatialSpring())
                val dy by animateFloatAsState(depth * 5f, YoinMotion.spatialSpring())
                val sc by animateFloatAsState(1f - depth * 0.04f, YoinMotion.spatialSpring())
                val cover = app.memories.coverUrl(c, 400)
                key(c.key) {
                    Box(
                        Modifier.zIndex((shown - depth).toFloat()).size(cardW, cardH).testTag(HomeMemoriesTags.card(depth))
                            .graphicsLayer {
                                rotationZ = rot; translationX = dx * density; translationY = dy * density
                                scaleX = sc; scaleY = sc; transformOrigin = TransformOrigin(0.5f, 1f)
                            }
                            .shadow((8 - depth).coerceAtLeast(1).dp, RoundedCornerShape(16.dp))
                            .clip(RoundedCornerShape(16.dp))
                            .background(tintedCard(cover))
                            // YOI-61: on the press, no double-click (its empty handler only held every click 300 ms).
                            .desktopClickable {
                                if (depth == 0) app.nav.go(Route.Memories(c.key)) else top = i
                            },
                    ) {
                        MemoryFace(c, cover)
                    }
                }
            }
        }
        Column(Modifier.padding(start = 32.dp).weight(1f)) {
            val serif = current.title.kind == com.gpo.yoin.desktop.data.memories.MemoryTitleKind.USER || current.title.kind == com.gpo.yoin.desktop.data.memories.MemoryTitleKind.AI
            Text(
                current.title.text, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontFamily = if (serif) androidx.compose.ui.text.font.FontFamily.Serif else googleSansFlexRounded()),
            )
            Text(listOfNotNull(current.albumName.takeIf { serif }, current.artist).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val words = current.excerpts.firstOrNull { it.text != null }?.text
            (words?.let { stringResource(Res.string.mem_card_excerpt_quote, it) } ?: current.paragraph)?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 10.dp), maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            current.lastHeardAt?.let {
                Text(stringResource(Res.string.mem_topbar_last_heard, memoryDay(it, app)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
}
@Composable
private fun key(k: Any, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }

@Composable
private fun MemoryFace(c: MacMemory, cover: String?) {
    Column(Modifier.fillMaxSize().padding(10.dp)) {
        Box {
            CoverImage(cover, Modifier.fillMaxWidth().height(148.dp), RoundedCornerShape(10.dp), requestSize = 300.dp, fallbackIcon = YoinSymbols.Album)
            if (c.score != null) ScoreCookie(c.score, Modifier.align(Alignment.BottomEnd).padding(6.dp), size = 36.dp, average = c.scoreKind == com.gpo.yoin.desktop.data.AlbumScoreKind.AVERAGE)
        }
        Text(c.title.text, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(c.artist ?: c.albumName, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
