package com.gpo.yoin.ui.inbox.image

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.pagePieceFace
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxImageUi
import com.gpo.yoin.ui.inbox.imageName
import com.gpo.yoin.ui.inbox.printMemoryKey
import com.gpo.yoin.ui.inbox.shapeKind
import com.gpo.yoin.ui.inbox.squeezeClick
import com.gpo.yoin.ui.settings.SettingsBackButton
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import java.io.File
import kotlinx.coroutines.delay

/** What the opened picture's page can do; the view model's, or nothing (renders). */
interface InboxImageActions {
    fun highlight(key: String) {}
    fun play(key: String) {}
    fun save(key: String) {}
    fun confirm(key: String) {}
    fun tearOff(key: String) {}
    fun openFix(key: String) {}
    fun fixQuery(query: String) {}
    fun runFix() {}
    fun closeFix() {}
    fun pickFix(hit: ImageHitUi) {}
    fun searchElsewhere(query: String) {}
    fun setQuery(query: String) {}
    fun playHit(hit: ImageHitUi) {}
    fun openBigBang() {}
    fun closeBigBang() {}
    fun setCharacters(characters: Boolean) {}
    fun toggleTile(index: Int) {}
    fun pickRange(from: Int, to: Int, adding: Boolean) {}
    fun pickAll() {}
    fun setBigBangQuery(query: String) {}
    fun dismissClipboard() {}
    fun clearReading() {}
    fun reread() {}
    fun lookAgain() {}
    fun reconnect() {}
    fun archive() {}
    fun addAllToPlaylist() {}
}

/**
 * The opened picture (YOI-97): the picture, its songs, 选词 (which opens into word picking in place) and Google
 * Lens. [onLens] hands the picture to Google Lens; [onGoogle] opens a web search for words picked; [onCopy] puts
 * words on the clipboard.
 */
@Composable
fun InboxImageScreen(
    state: InboxImageScreenState,
    actions: InboxImageActions,
    onBack: () -> Unit,
    onLens: () -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
    onGoogle: (String) -> Unit = {},
) {
    BackHandler(enabled = state.fix != null) { actions.closeFix() }
    BackHandler(enabled = state.fix == null && state.bigBang != null) { actions.closeBigBang() }
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        // The page draws its own surface, not a Surface: icons and text without a colour of their own take the
        // theme's on-surface (the default is black, lost on the dark theme).
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Workbench(state, actions, onBack, ImageTools(onLens, onGoogle, onCopy))
            val fix = state.fix
            if (fix != null) FixPanel(fix, actions)
        }
    }
}

/** What the page hands out of the app: the picture to Lens, words to a web search or the clipboard. */
private class ImageTools(val onLens: () -> Unit, val onGoogle: (String) -> Unit, val onCopy: (String) -> Unit)

// ---- The workbench ----

@Composable
private fun Workbench(
    state: InboxImageScreenState,
    actions: InboxImageActions,
    onBack: () -> Unit,
    tools: ImageTools,
) {
    val wide = LocalYoinWindowInfo.current.layoutMode != LayoutMode.Compact
    Column(Modifier.fillMaxSize().topBarsPadding()) {
        TopRow(state, actions, onBack, tools.onCopy)
        if (state.gone) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.inbox_image_gone),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(32.dp),
                )
            }
            return@Column
        }
        // Kept as its one song (YOI-146): the song leads, the picture a thumbnail that opens it whole.
        val hero = state.found.firstOrNull()?.takeIf { state.songFirst }
        var showPicture by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        val picture: @Composable (Dp?) -> Unit = { maxHeight ->
            if (hero == null) {
                PictureWithLines(state, maxHeight = maxHeight)
            } else {
                SongFirstHeader(hero, state, actions, pictureShown = showPicture, onPicture = { showPicture = !showPicture })
                AnimatedVisibility(
                    visible = showPicture,
                    enter = YoinMotion.expandVertically(role = YoinMotionRole.Expressive) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                    exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Expressive) + YoinMotion.fadeOut(role = YoinMotionRole.Standard),
                ) {
                    PictureWithLines(state, maxHeight = maxHeight, modifier = Modifier.padding(top = 12.dp))
                }
            }
        }
        if (wide) {
            // Side by side: the picture (or the song) on the start, its songs and tools on the end.
            Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                    picture(null)
                }
                Column(Modifier.weight(1f).widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                    Panel(state, actions, tools, leadSong = hero?.key)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                picture(520.dp)
                Spacer(Modifier.height(12.dp))
                Panel(state, actions, tools, leadSong = hero?.key)
                Spacer(Modifier.height(24.dp))
            }
        }
        // While picking words, the picker's own field stands in for the dock.
        if (state.bigBang == null) {
            SearchDock(state.query, actions, modifier = Modifier.imePadding().navigationBarsPadding())
        } else {
            Spacer(Modifier.imePadding().navigationBarsPadding())
        }
    }
}

