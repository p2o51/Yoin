package com.gpo.yoin.ui.settings.sync

import app.cash.turbine.test
import com.gpo.yoin.data.transfer.ReviewStatus
import com.gpo.yoin.data.transfer.memories.TransferPhase
import com.gpo.yoin.data.transfer.memories.TransferRunState
import com.gpo.yoin.shared.portability.memories.PauseReason
import com.gpo.yoin.testutil.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TransferViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val ops = FakeMemoriesOps()
    private val transfers = FakeMemoryTransfers()
    private val controller = FakeCloudSyncController(initial = CloudSyncSamples.proto(0L), clock = { 0L })

    private fun viewModel(args: TransferArgs = TransferArgs()) = TransferViewModel(ops, controller, transfers, args)

    private fun only(vararg scopes: String) {
        ops.sources = TransferSamples.sources.filter { it.second.scope in scopes }
    }

    // ------------------------------------------------------------ choosing

    @Test
    fun should_presetBoth_when_thereAreExactlyTwoAccounts() {
        only("sp-mika", "am-cn")
        val vm = viewModel()
        val state = vm.state.value
        assertEquals(TransferStep.Choose, state.step)
        assertEquals("local:sp" to "local:am", state.sourceKey to state.targetKey)
        assertTrue(state.paired && state.canStart && state.canSwap)
        assertFalse(state.hasOthers)

        vm.swap()
        assertEquals("local:am" to "local:sp", vm.state.value.sourceKey to vm.state.value.targetKey)

        vm.start()
        assertEquals(TransferStep.Running, vm.state.value.step)
        assertEquals(listOf("restore", "start am-cn sp-mika"), transfers.calls)
    }

    @Test
    fun should_onlyGoFromTheCloud_when_oneOfTheTwoIsNotOnThisDevice() {
        only("sp-old", "am-cn")
        val vm = viewModel()
        val state = vm.state.value
        assertEquals("cloud:sp-old" to "local:am", state.sourceKey to state.targetKey)
        assertEquals("counts come from the cloud summary", 212, state.source!!.counts?.notes)
        assertFalse(state.canSwap)
        vm.swap()
        assertEquals("cloud:sp-old", vm.state.value.sourceKey)
    }

    @Test
    fun should_askForTheSource_when_thereAreMore_withTheAccountInUseAsTarget() {
        val vm = viewModel()
        assertEquals(null to "local:am", vm.state.value.sourceKey to vm.state.value.targetKey)
        assertFalse(vm.state.value.paired || vm.state.value.canStart)

        vm.pickSource("local:am")
        assertNull("an account isn't its own target", vm.state.value.targetKey)
        assertEquals(listOf("local:nav", "local:sp"), vm.state.value.targets.map { it.key })
        vm.pickTarget("cloud:sp-old")
        assertNull("only accounts on this device", vm.state.value.targetKey)
        vm.pickTarget("local:sp")
        assertTrue(vm.state.value.canStart)
    }

    @Test
    fun should_showThePair_when_theEntryNamesBoth_andLetOthersBePicked() {
        val vm = viewModel(TransferArgs(sourceProfileId = "sp", targetProfileId = "am"))
        assertTrue(vm.state.value.paired && vm.state.value.hasOthers)
        vm.pickOthers()
        assertFalse(vm.state.value.paired)
        assertTrue("the pair stays picked", vm.state.value.canStart)
    }

    @Test
    fun should_readACloudSource_when_theListDoesNotNameIt() {
        val vm = viewModel(TransferArgs(sourceCloudScope = "sp-gone", sourceProvider = "spotify", targetProfileId = "sp"))
        val source = vm.state.value.source!!
        assertEquals("spotify", source.account.provider)
        assertTrue(source.cloudOnly)
        assertTrue(vm.state.value.canStart)
    }

    @Test
    fun should_doNothing_when_startedWithoutAPair() {
        viewModel().start()
        assertEquals(listOf("restore"), transfers.calls)
    }

    // ------------------------------------------------------------ the run

    @Test
    fun should_showTheRun_when_openedWhileOneIsGoing() {
        transfers.state.value = TransferRunState(TransferSamples.done().copy(phase = TransferPhase.Running))
        val vm = viewModel(TransferArgs(sourceProfileId = "nav"))
        assertEquals("another entry doesn't hide it", TransferStep.Running, vm.state.value.step)
        assertFalse("leaving the page leaves it running", vm.back())
        assertEquals(listOf("restore"), transfers.calls)

        vm.stop()
        transfers.state.value = TransferRunState(TransferSamples.done().copy(phase = TransferPhase.Stopped, stoppedBy = PauseReason.Limited))
        assertEquals(TransferStep.Stopped, vm.state.value.step)
        vm.resume()
        assertEquals(listOf("restore", "stop", "resume"), transfers.calls)
    }

    @Test
    fun should_goBackToTheAccounts_when_aStoppedRunIsGivenUp() {
        transfers.state.value = TransferRunState(TransferSamples.done().copy(phase = TransferPhase.Stopped))
        val vm = viewModel()
        vm.chooseAgain()
        assertEquals(TransferStep.Choose, vm.state.value.step)
        assertEquals("local:sp" to "local:am", vm.state.value.sourceKey to vm.state.value.targetKey)
        assertFalse("there are others to pick", vm.state.value.paired)
    }

    @Test
    fun should_makeRoom_when_theEntryAsksForAnotherAccountThanTheLastResult() {
        transfers.state.value = TransferRunState(TransferSamples.done())
        val vm = viewModel(TransferArgs(sourceProfileId = "nav"))
        assertEquals(TransferStep.Choose, vm.state.value.step)
        assertEquals("local:nav", vm.state.value.sourceKey)
    }

    // ------------------------------------------------------------ after it

    @Test
    fun should_copyOnlyThePicks_when_theUnsureOnesAreReviewed() {
        transfers.state.value = TransferRunState(TransferSamples.done(TransferSamples.missing, TransferSamples.unsure))
        val vm = viewModel()
        assertEquals(TransferStep.Done, vm.state.value.step)
        vm.review()
        assertEquals(TransferStep.Review, vm.state.value.step)
        assertEquals("unsure first", listOf(ReviewStatus.Uncertain, ReviewStatus.NotFound), vm.state.value.rows.map { it.status })
        assertEquals("nothing is picked for the person", 0, vm.state.value.picked)
        vm.copyPicked()
        assertNull(transfers.settled)

        val position = vm.state.value.rows.first().position
        vm.choose(position, 1)
        vm.copyPicked()
        assertEquals(mapOf("track:spotify:t2" to TransferSamples.unsure.choices[1]), transfers.settled)
        assertEquals(TransferStep.Running, vm.state.value.step)

        transfers.state.value = TransferRunState(TransferSamples.done(TransferSamples.missing))
        assertEquals(TransferStep.Done, vm.state.value.step)
        assertEquals(1, vm.state.value.rows.size)
    }

    @Test
    fun should_keepTheUnsureOnesForLater_when_leftWithBack() {
        transfers.state.value = TransferRunState(TransferSamples.done())
        val vm = viewModel()
        vm.review()
        assertTrue("back to the end page", vm.back())
        assertFalse(vm.back())
        assertFalse("dismiss" in transfers.calls)

        transfers.state.value = TransferRunState(TransferSamples.done(TransferSamples.missing))
        assertFalse(vm.back())
        assertTrue("nothing left to decide", "dismiss" in transfers.calls)
        assertEquals("the closing page keeps what it showed", TransferStep.Done, vm.state.value.step)
    }

    @Test
    fun should_removeTheCardOnlyWhenAsked_andOnlyWhenNothingStays() = runTest {
        transfers.state.value = TransferRunState(TransferSamples.done(TransferSamples.missing))
        val some = viewModel()
        some.setRemoveCard(true)
        some.events.test {
            some.finish()
            assertEquals(TransferEvent.Finished(null), awaitItem())
        }
        assertTrue(ops.removedProfiles.isEmpty())

        transfers.state.value = TransferRunState(TransferSamples.done(left = emptyArray()))
        val all = viewModel()
        assertTrue(all.state.value.allMoved)
        all.setRemoveCard(true)
        all.events.test {
            all.finish()
            all.finish()
            assertEquals(TransferEvent.Finished("Mika"), awaitItem())
            expectNoEvents()
        }
        assertEquals(listOf("sp"), ops.removedProfiles)
    }

    @Test
    fun should_removeTheCloudCopyOnce_when_confirmed() = runTest {
        transfers.state.value = TransferRunState(TransferSamples.done(left = emptyArray(), source = TransferSamples.spotifyOld))
        val vm = viewModel()
        vm.events.test {
            vm.cleanSource()
            assertEquals(TransferEvent.Cleaned("mika.old", ok = true), awaitItem())
            vm.cleanSource()
            expectNoEvents()
        }
        assertTrue(vm.state.value.cleaned)
    }
}
