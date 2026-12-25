package com.gpo.yoin.ui.home

import androidx.compose.foundation.layout.IntrinsicSize
import com.gpo.yoin.ui.component.FadeOver
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.highlight.LyricHighlightProcessor
import com.gpo.yoin.data.highlight.LyricHighlightSelector
import com.gpo.yoin.data.highlight.LyricHighlightSignals
import com.gpo.yoin.data.highlight.NanoStatus
import com.gpo.yoin.data.local.LyricHighlight
import com.gpo.yoin.data.local.LyricHighlightDao
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.ignoreParentHorizontalPadding
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.shared.home.homeGridContentDp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.home.edit.LocalHomeEditCardScope
import com.gpo.yoin.ui.home.edit.homeEditCard
import com.gpo.yoin.ui.home.edit.homeEditCardFace
import com.gpo.yoin.ui.home.edit.homeEditInteractive
import com.gpo.yoin.ui.home.edit.homeEditShelfClip
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionSpeed
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Home's 「歌词一句」 (owner 2026-11-08): lyric lines Gemini Nano picked on this phone
 * (data/highlight/), plus lines the user shared or saved themselves, each on its song's
 * cover wash, one to four cards that swipe sideways. A tap plays the song from that line.
 * Shown only where Nano is available, and only once there is at least one highlight.
 */

/** The highlight on Home: the picked lines, its song, and why it was chosen. */
@Immutable
data class HomeLyricHighlight(
    val songId: MediaId,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: MediaId?,
    /** A [CoverRef] storage key. */
    val coverKey: String?,
    val durationMs: Long,
    /** The original lines, joined by "\n". */
    val text: String,
    val startMs: Long?,
    val kind: LyricHighlightSelector.Bucket?,
) {
    fun asTrack(): Track = Track(
        id = songId,
        title = title,
        artist = artist,
        artistId = null,
        album = album.ifBlank { null },
        albumId = albumId,
        coverArt = CoverRef.fromStorageKey(coverKey),
        durationSec = (durationMs / 1000L).toInt().takeIf { it > 0 },
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )
}

/** What the section's first-use intro says: Nano's beta can be turned on here, or this phone can't run it. */
sealed interface LyricHighlightIntro {
    /** A phone Gemini Nano supports; [ready] when the model is already on it (otherwise it downloads on Wi-Fi). */
    data class Supported(val ready: Boolean) : LyricHighlightIntro

    /** No Nano here: the section shows the lines the user keeps. */
    data object Unsupported : LyricHighlightIntro
}