@Composable
private fun TopRow(state: InboxImageScreenState, actions: InboxImageActions, onBack: () -> Unit, onCopy: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SettingsBackButton(onClick = onBack)
        Text(
            text = if (state.filePath != null) imageName(state.asImageUi()) else "",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        )
        if (!state.gone && state.loaded) {
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.handPointer()) {
                    // Its own colour: nothing above it sets one, and the default is black, lost on the dark theme.
                    Icon(
                        YoinSymbols.MoreVertical,
                        contentDescription = stringResource(R.string.inbox_image_more),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                // What the menu showed when it was open: 清除 and 重新识别 change the picture at once, and its rows
                // would go or turn grey while it is still fading.
                val held = remember { arrayOf(state) }
                if (menu) held[0] = state
                YoinDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val shown = held[0]
                    val text = shown.text
                    if (!text.isNullOrBlank()) {
                        YoinDropdownMenuItem(
                            text = stringResource(R.string.inbox_image_copy_text),
                            leadingIcon = { Icon(YoinSymbols.Copy, contentDescription = null) },
                            onClick = {
                                menu = false
                                onCopy(text)
                            },
                        )
                    }
                    YoinDropdownMenuItem(
                        text = stringResource(R.string.inbox_image_reread),
                        leadingIcon = { Icon(YoinSymbols.Refresh, contentDescription = null) },
                        enabled = !shown.reading.working,
                        onClick = {
                            menu = false
                            actions.reread()
                        },
                    )
                    if (!shown.cleared && !shown.reading.working && shown.reading != InboxImageReading.Downloading) {
                        YoinDropdownMenuItem(
                            text = stringResource(R.string.inbox_image_clear),
                            leadingIcon = { Icon(YoinSymbols.DeleteSweep, contentDescription = null) },
                            onClick = {
                                menu = false
                                actions.clearReading()
                            },
                        )
                    }
                    YoinDropdownMenuItem(
                        text = stringResource(R.string.inbox_archive),
                        leadingIcon = { Icon(YoinSymbols.Folder, contentDescription = null) },
                        onClick = {
                            menu = false
                            actions.archive()
                        },
                    )
                }
            }
        }
    }
}

private fun InboxImageScreenState.asImageUi() = InboxImageUi(
    filePath = filePath.orEmpty(),
    width = width,
    height = height,
    screenshot = screenshot,
    appName = appName,
    reading = reading,
)

/**
 * The picture at the page's width, its found songs' lines faintly underlined and the tapped song's lines lit for a
 * moment. [maxHeight]: a long screenshot shows its top, the rest a scroll away on the wide layout.
 */
@Composable
private fun PictureWithLines(state: InboxImageScreenState, maxHeight: Dp?, modifier: Modifier = Modifier) {
    val path = state.filePath ?: return
    val scheme = MaterialTheme.colorScheme
    val matched = state.matchedLines
    val lit = state.songs.firstOrNull { it.key == state.highlight }?.lines.orEmpty().toSet()
    val glow by animateFloatAsState(
        targetValue = if (lit.isEmpty()) 0f else 1f,
        animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
        label = "inboxImageGlow",
    )
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val ratio = if (state.width > 0 && state.height > 0) state.height.toFloat() / state.width else 1f
        val full = maxWidth * ratio
        val shown = if (maxHeight != null) min(full, maxHeight) else full
        val context = LocalPlatformContext.current
        val request = remember(path) {
            // Opened, the page grows out of its print: until the picture is read the wall's smaller one stands here, not
            // an empty box for the print to fade into.
            ImageRequest.Builder(context).data(File(path)).placeholderMemoryCacheKey(printMemoryKey(path)).build()
        }
        Box(Modifier.fillMaxWidth().height(shown).pagePieceFace(PictureCorner).clip(RoundedCornerShape(PictureCorner)).background(scheme.surfaceContainerHigh)) {
            AsyncImage(
                model = request,
                contentDescription = imageName(state.asImageUi()),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.matchParentSize(),
            )
            if (state.lines.isNotEmpty() && state.width > 0) {
                Canvas(Modifier.matchParentSize()) {
                    val scale = size.width / state.width
                    state.lines.forEachIndexed { i, line ->
                        val box = line.scaled(scale)
                        if (i in lit && glow > 0f) {
                            val pad = 4.dp.toPx()
                            drawRoundRect(
                                color = scheme.primary.copy(alpha = 0.22f * glow),
                                topLeft = Offset(box.left - pad, box.top - pad),
                                size = Size(box.width + pad * 2, box.height + pad * 2),
                                cornerRadius = CornerRadius(pad * 2),
                            )
                        }
                        if (i in matched) {
                            val y = box.bottom + 2.dp.toPx()
                            drawLine(
                                color = scheme.primary.copy(alpha = 0.55f),
                                start = Offset(box.left, y),
                                end = Offset(box.right, y),
                                strokeWidth = 2.dp.toPx(),
                            )
                        }
                    }
                }
            }
        }
    }
}

