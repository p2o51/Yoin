import Foundation
import Network
import Observation
import YoinShared

/*
 * 回响 / Echoes on iOS (Android PR #396, docs/design.md › 回响): on this month-day in every past year, what the
 * listener wrote (every account's ledger: notes, album notes, reviews, scores), the library albums released on it
 * (an anniversary every year), and, for a year with nothing written, what they played that day. Every input is
 * read from this device; the rules (February 29, ranking, the listened-day fallback, Home's four layouts) are
 * :shared's `YoinEchoes`, called as it is (golden echoes.json, replayed by YoinTests/EchoesTests).
 *
 * Here: the iOS rows as the rules' plain values (each timestamp a date in the device's time zone), the release
 * dates kept per account (Android's Room v40 `library_album_dates`), and the source Home reads.
 */

/// The iOS rows as Echoes' inputs. Pure (EchoesTests).
enum EchoesInputs {
    static func date(_ ms: Int64, calendar: Calendar) -> EchoDate {
        date(Date(timeIntervalSince1970: Double(ms) / 1000), calendar: calendar)
    }

    static func date(_ d: Date, calendar: Calendar) -> EchoDate {
        let c = calendar.dateComponents([.year, .month, .day], from: d)
        return EchoDate(year: Int32(c.year ?? 1970), month: Int32(c.month ?? 1), day: Int32(c.day ?? 1))
    }

    /// The month-days [today] reads (`YoinEchoes.queryDays`: today's own, plus February 29 on a common year's
    /// February 28), as `month * 100 + day`.
    static func monthDays(_ today: EchoDate) -> Set<Int> {
        Set(YoinEchoes.shared.queryDays(today: today).map { Int($0.month) * 100 + Int($0.day) })
    }

    /// Whether [d] falls on one of [monthDays] in a year before [today]'s.
    static func echoes(_ d: EchoDate, today: EchoDate, monthDays: Set<Int>) -> Bool {
        d.year < today.year && monthDays.contains(Int(d.month) * 100 + Int(d.day))
    }

    /// A day-precise ISO date ("2024-10-25") as its parts; nil for a year or a month alone.
    static func dayPrecise(_ iso: String?) -> (year: Int, month: Int, day: Int)? {
        guard let iso else { return nil }
        let parts = iso.prefix(10).split(separator: "-")
        guard parts.count == 3, let y = Int(parts[0]), let m = Int(parts[1]), let d = Int(parts[2]),
              (1...12).contains(m), (1...31).contains(d) else { return nil }
        return (y, m, d)
    }

    /// One ledger entry (search's mapping of the iOS ledger, album notes included) as a writing; nil for kinds
    /// 回响 doesn't show (a title is a name, not writing).
    static func writing(_ e: YoinLedgerEntry, calendar: Calendar) -> EchoWriting? {
        let kind: EchoWritingKind
        switch e.kind {
        case .review: kind = .review
        case .albumnote: kind = .albumnote
        case .songnote: kind = .songnote
        case .albumrating: kind = .albumrating
        case .trackrating: kind = .trackrating
        default: return nil
        }
        let songKey = e.songId.map {
            YoinMemorySearch.companion.albumKey(profileId: e.profileId, provider: e.songProvider ?? e.album?.provider ?? "",
                                                albumId: $0)
        }
        return EchoWriting(id: e.id, kind: kind, date: date(e.at, calendar: calendar), at: e.at, albumKey: e.album?.key,
                           albumName: e.album?.name, artist: e.album?.artist, coverKey: e.album?.coverKey,
                           songKey: songKey, trackTitle: e.trackTitle, text: e.text, score: e.score,
                           positionMs: e.positionMs)
    }

    /// The writings on [today]'s month-day in past years.
    static func writings(_ entries: [YoinLedgerEntry], today: EchoDate, calendar: Calendar) -> [EchoWriting] {
        let days = monthDays(today)
        return entries.compactMap { e in
            guard echoes(date(e.at, calendar: calendar), today: today, monthDays: days) else { return nil }
            return writing(e, calendar: calendar)
        }
    }

