import Foundation
import Observation

/// One open panel's searches (docs/share-elsewhere.md; Android `ShareElsewhereSession`): every service in [services]
/// is searched at once and fills its own slot as it answers (loading → found / empty / failed / searchOnWeb); a
/// failed service retries alone ([retry]); a new query ([search]) searches every service again. song.link runs beside
/// them: from the subject's own link when it has one, else from the first search result that is the same recording
/// on Spotify or Apple Music (a server's song), never for an artist.
///
/// Services Yoin can't search (`state.unsearchable`, fixed when the panel opens) are never searched: from the first
/// frame they offer their own search page, as rows under the tiles ("用不了就放到最底下，而且改成那种长条的", owner
/// 2026-12-16, YOI-99). song.link's page in the banner still opens in them. A searchable service that found nothing
/// takes song.link's link for it when song.link lists one (read through the searcher's `describe`).
@MainActor
@Observable
final class ShareElsewhereSession {
    static let serviceTimeout: Duration = .seconds(10)
    static let aggregateTimeout: Duration = .seconds(12)
    static let maxCandidates = 5
    private static let strongScore = 0.9
    /// Services whose link song.link reads best (a server's song finds its banner through them).
    static let seedServices: Set<OpenInLink.Service> = [.spotify, .appleMusic]

    private(set) var state: ShareElsewhereState

    @ObservationIgnored private var subject: ShareSubject
    /// The song's ISRC, read as the panel opens when the subject came without one (iOS reads it on demand).
    @ObservationIgnored private let isrcLookup: (() async -> String?)?
    static let isrcTimeout: Duration = .milliseconds(1500)
    @ObservationIgnored private let services: [OpenInLink.Service]
    /// The services Yoin can't search, as the panel opened: their rows never search and never move.
    @ObservationIgnored private let unsearchable: Set<OpenInLink.Service>
    /// The services searched, in order.
    @ObservationIgnored private let searched: [OpenInLink.Service]
    @ObservationIgnored private let searcher: ShareElsewhereSearcher
    @ObservationIgnored private let aggregate: AggregateLinkClient?
    @ObservationIgnored private let region: String
    @ObservationIgnored private let storefront: String
    @ObservationIgnored private let serviceTimeout: Duration
    @ObservationIgnored private let aggregateTimeout: Duration

    @ObservationIgnored private var jobs: [OpenInLink.Service: Task<Void, Never>] = [:]
    @ObservationIgnored private var aggregateJob: Task<Void, Never>?
    @ObservationIgnored private var started = false
    /// song.link's links once read (nil when there is none): what services without a search draw from.
    @ObservationIgnored private let aggregateLinks = ShareDeferred<AggregateLinks?>()
    /// A link song.link can read for a subject without one: the first same-recording result on a seed service.
    @ObservationIgnored private let seed = ShareDeferred<String?>()
    @ObservationIgnored private var seedsPending: Set<OpenInLink.Service> = []

    init(subject: ShareSubject,
         services: [OpenInLink.Service],
         searcher: ShareElsewhereSearcher,
         aggregate: AggregateLinkClient?,
         region: String,
         storefront: String? = nil,
         serviceTimeout: Duration = ShareElsewhereSession.serviceTimeout,
         aggregateTimeout: Duration = ShareElsewhereSession.aggregateTimeout,
         friends: Set<OpenInLink.Service> = [],
         isrcLookup: (() async -> String?)? = nil) {
        self.subject = subject
        self.isrcLookup = subject.kind == .track && subject.isrc == nil ? isrcLookup : nil
        self.services = services
        self.searcher = searcher
        self.aggregate = aggregate
        self.region = region
        self.storefront = storefront ?? region.lowercased()
        self.serviceTimeout = serviceTimeout
        self.aggregateTimeout = aggregateTimeout
        let unsearchable = Set(services.filter { !searcher.canSearch($0, kind: subject.kind) })
        self.unsearchable = unsearchable
        self.searched = services.filter { !unsearchable.contains($0) }
        let eligible = aggregate != nil && subject.kind != .artist
            && (subject.sourceUrl != nil || searched.contains { Self.seedServices.contains($0) })
        let sf = storefront ?? region.lowercased()
        state = ShareElsewhereState(subject: subject, query: subject.defaultQuery,
                                    slots: services.map { service in
                                        ServiceSlot(service: service, result: unsearchable.contains(service)
                                            ? .searchOnWeb(ShareElsewhereServices.webSearchUrl(service, query: subject.defaultQuery, storefront: sf))
                                            : .loading)
                                    },
                                    aggregate: eligible ? .loading : .unavailable, friends: friends,
                                    unsearchable: unsearchable)
    }

