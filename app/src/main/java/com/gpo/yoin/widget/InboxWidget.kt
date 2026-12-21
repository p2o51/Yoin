package com.gpo.yoin.widget

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.provideContent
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
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import com.gpo.yoin.BuildConfig
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxFeatures
import com.gpo.yoin.ui.inbox.InboxLaunch
import com.gpo.yoin.symbols.R as SymbolsR

class InboxWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = InboxWidget()
}

/**
 * Inbox (收件箱, YOI-63; three keys since YOI-146): the "+" sheet's colour groups on the home screen — 图像, 听歌识曲
 * (only in a build with a recognizer) and 链接和文本; no file key. Each key opens Library's Inbox with its way already
 * under way: the camera up, the sheet listening, the clipboard read once Yoin is in front (or the field ready to type
 * into when it holds nothing) ([WidgetIntents.openInbox]).
 *
 * No data: it draws the same on every launcher, in the widgets' neutral (wallpaper) colours. One row of round keys
 * when small; keys with their words once there's room (a row of pills, a column of them on a 2×2, tiles under the
 * name on 4×2 and up).
 */
class InboxWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Responsive(setOf(InboxWidgetSizes.Strip, InboxWidgetSizes.Square, WidgetSizes.Wide))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { GlanceTheme { InboxWidgetContent() } }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent { GlanceTheme { InboxWidgetContent() } }
    }
}

/** One of the widget's keys. */
internal data class InboxWidgetKey(val launch: InboxLaunch, @DrawableRes val icon: Int, @StringRes val label: Int)

/** The keys, in the sheet's order; 听歌识曲 only where the build can recognize songs. */
internal fun inboxWidgetKeys(canRecognize: Boolean = InboxFeatures.RECOGNITION_COMPILED || BuildConfig.FAKE_SONG_RECOGNIZER): List<InboxWidgetKey> =
    listOfNotNull(
        InboxWidgetKey(InboxLaunch.Camera, SymbolsR.drawable.ic_yoin_camera, R.string.widget_inbox_image),
        InboxWidgetKey(InboxLaunch.Identify, SymbolsR.drawable.ic_yoin_mic, R.string.widget_inbox_identify).takeIf { canRecognize },
        InboxWidgetKey(InboxLaunch.Text, SymbolsR.drawable.ic_yoin_link, R.string.widget_inbox_text),
    )

/** The Inbox widget's layouts, by the size the launcher gives. */
internal enum class InboxWidgetLayout {
    /** One row, narrow: round keys, no words. */
    Icons,

    /** One row, wide enough: keys with their words (the icon over the word). */
    Pills,

    /** Two rows or more, narrow (2×2), or wide and tall (4×4): the name, then a pill per key, stacked. */
    Stack,

    /** Wide but short (4×2): the name, then a tile per key, icon over its word. */
    Tiles,
}

internal const val INBOX_WIDGET_PILLS_MIN_WIDTH_DP = 300f
internal const val INBOX_WIDGET_STACK_LABEL_MIN_WIDTH_DP = 150f

internal fun inboxWidgetLayout(size: DpSize): InboxWidgetLayout {
    val w = size.width.value
    val h = size.height.value
    return when {
        h < WIDGET_STRIP_MAX_HEIGHT_DP -> if (w < INBOX_WIDGET_PILLS_MIN_WIDTH_DP) InboxWidgetLayout.Icons else InboxWidgetLayout.Pills
        w < WIDGET_SQUARE_MAX_WIDTH_DP || h >= WIDGET_LARGE_MIN_HEIGHT_DP -> InboxWidgetLayout.Stack
        else -> InboxWidgetLayout.Tiles
    }
}

/** The picker's sizes besides [WidgetSizes.Wide]: the 1×4 strip and the 2×2. */
internal object InboxWidgetSizes {
    val Strip = DpSize(320.dp, 84.dp)
    val Square = DpSize(176.dp, 176.dp)
}

