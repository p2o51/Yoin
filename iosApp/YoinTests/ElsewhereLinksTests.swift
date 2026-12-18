import XCTest
@testable import Yoin

/// The "What others say" page's Split Button links (Android `ElsewhereLinksTest`): the searches they start
/// as, MusicBrainz's and Wikidata's answers as the resolver reads them (payloads shaped like musicbrainz.org's
/// and wikidata.org's, checked 2026-12-16), and the resolver over a URLProtocol stub (no network).
final class ElsewhereLinksTests: XCTestCase {

    private static let okComputer = "b1392450-e666-3926-a536-22c65f834433"
    private static let enArticle = "https://en.wikipedia.org/wiki/OK_Computer"
    private static let zhArticle = "https://zh.wikipedia.org/wiki/OK%E7%94%B5%E8%84%91"

    private static let search = """
        {"created":"2026-12-15T15:10:00.209Z","count":2,"offset":0,"release-groups":[
          {"id":"\(okComputer)","score":100,"title":"OK Computer","primary-type":"Album",
           "artist-credit":[{"name":"Radiohead","artist":{"id":"a74b1b7f","name":"Radiohead",
             "aliases":[{"name":"电台司令","locale":"zh","type":"Artist name"},
                        {"name":"レディオヘッド","locale":"ja","type":"Artist name"}]}}]},
          {"id":"other","score":61,"title":"OK Computer","primary-type":"Album",
           "artist-credit":[{"name":"Easy Star All-Stars","artist":{"id":"e","name":"Easy Star All-Stars"}}]}
        ]}
        """

    private static let releaseGroup = """
        {"id":"\(okComputer)","title":"OK Computer","primary-type":"Album","relations":[
          {"type":"allmusic","target-type":"url","ended":false,
           "url":{"resource":"https://www.allmusic.com/album/mw0000024289","id":"1"}},
          {"type":"discography entry","target-type":"url","ended":false,
           "url":{"resource":"https://www.last.fm/music/Radiohead/OK+Computer","id":"2"}},
          {"type":"discogs","target-type":"url","ended":false,
           "url":{"resource":"https://www.discogs.com/master/21491","id":"3"}},
          {"type":"wikipedia","target-type":"url","ended":false,
           "url":{"resource":"http://de.wikipedia.org/wiki/OK_Computer","id":"4"}},
          {"type":"wikipedia","target-type":"url","ended":true,
           "url":{"resource":"https://fr.wikipedia.org/wiki/OK_Computer","id":"5"}},
          {"type":"wikidata","target-type":"url","ended":false,
           "url":{"resource":"https://www.wikidata.org/wiki/Q202996","id":"6"}},
          {"type":"other databases","target-type":"url","ended":false,
           "url":{"resource":"http://rateyourmusic.com/release/album/radiohead/ok-computer/","id":"7"}},
          {"type":"other databases","target-type":"url","ended":false,
           "url":{"resource":"https://www.albumoftheyear.org/album/1460-radiohead-ok-computer.php","id":"8"}},
          {"type":"other databases","target-type":"url","ended":true,
           "url":{"resource":"https://rateyourmusic.com/release/album/radiohead/old/","id":"9"}}
        ]}
        """

    private static let sitelinks = """
        {"entities":{"Q202996":{"type":"item","id":"Q202996","sitelinks":{
          "enwiki":{"site":"enwiki","title":"OK Computer","badges":["Q17437796"],
                    "url":"https://en.wikipedia.org/wiki/OK_Computer"},
          "zhwiki":{"site":"zhwiki","title":"OK电脑","badges":[],
                    "url":"https://zh.wikipedia.org/wiki/OK%E7%94%B5%E8%84%91"}}}},"success":1}
        """

    private func data(_ s: String) -> Data { Data(s.utf8) }

    // MARK: Links

    func test_should_searchEachPlace_when_noPageIsKnown() {
        let t = ElsewhereLinksParsing.targets(.none, neoDBDiscogs: nil, albumName: "OK Computer (Remastered)",
                                              artist: "Radiohead", wikiLanguage: "en")
        XCTAssertEqual(t.discogs, "https://www.discogs.com/search/?q=OK+Computer+Radiohead&type=master")
        XCTAssertEqual(t.allMusic, "https://www.allmusic.com/search/albums/OK%20Computer%20Radiohead")
        XCTAssertEqual(t.wikipedia, "https://en.wikipedia.org/w/index.php?search=OK+Computer+Radiohead")
    }

