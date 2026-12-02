package com.gpo.yoin.ui.nowplaying

import app.cash.turbine.test
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.YoinDevice
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.spotify.SpotifyAuthException
import com.gpo.yoin.player.CastManager
import com.gpo.yoin.player.CastState
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.dlna.DlnaDevice
import com.gpo.yoin.player.dlna.DlnaError
import com.gpo.yoin.player.dlna.DlnaManager
import com.gpo.yoin.player.dlna.DlnaService
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class NowPlayingDevicesControllerTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)
    private val playbackManager = mockk<PlaybackManager>(relaxed = true)
    private val repository = mockk<YoinRepository>(relaxed = true)
    private val castManager = mockk<CastManager>(relaxed = true)
    private val castState = MutableStateFlow<CastState>(CastState.NotAvailable)
    private val memory = SpotifyDeviceMemory.InMemory()
    private var nowMs = 1_000L

    @Before
    fun setUp() {
        every { castManager.castState } returns castState
        every { repository.currentProfileId() } returns "p1"
        every { repository.currentProviderId() } returns MediaId.PROVIDER_SPOTIFY
        every { playbackManager.openSpotify() } returns true
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_rememberSpotifyDevicesAndSurfacePermissionError_when_refreshDevicesRuns() = runTest {
        val phone = spotifyDevice("d1", "Phone", isActive = true)
        val speaker = spotifyDevice("d2", "Living Room", isActive = false)
        coEvery { repository.listSpotifyDevices() } returnsMany listOf(listOf(phone, speaker), listOf(phone))

        val controller = controller()
        controller.refreshDevices()
        advanceUntilIdle()

        assertEquals(listOf("d1", "d2"), controller.devicesState.value.devices.map { it.id })
        assertFalse(controller.devicesState.value.loading)

        // Second refresh drops speaker from live list, but memory keeps it appended as remembered.
        nowMs = 2_000L
        controller.refreshDevices()
        advanceUntilIdle()

        val rows = controller.devicesState.value.devices
        assertEquals(listOf("d1", "d2"), rows.map { it.id })
        assertEquals(NpDeviceStatusRemembered, rows[1].statusText)

        // 403 maps specifically to the missing playback-state scope message.
        coEvery { repository.listSpotifyDevices() } throws SpotifyAuthException(403, "Forbidden")
        controller.refreshDevices()
        advanceUntilIdle()

        assertEquals(
            UiText.Res(R.string.np_msg_spotify_devices_permission),
            controller.devicesState.value.errorMessage,
        )
    }

    @Test
    fun should_optimisticallySwitchAndRefresh_when_spotifyTransferSucceeds() = runTest {
        val phone = spotifyDevice("d1", "Phone", isActive = true)
        val speaker = spotifyDevice("d2", "Speaker", isActive = false)
        coEvery { repository.listSpotifyDevices() } returns listOf(phone, speaker)
        coEvery { repository.transferSpotifyPlayback("d2") } returns Unit

        val controller = controller()
        controller.refreshDevices()
        advanceUntilIdle()

        controller.selectDevice(speaker)
        runCurrent()

        val optimistic = controller.devicesState.value.devices
        assertFalse(optimistic.first { it.id == "d1" }.isActive)
        assertTrue(optimistic.first { it.id == "d2" }.isActive)
        assertNull(controller.devicesState.value.busyDeviceId)
        verify(exactly = 1) { playbackManager.refreshSpotifyDevice(afterMs = 1_500L) }

        advanceTimeBy(1_201L)
        advanceUntilIdle()
        coVerify(exactly = 2) { repository.listSpotifyDevices() }
    }

    @Test
    fun should_openSpotifyPickerForSpotifyOnlyOrAsleepRememberedDevice_when_selected() = runTest {
        val sonos = spotifyDevice("s1", "Sonos", isActive = false, spotifyOnly = true)
        val asleep = spotifyDevice("d2", "Bedroom", isActive = false, statusText = NpDeviceStatusRemembered)
        coEvery { repository.listSpotifyDevices() } returns listOf(asleep)
        coEvery { repository.transferSpotifyPlayback("d2") } throws IllegalStateException("Device not found")

        val controller = controller()
        controller.selectDevice(sonos)
        verify(exactly = 1) { playbackManager.openSpotify() }
        coVerify(exactly = 0) { repository.transferSpotifyPlayback(any()) }

        controller.refreshDevices()
        advanceUntilIdle()
        controller.selectDevice(asleep)
        advanceUntilIdle()

        verify(exactly = 2) { playbackManager.openSpotify() }
        assertEquals(UiText.Res(R.string.np_msg_spotify_device_asleep), controller.devicesState.value.errorMessage)
    }

    @Test
    fun should_observeDlnaRenderersAndMapErrors_when_providerIsSubsonic() = runTest {
        every { repository.currentProviderId() } returns MediaId.PROVIDER_SUBSONIC
        val dlnaDevices = MutableStateFlow<List<DlnaDevice>>(emptyList())
        val connected = MutableStateFlow<DlnaDevice?>(null)
        val dlnaError = MutableStateFlow<DlnaError?>(null)
        val dlnaManager = mockk<DlnaManager>(relaxed = true)
        every { dlnaManager.devices } returns dlnaDevices
        every { dlnaManager.connectedDevice } returns connected
        every { dlnaManager.error } returns dlnaError

        val renderer = DlnaDevice(
            id = "dlna-1",
            name = "HiFi Amp",
            manufacturer = "Acme",
            modelName = "Amp",
            descriptionUrl = URI.create("http://192.168.1.2/desc.xml"),
            avTransport = DlnaService("urn:av", URI.create("http://192.168.1.2/av")),
            renderingControl = null,
        )

        val controller = controller(dlnaManager = dlnaManager)
        controller.startObservingDlna()

        controller.devicesState.test {
            awaitItem() // Initial empty state
            dlnaDevices.value = listOf(renderer)
            connected.value = renderer
            dlnaError.value = DlnaError.Playback
            runCurrent()
            val updated = expectMostRecentItem()
            val local = updated.devices.filterIsInstance<YoinDevice.LocalPlayback>().single()
            val dlnaRow = updated.devices.filterIsInstance<YoinDevice.Dlna>().single()
            assertFalse(local.isActive)
            assertTrue(local.isSelectable)
            assertTrue(dlnaRow.isActive)
            assertEquals(NpDeviceStatusConnected, dlnaRow.statusText)
            assertEquals(UiText.Res(R.string.np_device_dlna_error_playback), updated.errorMessage)
            cancelAndIgnoreRemainingEvents()
        }

        assertEquals(UiText.Res(R.string.np_device_dlna_error_discovery), DlnaError.Discovery.asUiText())
        assertEquals(UiText.Res(R.string.np_device_dlna_error_group), DlnaError.Group.asUiText())
        assertEquals(UiText.Res(R.string.np_device_dlna_error_stop), DlnaError.StopUnconfirmed.asUiText())
    }

    @Test
    fun should_failTheSwitchAndFreeTheSheet_when_aSpeakerHandoffTimesOut() = runTest {
        every { repository.currentProviderId() } returns MediaId.PROVIDER_SUBSONIC
        coEvery { playbackManager.transferFromDlna() } coAnswers {
            withTimeout(5_000L) { awaitCancellation() }
        }
        val controller = controller()

        controller.selectDevice(YoinDevice.LocalPlayback(isActive = false))
        runCurrent()
        assertEquals("local", controller.devicesState.value.busyDeviceId)

        advanceTimeBy(5_001L)
        runCurrent()

        assertNull(controller.devicesState.value.busyDeviceId)
        assertNotNull(controller.devicesState.value.errorMessage)
    }

    @Test
    fun should_notSurfaceErrorState_when_refreshDevicesIsCancelled() = runTest {
        coEvery { repository.listSpotifyDevices() } throws CancellationException("cancelled")

        val controller = controller()
        controller.refreshDevices()
        advanceUntilIdle()

        assertNull(controller.devicesState.value.errorMessage)
    }

    private fun controller(dlnaManager: DlnaManager? = null) = NowPlayingDevicesController(
        scope = testScope,
        playbackManager = playbackManager,
        repository = repository,
        castManager = castManager,
        dlnaManager = dlnaManager,
        spotifyDeviceMemory = memory,
        clock = { nowMs },
    )

    private fun spotifyDevice(
        id: String,
        name: String,
        isActive: Boolean,
        spotifyOnly: Boolean = false,
        statusText: String? = null,
    ) = YoinDevice.SpotifyConnect(
        id = id,
        name = name,
        isActive = isActive,
        spotifyType = "Speaker",
        spotifyOnly = spotifyOnly,
        statusText = statusText,
    )
}
