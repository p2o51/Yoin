package com.gpo.yoin.di

import androidx.lifecycle.LifecycleObserver
import app.cash.turbine.test
import com.gpo.yoin.data.integration.neodb.NeoDbRestoreGuard
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.migration.spotoolfy.SpotoolfyImporter
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class AppStartupCoordinatorTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createCoordinator(
        scope: TestScope,
        profiles: MutableStateFlow<List<Profile>> = MutableStateFlow(emptyList()),
        activeSource: MutableStateFlow<MusicSource?> = MutableStateFlow(null),
        unknownTrackTitle: String = "Unknown track",
        resumeSpotoolfyImport: suspend (String?, String) -> SpotoolfyImporter.CommitResult? = { _, _ -> null },
        kickEnricher: () -> Unit = {},
        noBackupDir: File = tempFolder.root,
        clearAllNeoDbPending: suspend () -> Unit = {},
        clearPendingRatingsForDeletedProfiles: suspend () -> Unit = {},
        syncPendingRatings: suspend () -> Unit = {},
        addObserver: (LifecycleObserver) -> Unit = {},
        logWarning: (String, String, Throwable) -> Unit = { _, _, _ -> },
    ): AppStartupCoordinator = AppStartupCoordinator(
        scope = scope.backgroundScope,
        profiles = { profiles },
        activeSource = { activeSource },
        unknownTrackTitle = { unknownTrackTitle },
        resumeSpotoolfyImport = resumeSpotoolfyImport,
        kickTrackAlbumLinkEnricher = kickEnricher,
        noBackupFilesDir = { noBackupDir },
        clearAllNeoDbPending = clearAllNeoDbPending,
        clearPendingRatingsForDeletedProfiles = clearPendingRatingsForDeletedProfiles,
        appleMusicValidationStore = { mockk(relaxed = true) },
        syncPendingRatings = syncPendingRatings,
        lyricHighlightProcessor = { mockk(relaxed = true) },
        addProcessLifecycleObserver = addObserver,
        logWarning = logWarning,
    )

    @Test
    fun should_runProfileMigrationsInOrderAndSignalDone_when_startupMigrationsSucceed() =
        runTest(mainDispatcherRule.dispatcher) {
            val steps = mutableListOf<String>()
            val coordinator = createCoordinator(
                scope = this,
                clearPendingRatingsForDeletedProfiles = { steps += "clearDeletedRatings" },
            )

            coordinator.profileStartupDone.test {
                assertFalse(awaitItem())

                coordinator.runProfileStartupMigrations(
                    runCredentialMigrations = { steps += "credentials" },
                    migrateAppleMusicValidation = { steps += "appleMusicValidation" },
                ).join()

                assertTrue(awaitItem())
                assertEquals(
                    listOf("credentials", "clearDeletedRatings", "appleMusicValidation"),
                    steps,
                )
            }
        }

    @Test
    fun should_continueSubsequentMigrationsAndMarkDone_when_optionalMigrationFails() =
        runTest(mainDispatcherRule.dispatcher) {
            val steps = mutableListOf<String>()
            val coordinator = createCoordinator(
                scope = this,
                clearPendingRatingsForDeletedProfiles = {
                    steps += "clearDeletedRatings"
                    throw IllegalStateException("transient db error")
                },
            )

            coordinator.runProfileStartupMigrations(
                runCredentialMigrations = { steps += "credentials" },
                migrateAppleMusicValidation = { steps += "appleMusicValidation" },
            ).join()

            assertTrue(coordinator.profileStartupDone.value)
            assertEquals(
                listOf("credentials", "clearDeletedRatings", "appleMusicValidation"),
                steps,
            )
        }

    @Test
    fun should_propagateCancellationWithoutRunningLaterSteps_when_startupMigrationIsCancelled() =
        runTest(mainDispatcherRule.dispatcher) {
            var appleMusicCalled = false
            val coordinator = createCoordinator(
                scope = this,
                clearPendingRatingsForDeletedProfiles = { throw CancellationException("cancelled") },
            )

            val job = coordinator.runProfileStartupMigrations(
                runCredentialMigrations = {},
                migrateAppleMusicValidation = { appleMusicCalled = true },
            )
            job.join()

            assertTrue(job.isCancelled)
            assertFalse(appleMusicCalled)
            assertTrue(coordinator.profileStartupDone.value)
        }

    @Test
    fun should_resumeSpotoolfyImportForNewestSpotifyProfileAndKickEnricher_when_committed() =
        runTest(mainDispatcherRule.dispatcher) {
            val profiles = MutableStateFlow(
                listOf(
                    Profile("sub-1", MediaId.PROVIDER_SUBSONIC, "Subsonic", "{}", createdAt = 999L),
                    Profile("sp-old", MediaId.PROVIDER_SPOTIFY, "Spotify Old", "{}", createdAt = 100L),
                    Profile("sp-new", MediaId.PROVIDER_SPOTIFY, "Spotify New", "{}", createdAt = 500L),
                ),
            )
            var capturedProfileId: String? = null
            var capturedUnknownTitle: String? = null
            var enricherKicks = 0

            val coordinator = createCoordinator(
                scope = this,
                profiles = profiles,
                unknownTrackTitle = "Untitled",
                resumeSpotoolfyImport = { profileId, unknownTitle ->
                    capturedProfileId = profileId
                    capturedUnknownTitle = unknownTitle
                    SpotoolfyImporter.CommitResult.Committed(noteCount = 4, ratingCount = 2)
                },
                kickEnricher = { enricherKicks += 1 },
            )

            coordinator.resumeInterruptedSpotoolfyImport().join()

            assertEquals("sp-new", capturedProfileId)
            assertEquals("Untitled", capturedUnknownTitle)
            assertEquals(1, enricherKicks)
        }

    @Test
    fun should_notKickEnricher_when_spotoolfyImportReturnsNonCommittedOrThrows() =
        runTest(mainDispatcherRule.dispatcher) {
            var enricherKicks = 0
            val failingCoordinator = createCoordinator(
                scope = this,
                resumeSpotoolfyImport = { _, _ -> throw IOException("corrupt staging file") },
                kickEnricher = { enricherKicks += 1 },
            )

            failingCoordinator.resumeInterruptedSpotoolfyImport().join()
            assertEquals(0, enricherKicks)

            val missingCoordinator = createCoordinator(
                scope = this,
                resumeSpotoolfyImport = { _, _ -> SpotoolfyImporter.CommitResult.Missing },
                kickEnricher = { enricherKicks += 1 },
            )

            missingCoordinator.resumeInterruptedSpotoolfyImport().join()
            assertEquals(0, enricherKicks)
        }

    @Test
    fun should_scheduleRatingRetriesOnActiveSourceChangesAndRegisterObserver_when_backgroundServicesStart() =
        runTest(mainDispatcherRule.dispatcher) {
            val activeSource = MutableStateFlow<MusicSource?>(null)
            val subsonic = mockk<MusicSource> { every { id } returns MediaId.PROVIDER_SUBSONIC }
            val spotify = mockk<MusicSource> { every { id } returns MediaId.PROVIDER_SPOTIFY }
            val observers = mutableListOf<LifecycleObserver>()
            val warnings = mutableListOf<String>()
            var syncAttempts = 0

            val coordinator = createCoordinator(
                scope = this,
                activeSource = activeSource,
                syncPendingRatings = {
                    syncAttempts += 1
                    if (syncAttempts == 1) throw IOException("offline")
                },
                addObserver = { observers += it },
                logWarning = { tag, message, _ -> warnings += "$tag:$message" },
            )

            coordinator.startBackgroundServices()
            runCurrent()

            assertEquals(1, observers.size)
            assertEquals(0, syncAttempts)

            // First non-null source triggers retry; failure is logged without tearing down the collector.
            activeSource.value = subsonic
            runCurrent()
            assertEquals(1, syncAttempts)
            assertEquals(listOf("YoinRatings:Waiting ratings not sent"), warnings)

            // Null source does not trigger a retry.
            activeSource.value = null
            runCurrent()
            assertEquals(1, syncAttempts)

            // Next active source triggers retry cleanly.
            activeSource.value = spotify
            runCurrent()
            assertEquals(2, syncAttempts)
        }

    @Test
    fun should_clearNeoDbPendingAndRemoveMarker_when_restoreMarkerIsPresent() =
        runTest(mainDispatcherRule.dispatcher) {
            val noBackupDir = tempFolder.newFolder("no-backup")
            NeoDbRestoreGuard.markRestored(noBackupDir)
            assertTrue(NeoDbRestoreGuard.marker(noBackupDir).exists())

            var clearCalls = 0
            val coordinator = createCoordinator(
                scope = this,
                noBackupDir = noBackupDir,
                clearAllNeoDbPending = { clearCalls += 1 },
            )

            coordinator.clearNeoDbPendingAfterRestore().join()

            assertEquals(1, clearCalls)
            assertFalse(NeoDbRestoreGuard.marker(noBackupDir).exists())

            // Subsequent launches with no marker are no-ops.
            coordinator.clearNeoDbPendingAfterRestore().join()
            assertEquals(1, clearCalls)
        }
}
