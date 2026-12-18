package com.gpo.yoin.desktop.pages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.onClick
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.app.copyToClipboard
import com.gpo.yoin.desktop.app.inboxArchive
import com.gpo.yoin.desktop.app.inboxClearPicture
import com.gpo.yoin.desktop.app.inboxCopyPictureText
import com.gpo.yoin.desktop.app.inboxImageAddAll
import com.gpo.yoin.desktop.app.inboxImageCanPlay
import com.gpo.yoin.desktop.app.inboxImageConfirm
import com.gpo.yoin.desktop.app.inboxImagePlay
import com.gpo.yoin.desktop.app.inboxImageSave
import com.gpo.yoin.desktop.app.inboxImageSearch
import com.gpo.yoin.desktop.app.inboxImageStick
import com.gpo.yoin.desktop.app.inboxImageTearOff
import com.gpo.yoin.desktop.app.inboxLookAgain
import com.gpo.yoin.desktop.app.inboxOpenImageFile
import com.gpo.yoin.desktop.app.inboxReadPictures
import com.gpo.yoin.desktop.app.inboxRereadPicture
import com.gpo.yoin.desktop.app.inboxWebSearch
import com.gpo.yoin.desktop.app.inboxWordTiles
import com.gpo.yoin.desktop.app.readsPictures
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.InboxImageRecord
import com.gpo.yoin.desktop.data.InboxImageSongRecord
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.ArtworkUrls
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.image.CoverImages
import com.gpo.yoin.desktop.ported.component.BackdropArtwork
import com.gpo.yoin.desktop.ported.theme.YoinContainerShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.inbox_archive
import com.gpo.yoin.desktop.res.inbox_bigbang_all
import com.gpo.yoin.desktop.res.inbox_bigbang_characters
import com.gpo.yoin.desktop.res.inbox_bigbang_close
import com.gpo.yoin.desktop.res.inbox_bigbang_copy
import com.gpo.yoin.desktop.res.inbox_bigbang_empty
import com.gpo.yoin.desktop.res.inbox_bigbang_field
import com.gpo.yoin.desktop.res.inbox_bigbang_hint
import com.gpo.yoin.desktop.res.inbox_bigbang_none
import com.gpo.yoin.desktop.res.inbox_day_count
import com.gpo.yoin.desktop.res.inbox_day_pattern
import com.gpo.yoin.desktop.res.inbox_day_pattern_year
import com.gpo.yoin.desktop.res.inbox_day_today
import com.gpo.yoin.desktop.res.inbox_day_yesterday
import com.gpo.yoin.desktop.res.inbox_drop_body
import com.gpo.yoin.desktop.res.inbox_drop_release
import com.gpo.yoin.desktop.res.inbox_drop_title
import com.gpo.yoin.desktop.res.inbox_image_clear
import com.gpo.yoin.desktop.res.inbox_image_cleared_body
import com.gpo.yoin.desktop.res.inbox_image_confirm
import com.gpo.yoin.desktop.res.inbox_image_copy_text
import com.gpo.yoin.desktop.res.inbox_image_elsewhere
import com.gpo.yoin.desktop.res.inbox_image_empty_body
import com.gpo.yoin.desktop.res.inbox_image_failed_body
import com.gpo.yoin.desktop.res.inbox_image_found
import com.gpo.yoin.desktop.res.inbox_image_google_search
import com.gpo.yoin.desktop.res.inbox_image_look_again
import com.gpo.yoin.desktop.res.inbox_image_looking
import com.gpo.yoin.desktop.res.inbox_image_more_songs
import com.gpo.yoin.desktop.res.inbox_image_no_account
import com.gpo.yoin.desktop.res.inbox_image_no_text_body
import com.gpo.yoin.desktop.res.inbox_image_none_body
import com.gpo.yoin.desktop.res.inbox_image_open
import com.gpo.yoin.desktop.res.inbox_image_open_file
import com.gpo.yoin.desktop.res.inbox_image_photo
import com.gpo.yoin.desktop.res.inbox_image_privacy
import com.gpo.yoin.desktop.res.inbox_image_reading
import com.gpo.yoin.desktop.res.inbox_image_reread
import com.gpo.yoin.desktop.res.inbox_image_save
import com.gpo.yoin.desktop.res.inbox_image_saved
import com.gpo.yoin.desktop.res.inbox_image_screenshot
import com.gpo.yoin.desktop.res.inbox_image_search_hint
import com.gpo.yoin.desktop.res.inbox_image_search_none
import com.gpo.yoin.desktop.res.inbox_image_search_prompt
import com.gpo.yoin.desktop.res.inbox_image_search_this
import com.gpo.yoin.desktop.res.inbox_image_add_all
import com.gpo.yoin.desktop.res.inbox_image_section_found
import com.gpo.yoin.desktop.res.inbox_image_section_not_found
import com.gpo.yoin.desktop.res.inbox_image_section_review
import com.gpo.yoin.desktop.res.inbox_image_section_review_body
import com.gpo.yoin.desktop.res.inbox_image_tear_off
import com.gpo.yoin.desktop.res.inbox_image_tools_words
import com.gpo.yoin.desktop.res.inbox_piece_fold
import com.gpo.yoin.desktop.res.inbox_play
import com.gpo.yoin.desktop.res.page_more
import com.gpo.yoin.desktop.res.queue_clear
import com.gpo.yoin.desktop.shell.MenuAction
import com.gpo.yoin.desktop.shell.MenuHeader
import com.gpo.yoin.desktop.shell.MenuSpec
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.contextMenu
import com.gpo.yoin.desktop.shell.desktopClickable
import com.gpo.yoin.desktop.shell.popAnchor
import com.gpo.yoin.shared.inbox.image.ImageVerdict
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.shared.search.SearchFragment
import com.gpo.yoin.symbols.YoinSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/*
 * The Inbox as a scrapbook on desktop (YOI-97, the owner's pick B; Android `InboxScrapbook.kt`): each day a loose collage
 * under its header. Pieces lean a little and tuck a few dp under the one above, two in three are taped down; a song or an
 * album is a sticker (its cover on its shape, a small label with the title, the byline and its one key), a screenshot or
 * photo a print with the songs stuck on its corner. A click opens a piece in place (the full row with its accounts, or
 * the picture with its songs and its search); a hovered piece straightens and offers Archive, as the rows did. The
 * phone's pulls are the desktop's hover key and right-click menu.
 */

