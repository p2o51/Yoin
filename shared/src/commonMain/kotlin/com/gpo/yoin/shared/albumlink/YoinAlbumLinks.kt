package com.gpo.yoin.shared.albumlink

import com.gpo.yoin.shared.release.AlbumCopy
import com.gpo.yoin.shared.sync.CanonicalJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/*
 * The flat Swift facade over album links (owner 51, 2026-11-29; Android PR #389): the pair rules, the groups, the
 * hint's and the 链接到… picker's matching, the track mapping a linked copy's records are laid on with, and the
 * `album_link` record's key and payload. iOS answers exactly as shared/src/commonTest/resources/golden/album-link.json
 * says (YoinTests/AlbumLinkGoldenTests replays it through here).
 *
 * Swift calls it as `YoinAlbumLinks.shared.…`. Plain types only and every argument passed (Swift sees no Kotlin
 * defaults); no generics (Memories' "one per group" is [distinctIndices] over the items' refs), nothing that throws
 * (an album paired with itself is a null edge, not an exception), and the sync payload as JSON text.
 */
object YoinAlbumLinks {

    const val kind = AlbumLinkSync.KIND
    const val kindVersion = AlbumLinkSync.KIND_VERSION
    const val sameSongsMin = AlbumLinks.SAME_SONGS_MIN
    const val sameSongsShare = AlbumLinks.SAME_SONGS_SHARE

    // ── pairs ───────────────────────────────────────────────────────────────────────────────────────────

    /** The state [wire] names ("linked" / "removed" / "dismissed"); null for anything else (a newer client's). */
    fun stateFromWire(wire: String?): AlbumLinkState? = AlbumLinkState.fromWire(wire)

    /** The pair [x]–[y] in [provider] in its stored order; null when [x] is [y] (an album is not linked to itself). */
    fun edge(provider: String, x: String, y: String, state: AlbumLinkState, updatedAt: Long): AlbumLinkEdge? =
        if (x == y) null else AlbumLinks.edge(provider, x, y, state, updatedAt)

    /** The hint's 链接起来 or a pick in 链接到…; null for an album and itself. */
    fun link(provider: String, x: String, y: String, at: Long): AlbumLinkEdge? =
        edge(provider, x, y, AlbumLinkState.Linked, at)

    /** The hint's 不是同一张; null for an album and itself. */
    fun dismiss(provider: String, x: String, y: String, at: Long): AlbumLinkEdge? =
        edge(provider, x, y, AlbumLinkState.Dismissed, at)

    /** What 取消链接 on [album] writes: every live link touching it, removed at [at]. */
    fun unlink(edges: List<AlbumLinkEdge>, album: AlbumRef, at: Long): List<AlbumLinkEdge> =
        AlbumLinks.unlink(edges, album, at)

    // ── groups ──────────────────────────────────────────────────────────────────────────────────────────

    fun groups(edges: List<AlbumLinkEdge>): List<List<AlbumRef>> = AlbumLinks.groups(edges)

    fun linkedTo(edges: List<AlbumLinkEdge>, album: AlbumRef): List<AlbumRef> = AlbumLinks.linkedTo(edges, album)

    fun canonical(edges: List<AlbumLinkEdge>, album: AlbumRef): AlbumRef = AlbumLinks.canonical(edges, album)

    /** Every album in a group → its group's canonical album (unlinked albums are absent). */
    fun canonicalMap(edges: List<AlbumLinkEdge>): Map<AlbumRef, AlbumRef> = AlbumLinks.canonicalMap(edges)

    fun decided(edges: List<AlbumLinkEdge>, x: AlbumRef, y: AlbumRef): Boolean = AlbumLinks.decided(edges, x, y)

    /** [AlbumLinks.distinctByGroup] as indices: which of [refs] stay (the first of each group), in order. */
    fun distinctIndices(refs: List<AlbumRef>, edges: List<AlbumLinkEdge>): List<Int> =
        AlbumLinks.distinctByGroup(refs.indices.toList(), edges) { refs[it] }

    fun countDistinct(refs: List<AlbumRef>, edges: List<AlbumLinkEdge>): Int = AlbumLinks.countDistinct(refs, edges)

    // ── matching ────────────────────────────────────────────────────────────────────────────────────────

    /** A candidate as the rules weigh it (named apart from the data class's own constructor, whose `copy` Swift renames). */
    fun candidate(ref: AlbumRef, album: AlbumCopy, trackTitles: List<String>, records: Int): AlbumLinkCandidate =
        AlbumLinkCandidate(ref, album, trackTitles, records)

    /** What [candidate] shows (its [AlbumLinkCandidate.copy]; `copyOf` would export as `doCopyOf`). */
    fun albumOf(candidate: AlbumLinkCandidate): AlbumCopy = candidate.copy

    fun match(current: AlbumCopy, currentTitles: List<String>, candidate: AlbumLinkCandidate): AlbumLinkMatch =
        AlbumLinks.match(current, currentTitles, candidate)

    fun suggest(
        current: AlbumRef,
        currentCopy: AlbumCopy,
        currentTitles: List<String>,
        candidates: List<AlbumLinkCandidate>,
        edges: List<AlbumLinkEdge>,
    ): AlbumLinkPick? = AlbumLinks.suggest(current, currentCopy, currentTitles, candidates, edges)

    fun pickerRows(
        current: AlbumRef,
        currentCopy: AlbumCopy,
        currentTitles: List<String>,
        candidates: List<AlbumLinkCandidate>,
        edges: List<AlbumLinkEdge>,
        query: String,
    ): List<AlbumLinkPick> = AlbumLinks.pickerRows(current, currentCopy, currentTitles, candidates, edges, query)

    // ── tracks ──────────────────────────────────────────────────────────────────────────────────────────

    /** A track as [mapTracks] reads it; [number] / [disc] 0 or less = unknown. */
    fun track(id: String, title: String, number: Int, disc: Int): AlbumLinkTrack =
        AlbumLinkTrack(id, title, number.takeIf { it > 0 }, disc.takeIf { it > 0 })

    /** Other copy's track id → this copy's track id. */
    fun mapTracks(current: List<AlbumLinkTrack>, other: List<AlbumLinkTrack>): Map<String, String> =
        AlbumLinks.mapTracks(current, other)

    // ── the album_link record ───────────────────────────────────────────────────────────────────────────

    fun syncKey(edge: AlbumLinkEdge): String = AlbumLinkSync.key(edge)

    /** [provider, albumIdA, albumIdB] of a key, or null when it isn't three parts in stored order. */
    fun syncKeyParts(key: String): List<String>? = AlbumLinkSync.keyParts(key)?.toList()

    /** The record's payload as canonical JSON text (keys sorted, no whitespace). */
    fun syncPayloadJson(edge: AlbumLinkEdge): String = CanonicalJson.canonical(AlbumLinkSync.payload(edge))

    /** The pair a payload holds, or null when it is malformed, out of order, not JSON or in an unknown state. */
    fun syncParse(payloadJson: String): AlbumLinkEdge? {
        val payload = runCatching { Json.parseToJsonElement(payloadJson) as? JsonObject }.getOrNull() ?: return null
        return AlbumLinkSync.parse(payload)
    }
}