private val PictureCorner = 16.dp

private fun OcrLine.scaled(scale: Float) = Rect(left * scale, top * scale, right * scale, bottom * scale)

/**
 * Under the picture: where reading got, the songs in their three groups, and the ways on: 选词 and Google Lens.
 * When a language model read the names, the songs lead; when only the rules did, picking words is the main way and
 * comes first.
 */
@Composable
private fun ColumnScope.Panel(state: InboxImageScreenState, actions: InboxImageActions, tools: ImageTools, leadSong: String? = null) {
    val scheme = MaterialTheme.colorScheme
    StatusLine(state)
    state.clipboardPrompt?.let { words ->
        Spacer(Modifier.height(10.dp))
        ClipboardPrompt(words, onSearch = { actions.searchElsewhere(words) }, onDismiss = actions::dismissClipboard)
    }
    val wordsFirst = !state.modelRead
    if (wordsFirst) {
        Spacer(Modifier.height(12.dp))
        ImageToolRow(state, actions, tools)
    }
    // The song a song-first page leads with is drawn above, not again here.
    val found = state.found.filterNot { it.key == leadSong }
    val review = state.review
    val notFound = state.notFound
    if (found.isNotEmpty()) {
        // 全部收进歌单 (YOI-97): every song found here, into one playlist; only where something was found.
        Row(verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.inbox_image_section_found)) }
            if (state.canAddAll) AddAllButton(adding = state.addingAll, onClick = actions::addAllToPlaylist)
        }
        found.forEach { song -> SongRow(song, actions) }
    }
    if (review.isNotEmpty()) {
        SectionTitle(stringResource(R.string.inbox_image_section_review))
        review.forEach { song -> SongRow(song, actions) }
    }
    if (notFound.isNotEmpty()) {
        SectionTitle(stringResource(R.string.inbox_image_section_not_found))
        notFound.forEach { song -> NotFoundRow(song, actions) }
    }
    val quiet = when {
        state.reading == InboxImageReading.NoText -> stringResource(R.string.inbox_image_no_text_body)
        state.reading == InboxImageReading.Downloading -> stringResource(R.string.inbox_image_downloading_body)
        state.cleared -> stringResource(R.string.inbox_image_cleared_body)
        state.failed -> stringResource(R.string.inbox_image_failed_body)
        state.reading == InboxImageReading.Done && state.songs.isEmpty() -> stringResource(R.string.inbox_image_none_body)
        else -> null
    }
    if (quiet != null) {
        Spacer(Modifier.height(12.dp))
        Text(quiet, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
    }
    // The names read but not looked for (no account could be asked): the way on first, where it shows without a
    // scroll under a tall picture, then the names.
    when (state.lookupTrouble) {
        ImageLookupTrouble.NoAccount -> {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.inbox_image_no_account), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        ImageLookupTrouble.Reconnect -> {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.home_account_reconnect_needed), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            QuietButton(YoinSymbols.Refresh, stringResource(R.string.home_account_reconnect), onClick = actions::reconnect)
        }
        ImageLookupTrouble.Unreachable -> {
            Spacer(Modifier.height(4.dp))
            QuietButton(YoinSymbols.Refresh, stringResource(R.string.inbox_image_look_again), onClick = actions::lookAgain)
        }
        null -> Unit
    }
    val unlooked = state.unlooked
    if (unlooked.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        unlooked.forEach { song -> NotFoundRow(song, actions) }
    }
    if (state.lookupTrouble == null && state.reading == InboxImageReading.Done && state.songs.isNotEmpty() && found.isEmpty()) {
        Spacer(Modifier.height(4.dp))
        QuietButton(YoinSymbols.Refresh, stringResource(R.string.inbox_image_look_again), onClick = actions::lookAgain)
    }
    if (!wordsFirst) {
        Spacer(Modifier.height(16.dp))
        ImageToolRow(state, actions, tools)
    }
}

