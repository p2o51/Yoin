package com.gpo.yoin.data.inbox

/** How the Inbox ships while there is no purchase (0.6.4): the one switch, [InboxRelease.MODE]. */
enum class InboxReleaseMode {
    /** The free rolling Inbox of [InboxCapacity.FREE_LIMIT]: full state, footnote and capacity page, no purchase. */
    Cap10,

    /** No cap at all: nothing evicted, no full mark, footnote or capacity page; archived entries are kept. */
    Unlimited,
}

/**
 * The Inbox's release settings. 0.6.4 ships without any payment UI (owner 12-04): [SHOWS_PURCHASE] is off, so the
 * capacity page only explains the rolling Inbox; [MODE] picks between keeping the cap and dropping it. A debug
 * build can still flip unlimited on and off from the capacity page ([InboxEntitlementStore]).
 */
object InboxRelease {
    val MODE: InboxReleaseMode = InboxReleaseMode.Cap10

    /** The capacity page's price line, unlock button and "you could unlock" line. Off until billing is wired. */
    const val SHOWS_PURCHASE: Boolean = false
}
