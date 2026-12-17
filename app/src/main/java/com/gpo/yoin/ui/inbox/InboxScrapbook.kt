package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import coil3.compose.AsyncImage
import com.gpo.yoin.shared.search.SearchFragment
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.dashedOutline
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.tips.demoTarget
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs

/*
 * The Inbox as a scrapbook (YOI-97, owner's pick B): each day a loose collage. Pieces lean a little and overlap
 * the one above by a few dp, some are taped down, and a song found in a screenshot is stuck on its corner like a
 * sticker. The way in is the drop area on top. Everything still taps (a piece opens; its cover plays; its one
 * button adds), and still pulls (to the start: 加入资料库; to the end: 归档), as the rows did.
 */

/** A day's pieces under its header: [key] the day (epoch day), newest day first, the list's order kept within. */
internal data class InboxDay(val key: Long, val rows: List<InboxRowUi>)

/** [rows] (newest first) grouped by the day they were listed, in [zone]. */
internal fun inboxDays(rows: List<InboxRowUi>, zone: ZoneId = ZoneId.systemDefault()): List<InboxDay> {
    val days = LinkedHashMap<Long, MutableList<InboxRowUi>>()
    rows.forEach { row ->
        val day = Instant.ofEpochMilli(row.listedAt).atZone(zone).toLocalDate().toEpochDay()
        days.getOrPut(day) { mutableListOf() } += row
    }
    return days.map { (key, list) -> InboxDay(key, list) }
}

/** 今天, 昨天, else the date as the locale writes it short ("12月14日", "Dec 14"). */
@Composable
internal fun dayLabel(day: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()
    return when (day) {
        today -> stringResource(R.string.inbox_day_today)
        today - 1 -> stringResource(R.string.inbox_day_yesterday)
        else -> {
            val date = LocalDate.ofEpochDay(day)
            val locale = LocalLocale.current.platformLocale
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(
                locale,
                if (date.year == LocalDate.ofEpochDay(today).year) "MMMd" else "yMMMd",
            )
            runCatching { DateTimeFormatter.ofPattern(pattern, locale).format(date) }
                .getOrElse { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(date) }
        }
    }
}

/** How a piece leans and sits: a small tilt either way, and how far it tucks under the piece above. */
internal data class ScrapLean(val tilt: Float, val tuck: Dp, val tape: Boolean)

/** The same piece always leans the same way (by its id), within ±1.6° and a 10 dp tuck: readable, never messy. */
internal fun scrapLean(id: String, first: Boolean): ScrapLean {
    val hash = id.hashCode()
    val tilt = ((abs(hash) % 7) - 3) * 0.55f
    val tuck = if (first) 0.dp else ((abs(hash / 7) % 3) * 5).dp
    val tape = abs(hash / 31) % 3 != 0
    return ScrapLean(tilt, tuck, tape)
}

/** A quiet press: the piece squeezes a little, no ripple, no shadow. */
internal fun Modifier.squeezeClick(label: String? = null, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    this
        .elasticPress(source)
        .noRippleClickable(source, onClickLabel = label, onClick = onClick)
}

/**
 * 什么都可以丢进来: the drop area on top of the Inbox, in place of the old "+". 粘贴 takes what the clipboard
 * holds (a picture, else a link or text, into the sheet's paste), 选图片 the photo picker, 听歌识曲 the sheet's
 * listen, and 更多方式 the whole sheet (scan, search, a link typed in).
 */
@Composable
internal fun InboxDropArea(
    onPaste: () -> Unit,
    onPick: () -> Unit,
    onListen: (() -> Unit)?,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    Column(
        modifier
            .fillMaxWidth()
            .dashedOutline(YoinContainerShapes.Panel, color = { scheme.outline.copy(alpha = 0.7f) }, width = 1.5.dp, dash = 8.dp, gap = 6.dp)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Text(stringResource(R.string.inbox_drop_title), style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
        Spacer(Modifier.height(2.dp))
        Text(
            stringResource(R.string.inbox_drop_body),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DropPill(YoinSymbols.Copy, stringResource(R.string.inbox_drop_paste), primary = true) {
                haptics.performTick()
                onPaste()
            }
            DropPill(YoinSymbols.Image, stringResource(R.string.inbox_drop_pick)) {
                haptics.performTick()
                onPick()
            }
            if (onListen != null) {
                DropPill(YoinSymbols.Mic, stringResource(R.string.inbox_drop_listen)) {
                    haptics.performTick()
                    onListen()
                }
            }
            DropPill(YoinSymbols.Add, stringResource(R.string.inbox_drop_more), modifier = Modifier.demoTarget("inboxAdd")) {
                haptics.performTick()
                onMore()
            }
        }
    }
}

@Composable
private fun DropPill(icon: ImageVector, label: String, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val container = if (primary) scheme.primary else scheme.secondaryContainer
    val content = if (primary) scheme.onPrimary else scheme.onSecondaryContainer
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .squeezeClick(onClick = onClick)
            .padding(vertical = 4.dp)
            .clip(CircleShape)
            .background(container)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
    }
}