/** A day's pieces under its header: [key] the day (epoch day), newest day first, the list's order kept within. */
internal data class InboxDay(val key: Long, val entries: List<InboxEntryRecord>)

/** [entries] (newest first) grouped by the day they were listed, in [zone] (Android `inboxDays`). */
internal fun inboxDays(entries: List<InboxEntryRecord>, zone: ZoneId): List<InboxDay> {
    val days = LinkedHashMap<Long, MutableList<InboxEntryRecord>>()
    entries.forEach { e ->
        val day = Instant.ofEpochMilli(e.listedAt).atZone(zone).toLocalDate().toEpochDay()
        days.getOrPut(day) { mutableListOf() } += e
    }
    return days.map { (key, list) -> InboxDay(key, list) }
}

/** How a piece leans and sits: a small tilt either way, how far it tucks under the piece above, and whether it's taped. */
internal data class ScrapLean(val tilt: Float, val tuck: Dp, val tape: Boolean)

/** The same piece always leans the same way (by its id), within ±1.65° and a 10 dp tuck (Android `scrapLean`). */
internal fun scrapLean(id: String, first: Boolean): ScrapLean {
    val hash = id.hashCode()
    val tilt = ((abs(hash) % 7) - 3) * 0.55f
    val tuck = if (first) 0.dp else ((abs(hash / 7) % 3) * 5).dp
    val tape = abs(hash / 31) % 3 != 0
    return ScrapLean(tilt, tuck, tape)
}

/** Lanes at least [ScrapLaneMin] wide (Android's adaptive lanes on a tablet), two at the least. */
internal fun scrapLaneCount(width: Dp, gap: Dp = ScrapLaneGap): Int =
    (((width + gap) / (ScrapLaneMin + gap)).toInt()).coerceAtLeast(2)

/**
 * The lane each piece goes in (a staggered grid's rule): the next piece into the shortest lane so far, by its estimated
 * [heights]; ties go to the leftmost. Returns, per lane, the pieces' indexes in order.
 */
internal fun scrapLanes(heights: List<Float>, lanes: Int): List<List<Int>> {
    val out = List(lanes.coerceAtLeast(1)) { mutableListOf<Int>() }
    val filled = FloatArray(out.size)
    heights.forEachIndexed { i, h ->
        val lane = filled.indices.minBy { filled[it] }
        out[lane] += i
        filled[lane] += h
    }
    return out
}

/** A stretch of a day: pieces in lanes, or the one opened (it spans the day, as on the phone). */
internal sealed interface ScrapSegment {
    data class Lanes(val entries: List<InboxEntryRecord>) : ScrapSegment
    data class Opened(val entry: InboxEntryRecord) : ScrapSegment
}

/** A day cut around its opened piece: what comes before it in lanes, the opened one across, the rest in lanes. */
internal fun scrapSegments(entries: List<InboxEntryRecord>, openedId: String?): List<ScrapSegment> {
    val at = entries.indexOfFirst { it.id == openedId }
    if (at < 0) return listOf(ScrapSegment.Lanes(entries))
    return listOfNotNull(
        entries.subList(0, at).takeIf { it.isNotEmpty() }?.let { ScrapSegment.Lanes(it) },
        ScrapSegment.Opened(entries[at]),
        entries.subList(at + 1, entries.size).takeIf { it.isNotEmpty() }?.let { ScrapSegment.Lanes(it) },
    )
}

/** A piece's height in a lane [laneWidth] wide, for [scrapLanes]: a sticker's cover and label, a print's picture and caption. */
internal fun scrapHeight(e: InboxEntryRecord, laneWidth: Float): Float {
    val image = e.image
    return if (image != null) (laneWidth - 30f) * image.aspect + 68f else laneWidth * 0.86f + 116f
}

internal val ScrapLaneMin = 210.dp
internal val ScrapLaneGap = 4.dp

/** Room around a piece for its tape and stickers to stick out. */
private val PieceRoomTop = 12.dp
private val PieceRoomSide = 6.dp

/** 今天, 昨天, else the date short ("12月14日", "Dec 14"; with the year when it isn't this one). */
@Composable
internal fun inboxDayLabel(day: Long, now: Long, zone: ZoneId): String {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()
    return when (day) {
        today -> stringResource(Res.string.inbox_day_today)
        today - 1 -> stringResource(Res.string.inbox_day_yesterday)
        else -> {
            val date = LocalDate.ofEpochDay(day)
            val pattern = stringResource(
                if (date.year == LocalDate.ofEpochDay(today).year) Res.string.inbox_day_pattern else Res.string.inbox_day_pattern_year,
            )
            runCatching { DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(date) }.getOrElse { date.toString() }
        }
    }
}

