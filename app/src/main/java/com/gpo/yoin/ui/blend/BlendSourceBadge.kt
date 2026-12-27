@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendProviders
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.settings.ServiceMarks
import com.gpo.yoin.ui.settings.serviceIdentity
import com.gpo.yoin.ui.settings.tone

/** True only when Labs Blend is turned on AND the item belongs to a supported Blend provider. */
fun canAddToBlend(blendLabsEnabled: Boolean, provider: String?): Boolean =
    blendLabsEnabled && provider != null && BlendProviders.isSupported(provider)

internal fun providerGlyph(provider: String): ImageVector = when (provider) {
    MediaId.PROVIDER_APPLE_MUSIC -> ServiceMarks.AppleMusic
    MediaId.PROVIDER_SPOTIFY -> ServiceMarks.Spotify
    MediaId.PROVIDER_SUBSONIC -> YoinSymbols.Cloud
    MediaId.PROVIDER_PLEX -> ServiceMarks.Plex
    else -> YoinSymbols.MusicNote
}

@Composable
internal fun providerLabel(provider: String): String = when (provider) {
    MediaId.PROVIDER_APPLE_MUSIC -> stringResource(R.string.blend_provider_apple_music)
    MediaId.PROVIDER_SUBSONIC -> stringResource(R.string.blend_provider_subsonic)
    MediaId.PROVIDER_SPOTIFY -> stringResource(R.string.blend_provider_spotify)
    MediaId.PROVIDER_PLEX -> stringResource(R.string.settings_service_name_plex)
    else -> provider
}

internal fun providerBadgeLabel(
    provider: String,
    providerDisplayName: String,
    accountDisplayName: String?,
): String {
    val cleanAccount = accountDisplayName?.trim().orEmpty()
    if (cleanAccount.isEmpty()) return providerDisplayName
    if (provider == MediaId.PROVIDER_APPLE_MUSIC &&
        cleanAccount.equals(providerDisplayName, ignoreCase = true)
    ) {
        return providerDisplayName
    }
    if (cleanAccount.contains(providerDisplayName, ignoreCase = true)) {
        return cleanAccount
    }
    return if (provider == MediaId.PROVIDER_SUBSONIC) {
        cleanAccount
    } else {
        providerDisplayName
    }
}

/**
 * Lightweight flat tonal source badge showing a provider's glyph and concise label
 * (e.g. Apple Music, or Navidrome / account name). Zero elevation, no drop shadow.
 */
@Composable
internal fun BlendSourceBadge(
    provider: String,
    accountDisplayName: String? = null,
    muted: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val baseLabel = providerLabel(provider)
    val label = providerBadgeLabel(provider, baseLabel, accountDisplayName)
    val scheme = MaterialTheme.colorScheme
    val providerKind = ProviderKind.fromKey(provider)
    val tone = providerKind?.serviceIdentity?.hue?.tone()
    val containerColor = when {
        muted -> scheme.surfaceContainerHigh
        tone != null -> tone.iconContainer.copy(alpha = 0.72f)
        else -> scheme.surfaceContainerHigh
    }
    val contentColor = when {
        muted -> scheme.onSurfaceVariant.copy(alpha = 0.65f)
        tone != null -> tone.iconContent
        else -> scheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(percent = 50),
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = providerGlyph(provider),
                contentDescription = null,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Formats [lastRefreshedAt] relative to [nowMs]; returns null when never refreshed (`<= 0L`). */
internal fun formatBlendRefreshedLabel(
    lastRefreshedAt: Long,
    nowMs: Long,
    resources: Resources,
): String? {
    if (lastRefreshedAt <= 0L) return null
    val elapsedMs = (nowMs - lastRefreshedAt).coerceAtLeast(0L)
    val minutes = elapsedMs / 60_000L
    val hours = minutes / 60L
    val days = hours / 24L
    return when {
        minutes < 1L -> resources.getString(R.string.blend_refreshed_just_now)
        hours < 1L -> resources.getString(R.string.blend_refreshed_minutes_ago, minutes.toInt())
        days < 1L -> resources.getString(R.string.blend_refreshed_hours_ago, hours.toInt())
        else -> resources.getString(R.string.blend_refreshed_days_ago, days.toInt())
    }
}
