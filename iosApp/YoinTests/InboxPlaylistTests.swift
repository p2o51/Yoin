import XCTest
import YoinShared
@testable import Yoin

/// Shared playlists in the Inbox (YOI-63, Android InboxPlaylistMatcherTest / SharedPlaylistReaderTest /
/// InboxRepository's playlist half): the songs kept with the entry (and read back from an older file), the reader's
/// parsers, Share to Yoin keeping a NetEase playlist's songs, matching per account in the background (the cap, the
/// listener's picks standing), replace / remove, and the row's per-account lines.
@MainActor
final class InboxPlaylistTests: XCTestCase {
    private var clock: Int64 = 1_000_000
    private var ids = 0

    private let netEase = "https://music.163.com/playlist?id=2829883282"

    private func makeStore() -> InboxStore {
        let defaults = UserDefaults(suiteName: "inbox-playlist-tests-\(UUID().uuidString)")!
        let store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: defaults, mode: .cap10))
        store.clock = { [unowned self] in clock += 1_000; return clock }
        store.newId = { [unowned self] in ids += 1; return "e\(ids)" }
        return store
    }

    private func songs(_ n: Int) -> [InboxPlaylistTrack] {
        (0..<n).map { InboxPlaylistTrack(title: "Song \($0)", artists: ["Artist \($0 % 3)"], durationSec: 200) }
    }

    private func settle() async {
        for _ in 0..<40 { await Task.yield() }
        try? await Task.sleep(for: .milliseconds(80))
    }

    // MARK: Store

    func test_should_readAnOlderFile_withNoPlaylists() throws {
        let store = makeStore()
        store.keepTextPlaylist(name: "Mix", artistLine: "", tracks: songs(2))
        let book = store.book
        var json = try XCTUnwrap(JSONSerialization.jsonObject(with: JSONEncoder().encode(book)) as? [String: Any])
        json["playlists"] = nil
        json["playlistMatches"] = nil
        let old = try JSONDecoder().decode(InboxBook.self, from: JSONSerialization.data(withJSONObject: json))
        XCTAssertEqual(old.entries.count, 1)
        XCTAssertTrue(old.playlists.isEmpty)
        let round = try JSONDecoder().decode(InboxBook.self, from: JSONEncoder().encode(book))
        XCTAssertEqual(round, book, "the songs and matches survive a write and a read")
    }

    func test_should_keepATextList_asItsOwnPlaylistEntry_neverMerged() {
        let store = makeStore()
        let a = store.keepTextPlaylist(name: " Mix ", artistLine: "A and B", tracks: songs(3))
        let b = store.keepTextPlaylist(name: "Mix", artistLine: "A and B", tracks: songs(2))
        XCTAssertNotEqual(a.entryId, b.entryId, "two lists with one name are two entries")
        let entry = store.entry(a.entryId)
        XCTAssertEqual(entry?.kind, .playlist)
        XCTAssertEqual(entry?.origin, .text)
        XCTAssertEqual(entry?.title, "Mix")
        XCTAssertEqual(entry?.dedupeKey, "text|\(a.entryId)")
        XCTAssertEqual(entry?.keepsSongs, true)
        XCTAssertEqual(entry?.opensInYoin, false, "no link: it opens as its songs' page")
        XCTAssertEqual(store.playlist(a.entryId)?.tracks.count, 3)
        XCTAssertEqual(store.playlist(a.entryId)?.service, InboxPlaylist.textService)
        store.undo(b)
        XCTAssertNil(store.entry(b.entryId))
        XCTAssertNil(store.playlist(b.entryId), "undo takes its songs too")
    }

    func test_should_rollTheOldestOff_whenATextListFillsTheInbox() {
        let store = makeStore()
        for i in 0..<InboxCapacity.freeLimit {
            store.add(InboxDraft(kind: .song, title: "S\(i)", artist: "A", origin: .searched))
        }
        let kept = store.keepTextPlaylist(name: "List", artistLine: "", tracks: songs(2))
        XCTAssertEqual(kept.evicted.count, 1)
        XCTAssertEqual(store.items.first?.entry.id, kept.entryId)
    }

    func test_should_markAReplacedSongPicked_andARemovedOneRemoved() {
        let store = makeStore()
        let id = store.keepTextPlaylist(name: "List", artistLine: "", tracks: songs(4)).entryId
        store.savePlaylistMatch(id, InboxPlaylistMatch(
            profileId: "p1", provider: "subsonic", checkedCount: 4, totalTracks: 4,
            tracks: [InboxPlaylistTrackMatch(position: 0, status: .matched, trackId: "subsonic:a"),
                     InboxPlaylistTrackMatch(position: 1, status: .notFound),
                     InboxPlaylistTrackMatch(position: 2, status: .uncertain, trackId: "subsonic:c"),
                     InboxPlaylistTrackMatch(position: 3, status: .notFound)],
            completed: true, updatedAt: 0))
        XCTAssertEqual(store.playlistMatch(id, profileId: "p1")?.foundCount, 1, "an uncertain guess isn't played")
        store.setPlaylistTrack(id, profileId: "p1", provider: "subsonic", position: 1,
                               InboxPlaylistTrackMatch(position: 9, status: .matched, trackId: "subsonic:b", title: "B"))
        store.setPlaylistTrack(id, profileId: "p1", provider: "subsonic", position: 3, nil)
        let match = store.playlistMatch(id, profileId: "p1")
        XCTAssertEqual(match?.byPosition[1]?.status, .picked)
        XCTAssertEqual(match?.byPosition[1]?.position, 1)
        XCTAssertEqual(match?.byPosition[3]?.status, .removed)
        XCTAssertEqual(match?.foundCount, 2)
        XCTAssertEqual(match?.effectiveTotal, 3)
        XCTAssertEqual(match?.playable.map(\.trackId), ["subsonic:a", "subsonic:b"])
    }

    func test_should_forgetARemovedAccountsPlaylistAnswers() {
        let store = makeStore()
        let id = store.keepTextPlaylist(name: "List", artistLine: "", tracks: songs(1)).entryId
        for p in ["p1", "p2"] {
            store.savePlaylistMatch(id, InboxPlaylistMatch(profileId: p, provider: "subsonic", checkedCount: 1,
                                                           totalTracks: 1, tracks: [], completed: true, updatedAt: 0))
        }
        store.forgetProfiles(except: ["p1"])
        XCTAssertEqual(Set(store.playlistMatches(id).keys), ["p1"])
    }

    func test_should_readAnUnknownStatus_asNotFound() throws {
        let json = #"{"position":2,"status":"something_new"}"#.data(using: .utf8)!
        XCTAssertEqual(try JSONDecoder().decode(InboxPlaylistTrackMatch.self, from: json).status, .notFound)
    }

    func test_should_keepSongs_onlyForNetEaseAndQqPlaylists() {
        XCTAssertTrue(InboxPlaylist.readsSongs(netEase))
        XCTAssertTrue(InboxPlaylist.readsSongs("https://y.qq.com/n/ryqq/playlist/7256912512"))
        XCTAssertFalse(InboxPlaylist.readsSongs("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        XCTAssertFalse(InboxPlaylist.readsSongs("https://music.163.com/song?id=1"))
        XCTAssertFalse(InboxPlaylist.readsSongs(nil))
    }

    // MARK: Reader

    func test_should_parseANetEasePlaylist_andItsLaterSongsByBatch() async throws {
        let v6: [String: Any] = ["code": 200, "playlist": [
            "name": "夜航", "coverImgUrl": "http://p1.music.126.net/c.jpg", "trackCount": 3,
            "creator": ["nickname": "林间"], "description": "desc",
            "tracks": [["id": 11, "name": "晴天", "ar": [["name": "周杰伦"]], "al": ["name": "叶惠美"], "dt": 269_000]],
            "trackIds": [["id": 11], ["id": 12], ["id": 13]],
        ]]
        let detail: [String: Any] = ["code": 200, "songs": [
            ["id": 13, "name": "红豆", "ar": [["name": "王菲"]], "al": ["name": "唱游"], "dt": 250_000],
            ["id": 12, "name": "后来", "ar": [["name": "刘若英"]], "al": ["name": "我等你"], "dt": 0],
        ]]
        let calls = Calls()
        let v6Data = try JSONSerialization.data(withJSONObject: v6)
        let detailData = try JSONSerialization.data(withJSONObject: detail)
        let reader = SharedPlaylistReader(fetch: { request in
            await calls.add(request)
            let path = request.url?.path ?? ""
            return (200, path.hasSuffix("/song/detail") ? detailData : v6Data)
        })
        let link = try XCTUnwrap(OpenInLink.findFirst(netEase))
        let answer = await reader.read(link)
        let read = try XCTUnwrap(answer)
        XCTAssertEqual(read.title, "夜航")
        XCTAssertEqual(read.owner, "林间")
        XCTAssertEqual(read.artworkUrl, "https://p1.music.126.net/c.jpg")
        XCTAssertEqual(read.tracks.map(\.title), ["晴天", "后来", "红豆"], "in the playlist's order")
        XCTAssertEqual(read.tracks[0].durationSec, 269)
        XCTAssertNil(read.tracks[1].durationSec)
        let requests = await calls.requests
        XCTAssertNotNil(requests.first { $0.httpMethod == "POST" }, "the songs v6 didn't carry are asked for")
        XCTAssertFalse(requests.contains { $0.value(forHTTPHeaderField: "Cookie") != nil }, "no cookie is sent")
        XCTAssertTrue(requests.allSatisfy { $0.value(forHTTPHeaderField: "Referer") == "https://music.163.com/" })
    }

    func test_should_parseQqGatewayAndWebPlaylists_withHtmlEscapes() throws {
        let gateway: [String: Any] = ["code": 0, "req": ["code": 0, "data": [
            "dirinfo": ["title": "R&amp;B &#127808;", "picurl": "http://y.gtimg.cn/x.jpg", "songnum": 2,
                        "creator": ["nick": "Q"]],
            "songlist": [["name": "Song &lt;1&gt;", "singer": [["name": "A"], ["name": "B"]], "album": ["name": "Al"],
                          "interval": 180]],
        ]]]
        let g = try XCTUnwrap(SharedPlaylistReader.parseQqGatewayPlaylist(gateway))
        XCTAssertEqual(g.title, "R&B 🍀")
        XCTAssertEqual(g.totalTracks, 2)
        XCTAssertEqual(g.tracks.first?.title, "Song <1>")
        XCTAssertEqual(g.tracks.first?.artist, "A, B")
        let web: [String: Any] = ["code": 0, "cdlist": [[
            "dissname": "Old", "nickname": "N", "logo": "https://l.jpg",
            "songlist": [["songname": "S", "albumname": "Al", "interval": 0]],
        ]]]
        let w = try XCTUnwrap(SharedPlaylistReader.parseQqWebPlaylist(web))
        XCTAssertEqual(w.tracks.first?.title, "S")
        XCTAssertEqual(w.tracks.first?.album, "Al")
        XCTAssertNil(w.tracks.first?.durationSec)
        XCTAssertNil(SharedPlaylistReader.parseQqWebPlaylist(["code": -1]))
        XCTAssertEqual(SharedPlaylistReader.decodeHtml("a<br/>b &amp; c&nbsp;"), "a\nb & c")
    }

    func test_should_parseANetEaseProgram_asAnEpisode() throws {
        let root: [String: Any] = ["code": 200, "program": [
            "name": "Ep 1", "radio": ["name": "Radio"], "coverUrl": "https://c.jpg",
            "songs": [["name": "S1", "artists": [["name": "A"]], "album": ["name": "Al"], "duration": 120_000]],
        ]]
        let read = try XCTUnwrap(SharedPlaylistReader.parseNetEaseProgram(root))
        XCTAssertTrue(read.episode)
        XCTAssertEqual(read.owner, "Radio")
        XCTAssertEqual(read.tracks.first?.durationSec, 120)
    }

    // MARK: Share to Yoin

    private final class FakeLookup: MusicLinkLookup {
        func resolve(_ link: OpenInLink) async -> OpenInLink? { link }
        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? { nil }
    }

    private final class FakeReader: SharedPlaylistReading {
        var playlist: SharedPlaylist?
        var reads = 0
        func read(_ link: OpenInLink) async -> SharedPlaylist? {
            reads += 1
            return playlist
        }
    }

    private final class RedirectLookup: MusicLinkLookup {
        var redirects: [String: OpenInLink] = [:]
        func resolve(_ link: OpenInLink) async -> OpenInLink? { redirects[link.url] ?? link }
        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? { nil }
    }

    /// Codex review on #554: a NetEase short link that leads to a playlist is kept as the playlist's own URL, so the
    /// entry keeps its songs (keepsSongs: matched in each account, opened as its songs) rather than the short link.
    func test_should_keepWhatAShortLinkLedTo_asAPlaylistWithItsSongs() async {
        let store = makeStore()
        let c = InboxCoordinator(store: store)
        c.accounts = { [] }
        c.activeId = { nil }
        let share = ShareToInbox(coordinator: c)
        let short = "https://163cn.tv/AbCd12"
        let target = OpenInLink.findFirst(netEase)!
        let lookup = RedirectLookup()
        lookup.redirects[short] = target
        share.lookup = lookup
        share.serviceEnabled = { _ in true }
        let reader = FakeReader()
        reader.playlist = SharedPlaylist(service: .netEaseMusic, title: "夜航", owner: "林间", artworkUrl: nil,
                                         description: nil, totalTracks: 3, tracks: songs(3))
        share.playlists = reader
        let kept = share.keep("分享歌单 \(short)")
        let id = await kept.reading?.value ?? nil
        let entry = store.entry(id ?? "")
        XCTAssertEqual(entry?.kind, .playlist)
        XCTAssertEqual(entry?.linkUrl, target.canonicalUrl)
        XCTAssertEqual(entry?.keepsSongs, true)
        XCTAssertEqual(store.playlist(id ?? "")?.tracks.count, 3)
    }

    func test_should_keepANetEasePlaylistsSongs_whenItIsShared() async {
        let store = makeStore()
        let c = InboxCoordinator(store: store)
        c.accounts = { [] }
        c.activeId = { nil }
        let share = ShareToInbox(coordinator: c)
        share.lookup = FakeLookup()
        share.serviceEnabled = { _ in true }
        let reader = FakeReader()
        reader.playlist = SharedPlaylist(service: .netEaseMusic, title: "夜航", owner: "林间", artworkUrl: nil,
                                         description: nil, totalTracks: 3, tracks: songs(3))
        share.playlists = reader
        var saved: [String] = []
        share.onPlaylistSaved = { saved.append($0) }
        let kept = share.keep("分享歌单 \(netEase)")
        let id = await kept.reading?.value ?? nil
        let entryId = try? XCTUnwrap(id)
        XCTAssertEqual(store.entry(entryId ?? "")?.title, "夜航")
        XCTAssertEqual(store.entry(entryId ?? "")?.artist, "林间")
        XCTAssertEqual(store.entry(entryId ?? "")?.keepsSongs, true)
        XCTAssertEqual(store.playlist(entryId ?? "")?.tracks.count, 3)
        XCTAssertEqual(store.playlist(entryId ?? "")?.linkService, .netEaseMusic)
        XCTAssertEqual(saved, [entryId].compactMap { $0 }, "its songs go to be matched")
        // Already kept: opening it reads nothing again.
        let again = await share.playlistOf(entryId ?? "")
        XCTAssertEqual(again?.tracks.count, 3)
        XCTAssertEqual(reader.reads, 1)
    }

    // MARK: Matching

    private func makeMatcher(_ store: InboxStore, accounts: [InboxAccount],
                             answer: @escaping (Int, InboxAccount) -> (any MatchDecision)) -> InboxPlaylistMatcher {
        let matcher = InboxPlaylistMatcher(store: store)
        matcher.accounts = { accounts }
        matcher.readSongs = { _ in nil }
        matcher.resolve = { tracks, account, onResolved in
            for (i, track) in tracks.enumerated() {
                let position = Int(track.id.split(separator: ":").last.flatMap { Int($0) } ?? i)
                onResolved(TrackResolution(position: Int32(i), source: track, decision: answer(position, account)), nil)
            }
            return true
        }
        return matcher
    }

    private func found(_ id: String) -> MatchTrack {
        MatchTrack(id: id, title: "T", artist: "A", album: "Al", durationSec: KotlinInt(int: 200), isrc: nil)
    }

    func test_should_matchEverySongInEveryAccount_inTheBackground() async {
        let store = makeStore()
        let id = store.keepTextPlaylist(name: "List", artistLine: "", tracks: songs(4)).entryId
        let accounts = [InboxAccount(id: "p1", provider: "subsonic", name: "Server"),
                        InboxAccount(id: "p2", provider: "spotify", name: "Spotify")]
        let matcher = makeMatcher(store, accounts: accounts) { position, account in
            if position == 3 { return MatchDecisionNotFound.shared }
            if position == 2 { return MatchDecisionAmbiguous(candidates: [self.found("\(account.provider):u\(position)")]) }
            return MatchDecisionMatched(track: self.found("\(account.provider):t\(position)"), method: .search)
        }
        matcher.enqueue(id)
        XCTAssertTrue(matcher.pending.contains(id))
        await settle()
        XCTAssertFalse(matcher.pending.contains(id))
        XCTAssertNil(matcher.active)
        for account in accounts {
            let match = store.playlistMatch(id, profileId: account.id)
            XCTAssertEqual(match?.checkedCount, 4)
            XCTAssertEqual(match?.completed, true)
            XCTAssertEqual(match?.foundCount, 2)
            XCTAssertEqual(match?.byPosition[2]?.status, .uncertain)
            XCTAssertEqual(match?.byPosition[3]?.status, .notFound)
            XCTAssertEqual(match?.playable.first?.trackId, "\(account.provider):t0")
        }
        let rows = InboxRowUI.rows(store.items, accounts: accounts, activeId: "p1", searching: [],
                                   playlistMatches: store.book.playlistMatches)
        XCTAssertEqual(rows.first?.playlistAccounts.map(\.foundCount), [2, 2])
        XCTAssertEqual(rows.first?.playlistAccounts.first?.line, InboxPlaylistCopy.foundCount(2, 4))
    }

    func test_should_stopAtTheCap_andGoOnWhenAsked() async {
        let store = makeStore()
        let id = store.keepTextPlaylist(name: "Long", artistLine: "", tracks: songs(5)).entryId
        let account = InboxAccount(id: "p1", provider: "subsonic", name: "Server")
        let matcher = makeMatcher(store, accounts: [account]) { position, _ in
            MatchDecisionMatched(track: self.found("subsonic:t\(position)"), method: .search)
        }
        matcher.autoCap = 3
        matcher.enqueue(id)
        await settle()
        XCTAssertEqual(store.playlistMatch(id, profileId: "p1")?.checkedCount, 3)
        XCTAssertEqual(store.playlistMatch(id, profileId: "p1")?.completed, false)
        XCTAssertEqual(store.playlistMatch(id, profileId: "p1")?.remainingUnchecked, 2)
        matcher.matchMissing()
        await settle()
        XCTAssertEqual(store.playlistMatch(id, profileId: "p1")?.checkedCount, 3, "the cap holds without asking")
        matcher.continueMatching(id, profileId: "p1")
        await settle()
        XCTAssertEqual(store.playlistMatch(id, profileId: "p1")?.checkedCount, 5)
        XCTAssertEqual(store.playlistMatch(id, profileId: "p1")?.completed, true)
        XCTAssertEqual(store.playlistMatch(id, profileId: "p1")?.foundCount, 5)
    }

    func test_should_keepTheListenersPick_whenMatchingRunsAgain() async {
        let store = makeStore()
        let id = store.keepTextPlaylist(name: "List", artistLine: "", tracks: songs(2)).entryId
        store.setPlaylistTrack(id, profileId: "p1", provider: "subsonic", position: 0,
                               InboxPlaylistTrackMatch(position: 0, status: .matched, trackId: "subsonic:mine"))
        let matcher = makeMatcher(store, accounts: [InboxAccount(id: "p1", provider: "subsonic", name: "S")]) { p, _ in
            MatchDecisionMatched(track: self.found("subsonic:auto\(p)"), method: .search)
        }
        matcher.continueMatching(id, profileId: "p1")
        await settle()
        let match = store.playlistMatch(id, profileId: "p1")
        XCTAssertEqual(match?.byPosition[0]?.trackId, "subsonic:mine")
        XCTAssertEqual(match?.byPosition[0]?.status, .picked)
        XCTAssertEqual(match?.byPosition[1]?.trackId, "subsonic:auto1")
    }

    func test_should_keepWhatWasAnswered_whenTheServiceStops() async {
        let store = makeStore()
        let id = store.keepTextPlaylist(name: "List", artistLine: "", tracks: songs(4)).entryId
        let matcher = InboxPlaylistMatcher(store: store)
        matcher.accounts = { [InboxAccount(id: "p1", provider: "spotify", name: "Spotify")] }
        matcher.resolve = { tracks, _, onResolved in
            onResolved(TrackResolution(position: 0, source: tracks[0],
                                       decision: MatchDecisionMatched(track: self.found("spotify:t0"), method: .search)), nil)
            throw RestoreInterrupted(message: "rate limited", left: 3)
        }
        matcher.enqueue(id)
        await settle()
        let match = store.playlistMatch(id, profileId: "p1")
        XCTAssertEqual(match?.checkedCount, 1)
        XCTAssertEqual(match?.completed, false)
        XCTAssertEqual(match?.foundCount, 1)
    }

    // MARK: Search again

    func test_should_lookAgainOnlyForTheMissing_andKeepTheRest() async {
        let store = makeStore()
        let id = store.keepTextPlaylist(name: "List", artistLine: "", tracks: songs(6)).entryId
        let account = InboxAccount(id: "p1", provider: "subsonic", name: "Server")
        var asked: [Int] = []
        var late = false
        let matcher = makeMatcher(store, accounts: [account]) { position, _ in
            asked.append(position)
            if [1, 3, 4].contains(position), !late { return MatchDecisionNotFound.shared }
            if position == 4 { return MatchDecisionNotFound.shared }
            return MatchDecisionMatched(track: self.found("subsonic:t\(position)"), method: .search)
        }
        matcher.enqueue(id)
        await settle()
        store.setPlaylistTrack(id, profileId: "p1", provider: "subsonic", position: 3, nil)
        asked = []
        late = true
        let done = await matcher.refresh(id, profileId: "p1")
        XCTAssertTrue(done)
        XCTAssertEqual(asked, [1, 4], "the found ones and the one taken out aren't looked for")
        let match = store.playlistMatch(id, profileId: "p1")
        XCTAssertEqual(match?.byPosition[1]?.trackId, "subsonic:t1")
        XCTAssertEqual(match?.byPosition[3]?.status, .removed)
        XCTAssertEqual(match?.byPosition[4]?.status, .notFound)
        XCTAssertEqual(match?.checkedCount, 6)
        XCTAssertFalse(matcher.pending.contains(id))
    }

    func test_should_sayItDidntGoThrough_whenSearchAgainCantReachTheAccount() async {
        let store = makeStore()
        let id = store.keepTextPlaylist(name: "List", artistLine: "", tracks: songs(3)).entryId
        let account = InboxAccount(id: "p1", provider: "subsonic", name: "Server")
        let matcher = makeMatcher(store, accounts: [account]) { _, _ in MatchDecisionNotFound.shared }
        matcher.enqueue(id)
        await settle()
        matcher.resolve = { tracks, _, onResolved in
            onResolved(TrackResolution(position: 0, source: tracks[0],
                                       decision: MatchDecisionMatched(track: self.found("subsonic:t0"), method: .search)), nil)
            throw RestoreInterrupted(message: "offline", left: 2)
        }
        let done = await matcher.refresh(id, profileId: "p1")
        XCTAssertFalse(done)
        let match = store.playlistMatch(id, profileId: "p1")
        XCTAssertEqual(match?.foundCount, 1, "what was found before it stopped is kept")
        XCTAssertEqual(match?.checkedCount, 3)
        matcher.accounts = { [] }
        let gone = await matcher.refresh(id, profileId: "p1")
        XCTAssertFalse(gone)
    }

    func test_should_leaveTheSongsPastTheCap_untilNothingElseIsMissing() async {
        let store = makeStore()
        let id = store.keepTextPlaylist(name: "Long", artistLine: "", tracks: songs(5)).entryId
        var missing: Set<Int> = [1]
        let matcher = makeMatcher(store, accounts: [InboxAccount(id: "p1", provider: "subsonic", name: "S")]) { position, _ in
            if missing.contains(position) { return MatchDecisionNotFound.shared }
            return MatchDecisionMatched(track: self.found("subsonic:t\(position)"), method: .search)
        }
        matcher.autoCap = 3
        matcher.enqueue(id)
        await settle()
        missing = []
        _ = await matcher.refresh(id, profileId: "p1")
        XCTAssertEqual(store.playlistMatch(id, profileId: "p1")?.checkedCount, 3)
        XCTAssertEqual(store.playlistMatch(id, profileId: "p1")?.foundCount, 3)
        _ = await matcher.refresh(id, profileId: "p1")
        XCTAssertEqual(store.playlistMatch(id, profileId: "p1")?.checkedCount, 5)
    }

    // MARK: The page

    private func page(_ statuses: [InboxPlaylistTrackMatch.Status?], checked: Int, active: InboxPlaylistProgress? = nil) -> InboxPlaylistPageUI {
        let store = makeStore()
        let id = store.keepTextPlaylist(name: "List", artistLine: "", tracks: songs(statuses.count)).entryId
        let tracks = statuses.enumerated().compactMap { i, status in
            status.map { InboxPlaylistTrackMatch(position: i, status: $0, trackId: $0 == .notFound || $0 == .removed ? nil : "subsonic:t\(i)",
                                                 title: $0 == .notFound || $0 == .removed ? nil : "T\(i)") }
        }
        let match = InboxPlaylistMatch(profileId: "p1", provider: "subsonic", checkedCount: checked, totalTracks: statuses.count,
                                       tracks: tracks, completed: checked == statuses.count, updatedAt: 0)
        return InboxPlaylistPageUI(entry: store.entry(id)!, playlist: store.playlist(id)!, match: match, active: active)
    }

    func test_should_sortTheSongs_foundMissingAndUnsure() {
        let page = page([.matched, .notFound, .uncertain, .removed, .picked, nil], checked: 5)
        XCTAssertEqual(page.found.map(\.position), [0, 4])
        XCTAssertEqual(page.missing.map(\.position), [1, 2])
        XCTAssertNil(page.missing[0].candidate)
        XCTAssertEqual(page.missing[1].candidate?.title, "T2", "the one it may be is offered")
        XCTAssertEqual(page.remaining, 1)
        XCTAssertTrue(page.refreshable)
        XCTAssertEqual(page.strip, [1, 0, 0, 1, 0], "the one taken out has no mark")
    }

    func test_should_showTheListAsItCame_whileNothingIsKnown() {
        let active = InboxPlaylistProgress(entryId: "e", profileId: "p1", profileName: "S", done: 1, total: 3)
        let waiting = page([nil, nil, nil], checked: 0, active: active)
        XCTAssertEqual(waiting.slabs(waits: true).map(\.title), ["Song 0", "Song 1", "Song 2"])
        XCTAssertTrue(waiting.slabs(waits: false).isEmpty, "a share's own songs are listed above")
        XCTAssertFalse(waiting.refreshable, "it is being looked for")
        XCTAssertEqual(waiting.strip, [0.5, 0, 0])
        XCTAssertFalse(page([.matched, .matched], checked: 2).refreshable)
    }

    func test_should_shareAMark_whenTheListIsLongerThanTheStrip() {
        let marks = InboxPlaylistStrip.marks(300, width: 200)
        XCTAssertLessThan(marks.count, 300)
        XCTAssertEqual(marks.first?.lowerBound, 0)
        XCTAssertEqual(marks.last?.upperBound, 300)
        XCTAssertTrue(zip(marks, marks.dropFirst()).allSatisfy { $0.upperBound == $1.lowerBound })
        XCTAssertEqual(InboxPlaylistStrip.marks(3, width: 200).count, 3)
        XCTAssertTrue(InboxPlaylistStrip.marks(0, width: 200).isEmpty)
    }

    func test_should_readAnAnswer_keptBeforeItHadACover() throws {
        let old = #"{"position":2,"status":"matched","trackId":"subsonic:s1","title":"T","albumId":"al9"}"#
        let match = try JSONDecoder().decode(InboxPlaylistTrackMatch.self, from: Data(old.utf8))
        XCTAssertNil(match.artworkUrl)
        XCTAssertNil(match.coverKey)
        XCTAssertTrue(match.isPlayable)
    }

    func test_should_carryTheSearchsAlbum_onAMatch() {
        let source = InboxPlaylistMatcher.source("e1", 4, InboxPlaylistTrack(title: "晴天", artists: ["周杰伦", "x"]))
        XCTAssertEqual(source.id, "inbox-shared:e1:4")
        XCTAssertEqual(source.artist, "周杰伦, x")
        let hit = CatalogTrack(track: found("subsonic:s1"), albumProvider: "subsonic", albumId: "al9")
        let row = InboxPlaylistMatcher.answer(4, TrackResolution(position: 0, source: source,
                                                                 decision: MatchDecisionMatched(track: hit.track, method: .search)),
                                              found: hit)
        XCTAssertEqual(row.albumId, "al9")
        XCTAssertEqual(row.provider, "subsonic")
        XCTAssertEqual(row.rawId, "s1")
        XCTAssertEqual(row.durationSec, 200)
        let entry = InboxPlaylistActions.entry(row, number: 1, store: AppModel.shared.store)
        XCTAssertEqual(entry?.album.id, MediaId(provider: "subsonic", rawId: "al9"))
        XCTAssertEqual(entry?.track.id, MediaId(provider: "subsonic", rawId: "s1"))
    }
}

private actor Calls {
    var requests: [URLRequest] = []
    func add(_ r: URLRequest) { requests.append(r) }
}
