package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.windowInsetsPadding
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.ui.component.FoldColumn
import com.gpo.yoin.ui.component.FoldSwap
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.aiString
import com.gpo.yoin.ui.common.asString
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.shared.albumabout.AlbumAboutAsk
import com.gpo.yoin.shared.albumabout.AlbumCreditItem
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.AboutPlaceholderLines
import com.gpo.yoin.ui.component.AboutReveal
import com.gpo.yoin.ui.component.ThinkingDots
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.markdownBoldAnnotatedString
import com.gpo.yoin.ui.component.sheetImeInsets
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/*
 * The album About sheet (owner + Carbon 2026-11-25), opened from the card on the scrapbook: the credits as a
 * dashed receipt (the song About's style in Now Playing), the whole paragraph with Regenerate (undoable from
 * the page's snackbar, like a song row's), the questions asked about the album, and Ask Gemini. Everything
 * here is Gemini's, in the secondary role like the card.
 */

@Composable
internal fun AlbumAboutSheet(
    albumName: String,
    about: ScrapPiece.AlbumAbout,
    credits: List<AlbumCreditItem>,
    colors: ScrapbookColors,
    onEdit: (ScrapEdit) -> Unit,
    onDismiss: () -> Unit,
    feeds: ScrapSheetFeeds = ScrapSheetFeeds.None,
    snackbar: SnackbarHostState? = null,
    // Share as image (YOI-94): the round Share button in the header. Null: none.
    onShare: (() -> Unit)? = null,
) {
    val gemini by feeds.gemini.collectAsState()
    // What came of writing the About again, said in place (the page's snackbar stays out of the sheet's way).
    var notice by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    LaunchedEffect(feeds) {
        feeds.events.collect { event ->
            if (event is ScrapEvent.AlbumAboutFailed) notice = event.message.asString(context)
        }
    }
    ScrapSheet(onDismiss = onDismiss, padBottomInset = false) {
        AlbumAboutSheetBody(
            albumName = albumName,
            about = about,
            credits = credits,
            colors = colors,
            gemini = gemini,
            onEdit = { edit ->
                if (edit == ScrapEdit.RegenerateAlbumAbout) notice = null
                onEdit(edit)
            },
            snackbar = snackbar,
            notice = notice,
            onShare = onShare,
        )
    }
}

/** The sheet's content (apart from the sheet itself, so previews can draw it). */
@Composable
internal fun AlbumAboutSheetBody(
    albumName: String,
    about: ScrapPiece.AlbumAbout,
    credits: List<AlbumCreditItem>,
    colors: ScrapbookColors,
    gemini: ScrapGemini,
    onEdit: (ScrapEdit) -> Unit,
    snackbar: SnackbarHostState? = null,
    // The last try at writing the About again came back with nothing or failed ("Gemini had nothing new").
    notice: String? = null,
    onShare: (() -> Unit)? = null,
) {
    Column(modifier = Modifier.fillMaxWidth().windowInsetsPadding(sheetImeInsets())) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = AboutSheetGutter)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = YoinSymbols.Sparkle,
                    contentDescription = null,
                    tint = colors.aboutMark,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.detail_scrap_about),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.aboutMark,
                )
                if (onShare != null && about.text != null) {
                    // Share as image where the whole About is read, as Now Playing's pages have it (YOI-94).
                    Spacer(Modifier.weight(1f))
                    AlbumAboutSheetShareButton(label = stringResource(R.string.album_share_about), onClick = onShare)
                }
            }
            Text(
                text = albumName,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
        }
        val scroll = rememberScrollState()
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .sheetScrollEdge(scroll)
                .verticalScroll(scroll)
                // What changes in here folds by itself; a size spring around it would settle a second time.
                .padding(start = AboutSheetGutter, end = AboutSheetGutter, bottom = 24.dp),
        ) {
            // Apple's own notes are Apple's: Regenerate redoes only what the AI wrote, the credits, so it sits
            // under the credits instead of on Apple's paragraph (where it would read as rewriting Apple).
            val serviceText = about.fromService
            CreditsReceipt(
                credits = credits,
                colors = colors,
                regenerating = gemini.albumAbout,
                onRegenerate = { onEdit(ScrapEdit.RegenerateAlbumAbout) }.takeIf { serviceText },
            )
            if (serviceText) AboutNotice(notice.takeUnless { gemini.albumAbout })
            // Asked before and the AI knew nothing: no empty card, just the way to ask it again.
            val offer = about.text == null && !gemini.albumAbout && !about.pending
            FoldSwap(target = about.takeUnless { offer }, contentKey = { it != null }) { written ->
                if (written == null) {
                    GenerateAbout(colors = colors, onGenerate = { onEdit(ScrapEdit.RegenerateAlbumAbout) })
                } else {
                    AboutParagraph(
                        text = written.text,
                        regenerating = gemini.albumAbout && !serviceText,
                        colors = colors,
                        byService = serviceText,
                        onRegenerate = { onEdit(ScrapEdit.RegenerateAlbumAbout) }.takeIf { !serviceText },
                    )
                }
            }
            if (!serviceText || offer) AboutNotice(notice.takeUnless { gemini.albumAbout })
            FoldColumn(
                items = rememberAboutQuestions(waiting = gemini.albumAsking, answered = about.asks),
                itemKey = { it.key },
                modifier = Modifier.fillMaxWidth(),
            ) { question, _ -> AlbumAskCard(question, colors) }
            AskAlbum(colors = colors, onAsk = { question -> onEdit(ScrapEdit.AskAlbum(question)) })
            Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
        snackbar?.let { host ->
            YoinSnackbarHost(
                hostState = host,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (host.currentSnackbarData != null) Modifier.navigationBarsPadding() else Modifier),
            )
        }
    }
}

