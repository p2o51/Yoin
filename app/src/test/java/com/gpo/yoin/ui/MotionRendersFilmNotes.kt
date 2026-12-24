package com.gpo.yoin.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.album.aboutRef
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.model.LyricCredit
import com.gpo.yoin.data.model.LyricCreditRole
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.golden.rootBitmap
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.NoteDraft
import com.gpo.yoin.ui.component.NoteDraftState
import com.gpo.yoin.ui.component.NoteLine
import com.gpo.yoin.ui.component.NoteLineEmphasis
import com.gpo.yoin.ui.component.NoteSortMode
import com.gpo.yoin.ui.component.NoteTarget
import com.gpo.yoin.ui.component.NoteWriteBar
import com.gpo.yoin.ui.component.NoteWriteBarState
import com.gpo.yoin.ui.component.RatingClearTarget
import com.gpo.yoin.ui.desktop.noteWriteBarSlot
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.AboutEntryActions
import com.gpo.yoin.ui.nowplaying.AboutFullscreenPane
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.LocalAboutEntryActions
import com.gpo.yoin.ui.nowplaying.NoteFullscreenPane
import com.gpo.yoin.ui.nowplaying.RatingClearSlot
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

/**
 * Review renders of the About and Note motion, as frame sequences (not a check: skipped unless YOIN_RENDER_OUT names
 * a folder): one folder per spot, every second frame (32 ms) from the change until nothing moves any more.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersFilmNotes'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h560dp-notnight-hdpi")
class MotionRendersFilmNotes {

    @get:Rule
    val rule = createComposeRule()

    private val song = NoteTarget(songId = "subsonic:m1", title = "Harbour Lights", artist = "The Meridians")
    private var focus: FocusManager? = null

    // ── About ────────────────────────────────────────────────────────────

    private var entries by mutableStateOf(emptyList<SongAboutEntry>())

    private fun row(kind: String, key: String, answer: String, title: String? = null) = SongAboutEntry(
        titleKey = "t", artistKey = "a", albumKey = "al",
        titleDisplay = "Harbour Lights", artistDisplay = "The Meridians", albumDisplay = "Glass Orchard",
        kind = kind, entryKey = key, promptText = title, titleText = title,
        answerText = answer, createdAt = 0L, updatedAt = 0L,
    )

    private val lyricist = row(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_LYRICIST, "Mira Kade")
    private val review = row(
        SongAboutEntry.KIND_CANONICAL,
        SongAboutEntry.CANON_REVIEW,
        "The last song written for the record, put down in one evening on a hotel notepad. A piano a little out of " +
            "tune and the sound of trams open it.",
    )
    private val older = row(
        SongAboutEntry.KIND_ASK,
        "older",
        "The bridge is played on a borrowed harmonium; it breathes in audibly before the last chorus.",
        "What plays in the bridge?",
    )
    private val new = row(
        SongAboutEntry.KIND_ASK,
        "new",
        "The harbour is the one the band could see from the studio window. The lights are the ferries, counted aloud " +
            "at the end of the second verse, and the last one never comes in.",
        "Which harbour is it?",
    )
    private val newer = row(SongAboutEntry.KIND_ASK, "newer", "Two months, in an old seaside inn.", "How long did it take?")

    private val credits = LyricCredits(
        roles = listOf(
            LyricCredit("Composer", "Mira Kade", LyricCreditRole.Composer),
            LyricCredit("Guitar", "Kiri Ono"),
            LyricCredit("Harmonium", "Sora Hayama"),
            LyricCredit("Mixing", "Lin Chuan"),
            LyricCredit("Mastering", "Haru Takashima"),
        ),
        notices = listOf("All rights reserved"),
    )

    private val regenerating = MutableStateFlow(emptySet<AlbumScrapbookAboutRef>())
    private val actions = AboutEntryActions(regenerating, canManage = { false }, onManage = {}, onRegenerate = {})

    private fun about(first: List<SongAboutEntry>, credits: LyricCredits? = null) {
        entries = first
        scene {
            CompositionLocalProvider(LocalAboutEntryActions provides actions) {
                AboutFullscreenPane(
                    aboutUiState = AboutUiState.Ready(entries),
                    onRetryCanonical = {},
                    credits = credits,
                    contentBottomPadding = 24.dp,
                    // As in Now Playing: the page is as tall as its host, and scrolls.
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    @Test fun answerWrittenAgain() {
        about(listOf(lyricist, review, new, older))
        regenerating.value = setOf(new.aboutRef())
        record("answer-written-again-starts", frames = 14)
        entries = listOf(lyricist, review, new.copy(answerText = "The one under the studio window."), older)
        regenerating.value = emptySet()
        record("answer-written-again-arrives")
    }

    @Test fun askAnswerArrives() {
        about(listOf(lyricist, review, older))
        entries = listOf(lyricist, review, new, older)
        record("ask-answer-arrives")
    }

    @Test fun askAnswerArrivesFirst() {
        about(listOf(lyricist, older))
        entries = listOf(lyricist, new, older)
        record("ask-answer-arrives-no-review")
    }

    @Test fun askAnswerInterrupted() {
        about(listOf(lyricist, review, older))
        entries = listOf(lyricist, review, new, older)
        record("ask-answer-second-on-the-way", frames = 4, last = false)
        entries = listOf(lyricist, review, newer, new, older)
        record("ask-answer-second-on-the-way", from = 4)
    }

    @Test fun askAnswerInterruptedWithoutReview() {
        about(listOf(lyricist, older))
        entries = listOf(lyricist, new, older)
        record("ask-answer-second-no-review", frames = 4, last = false)
        entries = listOf(lyricist, newer, new, older)
        record("ask-answer-second-no-review", from = 4)
    }

    @Test fun longAnswerWrittenAgain() {
        val long = new.copy(answerText = List(3) { new.answerText }.joinToString(" "))
        about(listOf(lyricist, long, older))
        regenerating.value = setOf(new.aboutRef())
        record("long-answer-written-again-starts", frames = 30)
        entries = listOf(lyricist, long.copy(answerText = long.answerText + " It ends there."), older)
        regenerating.value = emptySet()
        record("long-answer-written-again-arrives")
    }

    @Test fun longAnswerTurnedRound() {
        val long = new.copy(answerText = List(3) { new.answerText }.joinToString(" "))
        about(listOf(lyricist, long, older))
        regenerating.value = setOf(new.aboutRef())
        record("long-answer-turned-round", frames = 4, last = false)
        regenerating.value = emptySet()
        record("long-answer-turned-round", from = 4)
    }

    /** The generate button, tapped, and a short answer. */
    @Test fun offerHandsOver() {
        var state by mutableStateOf<AboutUiState>(AboutUiState.OnRequest)
        scene {
            AboutFullscreenPane(
                aboutUiState = state,
                onRetryCanonical = { state = AboutUiState.Loading },
                contentBottomPadding = 24.dp,
                modifier = Modifier.fillMaxSize(),
            )
        }
        tapText("Generate with Gemini")
        settle()
        state = AboutUiState.Ready(listOf(lyricist, review.copy(answerText = "Written in one evening.")))
        record("offer-hands-over")
    }

    @Test fun creditsMore() {
        about(listOf(lyricist, review), credits)
        tapText("4 more")
        record("credits-more-open")
        tapText("Show less")
        record("credits-more-close")
    }

    @Test fun creditsMoreInterrupted() {
        about(listOf(lyricist, review), credits)
        tapText("4 more")
        record("credits-more-turned-round", frames = 4, last = false)
        tapText("Show less")
        record("credits-more-turned-round", from = 4)
    }

    // ── The write bar ────────────────────────────────────────────────────

    private var playhead by mutableStateOf(91_000L)
    private var notes by mutableStateOf(emptyList<SongNote>())
    private var deleted by mutableStateOf<SongNote?>(null)

    /** The Note page over its write bar, the bar in a slot that follows its height (as every host's does). */
    private fun notePage(bar: NoteWriteBarState = NoteWriteBarState(NoteDraftState()), first: List<SongNote> = lines, inline: Boolean = false) {
        notes = first
        scene {
            Column(modifier = Modifier.fillMaxSize()) {
                NoteFullscreenPane(
                    notes = notes,
                    sortMode = NoteSortMode.Timeline,
                    onSortModeChange = {},
                    positionMs = { playhead },
                    onSeekToMs = {},
                    draftState = bar.draftState,
                    current = song,
                    writing = bar.open,
                    onDelete = {},
                    deleted = deleted,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                NoteWriteBar(
                    state = bar,
                    current = song,
                    positionMs = { playhead },
                    onSave = { request -> notes = notes + note("saved", request.anchorMs ?: 0L, request.content) },
                    filledAtRest = true,
                    inline = inline,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).noteWriteBarSlot(bar),
                )
            }
        }
    }

    private val lines = listOf(
        note("a", 12_000L, "Bass walks up the stairs in the intro"),
        note("b", 48_000L, "Everyone shouts here"),
        note("c", 83_000L, "Chorus comes in, that last summer bus"),
    )

    private fun note(id: String, at: Long, text: String) = SongNote(
        id = id, trackId = "m1", content = text, createdAt = 1L, updatedAt = 1L,
        title = song.title, artist = song.artist, positionMs = at,
    )

    private fun openBar() {
        rule.onNode(hasSetTextAction()).performClick()
    }

    private fun closeBar() {
        rule.runOnUiThread { focus?.clearFocus() }
    }

    @Test fun noteBarOpensAndCloses() {
        notePage()
        openBar()
        record("note-bar-opens")
        closeBar()
        record("note-bar-closes")
    }

    @Test fun inlineNoteBarOpensAndCloses() {
        notePage(inline = true)
        openBar()
        record("note-inline-bar-opens")
        closeBar()
        record("note-inline-bar-closes")
        openBar()
        settle()
        closeBar()
        record("note-inline-bar-turned-round", frames = 3, last = false)
        openBar()
        record("note-inline-bar-turned-round", from = 3)
    }

    @Test fun noteBarReopenedOnTheWay() {
        notePage()
        openBar()
        settle()
        closeBar()
        record("note-bar-reopened", frames = 3, last = false)
        openBar()
        record("note-bar-reopened", from = 3)
    }

    @Test fun firstLetter() {
        notePage()
        openBar()
        settle()
        playhead += 5_000L
        settle()
        rule.onNode(hasSetTextAction()).performTextInput("A")
        record("note-first-letter")
        rule.onNode(hasSetTextAction()).performTextClearance()
        record("note-letter-gone")
    }

    @Test fun carriedDraftClosesUp() {
        val waiting = NoteDraft(text = "the outro hits", anchorMs = 58_000L, target = song.copy(songId = "subsonic:other"))
        val bar = NoteWriteBarState(NoteDraftState(waiting))
        notePage(bar)
        tapText("Save")
        record("note-carried-draft-saved")
    }

    // ── The Note page ────────────────────────────────────────────────────

    @Test fun emptyToList() {
        notePage(first = emptyList())
        openBar()
        record("note-empty-to-list")
        closeBar()
        record("note-list-to-empty")
    }

    @Test fun emptyToListTurnedRound() {
        notePage(first = emptyList())
        openBar()
        record("note-empty-turned-round", frames = 2, last = false)
        closeBar()
        record("note-empty-turned-round", from = 2)
    }

    @Test fun firstNoteSaved() {
        notePage(first = emptyList())
        openBar()
        settle()
        rule.onNode(hasSetTextAction()).performTextInput("Clap along")
        settle()
        tapText("Save")
        record("note-first-saved")
        // Still writing as the only note goes: the count row closes over the list.
        notes = emptyList()
        record("note-only-one-goes")
    }

    @Test fun noteGoesFromTheList() {
        notePage()
        settle()
        notes = lines.drop(1)
        record("note-one-goes")
        notes = lines
        record("note-one-comes-back")
    }

    @Test fun noteDeletedOnThePage() {
        notePage()
        settle()
        deleted = lines[1]
        notes = lines - lines[1]
        record("note-deleted")
        deleted = null
        notes = lines
        record("note-undone")
    }

    // ── The collapsed notes ──────────────────────────────────────────────

    @Config(qualifiers = "w400dp-h200dp-notnight-xhdpi")
    @Test fun glanceLineChanges() {
        var current by mutableStateOf(0)
        scene(heightDp = 200) {
            Column {
                lines.forEachIndexed { i, line ->
                    NoteLine(
                        stamp = listOf("0:12", "0:48", "1:23")[i],
                        text = line.content,
                        isActive = i == current,
                        emphasis = NoteLineEmphasis.Glance,
                        distance = abs(i - current),
                        interactive = false,
                    )
                }
            }
        }
        current = 1
        record("note-glance-line")
        current = 2
        record("note-glance-turned-round", frames = 3, last = false)
        current = 1
        record("note-glance-turned-round", from = 3)
    }

    @Config(qualifiers = "w400dp-h200dp-notnight-xhdpi")
    @Test fun glanceLineChangesRightToLeft() {
        var current by mutableStateOf(0)
        scene(heightDp = 200) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Column {
                    lines.forEachIndexed { i, line ->
                        NoteLine(
                            stamp = listOf("0:12", "0:48", "1:23")[i],
                            text = line.content,
                            isActive = i == current,
                            emphasis = NoteLineEmphasis.Glance,
                            distance = abs(i - current),
                            interactive = false,
                        )
                    }
                }
            }
        }
        current = 1
        record("note-glance-line-rtl")
    }

    // ── The rating's clear button ────────────────────────────────────────

    @Config(qualifiers = "w120dp-h120dp-notnight-xxhdpi")
    @Test fun ratingClearLetsGo() {
        val target = RatingClearTarget()
        scene(widthDp = 120, heightDp = 120) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                RatingClearSlot(target = target, starred = false) { Heart() }
            }
        }
        target.armed = true
        record("rating-clear-arms")
        target.over = true
        record("rating-clear-over")
        target.armed = false
        target.over = false
        record("rating-clear-released")
    }

    @Composable
    private fun Heart() {
        Box(
            modifier = Modifier.size(44.dp).background(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.shapes.extraLarge),
            contentAlignment = Alignment.Center,
        ) {
            Icon(YoinSymbols.Favorite, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
        }
    }

    // ── Taking the frames ────────────────────────────────────────────────

    private fun scene(widthDp: Int = 400, heightDp: Int = 560, content: @Composable () -> Unit) {
        assumeTrue("YOIN_RENDER_OUT not set", Goldens.renderOut("FilmNotes") != null)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            focus = LocalFocusManager.current
            YoinTheme {
                ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(16.dp),
                    ) { content() }
                }
            }
        }
        settle()
    }

    private fun settle() = rule.mainClock.advanceTimeBy(1_200L)

    private fun tapText(text: String) {
        rule.onNodeWithText(text).performClick()
    }

    /** The state as it was at 00, then every second frame; [last] false stops after [frames], to be turned round. */
    private fun record(spot: String, frames: Int = 40, from: Int = 0, last: Boolean = true) {
        val dir = File(Goldens.renderOut("FilmNotes")!!, spot)
        var before: Bitmap? = null
        var still = 0
        for (i in 0 until frames) {
            if (i > 0 || from > 0) repeat(2) { rule.mainClock.advanceTimeByFrame() }
            // Twice: a layer made in this very frame is recorded by the first draw and only shows in the second.
            rule.rootBitmap()
            val bitmap = rule.rootBitmap()
            Goldens.saveRender(bitmap, File(dir, "%s-%02d.png".format(spot, from + i)), golden = null)
            still = if (before?.sameAs(bitmap) == true) still + 1 else 0
            before = bitmap
            if (last && i >= 6 && still >= 3) break
        }
        if (last) settle()
    }
}
