package com.gpo.yoin.ui.inbox.image

import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.ui.inbox.InboxImageReading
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
        override fun save(key: String) { done += "save $key" }
        override fun saveAll() { done += "save all" }
        override fun confirm(key: String) { done += "confirm $key" }
        override fun openWords(target: String?) { done += "words $target" }
        override fun pickWords(indices: Set<Int>, on: Boolean) { done += "pick $indices $on" }
        override fun setQuery(query: String) { done += "look $query" }
        override fun pickHit(hit: ImageHitUi) { done += "hit ${hit.key}" }
        override fun openPlaylists() { done += "playlists" }
        override fun addToPlaylist(key: String) { done += "into $key" }
        override fun newPlaylist(name: String) { done += "new $name" }
        override fun showSongs() { done += "songs" }
        override fun archive() { done += "archive" }
    }

    private val lines = listOf(
        OcrLine("Lemon", 100, 100, 400, 160),
        OcrLine("Idol", 100, 300, 300, 360),
        OcrLine("Blue Rev", 100, 500, 500, 560),
    )

    private fun song(key: String, title: String, state: ImageSongState, line: Int) =
        ImageSongUi(key, state, title, null, title, "someone", null, null, false, listOf(line))

    /** A picture as tall as it is wide, a song on it for sure, one to check and a name nothing was found for. */
    private var state by mutableStateOf(
        InboxImageScreenState(
            loaded = true,
            filePath = "/nowhere.png",
            width = 1000,
            height = 1600,
            screenshot = true,
            reading = InboxImageReading.Done,
            text = OcrText(lines).text,
            lines = lines,
            songs = listOf(
                song("lemon", "Lemon", ImageSongState.Found, 0),
                song("idol", "Idol", ImageSongState.Review, 1),
                song("blue", "Blue Rev", ImageSongState.NotFound, 2),
            ),
        ),
    )

    private fun show() {
        rule.setContent {
            back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            YoinTheme { InboxImageScreen(state, actions, onBack = { done += "back" }, onLens = { done += "lens" }, onCopy = { done += "copy" }) }
        }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
    }

    private fun choosing(vararg picked: Int, hits: List<ImageHitUi> = emptyList()) {
        val text = OcrText(lines).text
        val tiles = WordTiles.words(text)
        state = state.copy(words = ImageWordsUi(tiles = tiles, picked = picked.toSet(), query = WordTiles.join(text, tiles, picked.toSet()), hits = hits))
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
    }

    /** ([x], [y]) of the picture's own px, on the screen (412dp wide, mdpi: the picture 380 wide from 16, 64 down). */
    private fun onPicture(x: Int, y: Int) = Offset(16 + x * .38f, 64 + y * .38f)

    @Test
    fun should_playTheSong_when_itsRowIsTapped_andPickItsWordsWhenThereIsNone() {
        show()
        rule.onNodeWithText("Lemon").performClick()
        rule.onNodeWithText("Blue Rev").performClick()
        assertEquals(listOf("play lemon", "words blue"), done)
    }

    @Test
    fun should_keepOrConfirm_with_theRowsOneKey() {
        show()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_save) + " Lemon").performClick()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_confirm) + " Idol").performClick()
        assertEquals(listOf("save lemon", "confirm idol"), done)
    }

    @Test
    fun should_keepPulledOneWay_andSwapPulledTheOther() {
        show()
        rule.onNodeWithText("Lemon").performTouchInput { swipe(Offset(300f, 20f), Offset(20f, 20f), 300) }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        assertEquals(listOf("save lemon"), done)
        rule.onNodeWithText("Idol?").performTouchInput { swipe(Offset(0f, 20f), Offset(280f, 20f), 300) }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        assertEquals("words idol", done.last())
    }

    @Test
    fun should_offerBothPullsAsActions() {
        show()
        val row = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions).and(hasText("Lemon")))
        val offered = row.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf(words(R.string.inbox_image_save), words(R.string.inbox_image_swap)).sorted(), offered.map { it.label }.sorted())
        rule.runOnUiThread { offered.first { it.label == words(R.string.inbox_image_swap) }.action() }
        assertEquals(listOf("words lemon"), done)
    }

    @Test
    fun should_doTheMostWantedThings_fromTheBar() {
        show()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_play_all)).performClick()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_save_all)).performClick()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_add_all)).performClick()
        rule.onNodeWithContentDescription(words(R.string.inbox_archive)).performClick()
        assertEquals(listOf("play all", "save all", "playlists", "archive"), done)
    }

    @Test
    fun should_haveNothingLeftToKeep_when_allAreInTheLibrary() {
        state = state.copy(songs = state.songs.map { it.copy(saved = true) })
        show()
        rule.onNodeWithContentDescription(words(R.string.inbox_image_save_all)).assertIsNotEnabled()
    }

    @Test
    fun should_swap_when_theNameOnThePictureIsTapped_andEnlargeAnywhereElse() {
        show()
        rule.onRoot().performTouchInput { click(onPicture(200, 130)) }
        rule.waitForIdle()
        assertEquals(listOf("words lemon"), done)
        rule.onNodeWithText("Lemon").assertIsDisplayed()
        // Off every name: the picture has all the room, the rows have none.
        rule.onRoot().performTouchInput { click(onPicture(800, 700)) }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        rule.onNodeWithText("Lemon").assertDoesNotExistOrIsHidden()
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
        rule.onRoot().performTouchInput { click(onPicture(200, 130)) }
        rule.waitForIdle()
        val lemon = state.words!!.tiles.first { it.text == "Lemon" }.index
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
    fun should_takeTheSongTapped_andLookForWhatIsTyped() {
        show()
        choosing(0, hits = listOf(ImageHitUi("h1", "Lemon (Live)", "someone", null, null)))
        rule.onNodeWithText("Lemon (Live)").performClick()
        assertEquals("hit h1", done.last())
        rule.onNode(hasSetTextAction()).performTextInput(" live")
        assertEquals("look Lemon live", done.last())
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
        rule.onNodeWithContentDescription(words(R.string.inbox_full_back)).performClick()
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
}