/** Home's current highlights, a few songs at a time, and playing one from its line. */
class LyricHighlightViewModel internal constructor(
    private val dao: LyricHighlightDao,
    private val processor: LyricHighlightProcessor,
    private val profiles: ProfileManager,
    private val playback: PlaybackManager,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    /**
     * The section is on every phone (owner 2026-11-08): Nano's picks where it runs, and everywhere the lines the
     * user shared or saved from the lyrics page.
     */
    val available: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()

    /** The first-use intro to show in the section, or null once it's been answered (or before Nano was checked). */
    val intro: StateFlow<LyricHighlightIntro?> = combine(processor.status, processor.introSeen) { status, seen ->
        when {
            seen || status == null -> null
            status == NanoStatus.UNAVAILABLE -> LyricHighlightIntro.Unsupported
            else -> LyricHighlightIntro.Supported(ready = status == NanoStatus.AVAILABLE)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun optIn() = processor.optIn()

    fun dismissIntro() = processor.dismissIntro()

    /** The Gemini Nano test copy's step log, newest first; always empty in a normal build. */
    val testLog: StateFlow<List<String>> = processor.events

    private val _cards = MutableStateFlow<List<HomeLyricHighlight>>(emptyList())

    /** Up to [MAX_CARDS] different songs' lines; Home shows as many as the section's setting asks for. */
    val cards: StateFlow<List<HomeLyricHighlight>> = _cards.asStateFlow()

    private val _songs = MutableStateFlow(0)

    /** How many songs of the account in use have a line: Another line needs more than Home shows. */
    val songs: StateFlow<Int> = _songs.asStateFlow()

    init {
        // A new set for each visit to Home (this ViewModel's life) or a new account; a highlight arriving
        // only fills an empty place, so no line is swapped out from under the reader.
        viewModelScope.launch {
            profiles.activeProfileId.collect { draw(keep = emptyList()) }
        }
        viewModelScope.launch {
            processor.revision.collect {
                if (_cards.value.size < MAX_CARDS) draw(keep = _cards.value) else countSongs()
            }
        }
    }

    private var drawnAt = 0L

    /** Home came back into view: a fresh set when the last one has been up a while. */
    fun onHomeShown() {
        if (clock() - drawnAt >= ROTATE_AFTER_MS) viewModelScope.launch { draw(keep = emptyList()) }
    }

    private suspend fun draw(keep: List<HomeLyricHighlight>) {
        val picked = withContext(ioDispatcher) { pick(keep) } ?: return
        if (keep.isEmpty()) drawnAt = clock()
        _cards.value = picked
    }

    private suspend fun countSongs() {
        val profileId = profiles.activeProfileId.value ?: return
        val provider = profiles.activeSource.value?.id ?: return
        _songs.value = withContext(ioDispatcher) { dao.usableCount(profileId, provider) }
    }

    /**
     * Another song's line in [card]'s place; the other cards stay. [shown] is how many of [cards] Home shows: one
     * past them may come forward, and [card] then waits in its place. Nothing when every song's line is on show.
     */
    fun another(card: HomeLyricHighlight, shown: Int) {
        viewModelScope.launch {
            val next = withContext(ioDispatcher) { pick(keep = _cards.value.take(shown), count = shown + 1) }?.getOrNull(shown)
            val now = _cards.value
            val at = now.indexOfFirst { it.songId == card.songId }
            if (next == null || at < 0 || now.take(shown).any { it.songId == next.songId }) return@launch
            _cards.value = now.map { if (it.songId == next.songId) card else it }.toMutableList().also { it[at] = next }
        }
    }

    /** [keep] plus new songs up to [count]; null when nothing changed. */
    private suspend fun pick(keep: List<HomeLyricHighlight>, count: Int = MAX_CARDS): List<HomeLyricHighlight>? {
        val profileId = profiles.activeProfileId.value ?: return emptyList()
        val source = profiles.activeSource.value ?: withTimeoutOrNull(SOURCE_WAIT_MS) {
            profiles.activeSource.first { it != null }
        } ?: return emptyList()
        val provider = source.id
        val kept = keep.filter { it.songId.provider == provider }
        val rows = dao.usable(profileId, provider)
        _songs.value = rows.size
        val now = clock()
        val history = LyricHighlightSignals.load(dao, profileId, provider, now)
        val userPicks = rows.filter { it.model == LyricHighlightProcessor.USER_PICK }.mapTo(HashSet()) { it.songId }
        val bucketOf = { songId: String ->
            if (songId in userPicks) LyricHighlightSelector.Bucket.USER else history.bucketOf(songId, now)
        }
        val playing = playback.playbackState.value.currentTrack?.id?.rawId
        val taken = kept.mapTo(HashSet()) { it.songId.rawId }
        val added = mutableListOf<HomeLyricHighlight>()
        while (kept.size + added.size < count) {
            val pool = rows.filter { it.songId !in taken }
            if (pool.isEmpty()) break
            // Not the song playing now while there are others.
            val chosen = LyricHighlightSelector.nextToShow(
                shown = pool.map { LyricHighlightSelector.Shown(it.songId, it.lastShownAt) },
                bucketOf = bucketOf,
                now = now,
                exclude = playing.takeIf { pool.size > 1 },
            ) ?: break
            val row = pool.first { it.songId == chosen.songId }
            dao.markShown(profileId, provider, row.songId, now)
            taken += row.songId
            added += row.toCard(bucketOf(row.songId))
        }
        if (keep.isNotEmpty() && added.isEmpty() && kept.size == keep.size) return null
        return kept + added
    }

    /**
     * Plays the song from the beginning when a lyric card is tapped (Settings IA v4 / #yoin:485b61d3).
     */
    fun play(card: HomeLyricHighlight) {
        viewModelScope.launch {
            val source = profiles.activeSource.value ?: withTimeoutOrNull(SOURCE_WAIT_MS) {
                profiles.activeSource.first { it != null }
            } ?: return@launch
            if (source.id != card.songId.provider) return@launch
            playback.playSingle(track = card.asTrack(), source = source)
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LyricHighlightViewModel(
            dao = container.database.lyricHighlightDao(),
            processor = container.lyricHighlightProcessor,
            profiles = container.profileManager,
            playback = container.playbackManager,
        ) as T
    }

    private companion object {
        const val SOURCE_WAIT_MS = 4_000L

        /** The most lines the section can show (its largest setting). */
        const val MAX_CARDS = 4

        /** Coming back to Home after this long shows another line. */
        const val ROTATE_AFTER_MS = 20L * 60L * 1000L
    }
}

private fun LyricHighlight.toCard(kind: LyricHighlightSelector.Bucket?): HomeLyricHighlight = HomeLyricHighlight(
    songId = MediaId(provider, songId),
    title = title,
    artist = artist,
    album = album,
    albumId = albumId.takeIf { it.isNotBlank() }?.let { MediaId(provider, it) },
    coverKey = coverArtId,
    durationMs = durationMs,
    text = text.orEmpty(),
    startMs = startMs,
    kind = kind,
)

private val LyricCardPadding = 16.dp
private val LyricCardArtSize = 40.dp
private val LyricCardWidth = 290.dp
private val LyricCardHeight = 216.dp
private val LyricCardGap = 8.dp

/** How much of the next card shows past a card's edge when there are several. */
private val LyricCardPeek = 40.dp

/**
 * The section's setting as a number of cards (owner 2026-11-08: two to four, four by default; each card's lines
 * stay as they are). XL is never written; a stored one reads as four.
 */
internal val HomeRowPreset.lyricCards: Int
    get() = when (this) {
        HomeRowPreset.S -> 2
        HomeRowPreset.M -> 3
        HomeRowPreset.L, HomeRowPreset.XL -> 4
    }

/**
 * The section (owner 2026-11-08, design C): its title and a shelf of [count] cards that swipe sideways, page
 * dots under them. Each card wears its song's cover wash: the song beside its cover, the passage, and how the
 * song has been heard in the bottom corner. One card fills the width and has no dots.
 */
@Composable
internal fun LyricHighlightSection(
    cards: List<HomeLyricHighlight>,
    count: Int,
    // The feed's frame, for a shelf that bleeds to the screen's edges; null (the Tips demo) keeps it in the column.
    frame: HomeFeedFrame?,
    buildCoverArtUrl: (String) -> String,
    extractBackdropColors: Boolean,
    onPlay: (HomeLyricHighlight) -> Unit,
    modifier: Modifier = Modifier,
    shelfScrollEnabled: Boolean = true,
    // The Tips demo drives the shelf itself; Home leaves it null.
    pagerState: PagerState? = null,
    testLog: List<String> = emptyList(),
) {
    val editCardScope = LocalHomeEditCardScope.current
    val shown = cards.take(count.coerceIn(1, 4))
    // Two columns (HomeGridUnits.kt): the unit card on a paging shelf under the shared title row.
    val grid = LocalHomeGridHeight.current
    if (grid != null && frame != null) {
        LyricUnitSection(
            cards = shown,
            units = grid.units.coerceIn(HomeSection.LyricHighlight.unitRange),
            frame = frame,
            buildCoverArtUrl = buildCoverArtUrl,
            extractBackdropColors = extractBackdropColors,
            onPlay = onPlay,
            scrollEnabled = shelfScrollEnabled,
            modifier = modifier,
        )
        return
    }
    val single = shown.size <= 1
    // Half a two-column row (large-screen Home): the shelf stays in its column, one whole card a page.
    val half = LocalHomeColumn.current.half
    @Suppress("NAME_SHADOWING")
    val frame = if (half) null else frame
    // The column's width is the content width either way (the shelf itself may bleed past it).
    val columnWidth = remember { mutableIntStateOf(0) }
    Column(
        modifier = modifier.onSizeChanged { columnWidth.intValue = it.width },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // No title on Home (owner 2026-11-09): the cards say what they are. The name stays for Edit Home and Labs.
        val sidePadding = remember(frame) { frame?.let(::FeedFrameSidePadding) ?: PaddingValues() }
        val latestCount by rememberUpdatedState(shown.size)
        val state = pagerState ?: rememberPagerState(pageCount = { latestCount })
        // A pager that keeps every card composed (four at most): a lazy shelf reused a card that scrolled off
        // for the one scrolling in, and the old card's words stayed drawn over the new one (Pixel 11, 11-08).
        HorizontalPager(
            state = state,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (frame == null) {
                        Modifier
                    } else {
                        Modifier
                            .ignoreParentHorizontalPadding(start = { frame.start }, end = { frame.end })
                            .homeEditShelfClip(
                                editCardScope,
                                escapeStart = { frame.start },
                                escapeEnd = { frame.end },
                            )
                    },
                ),
            contentPadding = sidePadding,
            pageSize = remember(single, half) { LyricPageSize({ columnWidth.intValue }, single || half) },
            beyondViewportPageCount = 3,
            pageSpacing = LyricCardGap,
            verticalAlignment = Alignment.Top,
            userScrollEnabled = shelfScrollEnabled && !single,
        ) { index ->
            // No key: a card that takes another line stays in its place and fades to it.
            LyricCardPlace(
                card = shown.getOrNull(index) ?: return@HorizontalPager,
                modifier = { Modifier.fillMaxWidth().height(LyricCardHeight).homeEditCard(index, it.cardMenu()) },
            ) { card ->
                LyricHighlightCard(
                    card = card,
                    coverArtUrl = remember(card.coverKey, buildCoverArtUrl) { card.coverUrl(buildCoverArtUrl) },
                    extractBackdropColors = extractBackdropColors,
                    onPlay = { onPlay(card) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (!single) {
            val current by remember(state) {
                derivedStateOf {
                    // The last card counts once the shelf has run out of room to scroll.
                    if (!state.canScrollForward && state.pageCount > 0) state.pageCount - 1 else state.currentPage
                }
            }
            LyricPageDots(
                count = shown.size,
                current = current,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        if (testLog.isNotEmpty()) NanoTestLog(lines = testLog, withTitle = false, modifier = Modifier.fillMaxWidth())
    }
}

/** A lyric card's place on its shelf: the next one ("Another line") fades in over it, the card opaque throughout. */
@Composable
private fun LyricCardPlace(
    card: HomeLyricHighlight,
    modifier: (HomeLyricHighlight) -> Modifier,
    content: @Composable (HomeLyricHighlight) -> Unit,
) {
    // Fast: the old words still show through the new ones on the way.
    FadeOver(
        target = card,
        modifier = modifier(card),
        speed = YoinMotionSpeed.Fast,
        content = content,
    )
}

/** The card's cover, through [buildCoverArtUrl] for a server's own id. */
internal fun HomeLyricHighlight.coverUrl(buildCoverArtUrl: (String) -> String): String? =
    when (val ref = CoverRef.fromStorageKey(coverKey)) {
        null -> null
        is CoverRef.Url -> ref.url
        is CoverRef.SourceRelative -> buildCoverArtUrl(ref.coverArtId)
    }

/** A card's width: the whole content column for one card, else [LyricCardWidth] leaving the next one peeking. */
private class LyricPageSize(private val contentPx: () -> Int, private val single: Boolean) : PageSize {
    override fun Density.calculateMainAxisPageSize(availableSpace: Int, pageSpacing: Int): Int {
        val content = contentPx().takeIf { it > 0 } ?: availableSpace
        val px = if (single) content else minOf(LyricCardWidth.roundToPx(), content - LyricCardPeek.roundToPx())
        return px.coerceAtLeast(1)
    }
}

/** The page dots: the current card a short pill, the others dots, moving on a spring. */
@Composable
internal fun LyricPageDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { index ->
            val active = index == current
            val width by animateDpAsState(
                targetValue = if (active) 18.dp else 6.dp,
                animationSpec = YoinMotion.spatialSpring(),
                label = "lyricDot",
            )
            val color by animateColorAsState(
                targetValue = if (active) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                animationSpec = YoinMotion.effectsSpring(),
                label = "lyricDotColor",
            )
            Box(
                Modifier
                    .size(width = width, height = 6.dp)
                    .background(color, CircleShape),
            )
        }
    }
}

/**
 * The section's first-use intro (owner 2026-11-08): a beta found, what Gemini Nano is, whether this phone can
 * run it, and the way in. Without Nano it says the lines the user shares or saves will show here instead.
 */
@Composable
internal fun LyricHighlightIntroCard(
    intro: LyricHighlightIntro,
    onOptIn: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Two columns: the shared title row, then the card sized to the row's units without clipping.
    val grid = LocalHomeGridHeight.current
    if (grid != null) {
        LyricIntroUnits(intro, grid.units.coerceIn(HomeSection.LyricHighlight.unitRange), onOptIn, onDismiss, modifier)
        return
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = YoinContainerShapes.Card,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_lyric_intro_badge),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.home_lyric_intro_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val body = when (intro) {
                    is LyricHighlightIntro.Supported -> listOf(
                        stringResource(R.string.home_lyric_intro_nano),
                        stringResource(
                            if (intro.ready) R.string.home_lyric_intro_ready else R.string.home_lyric_intro_download,
                        ),
                        stringResource(R.string.home_lyric_intro_picks),
                    )
                    LyricHighlightIntro.Unsupported -> listOf(
                        stringResource(R.string.home_lyric_intro_unsupported),
                        stringResource(R.string.home_lyric_intro_picks),
                    )
                }
                body.forEach { paragraph ->
                    Text(
                        text = paragraph,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    when (intro) {
                        is LyricHighlightIntro.Supported -> {
                            TextButton(onClick = onDismiss, enabled = homeEditInteractive(), modifier = Modifier.handPointer(enabled = homeEditInteractive())) {
                                Text(stringResource(R.string.home_lyric_intro_not_now))
                            }
                            YoinButton(onClick = onOptIn, enabled = homeEditInteractive(), modifier = Modifier.handPointer(enabled = homeEditInteractive())) {
                                Text(stringResource(R.string.home_lyric_intro_turn_on))
                            }
                        }
                        LyricHighlightIntro.Unsupported -> YoinButton(onClick = onDismiss, enabled = homeEditInteractive(), modifier = Modifier.handPointer(enabled = homeEditInteractive())) {
                            Text(stringResource(R.string.home_lyric_intro_got_it))
                        }
                    }
                }
            }
        }
    }
}

/**
 * The Gemini Nano test copy's log (BuildConfig.NANO_TEST): what Nano is doing, newest first, so a run on a real
 * phone can be read without adb. Never shown in a normal build (its log stays empty).
 */
@Composable
internal fun NanoTestLog(lines: List<String>, withTitle: Boolean, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (withTitle) HomeSectionTitle(text = stringResource(HomeSection.LyricHighlight.titleRes))
        Surface(
            shape = YoinContainerShapes.Card,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(LyricCardPadding),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Nano test", // i18n-allow: BuildConfig.NANO_TEST diagnostic header
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                lines.forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricHighlightCard(
    card: HomeLyricHighlight,
    coverArtUrl: String?,
    extractBackdropColors: Boolean,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val colors = rememberActivityCardColors(coverArtUrl, extractBackdropColors)
    Surface(
        // No seam print on these cards: in a swiping shelf it kept a recycled neighbour's text over the
        // peeking card (Pixel 11, 11-08).
        modifier = modifier.elasticPress(interactionSource),
        shape = YoinContainerShapes.Card,
        color = colors.container,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .homeEditCardFace()
                .noRippleClickable(
                    interactionSource = interactionSource,
                    enabled = homeEditInteractive(),
                    onClickLabel = stringResource(R.string.home_lyric_play_from_line),
                    onClick = onPlay,
                )
                .padding(LyricCardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The song beside its cover, title over artist (owner 2026-11-08).
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WidgetBackdropArtwork(
                    model = coverArtUrl,
                    kind = WidgetShapeKind.Song,
                    songId = card.songId.toString(),
                    contentDescription = card.title,
                    extractBackdropColors = extractBackdropColors,
                    interactionSource = interactionSource,
                    modifier = Modifier.size(LyricCardArtSize),
                )
                Column(modifier = Modifier.weight(1f)) {
                    // The song scrolls rather than ending in "…" (YOI-71); still in Home edit.
                    MarqueeText(
                        text = card.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.content,
                        running = homeEditInteractive() && LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
                    )
                    if (card.artist.isNotBlank()) {
                        Text(
                            text = card.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.contentMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Text(
                text = card.text,
                // The song's own words, so the app's sans, not the serif (owner 2026-11-08); two to four lines.
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 17.sp,
                    lineHeight = 24.sp,
                ),
                color = colors.content,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                // No seamFade on the card's text: inside a swiping shelf the card's print lifted a
                // recycled neighbour's text and left it ghosting over the peeking card (Pixel 11, 11-08).
                modifier = Modifier.weight(1f),
            )
            // How the song has been heard, bottom left; nothing for a song not heard yet.
            card.kind?.labelRes?.let { label ->
                Text(
                    text = stringResource(label),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink,
                    maxLines = 1,
                )
            }
        }
    }
}

private val LyricHighlightSelector.Bucket.labelRes: Int?
    get() = when (this) {
        LyricHighlightSelector.Bucket.HEAVY -> R.string.home_lyric_kind_heavy
        LyricHighlightSelector.Bucket.REDISCOVER -> R.string.home_lyric_kind_rediscover
        LyricHighlightSelector.Bucket.FRESH -> null
        LyricHighlightSelector.Bucket.USER -> R.string.home_lyric_kind_user
    }

// ── Two columns (HomeGridUnits.kt) ─────────────────────────────────────────

/**
 * The wide card's numbers (YOI-53 item 3, owner picked option A): the cover fills the card's end side and fades
 * into the card's tint, the lyric large over it, the song at the foot.
 */
internal object LyricBackdropTokens {
    /** The words take this share of the card's inner width, at most [TextMaxWidth]; the rest leaves the cover clear. */
    const val TextFraction = 0.78f
    val TextMaxWidth = 420.dp

    /** The lyric's line height, in ems so it scales with the size the words fit at. */
    const val LineHeightEm = 1.3f

    /** The tint's opacity over the cover as far as the words can reach: they read on the tint, not the cover. */
    const val TextScrim = 0.90f

    /** The tint's opacity at the card's end edge, where the cover shows most. */
    const val EndScrim = 0.30f

    /** The longest CJK phrase kept on one line: about what a 260dp line holds at 28sp. */
    const val PhraseMaxRun = 8
}

/**
 * How the wide card lays out at [units]: its padding, the range the lyric's size steps through to fit (largest
 * first), its most lines, and whether the song's title and artist share one line (1 unit) or stack (2).
 */
@Immutable
internal data class LyricBackdropSpec(
    val paddingDp: Float,
    val maxSp: Float,
    val minSp: Float,
    val maxLines: Int,
    val songOnOneLine: Boolean,
)

/** The wide card at [units]: 28sp words over up to six lines at 2 units, 20sp over three at 1. Pure. */
internal fun lyricBackdropSpec(units: Int): LyricBackdropSpec = if (units <= 1) {
    LyricBackdropSpec(paddingDp = 16f, maxSp = 20f, minSp = 15f, maxLines = 3, songOnOneLine = true)
} else {
    LyricBackdropSpec(paddingDp = 24f, maxSp = 28f, minSp = 18f, maxLines = 6, songOnOneLine = false)
}

/** Where the words can reach from the card's start, px: the padding plus their width. Pure. */
internal fun lyricBackdropTextEnd(widthPx: Float, paddingPx: Float, textMaxPx: Float): Float =
    paddingPx + minOf(LyricBackdropTokens.TextFraction * (widthPx - 2 * paddingPx), textMaxPx).coerceAtLeast(0f)

/**
 * The tint laid over the cover, start to end, as (fraction of the card's width, opacity) stops: solid up to the
 * cover's start edge (no seam), no thinner than [LyricBackdropTokens.TextScrim] as far as the words reach, then
 * thinning to [LyricBackdropTokens.EndScrim] at the end edge. Pure.
 */
internal fun lyricBackdropScrim(widthPx: Float, coverStartPx: Float, textEndPx: Float): List<Pair<Float, Float>> {
    if (widthPx <= 0f) return listOf(0f to 1f, 1f to 1f)
    val text = (textEndPx / widthPx).coerceIn(0f, 1f)
    val cover = (coverStartPx / widthPx).coerceIn(0f, 1f)
    // A cover that starts past the words: solid to its edge, then thinning.
    if (cover >= text) return listOf(0f to 1f, cover to 1f, 1f to LyricBackdropTokens.EndScrim)
    return listOf(0f to 1f, cover to 1f, text to LyricBackdropTokens.TextScrim, 1f to LyricBackdropTokens.EndScrim)
}

/**
 * [text] with each short CJK phrase (a run of Han, kana or Hangul of at most [maxRun] characters, which fits
 * one line of the narrowest wide card at the largest size) held together with word joiners, so the balanced
 * line breaker breaks at the lyric's own spaces, not inside a phrase ("下雨的时候 / 我们都不说话", never
 * "下雨的时候 我 / 们都不说话"). A longer run stays breakable and is balanced character by character. Pure.
 */
internal fun lyricPhraseText(text: String, maxRun: Int = LyricBackdropTokens.PhraseMaxRun): String {
    val out = StringBuilder(text.length + text.length / 2)
    var i = 0
    while (i < text.length) {
        if (!text[i].isCjk()) {
            out.append(text[i++])
            continue
        }
        var end = i
        while (end < text.length && text[end].isCjk()) end++
        val run = text.substring(i, end)
        if (run.length <= maxRun) {
            run.forEachIndexed { k, c ->
                if (k > 0) out.append(WordJoiner)
                out.append(c)
            }
        } else {
            out.append(run)
        }
        i = end
    }
    return out.toString()
}

private const val WordJoiner = '\u2060'

private fun Char.isCjk(): Boolean = when (Character.UnicodeScript.of(code)) {
    Character.UnicodeScript.HAN,
    Character.UnicodeScript.HIRAGANA,
    Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.HANGUL,
    -> true
    else -> false
}

/** Cards a page shows: one in a half, two side by side in a full row. Pure. */
internal fun lyricUnitPerPage(half: Boolean): Int = if (half) 1 else 2

/** Pages [cards] fill at [perPage]. Pure. */
internal fun lyricUnitPages(cards: Int, perPage: Int): Int = if (cards <= 0) 0 else (cards + perPage - 1) / perPage

@Composable
private fun LyricUnitSection(
    cards: List<HomeLyricHighlight>,
    units: Int,
    frame: HomeFeedFrame,
    buildCoverArtUrl: (String) -> String,
    extractBackdropColors: Boolean,
    onPlay: (HomeLyricHighlight) -> Unit,
    scrollEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val half = LocalHomeColumn.current.half
    val perPage = lyricUnitPerPage(half)
    val height = homeGridContentDp(units).dp
    HomeShelf(
        title = stringResource(HomeSection.LyricHighlight.titleRes),
        frame = frame,
        scrollEnabled = scrollEnabled,
        cardWidth = 0.dp,
        perPage = perPage,
        cardCount = cards.size,
        pagedFull = true,
        modifier = modifier,
    ) { pageWidth ->
        val width = homeShelfCardWidth(pageWidth ?: 0.dp, perPage)
        // By place, as the phone's pager.
        items(count = cards.size) { index ->
            LyricCardPlace(
                card = cards[index],
                modifier = { Modifier.width(width).height(height).homeEditCard(index, it.cardMenu()) },
            ) { card ->
                LyricBackdropCard(
                    card = card,
                    units = units,
                    coverArtUrl = remember(card.coverKey, buildCoverArtUrl) { card.coverUrl(buildCoverArtUrl) },
                    extractBackdropColors = extractBackdropColors,
                    onPlay = { onPlay(card) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/**
 * The wide card (YOI-53 item 3, option A): the cover a square the card's full height at its end, washed into the
 * card's tint ([lyricBackdropScrim]) so the words read on the tint over any cover; how the song has been heard at
 * the top, the lyric large in the sans face (it steps down to fit, lines balanced), and the song at the foot.
 * TalkBack reads the card as one: the eyebrow, the lyric, the title and the artist (the cover is decoration).
 */
@Composable
internal fun LyricBackdropCard(
    card: HomeLyricHighlight,
    units: Int,
    coverArtUrl: String?,
    extractBackdropColors: Boolean,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val colors = rememberActivityCardColors(coverArtUrl, extractBackdropColors)
    val spec = lyricBackdropSpec(units)
    val padding = spec.paddingDp.dp
    val tag = card.kind?.labelRes
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Surface(
        modifier = modifier.elasticPress(interactionSource),
        shape = YoinContainerShapes.Card,
        color = colors.container,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .homeEditCardFace()
                .noRippleClickable(
                    interactionSource = interactionSource,
                    enabled = homeEditInteractive(),
                    onClickLabel = stringResource(R.string.home_lyric_play_from_line),
                    onClick = onPlay,
                ),
        ) {
            if (coverArtUrl != null) {
                com.gpo.yoin.ui.component.ExpressiveMediaArtwork(
                    model = coverArtUrl,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(1f, matchHeightConstraintsFirst = true)
                        .align(Alignment.CenterEnd),
                    shape = RectangleShape,
                    fallbackIcon = com.gpo.yoin.symbols.YoinSymbols.Album,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                )
                val tint = colors.container
                Box(
                    Modifier
                        .matchParentSize()
                        .drawWithCache {
                            val textEnd = lyricBackdropTextEnd(
                                widthPx = size.width,
                                paddingPx = padding.toPx(),
                                textMaxPx = LyricBackdropTokens.TextMaxWidth.toPx(),
                            )
                            val stops = lyricBackdropScrim(
                                widthPx = size.width,
                                coverStartPx = (size.width - size.height).coerceAtLeast(0f),
                                textEndPx = textEnd,
                            ).map { (at, alpha) -> (if (rtl) 1f - at else at) to tint.copy(alpha = alpha) }
                            val brush = Brush.horizontalGradient(*stops.sortedBy { it.first }.toTypedArray())
                            onDrawBehind { drawRect(brush) }
                        },
                )
            }
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                tag?.let { label ->
                    Text(
                        text = stringResource(label),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(if (spec.songOnOneLine) 6.dp else 12.dp))
                }
                // The words sit on the song line; their box is what's left, so they step down to fit it.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    val phrased = remember(card.text) { lyricPhraseText(card.text) }
                    Text(
                        text = phrased,
                        // The song's own words, so the app's sans, not the serif (owner 2026-11-08).
                        // Auto-sized 15–28sp, mostly under 24sp: one family must serve every step, so the
                        // static text cut (the display optical size is for 24sp+ titles only).
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.Medium,
                            lineHeight = LyricBackdropTokens.LineHeightEm.em,
                            lineBreak = LineBreak.Heading,
                        ),
                        autoSize = TextAutoSize.StepBased(
                            minFontSize = spec.minSp.sp,
                            maxFontSize = spec.maxSp.sp,
                            stepSize = 1.sp,
                        ),
                        color = colors.content,
                        maxLines = spec.maxLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth(LyricBackdropTokens.TextFraction)
                            .widthIn(max = LyricBackdropTokens.TextMaxWidth)
                            // TalkBack reads the words as written, without the joiners.
                            .clearAndSetSemantics { text = AnnotatedString(card.text) },
                    )
                }
                Spacer(Modifier.height(if (spec.songOnOneLine) 6.dp else 14.dp))
                LyricBackdropSong(card = card, colors = colors, oneLine = spec.songOnOneLine)
            }
        }
    }
}

/** The song at the card's foot: its title over its artist, or (1 unit) the two on one line. */
@Composable
private fun LyricBackdropSong(card: HomeLyricHighlight, colors: ActivityCardColors, oneLine: Boolean) {
    val running = homeEditInteractive() && LocalMotionProfile.current != MotionProfile.AdaptiveReduced
    val title: @Composable (Modifier) -> Unit = { m ->
        // The song scrolls rather than ending in "…" (YOI-71), hugging its text so the artist follows it.
        MarqueeText(
            text = card.title,
            style = MaterialTheme.typography.labelLarge,
            color = colors.content,
            running = running,
            modifier = m.width(IntrinsicSize.Max),
        )
    }
    val artist: @Composable (Modifier) -> Unit = { m ->
        if (card.artist.isNotBlank()) {
            Text(
                text = card.artist,
                style = MaterialTheme.typography.bodySmall,
                color = colors.contentMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = m,
            )
        }
    }
    if (oneLine) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            title(Modifier.weight(1f, fill = false))
            artist(Modifier.weight(1f, fill = false))
        }
    } else {
        Column {
            title(Modifier)
            artist(Modifier)
        }
    }
}

/**
 * The intro on the grid: at 1 unit its words beside the buttons (the first paragraph, two lines at most), at 2
 * every paragraph (two lines each) with the buttons at the bottom end. Nothing is cut mid-line.
 */
@Composable
private fun LyricIntroUnits(
    intro: LyricHighlightIntro,
    units: Int,
    onOptIn: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val body = when (intro) {
        is LyricHighlightIntro.Supported -> listOf(
            stringResource(R.string.home_lyric_intro_nano),
            stringResource(if (intro.ready) R.string.home_lyric_intro_ready else R.string.home_lyric_intro_download),
            stringResource(R.string.home_lyric_intro_picks),
        )
        LyricHighlightIntro.Unsupported -> listOf(
            stringResource(R.string.home_lyric_intro_unsupported),
            stringResource(R.string.home_lyric_intro_picks),
        )
    }
    val buttons: @Composable () -> Unit = {
        when (intro) {
            is LyricHighlightIntro.Supported -> {
                TextButton(onClick = onDismiss, enabled = homeEditInteractive()) {
                    Text(stringResource(R.string.home_lyric_intro_not_now))
                }
                YoinButton(onClick = onOptIn, enabled = homeEditInteractive()) {
                    Text(stringResource(R.string.home_lyric_intro_turn_on))
                }
            }
            LyricHighlightIntro.Unsupported -> YoinButton(onClick = onDismiss, enabled = homeEditInteractive()) {
                Text(stringResource(R.string.home_lyric_intro_got_it))
            }
        }
    }
    Column(modifier = modifier) {
        HomeGridTitleRow(title = stringResource(HomeSection.LyricHighlight.titleRes))
        Surface(
            shape = YoinContainerShapes.Card,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .height(homeGridContentDp(units).dp),
        ) {
            val words: @Composable (Modifier, Int) -> Unit = { m, paragraphs ->
                Column(m, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.home_lyric_intro_badge),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                    Text(
                        text = stringResource(R.string.home_lyric_intro_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    body.take(paragraphs).forEach { paragraph ->
                        Text(
                            text = paragraph,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (units <= 1) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    words(Modifier.weight(1f), 1)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
                }
            } else {
                Column(Modifier.padding(20.dp)) {
                    words(Modifier.weight(1f), body.size)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) { buttons() }
                }
            }
        }
    }
}
