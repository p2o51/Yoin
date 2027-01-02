package com.gpo.yoin.ui.detail

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import com.gpo.yoin.ui.component.ExplicitBadge
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.onSecondaryClick
import com.gpo.yoin.ui.component.sheetScrollEdge
import android.content.res.Resources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.gpo.yoin.R
import com.gpo.yoin.data.integration.neodb.NeoDbShortCommentMax
import com.gpo.yoin.data.integration.neodb.isNeoDbShortComment
import com.gpo.yoin.symbols.rememberEqualizerSymbolPainter
import com.gpo.yoin.ui.component.FavoriteGlyph
import com.gpo.yoin.ui.component.FavoriteGlyphIcon
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaOverflow
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.NoteMarker
import com.gpo.yoin.ui.component.RatingSlider
import com.gpo.yoin.ui.component.rememberTogglePop
import com.gpo.yoin.ui.component.ScoreEmblemAwardMode
import com.gpo.yoin.ui.component.ScoreEmblemSurface
import com.gpo.yoin.ui.component.TrackLibraryButton
import com.gpo.yoin.ui.component.UnavailableTrackAlpha
import com.gpo.yoin.ui.component.UnavailableTrackBadge
import com.gpo.yoin.ui.component.UnavailableTrackReason
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.notes.editor.noteEditorContainer
import com.gpo.yoin.data.integration.neodb.neoDbShortCommentText
import com.gpo.yoin.ui.notes.editor.EchoGuard
import com.gpo.yoin.ui.notes.editor.NoteEditorDisplay
import com.gpo.yoin.ui.notes.editor.NoteEditorState
import com.gpo.yoin.ui.notes.editor.NoteMarkupField
import com.gpo.yoin.ui.component.durationMetaGroup
import com.gpo.yoin.ui.component.formatTrackDuration
import com.gpo.yoin.ui.component.minimumTouchTarget
import com.gpo.yoin.ui.component.ratingBloom
import com.gpo.yoin.ui.component.rememberScoreEmblemAwardState
import com.gpo.yoin.ui.component.verticalEdgeFadeOnScroll
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.rememberCoverColorScheme
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.data.model.ReleaseDate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.absoluteValue
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Two-page indicator dots (overview · scrapbook); tappable to switch pages.
 * [activeFraction] (pager position, 0…count-1) is read only while drawing, so a swipe never
 * recomposes the header; [selectedPage] (the settled page) only feeds the accessibility state.
 */
@Composable
internal fun AlbumPageDots(
    activeFraction: () -> Float,
    selectedPage: Int,
    activeColor: Color,
    inactiveColor: Color,
    onPageClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    count: Int = 2,
    // Drawn only (the album bar's white twin): no tabs, no semantics.
    visualOnly: Boolean = false,
) {
    // Pulled up or down, the cover passes under them: they stay behind it, not printed over the art.
    val flight = LocalAlbumPageFlight.current
    Row(
        modifier = if (visualOnly) modifier else modifier.selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val overview = stringResource(R.string.detail_album_page_overview)
        val scrapbook = stringResource(R.string.detail_album_page_scrapbook)
        val labels = mutableListOf<String>()
        for (i in 0 until count) {
            labels += when (i) {
                0 -> overview
                1 -> scrapbook
                else -> stringResource(R.string.detail_album_page_n, i + 1)
            }
        }
        repeat(count) { i ->
            val label = labels[i]
            val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
            Box(
                modifier = Modifier
                    .onPlaced { place[0] = it }
                    // 24 × 20 cells (the dots stay 6dp apart as before); Compose
                    // widens the touch bounds of a target this small on its own.
                    .size(width = 24.dp, height = 20.dp)
                    .then(
                        if (visualOnly) {
                            Modifier
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .handPointer()
                                .selectable(
                                    selected = i == selectedPage,
                                    role = Role.Tab,
                                    onClick = { onPageClick(i) },
                                )
                                .semantics { contentDescription = label }
                        },
                    )
                    .drawBehind {
                        val distance = (i - activeFraction()).absoluteValue.coerceIn(0f, 1f)
                        val at = place[0]?.takeIf { it.isAttached }?.positionInRoot()
                        val cover = if (at == null || flight == null || flight.t() > 0f) null else flight.coverFrom()
                        val hidden = if (cover == null) Rect.Zero else cover.translate(flight!!.origin - at!!)
                        clipRect(hidden.left, hidden.top, hidden.right, hidden.bottom, ClipOp.Difference) {
                            drawCircle(
                                color = lerp(activeColor, inactiveColor, distance),
                                radius = 4.dp.toPx(),
                            )
                        }
                    },
            )
        }
    }
}