/** A question under the paragraph; [answer] is null while the AI is at it. [key] is the same before and after. */
private data class AboutQuestion(val key: String, val question: String, val answer: AlbumAboutAsk?)

/**
 * The waiting questions, then the answered ones. A new question is one card from asked to answered, so its answer
 * opens in it; one asked again waits on a card of its own, above the answer it already has.
 */
@Composable
private fun rememberAboutQuestions(waiting: List<String>, answered: List<AlbumAboutAsk>): List<AboutQuestion> {
    // Whether a waiting question had an answer when it was asked: the new answer can land before it stops waiting.
    val askedAgain = remember { mutableMapOf<String, Boolean>() }
    return remember(waiting, answered) {
        val answers = answered.mapTo(HashSet()) { SongAboutEntry.normalize(it.question) }
        val asked = waiting.map { it to SongAboutEntry.normalize(it) }
        askedAgain.keys.retainAll(asked.mapTo(HashSet()) { it.second })
        asked.mapNotNull { (question, key) ->
            when {
                askedAgain.getOrPut(key) { key in answers } -> AboutQuestion("again:$key", question, answer = null)
                key in answers -> null
                else -> AboutQuestion(key, question, answer = null)
            }
        } + answered.map { AboutQuestion(SongAboutEntry.normalize(it.question), it.question, it) }
    }
}

