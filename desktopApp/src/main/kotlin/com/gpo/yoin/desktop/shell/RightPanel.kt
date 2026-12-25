package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.NoteRef
import com.gpo.yoin.desktop.app.PanelTab
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import com.gpo.yoin.desktop.ported.component.NoteInk
import com.gpo.yoin.desktop.notes.NoteField
import com.gpo.yoin.desktop.notes.NoteFormatBar
import com.gpo.yoin.desktop.notes.NoteMarkupText
import com.gpo.yoin.desktop.notes.toggleTodo
import com.gpo.yoin.desktop.res.note_actions
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackLyrics
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.AboutReceipt
import com.gpo.yoin.desktop.ported.component.LyricsList
import com.gpo.yoin.desktop.ported.component.ReceiptRow
import com.gpo.yoin.ui.component.ratingLabel
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import com.gpo.yoin.desktop.res.about_added
import com.gpo.yoin.desktop.res.about_album
import com.gpo.yoin.desktop.res.about_arranger
import com.gpo.yoin.desktop.res.about_artist
import com.gpo.yoin.desktop.res.about_composer
import com.gpo.yoin.desktop.res.about_empty
import com.gpo.yoin.desktop.res.about_format
import com.gpo.yoin.desktop.res.about_genre
import com.gpo.yoin.desktop.res.about_less
import com.gpo.yoin.desktop.res.about_lyricist
import com.gpo.yoin.desktop.res.about_lyrics_from
import com.gpo.yoin.desktop.res.about_more
import com.gpo.yoin.desktop.res.about_plays
import com.gpo.yoin.desktop.res.about_producer
import com.gpo.yoin.desktop.res.about_score
import com.gpo.yoin.desktop.res.about_server_rating
import com.gpo.yoin.desktop.res.about_source
import com.gpo.yoin.desktop.res.about_track
import com.gpo.yoin.desktop.res.about_year
import com.gpo.yoin.desktop.res.lyrics_loading
import com.gpo.yoin.desktop.res.lyrics_translate
import com.gpo.yoin.desktop.res.note_placeholder
import com.gpo.yoin.desktop.res.note_save
import com.gpo.yoin.desktop.res.nothing_playing
import com.gpo.yoin.desktop.res.panel_about
import com.gpo.yoin.desktop.res.panel_close
import com.gpo.yoin.desktop.res.panel_lyrics
import com.gpo.yoin.desktop.res.panel_note
import com.gpo.yoin.shared.data.model.LyricCreditRole
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.formatTrackDurationMs
import org.jetbrains.compose.resources.stringResource

/**
 * The optional right panel (SPEC item 8): only the three tabs, Lyrics / About / Note, and their content —
 * no cover, rating, transport or note row (the bottom bar has those). ⌘⇧P opens and closes it.
 */
@Composable
fun RightPanel(app: YoinApp, width: Float, modifier: Modifier = Modifier) {
    val current by remember(app) { app.playback.map { it.current }.distinctUntilChanged() }
        .collectAsState(app.playback.value.current)
    val item = remember(current) { current?.let(app::itemFor) }
    Column(
        modifier.fillMaxHeight().width(width.dp).clip(YoinShapeTokens.ExtraLarge)
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PanelTab.entries.forEach { tab ->
                    TabLabel(
                        stringResource(
                            when (tab) {
                                PanelTab.LYRICS -> Res.string.panel_lyrics
                                PanelTab.ABOUT -> Res.string.panel_about
                                PanelTab.NOTE -> Res.string.panel_note
                            },
                        ),
                        app.panelTab == tab,
                    ) { app.selectTab(tab) }
                }
            }
            RoundKey(YoinSymbols.Close, stringResource(Res.string.panel_close), { app.togglePanel() }, keys = "$CMD ⇧ P", size = 36.dp, iconSize = 20.dp)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (item == null) {
                Text(
                    stringResource(Res.string.nothing_playing), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Center),
                )
            } else {
                AnimatedContent(app.panelTab, transitionSpec = { fadeIn(YoinMotion.defaultEffectsSpec()) togetherWith fadeOut(YoinMotion.fastEffectsSpec()) }) { tab ->
                    when (tab) {
                        PanelTab.LYRICS -> LyricsTab(app, item)
                        PanelTab.ABOUT -> AboutTab(app, item)
                        PanelTab.NOTE -> NoteTab(app, item)
                    }
                }
            }
        }
    }
}

