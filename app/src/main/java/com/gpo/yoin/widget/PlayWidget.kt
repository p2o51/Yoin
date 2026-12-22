package com.gpo.yoin.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import com.gpo.yoin.R
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.ui.settings.monogramOf
import com.gpo.yoin.ui.component.doodle.DoodleInk
import com.gpo.yoin.ui.component.doodle.DoodleViewBoxHeight
import com.gpo.yoin.ui.component.doodle.DoodleViewBoxWidth
import com.gpo.yoin.ui.component.doodle.EmptyDoodle
import com.gpo.yoin.ui.component.doodle.doodleInkMasks
import com.gpo.yoin.ui.component.doodle.marks
import com.gpo.yoin.symbols.R as SymbolsR
import kotlin.math.min
import kotlinx.coroutines.withTimeoutOrNull

/** The receiver keeps its old class name: renaming it would remove every placed widget. */
class PlayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PlayWidget()
}

/**
 * Continue playing (继续播放; the old "Play" widget, briefly "Jump Back In"). With nothing loaded in the player it is
 * the song the user stopped at and 「从「专辑」继续播放」, and its key plays on from that song and spot. While a song is
 * loaded it is that song, with pause / play (and next from the 1×4 up). The owner's own small sizes (2026-11-29):
 * 1×2, 1×4 and 2×2 on a Bun backing with a pill key — the 1×2 / 1×4 albums only, the 2×2 on Ghostish for a
 * playlist; 4×2 and 4×4 add recently played. No eyebrow label anywhere. Neutral (wallpaper) colours; the cover is a
 * 4dp rounded square.
 *
 * Redrawn only on play / pause / a song change ([WidgetNowPlaying]) and on new plays ([WidgetRefresher]), never per
 * progress tick.
 */
class PlayWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Responsive(WidgetPreviewSizes.Strip)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val startVersion = widgetDataVersion(context, id)
        val initial = ContinuePlayingShown.load(context)
        provideContent {
            // Read again on every reload (play / pause / a new song) while this session runs: WidgetReload.
            val shown = rememberWidgetData(initial, startVersion) { ContinuePlayingShown.load(context) }
            GlanceTheme {
                ContinuePlayingContent(shown.ui, shown.art)
            }
        }
    }

    /** The picker's live preview (Android 15+): the user's own place to pick up, else a stand-in. */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val ui = withTimeoutOrNull(PREVIEW_DATA_TIMEOUT_MS) { ContinuePlayingData.load(context) } ?: ContinuePlayingSample.ui(context)
        val art = ContinuePlayingArt.load(context, ui, preview = true)
        provideContent {
            GlanceTheme {
                ContinuePlayingContent(ui, art)
            }
        }
    }
}

internal const val WIDGET_DATA_TIMEOUT_MS = 10_000L
internal const val PREVIEW_DATA_TIMEOUT_MS = 4_000L

/** What Continue playing draws: its data and their bitmaps, read together for each (re)load. */
internal class ContinuePlayingShown(val ui: ContinuePlayingUi?, val art: ContinuePlayingArt) {
    companion object {
        suspend fun load(context: Context): ContinuePlayingShown {
            val ui = withTimeoutOrNull(WIDGET_DATA_TIMEOUT_MS) { ContinuePlayingData.load(context) }
            return ContinuePlayingShown(ui, ContinuePlayingArt.load(context, ui))
        }
    }
}

