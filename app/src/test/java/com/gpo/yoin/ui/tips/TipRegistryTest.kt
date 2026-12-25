package com.gpo.yoin.ui.tips

import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.ui.home.HomeBubbleTip
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Every tip says something in English and Chinese, and the 2026-11-23 notes and sync tips show on every Android. */
@RunWith(RobolectricTestRunner::class)
class TipRegistryTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun resourcesFor(locale: Locale) =
        context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(locale) })
            .resources

    @Test
    fun should_haveATitleAndALine_when_readInEnglishOrChinese() {
        listOf(Locale.ENGLISH, Locale.SIMPLIFIED_CHINESE).forEach { locale ->
            val res = resourcesFor(locale)
            HomeBubbleTip.entries.forEach { tip ->
                assertFalse("$tip title ($locale)", res.getString(tip.title).isBlank())
                assertFalse("$tip line ($locale)", res.getString(tip.text).isBlank())
            }
        }
    }

    @Test
    fun should_neverShareCopy_when_twoTipsSayDifferentThings() {
        val titles = HomeBubbleTip.entries.map { it.title }
        val lines = HomeBubbleTip.entries.map { it.text }
        assertEquals(titles.size, titles.toSet().size)
        assertEquals(lines.size, lines.toSet().size)
    }

    @Test
    fun should_comeUpOnEveryAndroid_when_theTipIsAboutAlbumNotesOrCloudSync() {
        val new = listOf(HomeBubbleTip.AlbumStickies, HomeBubbleTip.MentionedIn, HomeBubbleTip.CloudExportTransfer)
        new.forEach { tip ->
            assertEquals(LocalDate.of(2026, 11, 23), tip.updated)
            assertTrue(tip in HomeBubbleTip.available(sdk = 26))
        }
    }

    @Test
    fun should_keepTheirNovember29Day_when_theyHaveNotChangedSince() {
        val added = listOf(
            HomeBubbleTip.SearchByLink,
            HomeBubbleTip.AlbumLinks,
            HomeBubbleTip.ShareCards,
            HomeBubbleTip.LongPressNote,
            HomeBubbleTip.AlbumArtistLink,
            HomeBubbleTip.SingMode,
            HomeBubbleTip.AlbumAbout,
        )
        added.forEach { tip ->
            assertEquals(LocalDate.of(2026, 11, 29), tip.updated)
            assertTrue(tip in HomeBubbleTip.available(sdk = 26))
        }
    }

    @Test
    fun should_comeRightAfterTheInboxWithTheirDay_when_theTipIsANowPlayingGesture() {
        val added = listOf(HomeBubbleTip.CancelSeek, HomeBubbleTip.FocusGestures, HomeBubbleTip.HeartToPlaylist)
        assertEquals(added, HomeBubbleTip.entries.filter { it in added })
        (added + HomeBubbleTip.CoverMenu).forEach { tip ->
            assertEquals(LocalDate.of(2026, 12, 23), tip.updated)
            assertTrue(tip in HomeBubbleTip.available(sdk = 26))
        }
    }

    @Test
    fun should_carryTheirDayAndEveryStepsCaption_when_theTipIsTheLibraryRedoOrMagicSharing() {
        val stepped = mapOf(
            HomeBubbleTip.LibraryCollection to LibraryCollectionSteps,
            HomeBubbleTip.MagicSharing to MagicSharingSteps,
        )
        stepped.forEach { (tip, steps) ->
            assertEquals(LocalDate.of(2026, 12, 3), tip.updated)
            assertTrue(tip in HomeBubbleTip.available(sdk = 26))
            listOf(Locale.ENGLISH, Locale.SIMPLIFIED_CHINESE).forEach { locale ->
                val res = resourcesFor(locale)
                steps.forEach { assertFalse("$tip step ($locale)", res.getString(it).isBlank()) }
            }
        }
    }

    @Test
    fun should_carryDecember23_when_theTipIsLibrarysSearchOrLongPress() {
        listOf(HomeBubbleTip.SearchOtherAccount, HomeBubbleTip.LibraryLongPress).forEach { tip ->
            assertEquals(LocalDate.of(2026, 12, 23), tip.updated)
            assertTrue(tip in HomeBubbleTip.available(sdk = 26))
        }
    }

    @Test
    fun should_carryDecember23AndEveryStepsCaption_when_theTipIsTheDesktopLayoutOrWasRewrittenThen() {
        listOf(HomeBubbleTip.DesktopLayout, HomeBubbleTip.OpenInYoin, HomeBubbleTip.HomeScreenWidgets).forEach { tip ->
            assertEquals(LocalDate.of(2026, 12, 23), tip.updated)
            assertTrue(tip in HomeBubbleTip.available(sdk = 26))
        }
        listOf(Locale.ENGLISH, Locale.SIMPLIFIED_CHINESE).forEach { locale ->
            val res = resourcesFor(locale)
            DesktopLayoutSteps.forEach { assertFalse("DesktopLayout step ($locale)", res.getString(it).isBlank()) }
        }
    }

    @Test
    fun should_carryItsDayAndEveryStepsCaption_when_theTipIsTheInbox() {
        assertEquals(LocalDate.of(2026, 12, 25), HomeBubbleTip.Inbox.updated)
        assertEquals(HomeBubbleTip.Inbox, HomeBubbleTip.entries.first())
        assertTrue(HomeBubbleTip.Inbox in HomeBubbleTip.available(sdk = 26))
        assertEquals(5, InboxSteps.size)
        listOf(Locale.ENGLISH, Locale.SIMPLIFIED_CHINESE).forEach { locale ->
            val res = resourcesFor(locale)
            InboxSteps.forEach { assertFalse("Inbox step ($locale)", res.getString(it).isBlank()) }
        }
    }
}
