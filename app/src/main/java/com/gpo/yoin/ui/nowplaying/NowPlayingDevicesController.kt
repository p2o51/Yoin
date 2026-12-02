package com.gpo.yoin.ui.nowplaying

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
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.DeviceStatusDlnaProtocols
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates the Now Playing output-device picker: live DLNA renderer observation, Spotify
 * Connect device discovery with remembered-device fallback, Chromecast rows, and device transfers.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class NowPlayingDevicesController(
    private val scope: CoroutineScope,
    private val playbackManager: PlaybackManager,
    private val repository: YoinRepository,
    private val castManager: CastManager,
    private val dlnaManager: DlnaManager?,
    private val spotifyDeviceMemory: SpotifyDeviceMemory,
    private val clock: () -> Long,
) {

    private val _devicesState = MutableStateFlow(DevicesSheetState())
    val devicesState: StateFlow<DevicesSheetState> = _devicesState.asStateFlow()

    /** Observes live DLNA discovery and connection updates for Subsonic playback. */
    fun startObservingDlna() {
        val manager = dlnaManager ?: return
        scope.launch {
            combine(manager.devices, manager.connectedDevice, manager.error) { devices, selected, error ->
                Triple(devices, selected, error)
            }.collect { (devices, selected, error) ->
                if (repository.currentProviderId() == MediaId.PROVIDER_SUBSONIC) {
                    _devicesState.update { previous ->
                        previous.copy(
                            providerId = MediaId.PROVIDER_SUBSONIC,
                            devices = mergeDevicesForStableRows(
                                previous.devices,
                                buildDevices(
                                    MediaId.PROVIDER_SUBSONIC,
                                    emptyList(),
                                    castManager.castState.value,
                                    devices,
                                    selected,
                                ),
                            ),
                            errorMessage = error?.asUiText(),
                        )
                    }
                }
            }
        }
    }

    /** Refreshes the output-device list for the active provider. */
    fun refreshDevices() {
        refreshDevices(showLoading = true)
    }

    private fun refreshDevices(showLoading: Boolean) {
        scope.launch {
            val providerId = repository.currentProviderId()
            val castState = castManager.castState.value
            val profileId = repository.currentProfileId()
            val current = _devicesState.value
            val currentDevices = current.devices.takeIf { current.providerId == providerId }.orEmpty()
            _devicesState.value = _devicesState.value.copy(
                providerId = providerId,
                devices = currentDevices.ifEmpty {
                    buildDevices(
                        providerId,
                        emptyList(),
                        castState,
                        dlnaManager?.devices?.value.orEmpty(),
                        dlnaManager?.connectedDevice?.value,
                    )
                },
                loading = showLoading,
                errorMessage = null,
            )
            runSuspendCatching {
                when (providerId) {
                    MediaId.PROVIDER_SPOTIFY -> {
                        val listed = repository.listSpotifyDevices()
                        if (profileId == null) {
                            listed
                        } else {
                            val remembered = mergeRememberedSpotifyDevices(
                                remembered = spotifyDeviceMemory.recall(profileId),
                                listed = listed,
                                nowMs = clock(),
                            )
                            spotifyDeviceMemory.remember(profileId, remembered)
                            withRememberedSpotifyDevices(listed, remembered)
                        }
                    }
                    MediaId.PROVIDER_SUBSONIC -> {
                        if (showLoading) dlnaManager?.discover()
                        emptyList()
                    }
                    else -> emptyList()
                }
            }.onSuccess { spotifyDevices ->
                if (repository.currentProfileId() != profileId) return@onSuccess
                val nextDevices = buildDevices(
                    providerId,
                    spotifyDevices,
                    castManager.castState.value,
                    dlnaManager?.devices?.value.orEmpty(),
                    dlnaManager?.connectedDevice?.value,
                )
                val latestDevices = _devicesState.value.devices
                    .takeIf { _devicesState.value.providerId == providerId }
                    .orEmpty()
                _devicesState.value = DevicesSheetState(
                    providerId = providerId,
                    devices = mergeDevicesForStableRows(
                        previous = latestDevices,
                        next = nextDevices,
                    ),
                    loading = false,
                    errorMessage = dlnaManager?.error?.value
                        ?.takeIf { providerId == MediaId.PROVIDER_SUBSONIC }?.asUiText(),
                )
            }.onFailure { error ->
                if (repository.currentProfileId() != profileId) return@onFailure
                val latestDevices = _devicesState.value.devices
                    .takeIf { _devicesState.value.providerId == providerId }
                    .orEmpty()
                _devicesState.value = DevicesSheetState(
                    providerId = providerId,
                    devices = latestDevices.ifEmpty { fallbackDevices(providerId, castState) },
                    loading = false,
                    // A 403 indicates an older token minted without user-read-playback-state.
                    errorMessage = if (error is SpotifyAuthException && error.code == 403) {
                        UiText.Res(R.string.np_msg_spotify_devices_permission)
                    } else {
                        userMessage(error.message, R.string.np_msg_couldnt_load_devices)
                    },
                )
            }
        }
    }

    private suspend fun transferTo(device: YoinDevice) {
        when (device) {
            is YoinDevice.SpotifyConnect ->
                repository.transferSpotifyPlayback(device.id)
            is YoinDevice.LocalPlayback -> playbackManager.transferFromDlna().getOrThrow()
            is YoinDevice.Dlna -> {
                val manager = requireNotNull(dlnaManager)
                val renderer = manager.devices.value.firstOrNull { it.id == device.id }
                    ?: manager.connectedDevice.value?.takeIf { it.id == device.id }
                    ?: throw IllegalStateException()
                playbackManager.transferToDlna(renderer).getOrThrow()
            }
            is YoinDevice.Chromecast -> Unit
        }
    }

    /** Transfers playback to [device], or launches Spotify's picker for Spotify-only speakers. */
    fun selectDevice(device: YoinDevice) {
        if (!device.isSelectable || _devicesState.value.busyDeviceId != null) return
        if (device is YoinDevice.SpotifyConnect && device.spotifyOnly) {
            if (!device.isActive) openSpotifyPicker()
            return
        }
        scope.launch {
            _devicesState.value = _devicesState.value.copy(busyDeviceId = device.id, errorMessage = null)
            // A speaker that doesn't answer within the handoff timeout fails the switch like any error,
            // so the row stops spinning and the sheet stays usable.
            val result = try {
                runSuspendCatching { transferTo(device) }
            } catch (timeout: TimeoutCancellationException) {
                Result.failure(timeout)
            }
            if (result.isSuccess) {
                // Optimistically mark the target device active while Spotify Connect converges.
                _devicesState.value = _devicesState.value.copy(
                    busyDeviceId = null,
                    devices = _devicesState.value.devices.map { row ->
                        when (row) {
                            is YoinDevice.SpotifyConnect ->
                                row.copy(isActive = row.id == device.id)
                            else -> row
                        }
                    },
                )
                if (device is YoinDevice.SpotifyConnect) {
                    playbackManager.refreshSpotifyDevice(afterMs = 1_500L)
                    delay(1_200)
                }
            } else {
                val remembered = device is YoinDevice.SpotifyConnect &&
                    _devicesState.value.devices.any { row ->
                        row.id == device.id && row.statusText == NpDeviceStatusRemembered
                    }
                _devicesState.value = _devicesState.value.copy(
                    busyDeviceId = null,
                    errorMessage = if (remembered) {
                        openSpotifyPicker()
                        UiText.Res(R.string.np_msg_spotify_device_asleep)
                    } else {
                        dlnaManager?.error?.value
                            ?.takeIf { device is YoinDevice.Dlna || device is YoinDevice.LocalPlayback }
                            ?.asUiText() ?: userMessage(
                            result.exceptionOrNull()?.message,
                            R.string.np_msg_couldnt_switch_devices,
                        )
                    },
                )
                return@launch
            }
            refreshDevices(showLoading = false)
        }
    }

    /** Opens Spotify's native device picker for speakers unreachable via the Web API. */
    private fun openSpotifyPicker() {
        if (!playbackManager.openSpotify()) {
            _devicesState.value = _devicesState.value.copy(
                errorMessage = UiText.Res(R.string.np_msg_spotify_open_failed),
            )
        }
    }
}

