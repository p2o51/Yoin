import Foundation
import FoundationModels
import Observation
import os
import UIKit
import YoinShared

/// The on-device model as the cards care about it (Android NanoStatus).
enum OnDeviceModelStatus: String, Sendable {
    case available
    /// Apple Intelligence is off in Settings.
    case notEnabled
    /// The system is still fetching the model.
    case notReady
    /// This device can't run it.
    case unsupported
}

/// One answer from the model, with its refusals spelled out (Android NanoAnswer).
enum OnDeviceAnswer: Sendable, Equatable {
    case text(String)
    /// Rate limited or busy: back off.
    case busy
    case failed
}

/// The model seam, so the processor is testable without Apple Intelligence.
protocol LyricHighlightModel: Sendable {
    func status() -> OnDeviceModelStatus
    func answer(_ prompt: String) async -> OnDeviceAnswer
    var name: String { get }
}

/// Apple Intelligence's on-device model (FoundationModels). One short question per song.
struct AppleOnDeviceLyricModel: LyricHighlightModel {
    var name: String { "apple-on-device" }

    func status() -> OnDeviceModelStatus { .current() }

    func answer(_ prompt: String) async -> OnDeviceAnswer {
        let session = LanguageModelSession(instructions: LyricHighlightPrompt.instructions)
        do {
            let r = try await session.respond(to: prompt, options: GenerationOptions(
                temperature: 0.2, maximumResponseTokens: LyricHighlightPrompt.maxOutputTokens))
            let text = r.content.trimmingCharacters(in: .whitespacesAndNewlines)
            return text.isEmpty ? .failed : .text(text)
        } catch let e as LanguageModelSession.GenerationError {
            switch e {
            case .rateLimited, .concurrentRequests: return .busy
            default: return .failed
            }
        } catch {
            return .failed
        }
    }
}

/// Picks lyric cards with the on-device model, a few songs at a time, only while Yoin is in front (Android
/// LyricHighlightProcessor): the song playing first, then the selector's queue. Nothing runs on Low Power
/// Mode, a warm device, or a low battery that isn't charging; the budget caps the day. Each visit first makes
/// today's Home greetings if they're due (Android runDailyGreetings), with the same guards and budget.
@MainActor
@Observable
final class LyricHighlightProcessor {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    static let shared = LyricHighlightProcessor(model: AppleOnDeviceLyricModel())

    private(set) var status: OnDeviceModelStatus?
    @ObservationIgnored let model: any LyricHighlightModel
    /// Home's greetings (and nothing else here) ask this one.
    @ObservationIgnored let textModel: any OnDeviceTextModel
    @ObservationIgnored private let store: LyricHighlightStore
    @ObservationIgnored private let greetings: HomeGreetingStore
    /// The visit under way or waiting to start, and the account it is for.
    @ObservationIgnored private var visit: Task<Void, Never>?
    @ObservationIgnored private var visitProfileId: String?
    /// The visit started last: cancelled, it may still be letting go of the model.
    @ObservationIgnored private var lastVisit: Task<Void, Never>?
    @ObservationIgnored private var visitCount = 0
    @ObservationIgnored private let inUse: @MainActor (AppModel) -> InUse?
    @ObservationIgnored private let delay: Duration
    @ObservationIgnored private let trace: @MainActor (String) -> Void
    /// The reason no visit could start, noted once until it changes: Yoin asks again on every return to the front.
    @ObservationIgnored private var notedNoVisit: String?
    private static let log = Logger(subsystem: "com.gpo.yoin", category: "LyricHighlights")

    /// The account in use; [account] is nil while its library isn't connected.
    struct InUse {
        var profileId: String
        var account: LedgerAccount?
    }

    static func accountInUse(_ app: AppModel) -> InUse? {
        app.profiles.active.map { InUse(profileId: $0.id, account: app.store.isReal ? MemoryLedgerSource.account(of: $0) : nil) }
    }

    static let startDelay: Duration = .seconds(10)
    static let retryUnusableAfterMs: Int64 = 30 * LyricHighlightSelector.dayMs
    static let minBattery: Float = 0.3

