package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.app.LyricsCardContent
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.image.CoverImages
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRounded
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.action_close
import com.gpo.yoin.desktop.res.lyrics_card
import com.gpo.yoin.desktop.res.lyrics_card_brand
import com.gpo.yoin.desktop.res.lyrics_card_copied
import com.gpo.yoin.desktop.res.lyrics_card_copy
import com.gpo.yoin.desktop.res.lyrics_card_failed
import com.gpo.yoin.desktop.res.lyrics_card_save
import com.gpo.yoin.desktop.res.lyrics_card_saved
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.skia.EncodedImageFormat
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/*
 * The lyrics card (Android's share sheet, lyrics tab, Classic card in the Soft tone): the picked lines on the cover's
 * primary container, cover + title + artist above them, the Yoin mark below, 360 dp wide and exported 1440 px wide
 * (:shared YoinShareCards). The Mac has no share sheet of its own to hand a picture to, so the card's popover offers what a
 * desktop does with a picture: Copy image (to paste into a chat or a document) and Save image….
 *
 * TODO(#609): this is a stopgap kept to this file. Once PR #609 (`com.gpo.yoin.desktop.share`) is in main, switch it to
 * that toolkit and delete the duplicates here:
 *  - [LyricsCardView] → `ShareCardFrame(ShareFormat.Card, tone, ShareRole.Lyrics) { colors, story -> … }` with
 *    `ShareHead` / `ShareFoot` (the lines' body stays);
 *  - [renderLyricsCard] / [RenderedCard] → `ShareCardExport.render(format, seedArgb, dark) { … }` / `ShareCardPng`;
 *  - [LyricsCardOutput] (clipboard, save dialog) → `ShareCardExport.copy` / `ShareCardExport.save`;
 *  - [cardFileName] → `YoinShareCards.fileName(title, now)`.
 * [LyricsCardPopover] and `Popover.LyricsCard` (the pick bar's card key) stay.
 */

object LyricsCardTags {
    const val SURFACE = "lyrics.card"
    const val CARD = "lyrics.card.view"
    const val COPY = "lyrics.card.copy"
    const val SAVE = "lyrics.card.save"
}

/** Where the card goes once made: the clipboard and a file. Tests replace them (a headless run has neither). */
object LyricsCardOutput {
    @Volatile
    var copyImage: (BufferedImage) -> Unit = ::copyImageToClipboard

    /** Asks where to save [suggested] (a file dialog); null when cancelled. */
    @Volatile
    var chooseFile: (suggested: String) -> Path? = ::chooseSaveFile
}

