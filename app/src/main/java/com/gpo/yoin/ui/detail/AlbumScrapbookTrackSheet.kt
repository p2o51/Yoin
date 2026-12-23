package com.gpo.yoin.ui.detail

import com.gpo.yoin.ui.component.FoldColumn
import com.gpo.yoin.ui.component.FoldSwap
import com.gpo.yoin.ui.component.heldOnceLeaving
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.aiString
import com.gpo.yoin.ui.component.aiProviderName
import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import com.gpo.yoin.ui.component.NoteMarkupText
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.notes.editor.NoteEditCard
import com.gpo.yoin.ui.notes.editor.NoteEditCardColors
import com.gpo.yoin.ui.notes.editor.NoteEditStamp
import com.gpo.yoin.ui.notes.editor.NoteEditCardShape
import com.gpo.yoin.ui.notes.editor.NoteEditorState
import com.gpo.yoin.ui.notes.editor.NoteStampWords
import com.gpo.yoin.ui.notes.editor.NoteWords
import com.gpo.yoin.ui.notes.editor.notePaper
import kotlinx.coroutines.delay
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.album.AlbumScrapbookAsk
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberExpandSymbolPainter
import com.gpo.yoin.ui.component.QuickPrompts
import com.gpo.yoin.ui.component.RatingSlider
import com.gpo.yoin.ui.component.SavedWords
import com.gpo.yoin.ui.component.SwapWords
import com.gpo.yoin.ui.component.ThinkingDots
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.YoinTabGroup
import com.gpo.yoin.ui.component.easedHeight
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.component.formatNotePosition
import com.gpo.yoin.ui.component.markdownBoldAnnotatedString
import com.gpo.yoin.ui.component.quickPromptsFor
import com.gpo.yoin.ui.component.swapClip
import com.gpo.yoin.ui.component.swapFade
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import kotlinx.coroutines.flow.distinctUntilChanged

/*
 * Scrapbook track sheet: displays track number, title, and tappable score pill above the
 * About | Note · N segmented group.
 *
 * About: every fact and question, each with a pencil; a long press opens the editor too. The editor has
 * Delete, Regenerate with Gemini (not on the listener's own entries) and Done; a delete or a regenerate can be
 * undone from the snackbar. Under them, a new entry: a title first, then Ask Gemini or Write it yourself;
 * while the empty title has the keyboard, quick questions not asked yet sit under it.
 *
 * Note: each note with the three lyric lines above and below it (passages that touch merge, "· · ·" between
 * the rest); a note offers Edit / Play from here, a lyric line New note / Play from here; "All lyrics" puts
 * the notes into the whole text. An emptied note is deleted, with Undo.
 *
 * Opened by long-pressing a ticket, tapping the track's question / About card or a fact tag ("+N notes"
 * opens it on Note), or from Now Playing's About ("Manage in Scrapbook", on that row's editor).
 */

/** The track a sheet is about: its Ask / About (null: none yet) and its notes in timeline order. */
@Immutable
internal data class ScrapTrackSheetTarget(
    val track: ScrapTrack,
    val about: ScrapAboutSheet?,
    val notes: List<ScrapNoteLine> = emptyList(),
)

internal enum class ScrapSheetTab { About, Notes }

/**
 * Which sheet is open, on which tab, the About row it opened editing (Now Playing's Manage), and the note it
 * opened on (a note tapped on the page: shown and marked on the Note tab, where 修改 / 从这里播放 are).
 */
@Immutable
internal data class ScrapSheetOpen(
    val songId: String,
    val tab: ScrapSheetTab = ScrapSheetTab.About,
    val editing: AlbumScrapbookAboutRef? = null,
    val note: String? = null,
)

/** A notice the page shows for the sheet (it outlives the sheet): [undo] is written back on Undo. */
@Immutable
internal data class ScrapNotice(val message: String, val icon: ImageVector? = null, val undo: ScrapEdit? = null)

/** The first piece on the page holding [songId]'s ticket; null once it has left the page. */
internal fun AlbumScrapbook.trackSheetFor(songId: String): ScrapTrackSheetTarget? {
    for (piece in pieces) {
        when (piece) {
            is ScrapPiece.TrackCluster ->
                if (piece.track.songId == songId) return ScrapTrackSheetTarget(piece.track, piece.sheet, piece.notes)
            is ScrapPiece.ContactSheet ->
                piece.tracks.firstOrNull { it.songId == songId }?.let { return ScrapTrackSheetTarget(it, null) }
            else -> Unit
        }
    }
    return null
}

@Composable
internal fun ScrapTrackSheet(
    target: ScrapTrackSheetTarget,
    colors: ScrapbookColors,
    onEdit: (ScrapEdit) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    feeds: ScrapSheetFeeds = ScrapSheetFeeds.None,
    onPlayFrom: (songId: String, positionMs: Long?) -> Unit = { _, _ -> },
    onNotice: (ScrapNotice) -> Unit = {},
    snackbar: SnackbarHostState? = null,
    initialTab: ScrapSheetTab = ScrapSheetTab.About,
    initialEditing: AlbumScrapbookAboutRef? = null,
    initialNote: String? = null,
) {
    val track = target.track
    var tab by remember(track.songId) { mutableStateOf(initialTab) }
    // Lyrics are read once the Note tab has been opened: About alone never fetches them.
    var notesSeen by remember(track.songId) { mutableStateOf(initialTab == ScrapSheetTab.Notes) }
    val lyrics by produceState(ScrapLyrics.Loading, track.songId, notesSeen, feeds) {
        if (notesSeen) feeds.lyrics(track.songId).collect { value = it }
    }
    val gemini by feeds.gemini.collectAsState()

    // Edge-to-edge sheet paper running behind the navigation bar; inner scroll pads for bottom insets.
    ScrapSheet(onDismiss = onDismiss, padBottomInset = false) {
        // The notice takes its own room under the scroll, so it never covers the buttons at the foot.
        Column(
            modifier = modifier
                .fillMaxWidth()
                .imePadding(),
        ) {
            // Track name and score stay pinned while content below scrolls under the top tide line.
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = SheetGutter)) {
                ScoreHeader(track = track, colors = colors, onEdit = onEdit, onNotice = onNotice)
            }
            val scroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .sheetScrollEdge(scroll)
                    .verticalScroll(scroll)
                    // Rows fold in and out by themselves (FoldColumn) and the sheet's height is theirs; a size
                    // spring around them would settle a second time.
                    .padding(start = SheetGutter, end = SheetGutter, bottom = 24.dp),
            ) {
                YoinTabGroup(
                    labels = listOf(
                        stringResource(R.string.detail_scrap_tab_about),
                        if (target.notes.isEmpty()) {
                            stringResource(R.string.detail_scrap_tab_notes_none)
                        } else {
                            stringResource(R.string.detail_scrap_tab_notes, target.notes.size)
                        },
                    ),
                    selectedIndex = tab.ordinal,
                    onSelect = { index ->
                        tab = ScrapSheetTab.entries[index]
                        if (tab == ScrapSheetTab.Notes) notesSeen = true
                    },
                    selectedContainer = colors.ink,
                    selectedContent = colors.onInk,
                    container = colors.review,
                    content = colors.onReview,
                    modifier = Modifier.padding(horizontal = InnerGutter, vertical = 14.dp),
                )
                FoldSwap(target = tab, modifier = Modifier.fillMaxWidth()) { shown ->
                    when (shown) {
                        ScrapSheetTab.About -> AboutTab(
                            target = target,
                            colors = colors,
                            gemini = gemini,
                            initialEditing = initialEditing,
                            onEdit = onEdit,
                            onNotice = onNotice,
                        )
                        ScrapSheetTab.Notes -> NotesTab(
                            target = target,
                            lyrics = lyrics,
                            colors = colors,
                            onEdit = onEdit,
                            onNotice = onNotice,
                            onPlayFrom = onPlayFrom,
                            focusNote = initialNote,
                        )
                    }
                }
                // Under the navigation bar (above the keyboard's top, it is already taken by imePadding).
                Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
            // At the sheet's foot while it is open; the page shows the same host once it closes.
            // It pads for the navigation bar only while a notice is up: an empty host holding the bar's height
            // would cut the scroll off above the bar and undo the edge to edge.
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
}