    init(model: any LyricHighlightModel, textModel: any OnDeviceTextModel = AppleOnDeviceTextModel(),
         store: LyricHighlightStore? = nil, greetings: HomeGreetingStore? = nil,
         inUse: @escaping @MainActor (AppModel) -> InUse? = LyricHighlightProcessor.accountInUse,
         startDelay: Duration = LyricHighlightProcessor.startDelay,
         trace: @escaping @MainActor (String) -> Void = { PlayTrace.log($0) }) {
        self.model = model
        self.textModel = textModel
        self.store = store ?? .shared
        self.greetings = greetings ?? .shared
        self.inUse = inUse
        delay = startDelay
        self.trace = trace
    }

    /// Why Home has a line or not, once a visit (in the evening once more for the next day): in the exported log
    /// (PlayTrace) and the system log (no names, no account id, no text), so a phone can tell (Android noteGreetings).
    private func noteGreetings(_ outcome: String, provider: String?, passed: Int? = nil, occasion: String? = nil) {
        let line = YoinOnDeviceAi.shared.greetingTraceLine(outcome: outcome, slot: greetings.slotNow(), provider: provider,
                                                           passed: passed.map { KotlinInt(int: Int32($0)) }, occasion: occasion)
        trace(line)
        Self.log.info("\(line, privacy: .public)")
    }

    /// Asks the system again (Labs opening, its "Check again"); costs no inference.
    @discardableResult
    func checkNow() -> OnDeviceModelStatus {
        let s = model.status()
        status = s
        return s
    }

    /// Yoin came to the front, or another account came into use there: a visit after the start delay. One under way
    /// for the same account goes on; one for another account ends (Android watchAccount). Yoin going to the
    /// background stops it.
    func appBecameActive(_ app: AppModel = .shared) {
        checkNow()
        guard visit == nil || visitProfileId != inUse(app)?.profileId else { return }
        startVisit(app)
    }

    /// Ends the visit under way, if any, and starts one from the beginning. Only one works at a time: the new one
    /// waits until the last has let go of the model.
    private func startVisit(_ app: AppModel) {
        visit?.cancel()
        visit = nil
        let noVisit = !store.greetingsEnabled ? "skipped: switch off"
            : status != .available ? "skipped: model \(status)" : nil
        guard store.optedIn || store.greetingsEnabled, status == .available else {
            if let noVisit, noVisit != notedNoVisit { noteGreetings(noVisit, provider: inUse(app)?.account?.provider) }
            notedNoVisit = noVisit
            return
        }
        notedNoVisit = nil
        visitCount += 1
        let count = visitCount
        let last = lastVisit
        let account = inUse(app)
        visitProfileId = account?.profileId
        let provider = account?.account?.provider
        let task = Task { [weak self, delay] in
            await last?.value
            // Cancelled while waiting, the sleep throws: a visit that was stopped never reaches the model.
            if (try? await Task.sleep(for: delay)) != nil {
                await self?.runVisit(app)
            } else if let self, self.store.greetingsEnabled {
                self.noteGreetings("stopped before it began", provider: provider)
            }
            if let self, self.visitCount == count { self.visit = nil }
        }
        visit = task
        lastVisit = task
    }

    func appResignedActive() {
        visit?.cancel()
        visit = nil
    }

    /// Labs' Lyric Cards switch: on starts a visit now; off stops the model at once (unless the greetings
    /// still want it, Android setOptedIn).
    func setOptedIn(_ on: Bool) {
        store.optedIn = on
        store.introSeen = true
        if on { appBecameActive() } else if !store.greetingsEnabled { appResignedActive() }
    }

    /// The Lyric Cards intro's "Turn on" (Android optIn): the cards on, and the greeting and suggested-question
    /// switches with them unless the listener has set those already.
    func optIn() {
        if !store.hasSet(LyricHighlightStore.greetingsKey) { store.greetingsEnabled = true }
        if !store.hasSet(LyricHighlightStore.followUpsKey) { store.aboutFollowUpsEnabled = true }
        setOptedIn(true)
    }

    /// Labs' Home greeting switch: on starts a visit now; off stops one that only the greetings wanted.
    func setGreetingsEnabled(_ on: Bool) {
        store.greetingsEnabled = on
        if on {
            // Not appBecameActive: a visit under way is past the greetings and would skip them.
            checkNow()
            startVisit(.shared)
        } else if !store.optedIn {
            appResignedActive()
        }
    }