/** A day's header: 今天 and how many things came in that day. */
@Composable
internal fun InboxDayHeader(label: String, count: Int, modifier: Modifier = Modifier) {
    Row(modifier.padding(start = 4.dp, top = 20.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
        Text(label, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(10.dp))
        Text(
            pluralStringResource(Res.plurals.inbox_day_count, count, count),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 3.dp),
        )
    }
}

/**
 * 什么都可以丢进来 (Android `InboxDropArea`): the drop area on top of the Inbox, a dashed panel the whole pane drops into.
 * [field] is the search / link field (the phone's 更多方式 sheet, inline here), then Paste, Pick pictures, Add an audio
 * file; [count] the free Inbox's "7/10". While something is dragged over the Inbox the outline goes solid.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InboxDropArea(
    dragging: Boolean,
    field: @Composable () -> Unit,
    keys: @Composable () -> Unit,
    count: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val ink = if (dragging) c.primary else c.outline.copy(alpha = 0.7f)
    Column(
        modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.Panel)
            .background(if (dragging) c.primaryContainer.copy(alpha = 0.45f) else Color.Transparent)
            .drawBehind {
                val stroke = 1.5.dp.toPx()
                val radius = YoinPanelRadius.toPx()
                drawRoundRect(
                    ink,
                    topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(radius),
                    style = Stroke(
                        stroke,
                        pathEffect = if (dragging) null else PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
                    ),
                )
            }
            .testTag(InboxTags.DROP)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(if (dragging) Res.string.inbox_drop_release else Res.string.inbox_drop_title),
                    style = MaterialTheme.typography.titleMedium, color = c.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(stringResource(Res.string.inbox_drop_body), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            count()
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            field()
            keys()
        }
    }
}

private val YoinPanelRadius = com.gpo.yoin.shared.tokens.YoinTokens.Shape.PANEL.dp

/** A strip of tape across a piece's top edge, in one of the scheme's soft containers (Android `ScrapTape`). */
@Composable
internal fun ScrapTape(seed: String, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val tapes = listOf(c.tertiaryContainer, c.primaryContainer, c.secondaryContainer)
    val color = tapes[abs(seed.hashCode()) % tapes.size]
    Box(
        modifier
            .size(width = 56.dp, height = 18.dp)
            .graphicsLayer { rotationZ = if (seed.hashCode() % 2 == 0) -4f else 3f }
            .background(color.copy(alpha = 0.82f), RoundedCornerShape(2.dp)),
    )
}

/** The paper a picture is printed on: white by day, a lifted grey at night rather than a black hole. */
@Composable
private fun paperColor(): Color = MaterialTheme.colorScheme.let { c ->
    if (c.surface.luminance() < 0.5f) c.surfaceContainerHigh else c.surfaceContainerLowest
}

/** The tilt a piece shows: its lean, straightened while hovered (the desktop's sign that it can be picked up). */
@Composable
private fun pieceTilt(lean: ScrapLean, hovered: Boolean): Float {
    val t by animateFloatAsState(if (hovered) 0f else lean.tilt, YoinMotion.morphSpec())
    return t
}

/** The hover Archive key on a piece's corner (the phone's pull to the end). */
@Composable
private fun PieceArchiveKey(app: YoinApp, e: InboxEntryRecord, shown: Boolean, modifier: Modifier) {
    AnimatedVisibility(shown, modifier, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            RoundKey(YoinSymbols.Check, stringResource(Res.string.inbox_archive), { app.inboxArchive(e.id) }, Modifier.testTag(InboxTags.archive(e.id)), size = 32.dp, iconSize = 16.dp)
        }
    }
}

/**
 * A song, album, playlist or link as a sticker (Android `InboxSongSticker`): its cover on its own shape, a small label
 * under it with the title, the byline, where and when it came, and the entry's one key. A click anywhere opens it (#620:
 * a cover opens, it never plays; the one key and the menu play).
 */
@Composable
internal fun InboxSongSticker(app: YoinApp, e: InboxEntryRecord, lean: ScrapLean, onOpen: () -> Unit, menu: (androidx.compose.ui.geometry.Offset) -> MenuSpec?) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val tilt = pieceTilt(lean, hovered)
    val title = displayTitle(e)
    Box(
        Modifier.fillMaxWidth().offset(y = -lean.tuck).testTag(InboxTags.row(e.id)).hoverable(source)
            .contextMenu({ app.openMenu(it) }, menu)
            .padding(start = PieceRoomSide, end = PieceRoomSide, top = PieceRoomTop, bottom = 8.dp)
            .graphicsLayer { rotationZ = tilt },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            BoxWithConstraints(
                Modifier.fillMaxWidth(0.86f).aspectRatio(1f).testTag(InboxTags.expand(e.id))
                    .desktopClickable(indication = null, onClickLabel = title, onClick = onOpen),
            ) {
                BackdropArtwork(inboxCover(app, e), kindOf(e), size = maxWidth)
            }
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHigh)
                    .desktopClickable(indication = null, onClick = onOpen)
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 8.dp))
                val (first, second) = inboxByline(e)
                Text(
                    listOfNotNull(first.takeIf(String::isNotBlank), second?.takeIf(String::isNotBlank)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
                    Box(Modifier.weight(1f)) { InboxMarkLine(app, e) }
                    InboxPrimaryAction(app, e, size = 36.dp)
                }
            }
        }
        if (lean.tape) ScrapTape(e.id, Modifier.align(Alignment.TopCenter).offset(y = (-10).dp))
        PieceArchiveKey(app, e, hovered, Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-6).dp))
    }
}

