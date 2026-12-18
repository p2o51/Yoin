package com.gpo.yoin.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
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
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.doodle.EmptyDoodle
import com.gpo.yoin.symbols.R as SymbolsR
import com.gpo.yoin.ui.component.ScoreEmblemColors
import com.gpo.yoin.ui.component.ScoreEmblemKind
import com.gpo.yoin.ui.component.scoreEmblemBitmap
import com.gpo.yoin.ui.component.scoreEmblemDescription
import com.gpo.yoin.ui.component.toScoreEmblemScore
import com.gpo.yoin.ui.memories.copy.MemorySentences
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

class MemoryWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MemoryWidget()
}

/**
 * Memories — one memory at a time, in its album's own colour: the proposed title, the score as the app's
 * ScoreEmblem, how long ago you heard it; larger sizes add an excerpt (whole sentences only), the 4×4 a timeline of
 * recent memories. A new memory every day ([MemoryWidgetPick]) and Shuffle (换一张) for another, per widget,
 * without opening the app. Nothing is ever drawn over a Spotify cover ([widgetCoverTakesOverlay]).
 */
class MemoryWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Responsive(WidgetPreviewSizes.Square)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs = runCatching { getAppWidgetState<Preferences>(context, PreferencesGlanceStateDefinition, id) }.getOrNull()
        val start = prefs?.get(MemoryOffsetKey) ?: 0
        val startVersion = prefs?.get(WidgetDataVersionKey) ?: 0L
        val initialCache = MemoryShownCache.load(context, WIDGET_DATA_TIMEOUT_MS)
        val initial = initialCache?.get(start)
        provideContent {
            // Read again on every reload (a new memory signal, a new play, another account) while this session
            // runs (WidgetReload); a read that could not finish (null) keeps what is shown.
            val reloaded = rememberWidgetData(initialCache, startVersion) { MemoryShownCache.load(context, WIDGET_DATA_TIMEOUT_MS) }
            // A first read that could not finish — the source not up yet, a cold first scan — is not "no memories":
            // try again while the session runs instead of saying so until the next refresh.
            val cache by produceState(reloaded, reloaded) {
                value = reloaded
                repeat(MEMORY_RETRIES) {
                    if (value != null) return@produceState
                    delay(MEMORY_RETRY_DELAY_MS)
                    value = MemoryShownCache.load(context, MEMORY_RETRY_TIMEOUT_MS)
                }
            }
            val offset = currentState(MemoryOffsetKey) ?: start
            val current by produceState(initial, offset, cache) {
                val loaded = cache
                value = if (loaded != null) loaded.get(offset) else value
            }
            GlanceTheme {
                MemoryContent(current)
            }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val shown = MemoryShownCache.load(context, PREVIEW_DATA_TIMEOUT_MS, preview = true)?.get(0)
            ?: MemoryShown.of(context, MemorySample.ui(context), cover = null, timeline = emptyList(), preview = true)
        provideContent {
            GlanceTheme {
                MemoryContent(shown)
            }
        }
    }
}

/** The widget's own offset into the day's order (Shuffle / a timeline tap), in its Glance state. */
internal val MemoryOffsetKey = intPreferencesKey("memory_offset")

/** Shuffle and a timeline tap: store the offset the tap asked for and redraw this widget only. */
class MemoryOffsetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val offset = parameters[OffsetParam] ?: return
        updateAppWidgetState(context, glanceId) { prefs -> prefs[MemoryOffsetKey] = offset }
        MemoryWidget().update(context, glanceId)
    }

    companion object {
        val OffsetParam = ActionParameters.Key<Int>("memory_offset")
    }
}

