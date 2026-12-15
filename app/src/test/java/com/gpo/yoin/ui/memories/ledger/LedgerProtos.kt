package com.gpo.yoin.ui.memories.ledger

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.data.memory.MemoryLedgerSongScore
import com.gpo.yoin.data.memory.localDate
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.ui.component.NoteMarkupText
import com.gpo.yoin.ui.component.rememberExpressiveBackdropColors
import com.gpo.yoin.ui.component.ratingLabel
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.settings.SettingsBackButton
import com.gpo.yoin.ui.settings.SettingsHeadline
import com.gpo.yoin.ui.settings.SettingsPageBackground
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.YoinSerifTitle
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * YOI-96 prototypes for All Memories (render-only; the shipping page is untouched). Three ways to lay out the
 * same memories, each showing, for every entry: the album's cover, the album's name and artist, the memory's
 * title (the listener's own first, then Yoin's, else the album name stands as the headline), the day, and what
 * was kept (the review, the song notes, the scores).
 *   A [LedgerProtoTimeline]: one column by month; an album is one entry with its notes threaded under it.
 *   B [LedgerProtoMagazine]: a card per album memory, tinted from its cover, the title set large.
 *   C [LedgerProtoWall]: the covers on their backdrop shapes, a wall by month, an excerpt under each.
 */

// ── the model the three share ──────────────────────────────────────────────────────────────────────────

internal enum class ProtoTitleSource { Listener, Yoin, None }

/** One album in one month: everything kept on it that month, and the memory's title. */
internal data class ProtoAlbumMemory(
    val album: MemoryLedgerAlbum,
    val title: String?,
    val titleSource: ProtoTitleSource,
    val score: Float?,
    val review: String?,
    /** Best first. */
    val songs: List<MemoryLedgerSongScore>,
    /** Song notes on its songs this month, newest first. */
    val notes: List<MemoryLedgerEntry>,
    /** Its newest mark this month. */
    val at: Long,
)

internal data class ProtoMonth(
    val month: YearMonth,
    val count: Int,
    val albums: List<ProtoAlbumMemory>,
    /** Song notes whose album Yoin never learned. */
    val looseNotes: List<MemoryLedgerEntry>,
    /** Song scores whose album Yoin never learned. */
    val looseScores: List<MemoryLedgerEntry>,
)

internal class ProtoLedger(val state: MemoryLedgerState, val months: List<ProtoMonth>)

/**
 * The months, newest first. The title is the listener's (their newest, whenever they gave it), else Yoin's
 * ([aiTitles], what memory_copy_cache keeps), else none: the album name then stands as the headline.
 */
internal fun protoLedger(state: MemoryLedgerState, aiTitles: Map<String, String>): ProtoLedger {
    val newestFirst = compareByDescending<MemoryLedgerEntry> { it.at }
    val listenerTitles = state.entries.filter { it.kind == MemoryLedgerKind.Title && it.album != null }
        .sortedWith(newestFirst)
        .distinctBy { it.album!!.key }
        .associate { it.album!!.key to it.text.orEmpty() }
    val months = state.entries.groupBy { YearMonth.from(it.localDate(state.zone)) }
        .toSortedMap(reverseOrder())
        .map { (month, inMonth) ->
            val albums = inMonth.filter { it.album != null }
                .groupBy { it.album!!.key }
                .map { (key, group) ->
                    val sorted = group.sortedWith(newestFirst)
                    fun newest(kind: MemoryLedgerKind) = sorted.firstOrNull { it.kind == kind }
                    val listener = listenerTitles[key]?.takeIf(String::isNotBlank)
                    val yoin = aiTitles[key]?.takeIf(String::isNotBlank)
                    ProtoAlbumMemory(
                        album = sorted.first().album!!,
                        title = listener ?: yoin,
                        titleSource = when {
                            listener != null -> ProtoTitleSource.Listener
                            yoin != null -> ProtoTitleSource.Yoin
                            else -> ProtoTitleSource.None
                        },
                        score = newest(MemoryLedgerKind.AlbumRating)?.score,
                        review = (newest(MemoryLedgerKind.Review) ?: newest(MemoryLedgerKind.AlbumNote))?.text,
                        songs = sorted.filter { it.kind == MemoryLedgerKind.TrackRating && it.score != null }
                            .distinctBy { it.trackTitle }
                            .map { MemoryLedgerSongScore(it.trackTitle, it.score!!, it.at) }
                            .sortedByDescending { it.score },
                        notes = sorted.filter { it.kind == MemoryLedgerKind.SongNote },
                        at = sorted.first().at,
                    )
                }
                .sortedByDescending { it.at }
            ProtoMonth(
                month = month,
                count = inMonth.count { it.kind != MemoryLedgerKind.Title },
                albums = albums,
                looseNotes = inMonth.filter { it.album == null && it.kind == MemoryLedgerKind.SongNote },
                looseScores = inMonth.filter { it.album == null && it.kind == MemoryLedgerKind.TrackRating },
            )
        }
    return ProtoLedger(state, months)
}

