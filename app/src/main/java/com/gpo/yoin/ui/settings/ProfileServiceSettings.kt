@file:Suppress("ktlint:standard:function-naming")

package com.gpo.yoin.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.player.ReplayGainPreference
import com.gpo.yoin.player.StreamQualityPreference
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.settings.sync.MemoriesTransferActivity
import com.gpo.yoin.ui.settings.sync.TransferArgs
import kotlinx.coroutines.flow.map

/**
 * The service's own playback and storage settings — streaming quality, volume
 * leveling, downloads — at the bottom of an account's page (owner: they belong
 * to the profile, not to global Settings). Only what the service supports; the
 * rows open the same pages Settings used to. Downloads lists and removes the
 * account in use's songs, so its row shows only on that account's page.
 */
@Composable
internal fun ProfileServiceSettings(providerKey: String, profileId: String?) {
    val context = LocalContext.current
    val container = (context.applicationContext as YoinApplication).container
    val activeProfileId by container.profileManager.activeProfileId.collectAsState()
    val capabilities = ServiceFeatureCatalog.forProvider(providerKey).capabilities
    val streamQuality = Capability.STREAM_QUALITY in capabilities
    val volumeLeveling = Capability.REPLAY_GAIN in capabilities
    val downloads = Capability.OFFLINE_DOWNLOAD in capabilities && profileId != null && profileId == activeProfileId
    // 转移 Memories: copy this account's notes, ratings and reviews into another one. With one Spotify account beside
    // it, an Apple Music account's page offers the way people come: from there into this one.
    if (profileId != null) {
        val spotify by remember(container) {
            container.profileManager.profiles.map { all -> all.filter { it.provider == MediaId.PROVIDER_SPOTIFY }.singleOrNull()?.id }
        }.collectAsState(null)
        val from = spotify?.takeIf { providerKey == MediaId.PROVIDER_APPLE_MUSIC }
        TransferMemoriesRow(
            fromSpotify = from != null,
            onClick = {
                val args = if (from != null) {
                    TransferArgs(sourceProfileId = from, targetProfileId = profileId)
                } else {
                    TransferArgs(sourceProfileId = profileId)
                }
                context.startActivity(MemoriesTransferActivity.intent(context, args))
            },
        )
    }
    if (!streamQuality && !volumeLeveling && !downloads) return
    val open: (SettingsFeature) -> Unit = { feature ->
        context.startActivity(SettingsFeatureActivity.intent(context, feature))
    }
    if (streamQuality || volumeLeveling) {
        SettingsGroup(title = stringResource(R.string.settings_section_playback)) {
            if (streamQuality) {
                item(key = SettingsFeature.StreamQuality) {
                    val settings by StreamQualityPreference.observe(context).collectAsState()
                    SettingsItem(
                        icon = YoinSymbols.Equalizer,
                        title = stringResource(R.string.settings_stream_quality_title),
                        summary = stringResource(
                            R.string.settings_stream_quality_summary,
                            streamQualityLabel(settings.wifi),
                            streamQualityLabel(settings.mobile),
                        ),
                        onClick = { open(SettingsFeature.StreamQuality) },
                    )
                }
            }
            if (volumeLeveling) {
                item(key = SettingsFeature.VolumeLeveling) {
                    val settings by ReplayGainPreference.observe(context).collectAsState()
                    SettingsItem(
                        icon = YoinSymbols.VolumeUp,
                        title = stringResource(R.string.settings_volume_leveling_title),
                        summary = replayGainModeLabel(settings.mode),
                        onClick = { open(SettingsFeature.VolumeLeveling) },
                    )
                }
            }
        }
    }
    if (downloads) {
        SettingsGroup(title = stringResource(R.string.settings_section_storage)) {
            item(key = SettingsFeature.Downloads) {
                val offline = container.offlineDownloads
                SettingsItem(
                    icon = YoinSymbols.Download,
                    title = stringResource(R.string.settings_downloads_title),
                    summary = downloadsSummary(offline),
                    summaryDetail = downloadsSummaryDetail(offline),
                    onClick = { open(SettingsFeature.Downloads) },
                )
            }
        }
    }
}

/** 转移 Memories on an account's page; [fromSpotify]: it says from where. */
@Composable
internal fun TransferMemoriesRow(fromSpotify: Boolean, onClick: () -> Unit) {
    val spotify = stringResource(R.string.settings_service_name_spotify)
    SettingsGroup(title = stringResource(R.string.settings_section_memories)) {
        item(key = "transferMemories") {
            SettingsItem(
                icon = YoinSymbols.Forward,
                title = if (fromSpotify) stringResource(R.string.settings_xfer_from_service, spotify) else stringResource(R.string.settings_xfer_title),
                summary = stringResource(if (fromSpotify) R.string.settings_xfer_from_service_summary else R.string.settings_xfer_summary),
                onClick = onClick,
            )
        }
    }
}
