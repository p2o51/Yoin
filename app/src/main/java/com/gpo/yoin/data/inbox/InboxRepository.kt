package com.gpo.yoin.data.inbox

import androidx.room.withTransaction
import com.gpo.yoin.data.local.InboxEntryRow
import com.gpo.yoin.data.local.YoinDatabase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** An entry found on this month-day [yearsAgo] years ago (回响 / Echoes: "N 年前的今天 · 你发现了"). */
data class InboxFind(val entry: InboxEntry, val yearsAgo: Int)

/**
 * The Inbox's store (Room, this device only). Every write that changes the list is one transaction:
 *
 * - [add] puts a draft on top. The same thing added again ([InboxDedupe]) is the same row brought to the top,
 *   not a second one. Past the cap ([InboxCapacity.limit]), the oldest listed entries roll off, quietly: the add
 *   itself never fails for room.
 * - [markInLibrary] takes an entry out of the list once it went to a library; [restore] puts it back (the
 *   library write failed).
 * - [undo] reverts one [add]: a new entry goes, a re-added one goes back to where it was, and whatever the add
 *   pushed off comes back.
 *
 * - [archive] takes an entry out by hand: kept under 已归档 on the unlimited Inbox, gone on the free one.
 *
 * Rows that leave the list are kept with their state, so 回响 can still say when something was found ([findsOn]).
 */