/** Continue playing's bitmaps, decoded once per update and shared by every size. */
internal class ContinuePlayingArt(
    val lead: Bitmap?,
    /** The 1×2 / 1×4's album cover (the lead's own unless the lead is a playlist). */
    val albumLead: Bitmap?,
    val leadPalette: WidgetPalette,
    val recents: List<Bitmap?>,
    val bitmaps: WidgetBitmaps,
) {
    companion object {
        /** [preview]: for the picker's generated preview ([WidgetBitmaps]). */
        suspend fun load(context: Context, ui: ContinuePlayingUi?, preview: Boolean = false): ContinuePlayingArt {
            val bitmaps = WidgetBitmaps(context, preview)
            val urls = listOfNotNull(ui?.lead?.coverUrl, ui?.albumLead?.coverUrl).distinct()
            val loaded = urls.zip(WidgetArt.loadAll(context, urls, bitmaps.px(168f))).toMap()
            val lead = ui?.lead?.coverUrl?.let(loaded::get)
            val album = ui?.albumLead?.coverUrl?.let(loaded::get)
            val recents = WidgetArt.loadAll(context, ui?.recents.orEmpty().map { it.coverUrl }, bitmaps.px(74f))
            return ContinuePlayingArt(lead, album, WidgetArt.palette(lead), recents, bitmaps)
        }
    }
}

@Composable
internal fun ContinuePlayingContent(ui: ContinuePlayingUi?, art: ContinuePlayingArt) {
    if (ui == null) {
        WidgetEmpty(R.string.widget_play_empty)
        return
    }
    val size = LocalSize.current
    when (widgetSizeClass(size)) {
        WidgetSizeClass.StripCompact -> CpOneByTwo(size, ui, art)
        WidgetSizeClass.Strip -> CpOneByFour(size, ui, art)
        WidgetSizeClass.Square -> CpSquare(size, ui, art)
        WidgetSizeClass.Wide -> CpWide(size, ui, art)
        WidgetSizeClass.Large -> CpLarge(size, ui, art)
    }
}

// ── actions ──────────────────────────────────────────────────────────────────────────────────────────────

private fun ContinuePlayingUi.openAction(context: Context): Action = when (val target = open) {
    is ContinuePlayingOpen.Detail -> actionStartActivity(WidgetIntents.openDetail(context, target.entity, target.id))
    ContinuePlayingOpen.NowPlaying -> actionStartActivity(WidgetPlayIntents.nowPlaying(context))
    ContinuePlayingOpen.App -> actionStartActivity(WidgetIntents.openApp(context))
}

private fun ContinuePlayingUi.keyAction(context: Context): Action = transportAction(context, WidgetTransport.Toggle)

private fun ContinuePlayingUi.nextAction(context: Context): Action = transportAction(context, WidgetTransport.Next)

private fun ContinuePlayingUi.transportAction(context: Context, command: WidgetTransport): Action = when (val p = play) {
    ContinuePlayingPlay.Resume -> actionStartActivity(WidgetPlayIntents.transport(context, WidgetTransport.Resume))
    is ContinuePlayingPlay.Item -> actionStartActivity(WidgetIntents.play(context, p.item))
    is ContinuePlayingPlay.Transport -> if (p.inBackground) {
        actionRunCallback<WidgetTransportAction>(actionParametersOf(WidgetTransportAction.CommandKey to command.name))
    } else {
        actionStartActivity(WidgetPlayIntents.transport(context, command))
    }
}

private fun openRecent(context: Context, item: PlayItem): Action =
    actionStartActivity(WidgetIntents.openDetail(context, item.entity, item.id))

@Composable
private fun ContinuePlayingUi.keyDescription(): String =
    LocalContext.current.getString(if (playing) R.string.widget_cd_pause else R.string.widget_cd_play)

// ── pieces ───────────────────────────────────────────────────────────────────────────────────────────────