/**
 * A screenshot or photo, taped down (Android `InboxImagePiece`): the picture (a long screenshot shows its top), its songs
 * stuck on the corner (two, then "+n"), and a quiet caption (what it is, when it came, its songs or Search for its songs).
 * A photo sits like a Polaroid. A click opens it.
 */
@Composable
internal fun InboxImagePiece(
    app: YoinApp,
    e: InboxEntryRecord,
    image: InboxImageRecord,
    lean: ScrapLean,
    onOpen: () -> Unit,
    menu: (androidx.compose.ui.geometry.Offset) -> MenuSpec?,
    snippet: SearchFragment? = null,
) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val tilt = pieceTilt(lean, hovered)
    val polaroid = !image.screenshot
    val name = imageName(image)
    Box(
        Modifier.fillMaxWidth().offset(y = -lean.tuck).testTag(InboxTags.row(e.id)).hoverable(source)
            .contextMenu({ app.openMenu(it) }, menu)
            .padding(start = PieceRoomSide, end = PieceRoomSide + 4.dp, top = PieceRoomTop, bottom = 8.dp)
            .graphicsLayer { rotationZ = tilt },
    ) {
        Column(
            Modifier.fillMaxWidth().testTag(InboxTags.expand(e.id))
                .desktopClickable(indication = null, onClickLabel = stringResource(Res.string.inbox_image_open), onClick = onOpen)
                .background(paperColor(), RoundedCornerShape(4.dp))
                .border(0.5.dp, c.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                .padding(start = 7.dp, end = 7.dp, top = 7.dp, bottom = if (polaroid) 14.dp else 8.dp),
        ) {
            InboxPicture(
                image.fileUrl, name,
                Modifier.fillMaxWidth().aspectRatio(1f / image.aspect).clip(RoundedCornerShape(2.dp)),
            )
            Spacer(Modifier.height(if (polaroid) 10.dp else 7.dp))
            ImageCaption(app, e, image, name)
            if (snippet != null) ImageSnippet(snippet)
        }
        if (lean.tape) ScrapTape(e.id, Modifier.align(Alignment.TopCenter).offset(y = (-10).dp))
        if (image.stuck.isNotEmpty()) ImageStickers(app, image, Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-8).dp))
        PieceArchiveKey(app, e, hovered, Modifier.align(Alignment.TopStart).offset(x = (-4).dp, y = (-6).dp))
    }
}

/** "Screenshot", "Photo" (Android `imageName`; the desktop doesn't know the app a picture came from). */
@Composable
internal fun imageName(image: InboxImageRecord): String =
    stringResource(if (image.screenshot) Res.string.inbox_image_screenshot else Res.string.inbox_image_photo)

@Composable
private fun ImageCaption(app: YoinApp, e: InboxEntryRecord, image: InboxImageRecord, name: String) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 2.dp)) {
        Icon(if (image.screenshot) YoinSymbols.Smartphone else YoinSymbols.Image, null, Modifier.size(14.dp), tint = c.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Text(name, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(6.dp))
        Text(inboxAge(e.listedAt, app.clock()), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant.copy(alpha = 0.75f), maxLines = 1)
    }
    val stuck = image.stuck.size
    val toCheck = image.songs.count { it.verdict == ImageVerdict.Review && !it.dismissed }
    val found = stuck > 0
    Text(
        when {
            e.id in app.inboxReadingIds -> stringResource(Res.string.inbox_image_reading)
            e.id in app.inboxLookingIds -> stringResource(Res.string.inbox_image_looking)
            found -> pluralStringResource(Res.plurals.inbox_image_found, stuck, stuck)
            toCheck > 0 -> stringResource(Res.string.inbox_image_section_review)
            else -> stringResource(Res.string.inbox_image_search_prompt)
        },
        style = MaterialTheme.typography.labelSmall,
        color = if (found || toCheck > 0) c.primary else c.onSurfaceVariant.copy(alpha = 0.75f),
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 2.dp, top = 2.dp),
    )
}

/** Under a picture the search found by its words: the line that holds them, the words lit (Android `ImageSnippet`). */
@Composable
private fun ImageSnippet(snippet: SearchFragment) {
    val c = MaterialTheme.colorScheme
    val text = remember(snippet, c) {
        buildAnnotatedString {
            append(snippet.text)
            val hit = snippet.highlight
            if (!hit.isEmpty() && hit.last < snippet.text.length) {
                addStyle(SpanStyle(color = c.onTertiaryContainer, background = c.tertiaryContainer, fontWeight = FontWeight.SemiBold), hit.first, hit.last + 1)
            }
        }
    }
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(start = 2.dp, top = 6.dp)) {
        Icon(YoinSymbols.Article, null, Modifier.padding(top = 1.dp).size(14.dp), tint = c.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The cover of a song stuck on a picture: its account's when that's the one in use, else a public one. */
@Composable
internal fun imageSongCover(app: YoinApp, song: InboxImageSongRecord, px: Int = 160): String? {
    val lib = app.library.value
    val active = app.store.data.collectAsState().value.activeAccount?.id
    return when {
        song.coverRef == null -> null
        song.accountId == active && lib != null -> lib.coverUrl(song.coverRef, px)
        else -> ArtworkUrls.asUrl(song.coverRef, px)
    }
}

/** The songs stuck on a picture's corner: two at most, then "+n" (Android `ImageStickers`). */
@Composable
private fun ImageStickers(app: YoinApp, image: InboxImageRecord, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val stuck = image.stuck
    val shown = stuck.takeLast(MAX_STICKERS).reversed()
    val more = stuck.size - shown.size
    Row(modifier, horizontalArrangement = Arrangement.spacedBy((-14).dp), verticalAlignment = Alignment.CenterVertically) {
        shown.forEachIndexed { i, song ->
            Box(
                Modifier.size(44.dp).graphicsLayer { rotationZ = if (i % 2 == 0) 6f else -5f }
                    .border(2.dp, paperColor(), CircleShape).padding(2.dp),
            ) {
                CoverImage(imageSongCover(app, song), Modifier.fillMaxSize(), CircleShape, requestSize = 44.dp, contentDescription = song.title)
            }
        }
        if (more > 0) {
            Box(Modifier.size(28.dp).background(c.primary, CircleShape), contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.inbox_image_more_songs, more), style = MaterialTheme.typography.labelSmall, color = c.onPrimary, textAlign = TextAlign.Center)
            }
        }
    }
}

