package com.gpo.yoin.ui.echoes

import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.echoes.EchoAlbumRef
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.remote.ServerCredentials
import com.gpo.yoin.ui.memories.otherProfileCoverUrl
import kotlinx.coroutines.flow.first

/**
 * Cover URLs for 回响's albums, any account's: a URL key is the URL; a Subsonic cover id is made into its URL on
 * its own account's server (the account in use through the live source, another one from its stored
 * credentials, as All Memories does).
 */
internal class EchoesCoverUrls(private val container: AppContainer) {
    private val servers = HashMap<String, ServerCredentials?>()

    suspend fun of(albumKey: String?, coverKey: String?, px: Int): String? {
        val ref = CoverRef.fromStorageKey(coverKey) ?: return null
        if (ref is CoverRef.Url) return ref.url
        val owner = EchoAlbumRef.parse(albumKey)?.profileId
        val active = container.profileManager.activeProfileId.value
        if (owner == null || owner == active) return container.repository.resolveCoverUrl(ref, px)
        val server = servers.getOrPut(owner) { subsonicServer(owner) }
        return otherProfileCoverUrl(ref, px, server)
    }

    private suspend fun subsonicServer(profileId: String): ServerCredentials? {
        val profile = container.profileManager.profiles.first().firstOrNull { it.id == profileId } ?: return null
        val credentials = container.profileManager.decodeCredentials(profile) as? ProfileCredentials.Subsonic ?: return null
        return ServerCredentials(credentials.serverUrl, credentials.username, credentials.password)
    }
}