/** A cover: the image as a rounded square ([radius]), or a theme-tinted stand-in when there is none. */
@Composable
internal fun WidgetCover(
    bitmap: Bitmap?,
    size: Dp,
    key: String,
    bitmaps: WidgetBitmaps,
    description: String?,
    entity: WidgetEntity = WidgetEntity.ALBUM,
    modifier: GlanceModifier = GlanceModifier,
    radius: Dp = 4.dp,
    // A playlist's name: with no cover, its letter cover (the app's LetterCover.kt, in the widget's theme).
    letterName: String? = null,
) {
    if (bitmap == null && letterName != null && entity == WidgetEntity.PLAYLIST) {
        val letter = monogramOf(letterName)
        val colors = GlanceTheme.colors
        val (face, ink) = when (YoinTokens.LetterCover.tone(letter)) {
            0 -> colors.secondaryContainer to colors.onSecondaryContainer
            1 -> colors.primaryContainer to colors.onPrimaryContainer
            2 -> colors.tertiaryContainer to colors.onTertiaryContainer
            else -> colors.secondaryContainer to colors.onSecondaryContainer
        }
        Box(
            modifier = modifier.size(size).widgetPanel(face, radius)
                .then(description?.let { said -> GlanceModifier.semantics { contentDescription = said } } ?: GlanceModifier),
            contentAlignment = Alignment.Center,
        ) {
            if (letter.isEmpty()) {
                Image(
                    provider = ImageProvider(SymbolsR.drawable.ic_yoin_playlist),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(ink),
                    modifier = GlanceModifier.size(size * YoinTokens.LetterCover.GLYPH_FRACTION.toFloat()),
                )
            } else {
                val letterSize = (size.value * YoinTokens.LetterCover.LETTER_FRACTION).toFloat().sp
                Text(letter, maxLines = 1, style = widgetText(ink, letterSize, FontWeight.Medium))
            }
        }
        return
    }
    if (bitmap == null) {
        Box(
            modifier = modifier.size(size).widgetPanel(GlanceTheme.colors.surfaceVariant, if (entity == WidgetEntity.ARTIST) size / 2 else radius),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(SymbolsR.drawable.ic_yoin_album),
                contentDescription = description,
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant),
                modifier = GlanceModifier.size(size * 0.34f),
            )
        }
        return
    }
    Image(
        provider = ImageProvider(
            bitmaps.of("cover:$key:${size.value}") {
                WidgetArt.entityImage(bitmap, entity, bitmaps.px(size.value), bitmaps.px(radius.value).toFloat(), android.graphics.Color.GRAY)
            },
        ),
        contentDescription = description,
        modifier = modifier.size(size),
    )
}

@Composable
private fun CpText(ui: ContinuePlayingUi, titleSize: Float, titleLines: Int, subLines: Int, modifier: GlanceModifier = GlanceModifier) {
    Column(modifier = modifier) {
        Text(ui.title, maxLines = titleLines, style = widgetText(GlanceTheme.colors.onSurface, titleSize.sp, FontWeight.Medium))
        if (subLines > 0 && ui.subtitle.isNotBlank()) {
            Text(ui.subtitle, maxLines = subLines, style = widgetText(GlanceTheme.colors.onSurfaceVariant, 12.sp))
        }
    }
}

@Composable
private fun CpKeys(ui: ContinuePlayingUi, key: Dp, next: Dp, nextFirst: Boolean = true, showNext: Boolean = true) {
    val context = LocalContext.current
    val nextKey = @Composable {
        if (showNext && ui.hasNext) {
            WidgetRoundKey(
                size = next,
                icon = SymbolsR.drawable.ic_yoin_skip_next_filled,
                color = GlanceTheme.colors.secondaryContainer,
                iconColor = GlanceTheme.colors.onSecondaryContainer,
                description = context.getString(R.string.widget_cd_next),
                modifier = GlanceModifier.clickable(ui.nextAction(context)),
            )
        }
    }
    val gap = @Composable { if (showNext && ui.hasNext) Spacer(modifier = GlanceModifier.width(8.dp)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (nextFirst) {
            nextKey()
            gap()
        }
        WidgetTransportKey(
            size = key,
            playing = ui.playing,
            color = GlanceTheme.colors.primary,
            iconColor = GlanceTheme.colors.onPrimary,
            description = ui.keyDescription(),
            modifier = GlanceModifier.clickable(ui.keyAction(context)),
        )
        if (!nextFirst) {
            gap()
            nextKey()
        }
    }
}

// ── layouts ──────────────────────────────────────────────────────────────────────────────────────────────

/**
 * The pill key of the small sizes: tertiary container, ▶ / ❚❚ — or, in English, the word PLAY / PAUSE, as the app's
 * Now Playing pill spells it (only English spells it; every other language shows the symbol).
 */
@Composable
private fun CpPill(ui: ContinuePlayingUi, rect: WidgetRect, modifier: GlanceModifier = GlanceModifier) {
    val context = LocalContext.current
    val h = rect.h.dp
    val english = context.resources.configuration.locales[0].language == "en"
    val description = ui.keyDescription()
    Box(
        modifier = modifier.size(rect.w.dp, h).widgetPanel(GlanceTheme.colors.tertiaryContainer, h / 2)
            .clickable(ui.keyAction(context))
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (english) {
            Text(
                context.getString(if (ui.playing) R.string.np_transport_pause_word else R.string.np_transport_play_word),
                maxLines = 1,
                style = widgetText(
                    GlanceTheme.colors.onTertiaryContainer,
                    (rect.h * 0.46f).coerceIn(12f, 22f).sp,
                    if (ui.playing) FontWeight.Bold else FontWeight.Medium,
                ),
            )
        } else {
            Image(
                provider = ImageProvider(if (ui.playing) SymbolsR.drawable.ic_yoin_pause_filled else SymbolsR.drawable.ic_yoin_play_filled),
                contentDescription = null,
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onTertiaryContainer),
                modifier = GlanceModifier.size(h * 0.5f),
            )
        }
    }
}