/** One memory as drawn: the data, its cover, its palette, and the timeline's covers. */
internal class MemoryShown(
    val ui: MemoryWidgetUi,
    val cover: Bitmap?,
    val palette: WidgetPalette,
    val timeline: List<Bitmap?>,
    val bitmaps: WidgetBitmaps,
    val dark: Boolean,
) {
    companion object {
        /** [preview]: for the picker's generated preview ([WidgetBitmaps]). */
        fun of(context: Context, ui: MemoryWidgetUi, cover: Bitmap?, timeline: List<Bitmap?>, preview: Boolean = false): MemoryShown {
            val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return MemoryShown(ui, cover, WidgetArt.palette(cover), timeline, WidgetBitmaps(context, preview), dark)
        }
    }
}

/** Loads a [MemoryShown] per offset once (every size of one update shares it). */
private class MemoryShownCache(private val context: Context, private val pool: MemoryWidgetPool, private val preview: Boolean) {
    private val lock = Mutex()
    private val shown = HashMap<Int, MemoryShown?>()
    private var timeline: List<Bitmap?>? = null

    /** Null when there are no memories ([MemoryWidgetPool.count] 0). */
    suspend fun get(offset: Int): MemoryShown? = lock.withLock {
        shown.getOrPut(offset) {
            val ui = pool.ui(offset) ?: return@getOrPut null
            val px = WidgetBitmaps(context).px(150f)
            val cover = WidgetArt.loadAll(context, listOf(ui.card.coverUrl), px).first()
            val covers = timeline ?: WidgetArt.loadAll(context, ui.timeline.map { it.coverUrl }, WidgetBitmaps(context).px(44f))
                .also { timeline = it }
            MemoryShown.of(context, ui, cover, covers, preview)
        }
    }

    companion object {
        /** The pool read within [timeoutMs]; null when it could not be read (not: when it is empty). */
        suspend fun load(context: Context, timeoutMs: Long, preview: Boolean = false): MemoryShownCache? =
            withTimeoutOrNull(timeoutMs) { MemoryWidgetPool.load(context) }?.let { MemoryShownCache(context, it, preview) }
    }
}

private const val MEMORY_RETRIES = 2
private const val MEMORY_RETRY_DELAY_MS = 8_000L
private const val MEMORY_RETRY_TIMEOUT_MS = 20_000L

@Composable
internal fun MemoryContent(shown: MemoryShown?) {
    if (shown == null) {
        WidgetEmpty(R.string.widget_memory_empty, doodle = EmptyDoodle.Memories)
        return
    }
    val size = LocalSize.current
    when (widgetSizeClass(size)) {
        // No one-row Memories (owner, 2026-11-29); a launcher that squeezes it that low gets the 2×2.
        WidgetSizeClass.StripCompact, WidgetSizeClass.Strip, WidgetSizeClass.Square -> MemoryAnchor(size, shown)
        WidgetSizeClass.Wide -> MemoryWide(size, shown)
        WidgetSizeClass.Large -> MemoryLarge(size, shown)
    }
}

// ── pieces ───────────────────────────────────────────────────────────────────────────────────────────────

private class MemoryInk(val bg: ColorProvider, val ink: ColorProvider, val sub: ColorProvider, val button: ColorProvider)

private fun WidgetPalette.ink(): MemoryInk = MemoryInk(
    bg = dayNight(bgLight, bgDark),
    ink = dayNight(inkLight, inkDark),
    sub = dayNight(subLight, subDark),
    button = dayNight(ColorUtils.setAlphaComponent(inkLight, 31), ColorUtils.setAlphaComponent(inkDark, 36)),
)

private fun serif(color: ColorProvider, size: Float): TextStyle =
    TextStyle(color = color, fontSize = size.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Serif)

/** "Heard 5 days ago" / "5 天前听过"; null when it was never played in Yoin. */
internal fun Context.heardText(lastHeardAt: Long?, now: Long = System.currentTimeMillis()): String? {
    lastHeardAt ?: return null
    val days = TimeUnit.MILLISECONDS.toDays((now - lastHeardAt).coerceAtLeast(0))
    val res = resources
    return when {
        days < 1 -> res.getString(R.string.widget_heard_today)
        days < 31 -> res.getQuantityString(R.plurals.widget_heard_days, days.toInt(), days.toInt())
        days < 365 -> (days / 30).toInt().coerceAtLeast(1).let { res.getQuantityString(R.plurals.widget_heard_months, it, it) }
        else -> (days / 365).toInt().let { res.getQuantityString(R.plurals.widget_heard_years, it, it) }
    }
}

