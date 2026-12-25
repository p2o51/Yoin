package com.gpo.yoin.data.blend

import com.gpo.yoin.data.local.BlendBlockEntity
import com.gpo.yoin.data.local.BlendBlockTrackEntity
import com.gpo.yoin.data.local.BlendDao
import com.gpo.yoin.data.local.BlendEntity
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.isUnplayableAppleImport
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.util.runSuspendCatching
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Owns Yoin Blend persistence, cross-account profile resolution, block editing (reorder, hide,
 * unlink playlist to independent tracks), foreground playlist following, and playback queue
 * flattening. Never mutates any source platform playlist or switches `activeProfileId`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BlendRepository(
    private val dao: BlendDao,
    private val profiles: BlendProfiles,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    constructor(
        dao: BlendDao,
        profileManager: ProfileManager,
        accountKeyOf: suspend (Profile) -> String?,
    ) : this(
        dao = dao,
        profiles = ProfileManagerBlendProfiles(profileManager, accountKeyOf),
    )

    private val listStill = MutableStateFlow(false)

    /**
     * While [block] runs, whoever watches [observeBlends] keeps the list they have: a new Blend's page slides over
     * Library, which would re-sort under it.
     */
    suspend fun <T> keepingListStill(block: suspend () -> T): T {
        listStill.value = true
        return try {
            block()
        } finally {
            listStill.value = false
        }
    }

    fun observeBlends(): Flow<List<BlendSummary>> = flow {
        var known = false
        combine(storedBlends(), listStill) { list, still -> list.takeUnless { still && known } }
            .filterNotNull()
            .distinctUntilChanged()
            .collect {
                known = true
                emit(it)
            }
    }

    private fun storedBlends(): Flow<List<BlendSummary>> = combine(
        dao.observeAllBlends(),
        dao.observeAllBlocks(),
        dao.observeAllBlockTracks(),
        profiles.profiles,
    ) { blends, blocks, tracks, profileList ->
        Quad(blends, blocks, tracks, profileList)
    }.mapLatest { (blends, blocks, tracks, profileList) ->
        val resolver = buildProfileResolver(profileList)
        val blocksByBlend = blocks.groupBy { it.blendId }
        val tracksByBlock = tracks.groupBy { it.blockId }
        blends.map { blend ->
            val blendBlocks = blocksByBlend[blend.id].orEmpty().sortedBy { it.position }
            var totalTracks = 0
            val providers = linkedSetOf<String>()
            val covers = mutableListOf<BlendCoverRef>()
            blendBlocks.forEach { block ->
                providers += block.provider
                val resolved = resolver.resolve(block)
                val blockKind = BlendBlockKind.fromStorage(block.kind)
                if (blockKind == BlendBlockKind.TRACK) {
                    totalTracks += 1
                    CoverRef.fromStorageKey(block.coverArt)?.let { ref ->
                        covers += BlendCoverRef(block.provider, resolved?.id, ref)
                    }
                } else {
                    val visible = tracksByBlock[block.id].orEmpty().filterNot { it.isHidden }
                    totalTracks += visible.size
                    val blockCover = CoverRef.fromStorageKey(block.coverArt)
                        ?: visible.firstNotNullOfOrNull { CoverRef.fromStorageKey(it.coverArt) }
                    if (blockCover != null) {
                        covers += BlendCoverRef(block.provider, resolved?.id, blockCover)
                    }
                }
            }
            BlendSummary(
                id = blend.id,
                title = blend.title,
                blockCount = blendBlocks.size,
                trackCount = totalTracks,
                coverRefs = covers.distinctBy { it.provider to CoverRef.toStorageKey(it.coverRef) }.take(MAX_SUMMARY_COVERS),
                providers = providers,
                createdAt = blend.createdAt,
                updatedAt = blend.updatedAt,
                lastRefreshedAt = blend.lastRefreshedAt,
            )
        }
    }

    fun observeBlendDetail(blendId: String): Flow<BlendDetail?> = combine(
        dao.observeBlend(blendId),
        dao.observeBlocks(blendId),
        dao.observeBlockTracksForBlend(blendId),
        profiles.profiles,
    ) { blend, blocks, tracks, profileList ->
        Quad(blend, blocks, tracks, profileList)
    }.mapLatest { (blend, blocks, tracks, profileList) ->
        if (blend == null) return@mapLatest null
        val resolver = buildProfileResolver(profileList)
        assembleBlendDetail(blend, blocks, tracks, resolver)
    }

    suspend fun getBlendDetail(blendId: String): BlendDetail? {
        val blend = dao.getBlend(blendId) ?: return null
        val blocks = dao.getBlocks(blendId)
        val tracks = dao.getTracksForBlend(blendId)
        val resolver = buildProfileResolver(profiles.profiles.first())
        return assembleBlendDetail(blend, blocks, tracks, resolver)
    }

    suspend fun createBlend(title: String): BlendEntity {
        val trimmed = title.trim()
        require(trimmed.isNotEmpty()) { "Blend title must not be blank" }
        val now = clock()
        val entity = BlendEntity(
            id = newId(),
            title = trimmed,
            createdAt = now,
            updatedAt = now,
            lastRefreshedAt = 0L,
        )
        dao.insertBlend(entity)
        return entity
    }

    suspend fun renameBlend(blendId: String, title: String) {
        val trimmed = title.trim()
        require(trimmed.isNotEmpty()) { "Blend title must not be blank" }
        dao.updateBlendTitle(blendId, trimmed, updatedAt = clock())
    }

    suspend fun deleteBlend(blendId: String) {
        dao.deleteBlend(blendId)
    }

    suspend fun addTrackBlock(blendId: String, track: Track, profile: Profile): BlendAddResult {
        if (!BlendProviders.isSupported(profile.provider) || !BlendProviders.isSupported(track.id.provider)) {
            return BlendAddResult.UnsupportedProvider(
                if (!BlendProviders.isSupported(profile.provider)) profile.provider else track.id.provider,
            )
        }
        if (dao.getBlend(blendId) == null) return BlendAddResult.Failed("Blend not found")
        val now = clock()
        val accountKey = profiles.accountKey(profile)
        val nextPosition = (dao.getMaxBlockPosition(blendId) ?: -1) + 1
        val blockId = newId()
        val block = BlendBlockEntity(
            id = blockId,
            blendId = blendId,
            position = nextPosition,
            kind = BlendBlockEntity.KIND_TRACK,
            provider = profile.provider,
            accountKey = accountKey,
            localProfileId = profile.id,
            accountDisplayName = profile.displayName,
            sourceId = track.id.rawId,
            title = track.title.orEmpty(),
            subtitle = track.artist,
            artist = track.artist,
            album = track.album,
            albumId = track.albumId?.rawId,
            artistId = track.artistId?.rawId,
            coverArt = CoverRef.toStorageKey(track.coverArt),
            durationSec = track.durationSec,
            extrasJson = encodeExtras(track.extras),
            lastSyncedAt = now,
        )
        dao.insertTrackBlockAndTouch(block, updatedAt = now)
        return BlendAddResult.Added(blockId = blockId, trackCount = 1)
    }

    suspend fun addTrackBlock(blendId: String, track: Track, profileId: String): BlendAddResult {
        val profile = profiles.profiles.first().firstOrNull { it.id == profileId }
            ?: return BlendAddResult.Failed("Account not found")
        return addTrackBlock(blendId, track, profile)
    }

    /**
     * Adds a followed `PLAYLIST` block to [blendId], reading its tracks from [profile]'s source
     * without mutating the source playlist. Rejects unsupported providers (e.g. Spotify).
     */
    suspend fun addPlaylistBlock(blendId: String, playlist: Playlist, profile: Profile): BlendAddResult {
        if (!BlendProviders.isSupported(profile.provider) || !BlendProviders.isSupported(playlist.id.provider)) {
            return BlendAddResult.UnsupportedProvider(
                if (!BlendProviders.isSupported(profile.provider)) profile.provider else playlist.id.provider,
            )
        }
        if (dao.getBlend(blendId) == null) return BlendAddResult.Failed("Blend not found")
        val fetched = runSuspendCatching {
            profiles.withSource(profile.id) { source -> source.library().getPlaylistInFull(playlist.id) }
        }.getOrNull()
        val resolved = fetched ?: playlist.takeIf { it.tracks.isNotEmpty() }
            ?: return BlendAddResult.Failed("Couldn't load playlist tracks")
        if (resolved.tracksUnavailable) {
            return BlendAddResult.Failed("Playlist tracks are unavailable")
        }
        val now = clock()
        val accountKey = profiles.accountKey(profile)
        val nextPosition = (dao.getMaxBlockPosition(blendId) ?: -1) + 1
        val blockId = newId()
        val block = BlendBlockEntity(
            id = blockId,
            blendId = blendId,
            position = nextPosition,
            kind = BlendBlockEntity.KIND_PLAYLIST,
            provider = profile.provider,
            accountKey = accountKey,
            localProfileId = profile.id,
            accountDisplayName = profile.displayName,
            sourceId = resolved.id.rawId,
            title = resolved.name,
            subtitle = resolved.owner,
            artist = null,
            album = null,
            albumId = null,
            artistId = null,
            coverArt = CoverRef.toStorageKey(resolved.coverArt)
                ?: resolved.tracks.firstNotNullOfOrNull { CoverRef.toStorageKey(it.coverArt) },
            durationSec = resolved.durationSec,
            extrasJson = null,
            lastSyncedAt = now,
        )
        val trackRows = resolved.tracks.mapIndexed { index, track ->
            track.toBlockTrackEntity(id = newId(), blockId = blockId, position = index, isHidden = false)
        }
        dao.insertPlaylistBlockWithTracks(block, trackRows, updatedAt = now)
        return BlendAddResult.Added(blockId = blockId, trackCount = trackRows.size)
    }

    suspend fun addPlaylistBlock(blendId: String, playlist: Playlist, profileId: String): BlendAddResult {
        val profile = profiles.profiles.first().firstOrNull { it.id == profileId }
            ?: return BlendAddResult.Failed("Account not found")
        return addPlaylistBlock(blendId, playlist, profile)
    }

    suspend fun reorderBlocks(blendId: String, orderedBlockIds: List<String>) {
        dao.reorderBlocks(blendId, orderedBlockIds, updatedAt = clock())
    }

    suspend fun removeBlock(blendId: String, blockId: String) {
        dao.removeBlockAndCompact(blendId, blockId, updatedAt = clock())
    }

    /** Hides or unhides an individual track inside a followed `PLAYLIST` block for this Blend only. */
    suspend fun setPlaylistTrackHidden(blendId: String, trackRowId: String, hidden: Boolean) {
        dao.setTrackHidden(trackRowId, hidden)
        dao.updateBlendUpdatedAt(blendId, clock())
    }

    /**
     * Atomically splits a followed `PLAYLIST` block into independent `TRACK` blocks in its exact
     * position, keeping only non-hidden tracks in order and deleting the playlist block.
     * Returns the number of resulting single-track blocks.
     */
    suspend fun unlinkPlaylistBlock(blendId: String, blockId: String): Int {
        val block = dao.getBlock(blockId) ?: return 0
        if (block.blendId != blendId || BlendBlockKind.fromStorage(block.kind) != BlendBlockKind.PLAYLIST) {
            return 0
        }
        val visibleTracks = dao.getTracksForBlock(blockId).filterNot { it.isHidden }
        val now = clock()
        val replacements = visibleTracks.mapIndexed { offset, row ->
            BlendBlockEntity(
                id = newId(),
                blendId = blendId,
                position = block.position + offset,
                kind = BlendBlockEntity.KIND_TRACK,
                provider = block.provider,
                accountKey = block.accountKey,
                localProfileId = block.localProfileId,
                accountDisplayName = block.accountDisplayName,
                sourceId = row.sourceTrackId,
                title = row.title,
                subtitle = row.artist,
                artist = row.artist,
                album = row.album,
                albumId = row.albumId,
                artistId = row.artistId,
                coverArt = row.coverArt,
                durationSec = row.durationSec,
                extrasJson = row.extrasJson,
                lastSyncedAt = now,
            )
        }
        dao.unlinkPlaylistBlockToTracks(
            blendId = blendId,
            playlistBlockId = blockId,
            replacementBlocks = replacements,
            updatedAt = now,
        )
        return replacements.size
    }

    /** Pull-to-refresh for a single Blend: refreshes every available `PLAYLIST` block ignoring cooldown. */
    suspend fun refreshBlend(blendId: String): BlendRefreshSummary {
        val blocks = dao.getPlaylistBlocksForBlend(blendId)
        val summary = refreshPlaylistBlocks(blocks, enforceCooldown = false, intervalMs = 0L)
        if (blocks.isNotEmpty() && summary.updated > 0) {
            dao.updateBlendRefreshedAt(blendId, clock())
        }
        return summary
    }

    /**
     * Foreground follower pass: refreshes due `PLAYLIST` blocks (older than [intervalMs]) grouped
     * by resolved source profile using `withSource`, preserving `isHidden` by `sourceTrackId`.
     */
    suspend fun followDue(intervalMs: Long = FOLLOW_INTERVAL_MS): BlendRefreshSummary {
        val allPlaylistBlocks = dao.getAllPlaylistBlocks()
        return refreshPlaylistBlocks(allPlaylistBlocks, enforceCooldown = true, intervalMs = intervalMs)
    }

    /** Returns the ordered, flattened playable queue for [blendId], skipping hidden and unavailable entries. */
    suspend fun getPlayableQueue(blendId: String): List<BlendQueueEntry> =
        getBlendDetail(blendId)?.let(::flattenPlayableQueue).orEmpty()

    /** Flattens a resolved [BlendDetail] into sequential playback entries, skipping hidden/unavailable rows. */
    fun flattenPlayableQueue(detail: BlendDetail): List<BlendQueueEntry> = buildList {
        detail.blocks.forEach { block ->
            val profileId = block.resolvedProfileId
            if (!block.isAvailable || profileId == null) return@forEach
            when (block.kind) {
                BlendBlockKind.TRACK -> {
                    val track = block.track ?: return@forEach
                    if (track.isUnplayableAppleImport) return@forEach
                    add(
                        BlendQueueEntry(
                            entryId = "blend:${block.id}",
                            blendId = detail.id,
                            blockId = block.id,
                            profileId = profileId,
                            provider = block.provider,
                            accountDisplayName = block.accountDisplayName,
                            track = track,
                        ),
                    )
                }

                BlendBlockKind.PLAYLIST -> {
                    block.tracks.forEach { item ->
                        if (!item.isPlayable || item.track.isUnplayableAppleImport) return@forEach
                        add(
                            BlendQueueEntry(
                                entryId = "blend:${block.id}:${item.id}",
                                blendId = detail.id,
                                blockId = block.id,
                                profileId = profileId,
                                provider = block.provider,
                                accountDisplayName = block.accountDisplayName,
                                track = item.track,
                            ),
                        )
                    }
                }
            }
        }
    }

    private suspend fun refreshPlaylistBlocks(
        blocks: List<BlendBlockEntity>,
        enforceCooldown: Boolean,
        intervalMs: Long,
    ): BlendRefreshSummary {
        if (blocks.isEmpty()) return BlendRefreshSummary(checked = 0, updated = 0, skipped = 0)
        val now = clock()
        val resolver = buildProfileResolver(profiles.profiles.first())
        val due = blocks.filter { block ->
            !enforceCooldown || now - block.lastSyncedAt >= intervalMs
        }
        if (due.isEmpty()) return BlendRefreshSummary(checked = 0, updated = 0, skipped = 0)

        var updated = 0
        var skipped = 0
        val touchedBlendIds = linkedSetOf<String>()

        val resolvable = mutableListOf<Pair<Profile, BlendBlockEntity>>()
        due.forEach { block ->
            val profile = resolver.resolve(block)
            if (profile == null || !BlendProviders.isSupported(block.provider)) {
                skipped++
            } else {
                resolvable += profile to block
            }
        }

        resolvable.groupBy { it.first.id }.forEach { (profileId, pairs) ->
            val profile = pairs.first().first
            val accountKey = resolver.accountKeyOf(profile.id)
            val outcome = runSuspendCatching {
                profiles.withSource(profileId) { source ->
                    var profileUpdated = 0
                    var profileSkipped = 0
                    pairs.forEach { (_, block) ->
                        val playlistId = MediaId(block.provider, MediaId.storedRawId(block.provider, block.sourceId))
                        val fetched = runSuspendCatching { source.library().getPlaylistInFull(playlistId) }.getOrNull()
                        if (fetched == null || fetched.tracksUnavailable) {
                            profileSkipped++
                        } else {
                            val syncedAt = clock()
                            val newTracks = fetched.tracks.mapIndexed { index, track ->
                                track.toBlockTrackEntity(
                                    id = newId(),
                                    blockId = block.id,
                                    position = index,
                                    isHidden = false,
                                )
                            }
                            dao.replacePlaylistBlockTracksPreservingHidden(
                                blockId = block.id,
                                newTracks = newTracks,
                                title = fetched.name,
                                subtitle = fetched.owner,
                                coverArt = CoverRef.toStorageKey(fetched.coverArt)
                                    ?: fetched.tracks.firstNotNullOfOrNull { CoverRef.toStorageKey(it.coverArt) }
                                    ?: block.coverArt,
                                lastSyncedAt = syncedAt,
                                localProfileId = profile.id,
                                accountKey = accountKey ?: block.accountKey,
                                accountDisplayName = profile.displayName,
                            )
                            touchedBlendIds += block.blendId
                            profileUpdated++
                        }
                    }
                    profileUpdated to profileSkipped
                }
            }.getOrNull()

            if (outcome == null) {
                skipped += pairs.size
            } else {
                updated += outcome.first
                skipped += outcome.second
            }
        }

        val refreshedAt = clock()
        touchedBlendIds.forEach { blendId ->
            dao.updateBlendRefreshedAt(blendId, refreshedAt)
        }
        return BlendRefreshSummary(checked = due.size, updated = updated, skipped = skipped)
    }

    private fun assembleBlendDetail(
        blend: BlendEntity,
        blocks: List<BlendBlockEntity>,
        tracks: List<BlendBlockTrackEntity>,
        resolver: ProfileResolver,
    ): BlendDetail {
        val tracksByBlock = tracks.groupBy { it.blockId }
        val blockDetails = blocks.sortedBy { it.position }.map { block ->
            val kind = BlendBlockKind.fromStorage(block.kind)
            val resolvedProfile = resolver.resolve(block)
            val unavailableReason = when {
                !BlendProviders.isSupported(block.provider) -> BlendUnavailableReason.UNSUPPORTED_PROVIDER
                resolvedProfile == null -> BlendUnavailableReason.PROFILE_MISSING
                else -> null
            }
            val displayName = resolvedProfile?.displayName ?: block.accountDisplayName
            val trackItems = if (kind == BlendBlockKind.PLAYLIST) {
                tracksByBlock[block.id].orEmpty().sortedBy { it.position }.map { row ->
                    BlendTrackItem(
                        id = row.id,
                        blockId = block.id,
                        position = row.position,
                        track = row.toTrack(block.provider),
                        isHidden = row.isHidden,
                        resolvedProfileId = resolvedProfile?.id,
                        provider = block.provider,
                        accountDisplayName = displayName,
                        unavailableReason = unavailableReason,
                    )
                }
            } else {
                emptyList()
            }
            val singleTrack = if (kind == BlendBlockKind.TRACK) block.toSingleTrack() else null
            BlendBlockDetail(
                id = block.id,
                blendId = block.blendId,
                position = block.position,
                kind = kind,
                provider = block.provider,
                accountKey = block.accountKey,
                localProfileId = block.localProfileId,
                resolvedProfileId = resolvedProfile?.id,
                accountDisplayName = displayName,
                sourceId = block.sourceId,
                title = block.title,
                subtitle = block.subtitle,
                coverArt = CoverRef.fromStorageKey(block.coverArt),
                durationSec = block.durationSec,
                track = singleTrack,
                tracks = trackItems,
                lastSyncedAt = block.lastSyncedAt,
                unavailableReason = unavailableReason,
            )
        }
        return BlendDetail(
            id = blend.id,
            title = blend.title,
            blocks = blockDetails,
            createdAt = blend.createdAt,
            updatedAt = blend.updatedAt,
            lastRefreshedAt = blend.lastRefreshedAt,
        )
    }

    private suspend fun buildProfileResolver(profileList: List<Profile>): ProfileResolver {
        val accountKeys = HashMap<String, String?>(profileList.size)
        profileList.forEach { profile ->
            accountKeys[profile.id] = profiles.accountKey(profile)
        }
        return ProfileResolver(profileList, accountKeys)
    }

    private class ProfileResolver(
        private val profiles: List<Profile>,
        private val accountKeys: Map<String, String?>,
    ) {
        private val byId = profiles.associateBy { it.id }

        fun accountKeyOf(profileId: String): String? = accountKeys[profileId]

        fun resolve(block: BlendBlockEntity): Profile? {
            byId[block.localProfileId]?.takeIf { it.provider == block.provider }?.let { return it }
            val key = block.accountKey?.takeIf { it.isNotBlank() } ?: return null
            return profiles.firstOrNull { profile ->
                profile.provider == block.provider && accountKeys[profile.id] == key
            }
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    companion object {
        /** Foreground playlist refresh cooldown (6 hours), matching PlaylistBackupService. */
        const val FOLLOW_INTERVAL_MS: Long = 6 * 60 * 60 * 1000L
        private const val MAX_SUMMARY_COVERS = 4

        private val json = Json { ignoreUnknownKeys = true }
        private val mapSerializer = MapSerializer(String.serializer(), String.serializer())

        internal fun encodeExtras(extras: Map<String, String>): String? =
            extras.takeIf { it.isNotEmpty() }?.let { json.encodeToString(mapSerializer, it) }

        internal fun decodeExtras(raw: String?): Map<String, String> =
            raw?.takeIf { it.isNotBlank() }
                ?.let { runCatching { json.decodeFromString(mapSerializer, it) }.getOrNull() }
                .orEmpty()
    }
}

private fun Track.toBlockTrackEntity(
    id: String,
    blockId: String,
    position: Int,
    isHidden: Boolean,
): BlendBlockTrackEntity = BlendBlockTrackEntity(
    id = id,
    blockId = blockId,
    position = position,
    sourceTrackId = this.id.rawId,
    title = title.orEmpty(),
    artist = artist.orEmpty(),
    album = album,
    albumId = albumId?.rawId,
    artistId = artistId?.rawId,
    coverArt = CoverRef.toStorageKey(coverArt),
    durationSec = durationSec,
    extrasJson = BlendRepository.encodeExtras(extras),
    isHidden = isHidden,
)

private fun BlendBlockEntity.toSingleTrack(): Track = Track(
    id = MediaId(provider, MediaId.storedRawId(provider, sourceId)),
    title = title,
    artist = artist,
    artistId = artistId?.takeIf { it.isNotBlank() }?.let { MediaId(provider, MediaId.storedRawId(provider, it)) },
    album = album,
    albumId = albumId?.takeIf { it.isNotBlank() }?.let { MediaId(provider, MediaId.storedRawId(provider, it)) },
    coverArt = CoverRef.fromStorageKey(coverArt),
    durationSec = durationSec,
    trackNumber = null,
    year = null,
    genre = null,
    userRating = null,
    extras = BlendRepository.decodeExtras(extrasJson),
)

private fun BlendBlockTrackEntity.toTrack(provider: String): Track = Track(
    id = MediaId(provider, MediaId.storedRawId(provider, sourceTrackId)),
    title = title,
    artist = artist,
    artistId = artistId?.takeIf { it.isNotBlank() }?.let { MediaId(provider, MediaId.storedRawId(provider, it)) },
    album = album,
    albumId = albumId?.takeIf { it.isNotBlank() }?.let { MediaId(provider, MediaId.storedRawId(provider, it)) },
    coverArt = CoverRef.fromStorageKey(coverArt),
    durationSec = durationSec,
    trackNumber = null,
    year = null,
    genre = null,
    userRating = null,
    extras = BlendRepository.decodeExtras(extrasJson),
)
