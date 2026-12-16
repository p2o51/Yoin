package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.DesktopLyrics
import com.gpo.yoin.desktop.app.LyricsCardContent
import com.gpo.yoin.desktop.app.MAX_SELECTED_LYRIC_LINES
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.app.pickedInOrder
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackLyrics
import com.gpo.yoin.desktop.ported.component.LyricsListSelection
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.lyrics_card
import com.gpo.yoin.desktop.res.lyrics_copy_line
import com.gpo.yoin.desktop.res.lyrics_copy_picked
import com.gpo.yoin.desktop.res.lyrics_copy_tip
import com.gpo.yoin.desktop.res.lyrics_done
import com.gpo.yoin.desktop.res.lyrics_edit
import com.gpo.yoin.desktop.res.lyrics_find
import com.gpo.yoin.desktop.res.lyrics_none
import com.gpo.yoin.desktop.res.lyrics_none_actions
import com.gpo.yoin.desktop.res.lyrics_paste
import com.gpo.yoin.desktop.res.lyrics_play_from_here
import com.gpo.yoin.desktop.res.lyrics_recenter
import com.gpo.yoin.desktop.res.lyrics_select
import com.gpo.yoin.desktop.res.lyrics_select_count
import com.gpo.yoin.desktop.res.lyrics_select_hint
import com.gpo.yoin.desktop.res.lyrics_select_line
import com.gpo.yoin.desktop.res.lyrics_share_image
import com.gpo.yoin.desktop.res.lyrics_tools
import com.gpo.yoin.desktop.res.lyrics_translate
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberTranslateSymbolPainter
import org.jetbrains.compose.resources.stringResource

/*
 * The lyric tools on the desktop (Android's LyricsActionBar + LyricsSelectionBar, in the desktop's idiom): a small pill of
 * round keys — Find lyrics · Translate · Back to current line (while the list doesn't follow) · Select — that becomes the
 * pick's bar in select mode — Done · "3 / 15" · Copy · Lyrics card · Edit lyrics. It sits at the foot of the right panel's
 * Lyrics tab and beside Focus's leave key. Lines are picked with a click in select mode, ⇧-click, ⌘-click or a drag; a
 * right-click on a line has its menu (Play from here, Copy line, Select, Find / Edit lyrics). Nothing is a bottom sheet:
 * Find lyrics, Edit lyrics and the card are popovers hung on the pill ([LyricsPopovers.kt]).
 */

object LyricsToolTags {
    const val PILL = "lyrics.tools"
    const val FIND = "lyrics.tools.find"
    const val TRANSLATE = LyricsKeyTags.TRANSLATE
    const val RECENTER = "lyrics.tools.recenter"
    const val SELECT = "lyrics.tools.select"
    const val DONE = "lyrics.pick.done"
    const val COUNT = "lyrics.pick.count"
    const val COPY = "lyrics.pick.copy"
    const val CARD = "lyrics.pick.card"
    const val EDIT = "lyrics.pick.edit"
    const val EMPTY_FIND = "lyrics.empty.find"
    const val EMPTY_PASTE = "lyrics.empty.paste"
}

/**
 * The lyric tools for the playing song ([item]), registered as popover anchor [anchorId]. [hasLines]: the song's lyrics
 * are in. [container]: the pill's fill.
 */
@Composable
fun LyricsToolPill(
    app: YoinApp,
    item: TrackItem,
    anchorId: String,
    hasLines: Boolean,
    synced: Boolean,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    keySize: Dp = 36.dp,
    iconSize: Dp = 20.dp,
    tipAbove: Boolean = true,
) {
    val tools = app.lyricTools
    val name = stringResource(Res.string.lyrics_tools)
    Box(
        modifier.testTag(LyricsToolTags.PILL).semantics { contentDescription = name }.popAnchor(app, anchorId)
            .clip(YoinShapeTokens.Full).background(container).padding(4.dp),
    ) {
        AnimatedContent(
            tools.selecting,
            transitionSpec = { fadeIn(YoinMotion.defaultEffectsSpec()) togetherWith fadeOut(YoinMotion.fastEffectsSpec()) },
            contentAlignment = Alignment.Center,
        ) { selecting ->
            if (selecting) {
                PickBar(app, item, anchorId, keySize, iconSize, tipAbove)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    RoundKey(
                        YoinSymbols.Search, stringResource(Res.string.lyrics_find), { app.findLyrics(anchorId) },
                        modifier = Modifier.testTag(LyricsToolTags.FIND), selected = (app.popover as? Popover.FindLyrics)?.anchor == anchorId,
                        size = keySize, iconSize = iconSize, tipAbove = tipAbove, fire = ClickFire.Press,
                    )
                    RoundKey(
                        rememberTranslateSymbolPainter(app.translating), stringResource(Res.string.lyrics_translate), { app.translateLyrics() },
                        modifier = Modifier.testTag(LyricsToolTags.TRANSLATE), keys = "$CMD T", selected = app.showTranslation,
                        enabled = hasLines, size = keySize, iconSize = iconSize, tipAbove = tipAbove,
                    )
                    AnimatedVisibility(
                        hasLines && synced && !tools.following,
                        enter = expandHorizontally(YoinMotion.spatialSpring(), expandFrom = Alignment.Start) + fadeIn(YoinMotion.defaultEffectsSpec()),
                        exit = shrinkHorizontally(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Start) + fadeOut(YoinMotion.fastEffectsSpec()),
                    ) {
                        RoundKey(
                            YoinSymbols.Recenter, stringResource(Res.string.lyrics_recenter), { tools.recenter() },
                            modifier = Modifier.testTag(LyricsToolTags.RECENTER), size = keySize, iconSize = iconSize, tipAbove = tipAbove,
                        )
                    }
                    RoundKey(
                        YoinSymbols.Check, stringResource(Res.string.lyrics_select), { tools.enterSelect() },
                        modifier = Modifier.testTag(LyricsToolTags.SELECT), enabled = hasLines,
                        size = keySize, iconSize = iconSize, tipAbove = tipAbove,
                    )
                    // Sing (the Mac): the 5th key, or its capsule while on.
                    SingKey(app, keySize, iconSize, tipAbove)
                }
            }
        }
    }
}

