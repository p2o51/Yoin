package com.gpo.yoin.ui.echoes

import app.cash.turbine.test
import com.gpo.yoin.shared.echoes.EchoDate
import com.gpo.yoin.shared.echoes.EchoesDay
import com.gpo.yoin.testutil.MainDispatcherRule
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EchoesViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private fun emptyDay(year: Int, month: Int, day: Int) = EchoesDay(
        today = EchoDate(year, month, day),
        years = emptyList(),
        anniversaries = emptyList(),
        picks = emptyList(),
        upcoming = null,
    )

    private fun homeEchoes(day: EchoesDay, activeProfileId: String?, tag: String) = HomeEchoes(
        copy = EchoesCopy(today = day.today, day = day, cards = emptyList(), row = emptyList()),
        coverUrls = mapOf("tag" to tag),
        activeProfileId = activeProfileId,
    )

    @Test
    fun should_emitKeptSnapshotBeforeRefreshCompletes_when_coldStartingWithKeptDay() = runTest {
        val keptDay = emptyDay(2026, 11, 15)
        val refreshedDay = emptyDay(2026, 11, 15)
        val refreshGate = CompletableDeferred<EchoesDay>()
        val changes = MutableStateFlow(1L)
        val activeProfile = MutableStateFlow<String?>("p1")
        var presentCount = 0

        val viewModel = EchoesViewModel(
            changes = changes,
            activeProfileId = activeProfile,
            keptSnapshot = { keptDay },
            refreshSnapshot = { refreshGate.await() },
            presentDay = { day, active ->
                presentCount++
                homeEchoes(day, active, if (presentCount == 1) "kept" else "refreshed")
            },
            now = { ZonedDateTime.of(2026, 11, 15, 10, 0, 0, 0, ZoneId.of("UTC")) },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        viewModel.state.test {
            assertNull(awaitItem())

            // Advance past the 1s change debounce: kept snapshot emits immediately while refresh stays pending.
            advanceTimeBy(1_000L)
            val first = awaitItem()!!
            assertEquals("kept", first.coverUrls["tag"])
            assertEquals("p1", first.activeProfileId)

            refreshGate.complete(refreshedDay)
            val second = awaitItem()!!
            assertEquals("refreshed", second.coverUrls["tag"])
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_refreshOnMidnightRolloverWithoutReEmittingKeptSnapshot_when_dayAdvances() = runTest {
        val zone = ZoneId.of("UTC")
        // 23:59:30 -> EchoesWork.untilNextDay schedules 90 seconds later (00:01:00 next day).
        var clockNow = ZonedDateTime.of(2026, 11, 15, 23, 59, 30, 0, zone)
        var keptCalls = 0
        val refreshedDates = mutableListOf<EchoDate>()
        val changes = MutableStateFlow(1L)
        val activeProfile = MutableStateFlow<String?>("p1")

        val viewModel = EchoesViewModel(
            changes = changes,
            activeProfileId = activeProfile,
            keptSnapshot = {
                keptCalls++
                null
            },
            refreshSnapshot = {
                val d = EchoDate(clockNow.year, clockNow.monthValue, clockNow.dayOfMonth)
                refreshedDates += d
                emptyDay(d.year, d.month, d.day)
            },
            presentDay = { day, active -> homeEchoes(day, active, "${day.today.month}-${day.today.day}") },
            now = { clockNow },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        viewModel.state.test {
            assertNull(awaitItem())

            advanceTimeBy(1_000L)
            val day1 = awaitItem()!!
            assertEquals(EchoDate(2026, 11, 15), day1.copy.today)
            assertEquals(1, keptCalls)

            // Move virtual clock to 00:01:00 on Nov 16 and advance past the remaining 89s delay.
            clockNow = ZonedDateTime.of(2026, 11, 16, 0, 1, 0, 0, zone)
            advanceTimeBy(89_000L)
            val day2 = awaitItem()!!
            assertEquals(EchoDate(2026, 11, 16), day2.copy.today)
            // Kept snapshot is only read on cold start (i == 0), never on midnight rollover.
            assertEquals(1, keptCalls)
            assertEquals(listOf(EchoDate(2026, 11, 15), EchoDate(2026, 11, 16)), refreshedDates)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_debounceRapidChangesAndRefreshOnProfileSwitch_when_upstreamEmitsBurst() = runTest {
        val changes = MutableSharedFlow<Long>(replay = 1).apply { tryEmit(1L) }
        val activeProfile = MutableStateFlow<String?>("p1")
        var refreshCalls = 0

        val viewModel = EchoesViewModel(
            changes = changes,
            activeProfileId = activeProfile,
            keptSnapshot = { null },
            refreshSnapshot = {
                refreshCalls++
                emptyDay(2026, 11, 15)
            },
            presentDay = { day, active -> homeEchoes(day, active, "r$refreshCalls") },
            now = { ZonedDateTime.of(2026, 11, 15, 12, 0, 0, 0, ZoneId.of("UTC")) },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        viewModel.state.test {
            assertNull(awaitItem())

            // Rapid burst within 1s collapses into a single refresh.
            advanceTimeBy(500L)
            changes.emit(2L)
            advanceTimeBy(500L)
            changes.emit(3L)
            advanceTimeBy(999L)
            runCurrent()
            assertEquals(0, refreshCalls)

            advanceTimeBy(1L)
            val first = awaitItem()!!
            assertEquals("r1", first.coverUrls["tag"])
            assertEquals(1, refreshCalls)

            // Active profile switch triggers an immediate refresh with the new activeProfileId.
            activeProfile.value = "p2"
            val afterSwitch = awaitItem()!!
            assertEquals("p2", afterSwitch.activeProfileId)
            assertEquals("r2", afterSwitch.coverUrls["tag"])
            assertEquals(2, refreshCalls)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
