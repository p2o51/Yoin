package com.gpo.yoin.ui.nowplaying

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.launch

/*
 * The album share sheet (YOI-94, owner 2026-12-15): 关于 / 评论 on top (only the tabs the album has; it opens on
 * the one its entry came from), then the preview, 卡片 / Story, the tones, 保存 / 分享 — the song share sheet's
 * frame and controls (ShareSheetFrame, ShareFormatToggle, ShareToneSwatches, ShareActions) and its export (the
 * preview draws through a recorded layer exported as the PNG at the format's fixed size). One layout per tab,
 * so no 版式 row. The images are AlbumShareCards.kt.
 */

/** The album share sheet's tabs ([com.gpo.yoin.shared.share.AlbumShareTab]): 关于 / 评论. */
internal typealias AlbumShareTab = com.gpo.yoin.shared.share.AlbumShareTab

/** The tab's name on the sheet: the scrapbook's own words for the two papers. */
@get:StringRes
internal val AlbumShareTab.label: Int
    get() = when (this) {
        AlbumShareTab.About -> R.string.detail_scrap_about
        AlbumShareTab.Review -> R.string.detail_album_review
    }

/** Everything the album sheet can share, read when it opens. */
@Immutable
internal data class AlbumShareContent(
    val about: AlbumAboutShare?,
    val review: AlbumReviewShare?,
) {
    /** The tabs this album has something for, in order ([YoinShareCards.albumTabs]). */
    val tabs: List<AlbumShareTab>
        get() = YoinShareCards.albumTabs(about?.paragraph, review?.review, review?.score != null)

    /** The album's name, for the file and the caption. */
    val album: AlbumShareAlbum? get() = about?.album ?: review?.album
}

/** An open album sheet's own choices: the tab (null = the one it opened on), Card / Story and the tone picked. */
@Stable
internal class AlbumShareSheetUi {
    var tab: AlbumShareTab? by mutableStateOf(null)
    var format: LyricsShareFormat by mutableStateOf(LyricsShareFormat.Card)
    var tone: ShareTone? by mutableStateOf(null)
}

/** The image of [tab] at its logical size, in [format] and [tone]. */
@Composable
internal fun AlbumShareImage(
    content: AlbumShareContent,
    tab: AlbumShareTab,
    format: LyricsShareFormat,
    tone: ShareTone,
    modifier: Modifier = Modifier,
    exportLayer: GraphicsLayer? = null,
) {
    when (tab) {
        AlbumShareTab.About -> content.about?.let { AlbumAboutShareImage(it, format, modifier, tone, exportLayer) }
        AlbumShareTab.Review -> content.review?.let { AlbumReviewShareImage(it, format, modifier, tone, exportLayer) }
    }
}

