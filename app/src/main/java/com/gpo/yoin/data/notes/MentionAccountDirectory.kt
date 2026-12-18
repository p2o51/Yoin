package com.gpo.yoin.data.notes

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.shared.notes.MentionAccountRef
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/**
 * The accounts on this device as mentions see them (YOI-94): each one's key as every device knows it
 * ([com.gpo.yoin.data.sync.identity.AccountKeys]), what an `acc` in a mention names. A key is worked out once
 * per account (it reads the stored credentials) and asked again only when the accounts change.
 */
class MentionAccountDirectory(
    private val profiles: suspend () -> List<Profile>,
    private val activeProfileId: () -> String?,
    private val computeKey: suspend (Profile) -> String?,
) {
    private val keys = ConcurrentHashMap<String, Key>()

    private data class Key(val profile: Profile, val value: String?)

    /** The account in use, with its key; null when none is. */
    suspend fun current(): MentionAccount? {
        val id = activeProfileId() ?: return null
        val profile = profiles().firstOrNull { it.id == id } ?: return null
        return MentionAccount(profile.id, profile.provider, key(profile))
    }

    /** Every account on this device, the one in use included. */
    suspend fun all(): List<MentionAccountRef> = profiles().map { MentionAccountRef(it.id, it.provider, key(it)) }

    /** [profileId]'s key if it has been worked out already (never reads anything): for a check in composition. */
    fun knownKeyOf(profileId: String): String? = keys[profileId]?.value

    /** [profileId]'s key; null when it has none or isn't on this device. */
    suspend fun keyOf(profileId: String): String? = profiles().firstOrNull { it.id == profileId }?.let { key(it) }

    private suspend fun key(profile: Profile): String? {
        // A profile edited (another server, other credentials) is another row: its key is worked out again.
        keys[profile.id]?.takeIf { it.profile == profile }?.let { return it.value }
        val value = try {
            computeKey(profile)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
        keys[profile.id] = Key(profile, value)
        return value
    }
}
