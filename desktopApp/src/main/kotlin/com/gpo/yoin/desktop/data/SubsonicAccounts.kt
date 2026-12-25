package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.sync.identity.AccountFingerprints

/**
 * The account already here for [username] on the server at [serverUrl], or null: signing in to it again (a changed
 * password, https now) keeps its id, which its scores, reviews, notes and downloads hang on. Servers compare as cloud
 * sync's do ([AccountFingerprints.subsonic]: host in any case, port and path, no trailing slash, http or https); user
 * names must be the same to the letter, since some servers tell "Demo" from "demo". Of several (added twice before
 * this) the one in use, else the oldest.
 */
fun StoreData.subsonicAccount(serverUrl: String, username: String): Account? {
    val same = accounts.filter { it.isSubsonic(serverUrl, username) }
    return same.firstOrNull { it.id == activeAccount?.id } ?: same.minByOrNull { it.createdAt ?: 0L }
}

/** Whether this is [username]'s account on the server at [serverUrl], by [subsonicAccount]'s rule. */
fun Account.isSubsonic(serverUrl: String, username: String): Boolean {
    val user = username.trim()
    val wanted = AccountFingerprints.subsonic(serverUrl, user) ?: return false
    return kind == AccountKind.SUBSONIC && this.username == user && this.serverUrl?.let { AccountFingerprints.subsonic(it, user) } == wanted
}