/**
 * The small sizes' inset: a third of [widgetCornerClearance]. Their corners are round already (the Bun's lobes, the
 * pill) and the cover's top-left sits clear of the launcher's clip, so they fill the cell.
 */
private fun smallInset(context: Context): Float = widgetCornerClearance(context).value / 3f

/**
 * The small sizes' canvas: [size], the size they were laid out for, centred in the widget, so a host frame larger
 * than that (the picker's generated preview shows the nearest size that fits, WidgetPreviewSizes) splits the
 * difference around the design instead of leaving it in the top-left corner.
 */
@Composable
private fun CpFrame(size: DpSize, open: Action, content: @Composable () -> Unit) {
    Box(modifier = GlanceModifier.fillMaxSize().clickable(open), contentAlignment = Alignment.Center) {
        Box(modifier = GlanceModifier.size(size.width, size.height)) { content() }
    }
}

/** Places [content] at [rect] (dp) inside a full-size Box. */
@Composable
private fun At(rect: WidgetRect, content: @Composable () -> Unit) {
    Box(modifier = GlanceModifier.fillMaxSize().padding(start = rect.x.dp, top = rect.y.dp)) { content() }
}

/** The stretched backing shape at [rect], tinted [color]. */
@Composable
private fun CpBacking(art: ContinuePlayingArt, entity: WidgetEntity, rect: WidgetRect, color: androidx.glance.unit.ColorProvider) {
    val bitmaps = art.bitmaps
    val mask = bitmaps.of("backing:$entity:${rect.w}x${rect.h}") {
        if (entity == WidgetEntity.PLAYLIST) {
            stretchedShapeMask(WidgetShapes.Ghostish, bitmaps.px(rect.w), bitmaps.px(rect.h))
        } else {
            extendedShapeMask(WidgetShapes.Bun, bitmaps.px(rect.w), bitmaps.px(rect.h))
        }
    }
    At(rect) {
        Image(
            provider = ImageProvider(mask),
            contentDescription = null,
            colorFilter = ColorFilter.tint(color),
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.size(rect.w.dp, rect.h.dp),
        )
    }
}

/** 1×2 (owner's 3.png): the cover over a Bun, the pill key on the right. Albums only. */
@Composable
private fun CpOneByTwo(size: DpSize, ui: ContinuePlayingUi, art: ContinuePlayingArt) {
    val context = LocalContext.current
    val layout = ContinuePlayingSmallLayout.oneByTwo(size.width.value, size.height.value, smallInset(context))
    val lead = ui.albumLead
    CpFrame(size, ui.openAction(context)) {
        CpBacking(art, WidgetEntity.ALBUM, layout.backing, GlanceTheme.colors.primaryContainer)
        At(layout.cover) { WidgetCover(art.albumLead, layout.cover.w.dp, "album", art.bitmaps, lead.title) }
        At(layout.pill) { CpPill(ui, layout.pill) }
    }
}