/** Select mode's bar (Android LyricsSelectionBar): Done, how many lines are picked, Copy, Lyrics card, Edit lyrics. */
@Composable
private fun PickBar(app: YoinApp, item: TrackItem, anchorId: String, keySize: Dp, iconSize: Dp, tipAbove: Boolean) {
    val tools = app.lyricTools
    val count = tools.selected.size
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Tip(stringResource(Res.string.lyrics_done), "Esc", above = tipAbove) {
            Box(
                Modifier.testTag(LyricsToolTags.DONE).clip(YoinShapeTokens.Full).background(c.primary)
                    .desktopClickable(focusShape = YoinShapeTokens.Full) { tools.exitSelect() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(stringResource(Res.string.lyrics_done), style = MaterialTheme.typography.labelLarge, color = c.onPrimary)
            }
        }
        Text(
            when {
                tools.hitLimit || count >= MAX_SELECTED_LYRIC_LINES -> stringResource(Res.string.lyrics_select_count, MAX_SELECTED_LYRIC_LINES, MAX_SELECTED_LYRIC_LINES)
                count == 0 -> stringResource(Res.string.lyrics_select_hint)
                else -> stringResource(Res.string.lyrics_select_count, count, MAX_SELECTED_LYRIC_LINES)
            },
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = if (tools.hitLimit) c.error else c.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.testTag(LyricsToolTags.COUNT).widthIn(min = 52.dp).padding(horizontal = 8.dp),
        )
        RoundKey(
            YoinSymbols.Copy, stringResource(Res.string.lyrics_copy_tip), { tools.copy() },
            modifier = Modifier.testTag(LyricsToolTags.COPY), keys = "$CMD C", enabled = count > 0,
            size = keySize, iconSize = iconSize, tipAbove = tipAbove,
        )
        RoundKey(
            YoinSymbols.Image, stringResource(Res.string.lyrics_card), { app.openLyricsCard(anchorId) },
            modifier = Modifier.testTag(LyricsToolTags.CARD), enabled = count > 0,
            selected = app.popover is Popover.LyricsCard, size = keySize, iconSize = iconSize, tipAbove = tipAbove, fire = ClickFire.Press,
        )
        RoundKey(
            YoinSymbols.Edit, stringResource(Res.string.lyrics_edit), { tools.exitSelect(); app.editLyrics(anchorId) },
            modifier = Modifier.testTag(LyricsToolTags.EDIT), size = keySize, iconSize = iconSize, tipAbove = tipAbove, fire = ClickFire.Press,
        )
    }
}

/** No lyrics for the song: say so, and offer Find lyrics and Paste lyrics (Android's ✓ opened the editor here). */
@Composable
fun NoLyrics(app: YoinApp, anchorId: String, modifier: Modifier = Modifier, ink: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(Res.string.lyrics_none), style = MaterialTheme.typography.titleSmall, color = ink, textAlign = TextAlign.Center)
            Text(
                stringResource(Res.string.lyrics_none_actions), style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.8f),
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.popAnchor(app, anchorId)) {
                YoinTonalButton({ app.findLyrics(anchorId) }, Modifier.testTag(LyricsToolTags.EMPTY_FIND)) { Text(stringResource(Res.string.lyrics_find)) }
                YoinOutlinedButton({ app.editLyrics(anchorId) }, Modifier.testTag(LyricsToolTags.EMPTY_PASTE)) { Text(stringResource(Res.string.lyrics_paste)) }
            }
        }
    }
}