/**
 * 选词 as a wide pill with Google Lens as a round button beside it (51's sketch, 2026-12-16). 选词 opens into the
 * word picker in place, the pill growing into it. A picture with no words has only Lens, as a pill of its own.
 */
@Composable
private fun ImageToolRow(state: InboxImageScreenState, actions: InboxImageActions, tools: ImageTools) {
    val words = state.reading != InboxImageReading.NoText && !state.text.isNullOrBlank()
    if (!words) {
        ToolPill(
            YoinSymbols.Camera,
            stringResource(R.string.inbox_image_tools_lens),
            primary = state.reading == InboxImageReading.NoText,
            onClick = tools.onLens,
        )
        return
    }
    val open = state.bigBang != null
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        WordPicker(
            state = state,
            actions = actions,
            tools = tools,
            primary = !state.modelRead || state.found.isEmpty(),
            modifier = Modifier.weight(1f),
        )
        AnimatedVisibility(
            visible = !open,
            enter = YoinMotion.expandHorizontally(role = YoinMotionRole.Standard) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard) + YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            Row {
                Spacer(Modifier.width(10.dp))
                LensButton(onClick = tools.onLens)
            }
        }
    }
}

@Composable
private fun LensButton(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val label = stringResource(R.string.inbox_image_tools_lens)
    Box(
        Modifier
            .size(PickHeight)
            .squeezeClick(label = label, onClick = onClick)
            .clip(CircleShape)
            .background(scheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(YoinSymbols.Camera, contentDescription = label, tint = scheme.onSecondaryContainer, modifier = Modifier.size(24.dp))
    }
}

private val PickHeight = 56.dp

/** About how long the word picker takes to grow open. */
private const val OPEN_SETTLE_MS = 450L

/**
 * A song-first page's head (YOI-146): the song found in the photo, large — its cover (a tap plays), name and artist,
 * 收进资料库, 改 and ✕ — with the picture as a small print beside it; a tap on the print shows the picture whole.
 */
@Composable
private fun SongFirstHeader(
    song: ImageSongUi,
    state: InboxImageScreenState,
    actions: InboxImageActions,
    pictureShown: Boolean,
    onPicture: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .size(SongFirstCover)
                .squeezeClick(label = stringResource(R.string.inbox_play)) {
                    haptics.performClick()
                    actions.play(song.key)
                },
        ) {
            WidgetBackdropArtwork(
                model = song.coverUrl,
                kind = InboxKind.Song.shapeKind(),
                contentDescription = song.title,
                extractBackdropColors = true,
                requestSizePx = 384,
                pressMorph = false,
                modifier = Modifier.matchParentSize(),
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.headlineSmall, color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
            song.artist?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            song.accountName?.let {
                Text(stringResource(R.string.inbox_image_in_account, it), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SaveButton(saved = song.saved, onSave = {
                    haptics.performConfirm()
                    actions.save(song.key)
                })
                IconButton(onClick = { actions.openFix(song.key) }, modifier = Modifier.handPointer()) {
                    Icon(YoinSymbols.Edit, contentDescription = stringResource(R.string.inbox_image_fix), tint = scheme.onSurfaceVariant)
                }
                IconButton(onClick = { actions.tearOff(song.key) }, modifier = Modifier.handPointer()) {
                    Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.inbox_image_tear_off), tint = scheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        val path = state.filePath
        if (path != null) {
            AsyncImage(
                model = File(path),
                contentDescription = imageName(state.asImageUi()),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(SongFirstThumb)
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.surfaceContainerHigh)
                    .then(if (pictureShown) Modifier.background(scheme.primary.copy(alpha = 0.12f)) else Modifier)
                    .squeezeClick(label = stringResource(R.string.inbox_image_open), onClick = onPicture),
            )
        }
    }
}

private val SongFirstCover = 120.dp
private val SongFirstThumb = 64.dp

/**
 * Where reading got while it works, and, when the names were asked of the AI service in Settings, that the text went
 * there. Nothing at all otherwise (reading on the device is the rule, not news).
 */
@Composable
private fun StatusLine(state: InboxImageScreenState) {
    val scheme = MaterialTheme.colorScheme
    val working = state.reading.working || state.reading == InboxImageReading.Downloading
    if (!state.textSent && !working) return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        if (state.textSent) {
            Icon(YoinSymbols.Send, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.inbox_image_privacy_cloud),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        if (working || state.reading == InboxImageReading.Downloading) {
            Text(
                stringResource(
                    when (state.reading) {
                        InboxImageReading.Downloading -> R.string.inbox_image_downloading
                        InboxImageReading.Reading -> R.string.inbox_image_reading
                        else -> R.string.inbox_image_looking
                    },
                ),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.primary,
            )
            Spacer(Modifier.width(6.dp))
            YoinLoadingIndicator(size = 20.dp)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

/**
 * A song found (or likely): cover (tap plays), title and artist (tap lights its words on the picture), then 收进资料库
 * (a faint tick once in), and ✕ to tear it off. A likely one also has 就是这首 and 改.
 */
@Composable
private fun SongRow(song: ImageSongUi, actions: InboxImageActions) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(52.dp)
                .squeezeClick(label = stringResource(R.string.inbox_play)) {
                    haptics.performClick()
                    actions.play(song.key)
                },
        ) {
            WidgetBackdropArtwork(
                model = song.coverUrl,
                kind = InboxKind.Song.shapeKind(),
                contentDescription = song.title,
                extractBackdropColors = false,
                requestSizePx = 160,
                pressMorph = false,
                modifier = Modifier.matchParentSize(),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).squeezeClick { actions.highlight(song.key) }) {
            Text(song.title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = listOfNotNull(song.artist, song.accountName?.let { stringResource(R.string.inbox_image_in_account, it) })
            if (line.isNotEmpty()) {
                Text(
                    line.joinToString("  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (song.state == ImageSongState.Review) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    SmallAction(stringResource(R.string.inbox_image_confirm)) { actions.confirm(song.key) }
                    SmallAction(stringResource(R.string.inbox_image_fix)) { actions.openFix(song.key) }
                }
            }
        }
        if (song.state == ImageSongState.Found) {
            IconButton(onClick = { actions.openFix(song.key) }, modifier = Modifier.handPointer()) {
                Icon(YoinSymbols.Edit, contentDescription = stringResource(R.string.inbox_image_fix), tint = scheme.onSurfaceVariant)
            }
        }
        SaveButton(saved = song.saved, onSave = {
            haptics.performConfirm()
            actions.save(song.key)
        })
        IconButton(onClick = { actions.tearOff(song.key) }, modifier = Modifier.handPointer()) {
            Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.inbox_image_tear_off), tint = scheme.onSurfaceVariant)
        }
    }
}

/** A name read but not found: the words, 改 (search them here) and Library search (a round button: the row is narrow). */
@Composable
private fun NotFoundRow(song: ImageSongUi, actions: InboxImageActions) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).background(scheme.surfaceContainerHigh, CircleShape), contentAlignment = Alignment.Center) {
            Icon(YoinSymbols.MusicNote, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(
            song.candidate,
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).squeezeClick { actions.highlight(song.key) },
        )
        SmallAction(stringResource(R.string.inbox_image_fix)) { actions.openFix(song.key) }
        IconButton(onClick = { actions.searchElsewhere(song.candidate) }, modifier = Modifier.handPointer()) {
            Icon(YoinSymbols.Search, contentDescription = stringResource(R.string.inbox_image_elsewhere), tint = scheme.primary)
        }
        IconButton(onClick = { actions.tearOff(song.key) }, modifier = Modifier.handPointer()) {
            Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.inbox_image_tear_off), tint = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SaveButton(saved: Boolean, onSave: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (saved) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(YoinSymbols.LibraryAdded, contentDescription = stringResource(R.string.inbox_image_saved), tint = scheme.primary.copy(alpha = 0.6f))
        }
    } else {
        Box(
            Modifier
                .size(48.dp)
                .squeezeClick(label = stringResource(R.string.inbox_image_save), onClick = onSave),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(40.dp).background(scheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(
                    YoinSymbols.LibraryAdd,
                    contentDescription = stringResource(R.string.inbox_image_save),
                    tint = scheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** 全部收进歌单: a small tonal pill by the found songs' title; a spinner while their ids are got ready. */
@Composable
private fun AddAllButton(adding: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    Row(
        Modifier
            .padding(top = 8.dp)
            .heightIn(min = 48.dp)
            .squeezeClick(label = stringResource(R.string.inbox_image_add_all)) {
                if (!adding) {
                    haptics.performTick()
                    onClick()
                }
            }
            .padding(vertical = 4.dp)
            .clip(CircleShape)
            .background(scheme.secondaryContainer)
            .padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (adding) {
                YoinLoadingIndicator(size = 18.dp)
            } else {
                Icon(YoinSymbols.Playlist, contentDescription = null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(R.string.inbox_image_add_all),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSecondaryContainer,
            maxLines = 1,
        )
    }
}

@Composable
private fun SmallAction(label: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .squeezeClick(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = scheme.primary,
            maxLines = 1,
            modifier = Modifier
                .clip(CircleShape)
                .background(scheme.primary.copy(alpha = 0.08f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun QuietButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 44.dp).squeezeClick(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ToolPill(icon: ImageVector, label: String, primary: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val container = if (primary) scheme.primary else scheme.secondaryContainer
    val content = if (primary) scheme.onPrimary else scheme.onSecondaryContainer
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .squeezeClick(onClick = onClick)
            .clip(CircleShape)
            .background(container)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = content)
    }
}

/** Back from Lens with words copied: 搜索刚复制的「…」, once. */
@Composable
private fun ClipboardPrompt(words: String, onSearch: () -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.Card)
            .background(scheme.tertiaryContainer)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(YoinSymbols.Search, contentDescription = null, tint = scheme.onTertiaryContainer, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.inbox_image_clip_prompt, words),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onTertiaryContainer,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).squeezeClick(onClick = onSearch).padding(vertical = 12.dp),
        )
        IconButton(onClick = onDismiss, modifier = Modifier.handPointer()) {
            Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.inbox_image_clip_dismiss), tint = scheme.onTertiaryContainer)
        }
    }
}

// ---- Search: the light field at the bottom (Yoin's one search, YOI-97), and 改's in place ----

/** The light field: its words go to Library search, as every search in Yoin does, and the page goes. */
@Composable
private fun SearchDock(query: String, actions: InboxImageActions, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        LightField(
            value = query,
            onValueChange = actions::setQuery,
            placeholder = stringResource(R.string.inbox_image_search_hint),
            onSearch = { actions.searchElsewhere(query) },
        )
    }
}

