package com.gpo.yoin.ui.echoes

import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.echoes.EchoAlbumRef
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.profile.AccountCovers
import com.gpo.yoin.data.profile.accountCovers
import com.gpo.yoin.ui.memories.otherProfileCoverUrl

/**
 * Cover URLs for 回响's albums, any account's: a URL key is the URL; a cover id is made into its URL on
 * its own account's server (the account in use through the live source, another one from its stored
 * credentials, as All Memories does).
 */
internal class EchoesCoverUrls(private val container: AppContainer) {
    private val covers = HashMap<String, AccountCovers?>()

    suspend fun of(albumKey: String?, coverKey: String?, px: Int): String? {
        val ref = CoverRef.fromStorageKey(coverKey) ?: return null
        if (ref is CoverRef.Url) return ref.url
        val owner = EchoAlbumRef.parse(albumKey)?.profileId
        val active = container.profileManager.activeProfileId.value
        if (owner == null || owner == active) return container.repository.resolveCoverUrl(ref, px)
        return otherProfileCoverUrl(ref, px, covers.getOrPut(owner) { container.profileManager.accountCovers(owner) })
    }
}
