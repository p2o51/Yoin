import Foundation
import Observation
import YoinShared

/// What Now Playing shows about the engine's song beyond the queue entry:
/// its lyrics (fetched once per song), the heart and the rating. Android
/// splits this over NowPlayingViewModel (lyricsState, favoriteFlow,
/// ratingFlow) and YoinRepository (setRating / star writes).
///
/// Lives as long as the app (`shared`), so collapsing Now Playing keeps the
/// lyrics already fetched.
@MainActor
@Observable
final class NowPlayingData {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    static let shared = NowPlayingData()

    enum LyricsState: Equatable {
        case loading
        case none
        case lines(LoadedLyrics)
    }

    /// Kotlin `Lyrics` plus its line texts, ready for the view.
    struct LoadedLyrics: Equatable {
        let lyrics: Lyrics
        let lines: [String]
        /// The credits the parse took out of the lines (Android `Lyrics.credits`), for the spine and About.
        let credits: SongCredits?
        var synced: Bool { lyrics.synced }

        init(_ lyrics: Lyrics) {
            self.lyrics = lyrics
            lines = lyrics.lines.map(\.text)
            credits = SongCredits(lyrics.credits)
        }

        /// -1 = before the first line, or unsynced.
        func activeIndex(positionSec: Double) -> Int {
            guard synced else { return -1 }
            return Int(lyrics.lineIndexAt(positionMs: Int64((positionSec * 1000).rounded())))
        }

        /// YOI-144: how far `positionSec` is through line `active` toward the next one (`LyricScrubFollow`).
        func scrubFraction(active: Int, positionSec: Double) -> CGFloat? {
            guard synced else { return nil }
            return LyricScrubFollow.fraction(times: lyrics.lines.map { Int64($0.timeMs) }, active: active,
                                             positionMs: Int64((positionSec * 1000).rounded()))
        }

        static func == (a: LoadedLyrics, b: LoadedLyrics) -> Bool { a.lyrics === b.lyrics }
    }

    private(set) var lyrics: [String: LyricsState] = [:]
    /// Where each song's shown lyrics came from (the translate tool asks the
    /// same provider for its own translation first).
    private(set) var lyricsSource: [String: LyricsSource] = [:]
    /// QQ → NetEase → LRCLIB, for songs whose service has no lyrics of its own.
    @ObservationIgnored let registry = LyricsRegistry()
    /// The heart lives in `FavoritesStore` (shared with the album rows);
    /// this side reports what the server says about the song.
    @ObservationIgnored private let hearts: FavoritesStore
    private(set) var serverRating: [String: Int] = [:]
    /// The rating under the finger, until it is committed on release.
    private(set) var draftRating: [String: Double] = [:]
    /// Album links (Android `LinkedSongRatings`, owner 2026-11-30: 「音乐链接好像歌曲评分没有链接」): per song (`key`),
    /// the songs on the copies its album is linked to that are it (raw ids in its provider, in link order), read by
    /// `resolveLinkedSongs`. A song without a score of its own shows the first of theirs that has one.
    private(set) var linkedSongs: [String: [String]] = [:]

    /// The About page's server facts per song (`getSong` on Subsonic; the
    /// queue entry elsewhere). `AboutState` (NowPlayingAbout.swift) adds Gemini.
    private(set) var about: [String: AboutState] = [:]

    struct Dependencies {
        var autoFetch: @MainActor (_ title: String, _ artist: String, _ durationMs: Int64?) async throws -> LyricsResult?
        var musicBrainzNames: @Sendable (_ isrc: String, _ durationMs: Int64?) async throws -> [(title: String, artist: String)]
        var aiHasKey: @MainActor () -> Bool
        var aiResolveReleaseNames: @Sendable (
            _ title: String, _ artist: String, _ album: String?, _ isrc: String?, _ durationMs: Int64?,
            _ otherNames: [(title: String, artist: String)]
        ) async throws -> (title: String, artist: String)?
        var acceptLanguages: @Sendable (_ isrc: String?) -> [String]
    }

    private struct NamePair: Hashable {
        var title: String
        var artist: String
    }

    private struct NonAiFallbackMeta {
        var isrc: String?
        var nonLatinShown: Bool
        var otherNames: [(title: String, artist: String)]
    }

    /// The Plex account in use (`AppModel.observePlexAccount`): its words, facts and ratings.
    @ObservationIgnored var plex: PlexSource?
    @ObservationIgnored private let ratings: LocalRatings
    @ObservationIgnored private let outbox: RatingOutbox
    @ObservationIgnored private let userStore: LyricsUserStore
    @ObservationIgnored private let deps: Dependencies
    @ObservationIgnored private(set) var lyricsRetry: Set<String> = []
    @ObservationIgnored private var infoRequested: Set<String> = []
    /// One running lookup per song (provider chain or server), which later callers join.
    @ObservationIgnored private var inFlightProviderLoads: [String: Task<Void, Never>] = [:]
    @ObservationIgnored private var activeSongUpgradeRequested: Set<String> = []
    @ObservationIgnored private var nonAiExhausted: [String: NonAiFallbackMeta] = [:]
    @ObservationIgnored private var aiAttempted: Set<String> = []
    @ObservationIgnored private var releaseNamesCache: [String: NamePair?] = [:]
    /// Bumps when the Subsonic account changes: a song id is the server's own, so what was loaded for
    /// another account's song with the same id goes, and loads begun before land nowhere (Codex #9).
    @ObservationIgnored private var accountGeneration = 0
    /// Lyrics memory, least recently used first (Android LyricsLoadCoordinator's memory of 8): `trimLyricsMemory`
    /// drops the oldest beyond `LyricsPrefetch.memoryKept`. The disk store (`LyricsUserStore`) stays underneath.
    @ObservationIgnored private(set) var lyricsMemoryOrder: [String] = []
    /// The playing song and the songs the current prefetch plan wants: never dropped from memory.
    @ObservationIgnored private(set) var lyricsPinned: Set<String> = []
    /// Provider lookups the queue prefetch started that nobody else has joined: a new plan may cancel them.
    @ObservationIgnored private(set) var queuePrefetchRunning: Set<String> = []
    /// When a queue prefetch last found nothing for a song (Android's 10-minute miss back-off).
    @ObservationIgnored private(set) var prefetchMisses: [String: Date] = [:]
    /// The clock the miss back-off reads (tests move it).
    @ObservationIgnored var now: () -> Date = { Date() }