/** 1×4 (owner's 5.png): the cover over a long Bun, the song and 「从「专辑」继续播放」, the pill bottom-right. */
@Composable
private fun CpOneByFour(size: DpSize, ui: ContinuePlayingUi, art: ContinuePlayingArt) {
    val context = LocalContext.current
    val layout = ContinuePlayingSmallLayout.strip(size.width.value, size.height.value, smallInset(context))
    val lead = ui.albumLead
    val text = layout.text ?: return
    val next = layout.pill.h
    CpFrame(size, ui.openAction(context)) {
        CpBacking(art, WidgetEntity.ALBUM, layout.backing, GlanceTheme.colors.primaryContainer)
        At(layout.cover) { WidgetCover(art.albumLead, layout.cover.w.dp, "album", art.bitmaps, lead.title) }
        At(text) {
            Column(modifier = GlanceModifier.width(text.w.dp)) {
                Text(lead.title, maxLines = 1, style = widgetText(GlanceTheme.colors.onPrimaryContainer, 16.sp, FontWeight.Medium))
                if (lead.subtitle.isNotBlank()) {
                    Text(lead.subtitle, maxLines = 2, style = widgetText(GlanceTheme.colors.onPrimaryContainer, 12.sp))
                }
            }
        }
        if (ui.hasNext) {
            At(WidgetRect(layout.pill.x - next - 6f, layout.pill.y, next, next)) {
                WidgetRoundKey(
                    size = next.dp,
                    icon = SymbolsR.drawable.ic_yoin_skip_next_filled,
                    color = GlanceTheme.colors.secondaryContainer,
                    iconColor = GlanceTheme.colors.onSecondaryContainer,
                    description = context.getString(R.string.widget_cd_next),
                    modifier = GlanceModifier.clickable(ui.nextAction(context)),
                )
            }
        }
        At(layout.pill) { CpPill(ui, layout.pill) }
    }
}

/**
 * 2×2 (owner's 4.png): the cover large, a Bun backing behind its bottom-left (Ghostish for a playlist), the pill key
 * over its top-right corner.
 */
@Composable
private fun CpSquare(size: DpSize, ui: ContinuePlayingUi, art: ContinuePlayingArt) {
    val context = LocalContext.current
    val layout = ContinuePlayingSmallLayout.square(size.width.value, size.height.value, smallInset(context))
    CpFrame(size, ui.openAction(context)) {
        CpBacking(art, ui.entity, layout.backing, GlanceTheme.colors.primaryContainer)
        At(layout.cover) { WidgetCover(art.lead, layout.cover.w.dp, "lead", art.bitmaps, ui.title, ui.entity) }
        At(layout.pill) { CpPill(ui, layout.pill) }
    }
}

