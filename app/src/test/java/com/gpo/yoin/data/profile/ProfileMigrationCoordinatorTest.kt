package com.gpo.yoin.data.profile

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.remote.applemusic.AppleMusicLegacyAccountStore
import com.gpo.yoin.data.remote.applemusic.AppleMusicValidationAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileMigrationCoordinatorTest {

    @Test
    fun should_migrateValidInlineBlobsAndSkipCorruptOrMigratedRows_when_migratingInlineCredentials() = runTest {
        val dao = InMemoryProfileDao()
        val store = InMemoryProfileCredentialsStore()
        val codec = PlaintextProfileCredentialsCodec()
        val subsonic = ProfileCredentials.Subsonic("https://srv.test", "alice", "secret")
        dao.upsert(
            Profile(
                id = "inline-good",
                provider = ProviderKind.SUBSONIC.key,
                displayName = "Good",
                credentialsJson = codec.encode(subsonic),
            ),
        )
        dao.upsert(
            Profile(
                id = "inline-bad",
                provider = ProviderKind.SUBSONIC.key,
                displayName = "Bad",
                credentialsJson = "corrupt-json",
            ),
        )
        dao.upsert(
            Profile(
                id = "already-v1",
                provider = ProviderKind.SUBSONIC.key,
                displayName = "V1",
                credentialsJson = ProfileManager.STORE_MARKER_V1,
            ),
        )
        store.write("already-v1", subsonic)

        val coordinator = coordinator(dao, store, codec)
        coordinator.migrateInlineCredentialsIfNeeded()

        assertEquals(ProfileManager.STORE_MARKER_V1, dao.getById("inline-good")?.credentialsJson)
        assertEquals(subsonic, store.snapshot("inline-good"))
        assertEquals("corrupt-json", dao.getById("inline-bad")?.credentialsJson)
        assertNull(store.snapshot("inline-bad"))
        assertEquals(subsonic, store.snapshot("already-v1"))
    }

    @Test
    fun should_pruneOrphanCredentialsAndWaitForRowLock_when_startupMigrationsRun() = runTest {
        val dao = InMemoryProfileDao()
        val store = InMemoryProfileCredentialsStore()
        val rowLock = Mutex()
        val kept = ProfileCredentials.Subsonic("https://srv.test", "u", "p")
        dao.upsert(
            Profile(
                id = "kept",
                provider = ProviderKind.SUBSONIC.key,
                displayName = "Kept",
                credentialsJson = ProfileManager.STORE_MARKER_V1,
            ),
        )
        store.write("kept", kept)
        store.write("orphan", kept)

        val coordinator = coordinator(dao, store, rowLock = rowLock)
        val releaseCreate = CompletableDeferred<Unit>()
        val creator = launch {
            rowLock.withLock {
                store.write("in-flight", kept)
                releaseCreate.await()
                dao.upsert(
                    Profile(
                        id = "in-flight",
                        provider = ProviderKind.SUBSONIC.key,
                        displayName = "InFlight",
                        credentialsJson = ProfileManager.STORE_MARKER_V1,
                    ),
                )
            }
        }
        runCurrent()

        val sweep = launch { coordinator.runStartupMigrations() }
        runCurrent()
        assertFalse(sweep.isCompleted)

        releaseCreate.complete(Unit)
        creator.join()
        sweep.join()

        assertEquals(setOf("kept", "in-flight"), store.storedProfileIds())
    }

    @Test
    fun should_leaveAllSecretsIntact_when_profileDaoReadFailsDuringOrphanSweep() = runTest {
        val dao = InMemoryProfileDao()
        val store = InMemoryProfileCredentialsStore()
        val creds = ProfileCredentials.Subsonic("https://srv.test", "u", "p")
        store.write("orphan", creds)
        dao.failReads = true

        coordinator(dao, store).pruneOrphanCredentials()

        assertEquals(setOf("orphan"), store.storedProfileIds())
    }

    @Test
    fun should_propagateCancellation_when_orphanSweepIsCancelledWhileWaitingForDao() = runTest {
        val dao = InMemoryProfileDao()
        val store = InMemoryProfileCredentialsStore()
        dao.holdReads = CompletableDeferred()

        val job = async { coordinator(dao, store).pruneOrphanCredentials() }
        runCurrent()
        job.cancel()

        var caught: Throwable? = null
        try {
            job.await()
        } catch (t: CancellationException) {
            caught = t
        }
        assertTrue(caught is CancellationException)
    }

    @Test
    fun should_importLegacyAppleAccountOnceAndSkipDuplicates_when_migratingAppleValidation() = runTest {
        val dao = InMemoryProfileDao()
        val store = InMemoryProfileCredentialsStore()
        val createdProfiles = mutableListOf<Profile>()
        val coordinator = coordinator(
            dao = dao,
            store = store,
            decodeCredentials = { profile -> store.snapshot(profile.id) },
            createProfile = { name, creds ->
                val profile = Profile(
                    id = "apple-${createdProfiles.size + 1}",
                    provider = creds.providerId,
                    displayName = name,
                    credentialsJson = ProfileManager.STORE_MARKER_V1,
                )
                store.write(profile.id, creds)
                dao.upsert(profile)
                createdProfiles += profile
                profile
            },
        )
        val account = AppleMusicValidationAccount("https://token.test", "user-token")
        var stored: AppleMusicValidationAccount? = account
        var clears = 0
        val legacyStore = object : AppleMusicLegacyAccountStore {
            override fun read(): AppleMusicValidationAccount? = stored
            override fun clear() {
                stored = null
                clears++
            }
        }

        coordinator.migrateAppleMusicValidation(legacyStore)
        // Re-populate legacy store to simulate restart before clear persisted.
        stored = account
        coordinator.migrateAppleMusicValidation(legacyStore)

        assertEquals(1, createdProfiles.size)
        assertEquals(2, clears)
        assertNull(stored)
    }

    private fun coordinator(
        dao: InMemoryProfileDao,
        store: InMemoryProfileCredentialsStore,
        codec: ProfileCredentialsCodec = PlaintextProfileCredentialsCodec(),
        rowLock: Mutex = Mutex(),
        decodeCredentials: (Profile) -> ProfileCredentials? = { null },
        createProfile: suspend (String, ProfileCredentials) -> Profile = { _, _ -> error("unexpected create") },
    ) = ProfileMigrationCoordinator(
        profileDao = dao,
        credentialsStore = store,
        legacyCodec = codec,
        credentialsRowLock = rowLock,
        decodeCredentials = decodeCredentials,
        createProfile = createProfile,
    )
}