@Composable
private fun MemoryEmblem(shown: MemoryShown, size: Dp, modifier: GlanceModifier = GlanceModifier) {
    val context = LocalContext.current
    val card = shown.ui.card
    val bitmaps = shown.bitmaps
    val bitmap = bitmaps.of("emblem:${card.sessionId}:${size.value}:${shown.dark}") {
        scoreEmblemBitmap(
            context = context,
            score = card.score?.toScoreEmblemScore(),
            kind = card.scoreKind,
            trackRated = card.trackRated,
            colors = ScoreEmblemColors(Color(shown.palette.base), Color(shown.palette.accent)),
            size = size,
            pxPerDp = bitmaps.scale,
            dark = shown.dark,
        )
    }
    Image(
        provider = ImageProvider(bitmap),
        contentDescription = scoreEmblemDescription(context, card.score?.toScoreEmblemScore(), card.scoreKind),
        modifier = modifier.size(size),
    )
}

@Composable
private fun MemoryCover(shown: MemoryShown, size: Dp, modifier: GlanceModifier = GlanceModifier) {
    val card = shown.ui.card
    WidgetCover(shown.cover, size, "memory:${card.sessionId}", shown.bitmaps, card.albumName, modifier = modifier)
}

/** The cover with the emblem on its bottom-right corner — or, on a Spotify cover, the cover alone. */
@Composable
private fun MemoryCoverWithEmblem(shown: MemoryShown, cover: Dp, emblem: Dp, modifier: GlanceModifier = GlanceModifier) {
    if (!shown.ui.card.coverTakesOverlay) {
        MemoryCover(shown, cover, modifier)
        return
    }
    val outX = emblem * 0.3f
    val outY = emblem * 0.24f
    Box(modifier = modifier.size(cover + outX, cover + outY)) {
        MemoryCover(shown, cover)
        Box(modifier = GlanceModifier.fillMaxSize().padding(start = cover + outX - emblem, top = cover + outY - emblem)) {
            MemoryEmblem(shown, emblem)
        }
    }
}

@Composable
private fun ShuffleKey(shown: MemoryShown, ink: MemoryInk, size: Dp) {
    val context = LocalContext.current
    WidgetRoundKey(
        size = size,
        icon = SymbolsR.drawable.ic_yoin_refresh,
        color = ink.button,
        iconColor = ink.ink,
        description = context.getString(R.string.widget_cd_shuffle_memory),
        modifier = GlanceModifier.clickable(
            actionRunCallback<MemoryOffsetAction>(
                actionParametersOf(MemoryOffsetAction.OffsetParam to MemoryWidgetPick.shuffled(shown.ui.offset)),
            ),
        ),
    )
}

@Composable
private fun TitleText(shown: MemoryShown, ink: MemoryInk, size: Float, lines: Int) {
    val card = shown.ui.card
    Text(
        card.title,
        maxLines = lines,
        style = if (card.titled) serif(ink.ink, size) else widgetText(ink.ink, size.sp, FontWeight.Medium),
    )
}

private fun MemoryCard.albumLine(): String = listOfNotNull(albumName.takeIf { titled }, artistName).joinToString(" · ")

// ── layouts ──────────────────────────────────────────────────────────────────────────────────────────────

/**
 * 2×2: framed on the album's own tinted card surface — a big cover bottom-left and the ScoreEmblem top-right.
 * The emblem bites the cover's corner when overlays are allowed, or stays cleanly apart on Spotify covers
 * ([MemoryAnchorLayout]).
 */
