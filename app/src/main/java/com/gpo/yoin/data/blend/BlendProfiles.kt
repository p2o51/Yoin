package com.gpo.yoin.data.blend

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * Profile lookup and scoped [MusicSource] borrowing for [BlendRepository].
 * Backed by [ProfileManager] in production and fakes in unit tests.
 */
interface BlendProfiles {
    val profiles: Flow<List<Profile>>

    suspend fun activeProfile(): Profile?

    /** Runs [block] with [profileId]'s source without switching the active profile; null if unavailable. */
    suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T?

    /** Stable cross-device account key (`AccountKeys.of(profile)`); null when unknown. */
    suspend fun accountKey(profile: Profile): String? = null
}

internal class ProfileManagerBlendProfiles(
    private val manager: ProfileManager,
    private val accountKeyOf: suspend (Profile) -> String?,
) : BlendProfiles {
    override val profiles: Flow<List<Profile>> get() = manager.profiles

    override suspend fun activeProfile(): Profile? {
        val id = manager.activeProfileId.value ?: return null
        return manager.profiles.first().firstOrNull { it.id == id }
    }

    override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? =
        manager.withSourceFor(profileId, block)

    override suspend fun accountKey(profile: Profile): String? =
        runSuspendCatching { accountKeyOf(profile) }.getOrNull()
}