/** The [LyricsListSelection] of the lyric tools: clicks, ⇧ / ⌘ clicks and drags pick lines; a right-click opens the line's menu. */
@Composable
fun rememberLyricsSelection(app: YoinApp, lyrics: TrackLyrics?): LyricsListSelection {
    val tools = app.lyricTools
    val labels = lyricLineLabels()
    return LyricsListSelection(
        selecting = tools.selecting,
        selected = tools.selected,
        onClick = { line, shift, _ -> if (shift) tools.extend(line) else tools.toggle(line) },
        onDrag = tools::dragPick,
        onMenu = { line, at -> lyrics?.let { app.openMenu(lyricLineMenu(app, labels, it, line, at)) } },
    )
}

/** The right-click menu's words, read in composition (the menu is built in a pointer handler). */
class LyricLineLabels(
    val playFromHere: String,
    val copyLine: String,
    val copyPicked: String,
    val select: String,
    val share: String,
    val find: String,
    val edit: String,
    val translate: String,
)

@Composable
fun lyricLineLabels() = LyricLineLabels(
    stringResource(Res.string.lyrics_play_from_here), stringResource(Res.string.lyrics_copy_line),
    stringResource(Res.string.lyrics_copy_picked), stringResource(Res.string.lyrics_select_line),
    stringResource(Res.string.lyrics_share_image),
    stringResource(Res.string.lyrics_find) + "…", stringResource(Res.string.lyrics_edit) + "…",
    stringResource(Res.string.lyrics_translate),
)

/**
 * A lyric line's menu: Play from here (synced) · Copy line / Copy picked lines · Share as image… (the line, or the pick it
 * is in, as a lyrics card) · Select · Translate · Find lyrics… · Edit lyrics….
 */
fun lyricLineMenu(app: YoinApp, l: LyricLineLabels, lyrics: TrackLyrics, line: Int, at: Offset): MenuSpec {
    val tools = app.lyricTools
    val ln = lyrics.lyrics?.lines?.getOrNull(line)
    val inPick = tools.selecting && line in tools.selected && tools.selected.size > 1
    return MenuSpec(
        windowPosition = at,
        header = null,
        target = "lyric:$line",
        groups = listOfNotNull(
            ln?.takeIf { lyrics.lyrics?.synced == true }?.let { listOf(MenuAction(YoinSymbols.PlayArrow, l.playFromHere) { tools.follow(); app.player.seekTo(it.timeMs) }) },
            listOfNotNull(
                if (inPick) {
                    MenuAction(YoinSymbols.Copy, l.copyPicked, keys = "$CMD C") { tools.copy() }
                } else {
                    MenuAction(YoinSymbols.Copy, l.copyLine) { tools.copy(setOf(line)) }
                },
                MenuAction(YoinSymbols.Image, l.share) {
                    if (!(tools.selecting && line in tools.selected)) tools.enterSelect(line)
                    app.openLyricsCard(Anchors.MENU_POINT)
                },
                if (tools.selecting) null else MenuAction(YoinSymbols.Check, l.select) { tools.enterSelect(line) },
                MenuAction(null, l.translate, keys = "$CMD T", checked = app.showTranslation) { app.translateLyrics() },
            ),
            listOf(
                MenuAction(YoinSymbols.Search, l.find) { app.findLyrics(Anchors.MENU_POINT) },
                MenuAction(YoinSymbols.Edit, l.edit) { app.editLyrics(Anchors.MENU_POINT) },
            ),
        ),
    )
}

/** The pick frozen for a card (Android `lyricsShareSnapshot`); null with nothing picked. */
fun DesktopLyrics.cardContent(item: TrackItem): LyricsCardContent? {
    val now = current()?.second ?: return null
    val all = now.lyrics?.lines.orEmpty()
    val picked = pickedInOrder(selected, all.size)
    if (picked.isEmpty()) return null
    return LyricsCardContent(
        lines = picked.map { all[it].text },
        translations = picked.map { i -> now.translations[i]?.takeIf { showTranslation && it.isNotBlank() } },
        passageStarts = com.gpo.yoin.shared.share.YoinShareCards.passageStarts(picked, all.size).toSet(),
        title = item.track.title,
        artist = item.track.artist,
        coverUrl = item.track.coverUrl,
    )
}

/** Lyrics card for the pick (the bar's card key): a popover with the card, Copy image and Save image…. */
fun YoinApp.openLyricsCard(anchorId: String) {
    val t = playback.value.current ?: return
    val content = lyricTools.cardContent(itemFor(t)) ?: return
    menu = null
    popover = Popover.LyricsCard(content, anchorId)
}

/** The lines the tools describe for [app]'s playing song: whether they are in and synced (for the pill's keys). */
@Composable
fun rememberLyricsShape(app: YoinApp, item: TrackItem): Pair<Boolean, Boolean> {
    val ly by app.lyrics.collectAsState()
    val shape by remember(app, item.key) {
        derivedStateOf {
            val mine = ly?.takeIf { it.first == item.key }?.second?.lyrics
            (mine?.lines?.isNotEmpty() == true) to (mine?.synced == true)
        }
    }
    return shape
}
