package com.gpo.yoin.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.data.model.YoinDevice
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.nowplaying.TemporaryKeepDestination
import com.gpo.yoin.ui.nowplaying.TemporaryKeepSheet
import com.gpo.yoin.ui.nowplaying.TemporaryKeepUi
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/** What a sheet hears about while it is on its way up or down doesn't hold it up. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w400dp-h800dp-mdpi")
class SheetMovingTest {

    @get:Rule
    val rule = createComposeRule()

    private var open by mutableStateOf(false)
    private var devices by mutableStateOf(emptyList<YoinDevice>())
    private var loading by mutableStateOf(false)
    private var keep by mutableStateOf(TemporaryKeepUi(entryId = "e", destinations = emptyList(), searching = true))

    private fun speaker(name: String) = YoinDevice.Dlna(id = name, name = name, isActive = false)

    private fun account(id: String) =
        TemporaryKeepDestination(profileId = id, name = "Account $id", title = "Song", provider = "subsonic", inLibrary = false)

    private fun show(sheet: @Composable () -> Unit) {
        rule.setContent { YoinTheme { SheetPresence(open) { sheet() } } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun showDevices() = show {
        DevicesSheet(
            providerId = MediaId.PROVIDER_SUBSONIC,
            devices = devices,
            loading = loading,
            onRefresh = {},
            onSelect = {},
            onDismiss = { open = false },
        )
    }

    private fun showKeep() = show { TemporaryKeepSheet(keep = keep, onKeep = {}, onDismiss = { open = false }) }

    private fun frame() {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun top(title: String): Float? =
        if (rule.onAllNodesWithText(title).fetchSemanticsNodes().isEmpty()) {
            null
        } else {
            rule.onNodeWithText(title).getUnclippedBoundsInRoot().top.value
        }

    /** Where [title] is, frame by frame, from the last frame the sheet stands still; [then] comes [after] frames on. */
    private fun follow(title: String, after: Int, then: () -> Unit): List<Float> {
        var before = top(title)
        var now = before
        var waited = 0
        while (now == null || now == before || before == null) {
            assertTrue("$title never moved", waited++ < 60)
            before = now
            frame()
            now = top(title)
        }
        val tops = mutableListOf(before, now)
        repeat(70) { index ->
            if (index == after - 1) then()
            frame()
            tops += top(title) ?: return tops
        }
        return tops
    }

    /**
     * One way all along: [tops] never stands still on the way, but for the one frame in which M3 takes up the new
     * height (it starts the same move again from there, at the speed it had).
     */
    private fun assertNotHeldUp(tops: List<Float>, up: Boolean) {
        val sign = if (up) -1f else 1f
        assertTrue("it moves: $tops", abs(tops.last() - tops.first()) > 50f)
        val steps = tops.takeWhile { abs(it - tops.last()) > 6f }.zipWithNext { a, b -> (b - a) * sign }
        assertTrue("turns back: $tops", steps.none { it < 0f })
        assertTrue("held up: $tops", steps.count { it == 0f } <= 1)
    }

    @Test
    fun devices_found_as_the_sheet_rises() {
        showDevices()
        listOf(2, 3, 6).forEach { after ->
            devices = emptyList()
            loading = true
            open = true
            val tops = follow("Devices", after) {
                devices = listOf(YoinDevice.LocalPlayback(isActive = true), speaker("Kitchen"), speaker("Study"))
                loading = false
            }
            rule.onNodeWithText("Study").assertExists()
            assertNotHeldUp(tops, up = true)
            open = false
            repeat(70) { frame() }
            assertEquals(null, top("Devices"))
        }
    }

    @Test
    fun a_device_lost_as_the_sheet_goes_down() {
        devices = listOf(YoinDevice.LocalPlayback(isActive = true), speaker("Kitchen"), speaker("Study"))
        showDevices()
        open = true
        repeat(70) { frame() }
        open = false
        assertNotHeldUp(follow("Devices", after = 3) { devices = devices.dropLast(1) }, up = false)
    }

    @Test
    fun an_account_found_as_the_keep_sheet_rises() {
        showKeep()
        open = true
        val tops = follow("Add to which library", after = 3) { keep = keep.copy(destinations = listOf(account("a"), account("b"))) }
        rule.onNodeWithText("Account b").assertExists()
        assertNotHeldUp(tops, up = true)
    }
}
