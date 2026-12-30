package com.gpo.yoin.ui.inbox.image

import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxPlaylistAccountTab
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An opened Inbox picture under the finger, and for whoever uses it without one. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h915dp-mdpi")
class InboxImageScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun words(id: Int) = context.getString(id)

    private val done = mutableListOf<String>()
    private var back: OnBackPressedDispatcher? = null

    private val actions = object : InboxImageActions {
        override fun play(key: String) { done += "play $key" }
        override fun playAll() { done += "play all" }
        override fun openSources() { done += "sources" }
        override fun chooseSource(profileId: String) { done += "source $profileId" }
        override fun save(key: String) { done += "save $key" }
        override fun saveAll() { done += "save all" }
        override fun confirm(key: String) { done += "confirm $key" }
        override fun remove(key: String) { done += "remove $key" }
        override fun openWords(target: String?) { done += "words $target" }
        override fun pickWords(indices: Set<Int>, on: Boolean) { done += "pick $indices $on" }
        override fun setQuery(query: String) { done += "say $query" }
        override fun byLetter(on: Boolean) { done += "letters $on" }
        override fun drop() { done += "drop" }
        override fun done() { done += "done" }
        override fun openText(id: String) { done += "text $id" }
        override fun pickHit(hit: ImageHitUi) { done += "hit ${hit.key}" }
        override fun hear(hit: ImageHitUi) { done += "hear ${hit.key}" }
        override fun openPlaylists(key: String?) { done += "playlists" }
        override fun addToPlaylist(key: String) { done += "into $key" }
        override fun newPlaylist(name: String) { done += "new $name" }
        override fun showSongs() { done += "songs" }
        override fun lookAgain() { done += "again" }
        override fun archive() { done += "archive" }
    }

    private var shown: InboxImageActions = actions

    private val lines = listOf(
        OcrLine("Citron", 100, 100, 400, 160),
        OcrLine("Dawn", 100, 300, 300, 360),
        OcrLine("Blue Rev", 100, 500, 500, 560),
    )

    private fun song(key: String, title: String, state: ImageSongState, line: Int) =
        ImageSongUi(key, state, title, null, title, "someone", null, false).on(listOf(line))

    private fun account(id: String, name: String, songs: Int) =
        ImageSourceUi(InboxPlaylistAccountTab(id, name, "spotify", isActive = id == "one", canSavePlaylist = true), songs)

    /** A picture taller than it is wide, a song on it for sure, one to check and a name nothing was found for. */
    private var state by mutableStateOf(
        InboxImageScreenState(
            loaded = true,
            pictures = listOf(ImagePictureUi(OnePicture, "/nowhere.png", 1000, 1600, screenshot = true, text = OcrText(lines).text, lines = lines)),
            reading = InboxImageReading.Done,
            songs = listOf(
                song("lemon", "Citron", ImageSongState.Found, 0),
                song("idol", "Dawn", ImageSongState.Review, 1),
                song("blue", "Blue Rev", ImageSongState.NotFound, 2),
            ),
            sources = listOf(account("one", "First", 1), account("two", "Second", 3)),
            source = "one",
        ),
    )

    private fun show() {
        rule.setContent {
            back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            YoinTheme {
                InboxImageScreen(
                    state = state,
                    actions = shown,
                    onBack = { done += "back" },
                    onLens = { done += "lens" },
                    does = ImageMenuDoes({ done += "copy $it" }, { done += "google $it" }, { done += "save picture" }, { done += "share picture" }, { done += "add pictures" }),
                    onSongMenu = { done += "menu $it" },
                    onLink = { done += "link $it" },
                    onLinkMenu = { done += "link menu $it" },
                )
            }
        }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
    }

    private fun later(ms: Long = 3_000) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun choosing(vararg picked: Int, target: String? = null, hits: List<ImageHitUi> = emptyList()) {
        val text = OcrText(lines).text
        val tiles = WordTiles.words(text)
        state = state.copy(words = ImageWordsUi(target = target, tiles = tiles, picked = picked.toSet(), query = WordTiles.join(text, tiles, picked.toSet()), hits = hits))
        later()
    }

    private fun press(label: Int, of: String = "") = rule.onNodeWithContentDescription(words(label) + of).performClick()

    private fun actionsOf(title: String) =
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions).and(hasText(title)))
            .fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()

    /** ([x], [y]) of the picture's own px, on the screen (412dp wide, mdpi: the picture 380 wide from 16, 64 down). */
    private fun onPicture(x: Int, y: Int) = Offset(16 + x * .38f, 64 + y * .38f)

    @Test
    fun should_openTheTextOrTheLink_when_itsSignIsTapped() {
        show()
        state = state.copy(
            songs = listOf(song("a", "Slow Ferry", ImageSongState.Looking, 1)) + state.songs,
            dropped = ImageBeat("a", 1, "Slow Ferry", listOf("a", "gone")),
            copied = listOf(ImageCopiedUi("t", ImageCopiedKind.Text, songs = 1), ImageCopiedUi("b", ImageCopiedKind.Album, "Paper Harbour")),
        )
        later()
        rule.onNodeWithText("Slow Ferry").assertIsDisplayed()
        rule.onNodeWithText(words(R.string.inbox_image_text)).performClick()
        rule.onNodeWithText("Paper Harbour").performClick()
        rule.onNodeWithText("Paper Harbour").performTouchInput { longClick() }
        assertEquals(listOf("text t", "link b", "link menu b"), done)
        state = state.copy(copied = emptyList())
        later()
        rule.onNodeWithText("Paper Harbour").assertDoesNotExist()
    }

    @Test
    fun should_hangTheNewestInSight_asSoonAsItIsNotFound() {
        val hanging = (1..6).map { song("p$it", "Print $it", ImageSongState.NotFound, 2) }
        state = state.copy(songs = hanging)
        show()
        rule.onNodeWithText("Print 1").assertIsDisplayed()

        val fresh = song("new", "Night Ferry", ImageSongState.Looking, 0)
        state = state.copy(songs = listOf(fresh) + hanging)
        rule.waitForIdle()
        state = state.copy(songs = listOf(fresh.copy(state = ImageSongState.NotFound)) + hanging)
        rule.waitForIdle()

        rule.onNodeWithText("Night Ferry").assertIsDisplayed()
    }

    @Test
    fun should_takeThePrintDown_onceItsSongIsPutRight() {
        show()
        val not = words(R.string.inbox_image_not_found)
        rule.onAllNodesWithText(not, useUnmergedTree = true).assertCountEquals(1)

        state = state.copy(songs = state.songs.map { if (it.key == "blue") it.copy(state = ImageSongState.Found) else it })
        rule.waitForIdle()

        rule.onAllNodesWithText(not, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun should_playAFoundSong_andPutRightOneThatHangsUnderTheList() {
        show()
        rule.onNodeWithText("Citron").performClick()
        press(R.string.inbox_image_save, " Citron")
        rule.onNodeWithText("Blue Rev").performScrollTo().performClick()
        assertEquals(listOf("play lemon", "save lemon", "words blue"), done)
    }

    @Test
    fun should_openTheSongsMenu_when_itIsHeld() {
        show()
        rule.onNodeWithText("Citron").performTouchInput { longClick() }
        assertEquals(listOf("menu lemon"), done)
    }

    @Test
    fun should_keepPulledOneWay_andSwapPulledTheOther() {
        show()
        rule.onNodeWithText("Citron").performTouchInput { swipe(Offset(300f, 20f), Offset(20f, 20f), 300) }
        later()
        assertEquals(listOf("save lemon"), done)
        rule.onNodeWithText("Citron").performTouchInput { swipe(Offset(0f, 20f), Offset(280f, 20f), 300) }
        later()
        assertEquals("words lemon", done.last())
    }

    @Test
    fun should_offerAnotherSong_onTheRowThatPlays_andOnNoOther() {
        state = state.copy(songs = state.songs + song("moon", "Moonrise", ImageSongState.Found, 0))
        show()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_swap) + " Citron").assertDoesNotExist()
        state = state.copy(nowKey = "lemon", playing = true)
        later()
        press(R.string.inbox_image_swap, " Citron")
        assertEquals(listOf("words lemon"), done)
        rule.onNodeWithContentDescription(words(R.string.inbox_image_swap) + " Moonrise").assertDoesNotExist()
    }

    @Test
    fun should_offerThePullsAndTheWayOut_asActions() {
        show()
        val offered = actionsOf("Citron")
        assertEquals(listOf(R.string.inbox_image_save, R.string.inbox_image_swap, R.string.inbox_image_remove).map(::words).sorted(), offered.map { it.label }.sorted())
        rule.runOnUiThread { offered.first { it.label == words(R.string.inbox_image_swap) }.action() }
        rule.runOnUiThread { offered.first { it.label == words(R.string.inbox_image_remove) }.action() }
        assertEquals(listOf("words lemon", "remove lemon"), done)
    }

    @Test
    fun should_doTheMostWantedThings_fromTheBar_andArchiveFromTheTop() {
        show()
        press(R.string.inbox_image_play_all)
        press(R.string.inbox_image_save_all)
        press(R.string.inbox_image_add_all)
        press(R.string.inbox_archive)
        assertEquals(listOf("play all", "save all", "playlists", "archive"), done)
    }

    @Test
    fun should_chooseTheAccount_withHowManySongsEachHas() {
        show()
        press(R.string.inbox_image_source)
        later()
        rule.onNodeWithText("First").assertIsSelected()
        rule.onNodeWithText("3 songs").assertIsDisplayed()
        rule.onNodeWithText("Second").performClick()
        later()
        assertEquals(listOf("sources", "source two"), done)
        rule.onNodeWithText("Second").assertDoesNotExist()
    }

    @Test
    fun should_haveNothingLeftToKeep_when_allAreInTheLibrary() {
        state = state.copy(songs = state.songs.map { it.copy(saved = true) })
        show()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_save_all)).assertIsNotEnabled()
    }

    // ---- Under the picture ----

    @Test
    fun should_haveWordsLensAndMore_rightUnderThePicture_andNoOtherMenu() {
        show()
        press(R.string.inbox_image_tools_words)
        press(R.string.inbox_image_tools_lens)
        assertEquals(listOf("words null", "lens"), done)
        rule.onAllNodesWithContentDescription(words(R.string.inbox_image_more)).assertCountEquals(1)
        press(R.string.inbox_image_more)
        later()
        listOf(R.string.inbox_image_save_picture, R.string.inbox_image_share_picture, R.string.inbox_image_copy_text, R.string.inbox_image_reread, R.string.inbox_image_clear)
            .forEach { rule.onNodeWithText(words(it)).assertIsDisplayed() }
        rule.onNodeWithText(words(R.string.inbox_image_save_picture)).performClick()
        later()
        press(R.string.inbox_image_more)
        later()
        rule.onNodeWithText(words(R.string.inbox_image_share_picture)).performClick()
        assertEquals(listOf("save picture", "share picture"), done.takeLast(2))
    }

    @Test
    fun should_keepWhatWasTyped_when_anEarlierLetterComesBackLate() {
        fun said(query: String) {
            state = state.copy(words = (state.words ?: ImageWordsUi(tiles = WordTiles.words(OcrText(lines).text))).copy(query = query))
            rule.waitForIdle()
        }
        said("")
        show()
        val field = rule.onNode(hasSetTextAction())
        field.performTextInput("Z")
        field.performTextInput("e")
        field.performTextInput("b")
        said("Z")
        said("Ze")
        rule.onNode(hasSetTextAction() and hasText("Zeb")).assertExists()
        said("Zeb")
        said("Citron")
        rule.onNode(hasSetTextAction() and hasText("Citron")).assertExists()
        said("")
        rule.onNode(hasSetTextAction() and hasText("Citron")).assertDoesNotExist()
    }

    @Test
    fun should_leaveTheKeyboardAway_when_aSongIsPutRight_afterTyping() {
        show()
        choosing()
        val field = hasSetTextAction()
        rule.onNode(field).performClick().assertIsFocused()
        choosing(0, target = "lemon")
        rule.onNode(field).assertIsNotFocused()
    }

    @Test
    fun should_dropTheWords_goOn_andBeDone() {
        show()
        choosing(1)
        press(R.string.inbox_image_add_to_list)
        press(R.string.inbox_image_done)
        assertEquals(listOf("drop", "done"), done)
        rule.onNodeWithContentDescription(words(R.string.inbox_image_play_all)).assertDoesNotExist()
        choosing()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_add_to_list)).assertIsNotEnabled()
    }

    @Test
    fun should_haveItsOwnMenu_while_wordsAreChosen() {
        show()
        choosing(1)
        press(R.string.inbox_image_more)
        later()
        rule.onNodeWithText(words(R.string.inbox_image_reread)).assertDoesNotExist()
        rule.onNodeWithText(words(R.string.inbox_image_google_search)).performClick()
        later()
        press(R.string.inbox_image_more)
        later()
        rule.onNodeWithText(words(R.string.inbox_image_by_letter)).performClick()
        assertEquals(listOf("google Dawn", "letters true"), done)
    }

    @Config(qualifiers = "en-w1280dp-h800dp-mdpi")
    @Test
    fun should_letTheSongFall_andBeTheRowItself_when_itIsDropped() {
        show()
        choosing()
        val new = song("moon", "Moonrise", ImageSongState.Looking, 1)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { state = state.copy(songs = listOf(new) + state.songs, dropped = ImageBeat("moon", 1)) }
        repeat(6) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        // In the air it is a drawing: TalkBack has the row, once.
        rule.onAllNodesWithText("Moonrise").assertCountEquals(1)
        rule.mainClock.autoAdvance = true
        later()
        rule.onNodeWithText("Moonrise").assertIsDisplayed()
        val first = rule.onNodeWithText("Moonrise").fetchSemanticsNode().boundsInRoot.top
        val second = rule.onNodeWithText("Citron").fetchSemanticsNode().boundsInRoot.top
        assertTrue("on top of the list", first < second)
    }

    /** A quick server answers before the song has landed: it goes to the prints, and leaves no row behind, whichever frame it is. */
    @Config(qualifiers = "en-w1280dp-h800dp-mdpi")
    @Test
    fun should_leaveTheList_when_itIsAnsweredOnItsWayIn() {
        show()
        choosing()
        rule.mainClock.autoAdvance = false
        (1..30).forEachIndexed { n, frames ->
            listOf(true, false).forEach { falls ->
                val new = song("moon$n$falls", "Moonrise", ImageSongState.Looking, 1)
                val before = state
                rule.runOnUiThread {
                    state = state.copy(songs = listOf(new) + state.songs, dropped = if (falls) ImageBeat(new.key, n + 1) else state.dropped)
                }
                repeat(frames) {
                    rule.mainClock.advanceTimeByFrame()
                    rule.waitForIdle()
                }
                rule.runOnUiThread { state = state.copy(songs = listOf(new.copy(state = ImageSongState.Review)) + before.songs) }
                later()
                val row = rule.onNodeWithText("Citron").fetchSemanticsNode().boundsInRoot
                val over = rule.onAllNodesWithText("Moonrise").fetchSemanticsNodes().filter { it.boundsInRoot.overlaps(row) }
                assertTrue("still over the first row, answered after $frames frames, falling: $falls", over.isEmpty())
                rule.runOnUiThread { state = state.copy(songs = before.songs) }
                later()
            }
        }
    }

    @Test
    fun should_sayWhatWasFound_onceItIs() {
        state = state.copy(songs = listOf(song("moon", "Moonrise", ImageSongState.Looking, 1)))
        show()
        state = state.copy(songs = listOf(song("moon", "Moonrise", ImageSongState.Found, 1)))
        later()
        rule.onNode(hasContentDescription("Moonrise, someone").and(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))).assertExists()
    }

    @Test
    fun should_offerTheWayOn_when_songsCouldNotBeLookedFor() {
        state = state.copy(songs = listOf(song("moon", "Moonrise", ImageSongState.Unlooked, 1)), lookupTrouble = ImageLookupTrouble.Offline)
        show()
        rule.onNodeWithText(words(R.string.inbox_image_offline)).assertIsDisplayed()
        rule.onNodeWithText(words(R.string.inbox_image_look_again)).performClick()
        assertEquals(listOf("again"), done)
    }

    // ---- On the picture ----

    @Test
    fun should_swap_when_theNameOnThePictureIsTapped_andEnlargeAnywhereElse() {
        show()
        rule.onRoot().performTouchInput { click(onPicture(200, 130)) }
        rule.waitForIdle()
        assertEquals(listOf("words lemon"), done)
        rule.onNodeWithText("Citron").assertIsDisplayed()
        // Off every name: the picture has all the room, the rows have none.
        rule.onRoot().performTouchInput { click(onPicture(800, 700)) }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        rule.onNodeWithText("Citron").assertDoesNotExistOrIsHidden()
        assertEquals(listOf("words lemon"), done)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistOrIsHidden() {
        val shown = runCatching { assertIsDisplayed() }.isSuccess
        assertTrue("still shown", !shown)
    }

    @Test
    fun should_pickWords_byFinger_andByTheirNames() {
        show()
        choosing()
        rule.onRoot().performTouchInput { click(rule.onNode(isWord("Citron")).fetchSemanticsNode().boundsInRoot.center) }
        rule.waitForIdle()
        val lemon = state.words!!.tiles.first { it.text == "Citron" }.index
        assertEquals("pick [$lemon] true", done.last())
        val rev = state.words!!.tiles.first { it.text == "Rev" }.index
        rule.onNode(isWord("Rev")).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("pick [$rev] true", done.last())
        choosing(rev)
        rule.onNode(isWord("Rev")).assertIsOn().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("pick [$rev] false", done.last())
    }

    private fun isWord(word: String) = SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState).and(hasContentDescription(word))

    @Test
    fun should_makeThePictureLarger_withTwoFingers_whileWordsAreChosen() {
        show()
        choosing()
        val word = { rule.onNode(isWord("Citron")).fetchSemanticsNode().boundsInRoot }
        val before = word()
        rule.onRoot().performTouchInput {
            val at = onPicture(250, 130)
            down(0, at - Offset(20f, 0f))
            down(1, at + Offset(20f, 0f))
            repeat(10) { i ->
                updatePointerTo(0, at - Offset(20f + i * 6f, 0f))
                updatePointerTo(1, at + Offset(20f + i * 6f, 0f))
                move()
            }
            up(0)
            up(1)
        }
        later()
        assertTrue("larger: ${before.width} to ${word().width}", word().width > before.width * 1.5f)
        assertTrue("two fingers choose nothing: $done", done.none { it.startsWith("pick") })
        // The word is tapped where it is seen now.
        val now = word()
        rule.onRoot().performTouchInput { click(now.center) }
        assertEquals("pick [0] true", done.last())
    }

    @Test
    fun should_takeTheSongTapped_letItBeHeardFirst_andLookForWhatIsTyped() {
        show()
        choosing(0, target = "lemon", hits = listOf(ImageHitUi("h1", "Citron (Live)", "someone", null)))
        press(R.string.inbox_play, " Citron (Live)")
        rule.onNodeWithText("Citron (Live)").performClick()
        assertEquals(listOf("hear h1", "hit h1"), done)
        rule.onNode(hasSetTextAction()).performTextInput(" live")
        assertEquals("say Citron live", done.last())
        rule.onNodeWithContentDescription(words(R.string.inbox_image_done)).assertDoesNotExist()
        press(R.string.inbox_rename_cancel)
        assertEquals("songs", done.last())
    }

    @Test
    fun should_putThemIntoAPlaylist_orANewOne_inPlace() {
        show()
        state = state.copy(playlists = ImageListsUi(loading = false, lists = listOf(ImageListUi("p1", "Night Drive", null))))
        rule.mainClock.advanceTimeBy(3_000)
        rule.onNodeWithText("Night Drive").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("Winter")
        rule.onNode(hasSetTextAction()).performImeAction()
        assertEquals(listOf("into p1", "new Winter"), done)
    }

    @Test
    fun should_comeBackToTheSongsFirst_when_goingBack() {
        show()
        choosing()
        rule.runOnUiThread { back!!.onBackPressed() }
        press(R.string.inbox_full_back)
        assertEquals(listOf("songs", "songs"), done)
        state = state.copy(words = null)
        rule.waitForIdle()
        rule.onNodeWithContentDescription(words(R.string.inbox_full_back)).performClick()
        assertEquals("back", done.last())
    }

    @Test
    fun should_closeTheMenuFirst_when_goingBack() {
        show()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_more)).performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText(words(R.string.inbox_image_reread)).assertIsDisplayed()
        rule.runOnUiThread { back!!.onBackPressed() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNodeWithText(words(R.string.inbox_image_reread)).assertDoesNotExist()
        assertTrue(done.isEmpty())
    }

    // ---- Several pictures, and what is put on the list (YOI-226) ----

    /** [n] pictures, all alike, the first one's songs on it. */
    private fun several(n: Int) {
        state = state.copy(pictures = List(n) { i -> state.pictures.first().copy(id = if (i == 0) OnePicture else "p$i") })
    }

    /** As the page's owner does: the picture turned to is the one in view. */
    private val turning = object : InboxImageActions by actions {
        override fun turnTo(index: Int) {
            done += "turn $index"
            state = state.copy(at = index)
        }

        override fun takeOut() { done += "out" }
    }

    private fun showTurning() {
        shown = turning
        show()
    }

    private fun inPlace(said: String) = SemanticsMatcher(said) {
        it.config.getOrNull(SemanticsProperties.StateDescription)?.startsWith(said) == true
    }

    private fun place(at: Int, of: Int) = context.getString(R.string.inbox_image_place, at, of)

    private fun swipe(from: Offset, to: Offset, ms: Long = 200) {
        rule.onRoot().performTouchInput { swipe(from, to, ms) }
        later()
    }

    @Test
    fun should_goToTheNextPicture_andStopAtTheLast_when_swiped() {
        several(3)
        showTurning()
        rule.onNode(inPlace(place(1, 3))).assertExists()
        repeat(3) { swipe(onPicture(900, 700), onPicture(200, 700)) }
        assertEquals(listOf("turn 1", "turn 2"), done.filter { it.startsWith("turn") })
        swipe(onPicture(200, 700), onPicture(900, 700))
        assertEquals("turn 1", done.last())
        // A short pull lets go of nothing.
        swipe(onPicture(500, 700), onPicture(430, 700), ms = 900)
        assertEquals("turn 1", done.last())
    }

    @Test
    fun should_sayNothingOfPlaces_when_thereIsOnlyOne() {
        showTurning()
        rule.onNode(inPlace(place(1, 1))).assertDoesNotExist()
        swipe(onPicture(900, 700), onPicture(200, 700))
        assertTrue(done.none { it.startsWith("turn") })
    }

    @Test
    fun should_pickWords_whenTheStrokeBeginsOnOne_andTurn_whenItBeginsElsewhere() {
        several(2)
        showTurning()
        choosing()
        val word = rule.onNode(isWord("Citron")).fetchSemanticsNode().boundsInRoot
        rule.onRoot().performTouchInput { swipe(word.center, word.center - Offset(200f, 0f), 200) }
        later()
        assertTrue("$done", done.any { it.startsWith("pick") } && done.none { it.startsWith("turn") })
        done.clear()
        rule.onRoot().performTouchInput { swipe(Offset(word.center.x + 150f, word.bottom + 200f), Offset(word.center.x - 100f, word.bottom + 200f), 200) }
        later()
        assertEquals(listOf("turn 1"), done)
        assertEquals("the words stay chosen from", ImageMode.Words, state.mode)
    }

    @Test
    fun should_leaveTheRowsPullAlone() {
        several(2)
        showTurning()
        rule.onNodeWithText("Citron").performTouchInput { swipe(Offset(300f, 20f), Offset(20f, 20f), 300) }
        later()
        assertEquals(listOf("save lemon"), done)
    }

    @Test
    fun should_goOnToTheNext_byTalkBacksActions_andByTheArrowKeys() {
        several(3)
        showTurning()
        val next = words(R.string.inbox_image_next)
        val previous = words(R.string.inbox_image_previous)
        fun picture() = rule.onNode(inPlace(place(state.at + 1, 3)))
        fun offered() = picture().fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf(next), offered().map { it.label })
        rule.runOnUiThread { offered().single().action() }
        later()
        assertEquals("turn 1", done.last())
        assertEquals(setOf(next, previous), offered().map { it.label }.toSet())

        val stage = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.RequestFocus) and hasAnyChild(inPlace(place(2, 3))))
        val key = SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused) and hasAnyChild(inPlace(""))
        stage.performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onNode(key).performKeyInput { pressKey(Key.DirectionRight) }
        later()
        assertEquals("turn 2", done.last())
        rule.onNode(key).performKeyInput { pressKey(Key.DirectionLeft) }
        later()
        assertEquals("turn 1", done.last())
    }

    @Test
    fun should_showNoListButANumber_when_songsArePutOnIt() {
        show()
        choosing()
        rule.onNodeWithText("Citron").assertDoesNotExistOrIsHidden()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_done)).assertIsDisplayed()
        listOf("moon", "tide").forEachIndexed { i, key ->
            val new = song(key, key, ImageSongState.Looking, 1)
            state = state.copy(songs = listOf(new) + state.songs, added = state.added + key, dropped = ImageBeat(key, i + 1, key))
            later()
            val said = context.resources.getQuantityString(R.plurals.inbox_image_done_with, i + 1, i + 1)
            rule.onNode(hasContentDescription(said) and SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).assertIsDisplayed()
            rule.onNodeWithText(key).assertDoesNotExistOrIsHidden()
        }
        state = state.copy(words = null)
        later()
        rule.onNodeWithText("moon").assertIsDisplayed()
        rule.onNodeWithText("tide").assertIsDisplayed()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_play_all)).assertIsDisplayed()
    }

    @Test
    fun should_haveTheNewSongsInSight_when_theListComesBack() {
        state = state.copy(songs = (1..20).map { song("s$it", "Song $it", ImageSongState.Found, 0) })
        show()
        rule.onNodeWithText("Song 4").performTouchInput { swipe(center, center - Offset(0f, 250f), 200) }
        later()
        rule.onNodeWithText("Song 1").assertDoesNotExistOrIsHidden()
        choosing()
        state = state.copy(songs = listOf(song("moon", "Moonrise", ImageSongState.Found, 1)) + state.songs, added = setOf("moon"), dropped = ImageBeat("moon", 1, "Moonrise"))
        later()
        state = state.copy(words = null)
        later()
        rule.onNodeWithText("Moonrise").assertIsDisplayed()
    }

    @Test
    fun should_offerMorePictures_andToTakeThisOneOut_inTheMenu() {
        several(2)
        showTurning()
        press(R.string.inbox_image_more)
        later()
        rule.onNodeWithText(words(R.string.inbox_image_add_pictures)).performScrollTo().performClick()
        later()
        press(R.string.inbox_image_more)
        later()
        rule.onNodeWithText(words(R.string.inbox_image_take_out)).performScrollTo().performClick()
        assertEquals(listOf("add pictures", "out"), done)
    }
}
