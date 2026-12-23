package com.gpo.yoin.ui.notes.editor

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.ui.settings.ProfileCard
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The @ picker's list belongs to the account searched, also while that account hasn't answered yet. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h900dp")
class MentionPickerAccountTest {

    @get:Rule
    val rule = createComposeRule()

    private val studioAnswer = CompletableDeferred<SearchResults>()
    private val accounts = MutableStateFlow(accountsWith(active = "home"))

    private val source = object : MentionPickerSource {
        override val accounts = this@MentionPickerAccountTest.accounts
        override suspend fun search(profileId: String, query: String): SearchResults =
            if (profileId == "home") SearchResults(tracks = listOf(track("h", "Song at home"))) else studioAnswer.await()
        override suspend fun accountKey(profileId: String): String? = null
    }

    @Test
    fun should_dropThePreviousAccountsSongs_when_accountChanges() = switchAccount(query = "")

    @Test
    fun should_dropThePreviousAccountsMatches_when_accountChangesDuringASearch() = switchAccount(query = "song")

    private fun switchAccount(query: String) {
        rule.setContent {
            YoinTheme { MentionPicker(initialQuery = query, source = source, onPick = {}, focusOnOpen = false) }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onAllNodesWithText("Song at home").onFirst().assertIsDisplayed()

        accounts.value = accountsWith(active = "studio")
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(1_000)
        rule.onAllNodesWithText("Song at home").assertCountEquals(0)

        studioAnswer.complete(SearchResults(tracks = listOf(track("s", "Song in the studio"))))
        rule.mainClock.advanceTimeBy(1_000)
        rule.onAllNodesWithText("Song in the studio").onFirst().assertIsDisplayed()
    }

    private fun accountsWith(active: String) = listOf("home", "studio").map { id ->
        ProfileCard(
            id = id,
            displayName = id,
            subtitle = null,
            provider = ProviderKind.SUBSONIC,
            isActive = id == active,
            avatarShape = 0,
        )
    }

    private fun track(id: String, title: String) = Track(
        id = MediaId.subsonic(id),
        title = title,
        artist = "Artist",
        artistId = null,
        album = "Album",
        albumId = MediaId.subsonic("al-$id"),
        coverArt = null,
        durationSec = 241,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )
}