@Composable
private fun ScoreHeader(
    track: ScrapTrack,
    colors: ScrapbookColors,
    onEdit: (ScrapEdit) -> Unit,
    onNotice: (ScrapNotice) -> Unit,
) {
    // The bar's own value (null: not rated); saved when the finger lifts, like the album's rate sheet.
    var live by remember(track.songId) { mutableStateOf(track.score) }
    var saved by remember(track.songId) { mutableStateOf(track.score) }
    var held by remember(track.songId) { mutableStateOf(false) }
    var open by remember(track.songId) { mutableStateOf(false) }
    // A score written from elsewhere (the clear's Undo, Now Playing) is what the bar shows, unless a finger is on it.
    LaunchedEffect(track.songId, track.score) {
        if (!held && track.score != saved) {
            live = track.score
            saved = track.score
        }
    }
    fun commit(score: Float?) {
        if (score == saved) return
        saved = score
        onEdit(ScrapEdit.Score(track.songId, score))
    }
    val clearedLabel = stringResource(R.string.detail_scrap_score_cleared)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = InnerGutter, end = InnerGutter, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = track.number.toString().padStart(2, '0'),
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum", letterSpacing = 0.5.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        // The sheet's song scrolls rather than ending in "…" (YOI-71).
        MarqueeText(
            text = track.title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        val scoreText = live?.let(::scrapScoreText)
        val description = scoreText?.let { stringResource(R.string.detail_scrap_cd_score, it) }
            ?: stringResource(R.string.detail_scrap_not_rated)
        val state = stringResource(
            if (open) R.string.detail_scrap_cd_score_open else R.string.detail_scrap_cd_score_closed,
        )
        Surface(
            onClick = { open = !open },
            shape = YoinShapeTokens.Full,
            color = colors.review,
            contentColor = colors.onReview,
            modifier = Modifier
                .heightIn(min = 40.dp)
                .widthIn(min = 60.dp)
                .semantics {
                    contentDescription = description
                    stateDescription = state
                }.handPointer(),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    // Unrated: the word, not a dash (a lone "—" read as a collapse button).
                    text = scoreText ?: stringResource(R.string.detail_scrap_rate),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                )
            }
        }
    }
    AnimatedVisibility(
        visible = open,
        enter = YoinMotion.expandVertically(YoinMotionRole.Standard) + YoinMotion.fadeIn(YoinMotionRole.Standard),
        exit = YoinMotion.shrinkVertically(YoinMotionRole.Standard) + YoinMotion.fadeOut(YoinMotionRole.Standard),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = InnerGutter, end = InnerGutter, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RatingSlider(
                rating = live,
                onRatingChange = { live = it },
                orientation = Orientation.Horizontal,
                // The sheet scrolls and drags away: a swipe across the bar is the sheet's, not a score.
                claimOnDown = false,
                onInteractionChange = { active ->
                    held = active
                    if (!active) commit(live)
                },
                gestureKey = track.songId,
                unratedHint = stringResource(R.string.detail_scrap_rate_hint),
                modifier = Modifier.weight(1f),
            )
            // Clears back to unrated (never 0.0) with Undo support; Now Playing uses RatingClearSlot instead.
            ClearScoreButton(
                visible = live != null,
                onClick = {
                    val was = saved
                    live = null
                    commit(null)
                    if (was != null) {
                        onNotice(ScrapNotice(clearedLabel, YoinSymbols.Delete, ScrapEdit.Score(track.songId, was)))
                    }
                },
            )
        }
    }
}

/**
 * "Clear rating" action beside the slider; collapses to zero width while unrated so the bar
 * spans the full row.
 */
@Composable
private fun ClearScoreButton(visible: Boolean, onClick: () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start) +
            YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
            YoinMotion.fadeOut(role = YoinMotionRole.Standard),
    ) {
        TextButton(onClick = onClick, modifier = Modifier.padding(start = 8.dp).handPointer()) {
            Text(stringResource(R.string.detail_scrap_clear))
        }
    }
}