@Composable
private fun MemoryAnchor(size: DpSize, shown: MemoryShown) {
    val context = LocalContext.current
    val card = shown.ui.card
    val ink = shown.palette.ink()
    val s = (min(size.width.value, size.height.value) - 24f).coerceAtLeast(80f).dp
    val u = s.value / MemoryAnchorLayout.GRID
    val layout = MemoryAnchorLayout.of(card.coverTakesOverlay)
    Box(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground().widgetSurface(ink.bg)
            .clickable(actionStartActivity(WidgetIntents.openMemory(context, card.sessionId, card.ledgerKey))),
        contentAlignment = Alignment.Center,
    ) {
        Box(modifier = GlanceModifier.size(s)) {
            Box(modifier = GlanceModifier.fillMaxSize().padding(start = (layout.cover.left * u).dp, top = (layout.cover.top * u).dp)) {
                MemoryCover(shown, (layout.cover.size * u).dp)
            }
            Box(modifier = GlanceModifier.fillMaxSize().padding(start = (layout.emblem.left * u).dp, top = (layout.emblem.top * u).dp)) {
                MemoryEmblem(shown, (layout.emblem.size * u).dp)
            }
        }
    }
}

/**
 * Safe excerpt line count for [MemoryWide] using CJK-realistic line metrics so the last line never clips
 * vertically at the bottom edge of 3×2 or 4×2 cells.
 */
internal fun memoryWideExcerptLines(
    availableHeightDp: Float,
    topRowHeightDp: Float,
    titleLines: Int,
    titleSizeSp: Float,
    hasAlbumLine: Boolean,
): Int {
    val titleLineHeight = titleSizeSp * 1.52f
    val albumHeight = if (hasAlbumLine) 20f else 0f
    val remaining = availableHeightDp - topRowHeightDp - titleLines * titleLineHeight - albumHeight - 8f
    return (remaining / 21f).toInt().coerceIn(0, 2)
}

/** 3×2 & 4×2: one memory — cover (+ emblem), when you heard it, the title, the album, an excerpt; shuffle. */
@Composable
private fun MemoryWide(size: DpSize, shown: MemoryShown) {
    val context = LocalContext.current
    val card = shown.ui.card
    val ink = shown.palette.ink()
    // Spotify puts both the score emblem and shuffle key on the top row, so treat <= 330dp as compact there.
    val narrow = size.width < if (card.coverTakesOverlay) 300.dp else 330.dp
    val verticalPad = 14f
    val innerHeight = (size.height.value - verticalPad * 2f).coerceAtLeast(80f)
    val cover = min(innerHeight, size.width.value * if (narrow) 0.34f else 0.40f)
        .coerceIn(76f, if (narrow) 108f else 128f).dp
    val horizontalPad = if (narrow) 12f else 16f
    val gap = if (narrow) 10f else 14f
    val textWidth = (size.width.value - horizontalPad * 2f - cover.value - (if (card.coverTakesOverlay) 14f else 0f) - gap)
        .coerceAtLeast(80f)
    val titleSize = if (narrow || textWidth < 155f) 16f else 18f
    val titleLines = if (MemorySentences.weightedLength(card.title) * titleSize * 1.08f > textWidth) 2 else 1
    val topControlSize = if (narrow) 30.dp else 34.dp
    val album = card.albumLine()
    val excerptLines = memoryWideExcerptLines(
        availableHeightDp = innerHeight,
        topRowHeightDp = topControlSize.value,
        titleLines = titleLines,
        titleSizeSp = titleSize,
        hasAlbumLine = album.isNotBlank(),
    )
    val excerpt = card.excerptFor(textWidth, 12.5f, excerptLines)
    Box(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground().widgetSurface(ink.bg)
            .clickable(actionStartActivity(WidgetIntents.openMemory(context, card.sessionId, card.ledgerKey))),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxSize().padding(horizontal = horizontalPad.dp, vertical = verticalPad.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MemoryCoverWithEmblem(shown, cover, emblem = if (narrow) 44.dp else 50.dp)
            Spacer(modifier = GlanceModifier.width(gap.dp))
            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        context.heardText(card.lastHeardAt).orEmpty(),
                        maxLines = 1,
                        style = widgetText(ink.sub, if (narrow) 11.sp else 12.sp),
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    if (!card.coverTakesOverlay) {
                        MemoryEmblem(shown, topControlSize)
                        Spacer(modifier = GlanceModifier.width(if (narrow) 6.dp else 8.dp))
                    }
                    ShuffleKey(shown, ink, topControlSize)
                }
                Spacer(modifier = GlanceModifier.height(2.dp))
                TitleText(shown, ink, titleSize, 2)
                if (album.isNotBlank()) Text(album, maxLines = 1, style = widgetText(ink.sub, 12.sp))
                if (excerpt != null && excerptLines > 0) {
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    Text(excerpt, maxLines = excerptLines, style = widgetText(ink.ink, 12.5.sp))
                }
            }
        }
    }
}