/** A day's header: 今天 and how many things came in that day. */
@Composable
internal fun InboxDayHeader(label: String, count: Int, modifier: Modifier = Modifier) {
    Row(modifier.padding(start = 4.dp, top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
        Text(label, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(10.dp))
        Text(
            pluralStringResource(R.plurals.inbox_day_count, count, count),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 3.dp),
        )
    }
}

/** A strip of tape across a piece's top edge, in one of the scheme's soft containers. */
@Composable
internal fun ScrapTape(seed: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val tapes = listOf(scheme.tertiaryContainer, scheme.primaryContainer, scheme.secondaryContainer)
    val color = tapes[abs(seed.hashCode()) % tapes.size]
    Box(
        modifier
            .size(width = 56.dp, height = 18.dp)
            .graphicsLayer { rotationZ = if (seed.hashCode() % 2 == 0) -4f else 3f }
            .background(color.copy(alpha = 0.82f), RoundedCornerShape(2.dp)),
    )
}

/** Room around a piece for its tape and stickers to stick out (the swipe frame clips to it). */
private val PieceRoomTop = 12.dp
private val PieceRoomSide = 6.dp

/**
 * A music entry as a sticker: its cover in its own shape, a small label under it with the title, the byline and the
 * row's one button. A tap opens it as a full row (its accounts); the cover plays, as the row's does.
 */
@Composable
internal fun InboxSongSticker(
    row: InboxRowUi,
    lean: ScrapLean,
    now: Long,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    dissolve: () -> Float,
    dissolvePhase: () -> Float,
    modifier: Modifier = Modifier,
    landing: InboxLanding? = null,
    landingTarget: InboxLandingTarget? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val title = rowTitle(row)
    val playLabel = stringResource(R.string.inbox_play)
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = PieceRoomSide, end = PieceRoomSide, top = PieceRoomTop, bottom = 8.dp)
            .graphicsLayer { rotationZ = lean.tilt },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            val coverPress = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .fillMaxWidth(0.86f)
                    .aspectRatio(1f)
                    .then(
                        if (landing != null) {
                            Modifier
                                .onGloballyPositioned { landingTarget?.bounds = Rect(it.positionOnScreen(), it.size.toSize()) }
                                .graphicsLayer { alpha = if (landing.landed) 1f else 0f }
                        } else {
                            Modifier
                        },
                    )
                    .inboxEdgeDissolve(amount = dissolve, phase = dissolvePhase)
                    .then(
                        if (row.canPlay) {
                            Modifier.noRippleClickable(coverPress, onClickLabel = playLabel) {
                                haptics.performClick()
                                onPlay()
                            }
                        } else {
                            Modifier.squeezeClick(onClick = onToggle)
                        },
                    ),
            ) {
                WidgetBackdropArtwork(
                    model = row.coverUrl,
                    kind = row.kind.shapeKind(),
                    contentDescription = title,
                    extractBackdropColors = true,
                    requestSizePx = 256,
                    interactionSource = coverPress.takeIf { row.canPlay },
                    pressMorph = false,
                    modifier = Modifier.matchParentSize(),
                )
                InboxCoverPlayMark(row.playState, Modifier.matchParentSize())
            }
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .squeezeClick(onClick = onToggle)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceContainerHigh)
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text(bylineOf(row), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { InboxMarkLine(row, now) }
                    InboxRowAction(row = row, canAdd = row.canAddHere, onAdd = onAdd, onOpen = onOpen, onPlay = onPlay, onToggle = onToggle)
                }
            }
        }
    }
}

/**
 * A screenshot or photo, taped down: the picture (a long screenshot shows its top), its found songs stuck on the
 * corner (two, then "+n"), and a quiet caption (where it's from, and how reading it went). A picture with no words
 * sits like a Polaroid, nothing on it. A tap opens it.
 */