@Composable
private fun AboutTab(
    target: ScrapTrackSheetTarget,
    colors: ScrapbookColors,
    gemini: ScrapGemini,
    initialEditing: AlbumScrapbookAboutRef?,
    onEdit: (ScrapEdit) -> Unit,
    onNotice: (ScrapNotice) -> Unit,
) {
    val songId = target.track.songId
    // One row at a time is open; one opened from Now Playing is brought into view without the keyboard.
    var editing by remember(songId) { mutableStateOf(initialEditing) }
    var focusEditor by remember(songId) { mutableStateOf(initialEditing == null) }
    fun startEdit(ref: AlbumScrapbookAboutRef?) {
        if (ref == null) return
        focusEditor = true
        editing = ref
    }
    val saved = remember(songId) { SavedWords<Pair<String?, String>>() }
    val deleted = stringResource(R.string.detail_scrap_deleted)
    val deletedNamed = stringResource(R.string.detail_scrap_deleted_named)
    fun remove(ref: AlbumScrapbookAboutRef, wasTitle: String?, wasAnswer: String, name: String?) {
        editing = null
        onEdit(ScrapEdit.About(ref, null, ""))
        onNotice(
            ScrapNotice(
                message = name?.let { deletedNamed.format(it) } ?: deleted,
                icon = YoinSymbols.Delete,
                undo = ScrapEdit.About(ref, wasTitle, wasAnswer),
            ),
        )
    }
    fun done(
        ref: AlbumScrapbookAboutRef,
        wasTitle: String?,
        wasAnswer: String,
        title: String?,
        answer: String,
        name: String?,
    ) {
        if (answer.isBlank()) return remove(ref, wasTitle, wasAnswer, name)
        editing = null
        val titleChanged = title != null && title.trim() != wasTitle.orEmpty()
        if (answer.trim() != wasAnswer || titleChanged) {
            saved.save(ref, wasTitle to wasAnswer, (title?.trim()?.ifEmpty { null } ?: wasTitle) to answer.trim())
            onEdit(ScrapEdit.About(ref, title, answer))
        }
    }
    fun regenerate(ref: AlbumScrapbookAboutRef) {
        editing = null
        onEdit(ScrapEdit.Regenerate(ref))
    }

    val about = target.about
    val facts = about?.facts.orEmpty()
    val (paragraphs, shortFacts) = facts.partition { it.isParagraph }
    // Oldest first here, so a new answer lands just above the entry it came from.
    val asks = about?.asks.orEmpty().asReversed()
    val pending = gemini.asking.filter { it.songId == songId }
    val pendingKeys = pending.mapTo(HashSet()) { SongAboutEntry.normalize(it.question) }
    val shownKeys = asks.filterNot { it.own }.mapTo(HashSet()) { SongAboutEntry.normalize(it.question) }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Everything on the tab in one list, so a row that comes, goes or gets its answer moves the rest with it.
        val rows = buildList {
            // Offer one-tap AI About generation when no facts exist yet.
            if (facts.isEmpty()) add(AboutRow.Generate(busy = songId in gemini.generating))
            shortFacts.forEachIndexed { i, fact -> add(AboutRow.Fact(fact, paragraph = false, above = shortFacts.getOrNull(i - 1))) }
            paragraphs.forEach { fact -> add(AboutRow.Fact(fact, paragraph = true)) }
            asks.forEach { ask -> add(AboutRow.Ask(ask)) }
            pending.filter { SongAboutEntry.normalize(it.question) !in shownKeys }.forEach { asking ->
                add(AboutRow.Ask(AlbumScrapbookAsk(question = asking.question, title = null, answer = ""), waiting = true))
            }
        }
        FoldColumn(items = rows, itemKey = { it.key }, modifier = Modifier.fillMaxWidth()) { row, leaving ->
            when (row) {
                is AboutRow.Generate -> GenerateAbout(
                    generating = row.busy,
                    colors = colors,
                    onGenerate = { onEdit(ScrapEdit.Generate(songId)) },
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                is AboutRow.Fact -> {
                    val fact = row.fact.ref?.let { row.fact.copy(value = saved.read(it, null to row.fact.value).second) }
                        ?: row.fact
                    val open = heldOnceLeaving(leaving, fact.ref != null && fact.ref == editing)
                    val label = scrapFactLabel(fact.label)
                    Column {
                        FoldColumn(
                            items = listOfNotNull(Unit.takeIf { row.above != null && !open && row.above.ref != editing }),
                            itemKey = { it },
                        ) { _, _ ->
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                modifier = Modifier.padding(horizontal = InnerGutter),
                            )
                        }
                        FactEntry(
                            fact = fact,
                            label = label,
                            colors = colors,
                            paragraph = row.paragraph,
                            editing = open,
                            focusEditor = focusEditor,
                            thinking = fact.ref in gemini.regenerating,
                            onStartEdit = { startEdit(fact.ref) },
                            onDelete = { fact.ref?.let { remove(it, null, fact.value, label) } },
                            onRegenerate = { fact.ref?.let(::regenerate) },
                            onDone = { answer -> fact.ref?.let { done(it, null, fact.value, null, answer, label) } },
                            modifier = if (row.paragraph) Modifier.padding(top = 12.dp) else Modifier,
                        )
                    }
                }
                is AboutRow.Ask -> {
                    val ask = row.ask.ref?.let { ref ->
                        val was = row.ask
                        val (title, answer) = saved.read(ref, (if (was.own) was.question else was.title) to was.answer)
                        if (was.own) {
                            was.copy(question = title ?: was.question, answer = answer)
                        } else {
                            was.copy(title = title, answer = answer)
                        }
                    } ?: row.ask
                    val asking = !ask.own && SongAboutEntry.normalize(ask.question) in pendingKeys
                    // What Undo writes back: an own entry's heading is its question; Gemini's title otherwise.
                    val wasTitle = if (ask.own) ask.question else ask.title
                    AskEntry(
                        ask = ask,
                        colors = colors,
                        editing = heldOnceLeaving(leaving, ask.ref != null && ask.ref == editing),
                        waiting = row.waiting,
                        focusEditor = focusEditor,
                        thinking = asking || ask.ref in gemini.regenerating,
                        onStartEdit = { startEdit(ask.ref) },
                        onDelete = { ask.ref?.let { remove(it, wasTitle, ask.answer, wasTitle ?: ask.question) } },
                        onRegenerate = { ask.ref?.let(::regenerate) },
                        onDone = { title, answer -> ask.ref?.let { done(it, wasTitle, ask.answer, title, answer, null) } },
                    )
                }
            }
        }
        // A heading the listener wrote counts as asked too: the same chip would only repeat it.
        val asked = remember(about) { about?.asks.orEmpty().map { it.question } }
        NewEntry(
            colors = colors,
            prompts = quickPromptsFor(asked + pending.map { it.question }),
            onAsk = { question -> onEdit(ScrapEdit.Ask(songId, question)) },
            onWrite = { heading, text -> onEdit(ScrapEdit.Write(songId, heading, text)) },
            modifier = Modifier.padding(top = 22.dp),
        )
    }
}

/** One row of the About tab. [key]: the same row through an edit, unique on the tab. */
private sealed interface AboutRow {
    val key: Any

    data class Generate(val busy: Boolean) : AboutRow {
        override val key: Any get() = "generate"
    }

    /** [above]: the short fact right over this one (a hairline between them, unless either is being edited). */
    data class Fact(val fact: ScrapTag, val paragraph: Boolean, val above: ScrapTag? = null) : AboutRow {
        override val key: Any get() = fact.ref ?: "fact:${fact.label}"
    }

    /** [waiting]: asked just now and not answered yet. The same row once the answer is in. */
    data class Ask(val ask: AlbumScrapbookAsk, val waiting: Boolean = false) : AboutRow {
        override val key: Any
            get() = ask.ref.takeIf { ask.own } ?: "ask:${SongAboutEntry.normalize(ask.question)}"
    }
}