    /// Labs' Suggested questions switch (read by AboutFollowUpGenerator when Ask opens).
    func setAboutFollowUpsEnabled(_ on: Bool) {
        store.aboutFollowUpsEnabled = on
    }

    private func deviceIsRelaxed() -> Bool {
        let info = ProcessInfo.processInfo
        if info.isLowPowerModeEnabled { return false }
        if info.thermalState.rawValue >= ProcessInfo.ThermalState.serious.rawValue { return false }
        let device = UIDevice.current
        device.isBatteryMonitoringEnabled = true
        if device.batteryState == .charging || device.batteryState == .full || device.batteryLevel < 0 { return true }
        return device.batteryLevel >= Self.minBattery
    }

    private struct Entry {
        var provider: String
        var scope: String?
        var songId: String
        var title: String
        var artist: String
        var album: String
        var albumId: String
        var coverKey: String?
        var durationMs: Int64
    }

    private func runVisit(_ app: AppModel) async {
        guard let now = inUse(app), let account = now.account else {
            if store.greetingsEnabled { noteGreetings("skipped: account not ready", provider: nil) }
            return
        }
        // Today's 3-slot Home greetings once a day, before the lyric queue, so the next launch opens with them.
        if store.greetingsEnabled {
            guard await runDailyGreetings(profileId: now.profileId, account: account) else { return }
            // In the evening the next day's too: its first opening is over before a visit could write a line.
            if greetings.writesNextDay(), store.greetingsEnabled {
                guard await runNextDayGreetings(profileId: now.profileId, account: account) else { return }
            }
        } else {
            noteGreetings("skipped: switch off", provider: account.provider)
        }
        guard store.optedIn, !Task.isCancelled else { return }
        var done = 0
        for entry in await queue(app, account: account) {
            guard !Task.isCancelled, done < LyricHighlightBudget.perVisitLimit, deviceIsRelaxed() else { break }
            let now = Self.nowMs
            guard store.budget.allowsLyrics(now: now, today: Self.today(now)) else { break }
            // Switched accounts mid-visit: the rest of the queue belongs to the old one.
            guard inUse(app)?.account == account else { break }
            switch await process(entry, app: app) {
            case .stop: return
            case .picked, .unusable: done += 1
            case .skipped: break
            }
            try? await Task.sleep(for: .milliseconds(LyricHighlightBudget.gapMs))
        }
    }

    private enum Outcome { case picked, unusable, skipped, stop }

    /// Android runDailyGreetings: false stops the visit (warm device, low battery, the budget spent, the model
    /// busy). A language the model doesn't write leaves Home on its static greeting and the visit carries on.
    func runDailyGreetings(profileId: String, account: LedgerAccount) async -> Bool {
        let provider = account.provider
        guard greetings.needsGeneration(profileId: profileId) else {
            noteGreetings(greetings.idleReason(profileId: profileId), provider: provider)
            return true
        }
        return await askForGreetings(provider: provider, allowed: store.budget.allows,
                                     idle: { self.greetings.idleReason(profileId: profileId) }) { now in
            let cues = HomeGreetingCues.load(account: account, now: now)
            return await self.greetings.generateIfNeeded(profileId: profileId, cues: cues, model: self.textModel)
        }
    }

    /// The next day's lines, once today's own are settled (shared nextDaySkip; Android runNextDayGreetings); a log
    /// line of its own.
    func runNextDayGreetings(profileId: String, account: LedgerAccount) async -> Bool {
        let provider = account.provider
        if let reason = greetings.nextDaySkip(profileId: profileId) {
            noteGreetings(Self.nextDay + reason, provider: provider)
            return true
        }
        return await askForGreetings(provider: provider, allowed: store.budget.allowsNextDay,
                                     idle: { self.greetings.nextDaySkip(profileId: profileId) ?? "skipped: past midnight" },
                                     about: Self.nextDay) { now in
            // Read as they will stand a day later: "not heard for two weeks" counts to then.
            let cues = HomeGreetingCues.load(account: account, now: now + LyricHighlightSelector.dayMs)
            return await self.greetings.generateNextDay(profileId: profileId, cues: cues, model: self.textModel)
        }
    }

    /// Before what came of the next day's greetings, in the log.
    private static let nextDay = "next day "

