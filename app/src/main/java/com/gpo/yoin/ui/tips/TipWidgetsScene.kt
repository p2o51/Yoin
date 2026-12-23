package com.gpo.yoin.ui.tips

import android.content.Context
import android.graphics.Bitmap
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.glance.GlanceId
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.component.ScoreEmblemKind
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.widget.ContinuePlayingArt
import com.gpo.yoin.widget.ContinuePlayingContent
import com.gpo.yoin.widget.ContinuePlayingLead
import com.gpo.yoin.widget.ContinuePlayingMode
import com.gpo.yoin.widget.ContinuePlayingOpen
import com.gpo.yoin.widget.ContinuePlayingPlay
import com.gpo.yoin.widget.ContinuePlayingUi
import com.gpo.yoin.widget.InboxWidgetContent
import com.gpo.yoin.widget.MemoryCard
import com.gpo.yoin.widget.MemoryContent
import com.gpo.yoin.widget.MemoryShown
import com.gpo.yoin.widget.MemoryWidgetUi
import com.gpo.yoin.widget.WidgetArt
import com.gpo.yoin.widget.WidgetBitmaps
import com.gpo.yoin.widget.WidgetEntity
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The home-screen widgets: a home screen in the little phone, Yoin's icon on it. The dot holds an empty spot, the
 * system's widget list comes up with Yoin's three under the labels and descriptions that list shows, and the dot
 * holds each one and carries it onto the screen (a tap on one places it too).
 *
 * The widgets are the real ones: their Glance content over the made-up albums, composed to RemoteViews at the
 * size they have here and applied as a launcher applies them ([DemoWidgetView]). They take no touches, so nothing
 * in them opens or plays.
 */
@Composable
internal fun HomeScreenWidgetsDemo(playing: Boolean) {
    var listOpen by remember { mutableStateOf(false) }
    var placed by remember { mutableStateOf(emptySet<DemoWidget>()) }
    // The widget under the dot, and where the dot is (fractions of the phone).
    var carried by remember { mutableStateOf<DemoWidget?>(null) }
    var carriedAt by remember { mutableStateOf(Offset.Zero) }
    var slotCentre by remember { mutableStateOf(Offset.Zero) }
    var screen by remember { mutableStateOf(IntSize.Zero) }
    val views = rememberDemoWidgetViews()
    DemoPhone(playing = playing, script = {
        listOpen = false
        carried = null
        placed = emptySet()
        delay(200)
        DemoWidget.entries.forEach { widget ->
            moveTo(EmptySpotFx, EmptySpotFy)
            hold { listOpen = true }
            // The list is up before the dot goes to it.
            delay(ListRiseMs)
            moveTo(widget.listKey)
            // As a launcher does: held, the widget comes off the list, the list steps aside, and it lands where
            // the dot lets go.
            hold(keepDown = true) {
                slotCentre = at(widget.slotKey)
                carriedAt = Offset(x.value, y.value)
                carried = widget
                placed = placed + widget
            }
            drag(slotCentre.x, slotCentre.y, DragMs) { progress ->
                carriedAt = Offset(x.value, y.value)
                if (progress > 0.1f) listOpen = false
            }
            carried = null
            delay(500)
        }
        lift()
        delay(400)
    }) {
        DemoHomeScreen(
            onLongPress = { listOpen = true },
            modifier = Modifier.onSizeChanged { screen = it },
        )
        DemoWidget.entries.forEach { widget ->
            key(widget) {
                DemoWidgetSlot(
                    visible = widget in placed,
                    view = views?.get(widget),
                    widget = widget,
                    // Over the list while it is carried off it.
                    modifier = Modifier.zIndex(if (carried == widget) 2f else 0f),
                    shift = {
                        if (carried == widget) {
                            Offset(
                                (carriedAt.x - slotCentre.x) * screen.width,
                                (carriedAt.y - slotCentre.y) * screen.height,
                            )
                        } else {
                            Offset.Zero
                        }
                    },
                )
            }
        }
        Box(modifier = Modifier.matchParentSize().zIndex(1f)) {
            DemoWidgetList(
                open = listOpen,
                views = views,
                onDismiss = { listOpen = false },
                onPick = { widget ->
                    placed = placed + widget
                    listOpen = false
                },
            )
        }
    }
}