private const val MAX_STICKERS = 2

/** A kept picture from Yoin's folder, cropped to [modifier]'s box from its top ([alignment]). */
@Composable
internal fun InboxPicture(fileUrl: String, contentDescription: String?, modifier: Modifier, alignment: Alignment = Alignment.TopCenter) {
    var bitmap by remember(fileUrl) { mutableStateOf<ImageBitmap?>(CoverImages.cached(fileUrl, PICTURE_PX)) }
    LaunchedEffect(fileUrl) { if (bitmap == null) bitmap = CoverImages.load(fileUrl, PICTURE_PX) }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b == null) {
            Icon(YoinSymbols.Image, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
        } else {
            Image(b, contentDescription, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = alignment)
        }
    }
}

private const val PICTURE_PX = 1024

/**
 * An opened picture (Android's picture page, in place here, spanning the day): the picture large; on a Mac the words read
 * off it (Vision, on this Mac) and the songs they name, as on the phone — Songs in it (play, save to the library, ✕ Not
 * this one with Undo), Check these (That's it, ✕), Not found (Search for it) — and Pick words (选词) over the words read.
 * Then the search: the account in use's songs in place ("That's it" sticks one on the picture), Search Google, Library
 * search. ⋯ has Open picture file, Copy text, Read again, Clear what was read, Look again and Archive. Off the Mac there's
 * no reader: the search is the way.
 */
@Composable
internal fun InboxPicturePanel(app: YoinApp, e: InboxEntryRecord, image: InboxImageRecord, onFold: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val name = imageName(image)
    // The search's words, which Pick words and a name not found fill in too.
    val search = remember(e.id) { PictureSearchState() }
    var picking by remember(e.id) { mutableStateOf(false) }
    val reading = e.id in app.inboxReadingIds || (app.readsPictures && image.textState == null)
    val looking = e.id in app.inboxLookingIds
    LaunchedEffect(e.id) { app.inboxReadPictures() }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = PieceRoomSide, vertical = 10.dp).testTag(InboxTags.row(e.id))
            .clip(YoinContainerShapes.Card).background(c.surfaceContainerLow).padding(16.dp),
    ) {
        Column(
            Modifier.width(320.dp)
                .background(paperColor(), RoundedCornerShape(4.dp))
                .border(0.5.dp, c.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                .padding(8.dp),
        ) {
            val tall = if (image.width > 0 && image.height > 0) (image.height.toFloat() / image.width).coerceIn(0.5f, 1.7f) else 1f
            InboxPicture(image.fileUrl, name, Modifier.fillMaxWidth().aspectRatio(1f / tall).clip(RoundedCornerShape(2.dp)))
        }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            PictureHeader(app, e, image, name, onFold)
            PictureStatus(app, e, image, reading, looking)
            val stuck = image.stuck
            val review = image.songs.filter { it.verdict == ImageVerdict.Review && !it.dismissed }
            val notFound = image.songs.filter { it.verdict == ImageVerdict.NotFound && !it.dismissed }
            Row(verticalAlignment = Alignment.Bottom) {
                Box(Modifier.weight(1f)) { PictureSection(stringResource(Res.string.inbox_image_section_found)) }
                // 全部收进歌单 (YOI-97): only with songs found, and where the account in use's playlists take songs. As tall
                // as the title's line (40), so its coming never moves the rows below.
                if (stuck.isNotEmpty() && app.playlistWritesHere) {
                    val subtitle = pluralStringResource(Res.plurals.inbox_image_found, stuck.size, stuck.size)
                    TonalPill(
                        stringResource(Res.string.inbox_image_add_all), YoinSymbols.Playlist,
                        Modifier.popAnchor(app, Anchors.INBOX_PICTURE_ADD_ALL).testTag(InboxTags.pictureAddAll(e.id)),
                    ) { app.inboxImageAddAll(e, name, subtitle, Anchors.INBOX_PICTURE_ADD_ALL) }
                }
            }
            if (stuck.isEmpty()) PictureNote(pictureEmptyNote(app, image, reading || looking))
            stuck.forEach { song -> PictureSongRow(app, e, song) }
            if (review.isNotEmpty()) {
                PictureSection(stringResource(Res.string.inbox_image_section_review))
                PictureNote(stringResource(Res.string.inbox_image_section_review_body))
                review.forEach { song -> PictureSongRow(app, e, song) }
            }
            if (notFound.isNotEmpty()) {
                PictureSection(stringResource(Res.string.inbox_image_section_not_found))
                notFound.forEach { song -> PictureUnfoundRow(e, song) { search.ask(song.query) } }
            }
            if (image.textState == InboxImageRecord.TEXT_READ) {
                Row(Modifier.padding(top = 14.dp)) {
                    TonalPill(
                        stringResource(Res.string.inbox_image_tools_words), YoinSymbols.Article,
                        Modifier.testTag(InboxTags.pictureWords(e.id)),
                        container = if (picking) c.secondaryContainer else c.surfaceContainerHigh,
                        content = if (picking) c.onSecondaryContainer else c.onSurface,
                    ) { picking = !picking }
                }
                if (picking) PickWords(app, e, search, onClose = { picking = false })
            }
            // While picking words, the picker's field and ways out stand in for the search's (one field, as on the phone).
            PictureSearch(app, e, image, search, field = !(picking && image.textState == InboxImageRecord.TEXT_READ))
        }
    }
}