@Composable
private fun TabLabel(label: String, selected: Boolean, onClick: () -> Unit) {
    val c by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        YoinMotion.fastEffectsSpec(),
    )
    Text(
        label,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
        color = c,
        // VoiceOver: Lyrics / About / Note are tabs, the open one selected.
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).pointerHoverIcon(PointerIcon.Hand).clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 6.dp, vertical = 6.dp),
    )
}

@Composable
fun LyricsTab(app: YoinApp, item: TrackItem, modifier: Modifier = Modifier) {
    val ly by app.lyrics.collectAsState()
    // YOI-61 phase 4: drive position directly from the StateFlow inside produceState and read via derivedStateOf so
    // LyricsTab recomposes 0 times on 4 Hz player ticks and only recomposes when the active lyric line changes.
    val pos = rememberPositionState(app.playback)
    val tools = app.lyricTools
    val mine: TrackLyrics? = ly?.takeIf { it.first == item.key }?.second
    val lines = mine?.lyrics?.lines.orEmpty()
    // YOI-70: while the progress bar is dragged, the line at the drag (Android's scrub preview).
    val currentLine by remember(mine) { derivedStateOf { mine?.lyrics?.lineIndexAt(tools.previewMs ?: pos.value) ?: -1 } }
    val selection = rememberLyricsSelection(app, mine)
    when {
        // No lines, so no tool pill: Sing keeps its own at the foot, where the pill would be.
        ly?.first == item.key && mine == null -> Box(modifier.fillMaxSize()) {
            Hint(stringResource(Res.string.lyrics_loading))
            SingPill(app, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
        }
        lines.isEmpty() -> Box(modifier.fillMaxSize()) {
            NoLyrics(app, Anchors.LYRICS_TOOLS_PANEL)
            SingPill(app, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
        }
        else -> Box(modifier.fillMaxSize()) {
            LyricsList(
                lines = lines,
                songKey = item.key,
                currentIndex = currentLine,
                onSeek = { tools.follow(); app.player.seekTo(it) },
                modifier = Modifier.fillMaxSize(),
                // A size up from Android's phone list (bodyLarge → titleLarge, Android's full-screen lyrics use
                // headlineSmall): the panel is read from a desk, not held in a hand (YOI-43).
                lineStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 29.sp),
                anchor = 0.42f,
                linePadding = 7.dp,
                fadeTop = 36.dp,
                // Room under the last line for the tools.
                fadeBottom = 96.dp,
                horizontalPadding = 20.dp,
                translations = mine?.translations.orEmpty(),
                showTranslation = app.showTranslation,
                following = tools.following,
                recenterTick = tools.recenterTick,
                onUserScroll = tools::userScrolled,
                selection = selection,
            )
            LyricsToolPill(
                app, item, Anchors.LYRICS_TOOLS_PANEL, hasLines = true, synced = mine?.lyrics?.synced == true,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
            )
        }
    }
}

/**
 * The lyrics' Translate key (Android's LyricsActionBar Translate): 文A, turning while a translation is fetched, lit while
 * one shows; ⌘T.
 */
@Composable
fun TranslateKey(app: YoinApp, size: androidx.compose.ui.unit.Dp = 40.dp, iconSize: androidx.compose.ui.unit.Dp = 22.dp, tipAbove: Boolean = false) {
    RoundKey(
        com.gpo.yoin.symbols.rememberTranslateSymbolPainter(app.translating),
        stringResource(Res.string.lyrics_translate),
        { app.translateLyrics() },
        modifier = Modifier.testTag(LyricsKeyTags.TRANSLATE),
        keys = "$CMD T",
        selected = app.showTranslation,
        size = size, iconSize = iconSize, tipAbove = tipAbove,
    )
}

object LyricsKeyTags {
    const val TRANSLATE = "lyrics.translateKey"
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The About receipt for a song: credits from its lyrics, then everything the service says. */
@Composable
fun aboutRows(app: YoinApp, item: TrackItem): Triple<List<ReceiptRow>, List<com.gpo.yoin.shared.data.model.LyricCredit>, List<String>> {
    val ly by app.lyrics.collectAsState()
    val store by app.store.data.collectAsState()
    val lyrics = ly?.takeIf { it.first == item.key }?.second
    val credits = lyrics?.lyrics?.credits
    val t = item.track
    val rows = buildList {
        fun add(label: String, v: String?) { if (!v.isNullOrBlank()) add(ReceiptRow(label, v)) }
        add(stringResource(Res.string.about_lyricist), credits?.namesFor(LyricCreditRole.Lyricist))
        add(stringResource(Res.string.about_composer), credits?.namesFor(LyricCreditRole.Composer) ?: item.composer)
        add(stringResource(Res.string.about_arranger), credits?.namesFor(LyricCreditRole.Arranger))
        add(stringResource(Res.string.about_producer), credits?.namesFor(LyricCreditRole.Producer))
        add(stringResource(Res.string.about_artist), t.artist)
        add(stringResource(Res.string.about_album), t.album)
        add(stringResource(Res.string.about_track), listOfNotNull(item.disc?.takeIf { it > 1 }?.let { "$it-" }, item.number?.toString()).joinToString("").ifBlank { null })
        add(stringResource(Res.string.about_year), item.year?.toString())
        add(stringResource(Res.string.about_genre), item.genre)
        add(
            stringResource(Res.string.about_format),
            listOfNotNull(
                item.format,
                item.bitDepth?.let { b -> item.sampleRate?.let { "$b-bit / ${it / 1000.0} kHz" } } ?: item.sampleRate?.let { "${it / 1000.0} kHz" },
                item.bitRate?.let { "$it kbps" },
            ).joinToString(" · ").ifBlank { null },
        )
        add(stringResource(Res.string.about_score), store.ratings[item.key]?.let { ratingLabel(it) })
        // What the server holds (Android's About receipt: Subsonic's 1–5 stars, as loaded).
        add(stringResource(Res.string.about_server_rating), item.serverRating?.takeIf { it in 1..5 }?.let { "★".repeat(it) + "☆".repeat(5 - it) })
        add(stringResource(Res.string.about_plays), item.playCount?.toString())
        add(stringResource(Res.string.about_added), item.addedAt?.take(10))
        add(stringResource(Res.string.about_source), t.source.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() })
        add(stringResource(Res.string.about_lyrics_from), lyrics?.provider?.takeIf { lyrics.lyrics != null })
    }
    return Triple(rows, credits?.others.orEmpty(), credits?.notices.orEmpty())
}

@Composable
fun AboutTab(app: YoinApp, item: TrackItem, modifier: Modifier = Modifier) {
    val (rows, others, notices) = aboutRows(app, item)
    val more = stringResource(Res.string.about_more, others.size)
    val moreFmt: (Int) -> String = { _ -> more }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        if (rows.isEmpty()) {
            Hint(stringResource(Res.string.about_empty))
        } else {
            AboutReceipt(rows, others, notices, moreFmt, stringResource(Res.string.about_less))
        }
        // The phone's About for the song (cloud sync, read only): shell/PhoneSongAbout.kt.
        PhoneSongAbout(app, item)
    }
}