/**
 * Yoin's three widgets at the size the launcher first places them (their provider info's cells, on this home
 * screen's 4-cell grid), in the list's order, with the label and description the widget list reads from the app.
 */
private enum class DemoWidget(
    @StringRes val label: Int,
    @StringRes val description: Int,
    val size: DpSize,
    val top: Dp,
    /** How much smaller the list previews it. */
    val previewScale: Float,
) {
    ContinuePlaying(R.string.widget_play_label, R.string.widget_play_description, DpSize(328.dp, 92.dp), 56.dp, 0.86f),
    Inbox(R.string.widget_inbox_label, R.string.widget_inbox_description, DpSize(328.dp, 92.dp), 160.dp, 0.86f),
    Memories(R.string.widget_memory_label, R.string.widget_memory_description, DpSize(158.dp, 192.dp), 264.dp, 0.68f),
    ;

    val listKey get() = "widget-$name"
    val slotKey get() = "slot-$name"
}

/** A home screen: the wallpaper and Yoin's icon. A long-press anywhere asks for the list. */
@Composable
private fun DemoHomeScreen(onLongPress: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxSize()
            // The dot is primary: the wallpaper is a colour it shows on.
            .background(scheme.outlineVariant)
            .demoLongPress(onLongPress = onLongPress),
    ) {
        Column(
            modifier = Modifier.padding(start = HomeSidePadding + 8.dp, top = HomeIconTop),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DemoAppIcon(size = 56.dp)
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurface,
            )
        }
    }
}

/** [widget]'s place on the home screen. It springs up there, or under the dot ([shift], px) while it is carried. */
@Composable
private fun DemoWidgetSlot(
    visible: Boolean,
    view: RemoteViews?,
    widget: DemoWidget,
    shift: () -> Offset,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .offset(x = HomeSidePadding, y = widget.top)
            .demoTarget(widget.slotKey)
            .size(widget.size),
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = YoinMotion.fadeIn(YoinMotionRole.Standard) +
                YoinMotion.scaleIn(YoinMotionRole.Expressive, initialScale = 0.86f),
            exit = YoinMotion.fadeOut(YoinMotionRole.Standard) +
                YoinMotion.scaleOut(YoinMotionRole.Standard, targetScale = 0.8f),
            modifier = Modifier.graphicsLayer {
                val by = shift()
                translationX = by.x
                translationY = by.y
            },
        ) {
            DemoWidgetView(view, widget.size)
        }
    }
}