    init(
        ratings: LocalRatings? = nil,
        hearts: FavoritesStore? = nil,
        outbox: RatingOutbox? = nil,
        userStore: LyricsUserStore? = nil,
        dependencies: Dependencies? = nil
    ) {
        self.ratings = ratings ?? .shared
        self.outbox = outbox ?? .shared
        self.hearts = hearts ?? .shared
        self.userStore = userStore ?? .shared
        let registry = self.registry
        self.deps = dependencies ?? Dependencies(
            autoFetch: { title, artist, durationMs in
                try await registry.autoFetch(
                    title: title,
                    artist: artist,
                    durationMs: durationMs.map { KotlinLong(value: $0) }
                )
            },
            musicBrainzNames: { isrc, durationMs in
                try await MusicBrainzIsrcClient.shared.names(isrc: isrc, durationMs: durationMs)
            },
            aiHasKey: { GeminiSettings.shared.hasKey },
            aiResolveReleaseNames: { title, artist, album, isrc, durationMs, otherNames in
                try await GeminiClient().resolveReleaseNames(
                    title: title,
                    artist: artist,
                    album: album,
                    isrc: isrc,
                    durationMs: durationMs,
                    otherNames: otherNames
                )
            },
            acceptLanguages: { isrc in
                SpotifyNameLanguages.acceptLanguages(isrc: isrc)
            }
        )
    }

    static func key(_ t: PlayableTrack) -> String { LocalRatings.key(provider: t.provider, songId: t.id) }

    /// Another Subsonic account (AccountScope): everything per song starts again.
    func accountChanged() {
        accountGeneration += 1
        inFlightProviderLoads.values.forEach { $0.cancel() }
        inFlightProviderLoads = [:]
        activeSongUpgradeRequested = []
        nonAiExhausted = [:]
        aiAttempted = []
        releaseNamesCache = [:]
        lyrics = [:]
        lyricsSource = [:]
        serverRating = [:]
        draftRating = [:]
        about = [:]
        lyricsRetry = []
        infoRequested = []
        lyricsMemoryOrder = []
        lyricsPinned = []
        queuePrefetchRunning = []
        prefetchMisses = [:]
    }

    // MARK: Loading

    /// Fetches what this song needs and hasn't got yet.
    func prepare(_ t: PlayableTrack, client: SubsonicClient?, apple: AppleMusicSource? = nil,
                 spotify: SpotifySource? = nil) async {
        let k = Self.key(t)
        touchLyricsMemory(k)
        // Android's debug `lyrics shown track=… fromCache=… ms=…`: in memory already (prefetched, or loaded
        // before) is "from cache"; otherwise how long this song's own load (the disk store first) took.
        let started = now()
        let wasLoading = lyrics[k] == .loading
        if case .lines? = lyrics[k] {
            LyricsPrefetch.log.debug("lyrics shown track=\(k, privacy: .public) fromCache=true ms=0")
        }
        let had = lyrics[k] != nil && !wasLoading
        await prepareSong(t, k, client: client, apple: apple, spotify: spotify)
        if !had, let state = lyrics[k], state != .loading {
            let ms = Int(now().timeIntervalSince(started) * 1000)
            let found: Bool = if case .lines = state { true } else { false }
            LyricsPrefetch.log.debug("lyrics shown track=\(k, privacy: .public) fromCache=false ms=\(ms) via=\(wasLoading ? "joined" : "fetched", privacy: .public) found=\(found)")
        }
    }

    private func prepareSong(_ t: PlayableTrack, _ k: String, client: SubsonicClient?, apple: AppleMusicSource?,
                             spotify: SpotifySource?) async {
        if let s = t.starred { hearts.report(s, provider: t.provider, songId: t.id) }
        if let r = t.userRating, serverRating[k] == nil { serverRating[k] = r }
        #if DEBUG
        // `-lyricsCreditsDemo YES`: the song's lyrics carry the credits a lyrics source writes into them, for
        // screenshots of the credits on the spine and in About and of the lyrics without them.
        if lyrics[k] == nil, UserDefaults.standard.bool(forKey: "lyricsCreditsDemo") {
            lyrics[k] = .lines(LoadedLyrics(LrcParser.shared.parse(raw: Self.creditsDemoLRC)))
        }
        #endif
        // Lyrics the user chose (search / editor) win over every provider's.
        if lyrics[k] == nil, let lrc = userStore.chosen(k) {
            let parsed = LrcParser.shared.parse(raw: lrc)
            if !parsed.lines.isEmpty {
                lyrics[k] = .lines(LoadedLyrics(parsed))
                lyricsSource[k] = userStore.chosenSource(k)
            }
        }
        if t.isTemporary {
            // An Inbox entry's own audio (Inbox phase 2) isn't any server's: its lyrics are looked up publicly by title
            // and artist (Android LyricsRepository), and it has no heart, rating or server facts.
            await loadProviderLyrics(t, k, apple: nil, spotify: nil, forActiveSong: true)
            return
        }
        if t.provider == AppleMusicMapping.provider {
            // No lyrics through MusicKit: the providers find them (Android
            // getLoadedLyrics for a source without lyrics). The "heart" is
            // library membership (Android's add-to-library button), the
            // rating stays local.
            if let apple, !hearts.hasReport(provider: t.provider, songId: t.id), !infoRequested.contains(k) {
                infoRequested.insert(k)
                let gen = accountGeneration
                let added = await apple.isInLibrary(t.id)
                guard gen == accountGeneration else { return }
                if let added {
                    hearts.report(added, provider: t.provider, songId: t.id)
                } else {
                    infoRequested.remove(k)
                }
            }
            await loadProviderLyrics(t, k, apple: apple, spotify: spotify, forActiveSong: true)
            return
        }
        if t.provider == SpotifyMapping.provider {
            // A podcast episode is no song: no lyrics to look for, no heart.
            if SpotifyEpisodes.isEpisode(t) {
                if lyrics[k] == nil { lyrics[k] = LyricsState.none }
                return
            }
            // Spotify has no lyrics to read (the providers find them); the heart is Liked Songs, asked
            // fresh on every song and rechecked after (SpotifyHeartRefresh).
            SpotifyHeartRefresh.shared.observe(t)
            await loadProviderLyrics(t, k, apple: apple, spotify: spotify, forActiveSong: true)
            return
        }
        if t.provider == PlexSource.provider {
            await loadProviderLyrics(t, k, server: plex, forActiveSong: true)
            return
        }
        guard let client, t.provider == MediaRef.companion.PROVIDER_SUBSONIC else {
            if lyrics[k] == nil { lyrics[k] = LyricsState.none }
            return
        }
        await loadLyrics(t, k, client)
        await loadInfo(t, k, client)
    }