@Composable
fun NoteTab(app: YoinApp, item: TrackItem, modifier: Modifier = Modifier) {
    val trackNotes by remember(app, item.key) { app.store.data.map { it.notes[item.key].orEmpty() }.distinctUntilChanged() }
        .collectAsState(app.store.data.value.notes[item.key].orEmpty())
    val playingId by remember(app) { app.playback.map { it.current?.id }.distinctUntilChanged() }
        .collectAsState(app.playback.value.current?.id)
    val notes = remember(trackNotes) { trackNotes.sortedBy { it.atMs ?: -1 } }
    val menuLabels = noteMenuLabels()
    val playingHere = playingId == item.track.id
    Column(modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(notes, key = { it.id }) { n ->
                val ref = NoteRef(item.key, n.id)
                if (app.editingNote == ref && app.editingIn == com.gpo.yoin.desktop.app.NotePlace.PANEL) {
                    val draft = remember(ref, n.text) { app.noteEdit(ref, n.text) }
                    NoteEditCard(
                        draft = draft, positionMs = n.atMs, colors = noteEditColors(), canDelete = true,
                        onDelete = { app.deleteNote(ref) },
                        onDone = { text -> app.finishEditing(ref, draft, text) },
                        onCancel = { app.stopEditing(ref) },
                        nowMs = if (playingHere) app::positionNow else null,
                        onAlignToNow = { text, atMs -> app.finishEditing(ref, draft, text, atMs) },
                        onTyping = { app.typing = it },
                        modifier = itemPlacement(),
                    )
                } else {
                    NoteLine(
                        app, ref, n, menuLabels, playingHere = playingHere, modifier = itemPlacement(),
                    ) { n.atMs?.let { app.player.seekTo(it) } }
                }
            }
            // 被提及: the notes and reviews on this Mac that name this song.
            item(key = "backlinks") { com.gpo.yoin.desktop.notes.TrackBacklinks(app, item, Modifier.padding(top = 10.dp)) }
        }
        // YOI-61 phase 4: isolate the 5 Hz position tick inside the composer pill so the notes list recomposes 0 times/s.
        NoteComposerRow(app, item)
    }
}