    func test_should_searchRymAndAoty_when_noPageIsKnown() {
        let t = ElsewhereLinksParsing.targets(.none, neoDBDiscogs: nil, albumName: "OK Computer",
                                              artist: "Radiohead", wikiLanguage: "en")
        XCTAssertEqual(t.rym, "https://rateyourmusic.com/search?searchtype=l&searchterm=OK+Computer+Radiohead")
        XCTAssertEqual(t.aoty, "https://www.albumoftheyear.org/search/albums/?q=OK+Computer+Radiohead")
        XCTAssertEqual(t.url(.rym), t.rym)
        XCTAssertEqual(t.url(.aoty), t.aoty)
        XCTAssertEqual(t.url(.discogs), t.discogs)
        XCTAssertEqual(t.url(.allmusic), t.allMusic)
        XCTAssertEqual(t.url(.wikipedia), t.wikipedia)
    }

    func test_should_openRymAndAotysPages_when_theyAreKnown() {
        let links = ElsewhereLinks(rym: "https://rateyourmusic.com/release/album/radiohead/ok-computer/",
                                   aoty: "https://www.albumoftheyear.org/album/1460-radiohead-ok-computer.php")
        let t = ElsewhereLinksParsing.targets(links, neoDBDiscogs: nil, albumName: "OK Computer", artist: "Radiohead",
                                              wikiLanguage: "en")
        XCTAssertEqual(t.url(.rym), links.rym)
        XCTAssertEqual(t.url(.aoty), links.aoty)
    }

    // MARK: Sites

    func test_should_listTheSitesInTheMenusOrder() {
        XCTAssertEqual(ElsewhereSite.allCases, [.rym, .aoty, .discogs, .allmusic, .wikipedia])
        XCTAssertEqual(ElsewhereSite.allCases.map(\.rawValue), ["rym", "aoty", "discogs", "allmusic", "wikipedia"])
        XCTAssertEqual(ElsewhereSite.allCases.map(\.name), ["RYM", "AOTY", "Discogs", "AllMusic", "Wikipedia"])
    }

    func test_should_leadWithRym_when_nothingOrSomethingUnknownIsKept() {
        XCTAssertEqual(ElsewhereSite.from(nil), .rym)
        XCTAssertEqual(ElsewhereSite.from("douban"), .rym)
        XCTAssertEqual(ElsewhereSite.from(""), .rym)
        XCTAssertEqual(ElsewhereSite.from("wikipedia"), .wikipedia)
        XCTAssertEqual(ElsewhereSite.from("allmusic"), .allmusic)
    }

    func test_should_searchChineseWikipedia_when_theUiIsChinese() {
        XCTAssertEqual(ElsewhereLinksParsing.wikiLanguage("zh-Hans"), "zh")
        XCTAssertEqual(ElsewhereLinksParsing.wikiLanguage("en"), "en")
        XCTAssertEqual(ElsewhereLinksParsing.wikiLanguage(nil), "en")
        let t = ElsewhereLinksParsing.targets(.none, neoDBDiscogs: nil, albumName: "范特西", artist: "周杰伦",
                                              wikiLanguage: "zh")
        XCTAssertEqual(t.wikipedia,
                       "https://zh.wikipedia.org/w/index.php?search=%E8%8C%83%E7%89%B9%E8%A5%BF+%E5%91%A8%E6%9D%B0%E4%BC%A6")
    }

    func test_should_openThePages_when_theyAreKnown() {
        let links = ElsewhereLinks(discogs: "https://www.discogs.com/master/21491",
                                   allMusic: "https://www.allmusic.com/album/mw0000024289",
                                   wikipedia: ["en": Self.enArticle, "zh": Self.zhArticle])
        let zh = ElsewhereLinksParsing.targets(links, neoDBDiscogs: nil, albumName: "OK Computer", artist: "Radiohead",
                                               wikiLanguage: "zh")
        XCTAssertEqual(zh.discogs, "https://www.discogs.com/master/21491")
        XCTAssertEqual(zh.allMusic, "https://www.allmusic.com/album/mw0000024289")
        XCTAssertEqual(zh.wikipedia, Self.zhArticle)
        // Only an English article: a Chinese reader gets it rather than a search.
        let enOnly = ElsewhereLinks(wikipedia: ["en": Self.enArticle])
        XCTAssertEqual(ElsewhereLinksParsing.targets(enOnly, neoDBDiscogs: nil, albumName: "OK Computer",
                                                     artist: "Radiohead", wikiLanguage: "zh").wikipedia, Self.enArticle)
    }