/**
 * The system's widget list for Yoin, as a sheet over the home screen: the app, then its three widgets, each under
 * the label and description the list reads from the app. A tap on one puts it on the home screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.DemoWidgetList(
    open: Boolean,
    views: Map<DemoWidget, RemoteViews>?,
    onDismiss: () -> Unit,
    onPick: (DemoWidget) -> Unit,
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
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth().demoSheetFoot(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, top = 20.dp, end = 24.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DemoAppIcon(size = 32.dp)
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                // One card for the app's widgets, as the system's list has it.
                Surface(
                    shape = YoinContainerShapes.Panel,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        DemoWidget.entries.forEach { widget -> DemoWidgetListItem(widget, views?.get(widget)) { onPick(widget) } }
                    }
                }
            }
        }
    }
}

/** One widget of the list: its preview, its label and its description. */
@Composable
private fun DemoWidgetListItem(widget: DemoWidget, view: RemoteViews?, onPick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .handPointer()
            .clickable(onClick = onPick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.demoTarget(widget.listKey)) {
            DemoWidgetView(view, widget.size, scale = widget.previewScale)
        }
        Text(
            text = stringResource(widget.label),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            text = stringResource(widget.description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** A widget applied from its RemoteViews at [size], drawn [scale] times that. It takes no touches. */
@Composable
private fun DemoWidgetView(view: RemoteViews?, size: DpSize, scale: Float = 1f) {
    Box(modifier = Modifier.size(size * scale), contentAlignment = Alignment.Center) {
        if (view != null) {
            key(view) {
                AndroidView(
                    factory = { context -> InertFrame(context).also { it.addView(view.apply(context, it)) } },
                    modifier = Modifier
                        .requiredSize(size)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        },
                )
            }
        }
    }
}

/** A widget's host that lets every touch pass: its buttons would open or play for real. */
private class InertFrame(context: Context) : FrameLayout(context) {
    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = false
}

/** Yoin's launcher icon as a round launcher shows it: the adaptive icon's two layers, their middle two thirds. */
@Composable
internal fun DemoAppIcon(size: Dp, modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(R.drawable.ic_yoin_launcher_background),
            contentDescription = null,
            modifier = Modifier.requiredSize(size * AdaptiveLayerScale),
        )
        Image(
            painter = painterResource(R.drawable.ic_yoin_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.requiredSize(size * AdaptiveLayerScale),
        )
    }
}

/** The three widgets composed once, off the main thread, as Glance composes them for a launcher; null until ready. */
@Composable
private fun rememberDemoWidgetViews(): Map<DemoWidget, RemoteViews>? {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val work = LocalDemoWorkContext.current
    return produceState<Map<DemoWidget, RemoteViews>?>(null, context, configuration) {
        value = withContext(work) {
            DemoWidget.entries.associateWith { widget -> demoGlanceWidget(context, widget).compose(context, size = widget.size) }
        }
    }.value
}

private fun demoGlanceWidget(context: Context, widget: DemoWidget): GlanceAppWidget {
    val art = demoContinuePlayingArt(context)
    val playing = demoContinuePlaying(context)
    val memory = demoMemoryShown(context)
    val content: @Composable () -> Unit = {
        when (widget) {
            DemoWidget.ContinuePlaying -> ContinuePlayingContent(playing, art)
            DemoWidget.Memories -> MemoryContent(memory)
            DemoWidget.Inbox -> InboxWidgetContent()
        }
    }
    return object : GlanceAppWidget() {
        override suspend fun provideGlance(context: Context, id: GlanceId) {
            provideContent { GlanceTheme { content() } }
        }
    }
}

/** Continue playing at rest: the song the made-up listener stopped on. */
private fun demoContinuePlaying(context: Context): ContinuePlayingUi {
    val lead = ContinuePlayingLead(
        title = DemoTrackTitles[0],
        subtitle = context.getString(R.string.widget_continue_from, DemoContinueAlbum.name),
        coverUrl = null,
        entity = WidgetEntity.ALBUM,
    )
    return ContinuePlayingUi(
        mode = ContinuePlayingMode.Resume,
        lead = lead,
        albumLead = lead,
        open = ContinuePlayingOpen.App,
        play = ContinuePlayingPlay.Resume,
        recents = emptyList(),
    )
}

private fun demoContinuePlayingArt(context: Context): ContinuePlayingArt {
    val cover = demoWidgetCover(context, DemoContinueAlbum)
    return ContinuePlayingArt(cover, cover, WidgetArt.palette(cover), emptyList(), WidgetBitmaps(context))
}

private fun demoMemoryShown(context: Context): MemoryShown {
    val card = MemoryCard(
        sessionId = 1L,
        albumId = MediaId.subsonic("tip-album-3"),
        title = DemoMemoryAlbum.name,
        titled = false,
        albumName = DemoMemoryAlbum.name,
        artistName = DemoMemoryAlbum.artist,
        coverUrl = null,
        score = 8.5f,
        scoreKind = ScoreEmblemKind.Album,
        trackRated = List(10) { it < 8 },
        lastHeardAt = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(3),
        excerpts = emptyList(),
    )
    val ui = MemoryWidgetUi(card = card, timeline = emptyList(), count = 6, epochDay = 0L, offset = 0)
    return MemoryShown.of(context, ui, demoWidgetCover(context, DemoMemoryAlbum), timeline = emptyList())
}

private fun demoWidgetCover(context: Context, album: DemoAlbum): Bitmap? {
    val side = WidgetBitmaps(context).px(150f)
    return ContextCompat.getDrawable(context, album.cover)?.toBitmap(side, side, Bitmap.Config.ARGB_8888)
}

private val DemoContinueAlbum = DemoAlbums[2]
private val DemoMemoryAlbum = DemoAlbums[3]

/** An adaptive icon's layers are 108dp for a 72dp icon. */
private const val AdaptiveLayerScale = 108f / 72f

private val HomeSidePadding = 16.dp
private val HomeIconTop = 488.dp

/** An empty spot on the home screen, beside Memories' place; fractions of the phone. */
private const val EmptySpotFx = 0.74f
private const val EmptySpotFy = 0.55f

/** How long the list takes to come up and settle before the dot goes to it. */
private const val ListRiseMs = 350L

/** How long the dot takes to carry a widget from the list to its place. */
private const val DragMs = 700