/**
 * The composer under the notes: the second it will file at, the note field (mentions with @, Markdown shortcuts; ↩ saves,
 * ⇧↩ breaks the line) and Send. While it has focus the formatting bar sits above it.
 */
@Composable
private fun NoteComposerRow(app: YoinApp, item: TrackItem) {
    val s by app.playback.collectAsState()
    val pos = rememberPositionMs(s)
    val draft = app.noteDraft
    val field = draft.field
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(app.noteRequestAtMs) {
        app.noteRequestAtMs?.let {
            draft.request(app.notePin(item, it))
            runCatching { focus.requestFocus() }
            app.noteRequestAtMs = null
        }
    }
    // The song and second are pinned at the first keystroke (the words belong to that moment, not to when Send is pressed).
    val started = field.text.isNotEmpty()
    val at = draft.pin?.takeIf { started || it.item.key == item.key }?.atMs ?: pos
    // Words started on another song: its cover sits beside their second (Android's NoteStampChip).
    val carried = draft.pin?.item?.takeIf { started && it.key != item.key }
    val latestPos by rememberUpdatedState(pos)
    LaunchedEffect(started, item.key) {
        if (started) draft.start(app.notePin(item, latestPos)) else draft.follow(item)
    }
    // Put away without words, it keeps no second either.
    DisposableEffect(draft) { onDispose { if (field.text.isEmpty()) draft.clear() } }
    fun save() {
        if (field.text.isBlank()) return
        val pin = draft.pin ?: app.notePin(item, latestPos)
        app.addNote(pin.item, pin.atMs, field.text, pin.accountId)
        draft.clear()
    }
    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        if (focused || field.text.isNotEmpty()) {
            NoteFormatBar(field, MaterialTheme.colorScheme.onSurfaceVariant, focus, Modifier.padding(start = 6.dp, bottom = 4.dp))
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(start = 6.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.padding(vertical = 6.dp).height(32.dp).testTag(NoteComposerTags.STAMP).clip(YoinShapeTokens.Full).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(start = if (carried != null) 6.dp else 10.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                carried?.let {
                    CoverImage(it.track.coverUrl, Modifier.size(24.dp), YoinArtworkShapes.Thumb, requestSize = 48.dp, contentDescription = it.track.title)
                    Spacer(Modifier.width(8.dp))
                }
                Text(formatTrackDurationMs(at, hours = true), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge.withTabularFigures().copy(fontWeight = FontWeight.SemiBold))
            }
            Box(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
                if (field.text.isEmpty()) {
                    Text(stringResource(Res.string.note_placeholder, formatTrackDurationMs(at, hours = true)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                NoteField(
                    field,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    ink = NoteInk(MaterialTheme.colorScheme.primary),
                    quiet = MaterialTheme.colorScheme.onSurfaceVariant,
                    cursor = MaterialTheme.colorScheme.primary,
                    onFocus = { focused = it; app.typing = it },
                    modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp).focusRequester(focus).testTag(NoteComposerTags.FIELD)
                        .onPreviewKeyEvent { e ->
                            val cmd = if (com.gpo.yoin.desktop.DesktopOs.isMac) e.isMetaPressed else e.isCtrlPressed
                            if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && !cmd && !e.isShiftPressed) {
                                save(); true
                            } else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) {
                                draft.clear(); false
                            } else {
                                false
                            }
                        },
                )
            }
            Tip(stringResource(Res.string.note_save), RETURN_KEY, above = true) {
                Box(
                    Modifier.size(36.dp).clip(YoinShapeTokens.Full).background(MaterialTheme.colorScheme.primary)
                        .pointerHoverIcon(PointerIcon.Hand).clickable(enabled = field.text.isNotBlank()) { save() },
                    contentAlignment = Alignment.Center,
                ) { Icon(YoinSymbols.Send, stringResource(Res.string.note_save), tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp)) }
            }
        }
    }
}

