package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.LyricsCardContent
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.image.CoverImages
import com.gpo.yoin.desktop.share.LocalShareTideCode
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.action_close
import com.gpo.yoin.desktop.res.lyrics_card
import com.gpo.yoin.desktop.res.share_copy_image
import com.gpo.yoin.desktop.res.share_image_copied
import com.gpo.yoin.desktop.res.share_image_failed
import com.gpo.yoin.desktop.res.share_image_saved
import com.gpo.yoin.desktop.res.share_save_image
import com.gpo.yoin.desktop.share.ShareCardColors
import com.gpo.yoin.desktop.share.ShareCardExport
import com.gpo.yoin.desktop.share.ShareCardFrame
import com.gpo.yoin.desktop.share.ShareCardPng
import com.gpo.yoin.desktop.share.ShareCardTheme
import com.gpo.yoin.desktop.share.ShareDefaultSeed
import com.gpo.yoin.desktop.share.ShareFoot
import com.gpo.yoin.desktop.share.ShareHead
import com.gpo.yoin.desktop.share.shareHeroStyle
import com.gpo.yoin.desktop.theme.LocalYoinDark
import com.gpo.yoin.shared.share.ShareFormat
import com.gpo.yoin.shared.share.ShareRole
import com.gpo.yoin.shared.share.ShareTone
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import java.io.File

/*
 * The lyrics card (Android's share sheet, lyrics tab, Classic layout): the picked lines drawn in the share toolkit's
 * frame (com.gpo.yoin.desktop.share) — the Lyrics role's tones, Card or Story — with cover, title and artist above and
 * the Yoin foot below. The popover offers what a desktop does with a picture: Copy image and Save image…, both through
 * ShareCardExport, like the song and album share images.
 */

object LyricsCardTags {
    const val SURFACE = "lyrics.card"
    const val CARD = "lyrics.card.view"
    const val COPY = "lyrics.card.copy"
    const val SAVE = "lyrics.card.save"
}

/** Where a made card goes: ShareCardExport's clipboard and save dialog. Tests replace them (a headless run has neither). */
object LyricsCardOutput {
    @Volatile
    var copy: (ShareCardPng) -> Boolean = ShareCardExport::copy

    @Volatile
    var save: suspend (png: ShareCardPng, suggestedName: String, dialogTitle: String) -> File? =
        { png, name, title -> ShareCardExport.save(png, name, title) }
}

/** The picked lines in the share frame (Android `LyricsShareCard`, Classic): [format] and [tone] as the listener chose. */
@Composable
fun LyricsShareImage(card: LyricsCardContent, cover: ImageBitmap?, format: ShareFormat, tone: ShareTone, modifier: Modifier = Modifier) {
    ShareCardFrame(format, tone, ShareRole.Lyrics, modifier.testTag(LyricsCardTags.CARD)) { colors, _ ->
        LyricsCardBody(card, cover, colors)
    }
}

/** The card's body: head, the lines at :shared's size with passage gaps and translations, the foot. */
@Composable
private fun LyricsCardBody(card: LyricsCardContent, cover: ImageBitmap?, colors: ShareCardColors) {
    val hero = shareHeroStyle(YoinShareCards.cardLineSizeSp(card.lines))
    Column {
        ShareHead(card.title, card.artist, cover, colors)
        Spacer(Modifier.height(20.dp))
        card.lines.forEachIndexed { i, line ->
            val gap = when {
                i == 0 -> 0.dp
                i in card.passageStarts -> 18.dp
                else -> 6.dp
            }
            Column(Modifier.padding(top = gap)) {
                Text(line, style = hero, color = colors.content)
                card.translations.getOrNull(i)?.let { t ->
                    Text(
                        t, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.secondary, modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        ShareFoot(colors)
    }
}

/** The card's popover: the style (the Lyrics tones, Card / Story), the image as it will be, Copy image (↵) and Save image…. */
@Composable
fun LyricsCardPopover(app: YoinApp, p: Popover.LyricsCard, anchor: Rect, visible: Boolean, onGone: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val dark = LocalYoinDark.current
    var cover by remember(p) { mutableStateOf<ImageBitmap?>(null) }
    var seed by remember(p) { mutableStateOf(ShareDefaultSeed) }
    LaunchedEffect(p) {
        val url = p.card.coverUrl ?: return@LaunchedEffect
        cover = runCatching { CoverImages.load(url, 512) }.getOrNull()
        seed = runCatching { CoverImages.seed(url) }.getOrNull() ?: ShareDefaultSeed
    }
    var format by remember(p) { mutableStateOf(ShareFormat.Card) }
    var tone by remember(p) { mutableStateOf(ShareRole.Lyrics.defaultTone) }
    var busy by remember(p) { mutableStateOf(false) }
    val code = songTideCode(app, p.card.item) { !busy }
    val copied = stringResource(Res.string.share_image_copied)
    val saved = stringResource(Res.string.share_image_saved)
    val failed = stringResource(Res.string.share_image_failed)
    val saveTitle = stringResource(Res.string.share_save_image)
    fun close() {
        if (app.popover == p) app.popover = null
    }
    fun export(save: Boolean) {
        if (busy) return
        busy = true
        val f = format
        val t = tone
        val s = seed
        val art = cover
        val printed = code
        scope.launch {
            val png = runCatching { ShareCardExport.render(f, s, dark, printed) { LyricsShareImage(p.card, art, f, t) } }.getOrNull()
            busy = false
            if (png == null) {
                app.showSnack(failed)
                return@launch
            }
            if (save) {
                LyricsCardOutput.save(png, YoinShareCards.fileName(p.card.title, app.clock()), saveTitle.trimEnd('…', '.')) ?: return@launch
                app.showSnack(saved)
            } else {
                app.showSnack(if (LyricsCardOutput.copy(png)) copied else failed)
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
        shape = YoinShapeTokens.LargeIncreased, width = 420.dp,
        onOutside = { close() },
        modifier = Modifier.testTag(LyricsCardTags.SURFACE),
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.lyrics_card), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface, modifier = Modifier.weight(1f))
                RoundKey(YoinSymbols.Close, stringResource(Res.string.action_close), ::close, keys = "Esc", size = 32.dp, iconSize = 18.dp)
            }
            ShareStyleRow(seed, dark, ShareRole.Lyrics, tone, { tone = it }, format, { format = it })
            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
                ShareFitPreview(maxHeight = 420.dp) {
                    ShareCardTheme(seed, dark) {
                        CompositionLocalProvider(LocalShareTideCode provides code) {
                            Box(Modifier.clip(YoinShapeTokens.Medium)) { LyricsShareImage(p.card, cover, format, tone) }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically,
            ) {
                PopFilledButton(saveTitle, Modifier.testTag(LyricsCardTags.SAVE), container = c.secondaryContainer, content = c.onSecondaryContainer) { export(save = true) }
                Tip(stringResource(Res.string.share_copy_image), RETURN_KEY) {
                    PopFilledButton(stringResource(Res.string.share_copy_image), Modifier.testTag(LyricsCardTags.COPY)) { export(save = false) }
                }
            }
        }
    }
}