/** Page 1's Memories groove emblem: drawn natively at this size (6 rings). */
internal val AlbumPageEmblemSize = 64.dp

/**
 * The album score on page 1: the groove emblem (album rating, else the track average, else the empty
 * mould) and, unless the album itself is rated, "Based on X/N". Tapping it opens the rate & comment sheet
 * (the album page's rating entry; the emblem itself is the Memories exhibit, so no press morph).
 */
@Composable
internal fun AlbumScoreEmblem(
    spec: AlbumEmblemSpec,
    coverArtUrl: String?,
    ratedCount: Int,
    total: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    // A narrow column: "2/4 rated" goes under the emblem, where it isn't cut and leaves the key its room.
    coverageBelow: Boolean = false,
) {
    val mark: @Composable () -> Unit = {
        AlbumScoreMark(
            spec = spec,
            coverArtUrl = coverArtUrl,
            size = AlbumPageEmblemSize,
            onCover = false,
            modifier = Modifier
                // "Score bloom": pops only when a rating COMMIT lands — the
                // settle window inside keeps page-open resolves silent.
                .ratingBloom(spec.score)
                .clip(CircleShape)
                .handPointer(enabled = enabled)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.detail_album_cd_rate),
                    onClick = onClick,
                ),
        )
    }
    // Rule: only the computed average says what it's based on; a manual album rating stands alone.
    val coverage: @Composable () -> Unit = {
        if (spec.score.kind == AlbumScoreKind.Average) AlbumRatedCoverage(ratedCount = ratedCount, total = total)
    }
    if (coverageBelow) {
        Column(
            modifier = modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            mark()
            coverage()
        }
    } else {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            mark()
            coverage()
        }
    }
}

/**
 * Compact coverage line ("2/4 rated") beside the emblem for computed track averages.
 * Omitted for manual album scores and unrated albums.
 */
@Composable
private fun AlbumRatedCoverage(ratedCount: Int, total: Int) {
    Text(
        text = stringResource(R.string.detail_album_rated, ratedCount, total),
        style = MaterialTheme.typography.labelSmall.withTabularFigures(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

/** Underlined section label (e.g. "Last Play", "Comment") in Google Sans Flex. */
@Composable
internal fun AlbumSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(
                textDecoration = TextDecoration.Underline,
                fontWeight = FontWeight.Medium,
            ),
            color = color,
        )
        if (trailing != null) trailing()
    }
}

/**
 * Total track-count [MetaLine] inside a slot that may be a tight width (fillMaxWidth, weight).
 * Trailing groups still drop; the slot keeps the width it was given.
 */
@Composable
internal fun DetailMetaLine(
    groups: List<MetaGroup>,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = Color.Unspecified,
    overflow: MetaOverflow = MetaOverflow.DropTrailing,
) {
    Layout(
        modifier = modifier,
        content = { MetaLine(groups = groups, style = style, color = color, overflow = overflow) },
    ) { measurables, constraints ->
        val child = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(
            constraints.constrainWidth(child.width),
            constraints.constrainHeight(child.height),
        ) {
            child.placeRelative(0, 0)
        }
    }
}

@Composable
internal fun AlbumTrackCountLabel(
    count: Int,
    totalDurationSeconds: Int?,
    modifier: Modifier = Modifier,
) {
    val groups = buildList {
        add(
            MetaGroup.Stat(
                value = count.toString(),
                unit = pluralStringResource(R.plurals.detail_unit_track, count),
            ),
        )
        totalDurationSeconds?.takeIf { it > 0 }?.let { seconds ->
            addAll(totalDurationGroups(seconds))
        }
    }
    DetailMetaLine(
        groups = groups,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier,
    )
}