    func start() {
        guard !started else { return }
        started = true
        guard let isrcLookup else { return begin() }
        aggregateJob = Task { [weak self] in
            let isrc = await withTimeout(Self.isrcTimeout) { await isrcLookup() }
            guard let self, !Task.isCancelled else { return }
            if let isrc = isrc ?? nil, !isrc.isEmpty {
                self.subject.isrc = isrc
                self.state.subject.isrc = isrc
            }
            self.begin()
        }
    }

    private func begin() {
        if subject.sourceUrl == nil {
            seedsPending = Set(searched.filter { Self.seedServices.contains($0) })
            if seedsPending.isEmpty { seed.complete(nil) }
        }
        if aggregateEligible {
            aggregateJob = Task { [weak self] in await self?.runAggregate() }
        } else {
            aggregateLinks.complete(nil)
        }
        for service in searched { launch(service, query: subject.defaultQuery) }
    }

    /// Search [service] again after it failed (with the words it was last searched for).
    func retry(_ service: OpenInLink.Service) {
        guard searched.contains(service) else { return }
        let query = state.queryFor(service)
        setSlot(service, .loading)
        launch(service, query: query)
    }

    /// A tile's Search: search [service] alone for [query] (the re-pick sheet). Its tile keeps what it shows until the
    /// listener [pick]s one of the new results.
    func searchService(_ service: OpenInLink.Service, query: String) {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard searched.contains(service), !trimmed.isEmpty else { return }
        // What it shows now is what it goes on sharing, whatever the new words find.
        if state.picks[service] == nil, let shown = state.shown(service) { state.picks[service] = shown }
        state.serviceQueries[service] = trimmed
        setSlot(service, .loading)
        launch(service, query: trimmed)
    }

    /// The listener chose [candidate] for [service]'s tile: what its Share sends from now on.
    func pick(_ service: OpenInLink.Service, _ candidate: ShareCandidate) {
        state.picks[service] = candidate
    }

    /// Search every service for [query] (the listener edited the search).
    func search(_ query: String) {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, trimmed != state.query else { return }
        jobs.values.forEach { $0.cancel() }
        jobs.removeAll()
        // The subject's own searches stop here: song.link reads what it already has, or nothing.
        seed.complete(nil)
        state.query = trimmed
        state.serviceQueries = [:]
        state.picks = [:]
        state.slots = state.slots.map { slot in
            ServiceSlot(service: slot.service, result: unsearchable.contains(slot.service) ? .searchOnWeb(webUrl(slot.service, trimmed)) : .loading)
        }
        for service in searched { launch(service, query: trimmed) }
    }

    func close() {
        jobs.values.forEach { $0.cancel() }
        aggregateJob?.cancel()
        // Nothing waits on a panel that is gone.
        seed.complete(nil)
        aggregateLinks.complete(nil)
    }

    private var aggregateEligible: Bool {
        aggregate != nil && subject.kind != .artist
            && (subject.sourceUrl != nil || searched.contains { Self.seedServices.contains($0) })
    }

    private func runAggregate() async {
        guard let client = aggregate else { return }
        var sourceUrl = subject.sourceUrl
        if sourceUrl == nil { sourceUrl = await seed.value() }
        guard let sourceUrl else {
            aggregateLinks.complete(nil)
            state.aggregate = .unavailable
            return
        }
        let offline = AggregateLinks.pageUrlFor(sourceUrl, kind: subject.kind)
        let kind = subject.kind, region = region
        let links: AggregateLinks?? = await withTimeout(aggregateTimeout) {
            try? await client.links(sourceUrl: sourceUrl, kind: kind, region: region)
        }
        guard !Task.isCancelled else { return }
        let read = links ?? nil
        aggregateLinks.complete(read)
        if let read {
            state.aggregate = .ready(url: read.pageUrl, serviceCount: read.platforms.isEmpty ? nil : read.platforms.count)
        } else if let offline {
            state.aggregate = .ready(url: offline, serviceCount: nil)
        } else {
            state.aggregate = .unavailable
        }
    }

    private func launch(_ service: OpenInLink.Service, query: String) {
        jobs[service]?.cancel()
        jobs[service] = Task { [weak self] in
            guard let self else { return }
            let result = await self.run(service, query: query)
            guard !Task.isCancelled, self.state.queryFor(service) == query else { return }
            self.setSlot(service, result)
        }
    }

