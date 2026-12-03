package com.gpo.yoin.ui.landing

import com.gpo.yoin.data.home.HomeLayoutDocument
import com.gpo.yoin.data.shareelsewhere.InMemoryFriendsAppsStore
import com.gpo.yoin.data.shareelsewhere.shouldAskFriendsApps
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.component.SeamTopStyle
import com.gpo.yoin.ui.home.HomeLayout
import com.gpo.yoin.ui.home.HomeSection
import com.gpo.yoin.ui.settings.service.SetupService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LandingViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private class FakeLayouts : LandingLayoutGateway {
        val stored = mutableMapOf<String, HomeLayoutDocument?>()
        val cleared = mutableListOf<String>()
        override suspend fun read(profileId: String) = stored[profileId]
        override suspend fun write(profileId: String, document: HomeLayoutDocument) {
            stored[profileId] = document
        }
        override suspend fun clear(profileId: String) {
            cleared += profileId
            stored.remove(profileId)
        }
    }

    private val profiles = MutableStateFlow<List<String>>(emptyList())
    private val active = MutableStateFlow<String?>(null)
    private val layouts = FakeLayouts()
    private val store = InMemoryLandingStore()
    private val edges = mutableListOf<SeamTopStyle>()
    private val friendsStore = InMemoryFriendsAppsStore()

    private fun viewModel(mode: LandingMode = LandingMode.FirstRun) = LandingViewModel(
        mode = mode,
        profileIds = profiles,
        activeProfileId = active,
        layouts = layouts,
        initialEdge = SeamTopStyle.Tide,
        selectEdge = { edges += it },
        store = store,
        friendsStore = friendsStore,
    )

    @Test
    fun should_list_one_connect_step_per_picked_service_in_catalog_order_when_services_are_picked() {
        val steps = landingSteps(setOf(SetupService.AppleMusic, SetupService.Subsonic), hasAccount = false)
        assertEquals(
            listOf(
                LandingStep.Hello, LandingStep.Pick, LandingStep.About,
                LandingStep.Subsonic, LandingStep.AppleMusic, LandingStep.Edge, LandingStep.Corners, LandingStep.Friends,
                LandingStep.Ready,
            ),
            steps,
        )
    }

    @Test
    fun should_offer_the_home_step_only_when_an_account_exists() {
        assertFalse(LandingStep.Home in landingSteps(emptySet(), hasAccount = false))
        assertTrue(LandingStep.Home in landingSteps(emptySet(), hasAccount = true))
    }

    @Test
    fun should_keep_the_current_step_when_picking_rebuilds_the_list() {
        val vm = viewModel()
        vm.next()
        assertEquals(LandingStep.Pick, vm.state.value.step)
        vm.toggleService(SetupService.Spotify)
        assertEquals(LandingStep.Pick, vm.state.value.step)
        vm.next()
        vm.next()
        assertEquals(LandingStep.Spotoolfy, vm.state.value.step)
        vm.next()
        assertEquals(LandingStep.Spotify, vm.state.value.step)
    }

    @Test
    fun should_ask_about_spotoolfy_right_before_spotify_when_spotify_is_picked() {
        val steps = landingSteps(setOf(SetupService.Subsonic, SetupService.Spotify), hasAccount = false)
        assertEquals(steps.indexOf(LandingStep.Spotify) - 1, steps.indexOf(LandingStep.Spotoolfy))
        assertTrue(steps.indexOf(LandingStep.Subsonic) < steps.indexOf(LandingStep.Spotoolfy))
        assertFalse(LandingStep.Spotoolfy in landingSteps(setOf(SetupService.AppleMusic), hasAccount = false))
    }

    @Test
    fun should_add_the_home_step_without_moving_when_the_first_account_appears() {
        val vm = viewModel()
        vm.next()
        vm.toggleService(SetupService.Subsonic)
        vm.next()
        vm.next()
        assertEquals(LandingStep.Subsonic, vm.state.value.step)
        profiles.value = listOf("p1")
        assertEquals(LandingStep.Subsonic, vm.state.value.step)
        vm.next()
        assertEquals(LandingStep.Home, vm.state.value.step)
    }

    @Test
    fun should_not_go_back_past_the_first_step() {
        val vm = viewModel()
        vm.back()
        assertEquals(0, vm.state.value.index)
        assertFalse(vm.state.value.canGoBack)
    }

    @Test
    fun should_reorder_hidden_sections_too_when_a_row_moves() {
        val vm = viewModel()
        vm.setSectionEnabled(HomeSection.Activities, false)
        vm.moveSection(0, 2)
        val order = vm.state.value.layout.sections.map { it.section }
        assertEquals(HomeSection.Activities, order[2])
        assertFalse(vm.state.value.layout.sections[2].enabled)
    }

    @Test
    fun should_apply_the_edge_style_at_once_when_one_is_picked() {
        val vm = viewModel()
        vm.setEdge(SeamTopStyle.Cookie)
        vm.setEdge(SeamTopStyle.Cookie)
        assertEquals(listOf(SeamTopStyle.Cookie), edges)
        assertEquals(SeamTopStyle.Cookie, vm.state.value.edge)
    }

    @Test
    fun should_write_the_layout_to_accounts_added_here_and_mark_done_when_finishing() = runTest {
        profiles.value = listOf("old")
        val vm = viewModel()
        profiles.value = listOf("old", "new")
        vm.setSectionEnabled(HomeSection.Rediscover, false)
        var ready = false
        vm.finish { ready = true }
        assertTrue(ready)
        assertTrue(store.isDone())
        assertTrue("new" in layouts.stored)
        assertFalse("old" in layouts.stored)
        val rediscover = layouts.stored.getValue("new")!!.sections.first { it.id == HomeSection.Rediscover.id }
        assertFalse(rediscover.enabled)
    }

    @Test
    fun should_clear_instead_of_writing_when_the_layout_is_the_default() = runTest {
        val vm = viewModel(LandingMode.Rerun)
        active.value = "active"
        vm.finish {}
        assertEquals(listOf("active"), layouts.cleared)
    }

    @Test
    fun should_start_a_rerun_from_the_active_accounts_layout() = runTest {
        active.value = "active"
        layouts.stored["active"] = HomeLayout.Default.withEnabled(HomeSection.JumpBackIn, false).toDocument()
        val vm = viewModel(LandingMode.Rerun)
        val jumpBackIn = vm.state.value.layout.sections.first { it.section == HomeSection.JumpBackIn }
        assertFalse(jumpBackIn.enabled)
    }

    @Test
    fun should_write_the_two_column_pairs_at_the_landing_order_when_finishing() = runTest {
        profiles.value = listOf("old")
        val vm = viewModel()
        profiles.value = listOf("old", "new")
        // Jump Back In moved off Activities: in two columns they no longer pair, the memory stays.
        vm.moveSection(1, 3)
        vm.finish {}
        val written = HomeLayout.fromDocument(layouts.stored.getValue("new"))
        assertEquals(HomeLayout.WideDefault.widePairs, written.widePairs)
        assertTrue(written.sections.none { it.half })
    }

    @Test
    fun should_save_friends_apps_in_pick_order_when_leaving_the_friends_step() {
        val vm = viewModel()
        vm.goTo(LandingStep.Friends)
        vm.toggleFriend(YoinMusicLinkService.QQMusic)
        vm.toggleFriend(YoinMusicLinkService.AppleMusic)
        vm.toggleFriend(YoinMusicLinkService.Tidal)
        vm.toggleFriend(YoinMusicLinkService.Tidal)
        vm.next()
        assertEquals(LandingStep.Ready, vm.state.value.step)
        assertEquals(listOf(YoinMusicLinkService.QQMusic, YoinMusicLinkService.AppleMusic), friendsStore.friendsApps.value)
        // Answered in the landing: the new-feature page never asks again.
        assertTrue(friendsStore.promptSeen)
        assertFalse(shouldAskFriendsApps(landingDone = true, landingShowing = false, store = friendsStore))
    }

    @Test
    fun should_mark_the_question_seen_when_the_friends_step_is_skipped() {
        val vm = viewModel()
        vm.goTo(LandingStep.Friends)
        vm.next()
        assertTrue(friendsStore.friendsApps.value.isEmpty())
        assertTrue(friendsStore.promptSeen)
        assertFalse(shouldAskFriendsApps(landingDone = true, landingShowing = false, store = friendsStore))
    }

    @Test
    fun should_mark_the_question_seen_when_the_landing_finishes() = runTest {
        val vm = viewModel()
        var ready = false
        vm.finish { ready = true }
        main.dispatcher.scheduler.advanceUntilIdle()
        assertTrue(ready)
        assertTrue(friendsStore.promptSeen)
    }
}