/** 改's songs: the top few found for the words, each with play (its cover); a tap picks it ([onPick]). */
@Composable
private fun FixResults(search: ImageSearchUi, actions: InboxImageActions, onPick: (ImageHitUi) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = search.running || search.searched,
        enter = YoinMotion.expandVertically(role = YoinMotionRole.Standard) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Standard) + YoinMotion.fadeOut(role = YoinMotionRole.Standard),
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            when {
                search.running -> Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) { YoinLoadingIndicator(size = 28.dp) }
                search.noAccount -> QuietLine(stringResource(R.string.inbox_image_no_account))
                search.hits.isEmpty() -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { QuietLine(stringResource(R.string.inbox_image_fix_none)) }
                    SmallAction(stringResource(R.string.inbox_image_elsewhere)) { actions.searchElsewhere(search.query) }
                }
                else -> search.hits.forEach { hit -> HitRow(hit, actions, onPick) }
            }
        }
    }
}

@Composable
private fun QuietLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 12.dp),
    )
}

@Composable
private fun HitRow(hit: ImageHitUi, actions: InboxImageActions, onPick: (ImageHitUi) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .squeezeClick { onPick(hit) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .squeezeClick(label = stringResource(R.string.inbox_play)) {
                    haptics.performClick()
                    actions.playHit(hit)
                },
        ) {
            WidgetBackdropArtwork(
                model = hit.coverUrl,
                kind = InboxKind.Song.shapeKind(),
                contentDescription = hit.title,
                extractBackdropColors = false,
                requestSizePx = 128,
                pressMorph = false,
                modifier = Modifier.matchParentSize(),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    hit.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                hit.tags.forEach { tag ->
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(tag.label()),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onTertiaryContainer,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(scheme.tertiaryContainer).padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
            val line = listOfNotNull(hit.artist, hit.album, hit.accountName?.let { stringResource(R.string.inbox_image_in_account, it) })
            Text(line.joinToString("  "), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun ImageVersionTag.label(): Int = when (this) {
    ImageVersionTag.Live -> R.string.inbox_image_tag_live
    ImageVersionTag.Cover -> R.string.inbox_image_tag_cover
    ImageVersionTag.Remix -> R.string.inbox_image_tag_remix
}

/** The light search field: one line, a search key on the keyboard and beside it. */
@Composable
private fun LightField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    send: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            placeholder = { Text(placeholder) },
            leadingIcon = { Icon(YoinSymbols.Search, contentDescription = null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = scheme.surfaceContainerHighest,
                unfocusedContainerColor = scheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.weight(1f),
        )
        if (send) {
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onSearch, enabled = value.isNotBlank(), modifier = Modifier.handPointer()) {
                Icon(YoinSymbols.Send, contentDescription = stringResource(R.string.inbox_image_search))
            }
        }
    }
}

// ---- 改 ----

@Composable
private fun FixPanel(fix: ImageFixUi, actions: InboxImageActions) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)).squeezeClick(onClick = actions::closeFix)) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(scheme.surfaceContainerLow)
                // Taps inside stay inside.
                .pointerInput(Unit) { }
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.inbox_image_fix_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = actions::closeFix, modifier = Modifier.handPointer()) {
                    Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.inbox_image_clip_dismiss))
                }
            }
            Spacer(Modifier.height(8.dp))
            LightField(
                value = fix.search.query,
                onValueChange = actions::fixQuery,
                placeholder = stringResource(R.string.inbox_image_search_hint),
                onSearch = actions::runFix,
            )
            Spacer(Modifier.height(8.dp))
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                FixResults(fix.search, actions, onPick = actions::pickFix)
            }
        }
    }
}