/** The opened picture's name, age, ⋯ (the picture's file, the words read, Archive) and Fold. */
@Composable
private fun PictureHeader(app: YoinApp, e: InboxEntryRecord, image: InboxImageRecord, name: String, onFold: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (image.screenshot) YoinSymbols.Smartphone else YoinSymbols.Image, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
        Text(name, style = MaterialTheme.typography.titleMedium, color = c.onSurface, modifier = Modifier.padding(start = 8.dp))
        Text(
            inboxAge(e.listedAt, app.clock()), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
            modifier = Modifier.padding(start = 10.dp).weight(1f),
        )
        val moreLabel = stringResource(Res.string.page_more)
        val openFile = stringResource(Res.string.inbox_image_open_file)
        val copyText = stringResource(Res.string.inbox_image_copy_text)
        val reread = stringResource(Res.string.inbox_image_reread)
        val clear = stringResource(Res.string.inbox_image_clear)
        val lookAgain = stringResource(Res.string.inbox_image_look_again)
        val archive = stringResource(Res.string.inbox_archive)
        RoundKey(
            YoinSymbols.MoreHorizontal, moreLabel,
            {
                val at = app.anchors[Anchors.INBOX_PICTURE_MORE]?.bottomRight ?: androidx.compose.ui.geometry.Offset.Zero
                val read = image.textState == InboxImageRecord.TEXT_READ
                val words = buildList {
                    if (read) add(MenuAction(YoinSymbols.Copy, copyText) { app.inboxCopyPictureText(e) })
                    if (app.readsPictures) add(MenuAction(YoinSymbols.Refresh, reread) { app.inboxRereadPicture(e.id) })
                    if (app.readsPictures && image.textState != null && image.textState != InboxImageRecord.TEXT_CLEARED) {
                        add(MenuAction(YoinSymbols.DeleteSweep, clear) { app.inboxClearPicture(e.id) })
                    }
                    if (read && image.songsChecked) add(MenuAction(YoinSymbols.Search, lookAgain) { app.inboxLookAgain(e.id) })
                }
                app.openMenu(
                    MenuSpec(
                        at, null,
                        listOfNotNull(
                            listOf(MenuAction(YoinSymbols.Launch, openFile) { app.inboxOpenImageFile(e) }),
                            words.takeIf { it.isNotEmpty() },
                            listOf(MenuAction(YoinSymbols.Check, archive) { app.inboxArchive(e.id) }),
                        ),
                        anchor = Anchors.INBOX_PICTURE_MORE,
                    ),
                )
            },
            Modifier.popAnchor(app, Anchors.INBOX_PICTURE_MORE).testTag(InboxTags.pictureMore(e.id)),
            selected = app.menu?.anchor == Anchors.INBOX_PICTURE_MORE, size = 36.dp, iconSize = 18.dp,
        )
        RoundKey(YoinSymbols.ChevronUp, stringResource(Res.string.inbox_piece_fold), onFold, Modifier.testTag(InboxTags.expand(e.id)), selected = true, size = 36.dp, iconSize = 18.dp)
    }
}

/** Reading the words / Looking for songs while it works, then (on a Mac) where the words were read. */
@Composable
private fun PictureStatus(app: YoinApp, e: InboxEntryRecord, image: InboxImageRecord, reading: Boolean, looking: Boolean) {
    if (!app.readsPictures) return
    val c = MaterialTheme.colorScheme
    Row(Modifier.padding(top = 6.dp).testTag(InboxTags.pictureStatus(e.id)), verticalAlignment = Alignment.CenterVertically) {
        if (reading || looking) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        } else {
            Icon(YoinSymbols.Lock, null, Modifier.size(14.dp), tint = c.onSurfaceVariant)
        }
        Text(
            stringResource(
                when {
                    reading -> Res.string.inbox_image_reading
                    looking -> Res.string.inbox_image_looking
                    else -> Res.string.inbox_image_privacy
                },
            ),
            style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** Why there are no songs yet: still working, no words, not read, cleared, no names in the words, or search for them. */
@Composable
private fun pictureEmptyNote(app: YoinApp, image: InboxImageRecord, working: Boolean): String = stringResource(
    when {
        !app.readsPictures -> Res.string.inbox_image_empty_body
        working -> Res.string.inbox_image_looking
        image.textState == InboxImageRecord.TEXT_NONE -> Res.string.inbox_image_no_text_body
        image.textState == InboxImageRecord.TEXT_FAILED -> Res.string.inbox_image_failed_body
        image.textState == InboxImageRecord.TEXT_CLEARED -> Res.string.inbox_image_cleared_body
        image.songsChecked && image.songs.none { it.verdict != ImageVerdict.Found } -> Res.string.inbox_image_none_body
        else -> Res.string.inbox_image_empty_body
    },
)

@Composable
private fun PictureSection(title: String) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
}

@Composable
private fun PictureNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
}

/**
 * A song on an opened picture. Found: Play (found in the account in use), Save to library (a tick once saved), Not this
 * one. To check: That's it, Not this one.
 */