/**
 * The album's release date under its last track, in the system language
 * ("2023年10月27日", "October 27, 2023"; a month or a year alone when that is
 * all the service gives). Quiet like the track-count line above track 1.
 */
@Composable
internal fun AlbumReleaseDateLine(date: ReleaseDate, modifier: Modifier = Modifier) {
    val locale = LocalConfiguration.current.locales[0]
    val text = remember(date, locale) { albumReleaseDateText(date, locale) }
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = modifier,
    )
}

/** The label that opens one disc's tracks on a multi-disc album. */
@Composable
internal fun AlbumDiscHeading(disc: Int, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.detail_disc_heading, disc),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.semantics { heading() },
    )
}

/** The total length as one group: "1h 16min" / "1 小时 16 分钟" (zero leftover minutes are omitted). */
@Composable
private fun totalDurationGroups(seconds: Int): List<MetaGroup> = listOf(
    durationMetaGroup(
        seconds = seconds,
        hourUnit = stringResource(R.string.detail_unit_hour),
        minuteUnit = stringResource(R.string.detail_unit_minute),
    ),
)

// Flowing hero titles: adjacent titles alternate tone with feat credits attached;
// inherits plain text style and underlines only while pressed.
private val AlbumTitleLinkStyles = TextLinkStyles(
    style = SpanStyle(),
    pressedStyle = SpanStyle(textDecoration = TextDecoration.Underline),
)

/** Even indexes use the primary tone; odd indexes the variant. */
internal fun flowingTitleUsesPrimaryTone(index: Int): Boolean = index % 2 == 0

/** One breakable space between flowing titles. */
internal const val FlowingTitleGap = " "

/** Titles joined the way the hero paints them: a space, never a bullet. */
internal fun flowingTitleSequence(titles: List<String>): String =
    titles.joinToString(separator = FlowingTitleGap, transform = ::flowingTitle)

// Titles up to about 60% of a headlineMedium line (CJK counts double) are kept
// whole; longer ones stay breakable so they can never force an overflow.
private const val FlowingTitleGlueUnits = 16

/**
 * A title as it should sit in the flowing list: a short one wraps as ONE unit
 * ("Old Photographs", 「一个人的海」) instead of splitting mid-title —
 * spaces become NBSPs and wide (CJK) characters get WORD JOINERs between them.
 */
internal fun flowingTitle(title: String): String {
    var units = 0
    for (c in title) units += if (c.isWideGlyph()) 2 else 1
    if (units > FlowingTitleGlueUnits) return title
    return buildString(title.length * 2) {
        title.forEachIndexed { i, c ->
            if (i > 0 && (c.isWideGlyph() || title[i - 1].isWideGlyph())) append('\u2060')
            append(if (c == ' ') '\u00A0' else c)
        }
    }
}

private fun Char.isWideGlyph(): Boolean {
    val code = code
    return code in 0x1100..0x11FF || // Hangul Jamo
        code in 0x2E80..0x9FFF || // CJK radicals, kana, CJK punctuation, ideographs
        code in 0xAC00..0xD7AF || // Hangul syllables
        code in 0xF900..0xFAFF || // CJK compatibility ideographs
        code in 0xFF00..0xFFEF // full-width forms
}

@Composable
internal fun buildAlbumTrackTitles(
    songs: List<AlbumSong>,
    featColor: Color,
    onSongClick: ((String) -> Unit)?,
): AnnotatedString {
    val primary = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val credits = mutableListOf<String?>()
    for (song in songs) {
        credits += song.featArtist?.let { feat -> stringResource(R.string.detail_album_feat, feat) }
    }
    return buildAnnotatedString {
        fun appendTitle(index: Int, song: AlbumSong) {
            val tone = if (flowingTitleUsesPrimaryTone(index)) primary else variant
            withStyle(SpanStyle(color = tone)) {
                append(flowingTitle(song.title))
            }
            credits[index]?.let { credit ->
                // The credit is small (0.6em, under 24sp): the static text cut, not the titles' display cut (D2).
                withStyle(SpanStyle(fontFamily = GoogleSansFlex, fontSize = 0.6.em, color = featColor)) {
                    // NBSP: the small credit never wraps away from its title.
                    append(credit)
                }
            }
        }
        songs.forEachIndexed { index, song ->
            if (index > 0) append(FlowingTitleGap)
            if (onSongClick != null) {
                // Each title is its OWN clickable link → plays just that song,
                // exactly like tapping a row in a normal track list.
                withLink(
                    LinkAnnotation.Clickable(
                        tag = song.id,
                        styles = AlbumTitleLinkStyles,
                        linkInteractionListener = { onSongClick(song.id) },
                    ),
                ) { appendTitle(index, song) }
            } else {
                appendTitle(index, song)
            }
        }
    }
}

