package com.gpo.yoin.data.echoes

import com.gpo.yoin.data.inbox.InboxFind
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.memory.LedgerAlbumLookup
import com.gpo.yoin.data.memory.MemoryLedgerRows
import com.gpo.yoin.data.memory.buildMemoryLedger
import com.gpo.yoin.data.memory.memoryCopyDirections
import com.gpo.yoin.shared.echoes.EchoDate
import com.gpo.yoin.shared.echoes.EchoListen
import com.gpo.yoin.shared.echoes.EchoRelease
import com.gpo.yoin.shared.echoes.EchoesDay
import com.gpo.yoin.shared.echoes.YoinEchoes
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * 回响 / Echoes' day, read from this device only (docs/design.md › 回响): the writings of every account (the memory
 * ledger's rows, filtered to this month-day before the ledger names their albums), the library albums released
 * on this month-day (library_album_dates, one indexed read), and Yoin's own plays on this month-day in each past
 * year. The rules — Feb 29, ranking, the listened-day fallback, the empty day's next anniversary — are
 * :shared's [YoinEchoes].
 *
 * [profileIds] are the accounts that still exist, the one in use first (its copy of an album saved twice wins).
 */
class EchoesRepository(
    private val database: YoinDatabase,
    private val profileIds: suspend () -> List<String>,
    private val lookup: LedgerAlbumLookup = LedgerAlbumLookup { _, _, _ -> null },
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    // Today in [zone]; tests fix it.
    private val clock: (ZoneId) -> LocalDate = { LocalDate.now(it) },
) {

    fun today(): LocalDate = clock(zone())

    /** Changes whenever anything a day is read from does (the value means nothing). */
    fun changes(): Flow<Long> = combine(
        database.memoryLedgerDao().changes(),
        database.libraryAlbumDateDao().changes(),
        database.echoesDao().playChanges(),
    ) { a, b, c -> a + 31 * b + 961 * c }

    /**
     * The Inbox's finds on [date]'s month-day in past years ("N 年前的今天 · 你发现了", strings `inbox_echo_eyebrow`).
     * Data only for now: [day] doesn't rank them in, as :shared's [YoinEchoes] has no kind for them yet.
     */
    suspend fun inboxFinds(date: LocalDate = today()): List<InboxFind> = InboxRepository(database).findsOn(date, zone())

    suspend fun day(date: LocalDate = today()): EchoesDay {
        val zone = zone()
        val today = date.toEchoDate()
        val accounts = profileIds()
        val counted = accounts.toHashSet()
        val days = YoinEchoes.queryDays(today)
        val writings = writings(today, counted, zone)
        val releases = releases(days, accounts, counted)
        val listens = listens(date, days, zone)
        val day = YoinEchoes.day(today, writings, releases, listens)
        if (!day.isEmpty) return day
        val all = database.libraryAlbumDateDao().dayPrecise()
            .filter { it.profileId in counted }
            .sortedBy { accounts.indexOf(it.profileId) }
            .mapNotNull { it.toEchoRelease() }
        return day.copy(upcoming = YoinEchoes.upcoming(today, all))
    }

    private suspend fun writings(today: EchoDate, counted: Set<String>, zone: ZoneId) =
        database.memoryLedgerDao().let { dao ->
            fun on(at: Long) = YoinEchoes.onThisDay(at.toEchoDate(zone), today)
            val albumNotes = dao.albumNotes()
            val songNotes = dao.songNotes()
            val rows = MemoryLedgerRows(
                albumNotes = albumNotes.filter { on(it.createdAt) },
                songNotes = songNotes.filter { on(it.note.createdAt) },
                albumRatings = dao.albumRatings().filter { rating ->
                    on(rating.updatedAt) || rating.reviewUpdatedAt?.let(::on) == true
                },
                trackRatings = dao.trackRatings().filter { on(it.updatedAt) },
                albumFacts = dao.albumFacts(),
            )
            val copied = memoryCopyDirections(albumNotes, songNotes, counted)
            buildMemoryLedger(rows, counted, lookup = lookup, copied = copied).mapNotNull { it.toEchoWriting(zone) }
        }

    private suspend fun releases(days: List<EchoDate>, accounts: List<String>, counted: Set<String>): List<EchoRelease> {
        val dao = database.libraryAlbumDateDao()
        return days.groupBy { it.month }
            .flatMap { (month, onMonth) -> dao.onMonthDays(month, onMonth.map { it.day }) }
            .filter { it.profileId in counted }
            .sortedBy { accounts.indexOf(it.profileId) }
            .mapNotNull { it.toEchoRelease() }
    }

    /** Each past year's plays on this month-day (and on Feb 29 when today is a common year's Feb 28). */
    private suspend fun listens(date: LocalDate, days: List<EchoDate>, zone: ZoneId): List<EchoListen> {
        val dao = database.echoesDao()
        val first = dao.firstPlayAt() ?: return emptyList()
        val firstYear = first.toEchoDate(zone).year
        val out = ArrayList<EchoListen>()
        for (year in firstYear until date.year) {
            for (day in days) {
                val on = runCatching { LocalDate.of(year, day.month, day.day) }.getOrNull() ?: continue
                val from = on.atStartOfDay(zone).toInstant().toEpochMilli()
                val to = on.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                dao.albumPlays(from, to).forEach { out += it.toEchoListen(on.toEchoDate()) }
            }
        }
        return out
    }
}