// ── shared pieces ──────────────────────────────────────────────────────────────────────────────────────

/** Prototype copy that has no string resource yet: the Chinese or the English, by the configuration. */
@Composable
private fun copy(zh: String, en: String): String =
    if (LocalConfiguration.current.locales[0].language == "zh") zh else en

private fun monthName(month: YearMonth, today: LocalDate): String {
    val locale = Locale.getDefault()
    val skeleton = if (month.year == today.year) "MMMM" else "yMMMM"
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(month)
}

private fun day(at: Long, state: MemoryLedgerState): String {
    val locale = Locale.getDefault()
    val date = Instant.ofEpochMilli(at).atZone(state.zone).toLocalDate()
    val skeleton = if (date.year == state.today.year) "MMMd" else "yMMMd"
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(date)
}

private fun position(ms: Long?): String? =
    ms?.takeIf { it > 0 }?.let { "${it / 60_000}:${"%02d".format((it / 1000) % 60)}" }

private val SerifTitle = TextStyle(fontFamily = YoinSerifTitle, fontWeight = FontWeight.SemiBold)

private fun figure(size: Int) = TextStyle(
    fontFamily = GoogleSansFlex,
    fontWeight = FontWeight.SemiBold,
    fontSize = size.sp,
    lineHeight = (size + 4).sp,
)

/** The cover, whole and square; a faint square when the album isn't known. */
@Composable
private fun ProtoCover(url: String?, modifier: Modifier, corner: Dp) {
    val shape = RoundedCornerShape(corner)
    if (url != null) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.aspectRatio(1f).clip(shape),
        )
    } else {
        Box(
            modifier
                .aspectRatio(1f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)),
        )
    }
}

/** The headline: the memory's title, or the album's name when there is none. */
@Composable
private fun ProtoTitle(memory: ProtoAlbumMemory, size: Int, maxLines: Int = 3) {
    Text(
        text = memory.title ?: memory.album.name,
        style = SerifTitle.copy(fontSize = size.sp, lineHeight = (size * 1.25f).sp),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * The album line under a title: the album's name strong, its artist lighter. Without a title the name is
 * already the headline, so the line is the artist alone.
 */
@Composable
private fun ProtoAlbumLine(memory: ProtoAlbumMemory, style: TextStyle = MaterialTheme.typography.titleSmall) {
    ProtoPair(
        first = if (memory.title != null) memory.album.name else null,
        second = memory.album.artist,
        style = style,
    )
}

@Composable
private fun ProtoPair(first: String?, second: String?, style: TextStyle) {
    // One text, so a long album name wraps to a second line instead of squeezing the artist out.
    val strong = MaterialTheme.colorScheme.onSurface
    val light = MaterialTheme.colorScheme.onSurfaceVariant
    val text = buildAnnotatedString {
        if (first != null) {
            withStyle(SpanStyle(color = strong, fontWeight = FontWeight.SemiBold)) { append(first) }
        }
        if (!second.isNullOrBlank()) {
            if (first != null) append("  ")
            withStyle(SpanStyle(color = light, fontWeight = FontWeight.Normal)) { append(second) }
        }
    }
    Text(text = text, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ProtoScore(score: Float, size: Int, label: String? = null) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(ratingLabel(score).orEmpty(), style = figure(size), color = MaterialTheme.colorScheme.onSurface)
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = (size / 8).dp),
            )
        }
    }
}