@Composable
internal fun InboxWidgetContent(keys: List<InboxWidgetKey> = inboxWidgetKeys()) {
    val size = LocalSize.current
    val surface = GlanceModifier.fillMaxSize().appWidgetBackground().widgetSurface(GlanceTheme.colors.widgetBackground)
    when (inboxWidgetLayout(size)) {
        InboxWidgetLayout.Icons -> Row(
            modifier = surface.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val key = minOf(size.height.value - 20f, (size.width.value - 16f) / keys.size - 6f).coerceIn(36f, 64f).dp
            keys.forEach { k ->
                Box(modifier = GlanceModifier.defaultWeight(), contentAlignment = Alignment.Center) { RoundKey(k, key) }
            }
        }
        InboxWidgetLayout.Pills -> Row(
            modifier = surface.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            keys.forEachIndexed { i, k ->
                if (i > 0) Spacer(modifier = GlanceModifier.width(6.dp))
                StripKey(k, GlanceModifier.defaultWeight().fillMaxHeight())
            }
        }
        InboxWidgetLayout.Stack -> Column(modifier = surface.padding(12.dp)) {
            Title()
            Spacer(modifier = GlanceModifier.height(8.dp))
            val words = size.width.value >= INBOX_WIDGET_STACK_LABEL_MIN_WIDTH_DP
            val large = size.height.value >= WIDGET_LARGE_MIN_HEIGHT_DP
            keys.forEachIndexed { i, k ->
                if (i > 0) Spacer(modifier = GlanceModifier.height(if (large) 8.dp else 6.dp))
                if (words) {
                    PillKey(k, height = 0.dp, GlanceModifier.fillMaxWidth().defaultWeight(), small = !large)
                } else {
                    Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                        RoundKey(k, 40.dp)
                    }
                }
            }
        }
        InboxWidgetLayout.Tiles -> Column(modifier = surface.padding(14.dp)) {
            Title()
            Spacer(modifier = GlanceModifier.height(10.dp))
            Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                keys.forEachIndexed { i, k ->
                    if (i > 0) Spacer(modifier = GlanceModifier.width(8.dp))
                    TileKey(k, GlanceModifier.defaultWeight().fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun Title() {
    val context = LocalContext.current
    Text(
        context.getString(R.string.widget_inbox_label),
        maxLines = 1,
        style = widgetText(GlanceTheme.colors.onSurface, 15.sp, FontWeight.Medium),
        modifier = GlanceModifier.padding(start = 4.dp),
    )
}

private fun keyAction(context: Context, key: InboxWidgetKey) = actionStartActivity(WidgetIntents.openInbox(context, key.launch))

/** A round key, icon only (its word for TalkBack). */
@Composable
private fun RoundKey(key: InboxWidgetKey, size: Dp) {
    val context = LocalContext.current
    WidgetRoundKey(
        size = size,
        icon = key.icon,
        color = GlanceTheme.colors.secondaryContainer,
        iconColor = GlanceTheme.colors.onSecondaryContainer,
        description = context.getString(key.label),
        modifier = GlanceModifier.clickable(keyAction(context, key)),
    )
}

/** A pill: icon and word in a row ([height] 0: whatever the parent gives). */
@Composable
private fun PillKey(key: InboxWidgetKey, height: Dp, modifier: GlanceModifier, small: Boolean) {
    val context = LocalContext.current
    val label = context.getString(key.label)
    val sized = if (height > 0.dp) modifier.height(height) else modifier
    Row(
        modifier = sized
            .widgetPanel(GlanceTheme.colors.secondaryContainer, if (height > 0.dp) height / 2 else 20.dp)
            .clickable(keyAction(context, key))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            provider = ImageProvider(key.icon),
            contentDescription = null,
            colorFilter = ColorFilter.tint(GlanceTheme.colors.onSecondaryContainer),
            modifier = GlanceModifier.size(if (small) 18.dp else 22.dp),
        )
        Spacer(modifier = GlanceModifier.width(if (small) 6.dp else 10.dp))
        Text(label, maxLines = 1, style = widgetText(GlanceTheme.colors.onSecondaryContainer, if (small) 13.sp else 16.sp, FontWeight.Medium))
    }
}

/** The one-row key with its word: the icon over the word, so three fit a 4×1. */
@Composable
private fun StripKey(key: InboxWidgetKey, modifier: GlanceModifier) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .widgetPanel(GlanceTheme.colors.secondaryContainer, 20.dp)
            .clickable(keyAction(context, key))
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            provider = ImageProvider(key.icon),
            contentDescription = null,
            colorFilter = ColorFilter.tint(GlanceTheme.colors.onSecondaryContainer),
            modifier = GlanceModifier.size(20.dp),
        )
        Spacer(modifier = GlanceModifier.height(4.dp))
        Text(
            context.getString(key.label),
            maxLines = 1,
            style = widgetText(GlanceTheme.colors.onSecondaryContainer, 12.sp, FontWeight.Medium).copy(textAlign = TextAlign.Center),
        )
    }
}

/** A tile: the icon on a circle, its word under it. */
@Composable
private fun TileKey(key: InboxWidgetKey, modifier: GlanceModifier) {
    val context = LocalContext.current
    val label = context.getString(key.label)
    Column(
        modifier = modifier
            .widgetPanel(GlanceTheme.colors.secondaryContainer, 20.dp)
            .clickable(keyAction(context, key))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = GlanceModifier.size(TileIcon).widgetPanel(GlanceTheme.colors.secondary, TileIcon / 2),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(key.icon),
                contentDescription = null,
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onSecondary),
                modifier = GlanceModifier.size(TileIcon * 0.48f),
            )
        }
        Spacer(modifier = GlanceModifier.height(8.dp))
        Text(
            label,
            maxLines = 2,
            style = widgetText(GlanceTheme.colors.onSecondaryContainer, 13.sp, FontWeight.Medium).copy(textAlign = TextAlign.Center),
        )
    }
}

private val TileIcon = 44.dp
