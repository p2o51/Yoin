package com.gpo.yoin.shared.notes

/*
 * Which account a mention's id belongs to (YOI-94): the @ picker searches any account on the device, so a note
 * can name another account's song. Spotify ids and Apple Music catalogue ids mean the same item on every
 * account of their service; a Subsonic id (or an Apple Music library id) means something only on its own
 * server or listener, which the mention's `acc` names ([NoteMention.account]).
 */

/** One account on this device as the mention rules see it: [key] is its account key, null when not known. */
data class MentionAccountRef(val profileId: String, val provider: String, val key: String?)

object MentionAccounts {
    private const val SPOTIFY = "spotify"
    private const val APPLE_MUSIC = "applemusic"

    /** Whether [provider]'s id [id] names the same item on every account of that service. */
    fun idIsGlobal(provider: String, id: String): Boolean = when (provider) {
        SPOTIFY -> true
        APPLE_MUSIC -> !isAppleLibraryId(id)
        else -> false
    }

    /**
     * Whether [mention]'s own id names the item on [account] (the one in use): same provider, and the id is
     * global, or the mention names this account, or either side doesn't say (a mention written before `acc`
     * is trusted as it always was).
     */
    fun idFits(mention: NoteMention, account: MentionAccountRef): Boolean {
        if (mention.provider != account.provider) return false
        val named = mention.account ?: return true
        return account.key == null || named == account.key || idIsGlobal(mention.provider, mention.id)
    }

    /**
     * The account among [others] (this device's other accounts) that owns [mention]'s item: the one its `acc`
     * names, else, for a global id, the first account of its service; null when none does (a Subsonic mention
     * with no `acc` could be any server's).
     */
    fun owner(mention: NoteMention, others: List<MentionAccountRef>): MentionAccountRef? {
        mention.account?.let { named ->
            others.firstOrNull { it.key == named && it.provider == mention.provider }?.let { return it }
        }
        if (!idIsGlobal(mention.provider, mention.id)) return null
        return others.firstOrNull { it.provider == mention.provider }
    }

    /** Apple Music library ids ("library:…", or a bare "i." / "l." resource id) are per listener. */
    private fun isAppleLibraryId(id: String): Boolean = id.startsWith("library:") || id.startsWith("i.") || id.startsWith("l.")
}