    /// True when [text] contains any Unicode letter outside the Latin script (matching Android/shared).
    nonisolated static func hasNonLatinLetter(_ text: String) -> Bool {
        text.range(of: #"[\p{L}&&[^\p{Latin}]]"#, options: .regularExpression) != nil
    }

    private static func isCancellation(_ error: Error) -> Bool {
        if error is CancellationError { return true }
        return (error as NSError).kotlinException is KotlinCancellationException
    }

    /// Android `getLoadedLyrics` + PR #226 localized-name fallback chain:
    /// 1. `shown` (`autoFetch`)
    /// 2. Apple Music `alternateNames` (when shown carries non-Latin letters)
    /// 3. Spotify `nativeNames` (`Accept-Language` list from `SpotifyNameLanguages`)
    /// 4. MusicBrainz ISRC recordings (`MusicBrainzIsrcClient`)
    /// 5. Online AI `resolveReleaseNames` (only when `forActiveSong == true` and AI is configured)
    ///
    /// Before all of them the words on the song's own [server] (Plex), which beat a public hit kept from another day.
    private func loadProviderLyrics(
        _ t: PlayableTrack,
        _ k: String,
        apple: AppleMusicSource? = nil,
        spotify: SpotifySource? = nil,
        server: PlexSource? = nil,
        forActiveSong: Bool = true,
        queuePrefetch: Bool = false
    ) async {
        if forActiveSong { activeSongUpgradeRequested.insert(k) }
        if let existing = inFlightProviderLoads[k] {
            // Anyone but the queue prefetch joining a running lookup keeps a new plan from cancelling it
            // (Android: a song that starts while its prefetch still runs joins that lookup).
            if !queuePrefetch { queuePrefetchRunning.remove(k) }
            await existing.value
            if !forActiveSong { return }
        }
        let allowAiOnlyRetry = forActiveSong
            && lyrics[k] == LyricsState.none
            && !lyricsRetry.contains(k)
            && !aiAttempted.contains(k)
            && nonAiExhausted[k] != nil
            && deps.aiHasKey()
        guard lyrics[k] == nil || lyricsRetry.contains(k) || allowAiOnlyRetry else { return }
        // A retry after a failure starts from `.none`: back to loading, or
        // its answer would be thrown away below (Codex review #17).
        if lyricsRetry.remove(k) != nil, lyrics[k] == LyricsState.none { lyrics[k] = .loading }
        if allowAiOnlyRetry, lyrics[k] == LyricsState.none { lyrics[k] = .loading }
        func showKept() -> Bool {
            guard let a = userStore.auto(k) else { return false }
            let parsed = LrcParser.shared.parse(raw: a.lrc)
            guard !parsed.lines.isEmpty else { return false }
            lyrics[k] = .lines(LoadedLyrics(parsed))
            lyricsSource[k] = a.source
            return true
        }
        let server = allowAiOnlyRetry ? nil : server
        if server == nil, showKept() { return }
        if lyrics[k] == nil { lyrics[k] = .loading }
        let gen = accountGeneration
        let task = Task { @MainActor [weak self] in
            guard let self else { return }
            defer {
                self.inFlightProviderLoads.removeValue(forKey: k)
                self.activeSongUpgradeRequested.remove(k)
                self.queuePrefetchRunning.remove(k)
            }
            do {
                if let server {
                    // A server that doesn't answer leaves the public ones to look in.
                    let own = try? await server.lyrics(t.id)
                    try Task.checkCancellation()
                    guard gen == self.accountGeneration, self.lyrics[k] == .loading else { return }
                    if let own, !own.lines.isEmpty {
                        self.lyrics[k] = .lines(LoadedLyrics(own))
                        self.lyricsSource[k] = LyricsSource(provider: PlexSource.provider, songId: t.id)
                        return
                    }
                    if showKept() { return }
                }
                let hit = try await self.resolveProviderLyrics(
                    t, key: k, apple: apple, spotify: spotify,
                    forActiveSong: forActiveSong, aiOnlyMeta: allowAiOnlyRetry ? self.nonAiExhausted[k] : nil
                )
                guard gen == self.accountGeneration,
                      self.lyrics[k] == .loading || self.lyrics[k] == nil else { return }
                if let hit, !hit.lyrics.lines.isEmpty {
                    let source = LyricsSource(provider: hit.providerName, songId: hit.providerSongId)
                    self.userStore.saveAuto(hit.lrc, source: source, for: k)
                    self.lyrics[k] = .lines(LoadedLyrics(hit.lyrics))
                    self.lyricsSource[k] = source
                    self.nonAiExhausted.removeValue(forKey: k)
                } else {
                    self.lyrics[k] = LyricsState.none
                }
            } catch {
                if Self.isCancellation(error) || Task.isCancelled {
                    if gen == self.accountGeneration, self.lyrics[k] == .loading {
                        self.lyrics[k] = nil
                    }
                    return
                }
                guard gen == self.accountGeneration else { return }
                self.lyrics[k] = LyricsState.none
                self.lyricsRetry.insert(k)
            }
        }
        inFlightProviderLoads[k] = task
        if queuePrefetch { queuePrefetchRunning.insert(k) }
        await task.value
    }

    private func resolveProviderLyrics(
        _ t: PlayableTrack,
        key k: String,
        apple: AppleMusicSource?,
        spotify: SpotifySource?,
        forActiveSong: Bool,
        aiOnlyMeta: NonAiFallbackMeta?
    ) async throws -> LyricsResult? {
        let ms: Int64? = t.durationSec > 0 ? Int64(t.durationSec * 1000) : nil
        let shownTitle = t.title.trimmingCharacters(in: .whitespacesAndNewlines)
        let shownArtist = t.artist.trimmingCharacters(in: .whitespacesAndNewlines)
        var tried = Set<NamePair>()
        var otherNames: [(title: String, artist: String)] = []
        var seenOther = Set<NamePair>()
        var transientFailure: Error?

        func recordOther(_ title: String, _ artist: String) {
            let pair = NamePair(title: title.trimmingCharacters(in: .whitespacesAndNewlines),
                                artist: artist.trimmingCharacters(in: .whitespacesAndNewlines))
            guard !pair.title.isEmpty, !pair.artist.isEmpty,
                  pair != NamePair(title: shownTitle, artist: shownArtist),
                  seenOther.insert(pair).inserted else { return }
            otherNames.append((pair.title, pair.artist))
        }

        func tryFetch(_ title: String, _ artist: String) async throws -> LyricsResult? {
            let cleanTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
            let cleanArtist = artist.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !cleanTitle.isEmpty, !cleanArtist.isEmpty else { return nil }
            let pair = NamePair(title: cleanTitle, artist: cleanArtist)
            guard tried.insert(pair).inserted else { return nil }
            do {
                if let result = try await deps.autoFetch(cleanTitle, cleanArtist, ms),
                   !result.lyrics.lines.isEmpty {
                    return result
                }
                return nil
            } catch {
                if Self.isCancellation(error) || Task.isCancelled { throw CancellationError() }
                transientFailure = transientFailure ?? error
                return nil
            }
        }

        let isrc: String?
        let nonLatinShown: Bool

        if let aiOnlyMeta {
            isrc = aiOnlyMeta.isrc
            nonLatinShown = aiOnlyMeta.nonLatinShown
            otherNames = aiOnlyMeta.otherNames
            tried.insert(NamePair(title: shownTitle, artist: shownArtist))
            for o in otherNames {
                tried.insert(NamePair(title: o.title, artist: o.artist))
            }
        } else {
            // 1. Shown names
            if let hit = try await tryFetch(shownTitle, shownArtist) { return hit }
            try Task.checkCancellation()

            nonLatinShown = Self.hasNonLatinLetter(shownTitle) || Self.hasNonLatinLetter(shownArtist)
            var resolvedIsrc: String? = nil

            // 2. Apple Music storefront alternate names (English names when shown carries non-Latin)
            if t.provider == AppleMusicMapping.provider, nonLatinShown, let apple {
                let pairs = await apple.alternateNames(trackId: t.id)
                for p in pairs {
                    recordOther(p.title, p.artist)
                    if let hit = try await tryFetch(p.title, p.artist) { return hit }
                }
                try Task.checkCancellation()
            }

            // 3. Spotify native names (`Accept-Language` based on device language + ISRC country)
            if t.provider == SpotifyMapping.provider, let spotify {
                resolvedIsrc = await spotify.isrc(trackId: t.id)
                try Task.checkCancellation()
                let langs = deps.acceptLanguages(resolvedIsrc)
                let native = await spotify.nativeNames(trackId: t.id, acceptLanguages: langs)
                for p in native {
                    recordOther(p.title, p.artist)
                    if let hit = try await tryFetch(p.title, p.artist) { return hit }
                }
                try Task.checkCancellation()
            }

            // 4. MusicBrainz ISRC recordings
            if resolvedIsrc == nil {
                if t.provider == SpotifyMapping.provider {
                    resolvedIsrc = await spotify?.isrc(trackId: t.id)
                } else if t.provider == AppleMusicMapping.provider {
                    resolvedIsrc = await apple?.isrc(trackId: t.id)
                }
                try Task.checkCancellation()
            }
            if let code = resolvedIsrc, !code.isEmpty {
                do {
                    let mbNames = try await deps.musicBrainzNames(code, ms)
                    for p in mbNames {
                        recordOther(p.title, p.artist)
                        if let hit = try await tryFetch(p.title, p.artist) { return hit }
                    }
                } catch {
                    if Self.isCancellation(error) || Task.isCancelled { throw CancellationError() }
                    transientFailure = transientFailure ?? error
                }
                try Task.checkCancellation()
            }
            isrc = resolvedIsrc
        }

        // 5. Online AI release-names lookup (active song only; AI failures must not fail lyrics)
        let allowAi = forActiveSong || activeSongUpgradeRequested.contains(k)
        if allowAi, deps.aiHasKey(), (isrc != nil || nonLatinShown || !otherNames.isEmpty) {
            let aiPair: NamePair?
            if let cached = releaseNamesCache[k] {
                aiPair = cached
            } else {
                do {
                    let album = t.album.trimmingCharacters(in: .whitespacesAndNewlines)
                    let resolved = try await deps.aiResolveReleaseNames(
                        t.title,
                        t.artist,
                        album.isEmpty ? nil : album,
                        isrc,
                        ms,
                        otherNames
                    )
                    let mapped = resolved.map { NamePair(title: $0.title, artist: $0.artist) }
                    if releaseNamesCache.count >= 64, let drop = releaseNamesCache.keys.first {
                        releaseNamesCache.removeValue(forKey: drop)
                    }
                    releaseNamesCache[k] = mapped
                    aiAttempted.insert(k)
                    aiPair = mapped
                } catch {
                    if Self.isCancellation(error) || Task.isCancelled { throw CancellationError() }
                    aiPair = nil
                }
            }
            if let aiPair, let hit = try await tryFetch(aiPair.title, aiPair.artist) {
                return hit
            }
        } else if !allowAi, transientFailure == nil {
            nonAiExhausted[k] = NonAiFallbackMeta(isrc: isrc, nonLatinShown: nonLatinShown, otherNames: otherNames)
        }

        if let transientFailure {
            throw transientFailure
        }
        return nil
    }

    /// The server's lyrics (`getLyricsBySongId`, then `getLyrics`). Runs as its own task, as provider loads do
    /// (`inFlightProviderLoads`), so one lookup per song: a caller that arrives while it runs (the song
    /// starting during its prefetch) joins it, and a caller going away (the prefetch replaced at the song
    /// change) no longer drops its answer (YOI-48; the song then stayed on loading). Only a new prefetch plan
    /// that no longer wants it cancels it.
    private func loadLyrics(_ t: PlayableTrack, _ k: String, _ client: SubsonicClient,
                            queuePrefetch: Bool = false) async {
        if let existing = inFlightProviderLoads[k] {
            if !queuePrefetch { queuePrefetchRunning.remove(k) }
            await existing.value
            return
        }
        guard lyrics[k] == nil || lyricsRetry.contains(k) else { return }
        // A retry after a failure starts from `.none`: back to loading, or
        // its answer would be thrown away below (Codex review #17).
        if lyricsRetry.remove(k) != nil, lyrics[k] == LyricsState.none { lyrics[k] = .loading }
        if lyrics[k] == nil { lyrics[k] = .loading }
        let gen = accountGeneration
        let task = Task { @MainActor [weak self] in
            guard let self else { return }
            defer {
                self.inFlightProviderLoads.removeValue(forKey: k)
                self.queuePrefetchRunning.remove(k)
            }
            do {
                let result = try await client.lyricsFor(songId: t.id, artist: t.artist, title: t.title)
                guard gen == self.accountGeneration,
                      self.lyrics[k] == .loading || self.lyrics[k] == nil else { return }
                if let result, !result.lines.isEmpty {
                    self.lyrics[k] = .lines(LoadedLyrics(result))
                    self.lyricsSource[k] = LyricsSource(provider: LyricsSource.server, songId: t.id)
                } else {
                    self.lyrics[k] = LyricsState.none
                }
            } catch {
                if Self.isCancellation(error) || Task.isCancelled {
                    if gen == self.accountGeneration, self.lyrics[k] == .loading { self.lyrics[k] = nil }
                    return
                }
                guard gen == self.accountGeneration else { return }
                // Offline / server error: show none for now, ask again next time.
                self.lyrics[k] = LyricsState.none
                self.lyricsRetry.insert(k)
            }
        }
        inFlightProviderLoads[k] = task
        if queuePrefetch { queuePrefetchRunning.insert(k) }
        await task.value
    }

    /// The queue entry didn't say whether the song is starred or rated:
    /// the album lists both for each song (the client has no getSong).
    private func loadInfo(_ t: PlayableTrack, _ k: String, _ client: SubsonicClient) async {
        guard t.starred == nil || t.userRating == nil, let albumId = t.albumId,
              !infoRequested.contains(k) else { return }
        infoRequested.insert(k)
        let gen = accountGeneration
        let album = try? await client.getAlbum(id: albumId)
        guard gen == accountGeneration else { return }
        guard let album, let song = album.songs.first(where: { $0.id == t.id }) else {
            infoRequested.remove(k)
            return
        }
        if t.starred == nil { hearts.report(song.starred, provider: t.provider, songId: t.id) }
        if t.userRating == nil, let r = song.userRating { serverRating[k] = Int(r.int32Value) }
    }

    func lyricsState(_ t: PlayableTrack) -> LyricsState { lyrics[Self.key(t)] ?? .loading }

    #if DEBUG
    /// `-lyricsCreditsDemo`'s lyrics: credits at the head and a notice at the foot, as NetEase writes them.
    static let creditsDemoLRC = """
    [00:00.00]作词 : Mina Asahi
    [00:00.40]作曲 : Mina Asahi / Ren Kudo
    [00:00.80]编曲 : Ren Kudo
    [00:01.20]制作人 : Ren Kudo
    [00:01.60]吉他 : Sora Ito
    [00:02.00]混音 : Kei Mori
    [00:02.40]录音 : Studio Lantern
    [00:06.00]The last train hums below the bridge
    [00:12.00]I count the windows going dark
    [00:18.00]Your coat still smells of rain and smoke
    [00:24.00]We never said the station's name
    [00:30.00]So let it keep us here a while
    [00:36.00]℗ 2026 Yoin Demo Records
    """
    #endif

    /// The credits the song's lyrics carried (Android NowPlayingViewModel `lyricCredits`): they answer
    /// lyricist, composer and producer on the spine and in About before Gemini does. Nil until the
    /// lyrics are here, and when they had none.
    func lyricCredits(_ t: PlayableTrack) -> SongCredits? {
        if case .lines(let l)? = lyrics[Self.key(t)] { return l.credits }
        return nil
    }

    /// The next song's lyrics ahead of its turn (Android prefetches during the
    /// outro): its title card and first line can rise under this song's end,
    /// and they are there the moment it starts.
    /// `queuePrefetch`: asked by the queue prefetch (`prefetchUpcoming`), whose next plan may cancel it.
    func prefetchLyrics(_ t: PlayableTrack, client: SubsonicClient?, apple: AppleMusicSource? = nil,
                        spotify: SpotifySource? = nil, queuePrefetch: Bool = false) async {
        let k = Self.key(t)
        touchLyricsMemory(k)
        guard lyrics[k] == nil || lyricsRetry.contains(k) else { return }
        if lyrics[k] == nil, let lrc = userStore.chosen(k) {
            let parsed = LrcParser.shared.parse(raw: lrc)
            if !parsed.lines.isEmpty {
                lyrics[k] = .lines(LoadedLyrics(parsed))
                lyricsSource[k] = userStore.chosenSource(k)
                lyricsRetry.remove(k)
                return
            }
        }
        // Spotify's lyrics come from the providers too (Codex N24): the next song's are ready for the outro.
        if SpotifyEpisodes.isEpisode(t) { return }
        if t.isTemporary {
            await loadProviderLyrics(t, k, apple: nil, spotify: nil, forActiveSong: false, queuePrefetch: queuePrefetch)
        } else if t.provider == AppleMusicMapping.provider || t.provider == SpotifyMapping.provider {
            await loadProviderLyrics(t, k, apple: apple, spotify: spotify, forActiveSong: false,
                                     queuePrefetch: queuePrefetch)
        } else if t.provider == PlexSource.provider {
            await loadProviderLyrics(t, k, server: plex, forActiveSong: false, queuePrefetch: queuePrefetch)
        } else if let client, t.provider == MediaRef.companion.PROVIDER_SUBSONIC {
            await loadLyrics(t, k, client, queuePrefetch: queuePrefetch)
        }
    }

    /// [t]'s artist is known now and wasn't when its lyrics were looked for: none found then isn't an answer, and a look
    /// still going on has the wrong words. The shell looks again (`LyricsPrefetchHost`).
    func named(_ t: PlayableTrack) {
        let k = Self.key(t)
        if let running = inFlightProviderLoads[k] { running.cancel() }
        if lyrics[k] == LyricsState.none { lyricsRetry.insert(k) }
        aiAttempted.remove(k)
        nonAiExhausted[k] = nil
        releaseNamesCache[k] = nil
    }

    /// Retries a track currently marked in `lyricsRetry` (e.g., when playback resumes).
    func retryPendingIfNeeded(_ t: PlayableTrack, client: SubsonicClient?, apple: AppleMusicSource? = nil,
                              spotify: SpotifySource? = nil) async {
        let k = Self.key(t)
        guard lyricsRetry.contains(k), lyrics[k] != .loading else { return }
        await prefetchLyrics(t, client: client, apple: apple, spotify: spotify)
    }

    /// The queue songs whose lyrics the shell prefetches (`LyricsPrefetch.candidateIndices`): the next one or two.
    static func upcomingPrefetchTracks(_ model: AppModel) -> [PlayableTrack] {
        let p = model.player
        return LyricsPrefetch.candidateIndices(count: p.queue.count, currentIndex: p.currentIndex,
                                               repeatMode: p.repeatMode, external: p.externalTrack != nil)
            .map { p.queue[$0].track }
    }

    /// Key for root `LyricsPrefetchHost`'s queue prefetch: the playing song and the queue items ahead of it
    /// (a change re-plans and cancels what is no longer wanted), or, under Spotify's own song, Spotify's queue.
    static func nextPrefetchKey(_ model: AppModel) -> String? {
        let current = model.player.currentTrack.map(key) ?? ""
        let upcoming = upcomingPrefetchTracks(model)
        if !upcoming.isEmpty { return "queue:\(current)|" + upcoming.map(key).joined(separator: ",") }
        guard let own = model.player.externalTrack, own.provider == SpotifyMapping.provider else {
            return current.isEmpty ? nil : "none:\(current)"
        }
        let active = model.store.spotify != nil ? 1 : 0
        return "after:\(key(own))|\(model.spotifyQueueRevision)|\(active)"
    }

    /// Prefetches the next one or two songs' lyrics at shell scope (Android LyricsLoadCoordinator.prefetch):
    /// re-plans at once (cancelling lookups the new plan doesn't want), waits `LyricsPrefetch.settle`, then
    /// fetches them one after another. Under Spotify's own song the next ones come from `me/player/queue`.
    func prefetchUpcoming(model: AppModel) async {
        let current = model.player.currentTrack.map(Self.key)
        var upcoming = Self.upcomingPrefetchTracks(model)
        planLyricsPrefetch(current: current, wanted: upcoming.map(Self.key))
        try? await Task.sleep(for: LyricsPrefetch.settle)
        guard !Task.isCancelled else { return }
        var client = model.session.client, apple = model.store.apple
        let spotify = model.store.spotify
        if upcoming.isEmpty {
            guard let own = model.player.externalTrack, own.provider == SpotifyMapping.provider,
                  !SpotifyEpisodes.isEpisode(own), let spotify,
                  let entries = try? await spotify.playerQueue(), !Task.isCancelled else { return }
            // A read taken a beat before Spotify moved on still lists this song first: what follows it is next.
            upcoming = entries.drop(while: { $0.trackId == own.id }).compactMap(\.playable)
            client = nil
            apple = nil
        }
        let wanted = LyricsPrefetch.wanted(upcoming.map(Self.key), current: current)
        planLyricsPrefetch(current: current, wanted: wanted)
        for k in wanted {
            guard !Task.isCancelled else { return }
            guard let t = upcoming.first(where: { Self.key($0) == k }) else { continue }
            await prefetchQueued(t, client: client, apple: apple, spotify: spotify)
        }
    }

    /// One queue item's prefetch, with the miss back-off and its debug log lines.
    func prefetchQueued(_ t: PlayableTrack, client: SubsonicClient?, apple: AppleMusicSource? = nil,
                        spotify: SpotifySource? = nil, retryDelays: [Int] = [15, 30]) async {
        let k = Self.key(t)
        switch lyrics[k] {
        case .lines?: return
        case .none? where !lyricsRetry.contains(k): return
        default: break
        }
        guard LyricsPrefetch.mayPrefetchAfterMiss(missedAt: prefetchMisses[k], now: now()) else {
            LyricsPrefetch.log.debug("lyrics prefetch skip track=\(k, privacy: .public) reason=recent-miss")
            return
        }
        let started = now()
        LyricsPrefetch.log.debug("lyrics prefetch start track=\(k, privacy: .public)")
        await prefetchWithRetry(t, client: client, apple: apple, spotify: spotify, retryDelays: retryDelays,
                                queuePrefetch: true)
        let ms = Int(now().timeIntervalSince(started) * 1000)
        switch lyrics[k] {
        case .lines?:
            prefetchMisses.removeValue(forKey: k)
            LyricsPrefetch.log.debug("lyrics prefetch done track=\(k, privacy: .public) ms=\(ms) found=true")
        case .none? where !lyricsRetry.contains(k):
            prefetchMisses[k] = now()
            LyricsPrefetch.log.debug("lyrics prefetch done track=\(k, privacy: .public) ms=\(ms) found=false")
        default:
            // Cancelled (a new plan), or still failing after its retries: no miss recorded.
            LyricsPrefetch.log.debug("lyrics prefetch done track=\(k, privacy: .public) ms=\(ms) found=false settled=false")
        }
    }

    /// A new prefetch plan: pins the playing song and the wanted ones in memory, cancels running queue
    /// prefetches nobody wants any more, and trims memory to `LyricsPrefetch.memoryKept`.
    func planLyricsPrefetch(current: String?, wanted: [String]) {
        let wanted = LyricsPrefetch.wanted(wanted, current: current)
        lyricsPinned = Set(wanted).union(current.map { [$0] } ?? [])
        let cancel = LyricsPrefetch.cancellations(running: queuePrefetchRunning, wanted: Set(wanted),
                                                  current: current, joined: activeSongUpgradeRequested)
        for k in cancel {
            inFlightProviderLoads[k]?.cancel()
            queuePrefetchRunning.remove(k)
            LyricsPrefetch.log.debug("lyrics prefetch cancel track=\(k, privacy: .public)")
        }
        if let current { touchLyricsMemory(current) }
        trimLyricsMemory()
    }

    /// Marks [k] as just used (most recent in memory).
    func touchLyricsMemory(_ k: String) {
        lyricsMemoryOrder = LyricsPrefetch.touching(lyricsMemoryOrder, k)
    }

    /// Drops the least recently used songs' lyrics beyond `LyricsPrefetch.memoryKept`; never the pinned ones
    /// or a load still running. A dropped song loads again from the disk store or its source when next asked.
    func trimLyricsMemory() {
        lyricsMemoryOrder = lyricsMemoryOrder.filter { lyrics[$0] != nil }
        let running = Set(lyrics.compactMap { $0.value == .loading ? $0.key : nil })
            .union(inFlightProviderLoads.keys)
        for k in LyricsPrefetch.evictions(order: lyricsMemoryOrder, protected: lyricsPinned.union(running)) {
            lyrics.removeValue(forKey: k)
            lyricsSource.removeValue(forKey: k)
            lyricsRetry.remove(k)
            nonAiExhausted.removeValue(forKey: k)
            lyricsMemoryOrder.removeAll { $0 == k }
        }
    }

    /// Runs `prefetchLyrics` with `15 s` and `30 s` backoff retries while transient errors leave `lyricsRetry` set.
    func prefetchWithRetry(_ t: PlayableTrack, client: SubsonicClient?, apple: AppleMusicSource? = nil,
                           spotify: SpotifySource? = nil, retryDelays: [Int] = [15, 30],
                           queuePrefetch: Bool = false) async {
        await prefetchLyrics(t, client: client, apple: apple, spotify: spotify, queuePrefetch: queuePrefetch)
        let k = Self.key(t)
        for wait in retryDelays {
            guard lyricsRetry.contains(k), !Task.isCancelled else { return }
            if wait > 0 {
                try? await Task.sleep(for: .seconds(wait))
            }
            guard !Task.isCancelled, lyricsRetry.contains(k) else { return }
            await prefetchLyrics(t, client: client, apple: apple, spotify: spotify, queuePrefetch: queuePrefetch)
        }
    }

    /// The outro's next song: its title and first timed line, when its
    /// lyrics are here and timed.
    func upNext(_ t: PlayableTrack?) -> UpNextTiming.Next? {
        guard let t, case .lines(let l)? = lyrics[Self.key(t)], l.synced,
              let first = l.lyrics.lines.first(where: { !$0.text.trimmingCharacters(in: .whitespaces).isEmpty })
        else { return nil }
        return UpNextTiming.Next(key: Self.key(t), title: t.title, firstLine: first.text)
    }

    /// The user applied lyrics (search result or the editor): stored so they
    /// win on every later load, shown at once.
    /// The same provider's lyrics fetched again with its translation (Android
    /// fetchProviderTranslation persistLyrics): kept as the user's when they
    /// were, else as the automatic hit.
    func refreshProviderLyrics(_ lrc: String, source: LyricsSource, for t: PlayableTrack) {
        let parsed = LrcParser.shared.parse(raw: lrc)
        guard !parsed.lines.isEmpty else { return }
        let k = Self.key(t)
        if userStore.chosen(k) != nil {
            userStore.choose(lrc, for: k, source: source)
        } else {
            userStore.saveAuto(lrc, source: source, for: k)
        }
        lyricsSource[k] = source
        lyrics[k] = .lines(LoadedLyrics(parsed))
    }

    func applyUserLyrics(_ lrc: String, for t: PlayableTrack, source: LyricsSource? = nil) -> Bool {
        let parsed = LrcParser.shared.parse(raw: lrc)
        guard !parsed.lines.isEmpty else { return false }
        let k = Self.key(t)
        userStore.choose(lrc, for: k, source: source)
        lyricsSource[k] = source
        lyricsRetry.remove(k)
        nonAiExhausted.removeValue(forKey: k)
        aiAttempted.remove(k)
        // Android LyricsLoadCoordinator.forget: a lookup still running for the song never refills memory over
        // the user's pick (its answer is dropped below the `.loading` guard), and its miss is forgotten.
        prefetchMisses.removeValue(forKey: k)
        if queuePrefetchRunning.remove(k) != nil { inFlightProviderLoads[k]?.cancel() }
        lyrics[k] = .lines(LoadedLyrics(parsed))
        touchLyricsMemory(k)
        return true
    }

    // MARK: About

    func aboutState(_ t: PlayableTrack) -> AboutState {
        AboutState.compose(server: about[Self.key(t)] ?? .loading, song: AboutSong(t))
    }

    /// The server's facts the Now Playing spine reads (Subsonic `getSong`); nil until they arrive and
    /// for every other provider.
    func spineFacts(_ t: PlayableTrack) -> SpineSourceFacts? {
        if case .ready(let f)? = about[Self.key(t)] { return f.spine }
        return nil
    }

    /// Gemini's About (when a key is saved; once per song, cached) alongside
    /// the server's facts.
    func loadAbout(_ t: PlayableTrack, client: SubsonicClient?) async {
        // A podcast episode: the entry's facts only, no song lookup.
        if SpotifyEpisodes.isEpisode(t) { return await loadFacts(t, client: client) }
        let (title, artist, album) = (t.title, t.artist, t.album)
        let gemini = Task { await SongAboutLoader.shared.ensure(title: title, artist: artist, album: album) }
        await loadFacts(t, client: client)
        await gemini.value
    }

    /// The server's facts alone, for the spine: never a Gemini request.
    func loadServerFacts(_ t: PlayableTrack, client: SubsonicClient?) async {
        await loadFacts(t, client: client)
    }

    /// The song's facts: the server's full record where there is one, else
    /// what the queue entry knows. A failed fetch shows the entry's facts and
    /// asks again next time.
    private func loadFacts(_ t: PlayableTrack, client: SubsonicClient?) async {
        let k = Self.key(t)
        if case .ready(let f)? = about[k], f.complete { return }
        let read: () async throws -> SongInfo?
        if let client, t.provider == MediaRef.companion.PROVIDER_SUBSONIC {
            read = { try await client.getSong(id: t.id) }
        } else if let plex, t.provider == PlexSource.provider {
            read = { try await plex.track(t.id) }
        } else {
            about[k] = .ready(SongFacts(t))
            return
        }
        if about[k] == nil { about[k] = .loading }
        let gen = accountGeneration
        do {
            let song = try await read()
            guard gen == accountGeneration else { return }
            if let song {
                about[k] = .ready(SongFacts(song, fallback: t))
                if t.starred == nil { hearts.report(song.starred, provider: t.provider, songId: t.id) }
                if t.userRating == nil, serverRating[k] == nil, let r = song.userRating { serverRating[k] = Int(r.int32Value) }
            } else {
                about[k] = .ready(SongFacts(t))
            }
        } catch {
            guard gen == accountGeneration else { return }
            about[k] = .ready(SongFacts(t, complete: false))
        }
    }

    // MARK: Heart

    func isFavorite(_ t: PlayableTrack) -> Bool {
        hearts.isFavorite(provider: t.provider, songId: t.id, known: known(t))
    }

    /// Whether the heart can be shown as it is: false for a Spotify song whose Liked Songs read hasn't
    /// answered (or failed), where an empty heart would be a guess.
    func isHeartKnown(_ t: PlayableTrack) -> Bool {
        t.provider != SpotifyMapping.provider || hearts.isKnown(provider: t.provider, songId: t.id, known: known(t))
    }

    /// The song's own copy of its heart; on Spotify a fresh read (SpotifyHeartRefresh) outranks it.
    private func known(_ t: PlayableTrack) -> Bool? {
        t.provider == SpotifyMapping.provider && hearts.hasReport(provider: t.provider, songId: t.id) ? nil : t.starred
    }

    /// Optimistic: the heart flips at once and flips back if the server says
    /// no (`FavoritesStore`; Apple Music adds to the library only).
    func toggleFavorite(_ t: PlayableTrack, client: SubsonicClient?, apple: AppleMusicSource? = nil) {
        // A temporary track (an Inbox entry's own audio) has no heart: it is kept through 收进资料库 (Inbox phase 2).
        guard !t.isTemporary else { return }
        hearts.toggle(provider: t.provider, songId: t.id, known: known(t), client: client, apple: apple)
    }

    // MARK: Rating

    /// 0–10: the finger's value while held, else this device's (or a synced)
    /// rating; nil = never rated. The server's stars alone don't count: Android
    /// NP reads local_ratings only, so a song is unrated until it is rated here
    /// (or on a synced device). 0 is a rating, distinct from nil.
    /// Without one of its own, the score the same song has on a copy its album is linked to (album links,
    /// `linkedSongs`); a score given here still lands on this song, and from then on its own wins.
    func rating(_ t: PlayableTrack) -> Double? {
        let k = Self.key(t)
        if let d = draftRating[k] { return d }
        if let own = ratings.rating(provider: t.provider, songId: t.id) { return own }
        return linkedRating(t)
    }

    /// The first score among the songs on [t]'s linked album copies that are [t] (nil: unlinked, or none scored).
    func linkedRating(_ t: PlayableTrack) -> Double? {
        for id in linkedSongs[Self.key(t)] ?? [] {
            if let r = ratings.rating(provider: t.provider, songId: id) { return r }
        }
        return nil
    }

    /// Reads which songs on the copies [t]'s album is linked to ([linkedAlbumIds], raw ids in its provider) are
    /// [t], pairing each copy's track list with its own album's (`AlbumLinkRules.counterpart`, the album page's
    /// pairing). [albumTracks] gives an album's tracks (the store's kept page, loaded when missing); nil when it
    /// can't be read. Run again whenever the song or its links change.
    func resolveLinkedSongs(_ t: PlayableTrack, linkedAlbumIds: [String],
                            albumTracks: (String) async -> [Track]?) async {
        let k = Self.key(t)
        guard let albumId = t.albumId, !albumId.isEmpty, !albumId.hasPrefix("song:"), !linkedAlbumIds.isEmpty,
              let current = await albumTracks(albumId), !current.isEmpty else {
            if !Task.isCancelled { linkedSongs[k] = nil }
            return
        }
        var found: [String] = []
        for id in linkedAlbumIds where id != albumId {
            guard let other = await albumTracks(id),
                  let match = AlbumLinkRules.counterpart(of: t.id, current: current, other: other) else { continue }
            found.append(match)
        }
        guard !Task.isCancelled else { return }
        linkedSongs[k] = found.isEmpty ? nil : found
    }

    func dragRating(_ value: Double?, _ t: PlayableTrack) {
        // A temporary track is rated once it is kept in a library (Inbox phase 2): its writes are ignored.
        guard let value, !t.isTemporary else { return }
        draftRating[Self.key(t)] = value
    }

    /// A held rating whose song was replaced: dropped, never committed.
    func discardDraftRating(_ t: PlayableTrack) {
        draftRating[Self.key(t)] = nil
    }

    /// Release: stored locally whatever happens (Android rule), then sent as
    /// 0–5 stars. The song stays owed to its account's server (`RatingOutbox`)
    /// until a push lands, so one given offline goes out again later.
    func commitRating(_ t: PlayableTrack, client: SubsonicClient?) {
        let k = Self.key(t)
        guard let value = draftRating.removeValue(forKey: k), !t.isTemporary else { return }
        ratings.set(value, provider: t.provider, songId: t.id)
        sendRating(t, client: client)
    }

    /// Back to not rated (the rating bar dropped on its clear button, or VoiceOver's "Clear rating"; Android
    /// `clearRating`, PR #395): any held value is dropped, the row stays as "not rated" so cloud sync sends a clear
    /// (the bare `rating: 0`, never a 0.0 or a delete), and Subsonic gets 0 stars. Returns the score it had, for
    /// Undo; nil when there was none (nothing changes).
    @discardableResult
    func clearRating(_ t: PlayableTrack, client: SubsonicClient?) -> Double? {
        draftRating[Self.key(t)] = nil
        guard !t.isTemporary, let was = ratings.rating(provider: t.provider, songId: t.id) else { return nil }
        ratings.clear(provider: t.provider, songId: t.id)
        sendRating(t, client: client)
        return was
    }

    /// Undo of a clear: the score it had, stored and sent again.
    func restoreRating(_ value: Double, _ t: PlayableTrack, client: SubsonicClient?) {
        draftRating[Self.key(t)] = nil
        ratings.set(value, provider: t.provider, songId: t.id)
        sendRating(t, client: client)
    }

    /// The song's stored score (or its clear) to its Subsonic or Plex server through the outbox.
    private func sendRating(_ t: PlayableTrack, client: SubsonicClient?) {
        if t.provider == PlexSource.provider, let scope = AccountScope.shared.plex {
            let entry = RatingOutbox.Entry(scope: scope, songId: t.id)
            outbox.mark(entry)
            guard let plex else { return }
            let (outbox, ratings) = (outbox, ratings)
            Task { await outbox.pushPlex(entry, ratings: ratings, activeScope: { AccountScope.shared.plex }, source: plex) }
            return
        }
        let k = Self.key(t)
        guard t.provider == MediaRef.companion.PROVIDER_SUBSONIC, let scope = AccountScope.shared.subsonic else { return }
        let entry = RatingOutbox.Entry(scope: scope, songId: t.id)
        outbox.mark(entry)
        guard let client else { return }
        let gen = accountGeneration
        let ratings = ratings
        Task {
            var sent: Int32?
            let outcome = await outbox.push(entry, next: {
                let next = RatingOutbox.next(entry, ratings: ratings, activeScope: AccountScope.shared.subsonic)
                if case .send(let stars) = next { sent = stars }
                return next
            }, send: { stars in
                try await client.setRating(id: t.id, rating: stars)
            })
            guard outcome == .sent, gen == accountGeneration, let sent else { return }
            serverRating[k] = Int(sent)
        }
    }
}

/// The song a note is written FOR (Android NoteTarget), captured with its
/// moment when writing begins; title and artist travel with it so a draft
/// can still be filed and named after the player has moved on.
struct NoteTarget: Equatable {
    var provider: String
    var rawId: String
    var title: String
    var artist: String

    func sameSong(_ other: NoteTarget) -> Bool { provider == other.provider && rawId == other.rawId }

    /// Whether saving a note to [target] lights Now Playing (Android `shouldGlowNoteSave`): not when the song moved on
    /// while the listener wrote and the note lands on the previous one, whose line isn't the one on screen.
    static func shouldGlowNoteSave(target: NoteTarget?, current: NoteTarget) -> Bool {
        target.map { $0.sameSong(current) } ?? true
    }
}