/** The credits one per line, label left and value right, a dashed rule between (Now Playing's receipt). */
@Composable
private fun CreditsReceipt(
    credits: List<AlbumCreditItem>,
    colors: ScrapbookColors,
    regenerating: Boolean = false,
    // Only when the paragraph is the service's: the credits are then all the AI wrote.
    onRegenerate: (() -> Unit)? = null,
) {
    val resources = LocalContext.current.resources
    val configuration = LocalConfiguration.current
    val rows = remember(credits, configuration) { albumCreditRows(credits, resources).map { it.label to it.value } }
    if (rows.isEmpty() && onRegenerate == null) return
    val rule = colors.aboutMark.copy(alpha = 0.45f)
    Column(modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        // Writing them again can add a line or drop one.
        FoldColumn(
            items = rows.mapIndexed { index, (label, value) -> ReceiptRow(label, value, ruled = index > 0) },
            itemKey = { it.label },
        ) { (label, value, ruled), _ -> Column {
            if (ruled) {
                Canvas(modifier = Modifier.fillMaxWidth().height(1.dp)) {
                    drawLine(
                        color = rule,
                        start = Offset(0f, size.height / 2),
                        end = Offset(size.width, size.height / 2),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(ReceiptLabelWidth),
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
        } }
        if (onRegenerate != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (regenerating) {
                    ThinkingDots(color = colors.aboutMark)
                } else {
                    Byline(own = false, color = colors.aboutMark)
                }
                Spacer(Modifier.weight(1f))
                RegenerateButton(colors = colors, enabled = !regenerating, onClick = onRegenerate)
            }
        }
    }
}

/** One credit; [ruled]: a rule above it, as on every line but the first. */
private data class ReceiptRow(val label: String, val value: String, val ruled: Boolean)

@Composable
private fun AboutParagraph(
    text: String?,
    regenerating: Boolean,
    colors: ScrapbookColors,
    byService: Boolean,
    onRegenerate: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .padding(top = 14.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.about)
            .padding(16.dp),
    ) {
        // The card's shared motion (AboutGenerating.kt): shimmering lines while the AI writes, then the
        // paragraph draws itself in.
        val paragraphStyle = MaterialTheme.typography.bodyLarge.copy(lineHeight = 1.6.em)
        AboutReveal(
            generating = regenerating || text == null,
            placeholder = {
                AboutPlaceholderLines(
                    lines = 5,
                    style = paragraphStyle,
                    color = colors.onAbout,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            Text(
                text = text.orEmpty(),
                style = paragraphStyle,
                color = colors.onAbout,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (byService) {
                // Apple Music's own editorial notes, credited to Apple Music, not to an AI.
                Text(
                    text = stringResource(R.string.settings_service_name_apple),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
                    color = colors.onAbout,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
            } else {
                Byline(own = false, color = colors.onAbout)
            }
            Spacer(Modifier.weight(1f))
            if (onRegenerate != null) RegenerateButton(colors = colors, enabled = !regenerating, onClick = onRegenerate)
        }
    }
}

/** A quiet line under what was just tried: the existing "<service> had nothing new" / "couldn't answer". */
@Composable
private fun AboutNotice(text: String?) {
    AnimatedVisibility(
        visible = text != null,
        enter = YoinMotion.expandVertically(YoinMotionRole.Standard) + YoinMotion.fadeIn(YoinMotionRole.Standard),
        exit = YoinMotion.shrinkVertically(YoinMotionRole.Standard) + YoinMotion.fadeOut(YoinMotionRole.Standard),
    ) {
        // Cleared by the next try: the line folds away with its words.
        val last = remember { arrayOf(text) }
        if (text != null) last[0] = text
        Text(
            text = last[0].orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp, end = 4.dp),
        )
    }
}

/** "Generate with <service>" (the song sheet's empty About offers the same), for an album About that came back empty. */
@Composable
private fun GenerateAbout(colors: ScrapbookColors, onGenerate: () -> Unit) {
    YoinFilledTonalButton(
        onClick = onGenerate,
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = colors.about, contentColor = colors.onAbout),
        modifier = Modifier
            .padding(top = 14.dp)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .handPointer(),
    ) {
        Icon(imageVector = YoinSymbols.Sparkle, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(aiString(R.string.ai_generate_with), maxLines = 1)
    }
}

@Composable
private fun RegenerateButton(colors: ScrapbookColors, enabled: Boolean, onClick: () -> Unit) {
    YoinFilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = colors.aboutMark,
        ),
        modifier = Modifier.handPointer(enabled = enabled),
    ) {
        Icon(imageVector = YoinSymbols.Sparkle, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.detail_scrap_regenerate), maxLines = 1)
    }
}

/** A question with its answer, or the AI's dots until it has one: one card, whose middle changes. */
@Composable
private fun AlbumAskCard(ask: AboutQuestion, colors: ScrapbookColors) {
    Column(
        modifier = Modifier
            .padding(top = 14.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.about)
            .padding(16.dp),
    ) {
        Text(
            text = ask.question,
            style = userTextStyle().copy(fontSize = 13.5.sp),
            color = colors.onAbout.copy(alpha = 0.75f),
        )
        FoldSwap(target = ask.answer, contentKey = { it ?: Unit }) { answer ->
            if (answer == null) {
                ThinkingDots(color = colors.onAbout, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            } else {
                Column {
                    answer.title?.let { title ->
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onAbout,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    Text(
                        text = markdownBoldAnnotatedString(answer.answer),
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 1.55.em),
                        color = colors.onAbout,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        Byline(own = false, color = colors.onAbout, modifier = Modifier.padding(top = 8.dp))
    }
}

/**
 * The question field, "Ask <service>" as its hint, and a send button beside it (NP's ask bar: the keyboard's
 * Send works too). No Write: everything on this sheet is generated.
 */
@Composable
private fun AskAlbum(colors: ScrapbookColors, onAsk: (String) -> Unit) {
    val question = rememberTextFieldState()
    var focused by remember { mutableStateOf(false) }
    val card = remember { BringIntoViewRequester() }
    KeepAboveKeyboard(card, active = focused)
    val hasQuestion = question.text.isNotBlank()
    val ask = aiString(R.string.ai_ask_provider)
    val send = {
        if (question.text.isNotBlank()) {
            onAsk(question.text.toString().trim())
            question.clearText()
        }
    }
    Row(
        modifier = Modifier
            .padding(top = 18.dp)
            .fillMaxWidth()
            .bringIntoViewRequester(card)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 10.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        EditField(
            state = question,
            hint = ask,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.surface,
            imeSend = send,
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
                // A hardware Enter asks too (desktop windows, a keyboard on the tablet); Shift+Enter breaks the line.
                .onPreviewKeyEvent { event ->
                    val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                    if (enter && event.type == KeyEventType.KeyDown && !event.isShiftPressed) {
                        send()
                        true
                    } else {
                        false
                    }
                },
        )
        FilledIconButton(
            onClick = send,
            enabled = hasQuestion,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.about, contentColor = colors.onAbout),
            modifier = Modifier.size(44.dp).handPointer(enabled = hasQuestion),
        ) {
            Icon(imageVector = YoinSymbols.Send, contentDescription = ask, modifier = Modifier.size(20.dp))
        }
    }
}

private val AboutSheetGutter = 24.dp
private val ReceiptLabelWidth = 88.dp