    /// Yoin's own plays on [today]'s month-day in past years, one per album per day (Android EchoesDao.albumPlays,
    /// every account's): the day's plays of it, its last, its names and cover from that last play. [profileIds]
    /// names each history account (`scope|provider`) by its profile; plays of an account that is gone are left out.
    static func listens(_ plays: [PlayEvent], today: EchoDate, profileIds: [String: String],
                        calendar: Calendar) -> [EchoListen] {
        struct Key: Hashable { var y, m, d: Int32; var profileId, provider, albumId: String }
        struct Tally { var plays = 0; var last: PlayEvent }
        let days = monthDays(today)
        var tallies: [Key: Tally] = [:]
        var order: [Key] = []
        for p in plays {
            guard let albumId = p.albumId, !albumId.isEmpty,
                  let profileId = profileIds["\(p.scope)|\(p.provider)"] else { continue }
            let d = date(p.startedAt, calendar: calendar)
            guard echoes(d, today: today, monthDays: days) else { continue }
            let key = Key(y: d.year, m: d.month, d: d.day, profileId: profileId, provider: p.provider, albumId: albumId)
            if var t = tallies[key] {
                t.plays += 1
                if p.startedAt >= t.last.startedAt { t.last = p }
                tallies[key] = t
            } else {
                tallies[key] = Tally(plays: 1, last: p)
                order.append(key)
            }
        }
        return order.compactMap { k in
            guard let t = tallies[k] else { return nil }
            let albumKey = YoinMemorySearch.companion.albumKey(profileId: k.profileId, provider: k.provider, albumId: k.albumId)
            return EchoListen(date: EchoDate(year: k.y, month: k.m, day: k.d), albumKey: albumKey, albumName: t.last.album,
                              artist: t.last.artist, coverKey: t.last.coverKey?.nonBlank, plays: Int32(t.plays),
                              lastAt: t.last.startedAt)
        }
    }

    /// `profileId|provider|albumId` back into its parts; nil when it isn't one (Android EchoAlbumRef).
    static func ref(_ key: String?) -> (profileId: String, provider: String, rawId: String)? {
        guard let parts = key?.split(separator: "|", maxSplits: 2, omittingEmptySubsequences: false),
              parts.count == 3, !parts.contains(where: \.isEmpty) else { return nil }
        return (String(parts[0]), String(parts[1]), String(parts[2]))
    }
}

// MARK: - Release dates

/// Every account's library albums with a day-precise release date (Android Room v40 `library_album_dates`):
/// what the anniversaries are read from without the network. Written from the account in use's album list
/// (Library's, or the daily read Echoes asks for); kept in `Yoin/echoes_release_dates.json`.
@MainActor
final class EchoesReleaseDates {
    static let shared = EchoesReleaseDates(fileURL: EchoesReleaseDates.defaultURL)

    struct Row: Codable, Hashable, Sendable {
        var albumId: String
        var name: String
        var artist: String
        var coverKey: String?
        var year: Int
        var month: Int
        var day: Int
    }

    struct Account: Codable, Hashable, Sendable {
        var updatedAt: Date
        var rows: [Row]
    }

    static var defaultURL: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return base.appendingPathComponent("Yoin", isDirectory: true).appendingPathComponent("echoes_release_dates.json")
    }

    private let fileURL: URL
    /// Profile id → its albums.
    private(set) var accounts: [String: Account]

    init(fileURL: URL) {
        self.fileURL = fileURL
        accounts = (try? JSONDecoder().decode([String: Account].self, from: Data(contentsOf: fileURL))) ?? [:]
    }

    /// [albums] (an album list as the service gave it) as the rows of [profileId]: only day-precise dates.
    static func rows(_ albums: [Album]) -> [Row] {
        var seen = Set<String>()
        return albums.compactMap { a in
            guard let d = EchoesInputs.dayPrecise(a.releaseDate), seen.insert(a.id.rawId).inserted else { return nil }
            return Row(albumId: a.id.rawId, name: a.titleWithoutVersion, artist: a.artist,
                       coverKey: LibraryStore.coverKey(a.coverURL, provider: a.id.provider),
                       year: d.year, month: d.month, day: d.day)
        }
    }

    /// [profileId]'s whole list read again ([albums], the list as it is now).
    func record(profileId: String, albums: [Album], now: Date = Date()) {
        let rows = Self.rows(albums)
        if accounts[profileId]?.rows == rows {
            accounts[profileId]?.updatedAt = now
        } else {
            accounts[profileId] = Account(updatedAt: now, rows: rows)
        }
        save()
    }

    func updatedAt(_ profileId: String) -> Date? { accounts[profileId]?.updatedAt }

    /// Accounts removed since: their dates go too.
    func keep(only profileIds: Set<String>) {
        let gone = accounts.keys.filter { !profileIds.contains($0) }
        guard !gone.isEmpty else { return }
        gone.forEach { accounts[$0] = nil }
        save()
    }

    /// The releases of [profileOrder]'s accounts (the account in use first: its copy of an album saved twice wins),
    /// only those on [monthDays] (`month * 100 + day`) or, nil, all of them.
    func releases(profileOrder: [String], provider: (String) -> String?, monthDays: Set<Int>?) -> [EchoRelease] {
        profileOrder.flatMap { profileId -> [EchoRelease] in
            guard let account = accounts[profileId], let p = provider(profileId) else { return [] }
            return account.rows.compactMap { r in
                if let monthDays, !monthDays.contains(r.month * 100 + r.day) { return nil }
                return EchoRelease(albumKey: YoinMemorySearch.companion.albumKey(profileId: profileId, provider: p, albumId: r.albumId),
                                   albumName: r.name, artist: r.artist, coverKey: r.coverKey,
                                   released: EchoDate(year: Int32(r.year), month: Int32(r.month), day: Int32(r.day)))
            }
        }
    }

    private func save() {
        let snapshot = accounts
        let url = fileURL
        Task.detached(priority: .utility) {
            guard let data = try? JSONEncoder().encode(snapshot) else { return }
            try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? data.write(to: url, options: .atomic)
        }
    }
}