/** 4×2: the lead as the top segment, a shelf of recents below (connected segments, 8dp seam). */
@Composable
private fun CpWide(size: DpSize, ui: ContinuePlayingUi, art: ContinuePlayingArt) {
    val context = LocalContext.current
    val bitmaps = art.bitmaps
    val hasShelf = ui.recents.isNotEmpty()
    val heroH = if (hasShelf) (size.height.value * 0.58f) else size.height.value
    val cover = (heroH - 24f).coerceIn(52f, 72f).dp
    val shelfCover = ((size.height.value - heroH) - 18f).coerceIn(38f, 52f).dp
    val shelfCount = ((size.width.value - 28f + 10f) / (shelfCover.value + 10f)).toInt().coerceIn(1, ContinuePlayingData.RECENT_LIMIT)
    Column(modifier = GlanceModifier.fillMaxSize().appWidgetBackground().widgetClip()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(heroH.dp)
                .widgetSegment(GlanceTheme.colors.widgetBackground, 8.dp, R.drawable.widget_segment_top)
                .padding(horizontal = 14.dp)
                .clickable(ui.openAction(context)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WidgetCover(art.lead, cover, "lead", bitmaps, ui.title, ui.entity)
            Spacer(modifier = GlanceModifier.width(12.dp))
            CpText(ui, titleSize = 15.5f, titleLines = 2, subLines = 1, modifier = GlanceModifier.defaultWeight())
            Spacer(modifier = GlanceModifier.width(8.dp))
            CpKeys(ui, key = 48.dp, next = 38.dp, showNext = size.width >= 290.dp)
        }
        if (hasShelf) {
            Spacer(modifier = GlanceModifier.height(2.dp))
            Row(
                modifier = GlanceModifier.fillMaxWidth().defaultWeight()
                    .widgetSegment(GlanceTheme.colors.secondaryContainer, 8.dp, R.drawable.widget_segment_bottom)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ui.recents.take(shelfCount).forEachIndexed { i, item ->
                    if (i > 0) Spacer(modifier = GlanceModifier.defaultWeight())
                    WidgetCover(art.recents.getOrNull(i), shelfCover, "recent:${item.id}", bitmaps, item.title, item.entity, GlanceModifier.clickable(openRecent(context, item)), letterName = item.title)
                }
                if (ui.recents.size < shelfCount) Spacer(modifier = GlanceModifier.defaultWeight())
            }
        }
    }
}

/** 4×4: a big lead with its words and keys, then "Recently played" with titles. */
@Composable
private fun CpLarge(size: DpSize, ui: ContinuePlayingUi, art: ContinuePlayingArt) {
    val context = LocalContext.current
    val bitmaps = art.bitmaps
    val hasShelf = ui.recents.isNotEmpty()
    val heroH = if (hasShelf) (size.height.value * 0.53f).coerceAtMost(240f) else size.height.value
    val cover = min(heroH - 32f, (size.width.value - 32f) * 0.52f).coerceIn(72f, 180f).dp
    val count = 4
    val shelfH = size.height.value - heroH - 2f
    // Bottom segment chrome: vertical padding (24dp) + header (18dp) + gaps (13dp) + 1-line title (20dp) = 75dp.
    val maxShelfCoverH = (shelfH - 75f).coerceAtLeast(44f)
    val shelfCover = min((size.width.value - 32f - (count - 1) * 10f) / count, maxShelfCoverH).coerceIn(44f, 84f).dp
    Column(modifier = GlanceModifier.fillMaxSize().appWidgetBackground().widgetClip()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(heroH.dp)
                .widgetSegment(GlanceTheme.colors.widgetBackground, 8.dp, R.drawable.widget_segment_top)
                .padding(16.dp),
        ) {
            WidgetCover(art.lead, cover, "lead", bitmaps, ui.title, ui.entity, GlanceModifier.clickable(ui.openAction(context)))
            Spacer(modifier = GlanceModifier.width(14.dp))
            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                CpText(ui, titleSize = 20f, titleLines = 3, subLines = 2, modifier = GlanceModifier.clickable(ui.openAction(context)))
                Spacer(modifier = GlanceModifier.defaultWeight())
                CpKeys(ui, key = 64.dp, next = 48.dp, nextFirst = false)
            }
        }
        if (hasShelf) {
            Spacer(modifier = GlanceModifier.height(2.dp))
            Column(
                modifier = GlanceModifier.fillMaxWidth().defaultWeight()
                    .widgetSegment(GlanceTheme.colors.secondaryContainer, 8.dp, R.drawable.widget_segment_bottom)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    context.getString(R.string.widget_continue_recent),
                    maxLines = 1,
                    style = widgetText(GlanceTheme.colors.onSecondaryContainer, 12.sp, FontWeight.Medium),
                )
                Spacer(modifier = GlanceModifier.height(8.dp))
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    ui.recents.take(count).forEachIndexed { i, item ->
                        if (i > 0) Spacer(modifier = GlanceModifier.defaultWeight())
                        Column(modifier = GlanceModifier.width(shelfCover).clickable(openRecent(context, item))) {
                            WidgetCover(art.recents.getOrNull(i), shelfCover, "recent:${item.id}", bitmaps, null, item.entity, letterName = item.title)
                            Spacer(modifier = GlanceModifier.height(5.dp))
                            Text(item.title, maxLines = 1, style = widgetText(GlanceTheme.colors.onSecondaryContainer, 12.sp))
                        }
                    }
                    if (ui.recents.size < count) Spacer(modifier = GlanceModifier.defaultWeight())
                }
            }
        }
    }
}