/** 4×3 & 4×4: the memory large with its excerpt, and a timeline of recent memories (tap one to show it here). */
@Composable
private fun MemoryLarge(size: DpSize, shown: MemoryShown) {
    val context = LocalContext.current
    val card = shown.ui.card
    val ink = shown.palette.ink()
    val hasTimeline = shown.ui.timeline.size > 1
    val cover = min((size.width.value - 36f) * 0.42f, size.height.value * if (hasTimeline) 0.36f else 0.42f)
        .coerceIn(88f, 144f).dp
    val open = actionStartActivity(WidgetIntents.openMemory(context, card.sessionId, card.ledgerKey))
    val excerptLines = if (hasTimeline && size.height < 340.dp) 2 else 3
    Column(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground().widgetSurface(ink.bg).padding(16.dp),
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            MemoryCoverWithEmblem(shown, cover, emblem = 56.dp, modifier = GlanceModifier.clickable(open))
            Spacer(modifier = GlanceModifier.width(12.dp))
            Column(modifier = GlanceModifier.defaultWeight().clickable(open)) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        context.heardText(card.lastHeardAt).orEmpty(),
                        maxLines = 1,
                        style = widgetText(ink.sub, 12.sp),
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    if (!card.coverTakesOverlay) {
                        MemoryEmblem(shown, 36.dp)
                        Spacer(modifier = GlanceModifier.width(6.dp))
                    }
                    ShuffleKey(shown, ink, 36.dp)
                }
                Spacer(modifier = GlanceModifier.height(4.dp))
                TitleText(shown, ink, 18f, 3)
                val album = card.albumLine()
                if (album.isNotBlank()) {
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Text(album, maxLines = 2, style = widgetText(ink.sub, 12.sp))
                }
            }
        }
        card.excerptFor(size.width.value - 32f, 14f, excerptLines)?.let {
            Spacer(modifier = GlanceModifier.height(10.dp))
            Text(it, maxLines = excerptLines, style = widgetText(ink.ink, 14.sp), modifier = GlanceModifier.clickable(open))
        }
        Spacer(modifier = GlanceModifier.defaultWeight())
        if (hasTimeline) MemoryTimeline(size, shown, ink)
    }
}

