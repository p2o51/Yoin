package com.gpo.yoin.data.sync.adapters

import com.gpo.yoin.data.local.MemoryCopyCache
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.sync.ApplyOutcome
import com.gpo.yoin.data.sync.ConflictPolicy
import com.gpo.yoin.data.sync.FileClass
import com.gpo.yoin.data.sync.SkipReason
import com.gpo.yoin.data.sync.SyncFormat
import com.gpo.yoin.data.sync.SyncKinds
import com.gpo.yoin.data.sync.testing.SyncDomainFixtures
import com.gpo.yoin.data.sync.testing.hashOf
import com.gpo.yoin.data.sync.testing.payload
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MemorySyncAdaptersTest {

    private val fixtures = SyncDomainFixtures()
    private val copyAdapter = MemoryCopySyncAdapter(fixtures.db)
    private val titleAdapter = MemoryTitleSyncAdapter(fixtures.db)
    private val dao = fixtures.db.syncDomainDao()

    private val profileA = "profile-a"
    private val profileB = "profile-b"
    private val key = SyncFormat.compositeKey(MediaId.PROVIDER_SPOTIFY, MemoryCopyCache.ENTITY_ALBUM, "al-1")

    @After
    fun tearDown() = fixtures.close()

    private fun copyPayload(
        copy: String = "Late rain on the window.",
        promptHash: String = "ph-1",
        generatedAt: Long = 1_000L,
    ) = payload("""{"copy":"$copy","promptHash":"$promptHash","generatedAt":$generatedAt}""")

    private fun titlePayload(
        title: String = "Rainy Midnight",
        titlePromptHash: String? = "tph-1",
    ) = if (titlePromptHash == null) {
        payload("""{"title":"$title","titlePromptHash":null}""")
    } else {
        payload("""{"title":"$title","titlePromptHash":"$titlePromptHash"}""")
    }

    @Test
    fun should_declarePerAccountLwwStateMetadataWithoutDeletes_when_inspectingBothAdapters() {
        assertEquals(SyncKinds.MEMORY_COPY, copyAdapter.kind)
        assertEquals(FileClass.STATE, copyAdapter.fileClass)
        assertTrue(copyAdapter.perAccount)
        assertFalse(copyAdapter.propagatesDeletes)
        assertEquals(ConflictPolicy.LWW, copyAdapter.conflictPolicy)

        assertEquals(SyncKinds.MEMORY_TITLE, titleAdapter.kind)
        assertEquals(FileClass.STATE, titleAdapter.fileClass)
        assertTrue(titleAdapter.perAccount)
        assertFalse(titleAdapter.propagatesDeletes)
        assertEquals(ConflictPolicy.LWW, titleAdapter.conflictPolicy)
    }

    @Test
    fun should_mergeCopyAndTitleIndependentlyOnOneRow_when_appliedInEitherOrder() = runTest {
        // 1. Apply copy first, then title: copy columns stay intact while title columns land.
        val copyRemote = copyPayload("Warm analog dusk", "ph-1", 100L)
        val copyOutcome = copyAdapter.apply(profileA, key, copyRemote, versionTs = 100L, expectedLocalHash = null)
        assertEquals(ApplyOutcome.Applied(hashOf(copyAdapter.project(copyRemote))), copyOutcome)

        val titleRemote = titlePayload("Analog Dusk", "tph-1")
        val titleOutcome = titleAdapter.apply(profileA, key, titleRemote, versionTs = 200L, expectedLocalHash = null)
        assertEquals(ApplyOutcome.Applied(hashOf(titleAdapter.project(titleRemote))), titleOutcome)

        val merged = dao.memoryCopy(profileA, MediaId.PROVIDER_SPOTIFY, MemoryCopyCache.ENTITY_ALBUM, "al-1")!!
        assertEquals("Warm analog dusk", merged.copy)
        assertEquals("ph-1", merged.promptHash)
        assertEquals(100L, merged.generatedAt)
        assertEquals("Analog Dusk", merged.title)
        assertEquals("tph-1", merged.titlePromptHash)

        // 2. Updating copy later must NOT wipe the title half of the row.
        val updatedCopy = copyPayload("Crisp morning coffee", "ph-2", 300L)
        val expectedCopyHash = hashOf(copyAdapter.project(copyRemote))
        val updateOutcome = copyAdapter.apply(profileA, key, updatedCopy, versionTs = 300L, expectedLocalHash = expectedCopyHash)
        assertEquals(ApplyOutcome.Applied(hashOf(copyAdapter.project(updatedCopy))), updateOutcome)

        val afterCopyUpdate = dao.memoryCopy(profileA, MediaId.PROVIDER_SPOTIFY, MemoryCopyCache.ENTITY_ALBUM, "al-1")!!
        assertEquals("Crisp morning coffee", afterCopyUpdate.copy)
        assertEquals("ph-2", afterCopyUpdate.promptHash)
        assertEquals("Analog Dusk", afterCopyUpdate.title)
        assertEquals("tph-1", afterCopyUpdate.titlePromptHash)
    }

    @Test
    fun should_omitBlankCopyFromCopyReadAllWhileExposingTitle_when_titleArrivesBeforeCopy() = runTest {
        val titleRemote = titlePayload("First Title", null)
        val outcome = titleAdapter.apply(profileA, key, titleRemote, versionTs = 50L, expectedLocalHash = null)

        assertEquals(ApplyOutcome.Applied(hashOf(titleAdapter.project(titleRemote))), outcome)
        assertTrue(copyAdapter.readAll(profileA).isEmpty())

        val titleRow = titleAdapter.readAll(profileA).single()
        assertEquals(key, titleRow.key)
        assertEquals(titleAdapter.project(titleRemote), titleRow.projection)
    }

    @Test
    fun should_skipWithChangedLocallyOnHashMismatchAndPreserveExistingRow_when_conflictOccurs() = runTest {
        val initialCopy = copyPayload("Original line", "ph-1", 10L)
        copyAdapter.apply(profileA, key, initialCopy, versionTs = 10L, expectedLocalHash = null)
        val currentCopyHash = hashOf(copyAdapter.project(initialCopy))

        val conflictingCopy = copyAdapter.apply(
            profileA,
            key,
            copyPayload("Stale remote line", "ph-old", 5L),
            versionTs = 5L,
            expectedLocalHash = "wrong-hash",
        )
        assertEquals(ApplyOutcome.Skipped(SkipReason.CHANGED_LOCALLY, currentCopyHash), conflictingCopy)

        val initialTitle = titlePayload("Original Title", "tph-1")
        titleAdapter.apply(profileA, key, initialTitle, versionTs = 10L, expectedLocalHash = null)
        val currentTitleHash = hashOf(titleAdapter.project(initialTitle))

        val conflictingTitle = titleAdapter.apply(
            profileA,
            key,
            titlePayload("Stale Title", "tph-old"),
            versionTs = 5L,
            expectedLocalHash = null,
        )
        assertEquals(ApplyOutcome.Skipped(SkipReason.CHANGED_LOCALLY, currentTitleHash), conflictingTitle)

        val row = dao.memoryCopy(profileA, MediaId.PROVIDER_SPOTIFY, MemoryCopyCache.ENTITY_ALBUM, "al-1")!!
        assertEquals("Original line", row.copy)
        assertEquals("Original Title", row.title)
    }

    @Test
    fun should_skipUnsupportedPayloadsAndRefuseDeletesAndIsolateProfiles_when_edgeCasesOccur() = runTest {
        assertNull(copyAdapter.project(payload("""{"copy":"   ","promptHash":"ph","generatedAt":1}""")))
        assertNull(titleAdapter.project(payload("""{"title":"   "}""")))
        assertEquals(
            ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null),
            copyAdapter.apply(profileA, "bad-key", copyPayload(), 1L, null),
        )
        assertEquals(
            ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null),
            titleAdapter.apply(profileA, "bad-key", titlePayload(), 1L, null),
        )

        // Delete is refused by policy for both adapters.
        copyAdapter.apply(profileA, key, copyPayload(), 10L, null)
        titleAdapter.apply(profileA, key, titlePayload(), 10L, null)
        assertEquals(ApplyOutcome.Skipped(SkipReason.POLICY, "h1"), copyAdapter.delete(profileA, key, "h1"))
        assertEquals(ApplyOutcome.Skipped(SkipReason.POLICY, "h2"), titleAdapter.delete(profileA, key, "h2"))

        // Profile isolation: profileB sees none of profileA's rows.
        assertEquals(1, copyAdapter.readAll(profileA).size)
        assertEquals(1, titleAdapter.readAll(profileA).size)
        assertTrue(copyAdapter.readAll(profileB).isEmpty())
        assertTrue(titleAdapter.readAll(profileB).isEmpty())
    }
}