    private func run(_ service: OpenInLink.Service, query: String) async -> ServiceResult {
        let aboutSubject = query == subject.defaultQuery
        // The searcher lost its way in (the account switched while the panel was open): its own search page.
        if !searcher.canSearch(service, kind: subject.kind) { return .searchOnWeb(webUrl(service, query)) }
        let searcher = searcher, subject = subject
        let outcome: Result<[ShareCandidate], Error>? = await withTimeout(serviceTimeout) {
            do { return .success(try await searcher.search(service, subject: subject, query: query)) }
            catch { return .failure(error) }
        }
        let found: [ShareCandidate]
        switch outcome {
        case nil:
            if Task.isCancelled { return .loading }
            seedDone(service, nil)
            return .failed(.timeout)
        case .failure(let error):
            seedDone(service, nil)
            return .failed(error is ShareRateLimited ? .rateLimited : .network)
        case .success(let list):
            found = list
        }
        let ranked = Array(ShareElsewhereMatcher.rank(subject, found).prefix(Self.maxCandidates))
        if aboutSubject {
            let lead = ranked.first.flatMap { c in c.match == .sameRecording || isStrong(c) ? c.url : nil }
            seedDone(service, lead)
        }
        if !ranked.isEmpty { return .found(ranked) }
        if aboutSubject, let linked = await linkedCandidate(service) { return .found([linked]) }
        return .empty
    }

    private func isStrong(_ c: ShareCandidate) -> Bool {
        c.match == .likely && c.score >= Self.strongScore && subject.kind != .artist
    }

    private func seedDone(_ service: OpenInLink.Service, _ url: String?) {
        guard !seed.isCompleted, subject.sourceUrl == nil, Self.seedServices.contains(service) else { return }
        if let url {
            seed.complete(url)
            return
        }
        seedsPending.remove(service)
        if seedsPending.isEmpty { seed.complete(nil) }
    }

    private func linkedCandidate(_ service: OpenInLink.Service) async -> ShareCandidate? {
        guard aggregateEligible, let links = await aggregateLinks.value(), let url = links.urlFor(service) else { return nil }
        let searcher = searcher, kind = subject.kind
        let described: ShareCandidate?? = await withTimeout(serviceTimeout) {
            await searcher.describe(service, kind: kind, url: url)
        }
        // Unreadable page: still the link song.link paired, shown by its service and the subject's own name.
        var candidate = (described ?? nil) ?? ShareCandidate(service: service, kind: subject.kind, title: subject.title,
                                                              artist: subject.artist, url: url, viaAggregate: true)
        candidate.viaAggregate = true
        return ShareElsewhereMatcher.rate(subject, candidate)
    }

    private func webUrl(_ service: OpenInLink.Service, _ query: String) -> String {
        ShareElsewhereServices.webSearchUrl(service, query: query, storefront: storefront)
    }

    private func setSlot(_ service: OpenInLink.Service, _ result: ServiceResult) {
        guard let i = state.slots.firstIndex(where: { $0.service == service }) else { return }
        state.slots[i].result = result
    }
}

/// [body]'s answer, or nil when [limit] passes first (or the caller is cancelled). The body is cancelled either way.
@MainActor
func withTimeout<T: Sendable>(_ limit: Duration, _ body: @escaping @MainActor () async -> T) async -> T? {
    let gate = TimeoutGate<T>()
    return await withTaskCancellationHandler {
        await withCheckedContinuation { (continuation: CheckedContinuation<T?, Never>) in
            gate.continuation = continuation
            gate.work = Task { @MainActor in gate.finish(await body()) }
            gate.timer = Task { @MainActor in
                try? await Task.sleep(for: limit)
                gate.finish(nil)
            }
        }
    } onCancel: {
        Task { @MainActor in gate.finish(nil) }
    }
}

/// The first of [withTimeout]'s two racers to finish answers; the other is cancelled.
@MainActor
private final class TimeoutGate<T: Sendable> {
    var continuation: CheckedContinuation<T?, Never>?
    var work: Task<Void, Never>?
    var timer: Task<Void, Never>?

    func finish(_ value: T?) {
        guard let c = continuation else { return }
        continuation = nil
        work?.cancel()
        timer?.cancel()
        c.resume(returning: value)
    }
}

/// A value some tasks wait for and one completes, once (Kotlin's CompletableDeferred, on the main actor).
@MainActor
final class ShareDeferred<T: Sendable> {
    private var result: T?
    private var done = false
    private var waiters: [CheckedContinuation<T, Never>] = []

    var isCompleted: Bool { done }

    func complete(_ value: T) {
        guard !done else { return }
        done = true
        result = value
        let pending = waiters
        waiters.removeAll()
        pending.forEach { $0.resume(returning: value) }
    }

    func value() async -> T {
        if done, let result { return result }
        return await withCheckedContinuation { waiters.append($0) }
    }
}
