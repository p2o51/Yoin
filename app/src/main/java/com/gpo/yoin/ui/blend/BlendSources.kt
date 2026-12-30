@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendBlockDetail
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.detail.AlbumSectionLabel
import com.gpo.yoin.ui.theme.withTabularFigures

/**
 * An account the Blend draws on. [here]: it is still on this device. [sharesMark]: another here has the same service,
 * so its mark alone doesn't tell them apart.
 */
@Immutable
internal data class BlendSource(
    val key: String,
    val provider: String,
    val label: String,
    val here: Boolean,
    val sharesMark: Boolean,
)

private val BlendBlockDetail.sourceKey: String get() = resolvedProfileId ?: accountKey ?: "$provider:$localProfileId"

/** The accounts of [blocks], in the order they come up. */
@Composable
internal fun rememberBlendSources(blocks: List<BlendBlockDetail>): List<BlendSource> {
    val accounts = remember(blocks) { blocks.distinctBy { it.sourceKey } }
    val here = accounts.filter { it.resolvedProfileId != null }
    return accounts.map { block ->
        BlendSource(
            key = block.sourceKey,
            provider = block.provider,
            label = providerBadgeLabel(block.provider, providerLabel(block.provider), block.accountDisplayName),
            here = block in here,
            sharesMark = here.count { it.provider == block.provider } > 1,
        )
    }
}

/** The account [block]'s row is marked with: none while every row would say the same. */
internal fun List<BlendSource>.markFor(block: BlendBlockDetail): BlendSource? =
    if (size < 2) null else firstOrNull { it.key == block.sourceKey }

/** The account's service, as small as the line it leads (it grows with the text) and in its colour: a note, not a badge. */
@Composable
internal fun BlendSourceMark(source: BlendSource, modifier: Modifier = Modifier) {
    Icon(
        imageVector = providerGlyph(source.provider),
        contentDescription = source.label,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.size(with(LocalDensity.current) { 12.sp.toDp() }).seamFade(),
    )
}

/** The hero's second column, in Owner's place: the accounts, and how fresh the linked playlists are ([synced]). */
@Composable
internal fun ColumnScope.BlendSourcesMeta(sources: List<BlendSource>, synced: String?) {
    AlbumSectionLabel(text = stringResource(R.string.blend_detail_sources))
    val here = sources.filter { it.here }.ifEmpty { sources }
    val names = if (here.size > MostSourcesNamed) {
        listOf(pluralStringResource(R.plurals.blend_source_count, here.size, here.size))
    } else {
        here.map { it.label }
    }
    names.forEach { name ->
        Text(
            text = name,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    synced?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** More accounts than this are counted, not named: the column is a line or two high beside Length. */
private const val MostSourcesNamed = 2