data class DevicesSheetState(
    val providerId: String? = null,
    val devices: List<YoinDevice> = emptyList(),
    val loading: Boolean = false,
    val busyDeviceId: String? = null,
    val errorMessage: UiText? = null,
)

/**
 * Keys stored on [YoinDevice.statusText] and resolved to localized copy by the devices sheet.
 * Each key must stay distinct so the sheet's lookup reaches every branch.
 */
internal const val NpDeviceStatusSwitchBack = "status:local-while-casting"
internal const val NpDeviceStatusConnected = "status:casting"
internal const val NpDeviceStatusUsePill = "status:cast-available"

internal fun buildDevices(
    providerId: String?,
    spotifyDevices: List<YoinDevice.SpotifyConnect>,
    castState: CastState,
    dlnaDevices: List<DlnaDevice> = emptyList(),
    selectedDlna: DlnaDevice? = null,
): List<YoinDevice> = when (providerId) {
    MediaId.PROVIDER_SPOTIFY -> spotifyDevices
    MediaId.PROVIDER_SUBSONIC -> buildList {
        addAll(
            fallbackDevices(providerId, castState).map { row ->
                if (row is YoinDevice.LocalPlayback && selectedDlna != null) {
                    row.copy(isActive = false, isSelectable = true, statusText = NpDeviceStatusSwitchBack)
                } else {
                    row
                }
            },
        )
        val renderers = (dlnaDevices + listOfNotNull(selectedDlna)).distinctBy(DlnaDevice::id)
        addAll(
            renderers.map { renderer ->
                YoinDevice.Dlna(
                    id = renderer.id,
                    name = renderer.name,
                    isActive = renderer.id == selectedDlna?.id,
                    statusText = if (renderer.id == selectedDlna?.id) {
                        NpDeviceStatusConnected
                    } else {
                        DeviceStatusDlnaProtocols
                    },
                )
            },
        )
    }
    else -> fallbackDevices(providerId, castState)
}

