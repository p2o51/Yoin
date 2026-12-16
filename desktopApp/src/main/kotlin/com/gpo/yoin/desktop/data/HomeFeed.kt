package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import java.time.Instant

/** An Activities card: something played lately, newest first, one per album / playlist / artist. */
data class Activity(val item: LibraryItem, val atMs: Long)

/** An On Your Other Accounts card: an album another account played, how often and when last (Android `OtherProfilePlay`). */
data class OtherAccountPick(val account: Account, val item: LibraryItem, val playCount: Int, val lastAt: Long)

/** A Jump Back In cell: [wide] cells show the score, the day and a note beside the cover. */
data class JumpCell(val item: LibraryItem, val score: Float?, val note: String?, val atMs: Long?, val wide: Boolean)

/**
 * Home's blocks computed from what the account's server lists and what this Mac remembers (plays,
 * scores, notes). Pure, so the rules are unit-tested. The Memories deck is Android's album Memories since Mac 0.8
 * WP16 ([com.gpo.yoin.desktop.data.memories.MacMemories]).
 */
object HomeFeed {
    fun parseIso(s: String?): Long? = s?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

    /**
     * Activities: the local plays grouped by album (newest first), then the server's recently played
     * albums the local history doesn't cover; then playlists, so the bento has every kind.
     */
    fun activities(
        plays: List<PlayRecord>,
        serverRecent: List<LibraryItem>,
        playlists: List<LibraryItem>,
        coverUrl: (String?) -> String?,
        max: Int = 6,
    ): List<Activity> {
        val out = LinkedHashMap<String, Activity>()
        for (p in plays) {
            val id = p.track.albumId ?: continue
            val key = itemKey(p.track.source, ItemKind.ALBUM, id)
            if (key in out) continue
            out[key] = Activity(
                LibraryItem(
                    id = id, kind = ItemKind.ALBUM, source = p.track.source, title = p.track.album ?: p.track.title,
                    subtitle = p.track.artist, coverUrl = coverUrl(p.track.coverRef), coverRef = p.track.coverRef,
                    artistId = p.track.artistId,
                ),
                p.playedAt,
            )
        }
        for (a in serverRecent) {
            if (a.key !in out) out[a.key] = Activity(a, parseIso(a.playedAt) ?: 0L)
        }
        val albums = out.values.sortedByDescending { it.atMs }
        val pls = playlists.take(2).map { Activity(it, parseIso(it.addedAt) ?: 0L) }
        // Albums lead; a playlist takes the fifth seat when there is one (the bento's small right card).
        val merged = albums.take(4) + pls.take(1) + albums.drop(4) + pls.drop(1)
        return merged.take(max)
    }

    /** Jump Back In: frequent and recent albums; the ones with a score or note get the wide card. */
    fun jumpBackIn(
        frequent: List<LibraryItem>,
        recent: List<LibraryItem>,
        albumScores: Map<String, Float>,
        albumNotes: Map<String, List<Note>>,
        max: Int = 12,
        wideMax: Int = 4,
    ): List<JumpCell> {
        val items = (recent.take(6) + frequent).distinctBy { it.key }.take(max)
        var wides = 0
        return items.map { it ->
            val score = albumScores[it.key]
            val note = albumNotes[it.key]?.maxByOrNull { n -> n.createdAt }?.text
            val wide = (score != null || note != null || it.playCount != null && wides < 2) && wides < wideMax
            if (wide) wides++
            JumpCell(it, score, note, parseIso(it.playedAt), wide)
        }
    }

    /**
     * Recently Played (Android `HomeFeedLoader.spliceRecentlyPlayed`): the albums the service says the account played
     * lately (its own history, so a new device has them too), once each, without the ones Activities already pictures
     * as album cards.
     */
    fun recentlyPlayed(recent: List<LibraryItem>, activities: List<Activity>): List<LibraryItem> {
        val shown = activities.filter { it.item.kind == ItemKind.ALBUM }.mapTo(HashSet()) { it.item.id }
        return recent.filter { it.kind == ItemKind.ALBUM }.distinctBy { it.key }.filterNot { it.id in shown }
    }

    /** The service reads Home is made of (YOI-95): each may fail on its own. */
    enum class Part { RECENT, NEWEST, FREQUENT, PLAYLISTS }

    /**
     * The sections that show a "couldn't load" note instead of their content when [failed] reads failed (the rest of Home
     * shows as usual): Recently Added without its read, Your Playlists without theirs, Recently Played without the
     * service's history, Jump Back In only when both of its reads (recent and frequent) failed. Activities needs none of
     * them alone (this Mac's own plays fill it), so it never says so.
     */
    fun failedSections(failed: Set<Part>): Set<com.gpo.yoin.shared.home.HomeSection> = buildSet {
        if (Part.NEWEST in failed) add(com.gpo.yoin.shared.home.HomeSection.RecentlyAdded)
        if (Part.PLAYLISTS in failed) add(com.gpo.yoin.shared.home.HomeSection.YourPlaylists)
        if (Part.RECENT in failed) add(com.gpo.yoin.shared.home.HomeSection.RecentlyPlayed)
        if (Part.RECENT in failed && Part.FREQUENT in failed) add(com.gpo.yoin.shared.home.HomeSection.JumpBackIn)
    }

    /**
     * On Your Other Accounts (Android `HomeViewModel.otherProfilePicks`): the albums the other accounts played in the
     * last [days] days, most played first (then the latest), [perAccount] from each, taken in turn across the accounts
     * up to [total]. Accounts that must sign in again are left out (a tap couldn't play), and so are plays heard before
     * plays were filed by account. [coverUrl] makes a cover URL from a play's cover reference (another account's
     * library isn't open: only references that are URLs already make one).
     */
    fun otherAccounts(
        plays: List<PlayRecord>,
        accounts: List<Account>,
        activeId: String?,
        nowMs: Long,
        coverUrl: (String?) -> String?,
        days: Int = 90,
        perAccount: Int = 6,
        total: Int = 12,
    ): List<OtherAccountPick> {
        val since = nowMs - days * 86_400_000L
        val others = accounts.filter { it.id != activeId && !it.needsReconnect }
        val perAccountPicks = others.map { account ->
            plays.asSequence()
                .filter { it.accountId == account.id && it.playedAt >= since && it.track.albumId != null }
                .groupBy { it.track.source to it.track.albumId!! }
                .map { (key, group) ->
                    val latest = group.maxBy { it.playedAt }
                    val t = latest.track
                    OtherAccountPick(
                        account,
                        LibraryItem(
                            id = key.second, kind = ItemKind.ALBUM, source = key.first, title = t.album ?: t.title,
                            subtitle = t.artist, coverUrl = coverUrl(t.coverRef), coverRef = t.coverRef, artistId = t.artistId,
                        ),
                        group.size, latest.playedAt,
                    )
                }
                .sortedWith(compareByDescending<OtherAccountPick> { it.playCount }.thenByDescending { it.lastAt })
                .take(perAccount)
        }
        val out = ArrayList<OtherAccountPick>()
        var round = 0
        while (out.size < total && perAccountPicks.any { round < it.size }) {
            perAccountPicks.forEach { picks -> if (round < picks.size && out.size < total) out += picks[round] }
            round++
        }
        return out
    }
}
