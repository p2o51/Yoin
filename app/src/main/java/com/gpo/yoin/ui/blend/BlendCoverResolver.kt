@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.blend.BlendCoverRef
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.LetterCoverFace
import com.gpo.yoin.ui.component.rememberLetterCoverColors
import com.gpo.yoin.ui.settings.monogramOf
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.util.runSuspendCatching
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves cover artwork URLs across source profiles without switching `activeProfileId`.
 * Direct [CoverRef.Url] references resolve synchronously with zero I/O; source-relative
 * Subsonic/Navidrome covers borrow the owning profile's source and cache the resolved URL.
 */
@Stable
class BlendCoverResolver(
    private val resolveFromProfile: suspend (profileId: String, ref: CoverRef, size: Int) -> String?,
) {
    constructor(profileManager: ProfileManager) : this(
        resolveFromProfile = { profileId, ref, size ->
            profileManager.withSourceFor(profileId) { source ->
                source.resolveCoverUrl(ref, size)
            }
        },
    )

    private val cache = ConcurrentHashMap<String, String>()

    fun peek(profileId: String?, ref: CoverRef?, size: Int = CoverSizes.rowPx): String? {
        if (ref == null) return null
        if (ref is CoverRef.Url) return ref.url
        val pid = profileId ?: return null
        return cache[cacheKey(pid, ref, size)]
    }

    suspend fun resolve(profileId: String?, ref: CoverRef?, size: Int = CoverSizes.rowPx): String? {
        if (ref == null) return null
        if (ref is CoverRef.Url) return ref.url
        val pid = profileId ?: return null
        val key = cacheKey(pid, ref, size)
        cache[key]?.let { return it }
        val resolved = runSuspendCatching { resolveFromProfile(pid, ref, size) }.getOrNull()
        if (!resolved.isNullOrBlank()) {
            cache[key] = resolved
        }
        return resolved
    }

    private fun cacheKey(profileId: String, ref: CoverRef, size: Int): String =
        "$profileId|${CoverRef.toStorageKey(ref)}|$size"

    companion object {
        val DirectOnly = BlendCoverResolver { _, ref, _ -> (ref as? CoverRef.Url)?.url }
    }
}

@Composable
internal fun rememberBlendCoverUrl(
    resolver: BlendCoverResolver,
    profileId: String?,
    coverRef: CoverRef?,
    size: Int = CoverSizes.rowPx,
): String? {
    val cached = resolver.peek(profileId, coverRef, size)
    val resolved by produceState(initialValue = cached, key1 = resolver, key2 = profileId, key3 = coverRef) {
        value = cached ?: resolver.resolve(profileId, coverRef, size)
    }
    return resolved
}

/**
 * Flat Material cover artwork for a Blend summary or detail header: 2×2 collage when 2–4 distinct
 * covers are present, single cover for 1, or a tonal Yoin Blend wave mark when empty. [size] unspecified: [modifier]'s.
 */
@Composable
internal fun BlendCoverCollage(
    coverRefs: List<BlendCoverRef>,
    resolver: BlendCoverResolver,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = if (size >= 100.dp) YoinArtworkShapes.Cover else YoinArtworkShapes.Thumb,
    requestSizePx: Int = if (size >= 100.dp) CoverSizes.heroPx else CoverSizes.rowPx,
    // The Blend's title: with no covers yet, its letter cover (LetterCover.kt), the one the 新建 sheet showed.
    title: String? = null,
    // One decode size for covers whose size moves (Library's grid ↔ list); null: the size they lay out at.
    decodeSizePx: Int? = null,
) {
    val slots = coverRefs.take(4)
    when {
        slots.isEmpty() && title != null -> {
            val colors = rememberLetterCoverColors(title)
            LetterCoverFace(
                letter = remember(title) { monogramOf(title) },
                face = colors.face,
                ink = colors.ink,
                glyph = YoinSymbols.Waves,
                modifier = modifier.size(size).clip(shape),
            )
        }

        slots.isEmpty() -> {
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = YoinSymbols.Waves,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(size * 0.42f),
                )
            }
        }

        slots.size < 4 -> {
            val first = slots.first()
            val url = rememberBlendCoverUrl(resolver, first.profileId, first.coverRef, requestSizePx)
            ExpressiveMediaArtwork(
                model = url,
                contentDescription = null,
                modifier = modifier.size(size),
                shape = shape,
                fallbackIcon = YoinSymbols.Waves,
                tonalElevation = 0.dp,
                requestSizePx = decodeSizePx,
            )
        }

        else -> {
            val urls = slots.map { slot ->
                rememberBlendCoverUrl(resolver, slot.profileId, slot.coverRef, requestSizePx)
            }
            Column(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    CollageTile(urls[0], decodeSizePx, Modifier.weight(1f).fillMaxHeight())
                    CollageTile(urls[1], decodeSizePx, Modifier.weight(1f).fillMaxHeight())
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    CollageTile(urls[2], decodeSizePx, Modifier.weight(1f).fillMaxHeight())
                    CollageTile(urls[3], decodeSizePx, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun CollageTile(url: String?, decodeSizePx: Int?, modifier: Modifier = Modifier) {
    ExpressiveMediaArtwork(
        model = url,
        contentDescription = null,
        modifier = modifier.fillMaxSize(),
        shape = androidx.compose.ui.graphics.RectangleShape,
        fallbackIcon = YoinSymbols.MusicNote,
        tonalElevation = 0.dp,
        requestSizePx = decodeSizePx,
    )
}