@Composable
private fun PictureSongRow(app: YoinApp, e: InboxEntryRecord, song: InboxImageSongRecord) {
    val c = MaterialTheme.colorScheme
    val review = song.verdict == ImageVerdict.Review
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(InboxTags.pictureSong(e.id, song.key)), verticalAlignment = Alignment.CenterVertically) {
        CoverImage(imageSongCover(app, song, 160), Modifier.size(40.dp), CircleShape, requestSize = 40.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title, style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(song.artist.takeIf(String::isNotBlank), song.album).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (app.inboxImageCanPlay(song)) {
            RoundKey(YoinSymbols.PlayArrow, stringResource(Res.string.inbox_play), { app.inboxImagePlay(song) }, Modifier.testTag(InboxTags.picturePlay(e.id, song.key)), size = 36.dp, iconSize = 18.dp)
        }
        when {
            review -> TonalPill(stringResource(Res.string.inbox_image_confirm), YoinSymbols.Check, Modifier.padding(horizontal = 4.dp).testTag(InboxTags.pictureConfirm(e.id, song.key))) {
                app.inboxImageConfirm(e.id, song.key)
            }
            song.saved -> Icon(YoinSymbols.LibraryAdded, stringResource(Res.string.inbox_image_saved), Modifier.padding(horizontal = 9.dp).size(18.dp), tint = c.primary)
            else -> RoundKey(YoinSymbols.LibraryAdd, stringResource(Res.string.inbox_image_save), { app.inboxImageSave(e.id, song.key) }, Modifier.testTag(InboxTags.pictureSave(e.id, song.key)), size = 36.dp, iconSize = 18.dp)
        }
        RoundKey(YoinSymbols.Close, stringResource(Res.string.inbox_image_tear_off), { app.inboxImageTearOff(e.id, song.key) }, Modifier.testTag(InboxTags.pictureTear(e.id, song.key)), size = 36.dp, iconSize = 18.dp)
    }
}

/** A name read but not found in any account: the words, and Search for it (into the picture's search). */
@Composable
private fun PictureUnfoundRow(e: InboxEntryRecord, song: InboxImageSongRecord, onSearch: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(YoinSymbols.Search, null, Modifier.padding(horizontal = 11.dp).size(18.dp), tint = c.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(song.candidateTitle.orEmpty(), style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            song.candidateArtist?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        TonalPill(stringResource(Res.string.inbox_image_search_this), YoinSymbols.Search, Modifier.testTag(InboxTags.pictureFind(e.id, song.key)), container = c.surfaceContainerHigh, content = c.onSurface, onClick = onSearch)
    }
}

/**
 * 选词 (Android's 大爆炸): the words read off the picture as tiles, cut by this computer's word breaker (macOS's on a
 * Mac, ICU underneath as on Android). A click picks a word, Shift-click every word from the last one picked (the phone's
 * slide across them); One by one splits Chinese and Japanese into characters. The picked words join into the field as
 * the phone joins them; that field is the picture's search field while the picker is open (the phone's picker stands in
 * for its search dock), so Search, Search Google and Library search all take what it holds.
 */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PickWords(app: YoinApp, e: InboxEntryRecord, search: PictureSearchState, onClose: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var characters by remember(e.id) { mutableStateOf(false) }
    val text = e.image?.text.orEmpty()
    val tiles = remember(e.id, text, characters) { app.inboxWordTiles(e, characters) }
    var picked by remember(tiles) { mutableStateOf(emptySet<Int>()) }
    var last by remember(tiles) { mutableStateOf<Int?>(null) }
    val query = search.query
    fun pick(next: Set<Int>) {
        picked = next
        search.query = WordTiles.join(text, tiles, next)
    }
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainer).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.inbox_bigbang_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
            RoundKey(YoinSymbols.Close, stringResource(Res.string.inbox_bigbang_close), onClose, size = 32.dp, iconSize = 16.dp)
        }
        if (tiles.isEmpty()) {
            PictureNote(stringResource(Res.string.inbox_bigbang_empty))
            return@Column
        }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tiles.forEach { tile ->
                val on = tile.index in picked
                Box(
                    Modifier.testTag(InboxTags.tile(e.id, tile.index))
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (on) c.primary else c.surfaceContainerHigh)
                        .onClick(keyboardModifiers = { isShiftPressed }) {
                            val from = last
                            if (from == null) pick(picked + tile.index) else pick(picked + WordTiles.range(from, tile.index))
                            last = tile.index
                        }
                        .onClick(keyboardModifiers = { !isShiftPressed }) {
                            pick(if (on) picked - tile.index else picked + tile.index)
                            last = tile.index
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(tile.text, style = MaterialTheme.typography.bodyMedium, color = if (on) c.onPrimary else c.onSurface)
                }
            }
        }
        FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TonalPill(
                stringResource(Res.string.inbox_bigbang_characters), null, Modifier.testTag(InboxTags.tilesCharacters(e.id)),
                container = if (characters) c.secondaryContainer else c.surfaceContainerHigh,
                content = if (characters) c.onSecondaryContainer else c.onSurface,
            ) {
                characters = !characters
                search.query = ""
            }
            val all = tiles.map { it.index }.toSet()
            TonalPill(stringResource(if (picked.containsAll(all)) Res.string.inbox_bigbang_none else Res.string.inbox_bigbang_all), null, container = c.surfaceContainerHigh, content = c.onSurface) {
                pick(if (picked.containsAll(all)) emptySet() else all)
            }
            TonalPill(stringResource(Res.string.inbox_bigbang_copy), YoinSymbols.Copy, container = c.surfaceContainerHigh, content = c.onSurface) {
                if (query.isNotBlank()) copyToClipboard(query)
            }
        }
        Row(
            Modifier.padding(top = 10.dp).fillMaxWidth().height(44.dp).clip(YoinShapeTokens.Full).background(c.surfaceContainerHigh).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(stringResource(Res.string.inbox_bigbang_field), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1)
                BasicTextField(
                    query, { search.query = it }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
                    cursorBrush = SolidColor(c.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search.ask(query) }, onDone = { search.ask(query) }),
                    modifier = Modifier.fillMaxWidth().testTag(InboxTags.tilesField(e.id)).onFocusChanged { app.typing = it.isFocused },
                )
            }
            RoundKey(YoinSymbols.Search, stringResource(Res.string.inbox_image_search_hint), { if (query.isNotBlank()) search.ask(query) }, Modifier.testTag(InboxTags.tilesSearch(e.id)), size = 36.dp, iconSize = 18.dp)
        }
        SearchElsewhere(app, e, query)
    }
}