// ---- 选词 (大爆炸) ----

/**
 * 选词: a wide pill that grows, in place, into the word picker (the container itself morphs: its size on the
 * spatial spring, its colour and corners with it). Open: the picture's words as tiles (noise left out; 逐字 makes
 * every character one), tap to pick, slide across to pick the run; the words picked joined in an editable field;
 * then 「Google 搜索」 (a web search, out of the app) or 「Yoin 搜索」 (Yoin's one search: Library search, YOI-97).
 */
@Composable
private fun WordPicker(
    state: InboxImageScreenState,
    actions: InboxImageActions,
    tools: ImageTools,
    primary: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val bang = state.bigBang
    val open = bang != null
    val container by animateColorAsState(
        when {
            open -> scheme.surfaceContainerLow
            primary -> scheme.primary
            else -> scheme.secondaryContainer
        },
        animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
        label = "inboxWordPicker",
    )
    val corner by animateDpAsState(
        if (open) 24.dp else PickHeight / 2,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
        label = "inboxWordPickerCorner",
    )
    // Opened low on the page: once it has grown, scroll it into view.
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(open) {
        if (open) {
            delay(OPEN_SETTLE_MS)
            inView.bringIntoView()
        }
    }
    Column(
        modifier
            .fillMaxWidth()
            .bringIntoViewRequester(inView)
            .clip(RoundedCornerShape(corner))
            .background(container)
            .animateContentSize(YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive)),
    ) {
        if (bang == null) {
            val content = if (primary) scheme.onPrimary else scheme.onSecondaryContainer
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(PickHeight)
                    .squeezeClick(onClick = actions::openBigBang)
                    .padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(YoinSymbols.Article, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.inbox_image_tools_words), style = MaterialTheme.typography.titleMedium, color = content)
            }
        } else {
            WordPickerOpen(bang, actions, tools)
        }
    }
}