@Composable
internal fun InboxImagePiece(
    row: InboxRowUi,
    image: InboxImageUi,
    lean: ScrapLean,
    now: Long,
    onOpen: () -> Unit,
    dissolve: () -> Float,
    dissolvePhase: () -> Float,
    modifier: Modifier = Modifier,
    snippet: SearchFragment? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val polaroid = image.reading == InboxImageReading.NoText || !image.screenshot
    val openLabel = stringResource(R.string.inbox_image_open)
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = PieceRoomSide, end = PieceRoomSide + 4.dp, top = PieceRoomTop, bottom = 8.dp)
            .graphicsLayer { rotationZ = lean.tilt },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .squeezeClick(label = openLabel, onClick = onOpen)
                .background(paperColor(), RoundedCornerShape(4.dp))
                .border(0.5.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                .padding(start = 7.dp, end = 7.dp, top = 7.dp, bottom = if (polaroid) 14.dp else 8.dp),
        ) {
            AsyncImage(
                model = File(image.filePath),
                contentDescription = imageName(image),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f / image.aspect)
                    .clip(RoundedCornerShape(2.dp))
                    .background(scheme.surfaceContainerHigh)
                    .inboxEdgeDissolve(amount = dissolve, phase = dissolvePhase),
            )
            Spacer(Modifier.height(if (polaroid) 10.dp else 7.dp))
            ImageCaption(row, image, now)
            if (snippet != null) ImageSnippet(snippet)
        }
        if (lean.tape) ScrapTape(row.id, Modifier.align(Alignment.TopCenter).offset(y = (-10).dp))
        if (image.stickers.isNotEmpty()) {
            ImageStickers(image, Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-8).dp))
        }
    }
}

/** The paper a picture is printed on: white by day, a lifted grey at night rather than a black hole. */
@Composable
private fun paperColor(): Color = MaterialTheme.colorScheme.let { scheme ->
    if (scheme.surface.luminance() < 0.5f) scheme.surfaceContainerHigh else scheme.surfaceContainerLowest
}