    /// One [ask] under the visit's guards, its log line (after [about]) and its cost; false ends the visit.
    private func askForGreetings(provider: String, allowed: (Int64, Int64) -> Bool, idle: () -> String,
                                 about: String = "", ask: (Int64) async -> HomeGreetingStore.Outcome) async -> Bool {
        guard textModel.supportsLanguage(OnDeviceLanguage.app) else {
            noteGreetings(about + "skipped: the model doesn't write this language", provider: provider)
            return true
        }
        guard deviceIsRelaxed() else {
            noteGreetings(about + "skipped: phone warm, Low Power Mode or low battery", provider: provider)
            return false
        }
        let now = Self.nowMs
        guard allowed(now, Self.today(now)) else {
            noteGreetings(about + "skipped: today's budget is spent or the model asked to wait", provider: provider)
            return false
        }
        let outcome = await ask(now)
        let said = switch outcome {
        case .alreadyReady: idle()
        case .failed where Task.isCancelled: "stopped while the model wrote"
        default: String(describing: outcome)
        }
        noteGreetings(about + said, provider: provider, passed: greetings.lastPassed, occasion: greetings.lastOccasion)
        switch outcome {
        case .generated, .unusable:
            store.budget = store.budget.afterSuccess(today: Self.today(Self.nowMs))
            try? await Task.sleep(for: .milliseconds(LyricHighlightBudget.gapMs))
            return !Task.isCancelled
        case .busy:
            store.budget = store.budget.afterBusy(now: Self.nowMs, today: Self.today(Self.nowMs))
            return false
        case .alreadyReady, .failed:
            return !Task.isCancelled
        }
    }

    /// The song playing now, then the selector's mix of heavy rotation, rediscover and fresh.
    private func queue(_ app: AppModel, account: LedgerAccount) async -> [Entry] {
        let now = Self.nowMs
        let settled = store.settled(provider: account.provider, scope: account.scope,
                                    retryAfter: now - Self.retryUnusableAfterMs)
        var out: [Entry] = []
        let t = app.player.currentTrack
        if let t, t.provider == account.provider, !settled.contains(t.id) {
            out.append(Entry(provider: t.provider, scope: account.scope, songId: t.id, title: t.title, artist: t.artist,
                             album: t.album, albumId: t.albumId ?? "", coverKey: LibraryStore.coverKey(t.coverURL, provider: t.provider),
                             durationMs: Int64(t.durationSec * 1000)))
        }
        let plays = HistoryStore.shared.plays(scope: MemoryLedgerSource.historyScope(account), provider: account.provider)
        let notes = NotesStore.shared.notes.filter { $0.provider == account.provider }
        let ratings = LocalRatings.shared
        let signals = Self.signals(plays: plays, noteCount: Dictionary(grouping: notes, by: \.trackId).mapValues(\.count),
                                   rating: { ratings.rating(provider: account.provider, songId: $0) }, now: now)
        var last: [String: PlayEvent] = [:]
        for p in plays where (last[p.songId]?.startedAt ?? .min) < p.startedAt { last[p.songId] = p }
        // Unplayed tracks from the best-rated albums whose track lists are loaded.
        var fresh: [LyricHighlightSelector.FreshTrack] = []
        var freshEntries: [String: Entry] = [:]
        let rated = AlbumMemoryStore.shared.albums.values.filter { $0.provider == account.provider && $0.rating >= 7 }
            .sorted { $0.rating > $1.rating }.prefix(3)
        for r in rated {
            if app.store.albumDetails[r.albumId] == nil { await app.store.loadAlbum(r.albumId) }
            guard let album = app.store.albumDetails[r.albumId] else { continue }
            for track in album.tracks.prefix(4) where last[track.id.rawId] == nil {
                fresh.append(.init(songId: track.id.rawId, albumRating: r.rating))
                freshEntries[track.id.rawId] = entry(track, album, account)
            }
        }
        let pools = LyricHighlightSelector.pools(signals, fresh: fresh, now: now)
        let skip = settled.union(out.map(\.songId))
        for c in LyricHighlightSelector.processingQueue(pools, skip: skip, limit: LyricHighlightBudget.perVisitLimit * 2) {
            if let p = last[c.songId] {
                out.append(Entry(provider: p.provider, scope: account.scope, songId: p.songId, title: p.title, artist: p.artist,
                                 album: p.album, albumId: p.albumId ?? "", coverKey: p.coverKey,
                                 durationMs: Int64(p.durationSec * 1000)))
            } else if let e = freshEntries[c.songId] {
                out.append(e)
            }
        }
        // Nothing heard here yet: start from the server's own lists, so the section isn't empty for days.
        if out.isEmpty, let lists = app.store.homeLists {
            for album in (lists.frequent + lists.recent).prefix(4) {
                if app.store.albumDetails[album.id.rawId] == nil { await app.store.loadAlbum(album.id.rawId) }
                guard let a = app.store.albumDetails[album.id.rawId] else { continue }
                for t in a.tracks.shuffled().prefix(2) where !settled.contains(t.id.rawId) { out.append(entry(t, a, account)) }
            }
        }
        return out
    }