/**
 * Share as image for the album: the tab ([initialTab] first, when the album has it), Card / Story, a tone, then
 * Save (to Pictures/Yoin) and Share. Dismisses itself at once when the album has nothing to share.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlbumShareSheet(
    content: AlbumShareContent,
    initialTab: AlbumShareTab,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    ui: AlbumShareSheetUi = remember { AlbumShareSheetUi() },
) {
    val tabs = content.tabs
    val tab = YoinShareCards.albumOpenTab(tabs, ui.tab ?: initialTab)
    val album = content.album
    if (tab == null || album == null) {
        onDismiss()
        return
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberYoinHaptics()
    val format = ui.format
    val tone = YoinShareCards.albumTone(tab, ui.tone)
    var sharing by remember { mutableStateOf(false) }
    var saveStatus by remember { mutableStateOf(SaveStatus.Idle) }
    // One layer per shown image: during a cross-fade both draw, and neither may overwrite the other's recording.
    val layers = remember { mutableMapOf<Pair<AlbumShareTab, LyricsShareFormat>, GraphicsLayer>() }
    val couldntShare = stringResource(R.string.np_share_failed)
    val canSave = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val windowWidth = with(density) { window.width.toDp() }
    val windowHeight = with(density) { window.height.toDp() }
    val wide = windowWidth >= WideSheetMinWidth && windowHeight >= WideSheetMinHeight

    val save: () -> Unit = save@{
        // Save is only offered from Android 10 (MediaStore without a permission).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@save
        if (saveStatus == SaveStatus.Saving || saveStatus == SaveStatus.Saved) return@save
        val layer = layers[tab to format] ?: return@save
        saveStatus = SaveStatus.Saving
        val name = shareFileName(album.title, System.currentTimeMillis(), context.resources)
        scope.launch {
            val saved = layer.exportImage()?.let { saveImageToGallery(context, it, name) } == true
            saveStatus = if (saved) SaveStatus.Saved else SaveStatus.Failed
            if (saved) haptics.performConfirm() else haptics.performReject()
        }
    }
    val share: () -> Unit = share@{
        if (sharing) return@share
        val layer = layers[tab to format] ?: return@share
        sharing = true
        haptics.performConfirm()
        scope.launch {
            val shared = layer.exportImage()?.let { image ->
                shareImageFile(context, image, caption = YoinShareCards.caption(album.title, album.artist))
            } == true
            sharing = false
            if (shared) onDismiss() else onMessage(couldntShare)
        }
    }

    YoinModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = if (wide) WideSheetMaxWidth else BottomSheetDefaults.SheetMaxWidth,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
    ) {
        AlbumShareSheetBody(
            content = content,
            tabs = tabs,
            tab = tab,
            format = format,
            tone = tone,
            layers = layers,
            wide = wide,
            windowHeight = windowHeight,
            navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            title = stringResource(R.string.np_share_sheet_title),
            canSave = canSave,
            saveStatus = saveStatus,
            sharing = sharing,
            onTab = { picked ->
                if (picked != tab) {
                    haptics.performSegmentTick()
                    ui.tab = picked
                    saveStatus = SaveStatus.Idle
                }
            },
            onFormat = { picked ->
                if (picked != format) {
                    haptics.performSegmentTick()
                    ui.format = picked
                    saveStatus = SaveStatus.Idle
                }
            },
            onTone = { picked ->
                if (picked in tab.role.tones() && picked != tone) {
                    haptics.performSegmentTick()
                    ui.tone = picked
                    saveStatus = SaveStatus.Idle
                }
            },
            onSave = save,
            onShare = share,
        )
    }
}

/** The album sheet's content in the song sheet's frame: one column on a phone, two panes at Expanded width. */
@Composable
internal fun AlbumShareSheetBody(
    content: AlbumShareContent,
    tabs: List<AlbumShareTab>,
    tab: AlbumShareTab,
    format: LyricsShareFormat,
    tone: ShareTone,
    layers: MutableMap<Pair<AlbumShareTab, LyricsShareFormat>, GraphicsLayer>,
    wide: Boolean,
    windowHeight: Dp,
    navBottom: Dp,
    title: String,
    canSave: Boolean,
    saveStatus: SaveStatus,
    sharing: Boolean,
    onTab: (AlbumShareTab) -> Unit,
    onFormat: (LyricsShareFormat) -> Unit,
    onTone: (ShareTone) -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    ShareSheetFrame(
        wide = wide,
        windowHeight = windowHeight,
        navBottom = navBottom,
        title = title,
        tabRow = {
            ShareTextTabs(
                items = tabs,
                selected = tab,
                label = { stringResource(it.label) },
                tag = { "$AlbumShareTabTagPrefix${it.name}" },
                onSelect = onTab,
            )
        },
        layouts = null,
        preview = { maxHeight, maxScale ->
            AlbumSharePreview(content, tab, format, tone, layers, maxHeight, maxScale)
        },
        formatAndTones = {
            ShareFormatToggle(selected = format, onSelect = onFormat)
            Spacer(Modifier.height(12.dp))
            ShareToneSwatches(role = tab.role, selected = tone, onSelect = onTone)
        },
        actions = {
            ShareActions(canSave = canSave, saveStatus = saveStatus, sharing = sharing, onSave = onSave, onShare = onShare)
        },
    )
}

/** The preview in a fixed box: the image itself, drawn through its export layer, rounded only here. */
@Composable
private fun AlbumSharePreview(
    content: AlbumShareContent,
    tab: AlbumShareTab,
    format: LyricsShareFormat,
    tone: ShareTone,
    layers: MutableMap<Pair<AlbumShareTab, LyricsShareFormat>, GraphicsLayer>,
    maxHeight: Dp,
    maxScale: Float,
) {
    val sizeSpec = YoinMotion.defaultSpatialSpec<IntSize>(role = YoinMotionRole.Expressive)
    AnimatedContent(
        targetState = tab to format,
        transitionSpec = {
            (
                YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                ) using SizeTransform(clip = false) { _, _ -> sizeSpec }
        },
        contentAlignment = Alignment.Center,
        label = "albumSharePreview",
        modifier = Modifier
            .fillMaxWidth()
            .height(maxHeight)
            .testTag(SharePreviewBoxTag),
    ) { (shownTab, shownFormat) ->
        val key = shownTab to shownFormat
        val layer = rememberGraphicsLayer()
        DisposableEffect(key, layer) {
            layers[key] = layer
            onDispose { if (layers[key] === layer) layers.remove(key) }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AlbumShareImage(
                content = content,
                tab = shownTab,
                format = shownFormat,
                tone = tone,
                exportLayer = layer,
                modifier = Modifier
                    .clip(if (shownFormat == LyricsShareFormat.Story) YoinContainerShapes.Card else YoinContainerShapes.Panel)
                    .scaleDownToFit(maxHeight = maxHeight, maxScale = maxScale)
                    .testTag(SharePreviewTag),
            )
        }
    }
}

internal const val AlbumShareTabTagPrefix = "albumShareTab:"
