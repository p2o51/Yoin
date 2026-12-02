package com.gpo.yoin.data.profile

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyReconnectFlowTest {

    @Test
    fun markSpotifyProfileRevoked_persists_reconnect_state_without_rebuilding_source() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val profileDao = InMemoryProfileDao()
        val credentialsStore = InMemoryProfileCredentialsStore()
        val manager = ProfileManager(
            profileDao = profileDao,
            activeIdStore = InMemoryActiveIdStore(),
            credentialsStore = credentialsStore,
            legacyCodec = PlaintextProfileCredentialsCodec(),
            scope = scope,
        )

        val created = manager.create(
            displayName = "Spotify",
            credentials = ProfileCredentials.Spotify(
                accessToken = "a1",
                refreshToken = "r1",
                expiresAtEpochMs = 1L,
                scopes = listOf("user-read-private"),
            ),
        )
        scope.advanceUntilIdle()

        val sourceBefore = manager.activeSource.value
        assertNotNull(sourceBefore)

        manager.markSpotifyProfileRevoked(created.id)
        scope.advanceUntilIdle()

        val sourceAfter = manager.activeSource.value
        assertSame(sourceBefore, sourceAfter)
        val stored = credentialsStore.snapshot(created.id) as ProfileCredentials.Spotify
        assertTrue(stored.revoked)
        scope.cancelChildren()
    }

    private fun CoroutineScope.cancelChildren() {
        coroutineContext[Job]?.children?.forEach { it.cancel() }
    }
}