@Composable
private fun ProtoDay(at: Long, state: MemoryLedgerState, modifier: Modifier = Modifier) {
    Text(
        text = day(at, state),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.outline,
        maxLines = 1,
        modifier = modifier,
    )
}

@Composable
private fun DashedRule(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(1.dp)) {
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2),
            end = Offset(size.width, size.height / 2),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
        )
    }
}

/** The songs scored on an album, as About's receipt has them: a dashed rule over each line. */
@Composable
private fun SongReceipt(songs: List<MemoryLedgerSongScore>, max: Int = 3) {
    Column {
        songs.take(max).forEach { song ->
            DashedRule()
            Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = song.title ?: stringResource(R.string.memory_ledger_unknown_song),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(ratingLabel(song.score).orEmpty(), style = figure(15), color = MaterialTheme.colorScheme.onSurface)
            }
        }
        DashedRule()
    }
}

/** A song note's own words, in the serif (the listener's voice), then the song and where in it. */
@Composable
private fun NoteBody(note: MemoryLedgerEntry, state: MemoryLedgerState, textSize: Int, showDay: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        NoteMarkupText(
            text = note.text.orEmpty(),
            mentionColor = MaterialTheme.colorScheme.onSurface,
            style = TextStyle(
                fontFamily = YoinSerifTitle,
                fontSize = textSize.sp,
                lineHeight = (textSize * 1.5f).sp,
                color = MaterialTheme.colorScheme.onSurface,
            ),
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = note.trackTitle ?: stringResource(R.string.memory_ledger_unknown_song),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            position(note.positionMs)?.let {
                Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.outline)
            }
            if (showDay) ProtoDay(note.at, state)
        }
    }
}

@Composable
private fun ProtoReview(text: String, size: Int, maxLines: Int) {
    NoteMarkupText(
        text = text,
        mentionColor = MaterialTheme.colorScheme.onSurface,
        style = TextStyle(
            fontFamily = YoinSerifTitle,
            fontSize = size.sp,
            lineHeight = (size * 1.55f).sp,
            color = MaterialTheme.colorScheme.onSurface,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The page: the back button, the large title, one line of what it adds up to, then [content]. */
@Composable
private fun ProtoPage(
    state: MemoryLedgerState,
    maxWidth: Dp,
    header: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.(wide: Boolean) -> Unit,
) {
    SettingsPageBackground(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = this.maxWidth >= 600.dp
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .widthIn(max = maxWidth)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = if (wide) 32.dp else 16.dp)
                        .padding(top = 24.dp, bottom = 48.dp),
                ) {
                    Box(Modifier.padding(start = 0.dp)) { SettingsBackButton(onClick = {}) }
                    SettingsHeadline(title = stringResource(R.string.memory_ledger_title))
                    ProtoStatsLine(state)
                    header()
                    content(wide)
                }
            }
        }
    }
}