@Composable
private fun MemoryTimeline(size: DpSize, shown: MemoryShown, ink: MemoryInk) {
    val context = LocalContext.current
    val ui = shown.ui
    val bitmaps = shown.bitmaps
    val count = ui.timeline.size
    val slot = ((size.width.value - 36f) / count).dp
    val cover = (slot.value - 10f).coerceIn(28f, 48f).dp
    val dot = bitmaps.of("dot") { WidgetArt.mask(WidgetShapes.Circle, bitmaps.px(8f)) }
    val now = System.currentTimeMillis()
    Box(modifier = GlanceModifier.fillMaxWidth()) {
        Column(modifier = GlanceModifier.fillMaxWidth()) {
            Spacer(modifier = GlanceModifier.height(cover + 9.dp))
            Box(modifier = GlanceModifier.fillMaxWidth().height(2.dp).background(ink.sub)) {}
        }
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            ui.timeline.forEachIndexed { i, item ->
                val current = item.orderIndex == ui.pickedIndex
                val target = MemoryWidgetPick.offsetFor(item.orderIndex, ui.count, ui.epochDay)
                Column(
                    modifier = GlanceModifier.width(slot).clickable(
                        actionRunCallback<MemoryOffsetAction>(actionParametersOf(MemoryOffsetAction.OffsetParam to target)),
                    ).semantics { contentDescription = item.albumName },
                ) {
                    val bitmap = shown.timeline.getOrNull(i)
                    if (bitmap != null) {
                        Image(
                            provider = ImageProvider(
                                bitmaps.of("timeline:${item.sessionId}:${cover.value}:$current") {
                                    val art = WidgetArt.rounded(bitmap, bitmaps.px(cover.value), bitmaps.px(4f).toFloat(), android.graphics.Color.GRAY)
                                    if (current) art else art.faded(0.5f)
                                },
                            ),
                            contentDescription = null,
                            modifier = GlanceModifier.size(cover),
                        )
                    } else {
                        Box(modifier = GlanceModifier.size(cover).widgetPanel(ink.button, 4.dp)) {}
                    }
                    Spacer(modifier = GlanceModifier.height(5.dp))
                    Image(provider = ImageProvider(dot), contentDescription = null, colorFilter = ColorFilter.tint(if (current) ink.ink else ink.sub), modifier = GlanceModifier.size(8.dp))
                    Spacer(modifier = GlanceModifier.height(4.dp))
                    Text(
                        context.lastHeardText(item.lastHeardAt, now).orEmpty(),
                        maxLines = 2,
                        style = widgetText(if (current) ink.ink else ink.sub, 10.sp, if (current) FontWeight.Medium else FontWeight.Normal),
                    )
                }
            }
        }
    }
}

/** [this] at [alpha] (RemoteViews images have no alpha of their own). */
private fun Bitmap.faded(alpha: Float): Bitmap {
    val out = createBitmap(width, height)
    android.graphics.Canvas(out).drawBitmap(this, 0f, 0f, Paint().apply { this.alpha = (alpha * 255).toInt() })
    return out
}

/** The picker's stand-in before there is any memory (Android 15+ generated preview). */
internal object MemorySample {
    fun ui(context: Context): MemoryWidgetUi = MemoryWidgetUi(
        card = MemoryCard(
            sessionId = 0L,
            albumId = com.gpo.yoin.data.model.MediaId("preview", "memory"),
            title = context.getString(R.string.widget_preview_memory_title),
            titled = true,
            albumName = context.getString(R.string.widget_preview_title),
            artistName = context.getString(R.string.widget_preview_artist),
            coverUrl = null,
            score = 8.6f,
            scoreKind = ScoreEmblemKind.Album,
            trackRated = List(10) { it < 9 },
            lastHeardAt = null,
            excerpts = emptyList(),
        ),
        timeline = emptyList(),
        count = 1,
        epochDay = 0L,
        offset = 0,
    )
}

/**
 * The old 2×2 Cookie12 badge: the score in the middle (unrated: the time since), the time and the title running
 * round it. The Tips demo still draws its Memory widget with it; the widget itself now wears the ScoreEmblem.
 */
internal fun memoryAnchorBadge(
    sizePx: Int,
    unitPx: Float,
    palette: WidgetPalette,
    score: Float?,
    lastHeard: String?,
    title: String,
): Bitmap = WidgetArt.cookieBadge(
    sizePx = sizePx,
    fill = palette.accent,
    ink = palette.deep,
    center = score?.widgetScoreText() ?: (lastHeard ?: "").uppercase(Locale.getDefault()).replace(' ', '\n').take(24),
    centerSizePx = (if (score != null) 30f else 12f) * unitPx,
    ring = listOfNotNull(if (score != null) lastHeard else null, title)
        .joinToString(separator = "  •  ", postfix = "  •  ")
        .uppercase(Locale.getDefault()),
    ringSizePx = 8f * unitPx,
)