/** The card itself: Android `LyricsShareCard` (Classic, Soft). [cover]: the cover, already loaded (none: no cover). */
@Composable
fun LyricsCardView(
    card: LyricsCardContent,
    cover: ImageBitmap?,
    modifier: Modifier = Modifier,
    rounded: FontFamily = googleSansFlexRounded(),
    shape: Shape = YoinShapeTokens.ExtraLarge,
    brand: String? = null,
) {
    val c = MaterialTheme.colorScheme
    val ink = c.onPrimaryContainer
    val size = YoinShareCards.cardLineSizeSp(card.lines).sp
    val lineStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = rounded, fontWeight = FontWeight.SemiBold, fontSize = size, lineHeight = 1.3.em)
    Column(
        modifier.testTag(LyricsCardTags.CARD).width(YoinShareCards.cardDesignWidthDp.dp).clip(shape).background(c.primaryContainer).padding(24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (cover != null) {
                Image(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp).clip(YoinArtworkShapes.Thumb))
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(card.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (card.artist.isNotBlank()) {
                    Text(card.artist, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        card.lines.forEachIndexed { i, line ->
            val gap = when {
                i == 0 -> 0.dp
                i in card.passageStarts -> 18.dp
                else -> 6.dp
            }
            Column(Modifier.padding(top = gap)) {
                Text(line, style = lineStyle, color = ink)
                card.translations.getOrNull(i)?.let { t ->
                    Text(
                        t, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = ink.copy(alpha = 0.72f), modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(brand ?: stringResource(Res.string.lyrics_card_brand), style = MaterialTheme.typography.labelLarge.copy(fontFamily = rounded, fontWeight = FontWeight.SemiBold), color = ink)
    }
}

/** The card's popover: the card as it will look, Copy image (⌘C) and Save image…. */
@Composable
fun LyricsCardPopover(app: YoinApp, p: Popover.LyricsCard, anchor: Rect, visible: Boolean, onGone: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val rounded = googleSansFlexRounded()
    val brand = stringResource(Res.string.lyrics_card_brand)
    var cover by remember(p) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(p) {
        val url = p.card.coverUrl ?: return@LaunchedEffect
        cover = runCatching { CoverImages.load(url, COVER_PX) }.getOrNull()
    }
    var busy by remember(p) { mutableStateOf(false) }
    fun close() {
        if (app.popover == p) app.popover = null
    }
    fun export(save: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            val image = runCatching { renderLyricsCard(p.card, cover, scheme, type, rounded, brand) }.getOrNull()
            busy = false
            if (image == null) {
                app.showSnack(getString(Res.string.lyrics_card_failed))
                return@launch
            }
            if (save) {
                val target = LyricsCardOutput.chooseFile(cardFileName(p.card.title, app.clock())) ?: return@launch
                val ok = runCatching { Files.write(target, image.png) }.isSuccess
                app.showSnack(if (ok) getString(Res.string.lyrics_card_saved, target.fileName.toString()) else getString(Res.string.lyrics_card_failed))
            } else {
                LyricsCardOutput.copyImage(image.awt)
                app.showSnack(getString(Res.string.lyrics_card_copied))
            }
            close()
            app.lyricTools.exitSelect()
        }
    }
    KeyLayerEffect(app, enabled = visible) { k ->
        when (k.key) {
            PopKey.ESCAPE -> { close(); true }
            PopKey.ENTER, PopKey.CMD_ENTER -> { export(save = false); true }
            else -> false
        }
    }
    AnchoredSurface(
        anchor = anchor, side = lyricsPopSide(p.anchor),
        visible = visible, align = PopAlign.CENTER,
        onGone = { app.returnFocus(p.anchor); onGone() },
        shape = YoinShapeTokens.LargeIncreased, width = 408.dp,
        onOutside = { close() },
        modifier = Modifier.testTag(LyricsCardTags.SURFACE),
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.lyrics_card), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface, modifier = Modifier.weight(1f))
                RoundKey(YoinSymbols.Close, stringResource(Res.string.action_close), ::close, keys = "Esc", size = 32.dp, iconSize = 18.dp)
            }
            Box(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                LyricsCardView(p.card, cover, rounded = rounded)
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically,
            ) {
                PopFilledButton(stringResource(Res.string.lyrics_card_save), Modifier.testTag(LyricsCardTags.SAVE), container = c.secondaryContainer, content = c.onSecondaryContainer) { export(save = true) }
                Tip(stringResource(Res.string.lyrics_card_copy), RETURN_KEY) {
                    PopFilledButton(stringResource(Res.string.lyrics_card_copy), Modifier.testTag(LyricsCardTags.COPY)) { export(save = false) }
                }
            }
        }
    }
}

/** The cover's size in the card (44 dp) at the export's 4×, a cache bucket. */
private const val COVER_PX = 176

/** A rendered card: the PNG bytes and the picture for the clipboard. */
class RenderedCard(val png: ByteArray, val awt: BufferedImage, val width: Int, val height: Int)

/**
 * Renders [card] off screen at the export size (1440 px wide, :shared `cardExportWidthPx`; the height follows the lines) in
 * [scheme] / [type], square-cornered as Android's Card PNG.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun renderLyricsCard(card: LyricsCardContent, cover: ImageBitmap?, scheme: ColorScheme, type: Typography, rounded: FontFamily, brand: String): RenderedCard {
    val widthPx = YoinShareCards.cardExportWidthPx
    val density = Density(widthPx / YoinShareCards.cardDesignWidthDp.toFloat())
    val content: @Composable () -> Unit = {
        MaterialTheme(colorScheme = scheme, typography = type) {
            Box(Modifier.wrapContentHeight()) {
                LyricsCardView(card, cover, rounded = rounded, shape = RectangleShape, brand = brand)
            }
        }
    }
    val probe = ImageComposeScene(widthPx, MAX_CARD_PX, density, content = content)
    val height = try {
        probe.render()
        probe.calculateContentSize().height.coerceIn(1, MAX_CARD_PX)
    } finally {
        probe.close()
    }
    val scene = ImageComposeScene(widthPx, height, density, content = content)
    try {
        val image = scene.render()
        val png = image.encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
        return RenderedCard(png, image.toComposeImageBitmap().toAwtImage(), widthPx, height)
    } finally {
        scene.close()
    }
}

/** The tallest card rendered (15 long lines with translations fit well inside). */
private const val MAX_CARD_PX = 8_000

/** Android `shareFileName`: "Yoin - <title> - <ms>.png" (the title without characters file systems refuse), "Yoin <ms>.png" without one. */
fun cardFileName(title: String?, nowMs: Long): String {
    val t = YoinShareCards.fileTitle(title)
    return if (t.isEmpty()) "Yoin $nowMs.png" else "Yoin - $t - $nowMs.png"
}

private class ImageSelection(private val image: java.awt.Image) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)
    override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
    override fun getTransferData(flavor: DataFlavor): Any = if (flavor == DataFlavor.imageFlavor) image else throw java.awt.datatransfer.UnsupportedFlavorException(flavor)
}

private fun copyImageToClipboard(image: BufferedImage) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(ImageSelection(image), null) }
}

/** macOS's / Windows' save dialog, in Pictures (else home), with [suggested] as the name. */
private fun chooseSaveFile(suggested: String): Path? {
    val home = Paths.get(System.getProperty("user.home"))
    val dir = home.resolve("Pictures").takeIf { Files.isDirectory(it) } ?: home
    val dialog = java.awt.FileDialog(null as java.awt.Frame?, "", java.awt.FileDialog.SAVE)
    dialog.directory = dir.toString()
    dialog.file = suggested
    dialog.isVisible = true
    val name = dialog.file ?: return null
    val folder = dialog.directory ?: dir.toString()
    val withExt = if (name.lowercase().endsWith(".png")) name else "$name.png"
    return Paths.get(folder, withExt)
}