/** What it adds up to, as one quiet line instead of four large figures. */
@Composable
private fun ProtoStatsLine(state: MemoryLedgerState) {
    val numbers = remember { NumberFormat.getIntegerInstance() }
    val stats = state.stats
    val parts = listOf(
        stats.albums to R.string.memory_ledger_stat_albums,
        stats.writings to R.string.memory_ledger_stat_writings,
        stats.characters to R.string.memory_ledger_stat_characters,
        stats.ratedTracks to R.string.memory_ledger_stat_rated,
    )
    FlowRow(
        modifier = Modifier.padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        parts.forEach { (value, label) ->
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(numbers.format(value), style = figure(17), color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = stringResource(label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun MonthCount(count: Int, modifier: Modifier = Modifier) {
    Text(
        text = pluralStringResource(R.plurals.memory_ledger_month_count, count, count),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** The cover's colours, read the way every Yoin card reads them. */
@Composable
private fun coverColors(url: String?): Pair<Color, Color> {
    val colors = rememberExpressiveBackdropColors(
        model = url,
        fallbackBaseColor = MaterialTheme.colorScheme.secondaryContainer,
        fallbackAccentColor = MaterialTheme.colorScheme.tertiaryContainer,
    )
    return colors.baseColor to colors.accentColor
}

private val Color.isDark: Boolean get() = (0.299f * red + 0.587f * green + 0.114f * blue) < 0.5f

// ── A: the timeline ────────────────────────────────────────────────────────────────────────────────────

/**
 * A: one column by month, newest first. An album is ONE entry a month: its cover beside the title and the
 * album line, the score and the day; under them the review in the serif, the songs scored, and the song
 * notes threaded on a line in the cover's colour. The grid stays above as the way to jump to a stretch.
 * Wider than a phone, the month moves to a column of its own on the start side.
 */
@Composable
internal fun LedgerProtoTimeline(ledger: ProtoLedger) {
    val state = ledger.state
    ProtoPage(
        state = state,
        maxWidth = 820.dp,
        header = {
            MemoryGridView(
                grid = state.grid,
                coverUrls = state.coverUrls,
                placement = MemoryGridPlacement.Page,
                modifier = Modifier.padding(top = 24.dp).widthIn(max = 640.dp),
            )
        },
    ) { wide ->
        ledger.months.forEach { month ->
            if (wide) {
                Row(Modifier.padding(top = 48.dp)) {
                    Column(Modifier.width(140.dp).padding(top = 4.dp)) {
                        Text(
                            text = monthName(month.month, state.today),
                            style = SerifTitle.copy(fontSize = 30.sp, lineHeight = 36.sp),
                        )
                        MonthCount(month.count, Modifier.padding(top = 4.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(36.dp)) {
                        TimelineMonthBody(month, state, wide = true)
                    }
                }
            } else {
                Row(
                    Modifier.padding(top = 44.dp, bottom = 20.dp, start = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = monthName(month.month, state.today),
                        style = SerifTitle.copy(fontSize = 28.sp, lineHeight = 34.sp),
                    )
                    MonthCount(month.count, Modifier.padding(bottom = 4.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(32.dp)) {
                    TimelineMonthBody(month, state, wide = false)
                }
            }
        }
    }
}

@Composable
private fun TimelineMonthBody(month: ProtoMonth, state: MemoryLedgerState, wide: Boolean) {
    month.albums.forEach { TimelineAlbumEntry(it, state, wide) }
    month.looseNotes.forEach { TimelineLooseNote(it, state, wide) }
    if (month.looseScores.isNotEmpty()) TimelineLooseScores(month.looseScores, state, wide)
}

@Composable
private fun TimelineAlbumEntry(memory: ProtoAlbumMemory, state: MemoryLedgerState, wide: Boolean) {
    val url = state.coverUrls[memory.album.key]
    val (base, _) = coverColors(url)
    val cover = if (wide) 120.dp else 92.dp
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ProtoCover(url, Modifier.size(cover), corner = 14.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ProtoTitle(memory, size = if (wide) 26 else 22)
                ProtoAlbumLine(memory)
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(Modifier.weight(1f)) {
                        memory.score?.let { ProtoScore(it, 24, stringResource(R.string.memory_ledger_album_score)) }
                    }
                    ProtoDay(memory.at, state, Modifier.padding(bottom = 4.dp))
                }
            }
        }
        memory.review?.let { ProtoReview(it, size = if (wide) 18 else 17, maxLines = 5) }
        if (memory.songs.isNotEmpty()) SongReceipt(memory.songs)
        memory.notes.forEach { note -> ThreadedNote(note, state, line = base) }
    }
}

/** A song note under its album: on a line in the cover's colour, so it reads as part of the same memory. */
@Composable
private fun ThreadedNote(note: MemoryLedgerEntry, state: MemoryLedgerState, line: Color) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            Modifier
                .padding(vertical = 4.dp)
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(line),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.memory_ledger_kind_song_note),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            NoteBody(note, state, textSize = 17)
        }
    }
}

@Composable
private fun TimelineLooseNote(note: MemoryLedgerEntry, state: MemoryLedgerState, wide: Boolean) {
    val cover = if (wide) 120.dp else 92.dp
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ProtoCover(null, Modifier.size(cover), corner = 14.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = note.trackTitle ?: stringResource(R.string.memory_ledger_unknown_song),
                    style = SerifTitle.copy(fontSize = if (wide) 26.sp else 22.sp, lineHeight = 28.sp),
                )
                Text(
                    text = stringResource(R.string.memory_ledger_unknown_album),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ProtoDay(note.at, state, Modifier.padding(top = 6.dp))
            }
        }
        ThreadedNote(note.copy(trackTitle = note.trackTitle), state, MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun TimelineLooseScores(scores: List<MemoryLedgerEntry>, state: MemoryLedgerState, wide: Boolean) {
    val cover = if (wide) 120.dp else 92.dp
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ProtoCover(null, Modifier.size(cover), corner = 14.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = copy("没认出专辑的歌", "Songs without an album"),
                    style = SerifTitle.copy(fontSize = if (wide) 26.sp else 22.sp, lineHeight = 28.sp),
                )
                Text(
                    text = stringResource(R.string.memory_ledger_kind_track_rating),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ProtoDay(scores.first().at, state, Modifier.padding(top = 6.dp))
            }
        }
        SongReceipt(scores.map { MemoryLedgerSongScore(it.trackTitle, it.score ?: 0f, it.at) }.sortedByDescending { it.score })
    }
}

// ── B: the magazine ────────────────────────────────────────────────────────────────────────────────────

/**
 * B: a card per album memory, its ground tinted from the cover. The day and the score head it like a
 * magazine's kicker; the title runs large in the serif beside the cover (on its Bun backdrop, as Home's
 * covers stand); the review is a pull quote on a rule in the cover's colour; the song notes sit inside as
 * cut-outs; the songs scored are small tonal pills. Two columns wider than a phone.
 */
@Composable
internal fun LedgerProtoMagazine(ledger: ProtoLedger) {
    val state = ledger.state
    ProtoPage(state = state, maxWidth = 980.dp) { wide ->
        ledger.months.forEach { month ->
            Row(
                Modifier.padding(top = 36.dp, bottom = 14.dp, start = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = monthName(month.month, state.today),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                )
                MonthCount(month.count, Modifier.padding(bottom = 2.dp))
            }
            val cards: List<Any> = month.albums + month.looseNotes +
                listOfNotNull(month.looseScores.takeIf { it.isNotEmpty() })
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    listOf(0, 1).forEach { lane ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            cards.filterIndexed { i, _ -> i % 2 == lane }.forEach { MagazineItem(it, state, wide) }
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { cards.forEach { MagazineItem(it, state, wide) } }
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
@Composable
private fun MagazineItem(item: Any, state: MemoryLedgerState, wide: Boolean) {
    when (item) {
        is ProtoAlbumMemory -> MagazineCard(item, state, wide)
        is MemoryLedgerEntry -> MagazineLooseNote(item, state)
        is List<*> -> MagazineLooseScores(item as List<MemoryLedgerEntry>, state)
    }
}

@Composable
private fun tintedGround(base: Color): Color {
    val surface = MaterialTheme.colorScheme.surfaceContainerLow
    val dark = MaterialTheme.colorScheme.surface.isDark
    return lerp(surface, base, if (dark) 0.22f else 0.14f)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MagazineCard(memory: ProtoAlbumMemory, state: MemoryLedgerState, wide: Boolean) {
    val url = state.coverUrls[memory.album.key]
    val (base, _) = coverColors(url)
    val ground = tintedGround(base)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(ground)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProtoDay(memory.at, state, Modifier.weight(1f))
                }
                ProtoTitle(memory, size = if (wide) 26 else 25, maxLines = 4)
                ProtoAlbumLine(memory, MaterialTheme.typography.bodyMedium)
            }
            Box(Modifier.width(if (wide) 112.dp else 104.dp)) {
                WidgetBackdropArtwork(
                    model = url,
                    kind = WidgetShapeKind.Album,
                    contentDescription = memory.album.name,
                    extractBackdropColors = true,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                )
            }
        }
        memory.score?.let {
            Row(verticalAlignment = Alignment.Bottom) {
                ProtoScore(it, 34, stringResource(R.string.memory_ledger_album_score))
            }
        }
        memory.review?.let { review ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(base))
                Box(Modifier.weight(1f)) { ProtoReview(review, size = 18, maxLines = 6) }
            }
        }
        if (memory.songs.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                memory.songs.forEach { song ->
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = song.title ?: stringResource(R.string.memory_ledger_unknown_song),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Text(ratingLabel(song.score).orEmpty(), style = figure(14))
                    }
                }
            }
        }
        memory.notes.forEach { note ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.memory_ledger_kind_song_note),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NoteBody(note, state, textSize = 17)
            }
        }
    }
}