/**
 * Nothing to show yet: the container and one label, with [doodle] over it when the widget is tall enough (the
 * in-app empty state's doodle, finished); tap opens the app.
 */
@Composable
internal fun WidgetEmpty(text: Int, doodle: EmptyDoodle? = null) {
    val context = LocalContext.current
    val size = LocalSize.current
    Box(
        modifier = GlanceModifier.fillMaxSize()
            .appWidgetBackground()
            .widgetSurface(GlanceTheme.colors.widgetBackground)
            .clickable(actionStartActivity(WidgetIntents.openApp(context))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (doodle != null && size.height >= WidgetDoodleMinHeight) {
                WidgetDoodle(doodle, width = minOf(size.width * 0.62f, WidgetDoodleMaxWidth))
                Spacer(modifier = GlanceModifier.height(10.dp))
            }
            Text(context.getString(text), style = widgetText(GlanceTheme.colors.onSurfaceVariant, 14.sp, FontWeight.Medium))
        }
    }
}

/** [doodle], finished, as one tinted image per ink so it follows the launcher's day / night colours. */
@Composable
private fun WidgetDoodle(doodle: EmptyDoodle, width: Dp) {
    val context = LocalContext.current
    val height = width * (DoodleViewBoxHeight / DoodleViewBoxWidth)
    val masks = doodleInkMasks(doodle.marks(), WidgetBitmaps(context).px(width.value))
    Box(modifier = GlanceModifier.size(width, height)) {
        masks.forEach { (ink, mask) ->
            Image(
                provider = ImageProvider(mask),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(ink.widgetColor()),
            )
        }
    }
}

/** The widget's role for a doodle ink (Glance has no outlineVariant, and no mix for the paper). */
@Composable
private fun DoodleInk.widgetColor() = when (this) {
    DoodleInk.Primary -> GlanceTheme.colors.primary
    DoodleInk.Secondary -> GlanceTheme.colors.secondary
    DoodleInk.Tertiary -> GlanceTheme.colors.tertiary
    DoodleInk.Paper -> GlanceTheme.colors.surfaceVariant
    DoodleInk.Outline -> GlanceTheme.colors.outline
}

private val WidgetDoodleMaxWidth = 128.dp

/** Below this the label alone (the 2×2 and up hold the doodle). */
private val WidgetDoodleMinHeight = 160.dp

/** The picker's stand-in before anything was played (Android 15+ generated preview). */
internal object ContinuePlayingSample {
    fun ui(context: Context): ContinuePlayingUi {
        val lead = ContinuePlayingLead(
            title = context.getString(R.string.widget_preview_song),
            subtitle = context.getString(R.string.widget_preview_from),
            coverUrl = null,
            entity = WidgetEntity.ALBUM,
        )
        return ContinuePlayingUi(
            mode = ContinuePlayingMode.Resume,
            lead = lead,
            albumLead = lead,
            open = ContinuePlayingOpen.App,
            play = ContinuePlayingPlay.Resume,
            recents = List(4) { i ->
                PlayItem(
                    WidgetEntity.ALBUM,
                    com.gpo.yoin.data.model.MediaId("preview", "$i"),
                    context.getString(R.string.widget_preview_title),
                    context.getString(R.string.widget_preview_artist),
                    null,
                )
            },
        )
    }
}