    func test_should_takeNeoDbsDiscogsPage_when_musicBrainzHasNone() {
        let neoDB = "https://www.discogs.com/release/123-Radiohead-OK-Computer"
        XCTAssertEqual(ElsewhereLinksParsing.targets(.none, neoDBDiscogs: neoDB, albumName: "OK Computer",
                                                     artist: "Radiohead", wikiLanguage: "en").discogs, neoDB)
        XCTAssertTrue(ElsewhereLinksParsing.targets(.none, neoDBDiscogs: "https://example.com/x", albumName: "OK Computer",
                                                    artist: "Radiohead", wikiLanguage: "en")
            .discogs.hasPrefix("https://www.discogs.com/search/"))
    }

    // MARK: MusicBrainz and Wikidata

    func test_should_askForTheTitleAndFirstArtist_when_searchingMusicBrainz() {
        XCTAssertEqual(ElsewhereLinksParsing.musicBrainzQuery(albumName: "OK Computer [2011 Remaster]", artist: "Radiohead"),
                       #"releasegroup:"OK Computer" AND artist:"Radiohead""#)
        XCTAssertEqual(ElsewhereLinksParsing.musicBrainzQuery(albumName: #"Say "Hi""#, artist: "A, B & C"),
                       #"releasegroup:"Say \"Hi\"" AND artist:"A""#)
        XCTAssertNil(ElsewhereLinksParsing.musicBrainzQuery(albumName: "Museum", artist: nil))
    }

    func test_should_pickTheReleaseGroup_when_titleAndArtistAgree() {
        XCTAssertEqual(ElsewhereLinksParsing.pickReleaseGroup(data(Self.search), albumName: "OK Computer", artist: "Radiohead"),
                       Self.okComputer)
        XCTAssertEqual(ElsewhereLinksParsing.pickReleaseGroup(data(Self.search), albumName: "OK Computer", artist: "电台司令"),
                       Self.okComputer)
    }

    func test_should_pickNothing_when_onlyAnotherArtistsAlbumSharesTheTitle() {
        XCTAssertNil(ElsewhereLinksParsing.pickReleaseGroup(data(Self.search), albumName: "OK Computer", artist: "OWIS"))
        XCTAssertNil(ElsewhereLinksParsing.pickReleaseGroup(data(Self.search), albumName: "Kid A", artist: "Radiohead"))
        XCTAssertNil(ElsewhereLinksParsing.pickReleaseGroup(data(#"{"error":"busy"}"#), albumName: "OK Computer", artist: "Radiohead"))
        XCTAssertNil(ElsewhereLinksParsing.pickReleaseGroup(data("not json"), albumName: "OK Computer", artist: "Radiohead"))
    }

    func test_should_readDiscogsAllMusicAndWikidata_when_theReleaseGroupLinksThem() throws {
        let r = try XCTUnwrap(ElsewhereLinksParsing.releaseGroupRelations(data(Self.releaseGroup)))
        XCTAssertEqual(r.discogs, "https://www.discogs.com/master/21491")
        XCTAssertEqual(r.allMusic, "https://www.allmusic.com/album/mw0000024289")
        XCTAssertEqual(r.wikidataId, "Q202996")
        XCTAssertEqual(r.wikipedia, ["de": "https://de.wikipedia.org/wiki/OK_Computer"])
        // RYM over https; the ended one left out.
        XCTAssertEqual(r.rym, "https://rateyourmusic.com/release/album/radiohead/ok-computer/")
        XCTAssertEqual(r.aoty, "https://www.albumoftheyear.org/album/1460-radiohead-ok-computer.php")
    }

    func test_should_readNoRymOrAoty_when_theReleaseGroupDoesntLinkThem() throws {
        let body = """
            {"relations":[
              {"type":"other databases","ended":false,"url":{"resource":"https://rateyourmusic.com/artist/radiohead"}},
              {"type":"other databases","ended":false,"url":{"resource":"https://www.albumoftheyear.org/artist/radiohead/"}}
            ]}
            """
        let r = try XCTUnwrap(ElsewhereLinksParsing.releaseGroupRelations(data(body)))
        XCTAssertNil(r.rym)
        XCTAssertNil(r.aoty)
    }

    func test_should_readTheArticlesByLanguage_when_wikidataHasThem() {
        XCTAssertEqual(ElsewhereLinksParsing.wikipediaSitelinks(data(Self.sitelinks), wikidataId: "Q202996"),
                       ["zh": Self.zhArticle, "en": Self.enArticle])
        XCTAssertEqual(ElsewhereLinksParsing.wikipediaSitelinks(data(Self.sitelinks), wikidataId: "Q1"), [:])
    }

    // MARK: The resolver

    private func resolver() -> ElsewhereLinksResolver {
        ElsewhereLinksResolver(session: ElsewhereStub.session, pace: MusicBrainzPace(minGapSeconds: 0),
                               musicBrainzBase: URL(string: "https://musicbrainz.test")!,
                               wikidataBase: URL(string: "https://wikidata.test")!)
    }

    private static func answer(_ sent: ElsewhereStub.Sent) -> (Int, String) {
        switch sent.path {
        case "/ws/2/release-group": (200, search)
        case "/ws/2/release-group/\(okComputer)": (200, releaseGroup)
        case "/w/api.php": (200, sitelinks)
        default: (503, "{}")
        }
    }

    func test_should_findEveryPage_when_musicBrainzAndWikidataKnowTheAlbum() async {
        ElsewhereStub.reset(Self.answer)
        let links = await resolver().resolve(albumName: "OK Computer", artist: "Radiohead")
        XCTAssertEqual(links, ElsewhereLinks(rym: "https://rateyourmusic.com/release/album/radiohead/ok-computer/",
                                             aoty: "https://www.albumoftheyear.org/album/1460-radiohead-ok-computer.php",
                                             discogs: "https://www.discogs.com/master/21491",
                                             allMusic: "https://www.allmusic.com/album/mw0000024289",
                                             wikipedia: ["zh": Self.zhArticle, "en": Self.enArticle,
                                                         "de": "https://de.wikipedia.org/wiki/OK_Computer"]))
        let sent = ElsewhereStub.requests
        XCTAssertEqual(sent.map(\.path), ["/ws/2/release-group", "/ws/2/release-group/\(Self.okComputer)", "/w/api.php"])
        XCTAssertEqual(sent[0].items["query"], #"releasegroup:"OK Computer" AND artist:"Radiohead""#)
        XCTAssertEqual(sent[2].items["sitefilter"], "zhwiki|enwiki")
        XCTAssertTrue(sent.allSatisfy { $0.userAgent == NeoDBVoicesService.userAgent })
    }

    func test_should_askOnce_when_theAlbumWasFoundBefore() async {
        ElsewhereStub.reset(Self.answer)
        let r = resolver()
        let first = await r.resolve(albumName: "OK Computer", artist: "Radiohead")
        ElsewhereStub.reset(Self.answer)
        let again = await r.resolve(albumName: "OK Computer", artist: "Radiohead")
        XCTAssertEqual(again, first)
        XCTAssertTrue(ElsewhereStub.requests.isEmpty)
    }

    func test_should_keepTheSearches_when_musicBrainzIsBusy() async {
        ElsewhereStub.reset { _ in (503, "{}") }
        let r = resolver()
        let links = await r.resolve(albumName: "OK Computer", artist: "Radiohead")
        XCTAssertEqual(links, .none)
        let kept = await r.cached(albumName: "OK Computer", artist: "Radiohead")
        XCTAssertNil(kept)
    }

    func test_should_keepMusicBrainzsPages_when_wikidataFails() async {
        ElsewhereStub.reset { $0.path == "/w/api.php" ? (503, "{}") : Self.answer($0) }
        let r = resolver()
        let links = await r.resolve(albumName: "OK Computer", artist: "Radiohead")
        XCTAssertEqual(links.discogs, "https://www.discogs.com/master/21491")
        XCTAssertEqual(links.wikipedia, ["de": "https://de.wikipedia.org/wiki/OK_Computer"])
        let kept = await r.cached(albumName: "OK Computer", artist: "Radiohead")
        XCTAssertNil(kept)
    }

    func test_should_askNothing_when_theArtistIsUnknown() async {
        ElsewhereStub.reset(Self.answer)
        let links = await resolver().resolve(albumName: "Museum", artist: nil)
        XCTAssertEqual(links, .none)
        XCTAssertTrue(ElsewhereStub.requests.isEmpty)
    }

    // MARK: The page

    private struct NoNeoDB: NeoDBVoicesReading {
        func findAlbum(albumName: String, artist: String?) async throws -> NeoDBAlbumVoices? { nil }
        func voices(itemUuid: String, page: Int) async throws -> NeoDBVoicePage {
            NeoDBVoicePage(voices: [], page: 1, pages: 1, count: 0)
        }
        func searchUrl(albumName: String, artist: String?) async -> String { "https://neodb.social/search" }
        func referenceScores(_ album: NeoDBAlbumVoices) async -> [NeoDBReferenceScore] { [] }
    }

    private struct Found: ElsewhereLinksResolving {
        func resolve(albumName: String, artist: String?) async -> ElsewhereLinks {
            ElsewhereLinks(discogs: "https://www.discogs.com/master/21491")
        }
    }

    @MainActor
    func test_should_findThePagesElsewhere_when_neoDbHasNothing() async {
        let model = NeoDBVoicesModel(albumName: "OK Computer", artistName: "Radiohead", service: NoNeoDB(),
                                     elsewhere: Found())
        XCTAssertEqual(model.elsewhere, .none)
        model.load()
        model.lookElsewhere()
        await model.settle()
        XCTAssertEqual(model.state, .notFound(searchUrl: "https://neodb.social/search"))
        XCTAssertEqual(model.elsewhere.discogs, "https://www.discogs.com/master/21491")
    }

    @MainActor
    func test_should_rememberTheSite_when_oneIsPickedFromTheMenu() throws {
        let suite = "ElsewhereLinksTests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let first = NeoDBVoicesModel(albumName: "OK Computer", artistName: "Radiohead", service: NoNeoDB(),
                                     defaults: defaults)
        XCTAssertEqual(first.lead, .rym)
        first.choose(.discogs)
        XCTAssertEqual(first.lead, .discogs)
        XCTAssertEqual(defaults.string(forKey: NeoDBVoicesModel.leadKey), "discogs")
        // Another album, later: the same lead.
        let next = NeoDBVoicesModel(albumName: "Kid A", artistName: "Radiohead", service: NoNeoDB(), defaults: defaults)
        XCTAssertEqual(next.lead, .discogs)
        defaults.set("myspace", forKey: NeoDBVoicesModel.leadKey)
        XCTAssertEqual(NeoDBVoicesModel(albumName: "Kid A", artistName: nil, service: NoNeoDB(), defaults: defaults).lead,
                       .rym)
    }

    @MainActor
    func test_should_retryLookElsewhere_when_firstAttemptCameBackEmpty() async {
        actor SequenceResolver: ElsewhereLinksResolving {
            var answers: [ElsewhereLinks]
            var calls = 0
            init(_ answers: [ElsewhereLinks]) { self.answers = answers }
            func resolve(albumName: String, artist: String?) async -> ElsewhereLinks {
                calls += 1
                return answers.isEmpty ? .none : answers.removeFirst()
            }
            func callCount() -> Int { calls }
        }
        let found = ElsewhereLinks(rym: "https://rateyourmusic.com/release/album/radiohead/ok-computer/",
                                   aoty: nil, discogs: nil, allMusic: nil, wikipedia: [:])
        let resolver = SequenceResolver([.none, found])
        let model = NeoDBVoicesModel(albumName: "OK Computer", artistName: "Radiohead", service: NoNeoDB(),
                                     elsewhere: resolver)
        model.lookElsewhere()
        await model.settle()
        XCTAssertEqual(model.elsewhere, .none)
        // Reconnected and retried: lookElsewhere() runs again and picks up the album's links.
        model.lookElsewhere()
        await model.settle()
        XCTAssertEqual(model.elsewhere, found)
        let count = await resolver.callCount()
        XCTAssertEqual(count, 2)
    }
}

/// Answers every request of a URLSession built with it; records what was sent.
private final class ElsewhereStub: URLProtocol {
    struct Sent {
        var host: String
        var path: String
        var items: [String: String]
        var userAgent: String?
    }

    nonisolated(unsafe) private static var handler: ((Sent) -> (Int, String))?
    nonisolated(unsafe) private static var sent: [Sent] = []
    private static let lock = NSLock()

    static var requests: [Sent] { lock.withLock { sent } }

    static func reset(_ answer: @escaping (Sent) -> (Int, String)) {
        lock.withLock {
            sent = []
            handler = answer
        }
    }

    static var session: URLSession {
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [ElsewhereStub.self]
        return URLSession(configuration: config)
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let url = request.url!
        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        let entry = Sent(host: url.host ?? "", path: url.path,
                         items: Dictionary(items.map { ($0.name, $0.value ?? "") }, uniquingKeysWith: { a, _ in a }),
                         userAgent: request.value(forHTTPHeaderField: "User-Agent"))
        Self.lock.withLock { Self.sent.append(entry) }
        let answer = Self.lock.withLock { Self.handler?(entry) } ?? (599, "no route")
        let response = HTTPURLResponse(url: url, statusCode: answer.0, httpVersion: "HTTP/1.1", headerFields: nil)!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(answer.1.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