@Composable
private fun MagazineLooseNote(note: MemoryLedgerEntry, state: MemoryLedgerState) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ProtoCover(null, Modifier.size(44.dp), corner = 10.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.memory_ledger_kind_song_note),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.memory_ledger_unknown_album),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
            }
            ProtoDay(note.at, state)
        }
        NoteBody(note, state, textSize = 18, showDay = false)
    }
}

@Composable
private fun MagazineLooseScores(scores: List<MemoryLedgerEntry>, state: MemoryLedgerState) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = copy("没认出专辑的歌", "Songs without an album"),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.weight(1f),
            )
            ProtoDay(scores.first().at, state)
        }
        SongReceipt(scores.map { MemoryLedgerSongScore(it.trackTitle, it.score ?: 0f, it.at) }.sortedByDescending { it.score })
    }
}

// ── C: the wall ────────────────────────────────────────────────────────────────────────────────────────

/**
 * C: the covers first. Each album memory stands as Home's covers do (the cover on its Bun backdrop in the
 * cover's colour), with the title in the serif under it, the album line, the score and the day, and one
 * excerpt (the newest note, else the review). Two a row on a phone, four on a tablet; the notes Yoin couldn't
 * place on an album close the month as a short list.
 */
@Composable
internal fun LedgerProtoWall(ledger: ProtoLedger) {
    val state = ledger.state
    ProtoPage(state = state, maxWidth = 1040.dp) { wide ->
        val columns = if (wide) 4 else 2
        ledger.months.forEach { month ->
            Row(
                Modifier.padding(top = 40.dp, bottom = 16.dp, start = 4.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = monthName(month.month, state.today),
                    style = SerifTitle.copy(fontSize = 26.sp, lineHeight = 32.sp),
                )
                MonthCount(month.count, Modifier.padding(bottom = 3.dp))
            }
            month.albums.chunked(columns).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (wide) 20.dp else 14.dp),
                ) {
                    row.forEach { memory -> Box(Modifier.weight(1f)) { WallTile(memory, state) } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            month.looseNotes.forEach { note -> WallLooseRow(note, state) }
            if (month.looseScores.isNotEmpty()) {
                Column(Modifier.padding(top = 4.dp, bottom = 12.dp)) {
                    Text(
                        text = copy("没认出专辑的歌", "Songs without an album"),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    SongReceipt(
                        month.looseScores.map { MemoryLedgerSongScore(it.trackTitle, it.score ?: 0f, it.at) }
                            .sortedByDescending { it.score },
                    )
                }
            }
        }
    }
}

@Composable
private fun WallTile(memory: ProtoAlbumMemory, state: MemoryLedgerState) {
    val url = state.coverUrls[memory.album.key]
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        WidgetBackdropArtwork(
            model = url,
            kind = WidgetShapeKind.Album,
            contentDescription = memory.album.name,
            extractBackdropColors = true,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
        )
        Spacer(Modifier.height(6.dp))
        ProtoTitle(memory, size = 18, maxLines = 2)
        ProtoAlbumLine(memory, MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f)) { memory.score?.let { ProtoScore(it, 20) } }
            ProtoDay(memory.at, state, Modifier.padding(bottom = 2.dp))
        }
        val excerpt = memory.notes.firstOrNull()?.text ?: memory.review
        if (excerpt != null) {
            Text(
                text = excerpt,
                style = TextStyle(fontFamily = YoinSerifTitle, fontSize = 14.sp, lineHeight = 21.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        val notes = memory.notes.size
        val scored = memory.songs.size
        val more = listOfNotNull(
            notes.takeIf { it > 0 }?.let { copy("$it 条笔记", if (it == 1) "1 note" else "$it notes") },
            scored.takeIf { it > 0 }?.let { copy("$it 首歌评分", "$it songs scored") },
        )
        if (more.isNotEmpty()) {
            Text(
                text = more.joinToString("  "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun WallLooseRow(note: MemoryLedgerEntry, state: MemoryLedgerState) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ProtoCover(null, Modifier.size(52.dp), corner = 10.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.memory_ledger_unknown_album),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            )
            Spacer(Modifier.height(4.dp))
            NoteBody(note, state, textSize = 16)
        }
    }
}