private const val TrackMarkSwapMs = 160

/** The row's title, in the accent while [lit]. On its own, so the frames of the change recompose nothing else. */
@Composable
private fun TrackRowTitle(title: String, lit: Boolean, accent: Color, modifier: Modifier = Modifier) {
    val color by animateColorAsState(
        targetValue = if (lit) accent else MaterialTheme.colorScheme.onSurface,
        animationSpec = YoinMotion.effectsSpring(),
        label = "trackRowTitle",
    )
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Track row: number, title (+ note marker), artist, duration, and favorite toggle. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AlbumTrackRow(
    index: Int,
    song: AlbumSong,
    hasNote: Boolean,
    isNowPlaying: Boolean,
    accent: Color,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleStar: () -> Unit,
    modifier: Modifier = Modifier,
    // False when the track's artist is just the album artist again — the
    // credit line then only repeats the header on every row, so the row
    // collapses to one 56dp line. Compilations / feat. credits keep it.
    showArtist: Boolean = true,
    // Drives the now-playing equalizer: bars jump while playing and sink
    // into dots on pause. Only read when [isNowPlaying].
    isPlaying: Boolean = false,
    // Highlights a track opened directly from a song link without starting playback.
    isHighlighted: Boolean = false,
    // The desktop shell: a double click plays while a click selects.
    onDoubleClick: (() -> Unit)? = null,
) {
    val haptics = rememberYoinHaptics()
    var showUnavailableReason by remember { mutableStateOf(false) }
    val rowBackground = animateColorAsState(
        targetValue = if (isHighlighted) accent.copy(alpha = 0.14f) else Color.Transparent,
        animationSpec = YoinMotion.effectsSpring(),
        label = "trackRowHighlight",
    )
    Column(modifier = modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.ListRow)
            .drawBehind { drawRect(rowBackground.value) }
            .handPointer()
            // A right click opens the song's menu, as a long press does.
            .onSecondaryClick(onLongClick)
            .combinedClickable(
                onClick = if (song.isUnavailable) {
                    { showUnavailableReason = !showUnavailableReason }
                } else {
                    {
                        haptics.performContextClick()
                        onClick()
                    }
                },
                onDoubleClick = if (song.isUnavailable) null else onDoubleClick,
                onLongClick = {
                    haptics.performLongPress()
                    onLongClick()
                },
            )
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .alpha(if (song.isUnavailable) UnavailableTrackAlpha else 1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The number and the equalizer trade places in one slot (the number's width, so the row's columns
        // stay put): one after the other, as neither goes anywhere.
        val slotSize = YoinMotion.defaultSpatialSpec<IntSize>(role = YoinMotionRole.Standard)
        AnimatedContent(
            targetState = isNowPlaying,
            transitionSpec = {
                YoinMotion.outThenIn(TrackMarkSwapMs) using SizeTransform(clip = false) { _, _ -> slotSize }
            },
            contentAlignment = Alignment.CenterEnd,
            label = "trackRowMark",
        ) { nowPlaying ->
            if (nowPlaying) {
                Box(
                    modifier = Modifier.widthIn(min = 18.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Icon(
                        painter = rememberEqualizerSymbolPainter(playing = isPlaying),
                        contentDescription = stringResource(R.string.detail_album_cd_now_playing),
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            } else {
                Text(
                    text = (song.trackNumber ?: (index + 1)).toString(),
                    style = MaterialTheme.typography.labelMedium.withTabularFigures(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(min = 18.dp),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // The badge and the marker carry their own 6dp, so the marker's gap folds away with it.
            Row(verticalAlignment = Alignment.CenterVertically) {
                TrackRowTitle(song.title, lit = isNowPlaying || isHighlighted, accent, Modifier.weight(1f, fill = false))
                if (song.isExplicit) {
                    ExplicitBadge(
                        textStyle = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                NoteMarker(
                    visible = hasNote,
                    description = stringResource(R.string.detail_album_cd_has_note),
                    tint = { accent.copy(alpha = 0.8f) },
                )
            }
            if (showArtist) {
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        song.duration?.let { duration ->
            Text(
                text = formatTrackDuration(duration),
                style = MaterialTheme.typography.labelLarge.withTabularFigures(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val features = com.gpo.yoin.data.source.ServiceFeatureCatalog.forProvider(
            com.gpo.yoin.data.model.MediaId.parseOrNull(song.id)?.provider
        )
        when {
            song.isUnavailable -> UnavailableTrackBadge(
                onClick = { showUnavailableReason = !showUnavailableReason },
            )
            features.supportsFavorites -> AlbumCircleToggle(
                heart = FavoriteGlyph(song.isStarred, song.favoriteQuietFlips),
                accent = accent,
                onToggle = onToggleStar,
            )
            // Apple Music: the full catalog album with a check on the songs already in
            // the user's library; the same callback adds an unchecked song.
            features.supportsLibraryAdd -> TrackLibraryButton(
                membership = song.libraryMembership,
                isWorking = song.libraryActionInFlight,
                onClick = onToggleStar,
            )
        }
    }
    UnavailableTrackReason(
        visible = song.isUnavailable && showUnavailableReason,
        reason = if (song.isNotStreamed) stringResource(R.string.cmp_unavailable_apple_not_streamed) else null,
        contentPadding = PaddingValues(start = 38.dp, end = 14.dp, bottom = 10.dp),
    )
    }
}

@Composable
private fun AlbumCircleToggle(
    // The row's heart; its quiet flips (Spotify's late answers that flipped it, the first
    // state correcting the album's own flag as the page catches up) crossfade in without the beat.
    heart: FavoriteGlyph,
    accent: Color,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = heart.favorite
    val haptics = rememberYoinHaptics()
    val container by animateColorAsState(
        targetValue = if (active) accent else Color.Transparent,
        animationSpec = YoinMotion.effectsSpring(),
        label = "trackToggleContainer",
    )
    // The ring and the heart's ink change on the same effects spring as the
    // container, so a late confirmation is a pure colour-and-fill change.
    val ring by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.outline.copy(alpha = if (active) 0f else 0.5f),
        animationSpec = YoinMotion.effectsSpring(),
        label = "trackToggleRing",
    )
    val ink by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = YoinMotion.effectsSpring(),
        label = "trackToggleInk",
    )
    // Same heart pop as Now Playing's FavoriteButton (the two toggle the same
    // repository favorite).
    val pop = rememberTogglePop()
    IconButton(
        onClick = {
            pop.pop(filling = !active)
            if (active) haptics.performTick() else haptics.performConfirm()
            onToggle()
        },
        modifier = modifier
            .size(36.dp)
            .minimumTouchTarget()
            .handPointer(),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .graphicsLayer {
                    scaleX = pop.scale
                    scaleY = pop.scale
                }
                .clip(CircleShape)
                .background(container)
                .border(width = 1.5.dp, color = ring, shape = CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            FavoriteGlyphIcon(
                favorite = active,
                quietFlips = heart.quietFlips,
                contentDescription = stringResource(
                    if (active) R.string.detail_album_cd_remove_favorite else R.string.detail_album_cd_add_favorite,
                ),
                tint = ink,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** Rate & comment sheet emblem: past 110dp so every track gets its own ring. */
private val RateSheetEmblemSize = 120.dp

/**
 * The album's rate & comment sheet: "Rate" and the album's name at the top
 * left, the groove emblem beside them, Now Playing's rating bar under both —
 * the emblem lifts and leans while the bar is dragged and is stamped (the
 * award, with its beats) when the finger lifts, which is when the score is
 * saved. Then one text field that grows from a capsule into a card with its
 * words (never clipped inside it: the sheet scrolls instead), and NeoDB's
 * state as a quiet last line. The words are kept when the sheet closes
 * ([onDismiss]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlbumRateSheet(
    content: AlbumDetailUiState.Content,
    neoDb: AlbumNeoDbSync,
    onRatingCommit: (Float) -> Unit,
    onReviewDraftChange: (String) -> Unit,
    onNeoDbSignIn: () -> Unit,
    onNeoDbRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var live by remember { mutableFloatStateOf(content.userRating ?: 0f) }
    var dragging by remember { mutableStateOf(false) }
    var stamps by remember { mutableIntStateOf(0) }
    val trackRated = remember(content.songs, content.ratedSongIds) {
        content.songs.map { song -> song.id in content.ratedSongIds }
    }
    val spec = AlbumEmblemSpec(
        score = when {
            live > 0f -> AlbumScore(AlbumScoreKind.UserRating, live)
            else -> content.copy(userRating = null).albumScore()
        },
        trackRated = trackRated,
    )
    val award = rememberScoreEmblemAwardState(
        score = spec.emblemScore(),
        kind = spec.emblemKind(),
        trackRated = spec.trackRated,
        size = RateSheetEmblemSize,
        surface = ScoreEmblemSurface.Page,
        tag = "album-rate",
    )
    // Stamped once per release, on the controller built for the score it landed on.
    LaunchedEffect(award, stamps) {
        if (stamps > 0 && !dragging) award.play(ScoreEmblemAwardMode.Replay)
    }
    val lift by animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = YoinMotion.spatialSpring(),
        label = "rateEmblemLift",
    )

    YoinModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        // A long review makes the sheet scroll (the caret is kept in view), so the field never clips its words.
        val scroll = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                // Top edge uses the sheet scroll tide line; bottom fades above the keyboard.
                .sheetScrollEdge(scroll)
                .verticalEdgeFadeOnScroll(scroll, bottom = RateSheetScrollFade)
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = RateSheetBurstRoom, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                RateSheetTitle(albumName = content.albumName, modifier = Modifier.weight(1f))
                AlbumScoreMark(
                    spec = spec,
                    coverArtUrl = content.coverArtUrl,
                    size = RateSheetEmblemSize,
                    onCover = false,
                    award = award,
                    modifier = Modifier.graphicsLayer {
                        // Lifts and leans with the score while the bar is held.
                        val scale = 1f + RateSheetLiftScale * lift
                        scaleX = scale
                        scaleY = scale
                        rotationZ = (live - 5f) * RateSheetLeanPerPoint * lift
                    },
                )
            }
            // The bar wears the cover's colours, like the page's Play.
            MaterialTheme(colorScheme = rememberCoverColorScheme(content.coverArtUrl) ?: MaterialTheme.colorScheme) {
                RatingSlider(
                    // An album's 0 is its clear ("撤销评分", setUserRating): no score, so no number.
                    rating = live.takeIf { it > 0f },
                    onRatingChange = { live = it },
                    orientation = Orientation.Horizontal,
                    // The sheet scrolls and drags away: a swipe across the bar is the sheet's, not a score.
                    claimOnDown = false,
                    onInteractionChange = { active ->
                        dragging = active
                        if (!active) {
                            onRatingCommit(live)
                            stamps++
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            AlbumReviewField(text = content.userReview, onTextChange = onReviewDraftChange)
            // Keep the NeoDB line visible for "What others say" even when no sync status is present.
            if (neoDb != AlbumNeoDbSync.Unknown) {
                val context = LocalContext.current
                AlbumNeoDbLine(
                    state = neoDb,
                    onSignIn = onNeoDbSignIn,
                    onRetry = onNeoDbRetry,
                    onVoices = {
                        context.startActivity(
                            NeoDbVoicesActivity.intent(
                                context,
                                albumName = content.albumName,
                                artistName = content.artistName,
                                coverArtUrl = content.coverArtUrl,
                            ),
                        )
                    },
                )
            }
        }
    }
}

/** Sheet heading ("Rate" and album name) positioned top-left beside the emblem. */
@Composable
private fun RateSheetTitle(albumName: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .padding(top = RateSheetTitleTop)
            .semantics(mergeDescendants = true) { heading() },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = stringResource(R.string.detail_album_rate),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = albumName,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Room over the emblem inside the scroll: the scroll (and its edge fade's layer) clip at the viewport's top, and
 * the 10.0 award's burst reaches ≈ 72dp from the 120dp emblem's centre, 12dp past its box.
 */
private val RateSheetBurstRoom = 14.dp

/** The fade at the sheet's scrolled edges. */
private val RateSheetScrollFade = 24.dp

/** The title's drop from the emblem's box edge to the ring's visual top. */
private val RateSheetTitleTop = 8.dp

/** How far the emblem grows while the rating bar is held. */
private const val RateSheetLiftScale = 0.06f

/** Degrees the held emblem leans per point away from 5. */
private const val RateSheetLeanPerPoint = 1.4f

/**
 * The album's one comment: a capsule at rest that grows into a card while
 * written (the note write bar's grammar). Once there are words, one small
 * line says where they go on NeoDB — a short comment up to
 * [NeoDbShortCommentMax] characters, a review beyond.
 */
@Composable
private fun AlbumReviewField(text: String, onTextChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    // The review is written in the note editor (@ mentions as chips, light Markdown); the sheet's draft
    // follows its stored text, and a draft changed elsewhere moves it.
    val editor = remember { NoteEditorState(text) }
    val latestOnChange by rememberUpdatedState(onTextChange)
    // The words this field sent up come back as the draft a frame later, by then the field may hold more
    // (typing is faster than the round trip): an echo never overwrites the field; anything else does.
    val echoes = remember { EchoGuard() }
    LaunchedEffect(editor) {
        snapshotFlow { editor.text }.collect {
            if (it != text) {
                echoes.sent(it)
                latestOnChange(it)
            }
        }
    }
    LaunchedEffect(text) {
        if (!echoes.isEcho(text) && text != editor.text) editor.setText(text)
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val caret = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    // The field grows with its words and the sheet scrolls; this keeps the caret (and the counter line under
    // it) above the keyboard on every edit, caret move and keyboard frame — the String field only did so once,
    // when it took focus.
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        snapshotFlow { Triple(editor.fieldState.selection.end, layout, ime.getBottom(density)) }
            .distinctUntilChanged()
            .collect { (end, measured, _) ->
                val result = measured ?: return@collect
                val length = result.layoutInput.text.length
                // The caret in the shown text (a mention reads as one chip there).
                val shown = NoteEditorDisplay.of(editor.text).toDisplay(end)
                val cursor = result.getCursorRect(shown.coerceIn(0, length))
                val above = with(density) { ReviewCaretClearanceAbove.toPx() }
                val below = with(density) { ReviewCaretClearanceBelow.toPx() }
                caret.bringIntoView(cursor.copy(top = cursor.top - above, bottom = cursor.bottom + below))
            }
    }
    val open = focused || text.isNotEmpty()
    val corner by animateDpAsState(
        targetValue = if (open) 20.dp else 28.dp,
        animationSpec = YoinMotion.defaultSpatialSpec(),
        label = "reviewFieldCorner",
    )
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // The whole rounded box (with its count line) is the field, for @ mode.
            .noteEditorContainer(editor)
            .clip(RoundedCornerShape(corner))
            .background(scheme.surfaceContainerHigh)
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        NoteMarkupField(
            state = editor,
            textStyle = MaterialTheme.typography.bodyLarge,
            placeholder = stringResource(R.string.detail_album_review_hint),
            onTextLayout = { layout = it },
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(caret)
                .onFocusChanged { focused = it.isFocused },
        )
        // The words last counted, so a cleared field's line folds away as it was rather than as a zero.
        var counted by remember { mutableStateOf(text) }
        if (text.isNotEmpty()) counted = text
        AnimatedVisibility(
            visible = text.isNotEmpty(),
            enter = YoinMotion.expandVertically(role = YoinMotionRole.Standard) +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Standard) +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            // As NeoDB counts it: the plain words (mentions as names, no Markdown marks).
            val words = neoDbShortCommentText(counted)
            val count = words.codePointCount(0, words.length)
            val short = isNeoDbShortComment(words)
            // The gap above folds with the line.
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(
                        if (short) R.string.detail_album_short_comment else R.string.detail_album_review,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    text = if (short) {
                        stringResource(R.string.detail_album_review_count, count, NeoDbShortCommentMax)
                    } else {
                        "$count"
                    },
                    style = MaterialTheme.typography.labelMedium.withTabularFigures(),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Room kept above the caret when the sheet follows it (a line of context). */
private val ReviewCaretClearanceAbove = 24.dp

/** Room kept under the caret: the field's bottom padding and its counter line. */
private val ReviewCaretClearanceBelow = 48.dp

/**
 * NeoDB's state for this album. Signed out, the line is the action; a failure gets a Retry button. At its end,
 * "What others say" opens what other listeners wrote ([NeoDbVoicesActivity]), signed in or not.
 */
@Composable
private fun AlbumNeoDbLine(
    state: AlbumNeoDbSync,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
    onVoices: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (state == AlbumNeoDbSync.SignedOut) {
                    Modifier.handPointer().clickable(role = Role.Button, onClick = onSignIn)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.detail_neodb_name),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.onSurface,
        )
        AnimatedContent(
            targetState = state,
            transitionSpec = {
                YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard)
            },
            label = "neoDbLine",
        ) { shown ->
            if (shown == AlbumNeoDbSync.Failed) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = albumNeoDbLabel(shown, LocalContext.current.resources),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onRetry, modifier = Modifier.handPointer()) {
                        Text(stringResource(R.string.detail_retry))
                    }
                }
            } else {
                val label = albumNeoDbLabel(shown, LocalContext.current.resources)
                if (label.isNotEmpty()) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (shown == AlbumNeoDbSync.SignedOut) {
                            scheme.primary
                        } else {
                            scheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onVoices, modifier = Modifier.handPointer()) {
            Text(stringResource(R.string.neodb_voices_peek))
        }
    }
}

/** The words after "NeoDB" on the sheet's last line. Pending and idle say nothing. */
internal fun albumNeoDbLabel(state: AlbumNeoDbSync, resources: Resources? = null): String = when (state) {
    AlbumNeoDbSync.Unknown, AlbumNeoDbSync.Idle, AlbumNeoDbSync.Pending -> ""
    AlbumNeoDbSync.SignedOut -> resources?.getString(R.string.detail_neodb_sign_in)
        ?: "Sign in to sync" // i18n-allow: AlbumNeoDbSyncTest asserts this English
    AlbumNeoDbSync.Syncing -> resources?.getString(R.string.detail_neodb_syncing)
        ?: "Syncing…" // i18n-allow: AlbumNeoDbSyncTest asserts this English
    AlbumNeoDbSync.Synced -> resources?.getString(R.string.detail_neodb_synced)
        ?: "Synced" // i18n-allow: AlbumNeoDbSyncTest asserts this English
    AlbumNeoDbSync.Failed -> resources?.getString(R.string.detail_neodb_failed)
        ?: "Couldn't sync" // i18n-allow: AlbumNeoDbSyncTest asserts this English
}

/**
 * Album-level "last play" → (dayLabel, time), e.g. ("Yesterday", "16:04").
 * Pure local time.
 */
internal fun albumLastPlayLabels(epochMillis: Long, resources: Resources): Pair<String, String> {
    val zone = ZoneId.systemDefault()
    val moment = Instant.ofEpochMilli(epochMillis).atZone(zone)
    val date = moment.toLocalDate()
    val today = LocalDate.now(zone)
    val days = ChronoUnit.DAYS.between(date, today)
    val day = when {
        days <= 0L -> resources.getString(R.string.detail_relative_today)
        days == 1L -> resources.getString(R.string.detail_relative_yesterday)
        days < 7L -> resources.getQuantityString(R.plurals.detail_relative_days_ago, days.toInt(), days.toInt())
        else -> formatAlbumMonthDay(epochMillis, zone, resources)
    }
    val time = moment.format(DateTimeFormatter.ofPattern("HH:mm"))
    return day to time
}

private fun formatAlbumMonthDay(epochMillis: Long, zone: ZoneId, resources: Resources): String {
    val locale = resources.configuration.locales[0]
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd")
    val calendar = Calendar.getInstance(TimeZone.getTimeZone(zone.id)).apply {
        timeInMillis = epochMillis
    }
    return android.text.format.DateFormat.format(pattern, calendar).toString()
}