internal fun mergeDevicesForStableRows(
    previous: List<YoinDevice>,
    next: List<YoinDevice>,
): List<YoinDevice> {
    if (previous.isEmpty()) return next
    if (next.isEmpty()) return previous
    val nextById = next.associateBy(YoinDevice::id)
    val preserved = previous.mapNotNull { row -> nextById[row.id] }
    val newRows = next.filterNot { row -> previous.any { it.id == row.id } }
    return preserved + newRows
}

internal fun fallbackDevices(
    providerId: String?,
    castState: CastState,
): List<YoinDevice> = when (providerId) {
    MediaId.PROVIDER_SUBSONIC, MediaId.PROVIDER_LOCAL, null -> buildList {
        add(
            YoinDevice.LocalPlayback(
                isActive = castState !is CastState.Connected,
                isSelectable = false,
                statusText = if (castState is CastState.Connected) {
                    NpDeviceStatusSwitchBack
                } else {
                    null
                },
            ),
        )
        when (castState) {
            is CastState.Connected -> add(
                YoinDevice.Chromecast(
                    id = "cast-connected",
                    name = castState.deviceName,
                    isActive = true,
                    statusText = NpDeviceStatusConnected,
                ),
            )
            CastState.Available -> add(
                YoinDevice.Chromecast(
                    id = "cast-available",
                    name = "Chromecast",
                    isActive = false,
                    statusText = NpDeviceStatusUsePill,
                ),
            )
            CastState.NotAvailable -> Unit
        }
    }
    else -> emptyList()
}

internal fun DlnaError.asUiText(): UiText.Res = UiText.Res(
    when (this) {
        DlnaError.Discovery -> R.string.np_device_dlna_error_discovery
        DlnaError.Group -> R.string.np_device_dlna_error_group
        DlnaError.StopUnconfirmed -> R.string.np_device_dlna_error_stop
        DlnaError.Playback -> R.string.np_device_dlna_error_playback
    },
)