/** The found songs' covers, stuck on the picture's corner: two at most, then "+n". */
@Composable
private fun ImageStickers(image: InboxImageUi, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val shown = image.stickers.take(MAX_STICKERS)
    val more = image.stickers.size - shown.size
    Row(modifier, horizontalArrangement = Arrangement.spacedBy((-14).dp), verticalAlignment = Alignment.CenterVertically) {
        shown.forEachIndexed { i, sticker ->
            Box(
                Modifier
                    .size(44.dp)
                    .graphicsLayer { rotationZ = if (i % 2 == 0) 6f else -5f }
                    .border(2.dp, paperColor(), CircleShape)
                    .padding(2.dp),
            ) {
                WidgetBackdropArtwork(
                    model = sticker.coverUrl,
                    kind = InboxKind.Song.shapeKind(),
                    contentDescription = sticker.title,
                    extractBackdropColors = false,
                    requestSizePx = 128,
                    pressMorph = false,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
        if (more > 0) {
            Box(
                Modifier
                    .size(28.dp)
                    .background(scheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.inbox_image_more_songs, more),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onPrimary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun ImageCaption(row: InboxRowUi, image: InboxImageUi, now: Long) {
    val scheme = MaterialTheme.colorScheme
    val state = when (image.reading) {
        InboxImageReading.Reading -> stringResource(R.string.inbox_image_reading)
        InboxImageReading.Looking -> stringResource(R.string.inbox_image_looking)
        InboxImageReading.Downloading -> stringResource(R.string.inbox_image_downloading)
        InboxImageReading.NoText -> stringResource(R.string.inbox_image_no_text)
        InboxImageReading.NotRead -> stringResource(R.string.inbox_image_not_read)
        // The names read, not looked for yet (no account could be asked): the page has them and Look again.
        InboxImageReading.Unreached -> image.names.joinToString(" · ").ifEmpty { stringResource(R.string.inbox_image_no_song) }
        InboxImageReading.Done -> when {
            image.stickers.isNotEmpty() -> pluralStringResource(R.plurals.inbox_image_found, image.stickers.size, image.stickers.size)
            image.reviewCount > 0 -> pluralStringResource(R.plurals.inbox_image_review_count, image.reviewCount, image.reviewCount)
            else -> stringResource(R.string.inbox_image_no_song)
        }
    }
    val found = image.reading == InboxImageReading.Done && (image.stickers.isNotEmpty() || image.reviewCount > 0)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 2.dp)) {
        Icon(
            if (image.screenshot) YoinSymbols.Smartphone else YoinSymbols.Image,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            imageName(image),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            ageLabel(((now - row.listedAt) / 60_000L).toInt().coerceAtLeast(0)),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
            maxLines = 1,
        )
    }
    Text(
        state,
        style = MaterialTheme.typography.labelSmall,
        color = if (found) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.75f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 2.dp, top = 2.dp),
    )
}

/**
 * The words the search found in a picture (YOI-97): the line they were on, the words lit, on a soft highlighter strip
 * as if marked on the print.
 */
@Composable
private fun ImageSnippet(snippet: SearchFragment) {
    val scheme = MaterialTheme.colorScheme
    val text = remember(snippet, scheme) {
        buildAnnotatedString {
            append(snippet.text)
            val hit = snippet.highlight
            if (!hit.isEmpty() && hit.last < snippet.text.length) {
                addStyle(
                    SpanStyle(color = scheme.onTertiaryContainer, background = scheme.tertiaryContainer, fontWeight = FontWeight.SemiBold),
                    hit.first,
                    hit.last + 1,
                )
            }
        }
    }
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.padding(start = 2.dp, top = 6.dp),
    ) {
        Icon(
            YoinSymbols.Article,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 1.dp).size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "微博截图", "截图", "照片". */
@Composable
internal fun imageName(image: InboxImageUi): String = when {
    image.screenshot && image.appName != null -> stringResource(R.string.inbox_image_screenshot_from, image.appName)
    image.screenshot -> stringResource(R.string.inbox_image_screenshot)
    image.appName != null -> image.appName
    else -> stringResource(R.string.inbox_image_photo)
}

private const val MAX_STICKERS = 2

/**
 * One entry in the scrapbook: a picture, a song's sticker, or (opened) the full row with its accounts. Each pulls
 * as the rows did: to the start adds it to the library (when the account in use has it), to the end archives it.
 */
@Composable
internal fun InboxPiece(
    row: InboxRowUi,
    lean: ScrapLean,
    now: Long,
    expanded: Boolean,
    rollsOffNext: Boolean,
    dissolvePhase: () -> Float,
    swipe: InboxSwipeState,
    onToggle: () -> Unit,
    onAddToLibrary: (profileId: String?) -> Unit,
    onResearch: (profileId: String) -> Unit,
    onArchive: () -> Unit,
    onOpen: () -> Unit,
    onOpenImage: () -> Unit,
    onPlayPlaylist: (profileId: String) -> Unit,
    onSavePlaylist: (profileId: String) -> Unit,
    actions: InboxOriginalActions,
    modifier: Modifier = Modifier,
    // The search found this picture by its words (YOI-97): the line they were on, under it.
    snippet: SearchFragment? = null,
    landing: InboxLanding? = null,
    landingTarget: InboxLandingTarget? = null,
    onLandingShown: () -> Unit = {},
) {
    val image = row.image
    if (expanded && image == null) {
        InboxRow(
            row = row,
            now = now,
            expanded = true,
            rollsOffNext = rollsOffNext,
            dissolvePhase = dissolvePhase,
            swipe = swipe,
            onToggle = onToggle,
            onAddToLibrary = onAddToLibrary,
            onResearch = onResearch,
            modifier = modifier
                .padding(horizontal = PieceRoomSide, vertical = 8.dp)
                .clip(YoinContainerShapes.Card)
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
            onArchive = onArchive,
            onOpen = onOpen,
            onPlayPlaylist = onPlayPlaylist,
            onSavePlaylist = onSavePlaylist,
            actions = actions,
            landing = landing,
            landingTarget = landingTarget,
            onLandingShown = onLandingShown,
        )
        return
    }
    val dissolve by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (rollsOffNext) 1f else 0f,
        animationSpec = com.gpo.yoin.ui.theme.YoinMotion.slowEffectsSpec(role = com.gpo.yoin.ui.theme.YoinMotionRole.Standard),
        label = "inboxPieceRollsOff",
    )
    // A recognized song landing on a sticker: it shows once its flight has landed.
    val landed = landing?.landed
    androidx.compose.runtime.LaunchedEffect(landed) { if (landed == true) onLandingShown() }
    InboxSwipeFrame(
        swipe = swipe,
        canAdd = image == null && row.canAddHere,
        onAdded = { onAddToLibrary(null) },
        onArchived = onArchive,
        modifier = modifier.graphicsLayer { translationY = -lean.tuck.toPx() },
    ) { commit, _ ->
        if (image != null) {
            InboxImagePiece(
                row = row,
                image = image,
                lean = lean,
                now = now,
                onOpen = onOpenImage,
                dissolve = { dissolve },
                dissolvePhase = dissolvePhase,
                snippet = snippet,
            )
        } else {
            InboxSongSticker(
                row = row,
                lean = lean,
                now = now,
                onToggle = onToggle,
                onAdd = commit,
                onOpen = onOpen,
                onPlay = { actions.play(row.id) },
                dissolve = { dissolve },
                dissolvePhase = dissolvePhase,
                landing = landing,
                landingTarget = landingTarget,
            )
        }
    }
}