@Composable
private fun WordPickerOpen(bang: BigBangUi, actions: InboxImageActions, tools: ImageTools) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(YoinSymbols.Article, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.inbox_image_tools_words),
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            ToggleChip(stringResource(R.string.inbox_bigbang_characters), on = bang.characters) { actions.setCharacters(!bang.characters) }
            IconButton(onClick = actions::closeBigBang, modifier = Modifier.handPointer()) {
                Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.inbox_image_pick_close), tint = scheme.onSurfaceVariant)
            }
        }
        if (bang.tiles.isEmpty()) {
            Text(
                stringResource(R.string.inbox_bigbang_empty),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp, bottom = 8.dp),
            )
        } else {
            Spacer(Modifier.height(4.dp))
        }
        TilePool(bang, actions, Modifier.heightIn(max = 300.dp).padding(end = 8.dp))
        Spacer(Modifier.height(10.dp))
        Box(Modifier.padding(end = 8.dp)) {
            LightField(
                value = bang.query,
                onValueChange = actions::setBigBangQuery,
                placeholder = stringResource(R.string.inbox_bigbang_field),
                onSearch = { actions.searchElsewhere(bang.query) },
                send = false,
            )
        }
        Spacer(Modifier.height(8.dp))
        // The picked words' own actions on one line, the two searches on the next, each half the width: tidy at any
        // width the pane has (a tablet's right pane is narrow).
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
        ) {
            val all = bang.tiles.isNotEmpty() && bang.picked.size == bang.tiles.size
            SmallAction(stringResource(if (all) R.string.inbox_bigbang_none else R.string.inbox_bigbang_all), onClick = actions::pickAll)
            if (bang.query.isNotBlank()) {
                SmallAction(stringResource(R.string.inbox_bigbang_copy)) { tools.onCopy(bang.query) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(end = 8.dp)) {
            val ready = bang.query.isNotBlank()
            SearchButton(
                stringResource(R.string.inbox_image_google_search),
                primary = false,
                enabled = ready,
                modifier = Modifier.weight(1f),
            ) { tools.onGoogle(bang.query.trim()) }
            SearchButton(
                stringResource(R.string.inbox_image_yoin_search),
                primary = true,
                enabled = ready,
                modifier = Modifier.weight(1f),
            ) { actions.searchElsewhere(bang.query) }
        }
    }
}