// MARK: - The source Home reads

/// Home's 回响 for one day: the worded cards, each card's cover, the account in use (what opens).
struct HomeEchoes: Equatable {
    var copy: EchoesCopy
    /// Card key → its cover.
    var covers: [String: CoverPalette]
    var activeProfileId: String?
}

/// Today's echoes (Android EchoesViewModel + EchoesRepository): read when Home shows, after the ledger is read
/// again (a write, a sync, the app coming back), after an account change, and a minute past midnight. Reads only.
@MainActor
@Observable
final class EchoesSource {
    static let shared = EchoesSource()

    private(set) var home: HomeEchoes?
    @ObservationIgnored private var midnight: Task<Void, Never>?
    @ObservationIgnored private var filling = false
    @ObservationIgnored private var path: NWPath?
    @ObservationIgnored private lazy var monitor: NWPathMonitor = {
        let m = NWPathMonitor()
        m.pathUpdateHandler = { [weak self] path in Task { @MainActor in self?.path = path } }
        m.start(queue: DispatchQueue(label: "com.gpo.yoin.echoes-path"))
        return m
    }()

    /// The account a profile's history rows are kept under, as `scope|provider`.
    static func historyKey(_ p: Profile) -> String? {
        guard let a = MemoryLedgerSource.account(of: p) else { return nil }
        return "\(MemoryLedgerSource.historyScope(a))|\(a.provider)"
    }

    /// The provider a profile's albums are in.
    static func provider(_ p: Profile) -> String? { MemoryLedgerSource.account(of: p)?.provider }

    func reload(model: AppModel = .shared, now: Date = Date(), calendar: Calendar = .current) {
        #if DEBUG
        if let demo = EchoesDemo.home(model: model) {
            home = demo
            return
        }
        #endif
        guard model.store.isReal, !model.profiles.profiles.isEmpty else {
            home = nil
            return
        }
        scheduleMidnight(model: model)
        let today = EchoesInputs.date(now, calendar: calendar)
        let profiles = model.profiles.profiles
        let activeId = model.profiles.activeId
        let order = (activeId.map { [$0] } ?? []) + profiles.map(\.id).filter { $0 != activeId }
        var providers: [String: String] = [:]
        var historyIds: [String: String] = [:]
        for p in profiles {
            providers[p.id] = Self.provider(p)
            if let key = Self.historyKey(p) { historyIds[key] = p.id }
        }
        let dates = EchoesReleaseDates.shared
        dates.keep(only: Set(profiles.map(\.id)))
        // The account in use's list as Library holds it now (it may be fresher than the kept rows).
        if let activeId, model.store.phase("albums") == .loaded, !model.store.albums.isEmpty {
            let rows = EchoesReleaseDates.rows(model.store.albums)
            if dates.accounts[activeId]?.rows != rows { dates.record(profileId: activeId, albums: model.store.albums, now: now) }
        }
        let ledger = MemorySearchLedger.current(model: model).snapshot
        let writings = EchoesInputs.writings(ledger.together, today: today, calendar: calendar)
        let monthDays = EchoesInputs.monthDays(today)
        let releases = dates.releases(profileOrder: order, provider: { providers[$0] }, monthDays: monthDays)
        let listens = EchoesInputs.listens(HistoryStore.shared.plays, today: today, profileIds: historyIds, calendar: calendar)
        var day = YoinEchoes.shared.day(today: today, writings: writings, releases: releases, listens: listens)
        if day.isEmpty {
            let all = dates.releases(profileOrder: order, provider: { providers[$0] }, monthDays: nil)
            day = day.doCopy(today: day.today, years: day.years, anniversaries: day.anniversaries, picks: day.picks,
                             upcoming: YoinEchoes.shared.upcoming(today: today, releases: all))
        }
        let copy = EchoesCopy.of(day)
        var covers: [String: CoverPalette] = [:]
        for card in copy.all {
            covers[card.key] = cover(card, ledger: ledger, model: model)
        }
        let next = HomeEchoes(copy: copy, covers: covers, activeProfileId: activeId)
        if next != home { home = next }
    }