class InboxRepository(
    private val database: YoinDatabase,
    private val entitlement: InboxEntitlement = InboxEntitlement.Free,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val dao get() = database.inboxDao()

    /** The cap in force now, or null for the unlimited Inbox. */
    fun limit(): Int? = InboxCapacity.limit(entitlement)

    /** The list, newest first, each entry with its matches. */
    val items: Flow<List<InboxItem>> = combine(dao.observeListed(), dao.observeListedMatches()) { rows, matchRows ->
        val byEntry = matchRows.groupBy { it.entryId }
        rows.map { row ->
            InboxItem(
                entry = row.toEntry(),
                matches = byEntry[row.id].orEmpty().associate { it.profileId to it.toMatch() },
            )
        }
    }.distinctUntilChanged()

    /** The unlimited Inbox's archive (newest archived first); always empty on the free Inbox. */
    val archived: Flow<List<InboxEntry>> = combine(dao.observeArchived(), entitlement.unlimitedChanges()) { rows, unlimited ->
        if (unlimited) rows.map { it.toEntry() } else emptyList()
    }.distinctUntilChanged()

    /** [limit] as it changes. */
    val limits: Flow<Int?> = entitlement.unlimitedChanges().map { if (it) null else InboxCapacity.FREE_LIMIT }

    fun changes(): Flow<Long> = dao.changes()

    /**
     * Takes [id] out of the list. On the unlimited Inbox it is kept under 已归档; on the free one it is gone for good
     * (the row stays only as 回响's date, never shown or searched again). Either way [undoArchive] puts it back.
     */
    suspend fun archive(id: String): InboxArchiveResult? = database.withTransaction {
        val row = dao.byId(id)?.takeIf { it.state == InboxEntryRow.STATE_INBOX } ?: return@withTransaction null
        val kept = entitlement.isUnlimited()
        dao.setState(id, if (kept) InboxEntryRow.STATE_ARCHIVED else InboxEntryRow.STATE_DISCARDED, clock())
        if (!kept) dao.deleteMatches(id)
        InboxArchiveResult(id, kept, row)
    }

    /** The archive undone: the entry back where it was in the list (the cap applied again). */
    suspend fun undoArchive(result: InboxArchiveResult) = database.withTransaction {
        dao.upsert(result.previous)
        evictOverflow(clock())
    }

    /** An archived entry back on top of the list (the unlimited Inbox's 已归档 and search). */
    suspend fun unarchive(id: String) = database.withTransaction {
        val row = dao.byId(id)?.takeIf { it.state == InboxEntryRow.STATE_ARCHIVED } ?: return@withTransaction
        val now = clock()
        dao.upsert(row.copy(state = InboxEntryRow.STATE_INBOX, listedAt = now, updatedAt = now))
        evictOverflow(now)
    }

    /** Archived entries whose title, artist or album hold every word of [query] (the unlimited Inbox only). */
    suspend fun searchArchived(query: String): List<InboxEntry> {
        if (!entitlement.isUnlimited() || query.isBlank()) return emptyList()
        return dao.archived()
            .filter { InboxDedupe.matches(query, it.title, it.artist, it.album) }
            .sortedByDescending { it.updatedAt }
            .map { it.toEntry() }
    }

    suspend fun entry(id: String): InboxEntry? = dao.byId(id)?.toEntry()

    /** Whether [kind] [title] by [artist] is listed now (the "+" sheet's 已在收件箱). */
    suspend fun isListed(kind: InboxKind, title: String, artist: String): Boolean =
        dao.byDedupeKey(InboxDedupe.key(kind, title, artist))?.state == InboxEntryRow.STATE_INBOX

    suspend fun listedKeys(): Set<String> = dao.listed().mapTo(HashSet()) { it.dedupeKey }

    suspend fun add(draft: InboxDraft): InboxAddResult = database.withTransaction {
        val now = clock()
        val key = InboxDedupe.key(draft.kind, draft.title, draft.artist)
        val existing = dao.byDedupeKey(key)
        val id = existing?.id ?: newId()
        val row = InboxEntryRow(
            id = id,
            kind = draft.kind.token,
            title = draft.title.trim(),
            artist = draft.artist.trim(),
            album = draft.album ?: existing?.album,
            artworkUrl = draft.artworkUrl ?: existing?.artworkUrl,
            coverKey = if (draft.coverKey != null) draft.coverKey else existing?.coverKey,
            coverProfileId = if (draft.coverKey != null) draft.coverProfileId else existing?.coverProfileId,
            isrc = draft.isrc ?: existing?.isrc,
            upc = draft.upc ?: existing?.upc,
            durationSec = draft.durationSec ?: existing?.durationSec,
            origin = draft.origin.token,
            originService = draft.originService,
            originProvider = draft.originProvider ?: existing?.originProvider,
            originId = draft.originId ?: existing?.originId,
            dedupeKey = key,
            state = InboxEntryRow.STATE_INBOX,
            // First found stays first found: 回响's date.
            addedAt = existing?.addedAt ?: now,
            listedAt = now,
            updatedAt = now,
        )
        dao.upsert(row)
        draft.known?.let { known -> dao.upsertMatch(known.match.toRow(id, known.profileId, now)) }
        InboxAddResult(entryId = id, created = existing == null, previous = existing, evicted = evictOverflow(now))
    }

    /** Rolls the oldest listed entries off until the list fits the cap; returns them as they were. */
    private suspend fun evictOverflow(now: Long): List<InboxEntryRow> {
        val limit = limit() ?: return emptyList()
        val listed = dao.listedOldestFirst()
        var load = listed.sumOf { InboxCapacity.weightOf(InboxKind.of(it.kind)) }
        val evicted = ArrayList<InboxEntryRow>()
        for (row in listed) {
            if (load <= limit) break
            dao.setState(row.id, InboxEntryRow.STATE_EVICTED, now)
            evicted += row
            load -= InboxCapacity.weightOf(InboxKind.of(row.kind))
        }
        return evicted
    }

    suspend fun undo(result: InboxAddResult) = database.withTransaction {
        if (result.created) {
            dao.deleteMatches(result.entryId)
            dao.delete(result.entryId)
        } else {
            result.previous?.let { dao.upsert(it) }
        }
        result.evicted.forEach { dao.upsert(it) }
    }

    suspend fun markInLibrary(id: String) = dao.setState(id, InboxEntryRow.STATE_LIBRARY, clock())

    /** Back in the list where it was (a library write that failed). */
    suspend fun restore(id: String) = database.withTransaction {
        dao.setState(id, InboxEntryRow.STATE_INBOX, clock())
        evictOverflow(clock())
    }

    suspend fun saveMatch(entryId: String, profileId: String, match: InboxMatch) {
        if (dao.byId(entryId) == null) return
        dao.upsertMatch(match.toRow(entryId, profileId, clock()))
    }

    suspend fun matches(entryId: String): Map<String, InboxMatch> =
        dao.matches(entryId).associate { it.profileId to it.toMatch() }

    /** Fills a cover in when an entry had none it could show (a match found one). */
    suspend fun fillArtwork(entryId: String, artworkUrl: String) = database.withTransaction {
        val row = dao.byId(entryId) ?: return@withTransaction
        if (row.artworkUrl == null) dao.upsert(row.copy(artworkUrl = artworkUrl))
    }

    /** Drops what accounts since removed had matched. */
    suspend fun forgetProfilesExcept(profileIds: List<String>) = dao.deleteMatchesOfOtherProfiles(profileIds)

    /**
     * Entries first found on [date]'s month-day in an earlier year, in [zone] (Feb 29 finds show on a common
     * year's Feb 28), the most recent year first.
     */
    suspend fun findsOn(date: LocalDate, zone: ZoneId): List<InboxFind> {
        val leapFallback = date.monthValue == 2 && date.dayOfMonth == 28 && !date.isLeapYear
        return dao.all().mapNotNull { row ->
            val found = Instant.ofEpochMilli(row.addedAt).atZone(zone).toLocalDate()
            val sameDay = found.monthValue == date.monthValue &&
                (found.dayOfMonth == date.dayOfMonth || (leapFallback && found.dayOfMonth == 29))
            if (!sameDay || found.year >= date.year) null else InboxFind(row.toEntry(), date.year - found.year)
        }.sortedBy { it.yearsAgo }
    }
}