    private func entry(_ t: Track, _ a: Album, _ account: LedgerAccount) -> Entry {
        Entry(provider: account.provider, scope: account.scope, songId: t.id.rawId, title: t.title, artist: t.artist ?? a.artist,
              album: a.title, albumId: a.id.rawId, coverKey: LibraryStore.coverKey(a.palette.cover?.url, provider: account.provider),
              durationMs: Int64(t.durationSec) * 1000)
    }

    /// How each card's song has been heard, by card (Android's card kind, `bucketOf` for the song shown): the
    /// listener's own pick, heavy rotation, or one not heard in a while; none for a song not heard yet.
    func kinds(of cards: [LyricHighlightRow], account: LedgerAccount) -> [String: LyricHighlightSelector.Bucket] {
        let ids = Set(cards.map(\.songId))
        let plays = HistoryStore.shared.plays(scope: MemoryLedgerSource.historyScope(account), provider: account.provider)
            .filter { ids.contains($0.songId) }
        let notes = NotesStore.shared.notes.filter { $0.provider == account.provider && ids.contains($0.trackId) }
        let ratings = LocalRatings.shared
        let signals = Self.signals(plays: plays, noteCount: Dictionary(grouping: notes, by: \.trackId).mapValues(\.count),
                                   rating: { ratings.rating(provider: account.provider, songId: $0) }, now: Self.nowMs)
        return Self.kinds(of: cards, signals: signals, now: Self.nowMs)
    }

    nonisolated static func kinds(of cards: [LyricHighlightRow], signals: [LyricHighlightSelector.SongSignal],
                                  now: Int64) -> [String: LyricHighlightSelector.Bucket] {
        let bySong = Dictionary(signals.map { ($0.songId, $0) }, uniquingKeysWith: { a, _ in a })
        var out: [String: LyricHighlightSelector.Bucket] = [:]
        for card in cards {
            // A song not heard yet (the selector's fresh pool) names no way it was heard.
            let heard = LyricHighlightSelector.bucket(of: bySong[card.songId], now: now)
            out[card.id] = card.isUserPick ? .user : heard == .fresh ? nil : heard
        }
        return out
    }

    /// Play history turned into the selector's signals (Android LyricHighlightSignals).
    nonisolated static func signals(plays: [PlayEvent], noteCount: [String: Int], rating: (String) -> Double?,
                                    now: Int64) -> [LyricHighlightSelector.SongSignal] {
        var bySong: [String: (count: Int, last: Int64, heat: Double)] = [:]
        for p in plays {
            var s = bySong[p.songId] ?? (0, 0, 0)
            if p.completed { s.count += 1 }
            s.last = max(s.last, p.startedAt)
            let fraction = p.durationSec > 0 ? p.listenedSec / p.durationSec : (p.completed ? 1 : 0)
            s.heat += LyricHighlightSelector.heat(playedAt: p.startedAt, completed: p.completed ? max(fraction, 0.5) : fraction, now: now)
            bySong[p.songId] = s
        }
        return bySong.map { id, s in
            .init(songId: id, playCount: s.count, lastPlayedAt: s.last, heat: s.heat, rating: rating(id),
                  noteCount: noteCount[id] ?? 0)
        }
    }