/** The empty sheet's offer: Gemini writes the track's About (when, where, who, a review) in one go. */
@Composable
private fun GenerateAbout(
    generating: Boolean,
    colors: ScrapbookColors,
    onGenerate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = InnerGutter, vertical = 12.dp),
    ) {
        Text(
            text = stringResource(R.string.detail_scrap_about_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        FoldSwap(target = generating, contentAlignment = Alignment.CenterHorizontally) { busy ->
            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(40.dp)) {
                    ThinkingDots(color = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = aiString(R.string.ai_writing),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                EditorButton(
                    label = aiString(R.string.ai_generate_with),
                    icon = YoinSymbols.Sparkle,
                    container = colors.review,
                    content = colors.onReview,
                    onClick = onGenerate,
                )
            }
        }
    }
}

/** The long About paragraph (the "review" field), shown under the short facts with its label above it. */
private val ScrapTag.isParagraph: Boolean
    get() = ref?.entryKey == SongAboutEntry.CANON_REVIEW || label == factLabel(SongAboutEntry.CANON_REVIEW)

/** One About fact: label and value with a pencil (a long press edits too), or its editor. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FactEntry(
    fact: ScrapTag,
    label: String,
    colors: ScrapbookColors,
    paragraph: Boolean,
    editing: Boolean,
    focusEditor: Boolean,
    thinking: Boolean,
    onStartEdit: () -> Unit,
    onDelete: () -> Unit,
    onRegenerate: () -> Unit,
    onDone: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val editLabel = stringResource(R.string.detail_scrap_cd_edit)
    val labelText: @Composable (Modifier) -> Unit = { m ->
        SwapWords(LabelWords, m) { laidOut ->
            Text(text = label, style = FactLabelStyle(), color = colors.ink, onTextLayout = laidOut)
        }
    }
    FoldSwap(target = editing, modifier = modifier, shared = 20.dp) { open ->
        if (open) {
            Box {
                Box(
                    Modifier
                        .matchParentSize()
                        .swapFade()
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    labelText(Modifier)
                    AboutEditor(
                        title = null,
                        text = fact.value,
                        canRegenerate = true,
                        autoFocus = focusEditor,
                        fieldColor = MaterialTheme.colorScheme.surface,
                        onDelete = onDelete,
                        onRegenerate = onRegenerate,
                        onDone = { _, answer -> onDone(answer) },
                    )
                }
            }
        } else {
            val value: @Composable (Modifier) -> Unit = { m ->
                FoldSwap(
                    target = fact.value.takeUnless { thinking },
                    modifier = m,
                    contentKey = { it ?: Unit },
                ) { words ->
                    if (words == null) {
                        ThinkingDots(color = colors.ink, modifier = Modifier.padding(vertical = 8.dp))
                    } else {
                        SwapWords(AnswerWords, ink = MaterialTheme.colorScheme.onSurface) { laidOut ->
                            Text(
                                text = markdownBoldAnnotatedString(words),
                                style = MaterialTheme.typography.bodyLarge
                                    .copy(lineHeight = if (paragraph) 1.6.em else 1.5.em),
                                color = MaterialTheme.colorScheme.onSurface,
                                onTextLayout = laidOut,
                            )
                        }
                    }
                }
            }
            val row = Modifier
                .fillMaxWidth()
                .swapClip(RoundedCornerShape(12.dp))
                .combinedClickable(
                    enabled = fact.ref != null && !thinking,
                    onClick = {},
                    onLongClickLabel = editLabel,
                    onLongClick = onStartEdit,
                )
                .padding(start = InnerGutter, top = 8.dp, bottom = 8.dp)
            if (paragraph) {
                Row(modifier = row, verticalAlignment = Alignment.Top) {
                    Column(modifier = Modifier.weight(1f)) {
                        labelText(Modifier)
                        value(Modifier.padding(top = 4.dp))
                    }
                    EditButton(visible = fact.ref != null && !thinking, onClick = onStartEdit, modifier = Modifier.swapFade())
                }
            } else {
                Row(modifier = row, verticalAlignment = Alignment.CenterVertically) {
                    labelText(Modifier.width(FactLabelWidth))
                    Spacer(Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) { value(Modifier) }
                    EditButton(visible = fact.ref != null && !thinking, onClick = onStartEdit, modifier = Modifier.swapFade())
                }
            }
        }
    }
}

/** The words an entry and its editor both have ([SwapWords]). */
private const val LabelWords = "label"
private const val TitleWords = "title"
private const val AnswerWords = "answer"

/** A question in full (the listener's words, Gemini's title and answer), or one of the listener's own entries. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AskEntry(
    ask: AlbumScrapbookAsk,
    colors: ScrapbookColors,
    editing: Boolean,
    // A new question with no answer yet: what was asked and the dots.
    waiting: Boolean,
    focusEditor: Boolean,
    thinking: Boolean,
    onStartEdit: () -> Unit,
    onDelete: () -> Unit,
    onRegenerate: () -> Unit,
    onDone: (title: String?, answer: String) -> Unit,
) {
    val container = if (ask.own) colors.review else colors.ask
    val content = if (ask.own) colors.onReview else colors.onAsk
    // The pen and the byline in the card's own ink: the page's tertiary mark is too faint on its mint.
    val mark = content
    val editLabel = stringResource(R.string.detail_scrap_cd_edit)
    // The first answer is in a moment before its question stops waiting: no second set of dots between the two.
    val first = remember { booleanArrayOf(false) }
    first[0] = waiting || (first[0] && thinking)
    val rethinking = thinking && !first[0]
    // A waiting card has 2dp more air above and below than an answered one: it goes with the answer coming in.
    val air = animateDpAsState(
        targetValue = if (waiting) 2.dp else 0.dp,
        animationSpec = YoinMotion.defaultSpatialSpec(YoinMotionRole.Standard),
        label = "askCardAir",
    )
    Column(
        modifier = Modifier
            .padding(top = 14.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(container),
    ) {
        FoldSwap(target = editing && !waiting, shared = 20.dp) { open ->
            if (open) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (!ask.own) {
                        Text(
                            text = stringResource(R.string.detail_scrap_asked, ask.question),
                            style = userTextStyle().copy(fontSize = 13.5.sp),
                            color = content.copy(alpha = 0.75f),
                            modifier = Modifier.swapFade(),
                        )
                    }
                    AboutEditor(
                        // An own entry's heading is its "question"; Gemini's title on an asked one.
                        title = if (ask.own) ask.question else ask.title.orEmpty(),
                        text = ask.answer,
                        canRegenerate = !ask.own,
                        autoFocus = focusEditor,
                        fieldColor = MaterialTheme.colorScheme.surface,
                        onDelete = onDelete,
                        onRegenerate = onRegenerate,
                        onDone = onDone,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            enabled = ask.ref != null && !rethinking && !waiting,
                            onClick = {},
                            onLongClickLabel = editLabel,
                            onLongClick = onStartEdit,
                        ),
                ) {
                    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp).inset { air.value }) {
                        if (!ask.own) {
                            Text(
                                text = ask.question,
                                style = userTextStyle().copy(fontSize = 13.5.sp),
                                color = content.copy(alpha = 0.75f),
                                // Beside the pen, once there is one.
                                modifier = Modifier
                                    .swapFade()
                                    .easedHeight()
                                    .padding(end = if (waiting) 0.dp else 32.dp),
                            )
                        }
                        // The question and the byline stay where they are; the dots give way to the title and answer.
                        FoldSwap(target = waiting) { asked ->
                            if (asked) {
                                ThinkingDots(color = mark, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                                return@FoldSwap
                            }
                            Column {
                                FoldSwap(
                                    target = if (ask.own) ask.question else ask.title,
                                    contentKey = { it ?: Unit },
                                ) { heading ->
                                    if (heading == null) return@FoldSwap
                                    SwapWords(
                                        TitleWords,
                                        Modifier.padding(
                                            top = if (ask.own) 0.dp else 6.dp,
                                            end = if (ask.own) 32.dp else 0.dp,
                                        ),
                                        ink = content,
                                    ) { laidOut ->
                                        Text(
                                            text = heading,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = content,
                                            onTextLayout = laidOut,
                                        )
                                    }
                                }
                                FoldSwap(
                                    target = ask.answer.takeUnless { rethinking },
                                    contentKey = { it ?: Unit },
                                ) { answer ->
                                    if (answer == null) {
                                        ThinkingDots(color = mark, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                                    } else {
                                        SwapWords(AnswerWords, Modifier.padding(top = 4.dp), ink = content) { laidOut ->
                                            Text(
                                                text = markdownBoldAnnotatedString(answer),
                                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 1.55.em),
                                                color = content,
                                                onTextLayout = laidOut,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Byline(own = ask.own, color = mark, modifier = Modifier.swapFade().padding(top = 8.dp))
                    }
                    Box(modifier = Modifier.align(Alignment.TopEnd).swapFade().padding(4.dp)) {
                        EditButton(visible = ask.ref != null && !rethinking && !waiting, onClick = onStartEdit, tint = mark)
                    }
                }
            }
        }
    }
}

/** [air] above and below, read while laying out. */
private fun Modifier.inset(air: () -> Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val top = air().roundToPx()
    layout(placeable.width, placeable.height + top * 2) { placeable.place(0, top) }
}

@Composable
internal fun Byline(own: Boolean, color: Color, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (!own) {
            Icon(
                imageVector = YoinSymbols.Sparkle,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = if (own) stringResource(R.string.detail_scrap_by_you) else aiProviderName(),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
            color = color,
        )
    }
}

/**
 * The editor for one row: [title] (null: no title field) and the text. Delete removes the row; Regenerate asks
 * Gemini again (both undoable from the snackbar); Done keeps what is in the fields, and an emptied text is a
 * delete.
 */
@Composable
private fun AboutEditor(
    title: String?,
    text: String,
    canRegenerate: Boolean,
    autoFocus: Boolean,
    fieldColor: Color,
    onDelete: () -> Unit,
    onRegenerate: () -> Unit,
    onDone: (title: String?, answer: String) -> Unit,
) {
    val titleField = rememberTextFieldState(title.orEmpty())
    val textField = rememberTextFieldState(text)
    val focus = remember { FocusRequester() }
    val actions = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        textField.edit { placeCursorAtEnd() }
        if (autoFocus) focus.requestFocus() else actions.bringIntoView()
    }
    // Delete / Regenerate / Done stay above the keyboard while it rises (a landscape tablet's keyboard covered
    // them: focusing the field only brings the field itself into view).
    KeepAboveKeyboard(actions)
    Column(
        modifier = Modifier.padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (title != null) {
            EditField(
                state = titleField,
                hint = stringResource(R.string.detail_scrap_edit_title_hint),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = fieldColor,
                singleLine = true,
                words = TitleWords,
            )
        }
        EditField(
            state = textField,
            hint = stringResource(R.string.detail_scrap_edit_text_hint),
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 1.5.em),
            color = fieldColor,
            modifier = Modifier.focusRequester(focus),
            words = AnswerWords,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(actions)
                .swapFade(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditorButton(
                label = stringResource(R.string.detail_scrap_delete),
                icon = YoinSymbols.Delete,
                container = fieldColor,
                content = MaterialTheme.colorScheme.error,
                onClick = onDelete,
            )
            if (canRegenerate) {
                EditorButton(
                    label = stringResource(R.string.detail_scrap_regenerate),
                    icon = YoinSymbols.Sparkle,
                    container = fieldColor,
                    content = MaterialTheme.colorScheme.tertiary,
                    onClick = onRegenerate,
                )
            }
            Spacer(Modifier.weight(1f))
            YoinButton(
                onClick = { onDone(titleField.text.toString().takeIf { title != null }, textField.text.toString()) },
                contentPadding = EditorButtonPadding,
                modifier = Modifier.handPointer(),
            ) {
                Text(stringResource(R.string.detail_scrap_done))
            }
        }
    }
}