/** The picture's search field and what it has been asked: Pick words and a name not found ask it too. */
@Stable
private class PictureSearchState {
    var query by mutableStateOf("")
    var asked by mutableStateOf("")

    fun ask(words: String) {
        query = words.trim()
        asked = words.trim()
    }
}

/**
 * An opened picture's search (the phone's light field and 选词's two ways out): the account in use's songs in place, each
 * with That's it; Search Google; Library search.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PictureSearch(app: YoinApp, e: InboxEntryRecord, image: InboxImageRecord, state: PictureSearchState, field: Boolean = true) {
    val c = MaterialTheme.colorScheme
    val query = state.query
    val asked = state.asked
    val hasAccount = app.library.value != null
    val hits by produceState<List<TrackItem>?>(null, asked, app.library.value) {
        value = null
        if (asked.isBlank()) return@produceState
        value = app.inboxImageSearch(asked) ?: emptyList()
    }
    if (field) {
        PictureSearchField(app, e, state)
        SearchElsewhere(app, e, query)
    }
    if (!hasAccount) {
        Text(stringResource(Res.string.inbox_image_no_account), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
        return
    }
    if (asked.isBlank()) return
    PictureSearchHits(app, e, image, hits)
}

@Composable
private fun PictureSearchField(app: YoinApp, e: InboxEntryRecord, state: PictureSearchState) {
    val c = MaterialTheme.colorScheme
    val query = state.query
    Row(
        Modifier.padding(top = 16.dp).fillMaxWidth().height(44.dp).clip(YoinShapeTokens.Full).background(c.surfaceContainerHigh).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(YoinSymbols.Search, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
        Box(Modifier.padding(start = 10.dp).weight(1f)) {
            if (query.isEmpty()) Text(stringResource(Res.string.inbox_image_search_hint), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1)
            BasicTextField(
                query, { state.query = it }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { state.ask(query) }, onDone = { state.ask(query) }),
                modifier = Modifier.fillMaxWidth().testTag(InboxTags.pictureField(e.id)).onFocusChanged { app.typing = it.isFocused },
            )
        }
        if (query.isNotEmpty()) RoundKey(YoinSymbols.Close, stringResource(Res.string.queue_clear), { state.ask("") }, size = 28.dp, iconSize = 16.dp)
        RoundKey(YoinSymbols.Search, stringResource(Res.string.inbox_image_search_hint), { state.ask(query) }, Modifier.testTag(InboxTags.pictureSearch(e.id)), size = 36.dp, iconSize = 18.dp)
    }
}

/** The search's two ways out of the app: Search Google, Library search. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchElsewhere(app: YoinApp, e: InboxEntryRecord, query: String) {
    val c = MaterialTheme.colorScheme
    FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TonalPill(stringResource(Res.string.inbox_image_google_search), YoinSymbols.Launch, Modifier.testTag(InboxTags.pictureGoogle(e.id)), container = c.surfaceContainerHigh, content = c.onSurface) {
            app.inboxWebSearch(query)
        }
        TonalPill(stringResource(Res.string.inbox_image_elsewhere), YoinSymbols.Search, Modifier.testTag(InboxTags.pictureLibrary(e.id)), container = c.surfaceContainerHigh, content = c.onSurface) {
            if (query.isNotBlank()) app.nav.go(Route.Search(query.trim()))
        }
    }
}

/** What the search found in the account in use, each with That's it (a tick once it's on the picture). */
@Composable
private fun PictureSearchHits(app: YoinApp, e: InboxEntryRecord, image: InboxImageRecord, hits: List<TrackItem>?) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainer).padding(8.dp)) {
        val list = hits
        when {
            list == null -> Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            list.isEmpty() -> Text(stringResource(Res.string.inbox_image_search_none), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(12.dp))
            else -> list.forEachIndexed { i, hit ->
                val active = app.store.data.value.activeAccount?.id
                val stuck = image.stuck.any { it.mediaId == hit.track.id && it.accountId == active }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BackdropArtwork(app.library.value?.coverUrl(hit.coverRef, 160), ItemKind.SONG, size = 40.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(hit.track.title, style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(hit.track.artist, hit.track.album).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (stuck) {
                        Icon(YoinSymbols.Check, null, Modifier.padding(horizontal = 12.dp).size(18.dp), tint = c.primary)
                    } else {
                        TonalPill(stringResource(Res.string.inbox_image_confirm), YoinSymbols.Check, Modifier.testTag(InboxTags.pictureStick(e.id, i))) {
                            app.inboxImageStick(e.id, hit)
                        }
                    }
                }
            }
        }
    }
}