@Composable
private fun SearchButton(label: String, primary: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val container = when {
        !enabled -> scheme.surfaceContainerHighest
        primary -> scheme.primary
        else -> scheme.secondaryContainer
    }
    val content = when {
        !enabled -> scheme.onSurface.copy(alpha = 0.38f)
        primary -> scheme.onPrimary
        else -> scheme.onSecondaryContainer
    }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .then(if (enabled) Modifier.squeezeClick(label = label, onClick = onClick) else Modifier)
            .clip(CircleShape)
            .background(container)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ToggleChip(label: String, on: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(if (on) scheme.primary else scheme.surfaceContainerHigh, label = "inboxBigBangToggle")
    val content by animateColorAsState(if (on) scheme.onPrimary else scheme.onSurfaceVariant, label = "inboxBigBangToggleText")
    Box(Modifier.heightIn(min = 48.dp).squeezeClick(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            modifier = Modifier.clip(CircleShape).background(container).padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/** The tiles, flowing in rows; a tap picks one, a sideways slide picks the run it crosses. */
@Composable
private fun TilePool(bang: BigBangUi, actions: InboxImageActions, modifier: Modifier = Modifier) {
    val bounds = remember(bang.tiles) { mutableStateMapOf<Int, Rect>() }
    val scroll = rememberScrollState()
    val haptics = rememberYoinHaptics()
    Box(modifier.fillMaxWidth().verticalScroll(scroll)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .pointerInput(bang.tiles) {
                    detectTileSlide(
                        tileAt = { position -> bounds.entries.firstOrNull { it.value.contains(position) }?.key },
                        isPicked = { it in bang.picked },
                        onRange = { from, to, adding ->
                            haptics.performLightTick()
                            actions.pickRange(from, to, adding)
                        },
                    )
                },
        ) {
            bang.tiles.forEach { tile ->
                val picked = tile.index in bang.picked
                Tile(
                    text = tile.text,
                    picked = picked,
                    onClick = {
                        haptics.performLightTick()
                        actions.toggleTile(tile.index)
                    },
                    modifier = Modifier.onGloballyPositioned { bounds[tile.index] = it.boundsInParent() },
                )
            }
        }
    }
}

@Composable
private fun Tile(text: String, picked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(if (picked) scheme.primary else scheme.surfaceContainerHigh, label = "inboxTile")
    val content by animateColorAsState(if (picked) scheme.onPrimary else scheme.onSurface, label = "inboxTileText")
    Box(
        modifier
            .heightIn(min = 40.dp)
            .squeezeClick(onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(container)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = content)
    }
}