@Composable
private fun EditorButton(label: String, icon: ImageVector, container: Color, content: Color, onClick: () -> Unit) {
    YoinFilledTonalButton(
        onClick = onClick,
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = container, contentColor = content),
        contentPadding = EditorButtonPadding,
        modifier = Modifier.handPointer(),
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, maxLines = 1)
    }
}

private val NewEntryPadding = 14.dp

/** Lays the content [amount] wider on both sides than its parent's padding allows, keeping its own place. */
private fun Modifier.bleedHorizontally(amount: Dp): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val wide = constraints.maxWidth + (amount * 2).roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = wide))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-amount.roundToPx(), 0) }
}

/**
 * A new entry: its title first, then Ask Gemini, or Write to type it yourself (the button becomes Save). While
 * the empty title has the keyboard, the quick questions not asked yet sit under it; one fills the title.
 */
@Composable
private fun NewEntry(
    colors: ScrapbookColors,
    prompts: List<String>,
    onAsk: (String) -> Unit,
    onWrite: (heading: String, text: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = rememberTextFieldState()
    val body = rememberTextFieldState()
    var typing by remember { mutableStateOf(false) }
    var titleFocused by remember { mutableStateOf(false) }
    val titleFocus = remember { FocusRequester() }
    val bodyFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val card = remember { BringIntoViewRequester() }
    KeepAboveKeyboard(card, active = titleFocused || typing)
    val hasTitle = title.text.isNotBlank()
    val hasBody = body.text.isNotBlank()
    fun reset() {
        title.clearText()
        body.clearText()
        typing = false
        focusManager.clearFocus()
    }
    LaunchedEffect(typing) { if (typing) bodyFocus.requestFocus() }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .bringIntoViewRequester(card)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(NewEntryPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        EditField(
            state = title,
            hint = stringResource(R.string.detail_scrap_new_title_hint),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.surface,
            singleLine = true,
            modifier = Modifier
                .focusRequester(titleFocus)
                .onFocusChanged { titleFocused = it.isFocused },
        )
        AnimatedVisibility(
            visible = titleFocused && !hasTitle && prompts.isNotEmpty(),
            // The pills scroll out to the card's own edges (fading there), not to its padding.
            modifier = Modifier.bleedHorizontally(NewEntryPadding),
            enter = YoinMotion.expandVertically(YoinMotionRole.Standard) + YoinMotion.fadeIn(YoinMotionRole.Standard),
            exit = YoinMotion.shrinkVertically(YoinMotionRole.Standard) + YoinMotion.fadeOut(YoinMotionRole.Standard),
        ) {
            QuickPrompts(
                prompts = prompts,
                container = colors.ask,
                content = colors.onAsk,
                onPick = { prompt ->
                    title.setTextAndPlaceCursorAtEnd(prompt)
                    titleFocus.requestFocus()
                },
                contentPadding = PaddingValues(horizontal = NewEntryPadding),
                fadeEdges = true,
            )
        }
        AnimatedVisibility(
            visible = typing,
            enter = YoinMotion.expandVertically(YoinMotionRole.Standard) + YoinMotion.fadeIn(YoinMotionRole.Standard),
            exit = YoinMotion.shrinkVertically(YoinMotionRole.Standard) + YoinMotion.fadeOut(YoinMotionRole.Standard),
        ) {
            EditField(
                state = body,
                hint = stringResource(R.string.detail_scrap_new_text_hint),
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 1.5.em),
                color = MaterialTheme.colorScheme.surface,
                minHeight = 84.dp,
                modifier = Modifier.focusRequester(bodyFocus),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            YoinFilledTonalButton(
                onClick = {
                    onAsk(title.text.toString().trim())
                    reset()
                },
                enabled = hasTitle,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.ask,
                    contentColor = colors.onAsk,
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .handPointer(enabled = hasTitle),
            ) {
                Icon(imageVector = YoinSymbols.Sparkle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(aiString(R.string.ai_ask_provider), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            YoinButton(
                onClick = {
                    if (!typing) {
                        typing = true
                    } else {
                        onWrite(title.text.toString().trim(), body.text.toString().trim())
                        reset()
                    }
                },
                enabled = hasTitle && (!typing || hasBody),
                colors = ButtonDefaults.buttonColors(containerColor = colors.ink, contentColor = colors.onInk),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .handPointer(enabled = hasTitle && (!typing || hasBody)),
            ) {
                if (!typing) {
                    Icon(imageVector = YoinSymbols.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = stringResource(if (typing) R.string.detail_scrap_save else R.string.detail_scrap_write),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun NotesTab(
    target: ScrapTrackSheetTarget,
    lyrics: ScrapLyrics,
    colors: ScrapbookColors,
    onEdit: (ScrapEdit) -> Unit,
    onNotice: (ScrapNotice) -> Unit,
    onPlayFrom: (songId: String, positionMs: Long?) -> Unit,
    focusNote: String? = null,
) {
    val songId = target.track.songId
    val notes = target.notes
    var expanded by remember(songId) { mutableStateOf(false) }
    var editingNote by remember(songId) { mutableStateOf<String?>(null) }
    val drafts = remember(songId) { NoteDrafts() }
    val savedNotes = remember(songId) { SavedWords<String>() }
    val draft = drafts.land(notes)
    LaunchedEffect(drafts.saving) {
        if (drafts.saving != null) {
            delay(SavedNoteWaitMs)
            drafts.close()
        }
    }
    var picked by remember(songId) { mutableStateOf<String?>(null) }
    val rows = remember(lyrics.lines, notes, expanded, draft) { scrapNoteRows(lyrics.lines, notes, expanded, draft) }
    val noteDeleted = stringResource(R.string.detail_scrap_note_deleted)
    val playingFrom = stringResource(R.string.detail_scrap_playing_from)
    fun play(positionMs: Long?) {
        onPlayFrom(songId, positionMs)
        positionMs?.let { onNotice(ScrapNotice(playingFrom.format(formatNotePosition(it)), YoinSymbols.PlayArrow)) }
    }
    fun deleteNote(id: String) {
        editingNote = null
        onEdit(ScrapEdit.NoteText(id, ""))
        onNotice(ScrapNotice(noteDeleted, YoinSymbols.Delete, ScrapEdit.RestoreNote(id)))
    }
    val timed = lyrics.lines.isNotEmpty()
    val entries = buildList {
        if (timed) {
            add(NotesEntry.AllLyrics)
        } else if (lyrics.loading && notes.isEmpty()) {
            add(NotesEntry.Loading)
        }
        rows.forEach { add(NotesEntry.Row(it, drafts.keyOf(it))) }
        if (notes.isEmpty() && draft == null && !lyrics.loading) add(NotesEntry.Empty)
        // Without timed lyrics there is no line to start from: a note without a moment.
        if (!timed && !lyrics.loading && draft == null && editingNote == null) add(NotesEntry.NewNote)
    }

    FoldColumn(items = entries, itemKey = { it.key }, modifier = Modifier.fillMaxWidth()) { entry, leaving ->
        when (entry) {
            NotesEntry.AllLyrics ->
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    YoinFilledTonalButton(
                        onClick = {
                            drafts.close()
                            picked = null
                            expanded = !expanded
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier.handPointer(),
                    ) {
                        FoldSwap(target = expanded, wide = true) { all ->
                            Text(
                                stringResource(
                                    if (all) R.string.detail_scrap_collapse_lyrics else R.string.detail_scrap_expand_lyrics,
                                ),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            painter = rememberExpandSymbolPainter(expanded),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            NotesEntry.Loading ->
                SheetHint(stringResource(R.string.detail_scrap_lyrics_loading), Modifier.padding(vertical = 8.dp))
            // Label only without instructional subtitle, matching Now Playing's Note page.
            NotesEntry.Empty -> SheetHint(stringResource(R.string.detail_scrap_notes_empty), Modifier.padding(top = 12.dp))
            NotesEntry.NewNote ->
                Box(modifier = Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                    YoinFilledTonalButton(
                        onClick = { drafts.start(null) },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier.handPointer(),
                    ) {
                        Icon(imageVector = YoinSymbols.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.detail_scrap_new_note))
                    }
                }
            is NotesEntry.Row -> {
                val row = entry.row
                when (row) {
                    is ScrapNoteRow.Lyric -> LyricRow(
                        row = row,
                        menuOpen = picked == row.key,
                        onTap = { picked = row.key },
                        onDismissMenu = { picked = null },
                        onNewNote = {
                            picked = null
                            editingNote = null
                            drafts.start(row.line.startMs)
                        },
                        onPlay = {
                            picked = null
                            play(row.line.startMs)
                        },
                    )
                    // One place for a note through its editor, from its first word on ([NoteDrafts]).
                    is ScrapNoteRow.Note, is ScrapNoteRow.Draft -> {
                        val note = (row as? ScrapNoteRow.Note)?.note?.let { it.copy(text = savedNotes.read(it.noteId, it.text)) }
                        val id = note?.noteId
                        val writing = heldOnceLeaving(leaving, id == null || editingNote == id)
                        // One paper through both: it takes the other height, the words stay.
                        Box(
                            modifier = Modifier
                                .padding(vertical = 6.dp)
                                .fillMaxWidth()
                                .notePaper(
                                    paper = if (picked == row.key && !writing) colors.note.copy(alpha = 0.8f) else colors.note,
                                    rail = colors.noteMark,
                                ),
                        ) {
                            FoldSwap(target = writing, shared = 16.dp) { editing ->
                                if (editing || note == null) {
                                    NoteEditor(
                                        positionMs = if (row is ScrapNoteRow.Draft) row.positionMs else note?.positionMs,
                                        text = note?.text.orEmpty(),
                                        colors = colors,
                                        canDelete = heldOnceLeaving(id != null && editingNote != id, id != null),
                                        onDelete = { if (id == null) drafts.close() else deleteNote(id) },
                                        onDone = { text ->
                                            when {
                                                id == null -> if (text.isBlank()) {
                                                    drafts.close()
                                                } else if (drafts.save(text, notes)) {
                                                    onEdit(ScrapEdit.NewNote(songId, (row as? ScrapNoteRow.Draft)?.positionMs, text))
                                                }
                                                text.isBlank() -> deleteNote(id)
                                                else -> {
                                                    editingNote = null
                                                    if (text.trim() != note.text) {
                                                        savedNotes.save(id, note.text, text.trim())
                                                        onEdit(ScrapEdit.NoteText(id, text))
                                                    }
                                                }
                                            }
                                        },
                                    )
                                } else {
                                    NoteCard(
                                        note = note,
                                        colors = colors,
                                        focused = note.noteId == focusNote,
                                        lyricsIn = !lyrics.loading,
                                        menuOpen = picked == row.key,
                                        onTap = { picked = row.key },
                                        onDismissMenu = { picked = null },
                                        onEditNote = {
                                            picked = null
                                            drafts.close()
                                            editingNote = note.noteId
                                        },
                                        onPlay = {
                                            picked = null
                                            play(note.positionMs)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    is ScrapNoteRow.Gap -> Text(
                        text = "·  ·  ·", // i18n-allow: the gap between two passages
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                    )
                }
            }
        }
    }
}

/**
 * The note being written on the Note tab. Saved, its editor stays until the note itself is in the list and then turns
 * into it, in one place: the same words are never there twice.
 */
@Stable
private class NoteDrafts {
    class Saving(val text: String, val known: Set<String>)

    private var draft by mutableStateOf<ScrapNoteRow.Draft?>(null)
    var saving by mutableStateOf<Saving?>(null)
        private set

    /** The places of the notes written here. A note started from another line opens there while the first folds away. */
    private val places = HashMap<String, String>()
    private var made = 0

    fun start(positionMs: Long?) {
        if (draft?.positionMs != positionMs || draft == null || saving != null) made++
        saving = null
        draft = ScrapNoteRow.Draft(positionMs)
    }

    fun close() {
        saving = null
        draft = null
    }

    /** False: it is being saved already. */
    fun save(text: String, notes: List<ScrapNoteLine>): Boolean {
        if (saving != null) return false
        saving = Saving(text.trim(), notes.mapTo(HashSet()) { it.noteId })
        return true
    }

    /** The draft still to be shown now that [notes] are there. */
    fun land(notes: List<ScrapNoteLine>): ScrapNoteRow.Draft? {
        val saving = saving ?: return draft
        val note = notes.firstOrNull { it.noteId !in saving.known && it.text.trim() == saving.text } ?: return draft
        places[note.noteId] = "draft:$made"
        close()
        return null
    }

    fun keyOf(row: ScrapNoteRow): String = when (row) {
        is ScrapNoteRow.Draft -> "draft:$made"
        is ScrapNoteRow.Note -> places[row.note.noteId] ?: row.key
        else -> row.key
    }
}

/** A saved note is in the list well before this; if it never comes, its editor closes. */
internal const val SavedNoteWaitMs = 600L

/** One entry of the Note tab, top to bottom: the lyrics switch, the rows, and what stands in for them. */
private sealed interface NotesEntry {
    val key: String

    data class Row(val row: ScrapNoteRow, override val key: String) : NotesEntry

    data object AllLyrics : NotesEntry {
        override val key: String get() = "lyrics"
    }

    data object Loading : NotesEntry {
        override val key: String get() = "loading"
    }

    data object Empty : NotesEntry {
        override val key: String get() = "empty"
    }

    data object NewNote : NotesEntry {
        override val key: String get() = "newnote"
    }
}

@Composable
private fun LyricRow(
    row: ScrapNoteRow.Lyric,
    menuOpen: Boolean,
    onTap: () -> Unit,
    onDismissMenu: () -> Unit,
    onNewNote: () -> Unit,
    onPlay: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box {
        Text(
            text = row.line.text,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.sp,
                lineHeight = 1.75.em,
                fontWeight = if (row.noted) FontWeight.Medium else FontWeight.Normal,
            ),
            color = if (row.noted) scheme.onSurfaceVariant else scheme.outline,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(if (menuOpen) scheme.surfaceContainerHigh else Color.Transparent)
                .handPointer()
                .clickable(onClick = onTap)
                .padding(horizontal = InnerGutter),
        )
        YoinDropdownMenu(expanded = menuOpen, onDismissRequest = onDismissMenu) {
            YoinDropdownMenuItem(
                text = stringResource(R.string.detail_scrap_new_note),
                onClick = onNewNote,
                leadingIcon = { Icon(YoinSymbols.Add, contentDescription = null) },
            )
            YoinDropdownMenuItem(
                text = stringResource(R.string.detail_scrap_play_from, formatNotePosition(row.line.startMs)),
                onClick = onPlay,
                leadingIcon = { Icon(YoinSymbols.PlayArrow, contentDescription = null) },
            )
        }
    }
}

@Composable
private fun NoteCard(
    note: ScrapNoteLine,
    colors: ScrapbookColors,
    focused: Boolean,
    menuOpen: Boolean,
    onTap: () -> Unit,
    onDismissMenu: () -> Unit,
    onEditNote: () -> Unit,
    onPlay: () -> Unit,
    // False while the lyrics are still coming: their lines then land above the note and push it down, so
    // it is brought into view again once they are in (a slow lyrics read outlasts the settle delay).
    lyricsIn: Boolean = true,
) {
    val at = note.positionMs?.let(::formatNotePosition)
    // The note tapped on the page: brought into view and ringed in the page's ink, its actions a tap away.
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(focused, lyricsIn) {
        if (focused) {
            delay(FocusNoteSettleMs)
            bring.bringIntoView()
        }
    }
    val ring by animateColorAsState(
        targetValue = if (focused) colors.noteMark else colors.noteMark.copy(alpha = 0f),
        animationSpec = YoinMotion.effectsSpring(),
        label = "scrapNoteFocus",
    )
    Box(modifier = Modifier.bringIntoViewRequester(bring)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(2.dp, ring, NoteEditCardShape)
                .handPointer()
                .clickable(onClick = onTap)
                .padding(start = 24.dp, end = 14.dp, top = 10.dp, bottom = 12.dp),
        ) {
            if (at != null) SwapWords(NoteStampWords) { laidOut -> NoteEditStamp(at, colors.noteMark, laidOut) }
            // Drawn, not raw: headings, lists, to-dos and mentions as everywhere else notes are read.
            SwapWords(NoteWords, Modifier.padding(top = 2.dp)) { laidOut ->
                NoteMarkupText(
                    text = note.text,
                    style = userTextStyle(),
                    color = colors.onNote,
                    mentionColor = colors.noteMark,
                    onTextLayout = laidOut,
                )
            }
        }
        YoinDropdownMenu(expanded = menuOpen, onDismissRequest = onDismissMenu) {
            YoinDropdownMenuItem(
                text = stringResource(R.string.detail_scrap_edit_note),
                onClick = onEditNote,
                leadingIcon = { Icon(YoinSymbols.Edit, contentDescription = null) },
            )
            YoinDropdownMenuItem(
                text = at?.let { stringResource(R.string.detail_scrap_play_from, it) }
                    ?: stringResource(R.string.detail_scrap_cd_play),
                onClick = onPlay,
                leadingIcon = { Icon(YoinSymbols.PlayArrow, contentDescription = null) },
            )
        }
    }
}

/**
 * A note being written or changed in place: the app's one note menu ([NoteEditCard], shared with Now
 * Playing's long press) on the scrapbook's paper. An emptied existing note is deleted (with Undo).
 */
@Composable
private fun NoteEditor(
    positionMs: Long?,
    text: String,
    colors: ScrapbookColors,
    canDelete: Boolean,
    onDelete: () -> Unit,
    onDone: (String) -> Unit,
) {
    // The stored text, cursor at its end (NoteEditorState starts it there).
    val editor = remember { NoteEditorState(text) }
    NoteEditCard(
        editor = editor,
        positionMs = positionMs,
        colors = NoteEditCardColors(
            paper = colors.note,
            onPaper = colors.onNote,
            mark = colors.noteMark,
            ink = colors.ink,
            onInk = colors.onInk,
        ),
        canDelete = canDelete,
        onDelete = onDelete,
        onDone = onDone,
        paper = false,
    )
}

/** Keeps [requester]'s item in view while the keyboard moves (only while [active]). */
@Composable
internal fun KeepAboveKeyboard(requester: BringIntoViewRequester, active: Boolean = true) {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        snapshotFlow { ime.getBottom(density) }
            .distinctUntilChanged()
            .collect { requester.bringIntoView() }
    }
}

/** Keeps its slot while hidden, so the row beside it never jumps when an editor opens. */
@Composable
private fun EditButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Box(modifier = modifier.size(40.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = visible,
            enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            IconButton(onClick = onClick, modifier = Modifier.size(40.dp).handPointer()) {
                Icon(
                    imageVector = YoinSymbols.Edit,
                    contentDescription = stringResource(R.string.detail_scrap_cd_edit),
                    tint = tint,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SheetHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.outline,
        textAlign = TextAlign.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = InnerGutter),
    )
}

@Composable
internal fun EditField(
    state: TextFieldState,
    hint: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    minHeight: androidx.compose.ui.unit.Dp = 0.dp,
    // The keyboard's Send runs this (the album About sheet's question); null keeps the default action.
    imeSend: (() -> Unit)? = null,
    // What is typed here is also read outside the editor, under this name ([SwapWords]).
    words: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val laidOut = remember { arrayOf<(TextLayoutResult?) -> Unit>({}) }
    BasicTextField(
        state = state,
        textStyle = style.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = if (imeSend != null) ImeAction.Send else ImeAction.Default,
        ),
        onKeyboardAction = imeSend?.let { send -> { send() } },
        onTextLayout = { result -> result()?.let { laidOut[0](it) } },
        modifier = modifier.fillMaxWidth(),
        decorator = { field ->
            Box {
                // It comes in around the words once they are there, they do not cross its edge.
                val fade = if (words == null) Modifier.swapFade() else Modifier.swapFade(words, FieldRoom)
                Box(Modifier.matchParentSize().then(fade).clip(RoundedCornerShape(16.dp)).background(color))
                Box(modifier = Modifier.heightIn(min = minHeight).padding(horizontal = 14.dp, vertical = FieldRoom)) {
                    if (state.text.isEmpty()) {
                        Text(text = hint, style = style, color = scheme.onSurfaceVariant, modifier = Modifier.swapFade())
                    }
                    if (words == null) {
                        field()
                    } else {
                        SwapWords(words, ink = scheme.onSurface) { onLayout ->
                            laidOut[0] = onLayout
                            field()
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun FactLabelStyle(): TextStyle =
    MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp)

/** The sheet's side margin; rows add [InnerGutter] inside it so a pressed row's fill reaches past the text. */
private val SheetGutter = 16.dp
private val InnerGutter = 8.dp
private val FactLabelWidth = 76.dp

/** Above and below the words in a field. */
private val FieldRoom = 12.dp
private val EditorButtonPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

/** The sheet rises and the Note tab's lyrics land before the tapped note is scrolled to. */
private const val FocusNoteSettleMs = 450L
