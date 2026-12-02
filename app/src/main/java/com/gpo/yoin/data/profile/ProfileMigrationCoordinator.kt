package com.gpo.yoin.data.profile

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.ProfileDao
import com.gpo.yoin.data.remote.applemusic.AppleMusicLegacyAccountStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Runs one-shot idempotent profile migrations and orphan secret cleanup on startup:
 * - migrates legacy inline `credentialsJson` blobs into [ProfileCredentialsStore],
 * - sweeps credential files whose profile id has no Room row, synchronized with [ProfileManager.create],
 * - imports any legacy Apple Music validation account once without switching the active profile.
 */
internal class ProfileMigrationCoordinator(
    private val profileDao: ProfileDao,
    private val credentialsStore: ProfileCredentialsStore,
    private val legacyCodec: ProfileCredentialsCodec,
    private val credentialsRowLock: Mutex,
    private val decodeCredentials: (Profile) -> ProfileCredentials?,
    private val createProfile: suspend (displayName: String, credentials: ProfileCredentials) -> Profile,
) {
    private val appleMigrationMutex = Mutex()

    suspend fun runStartupMigrations() {
        migrateInlineCredentialsIfNeeded()
        pruneOrphanCredentials()
    }

    /**
     * Moves legacy inline `credentialsJson` blobs into [credentialsStore] and replaces the column
     * with [ProfileManager.STORE_MARKER_V1]. Corrupt blobs are skipped so they do not block other rows.
     */
    suspend fun migrateInlineCredentialsIfNeeded() {
        for (profile in profileDao.getAll()) {
            if (profile.credentialsJson == ProfileManager.STORE_MARKER_V1) continue
            val decoded = try {
                legacyCodec.decode(profile.credentialsJson)
            } catch (_: Exception) {
                null
            } ?: continue
            credentialsStore.write(profile.id, decoded)
            profileDao.upsert(profile.copy(credentialsJson = ProfileManager.STORE_MARKER_V1))
        }
    }

    /**
     * Deletes stored credential files for profile ids that have no Room row. Acquires
     * [credentialsRowLock] so an in-flight profile creation is never mistaken for an orphan.
     * Read errors abort the sweep safely until the next launch.
     */
    suspend fun pruneOrphanCredentials() {
        credentialsRowLock.withLock {
            try {
                val named = profileDao.getAll().mapTo(HashSet()) { it.id }
                for (orphan in credentialsStore.storedProfileIds() - named) {
                    credentialsStore.delete(orphan)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
            }
        }
    }

    /** Imports a legacy Apple Music validation account into Room once, then clears [store]. */
    suspend fun migrateAppleMusicValidation(store: AppleMusicLegacyAccountStore) {
        appleMigrationMutex.withLock {
            val account = store.read() ?: return
            val credentials = ProfileCredentials.AppleMusic(account.endpoint, account.musicUserToken)
            val existing = profileDao.getAll().firstOrNull {
                it.provider == credentials.providerId && decodeCredentials(it) == credentials
            }
            if (existing == null) createProfile("Apple Music", credentials)
            store.clear()
        }
    }
}
