import Foundation
import Network
import SwiftUI
import XCTest
import YoinShared
@testable import Yoin

/// Search on every service: more pages, a library still being read, a failure that says so, and the app's other
/// searches (Share elsewhere, a screenshot's songs, the cloud data) behaving as Library search does.
@MainActor
final class SearchKeepsTests: XCTestCase {
    private var tempDirs: [URL] = []
    private var suites: [String] = []

    override func tearDown() async throws {
        SearchKeepsStub.set { _ in (200, "{}") }
        for dir in tempDirs { try? FileManager.default.removeItem(at: dir) }
        for suite in suites { UserDefaults.standard.removePersistentDomain(forName: suite) }
        tempDirs = []
        suites = []
    }

    private func makeStore(_ active: ActiveSource, apple: AppleMusicSource? = nil, spotify: SpotifySource? = nil,
                           session: ServerSession? = nil) -> LibraryStore {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("yoin-search-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        tempDirs.append(dir)
        let suite = "yoin-search-\(UUID().uuidString)"
        suites.append(suite)
        let sources = SourceSelection(subsonicSignedIn: active == .subsonic, defaults: UserDefaults(suiteName: suite)!)
        sources.use(active)
        let store = LibraryStore(session: session ?? ServerSession(), sources: sources,
                                 appleMusic: apple ?? AppleMusicSource(storefront: "us") { _, _ in [:] },
                                 history: HistoryStore(fileURL: nil), notes: NotesStore(fileURL: dir.appendingPathComponent("n.json")),
                                 ratings: LocalRatings(fileURL: dir.appendingPathComponent("r.json")),
                                 disk: DetailDiskCache(directory: dir.appendingPathComponent("disk")),
                                 spotifyAccount: spotify.map { ($0, "sp-test") })
        store.memoryHydrationSleep = { _ in }
        return store
    }

    // MARK: Apple Music's next pages

    private nonisolated static func appleSongs(_ range: Range<Int>, library: Bool = false) -> [AppleMusicJSON.Object] {
        range.map { i in
            ["id": library ? "i.\(i)" : "\(i)", "type": library ? "library-songs" : "songs",
             "attributes": ["name": "Song \(i)", "artistName": "A", "albumName": "B", "durationInMillis": 1000,
                            "playParams": ["id": library ? "i.\(i)" : "\(i)"]]]
        }
    }

    func test_should_readTheNextPage_when_appleMusicsCatalogHasMore() async {
        let apple = AppleMusicSource(storefront: "us") { path, query in
            guard path.hasSuffix("/search") else { return [:] }
            let offset = Int(query["offset"] ?? "0") ?? 0
            var songs: AppleMusicJSON.Object = ["data": Self.appleSongs(offset..<(offset + 25))]
            if offset < 50 { songs["next"] = "/v1/catalog/us/search?offset=\(offset + 25)&term=love&types=songs" }
            return ["results": ["songs": songs]]
        }
        let store = makeStore(.appleMusic, apple: apple)
        await store.runSearch("love", scope: .catalog)
        XCTAssertEqual(store.search?.songs.count, 25)
        XCTAssertEqual(store.searchMore(.songs), .available)
        XCTAssertEqual(store.searchMore(.albums), .none)
        await store.loadMoreSearch(.songs)
        XCTAssertEqual(store.search?.songs.count, 50)
        await store.loadMoreSearch(.songs)
        XCTAssertEqual(store.search?.songs.map(\.track.id.rawId), (0..<75).map(String.init))
        XCTAssertEqual(store.searchMore(.songs), .none, "the last page has no next")
    }

    func test_should_readTheNextPage_when_appleMusicsLibraryHasMore() async {
        let apple = AppleMusicSource(storefront: "us") { path, query in
            guard path.hasSuffix("/library/search") else { return [:] }
            let offset = Int(query["offset"] ?? "0") ?? 0
            var songs: AppleMusicJSON.Object = ["data": Self.appleSongs(offset..<(offset + 25), library: true)]
            if offset == 0 { songs["next"] = "/v1/me/library/search?offset=25&term=love&types=library-songs" }
            return ["results": ["library-songs": songs]]
        }
        let store = makeStore(.appleMusic, apple: apple)
        await store.runSearch("love", scope: .library)
        XCTAssertEqual(store.searchMore(.songs), .available)
        await store.loadMoreSearch(.songs)
        XCTAssertEqual(store.search?.songs.count, 50)
        XCTAssertEqual(store.searchMore(.songs), .none)
    }

    // MARK: A server's next pages

    func test_should_askTheServerForMore_when_itGaveAllThatWasAsked() async throws {
        let server = try TinySubsonic(songs: 95)
        defer { server.stop() }
        let account = ServerSession.Account(baseUrl: "http://127.0.0.1:\(server.port)", username: "u", password: "p")
        let session = ServerSession()
        session.install(ServerSession.Probe(client: SubsonicClient(baseUrl: account.baseUrl, username: "u", password: "p"),
                                            server: .init(type: "navidrome", version: "1"), openSubsonic: false), account: account)
        let store = makeStore(.subsonic, session: session)
        await store.runSearch("song")
        XCTAssertEqual(store.searchPhase, .loaded, store.searchFailure ?? "")
        XCTAssertEqual(store.search?.songs.count, 40)
        XCTAssertEqual(store.searchMore(.songs), .available)
        await store.loadMoreSearch(.songs)
        XCTAssertEqual(store.search?.songs.count, 80)
        await store.loadMoreSearch(.songs)
        XCTAssertEqual(store.search?.songs.map(\.track.id.rawId), (0..<95).map { "s\($0)" }, "each song once, in the server's order")
        XCTAssertEqual(store.searchMore(.songs), .none)
    }

    func test_should_sayItInOneLine_when_theServerCantBeReached() async {
        let account = ServerSession.Account(baseUrl: "http://127.0.0.1:1", username: "u", password: "p")
        let session = ServerSession()
        session.install(ServerSession.Probe(client: SubsonicClient(baseUrl: account.baseUrl, username: "u", password: "p"),
                                            server: .init(type: "navidrome", version: "1"), openSubsonic: false), account: account)
        let store = makeStore(.subsonic, session: session)
        await store.runSearch("song")
        XCTAssertEqual(store.searchPhase, .failed)
        XCTAssertEqual(store.searchFailure, String(localized: "Couldn't reach the server"))
    }

    // MARK: Spotify's saved library while it is read

    private func spotify() -> SpotifySource {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.protocolClasses = [SearchKeepsStub.self]
        return SpotifySource(api: SpotifyWebAPI(token: { "tok" }, session: URLSession(configuration: cfg), maxRetries: 0, sleep: { _ in }))
    }

    private nonisolated static func liked(_ id: String, _ name: String) -> String {
        #"{"track":{"id":"\#(id)","name":"\#(name)","type":"track","duration_ms":1000,"artists":[{"id":"ar","name":"Artist"}],"album":{"id":"al","name":"Album","album_type":"album","artists":[{"id":"ar","name":"Artist"}]}}}"#
    }

    func test_should_keepLoading_when_theSavedLibraryIsStillBeingRead() async {
        // Liked Songs has a second page, held back; the song searched is on it.
        SearchKeepsStub.set { request in
            let url = request.url!.absoluteString
            guard url.contains("me/tracks") else { return (200, #"{"items":[],"artists":{"items":[]},"next":null}"#) }
            if url.contains("offset=50") || url.contains("offset=1&") || url.hasSuffix("offset=1") {
                Thread.sleep(forTimeInterval: 0.6)
                return (200, #"{"items":["# + Self.liked("old", "Old Favourite") + #"],"next":null,"total":2}"#)
            }
            return (200, #"{"items":["# + Self.liked("new", "New Song") + #"],"next":"https://api.spotify.com/v1/me/tracks?offset=50","total":2}"#)
        }
        let store = makeStore(.spotify, spotify: spotify())
        await store.loadSongs()
        XCTAssertFalse(store.songs.isEmpty, "the first page is in")
        await store.runSearch("old favourite", scope: .library)
        XCTAssertEqual(store.searchPhase, .loading, "nothing found yet is not \"No results\"")
        for _ in 0..<60 where store.searchPhase == .loading { try? await Task.sleep(for: .milliseconds(100)) }
        XCTAssertEqual(store.searchPhase, .loaded)
        XCTAssertEqual(store.search?.songs.map(\.track.title), ["Old Favourite"])
    }

    /// Liked Songs in three pages of 50, the later two held back; the song searched for is on the last.
    private nonisolated static func slowLibrary(_ request: URLRequest) -> (Int, String) {
        let url = request.url!
        guard url.path.contains("me/tracks") else { return (200, #"{"items":[],"artists":{"items":[]},"next":null}"#) }
        let offset = Int(URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "offset" }?.value ?? "0") ?? 0
        if offset > 0 { Thread.sleep(forTimeInterval: 0.4) }
        let last = offset >= 100
        let rows = last ? [liked("old", "Old Favourite")] : (offset..<(offset + 50)).map { liked("s\($0)", "Song \($0)") }
        let next = last ? "null" : #""https://api.spotify.com/v1/me/tracks?offset=\#(offset + 50)""#
        return (200, #"{"items":[\#(rows.joined(separator: ","))],"next":\#(next),"total":101}"#)
    }

    func test_should_keepLoading_when_aSecondSearchComesWhileAPageIsBeingRead() async {
        SearchKeepsStub.set(Self.slowLibrary)
        let store = makeStore(.spotify, spotify: spotify())
        await store.loadSongs()
        await store.runSearch("old", scope: .library)
        for _ in 0..<200 where store.songsMore != .loading { try? await Task.sleep(for: .milliseconds(5)) }
        XCTAssertEqual(store.songsMore, .loading, "the first search is reading a page")
        await store.runSearch("old favourite", scope: .library)
        try? await Task.sleep(for: .milliseconds(100))
        XCTAssertEqual(store.searchPhase, .loading, "the library isn't read yet: not \"No results\"")
        for _ in 0..<100 where store.searchPhase == .loading { try? await Task.sleep(for: .milliseconds(50)) }
        XCTAssertEqual(store.searchPhase, .loaded)
        XCTAssertEqual(store.search?.query, "old favourite")
        XCTAssertEqual(store.search?.songs.map(\.track.title), ["Old Favourite"])
    }

    func test_should_keepLoading_when_librarysSongsAreReadingAPage() async {
        SearchKeepsStub.set(Self.slowLibrary)
        let store = makeStore(.spotify, spotify: spotify())
        await store.loadLibrary(nil)
        await store.loadSongs()
        let scrolled = Task { await store.loadMoreSongs() }
        for _ in 0..<200 where store.songsMore != .loading { try? await Task.sleep(for: .milliseconds(5)) }
        XCTAssertEqual(store.songsMore, .loading)
        await store.runSearch("old favourite", scope: .library)
        // The page Library asked for goes on being read when its row leaves the screen.
        scrolled.cancel()
        for _ in 0..<100 where store.searchPhase == .loading { try? await Task.sleep(for: .milliseconds(50)) }
        XCTAssertEqual(store.searchPhase, .loaded)
        XCTAssertEqual(store.search?.songs.map(\.track.title), ["Old Favourite"])
        XCTAssertEqual(store.songs.count, 101)
    }

    // MARK: Share elsewhere

    @MainActor private final class Answers: ShareElsewhereSearcher {
        var next: [ShareCandidate] = []
        func canSearch(_ service: OpenInLink.Service, kind: ShareKind) -> Bool { true }
        func search(_ service: OpenInLink.Service, subject: ShareSubject, query: String) async throws -> [ShareCandidate] { next }
        func describe(_ service: OpenInLink.Service, kind: ShareKind, url: String) async -> ShareCandidate? { nil }
    }

    func test_should_keepTheTilesLink_when_aNewSearchIsLeftWithoutAPick() async {
        let subject = ShareSubject(kind: .track, title: "Song", artist: "A", durationSec: 200, isrc: nil, sourceName: "Spotify",
                                   sourceService: .spotify, sourceUrl: "https://open.spotify.com/track/1")
        func candidate(_ url: String) -> ShareCandidate {
            ShareCandidate(service: .qqMusic, kind: .track, title: "Song", artist: "A", url: url, durationSec: 200)
        }
        let answers = Answers()
        answers.next = [candidate("https://y.qq.com/first")]
        let s = ShareElsewhereSession(subject: subject, services: [.qqMusic], searcher: answers, aggregate: nil, region: "JP",
                                      serviceTimeout: .seconds(5))
        s.start()
        for _ in 0..<50 where s.state.shown(.qqMusic) == nil { try? await Task.sleep(for: .milliseconds(10)) }
        XCTAssertEqual(s.state.shown(.qqMusic)?.url, "https://y.qq.com/first")

        answers.next = [candidate("https://y.qq.com/other")]
        s.searchService(.qqMusic, query: "other words")
        for _ in 0..<50 where s.state.slot(.qqMusic)?.result == .loading { try? await Task.sleep(for: .milliseconds(10)) }
        XCTAssertEqual(s.state.slot(.qqMusic)?.result.candidates?.first?.url, "https://y.qq.com/other")
        XCTAssertEqual(s.state.shown(.qqMusic)?.url, "https://y.qq.com/first", "nothing picked: the link stays")

        answers.next = []
        s.searchService(.qqMusic, query: "nothing at all")
        for _ in 0..<50 where s.state.slot(.qqMusic)?.result == .loading { try? await Task.sleep(for: .milliseconds(10)) }
        XCTAssertEqual(s.state.shown(.qqMusic)?.url, "https://y.qq.com/first", "nothing found: the link stays")
    }

    // MARK: Cloud data

    func test_should_findARecordAsLibrarySearchDoes() {
        XCTAssertTrue(CloudDataCopy.matches("beyonce", "Halo", "Beyoncé"))
        XCTAssertTrue(CloudDataCopy.matches("halo beyonce", "Halo", "Beyoncé"), "title and artist together")
        XCTAssertTrue(CloudDataCopy.matches("ｈａｌｏ", "Halo", "Beyoncé"))
        XCTAssertTrue(CloudDataCopy.matches("  ", "Halo", "Beyoncé"))
        XCTAssertFalse(CloudDataCopy.matches("halo adele", "Halo", "Beyoncé"))
    }
}

private final class SearchKeepsStub: URLProtocol {
    private static let lock = NSLock()
    nonisolated(unsafe) private static var route: @Sendable (URLRequest) -> (Int, String) = { _ in (200, "{}") }
    static func set(_ r: @escaping @Sendable (URLRequest) -> (Int, String)) { lock.withLock { route = r } }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func startLoading() {
        let r = Self.lock.withLock { Self.route }
        let (status, body) = r(request)
        client?.urlProtocol(self, didReceive: HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: "HTTP/1.1",
                                                              headerFields: nil)!, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
    override func stopLoading() {}
}

/// A server on this device that answers search3 with the first `songCount` of its songs, and nothing else.
private final class TinySubsonic: @unchecked Sendable {
    private let listener: NWListener
    private let queue = DispatchQueue(label: "tiny-subsonic")
    var port: UInt16 { listener.port?.rawValue ?? 0 }

    init(songs: Int) throws {
        listener = try NWListener(using: .tcp, on: .any)
        let ready = DispatchSemaphore(value: 0)
        listener.stateUpdateHandler = { if case .ready = $0 { ready.signal() } }
        listener.newConnectionHandler = { [queue] c in
            c.start(queue: queue)
            c.receive(minimumIncompleteLength: 1, maximumLength: 65536) { data, _, _, _ in
                let path = String(decoding: data ?? Data(), as: UTF8.self).split(separator: " ").dropFirst().first.map(String.init) ?? ""
                let items = URLComponents(string: path)?.queryItems ?? []
                let asked = Int(items.first { $0.name == "songCount" }?.value ?? "0") ?? 0
                var body = #"{"subsonic-response":{"status":"ok","version":"1.16.1""#
                if path.contains("search3") {
                    let rows = (0..<min(asked, songs)).map { #"{"id":"s\#($0)","title":"Song \#($0)","artist":"A","album":"B","albumId":"al1","duration":100}"# }
                    body += #","searchResult3":{"song":["# + rows.joined(separator: ",") + "]}"
                }
                body += "}}"
                let head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: \(body.utf8.count)\r\nConnection: close\r\n\r\n"
                c.send(content: Data((head + body).utf8), completion: .contentProcessed { _ in c.cancel() })
            }
        }
        listener.start(queue: queue)
        guard ready.wait(timeout: .now() + 5) == .success else { throw URLError(.cannotConnectToHost) }
    }

    func stop() { listener.cancel() }
}
