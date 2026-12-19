package com.gpo.yoin.ui.notes.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.settings.ProfileCard
import com.gpo.yoin.ui.library.LibrarySearchPickerAccountTag
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the @ picker (YOI-94; not a check: skipped unless YOIN_RENDER_OUT names a folder): the Library
 * search as a picker with the account row, a blank query (played lately), a search, and another account chosen, on
 * a phone and a tablet, into `<YOIN_RENDER_OUT>/mention-picker-<scene>-<theme>-<lang>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MentionPickerRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MentionPickerRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MentionPicker")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun recentLightZh() = render("recent", "light", "zh", query = "")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun searchLightZh() = render("search", "light", "zh", query = "And")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night")
    @Test fun searchDarkZh() = render("search", "dark", "zh", query = "And")

    @Config(qualifiers = "w393dp-h852dp-notnight")
    @Test fun searchLightEn() = render("search", "light", "en", query = "And")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun otherAccountLightZh() = render("other-account", "light", "zh", query = "And", account = "studio")

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight")
    @Test fun searchTabletLightZh() = render("search-tablet", "light", "zh", query = "And", widthDp = 800, heightDp = 1280)

    private val home = ProfileCard(
        id = "home",
        displayName = "gpo",
        subtitle = "music.home.lan",
        provider = ProviderKind.SUBSONIC,
        isActive = true,
        avatarShape = 0,
    )
    private val studio = ProfileCard(
        id = "studio",
        displayName = "studio",
        subtitle = "studio.example",
        provider = ProviderKind.SUBSONIC,
        isActive = false,
        avatarShape = 1,
    )
    private val spotify = ProfileCard(
        id = "spotify",
        displayName = "51",
        subtitle = null,
        provider = ProviderKind.SPOTIFY,
        isActive = false,
        avatarShape = 2,
    )

    private fun track(id: String, title: String, artist: String, album: String) = Track(
        id = MediaId.subsonic(id),
        title = title,
        artist = artist,
        artistId = null,
        album = album,
        albumId = MediaId.subsonic("al-$id"),
        coverArt = null,
        durationSec = 241,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )

    private fun album(id: String, name: String, artist: String) =
        Album(MediaId.subsonic(id), name, artist, null, null, null, null, null, null)

    private val source = object : MentionPickerSource {
        override val accounts: Flow<List<ProfileCard>> = flowOf(listOf(home, studio, spotify))

        override suspend fun search(profileId: String, query: String): SearchResults = when {
            query.isEmpty() -> SearchResults(
                tracks = listOf(
                    track("t1", "Andromeda", "Weyes Blood", "Titanic Rising"),
                    track("t2", "晴天", "周杰伦", "叶惠美"),
                    track("t3", "Ponyboy", "SOPHIE", "Oil of Every Pearl's Un-Insides"),
                    track("t4", "灯塔", "陈绮贞", "太阳"),
                ),
            )
            profileId == "studio" -> SearchResults(
                tracks = listOf(
                    track("s1", "Andante (Studio Take)", "Studio Band", "Sessions 2026"),
                    track("s2", "And So It Goes", "Studio Band", "Sessions 2026"),
                ),
                albums = listOf(album("sa1", "Andante Sessions", "Studio Band")),
            )
            else -> SearchResults(
                tracks = listOf(
                    track("t1", "Andromeda", "Weyes Blood", "Titanic Rising"),
                    track("t5", "Andy", "The Sundays", "Static & Silence"),
                    track("t6", "Anderson", "Clairo", "Charm"),
                ),
                albums = listOf(album("a1", "Andromeda (Live)", "Weyes Blood")),
                artists = listOf(Artist(MediaId.subsonic("ar1"), "Andrew Bird", null, null)),
            )
        }

        override suspend fun accountKey(profileId: String) = "s-$profileId"
    }

    @OptIn(ExperimentalMaterial3Api::class)
    private fun render(
        scene: String,
        theme: String,
        lang: String,
        query: String,
        account: String? = null,
        widthDp: Int = 393,
        heightDp: Int = 852,
    ) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", dir != null)
        dir!!.mkdirs()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                    // The sheet as it sits over the note: the page dimmed behind, the sheet's own surface.
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Surface(
                            modifier = Modifier.widthIn(max = BottomSheetDefaults.SheetMaxWidth).fillMaxSize().padding(top = 48.dp),
                            shape = BottomSheetDefaults.ExpandedShape,
                            color = BottomSheetDefaults.ContainerColor,
                        ) {
                            Box(Modifier.padding(top = 28.dp)) {
                                MentionPicker(initialQuery = query, source = source, onPick = {}, focusOnOpen = false)
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        if (account != null) {
            rule.onNodeWithTag(LibrarySearchPickerAccountTag).performClick()
            rule.mainClock.advanceTimeBy(2_000)
            rule.waitForIdle()
            rule.onNodeWithText(account).performClick()
            rule.mainClock.advanceTimeBy(2_000)
            rule.waitForIdle()
        }
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        Goldens.saveRender(bitmap, File(dir, "mention-picker-$scene-$theme-$lang.png"), null)
    }
}