    private func process(_ e: Entry, app: AppModel) async -> Outcome {
        let fetched: [(text: String, startMs: Int64?)]?
        do {
            fetched = try await Self.lyrics(e.provider, e.songId, title: e.title, artist: e.artist, durationMs: e.durationMs,
                                            client: app.store.client, plex: app.store.plex)
        } catch {
            return .stop
        }
        let base = LyricHighlightRow(provider: e.provider, scope: e.scope, songId: e.songId, title: e.title, artist: e.artist,
                                     album: e.album, albumId: e.albumId, coverKey: e.coverKey, durationMs: e.durationMs,
                                     text: nil, startMs: nil, fingerprint: nil, model: nil, attemptedAt: Self.nowMs)
        guard let fetched, let prepared = LyricHighlightPrompt.prepare(fetched) else {
            store.save(base)
            return .unusable
        }
        if let existing = store.row(provider: e.provider, scope: e.scope, songId: e.songId),
           existing.isUserPick || (existing.text != nil && existing.fingerprint == prepared.fingerprint) { return .skipped }
        let prompt = LyricHighlightPrompt.userPrompt(title: e.title, artist: e.artist, prepared)
        let now = Self.nowMs
        switch await model.answer(prompt) {
        case .text(let answer):
            store.budget = store.budget.afterSuccess(today: Self.today(now))
            guard !Task.isCancelled else { return .stop }
            var row = base
            row.fingerprint = prepared.fingerprint
            row.model = model.name
            if let pick = LyricHighlightPrompt.parse(answer, prepared) {
                row.text = pick.text
                row.startMs = pick.startMs
                store.save(row)
                return .picked
            }
            store.save(row)
            return .unusable
        case .busy:
            store.budget = store.budget.afterBusy(now: now, today: Self.today(now))
            return .stop
        case .failed:
            return .skipped
        }
    }

    /// The song's lyrics as lines: the listener's chosen or the cached automatic hit first, then the server
    /// (Subsonic, Plex), else the lyric providers. Throws when the network failed (the visit stops).
    static func lyrics(_ provider: String, _ songId: String, title: String, artist: String, durationMs: Int64,
                       client: SubsonicClient?, plex: PlexSource? = nil) async throws -> [(text: String, startMs: Int64?)]? {
        let key = LocalRatings.key(provider: provider, songId: songId)
        let user = LyricsUserStore.shared
        if let lrc = user.chosen(key) ?? user.auto(key)?.lrc {
            let parsed = LrcParser.shared.parse(raw: lrc)
            if !parsed.lines.isEmpty { return lines(parsed) }
        }
        if provider == MediaRef.companion.PROVIDER_SUBSONIC, let client {
            if let l = try await client.lyricsFor(songId: songId, artist: artist, title: title), !l.lines.isEmpty { return lines(l) }
        }
        if provider == PlexSource.provider, let plex, let l = try await plex.lyrics(songId), !l.lines.isEmpty { return lines(l) }
        let ms = durationMs > 0 ? KotlinLong(value: durationMs) : nil
        guard let hit = try await NowPlayingData.shared.registry.autoFetch(title: title, artist: artist, durationMs: ms),
              !hit.lyrics.lines.isEmpty else { return nil }
        return lines(hit.lyrics)
    }

    private static func lines(_ l: Lyrics) -> [(text: String, startMs: Int64?)] {
        l.lines.map { ($0.text, l.synced ? $0.timeMs : nil) }
    }

    /// A line the listener shared or saved from the lyrics page: kept as the song's card, over the model's.
    func keepUserPick(_ lines: [String], startMs: Int64?, track t: PlayableTrack, account: LedgerAccount?) {
        guard let account, account.provider == t.provider else { return }
        let text = lines.map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
            .prefix(LyricHighlightStore.maxUserPickLines).joined(separator: "\n")
        guard !text.isEmpty else { return }
        store.save(LyricHighlightRow(provider: t.provider, scope: account.scope, songId: t.id, title: t.title, artist: t.artist,
                                     album: t.album, albumId: t.albumId ?? "",
                                     coverKey: LibraryStore.coverKey(t.coverURL, provider: t.provider),
                                     durationMs: Int64(t.durationSec * 1000), text: text, startMs: startMs,
                                     fingerprint: nil, model: LyricHighlightStore.userPick, attemptedAt: Self.nowMs))
    }

    static var nowMs: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
    static func today(_ now: Int64) -> Int64 {
        LyricHighlightBudget.dayOf(now, utcOffsetSec: TimeZone.current.secondsFromGMT())
    }
}