object NoteComposerTags {
    const val FIELD = "note.composer.field"
    const val STAMP = "note.composer.stamp"
}

/**
 * One note in the Note panel: its second and its words (mentions as "@Title" chips). Click seeks there; double-click
 * (or Edit in its menu) opens the note card in place; right-click or the ⋯ key that shows on hover opens the note's
 * menu (Edit, Align to now, Delete).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun NoteLine(app: YoinApp, ref: NoteRef, n: Note, labels: NoteMenuLabels, playingHere: Boolean, modifier: Modifier = Modifier, onSeek: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    val shape = RoundedCornerShape(14.dp)
    var keyAt by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Row(
        modifier.fillMaxWidth().clip(shape).menuTargetRing(app, "note:" + n.id, shape).background(MaterialTheme.colorScheme.primaryContainer)
            .testTag(NoteEditTags.row(n.id))
            .contextMenu({ app.openMenu(it) }) { at -> noteMenu(app, labels, at, ref, n, playingHere) }
            // YOI-61: the press seeks at once; the second click of a double-click (macOS's click count) edits.
            .desktopClickable(interactionSource = source, indication = null, onDoubleClick = { app.startEditing(ref, com.gpo.yoin.desktop.app.NotePlace.PANEL) }, onClick = onSeek)
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Text(
            n.atMs?.let { formatTrackDurationMs(it, hours = true) } ?: "—",
            style = MaterialTheme.typography.labelLarge.withTabularFigures().copy(fontWeight = FontWeight.SemiBold),
            color = ink.copy(alpha = 0.7f),
            modifier = Modifier.width(48.dp),
        )
        NoteMarkupText(
            n.text,
            style = MaterialTheme.typography.bodyMedium, color = ink, mentionColor = ink, modifier = Modifier.weight(1f),
            onToggleChecklist = { line -> app.toggleTodo(ref, n.text, line) },
        )
        Box(
            Modifier.size(28.dp).onGloballyPositioned { c -> keyAt = c.positionInWindow() + androidx.compose.ui.geometry.Offset(0f, c.size.height.toFloat()) }
                .clip(YoinShapeTokens.Full).testTag(NoteEditTags.more(n.id))
                .then(if (hovered || app.menu?.target == "note:" + n.id) Modifier.background(ink.copy(alpha = 0.08f)).handCursor().clickable { app.openMenu(noteMenu(app, labels, keyAt, ref, n, playingHere)) } else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (hovered || app.menu?.target == "note:" + n.id) Icon(YoinSymbols.MoreHorizontal, stringResource(Res.string.note_actions), Modifier.size(18.dp), tint = ink.copy(alpha = 0.8f))
        }
    }
}
