package com.gpo.yoin.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BlendDao {

    @Query("SELECT * FROM blends ORDER BY updatedAt DESC, createdAt DESC")
    fun observeAllBlends(): Flow<List<BlendEntity>>

    @Query("SELECT * FROM blends WHERE id = :blendId")
    fun observeBlend(blendId: String): Flow<BlendEntity?>

    @Query("SELECT * FROM blends ORDER BY updatedAt DESC, createdAt DESC")
    suspend fun getAllBlends(): List<BlendEntity>

    @Query("SELECT * FROM blends WHERE id = :blendId")
    suspend fun getBlend(blendId: String): BlendEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlend(blend: BlendEntity)

    @Query("UPDATE blends SET title = :title, updatedAt = :updatedAt WHERE id = :blendId")
    suspend fun updateBlendTitle(blendId: String, title: String, updatedAt: Long)

    @Query("UPDATE blends SET updatedAt = :updatedAt WHERE id = :blendId")
    suspend fun updateBlendUpdatedAt(blendId: String, updatedAt: Long)

    @Query("UPDATE blends SET lastRefreshedAt = :lastRefreshedAt WHERE id = :blendId")
    suspend fun updateBlendRefreshedAt(blendId: String, lastRefreshedAt: Long)

    @Query("DELETE FROM blends WHERE id = :blendId")
    suspend fun deleteBlend(blendId: String)

    @Query("SELECT * FROM blend_blocks ORDER BY blendId ASC, position ASC")
    fun observeAllBlocks(): Flow<List<BlendBlockEntity>>

    @Query("SELECT * FROM blend_blocks WHERE blendId = :blendId ORDER BY position ASC")
    fun observeBlocks(blendId: String): Flow<List<BlendBlockEntity>>

    @Query("SELECT * FROM blend_blocks WHERE blendId = :blendId ORDER BY position ASC")
    suspend fun getBlocks(blendId: String): List<BlendBlockEntity>

    @Query("SELECT * FROM blend_blocks WHERE id = :blockId")
    suspend fun getBlock(blockId: String): BlendBlockEntity?

    @Query("SELECT * FROM blend_blocks WHERE kind = 'PLAYLIST'")
    suspend fun getAllPlaylistBlocks(): List<BlendBlockEntity>

    @Query("SELECT * FROM blend_blocks WHERE blendId = :blendId AND kind = 'PLAYLIST' ORDER BY position ASC")
    suspend fun getPlaylistBlocksForBlend(blendId: String): List<BlendBlockEntity>

    @Query("SELECT MAX(position) FROM blend_blocks WHERE blendId = :blendId")
    suspend fun getMaxBlockPosition(blendId: String): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlock(block: BlendBlockEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlocks(blocks: List<BlendBlockEntity>)

    @Update
    suspend fun updateBlock(block: BlendBlockEntity)

    @Query("UPDATE blend_blocks SET position = :position WHERE id = :blockId")
    suspend fun updateBlockPosition(blockId: String, position: Int)

    @Query(
        """
        UPDATE blend_blocks
        SET title = :title,
            subtitle = :subtitle,
            coverArt = :coverArt,
            lastSyncedAt = :lastSyncedAt,
            localProfileId = :localProfileId,
            accountKey = :accountKey,
            accountDisplayName = :accountDisplayName
        WHERE id = :blockId
        """,
    )
    suspend fun updatePlaylistBlockMetadata(
        blockId: String,
        title: String,
        subtitle: String?,
        coverArt: String?,
        lastSyncedAt: Long,
        localProfileId: String,
        accountKey: String?,
        accountDisplayName: String,
    )

    @Query("DELETE FROM blend_blocks WHERE id = :blockId")
    suspend fun deleteBlock(blockId: String)

    @Query("SELECT * FROM blend_block_tracks ORDER BY blockId ASC, position ASC")
    fun observeAllBlockTracks(): Flow<List<BlendBlockTrackEntity>>

    @Query(
        """
        SELECT t.* FROM blend_block_tracks t
        INNER JOIN blend_blocks b ON t.blockId = b.id
        WHERE b.blendId = :blendId
        ORDER BY b.position ASC, t.position ASC
        """,
    )
    fun observeBlockTracksForBlend(blendId: String): Flow<List<BlendBlockTrackEntity>>

    @Query("SELECT * FROM blend_block_tracks WHERE blockId = :blockId ORDER BY position ASC")
    suspend fun getTracksForBlock(blockId: String): List<BlendBlockTrackEntity>

    @Query(
        """
        SELECT t.* FROM blend_block_tracks t
        INNER JOIN blend_blocks b ON t.blockId = b.id
        WHERE b.blendId = :blendId
        ORDER BY b.position ASC, t.position ASC
        """,
    )
    suspend fun getTracksForBlend(blendId: String): List<BlendBlockTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlockTracks(tracks: List<BlendBlockTrackEntity>)

    @Query("DELETE FROM blend_block_tracks WHERE blockId = :blockId")
    suspend fun deleteTracksForBlock(blockId: String)

    @Query("UPDATE blend_block_tracks SET isHidden = :isHidden WHERE id = :trackRowId")
    suspend fun setTrackHidden(trackRowId: String, isHidden: Boolean)

    @Transaction
    suspend fun insertTrackBlockAndTouch(block: BlendBlockEntity, updatedAt: Long) {
        insertBlock(block)
        updateBlendUpdatedAt(block.blendId, updatedAt)
    }

    @Transaction
    suspend fun insertPlaylistBlockWithTracks(
        block: BlendBlockEntity,
        tracks: List<BlendBlockTrackEntity>,
        updatedAt: Long,
    ) {
        insertBlock(block)
        if (tracks.isNotEmpty()) insertBlockTracks(tracks)
        updateBlendUpdatedAt(block.blendId, updatedAt)
    }

    @Transaction
    suspend fun reorderBlocks(blendId: String, orderedBlockIds: List<String>, updatedAt: Long) {
        val existing = getBlocks(blendId)
        val existingById = existing.associateBy { it.id }
        val finalOrder = buildList {
            orderedBlockIds.forEach { id -> if (id in existingById && id !in this) add(id) }
            existing.forEach { block -> if (block.id !in this) add(block.id) }
        }
        finalOrder.forEachIndexed { index, blockId ->
            updateBlockPosition(blockId, index)
        }
        updateBlendUpdatedAt(blendId, updatedAt)
    }

    @Transaction
    suspend fun removeBlockAndCompact(blendId: String, blockId: String, updatedAt: Long) {
        deleteBlock(blockId)
        val remaining = getBlocks(blendId)
        remaining.forEachIndexed { index, block ->
            if (block.position != index) updateBlockPosition(block.id, index)
        }
        updateBlendUpdatedAt(blendId, updatedAt)
    }

    /**
     * Replaces a followed playlist block's track snapshot atomically while preserving every
     * previously hidden track's [BlendBlockTrackEntity.isHidden] flag matched by `sourceTrackId`.
     */
    @Transaction
    suspend fun replacePlaylistBlockTracksPreservingHidden(
        blockId: String,
        newTracks: List<BlendBlockTrackEntity>,
        title: String,
        subtitle: String?,
        coverArt: String?,
        lastSyncedAt: Long,
        localProfileId: String,
        accountKey: String?,
        accountDisplayName: String,
    ) {
        val hiddenIds = getTracksForBlock(blockId)
            .filter { it.isHidden }
            .mapTo(HashSet()) { it.sourceTrackId }
        deleteTracksForBlock(blockId)
        val merged = newTracks.mapIndexed { index, row ->
            row.copy(
                position = index,
                isHidden = row.isHidden || row.sourceTrackId in hiddenIds,
            )
        }
        if (merged.isNotEmpty()) insertBlockTracks(merged)
        updatePlaylistBlockMetadata(
            blockId = blockId,
            title = title,
            subtitle = subtitle,
            coverArt = coverArt,
            lastSyncedAt = lastSyncedAt,
            localProfileId = localProfileId,
            accountKey = accountKey,
            accountDisplayName = accountDisplayName,
        )
    }

    /**
     * Atomically unlinks a `PLAYLIST` block into independent `TRACK` blocks in-place (keeping
     * surrounding block order intact) and deletes the playlist block (cascading its track rows).
     */
    @Transaction
    suspend fun unlinkPlaylistBlockToTracks(
        blendId: String,
        playlistBlockId: String,
        replacementBlocks: List<BlendBlockEntity>,
        updatedAt: Long,
    ) {
        val existing = getBlocks(blendId)
        val targetIndex = existing.indexOfFirst { it.id == playlistBlockId }
        if (targetIndex < 0) return

        deleteBlock(playlistBlockId)

        val before = existing.subList(0, targetIndex)
        val after = existing.subList(targetIndex + 1, existing.size)
        val positionedReplacements = replacementBlocks.mapIndexed { offset, block ->
            block.copy(position = targetIndex + offset)
        }
        if (positionedReplacements.isNotEmpty()) {
            insertBlocks(positionedReplacements)
        }
        before.forEachIndexed { index, block ->
            if (block.position != index) updateBlockPosition(block.id, index)
        }
        val afterStart = targetIndex + positionedReplacements.size
        after.forEachIndexed { offset, block ->
            val newPos = afterStart + offset
            if (block.position != newPos) updateBlockPosition(block.id, newPos)
        }
        updateBlendUpdatedAt(blendId, updatedAt)
    }
}