    /// A card's cover: the ledger's for a writing (every account's), else the account in use's loaded copy or list,
    /// else its cover key read through that account's server (Subsonic, Plex) or as the artwork URL.
    private func cover(_ card: EchoCard, ledger: SearchLedgerSnapshot, model: AppModel) -> CoverPalette {
        if let key = card.albumKey, let c = ledger.covers[key] { return c }
        guard let ref = EchoesInputs.ref(card.albumKey) else {
            return AppleMusicMapping.palette(card.coverKey.flatMap(URL.init(string:)), key: card.key)
        }
        if ref.profileId == model.profiles.activeId {
            if let d = model.store.album(ref.rawId) { return d.palette }
            if let listed = model.store.albums.first(where: { $0.id.rawId == ref.rawId }) { return listed.palette }
        }
        if ref.provider == AccountScope.subsonicProvider {
            if ref.profileId == model.profiles.activeId { return model.store.placeholderPalette(coverId: card.coverKey ?? ref.rawId) }
            if let signIn = model.profiles.signIn(ref.profileId) {
                let client = SubsonicClient(baseUrl: signIn.baseUrl, username: signIn.username, password: signIn.password)
                return SubsonicMapping(client: client).palette(coverId: card.coverKey ?? ref.rawId)
            }
        }
        if let plex = model.profiles.profile(ref.profileId)?.plexMapping { return plex.palette(coverId: card.coverKey) }
        return AppleMusicMapping.palette(card.coverKey.flatMap(URL.init(string:)), key: card.albumKey ?? card.key)
    }

    /// A minute past local midnight the day is read again (Android EchoesMidnightWorker), while Yoin runs.
    private func scheduleMidnight(model: AppModel) {
        guard midnight == nil else { return }
        midnight = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                let cal = Calendar.current
                let now = Date()
                let next = cal.date(byAdding: .minute, value: 1, to: cal.startOfDay(for: now.addingTimeInterval(86_400))) ?? now
                try? await Task.sleep(for: .seconds(max(next.timeIntervalSince(now), 60)))
                guard !Task.isCancelled else { return }
                self?.reload(model: model)
            }
        }
    }

    /// Once a day, on an unmetered network and not in Low Power Mode, the account in use's album list is read again
    /// so its release dates are there (Android LibraryAlbumDateWorker); the first run fills them.
    func fillReleaseDatesIfDue(model: AppModel = .shared, now: Date = Date()) async {
        _ = monitor
        guard !filling, model.store.isReal, let activeId = model.profiles.activeId else { return }
        if let at = EchoesReleaseDates.shared.updatedAt(activeId), now.timeIntervalSince(at) < 24 * 60 * 60 { return }
        // The path arrives a moment after the monitor starts.
        if path == nil { try? await Task.sleep(for: .seconds(2)) }
        guard let path, path.status == .satisfied, !path.isExpensive, !path.isConstrained,
              !ProcessInfo.processInfo.isLowPowerModeEnabled else { return }
        filling = true
        defer { filling = false }
        await model.store.loadAlbums()
        guard model.profiles.activeId == activeId, model.store.phase("albums") == .loaded, !model.store.albums.isEmpty else { return }
        EchoesReleaseDates.shared.record(profileId: activeId, albums: model.store.albums, now: now)
        reload(model: model)
    }
}
