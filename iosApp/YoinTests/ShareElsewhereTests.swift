import XCTest
@testable import Yoin

/// Share elsewhere (docs/share-elsewhere.md): the matcher, the version words, the search words, the tiles' order and
/// song.link's offline page replay Android's golden vectors (shared/src/commonTest/resources/golden/share-elsewhere.json,
/// written by the app's ShareElsewhereGoldenTest); the readers parse the services' recorded answers (Android
/// ShareElsewhereParsingTest / DeezerTest); the session runs on a fake searcher (Android ShareElsewhereSessionTest).
@MainActor
final class ShareElsewhereTests: XCTestCase {

    // MARK: Golden

    private static let golden: [String: Any] = {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("shared/src/commonTest/resources/golden/share-elsewhere.json")
        let data = try! Data(contentsOf: url)
        return try! JSONSerialization.jsonObject(with: data) as! [String: Any]
    }()

    private func vectors(_ section: String) -> [[String: Any]] {
        let v = Self.golden[section] as! [[String: Any]]
        XCTAssertFalse(v.isEmpty, section)
        return v
    }

    private func service(_ name: String) -> OpenInLink.Service { OpenInLink.Service(storageName: name)! }

    private func subject(_ o: [String: Any]) -> ShareSubject {
        ShareSubject(kind: ShareKind(rawValue: o["kind"] as! String)!, title: o["title"] as! String,
                     artist: o["artist"] as? String, album: o["album"] as? String,
                     durationSec: (o["durationSec"] as? NSNumber)?.intValue, year: (o["year"] as? NSNumber)?.intValue,
                     isrc: o["isrc"] as? String)
    }

    private func candidate(_ o: [String: Any]) -> ShareCandidate {
        ShareCandidate(service: service(o["service"] as! String), kind: ShareKind(rawValue: o["kind"] as! String)!,
                       title: o["title"] as! String, artist: o["artist"] as? String, url: o["url"] as! String,
                       album: o["album"] as? String, durationSec: (o["durationSec"] as? NSNumber)?.intValue,
                       isrc: o["isrc"] as? String, viaAggregate: (o["viaAggregate"] as? Bool) ?? false)
    }

    func test_should_readVersionWordsAndCoreTitles_asTheGoldenSays() {
        for v in vectors("versionTags") {
            XCTAssertEqual(ShareElsewhereMatcher.versionTags(v["title"] as? String), Set(v["tags"] as! [String]), "\(v)")
        }
        for v in vectors("coreTitle") {
            XCTAssertEqual(ShareElsewhereMatcher.coreTitle(v["title"] as! String), v["core"] as? String, "\(v)")
        }
    }

    func test_should_rateEveryCandidate_asTheGoldenSays() {
        for v in vectors("rate") {
            let s = subject(v["subject"] as! [String: Any])
            let rated = ShareElsewhereMatcher.rate(s, candidate(v["candidate"] as! [String: Any]))
            XCTAssertEqual(rated.match.name, v["match"] as? String, "\(v)")
            XCTAssertEqual(rated.score, (v["score"] as! NSNumber).doubleValue, accuracy: 1e-9, "\(v)")
            XCTAssertEqual(rated.otherVersion, v["otherVersion"] as? Bool, "\(v)")
            XCTAssertEqual(ShareElsewhereMatcher.durationOff(s, rated), v["durationOff"] as? Bool, "\(v)")
        }
    }

    func test_should_rankEachServicesCandidates_asTheGoldenSays() {
        for v in vectors("rank") {
            let s = subject(v["subject"] as! [String: Any])
            let list = (v["candidates"] as! [[String: Any]]).map(candidate)
            XCTAssertEqual(ShareElsewhereMatcher.rank(s, list).map(\.url), v["order"] as! [String], "\(v["subject"]!)")
        }
    }

    func test_should_startWithTheGoldensSearchWords() {
        for v in vectors("defaultQuery") {
            XCTAssertEqual(subject(v["subject"] as! [String: Any]).defaultQuery, v["query"] as? String, "\(v)")
        }
        for v in vectors("deezerFieldQuery") {
            XCTAssertEqual(NetworkShareElsewhereSearcher.deezerFieldQuery(subject(v["subject"] as! [String: Any])),
                           v["query"] as? String, "\(v)")
        }
    }

    func test_should_orderServicesAndTiles_asTheGoldenSays() {
        for v in vectors("forSubject") {
            var s = ShareSubject(kind: .track, title: "x")
            s.sourceService = (v["subjectService"] as? String).map(service)
            let order = ShareElsewhereServices.forSubject(s, enabled: Set((v["enabled"] as! [String]).map(service)),
                                                          friends: (v["friends"] as! [String]).map(service))
            XCTAssertEqual(order.map(\.storageName), v["order"] as! [String], "\(v)")
        }
        let found = ServiceResult.found([ShareCandidate(service: .qqMusic, kind: .track, title: "t", artist: nil, url: "u")])
        for v in vectors("cards") {
            let slots = (v["slots"] as! [[String: Any]]).map { o -> ServiceSlot in
                let result: ServiceResult = switch o["state"] as! String {
                case "Found": found
                case "Empty": .empty
                case "Failed": .failed(.network)
                case "SearchOnWeb": .searchOnWeb("https://example/search")
                default: .loading
                }
                return ServiceSlot(service: service(o["service"] as! String), result: result)
            }
            let state = ShareElsewhereState(subject: ShareSubject(kind: .track, title: "x"), query: "x", slots: slots,
                                            aggregate: .unavailable,
                                            friends: Set((v["friends"] as! [String]).map(service)),
                                            unsearchable: Set(((v["unsearchable"] as? [String]) ?? []).map(service)))
            XCTAssertEqual(state.cards.map(\.service.storageName), v["cards"] as! [String], "\(v)")
            XCTAssertEqual(state.rows.map(\.service.storageName), (v["rows"] as? [String]) ?? [], "\(v)")
            XCTAssertEqual(state.webOnly.map(\.service.storageName), v["webOnly"] as! [String], "\(v)")
            XCTAssertEqual(state.empty.map(\.storageName), v["empty"] as! [String], "\(v)")
            XCTAssertEqual(state.phase.rawValue, v["phase"] as? String, "\(v)")
            XCTAssertEqual(state.nothingFound, v["nothingFound"] as? Bool, "\(v)")
        }
    }

    func test_should_buildSearchPagesShareTextAndSongLinkPages_asTheGoldenSays() {
        for v in vectors("webSearchUrl") {
            XCTAssertEqual(ShareElsewhereServices.webSearchUrl(service(v["service"] as! String), query: v["query"] as! String,
                                                               storefront: v["storefront"] as! String), v["url"] as? String, "\(v)")
        }
        for v in vectors("shareText") {
            XCTAssertEqual(ShareElsewhereServices.shareText(title: v["title"] as! String, artist: v["artist"] as? String,
                                                            url: v["url"] as? String), v["text"] as? String, "\(v)")
        }
        for v in vectors("pageUrlFor") {
            XCTAssertEqual(AggregateLinks.pageUrlFor(v["url"] as! String, kind: ShareKind(rawValue: v["kind"] as! String)!),
                           v["page"] as? String, "\(v)")
        }
    }

    // MARK: Readers (recorded answers)

    private func json(_ text: String) -> [String: Any] { ShareJSON.object(text)! }

    func test_should_readQqSongsAlbumsAndSingers() {
        let song = NetworkShareElsewhereSearcher.parseQq(json("""
            {"code":0,"data":{"song":{"list":[{"mid":"003WFMXk4O5ywc","title":"夜に駆ける (向夜晚奔去)","name":"夜に駆ける",
            "interval":261,"singer":[{"name":"YOASOBI"}],"album":{"mid":"002k2G8Z0j3wcO","title":"夜に駆ける"}}]}}}
            """), kind: .track)
        XCTAssertEqual(song.count, 1)
        XCTAssertEqual(song[0].title, "夜に駆ける (向夜晚奔去)")
        XCTAssertEqual(song[0].artist, "YOASOBI")
        XCTAssertEqual(song[0].durationSec, 261)
        XCTAssertEqual(song[0].url, "https://y.qq.com/n/ryqq/songDetail/003WFMXk4O5ywc")
        XCTAssertEqual(song[0].artworkUrl, "https://y.gtimg.cn/music/photo_new/T002R300x300M000002k2G8Z0j3wcO.jpg")

        let album = NetworkShareElsewhereSearcher.parseQq(json("""
            {"data":{"album":{"list":[{"albumMID":"000ogWqe3MoI5y","albumName":"THE BOOK","singerName":"YOASOBI",
            "publicTime":"2021-01-06","song_count":9}]}}}
            """), kind: .album)
        XCTAssertEqual(album.first?.year, 2021)
        XCTAssertEqual(album.first?.trackCount, 9)
        XCTAssertEqual(album.first?.url, "https://y.qq.com/n/ryqq/albumDetail/000ogWqe3MoI5y")
        let singer = NetworkShareElsewhereSearcher.parseQq(
            json(#"{"data":{"singer":{"list":[{"singerMID":"001Erp1x1jDOoQ","singerName":"YOASOBI"}]}}}"#), kind: .artist)
        XCTAssertEqual(singer.first?.url, "https://y.qq.com/n/ryqq/singer/001Erp1x1jDOoQ")
    }

    /// shc.y.qq.com keeps the old album keys even with new_json=1; old-format songs; the gateway's lists and its 2001.
    func test_should_readQqOldFormatsAndGatewayAnswers() {
        let album = NetworkShareElsewhereSearcher.parseQq(json("""
            {"code":0,"data":{"album":{"curnum":1,"list":[{"albumID":8220,"albumMID":"000MkMni19ClKG","albumName":"叶惠美",
            "publicTime":"2003-07-31","singerMID":"0025NhlN2yWrP4","singerName":"周杰伦","song_count":11}]},"tab":8}}
            """), kind: .album).first
        XCTAssertEqual(album?.title, "叶惠美")
        XCTAssertEqual(album?.artist, "周杰伦")
        XCTAssertEqual(album?.year, 2003)
        XCTAssertEqual(album?.url, "https://y.qq.com/n/ryqq/albumDetail/000MkMni19ClKG")
        let song = NetworkShareElsewhereSearcher.parseQq(json("""
            {"data":{"song":{"list":[{"songmid":"0039MnYb0qxYhV","songname":"晴天","albummid":"000MkMni19ClKG",
            "albumname":"叶惠美","interval":269,"singer":[{"name":"周杰伦"}]}]}}}
            """), kind: .track).first
        XCTAssertEqual(song?.title, "晴天")
        XCTAssertEqual(song?.album, "叶惠美")
        XCTAssertEqual(song?.url, "https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV")
        let singers = json("""
            {"code":0,"req_1":{"code":0,"data":{"body":{"singer":{"list":[{"singerMID":"0025NhlN2yWrP4","singerName":"周杰伦"}]},
            "song":{"list":[]}}}}}
            """)
        XCTAssertEqual(NetworkShareElsewhereSearcher.parseQqGateway(singers, kind: .artist)?.first?.url,
                       "https://y.qq.com/n/ryqq/singer/0025NhlN2yWrP4")
        XCTAssertEqual(NetworkShareElsewhereSearcher.parseQqGateway(singers, kind: .track)?.count, 0)
        XCTAssertNil(NetworkShareElsewhereSearcher.parseQqGateway(
            json(#"{"code":0,"req_1":{"code":2001,"data":{"body":{"singer":{"list":[]}}}}}"#), kind: .artist))
    }

    /// YOI-64: c.y.qq.com answers 500, so the search moves on to shc.y.qq.com and asks it first next time; with both web
    /// hosts down, singers come from the gateway.
    func test_should_walkQqHosts_andRememberTheOneThatAnswered() async throws {
        let sunny = ShareSubject(kind: .track, title: "晴天", artist: "周杰伦", durationSec: 269)
        let songs = """
            {"code":0,"data":{"song":{"list":[{"mid":"0039MnYb0qxYhV","title":"晴天","interval":269,
            "singer":[{"name":"周杰伦"}],"album":{"mid":"000MkMni19ClKG","title":"叶惠美"}}]}}}
            """
        let singers = #"{"code":0,"req_1":{"code":0,"data":{"body":{"singer":{"list":[{"singerMID":"0025NhlN2yWrP4","singerName":"周杰伦"}]}}}}}"#
        let log = RequestLog()
        let searcher = NetworkShareElsewhereSearcher(fetch: { request in
            _ = log.add(request)
            switch request.url!.host! {
            case "shc.test" where request.url!.query!.contains("t=0"): return (200, Data(songs.utf8))
            case "u.test": return (200, Data(singers.utf8))
            default: return (500, Data())
            }
        }, apple: { _, _ in [:] }, lookup: nil, activeSpotify: { nil }, storefront: { "jp" },
           qqWebBases: ["https://cy.test", "https://shc.test/"], qqGatewayBases: ["https://u.test"])

        let found = try await searcher.search(.qqMusic, subject: sunny, query: sunny.defaultQuery)
        XCTAssertEqual(found.first?.url, "https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV")
        _ = try await searcher.search(.qqMusic, subject: sunny, query: sunny.defaultQuery)
        XCTAssertEqual(log.requests.map { $0.url!.host! }, ["cy.test", "shc.test", "shc.test"])
        XCTAssertEqual(log.requests.first?.url?.path, "/soso/fcgi-bin/client_search_cp")

        let artist = ShareSubject(kind: .artist, title: "周杰伦")
        let singer = try await searcher.search(.qqMusic, subject: artist, query: artist.defaultQuery)
        XCTAssertEqual(singer.first?.url, "https://y.qq.com/n/ryqq/singer/0025NhlN2yWrP4")
        let gateway = log.requests.last!
        XCTAssertEqual(gateway.httpMethod, "POST")
        XCTAssertEqual(gateway.url?.path, "/cgi-bin/musicu.fcg")
        let param = ((ShareJSON.object(gateway.httpBody!)?["req_1"] as? [String: Any])?["param"] as? [String: Any])
        XCTAssertEqual(param?["search_type"] as? Int, 1)
    }

    func test_should_failQqSearch_whenEveryHostFails_asRateLimitedIfOneAskedToWait() async {
        let searcher = NetworkShareElsewhereSearcher(fetch: { request in
            (request.url!.host! == "shc.test" ? 429 : 500, Data())
        }, apple: { _, _ in [:] }, lookup: nil, activeSpotify: { nil }, storefront: { "jp" },
           qqWebBases: ["https://cy.test", "https://shc.test"], qqGatewayBases: ["https://u.test"])
        let sunny = ShareSubject(kind: .track, title: "晴天", artist: "周杰伦")
        do {
            _ = try await searcher.search(.qqMusic, subject: sunny, query: sunny.defaultQuery)
            XCTFail("expected a failure")
        } catch {
            XCTAssertTrue(error is ShareRateLimited)
        }
    }

    func test_should_readNetEaseSongs_andNothingWithoutAResult() {
        let song = NetworkShareElsewhereSearcher.parseNetEase(json("""
            {"result":{"songs":[{"id":1409311773,"name":"夜に駆ける","ar":[{"name":"YOASOBI"}],
            "al":{"name":"夜に駆ける","picUrl":"http://p1.music.126.net/x.jpg"},"dt":261013}]},"code":200}
            """), kind: .track)
        XCTAssertEqual(song.first?.url, "https://music.163.com/song?id=1409311773")
        XCTAssertEqual(song.first?.durationSec, 261)
        XCTAssertEqual(song.first?.artworkUrl, "https://p1.music.126.net/x.jpg?param=300y300")
        XCTAssertTrue(NetworkShareElsewhereSearcher.parseNetEase(json(#"{"code":-462}"#), kind: .track).isEmpty)
    }

    func test_should_readAppleCatalogAlbumsAndSongs() {
        let album = NetworkShareElsewhereSearcher.parseAppleCatalog(json("""
            {"results":{"albums":{"data":[{"id":"1","attributes":{"name":"THE BOOK","artistName":"YOASOBI",
            "url":"https://music.apple.com/jp/album/the-book/1","releaseDate":"2021-01-06","trackCount":9,
            "artwork":{"url":"https://is1/{w}x{h}bb.{f}"}}}]}}}
            """), type: "albums", kind: .album)
        XCTAssertEqual(album.first?.url, "https://music.apple.com/jp/album/the-book/1")
        XCTAssertEqual(album.first?.artworkUrl, "https://is1/300x300bb.jpg")
        XCTAssertEqual(album.first?.year, 2021)
        XCTAssertEqual(album.first?.trackCount, 9)

        let songs = NetworkShareElsewhereSearcher.parseAppleSongs(json("""
            {"results":{"songs":{"data":[{"id":"1508562516","type":"songs","attributes":{"name":"夜に駆ける",
            "artistName":"YOASOBI","albumName":"THE BOOK","durationInMillis":261000,"isrc":"JPP301900716",
            "contentRating":"explicit","playParams":{"id":"1508562516"},"artwork":{"url":"https://is1/{w}x{h}bb.jpg"}}}]}}}
            """), storefront: "jp", fromSearch: true)
        XCTAssertEqual(songs.first?.url, "https://music.apple.com/jp/song/1508562516")
        XCTAssertEqual(songs.first?.isrc, "JPP301900716")
        XCTAssertEqual(songs.first?.durationSec, 261)
        XCTAssertEqual(songs.first?.album, "THE BOOK")
        XCTAssertEqual(songs.first?.artworkUrl, "https://is1/300x300bb.jpg")
        XCTAssertEqual(songs.first?.explicit, true)
    }

    private let detourJson = """
        {"data":[
        {"id":4034974241,"title":"Detour","isrc":"QM7282619952","link":"https://www.deezer.com/track/4034974241",
         "duration":156,"explicit_lyrics":true,"artist":{"name":"Kim Petras"},
         "album":{"title":"Detour","cover_medium":"https://cdn-images.dzcdn.net/images/cover/x/250x250.jpg"}},
        {"id":2,"title":"Detour (Live)","isrc":"QM7282619999","link":"https://www.deezer.com/track/2",
         "duration":170,"artist":{"name":"Kim Petras"},"album":{"title":"Live"}}
        ],"total":2}
        """

    func test_should_readDeezerSongsWithTheirIsrc_andQuotaAsRateLimited() throws {
        let detour = ShareSubject(kind: .track, title: "Detour", artist: "Kim Petras", durationSec: 156, isrc: "QM7282619952")
        let found = try NetworkShareElsewhereSearcher.parseDeezer(json(detourJson), kind: .track)
        XCTAssertEqual(found.first?.url, "https://www.deezer.com/track/4034974241")
        XCTAssertEqual(found.first?.isrc, "QM7282619952")
        XCTAssertEqual(found.first?.explicit, true)
        let ranked = ShareElsewhereMatcher.rank(detour, found)
        XCTAssertEqual(ranked.first?.match, .sameRecording)
        XCTAssertEqual(ranked.last?.otherVersion, true)

        let album = try NetworkShareElsewhereSearcher.parseDeezer(json("""
            {"data":[{"title":"THE BOOK","link":"https://www.deezer.com/album/189054902","nb_tracks":9,
            "cover_medium":"https://c/250.jpg","artist":{"name":"YOASOBI"}}]}
            """), kind: .album)
        XCTAssertEqual(album.first?.trackCount, 9)
        XCTAssertThrowsError(try NetworkShareElsewhereSearcher.parseDeezer(
            json(#"{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}"#), kind: .track)) { error in
            XCTAssertTrue(error is ShareRateLimited)
        }
        XCTAssertThrowsError(try NetworkShareElsewhereSearcher.parseDeezer(json(#"{"error":{"code":800}}"#), kind: .track)) { error in
            XCTAssertFalse(error is ShareRateLimited)
        }
    }

    func test_should_searchDeezerByFieldsFirst_thenPlainWords() async throws {
        let detour = ShareSubject(kind: .track, title: "Detour", artist: "Kim Petras", durationSec: 156)
        let log = RequestLog()
        let answers = [#"{"data":[],"total":0}"#, detourJson]
        let searcher = NetworkShareElsewhereSearcher(fetch: { request in
            let n = log.add(request)
            return (200, Data(answers[min(n, answers.count - 1)].utf8))
        }, apple: { _, _ in [:] }, lookup: nil, activeSpotify: { nil }, storefront: { "jp" }, deezerBase: "https://api.test/")
        let found = try await searcher.search(.deezer, subject: detour, query: detour.defaultQuery)
        XCTAssertEqual(found.count, 2)
        let queries = log.requests.map { URLComponents(url: $0.url!, resolvingAgainstBaseURL: false)!.queryItems!.first { $0.name == "q" }!.value }
        XCTAssertEqual(queries, ["artist:\"Kim Petras\" track:\"Detour\"", detour.defaultQuery])
        XCTAssertEqual(log.requests.first?.url?.path, "/search")
        XCTAssertEqual(log.requests.first?.value(forHTTPHeaderField: "Referer"), "https://www.deezer.com/")
    }

    // MARK: song.link

    func test_should_readSongLinksApiAnswerAndPageData() {
        let api = OdesliHttpClient.parseApi("""
            {"pageUrl":"https://song.link/s/3dPt","linksByPlatform":{"tidal":{"url":"https://listen.tidal.com/track/1"},
            "amazonMusic":{"url":"https://music.amazon.com/albums/B0?trackAsin=B1"}}}
            """)
        XCTAssertEqual(api?.pageUrl, "https://song.link/s/3dPt")
        XCTAssertEqual(api?.urlFor(.tidal), "https://listen.tidal.com/track/1")
        XCTAssertNil(api?.urlFor(.qqMusic))

        let page = OdesliHttpClient.parsePage("""
            <html><head></head><body><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"pageData":
            {"pageUrl":"https://song.link/s/3dPt","entityData":{"isrc":"JPP301900716"},"sections":[{"sectionId":"art"},
            {"links":[{"platform":"spotify","url":"https://open.spotify.com/track/3dPt"},{"platform":"appleMusic"},
            {"platform":"tidal","url":"https://listen.tidal.com/track/1"}]}]}}}}</script></body></html>
            """)
        XCTAssertEqual(page?.pageUrl, "https://song.link/s/3dPt")
        XCTAssertEqual(Set(page?.platforms.keys ?? [:].keys), ["spotify", "tidal"])
        XCTAssertEqual(page?.isrc, "JPP301900716")
        XCTAssertNil(OdesliHttpClient.parsePage("<html>no data</html>"))
    }

    func test_should_readSongLinksPage_whenItsApiAnswers401_andNotAskTheApiAgain() async throws {
        let log = RequestLog()
        let client = OdesliHttpClient(fetch: { request in
            let n = log.add(request)
            switch n {
            case 0: return (401, Data(#"{"statusCode":401,"code":"PUBLIC_API_ACCESS_DEPRECATED"}"#.utf8))
            case 1: return (200, Data("""
                <script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"pageData":{"pageUrl":"https://song.link/s/x",
                "sections":[{"links":[{"platform":"tidal","url":"https://listen.tidal.com/track/1"}]}]}}}}</script>
                """.utf8))
            default: return (200, Data(#"<script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"pageData":{"pageUrl":"https://song.link/s/y"}}}}</script>"#.utf8))
            }
        }, apiBase: "https://api.test/v1-alpha.1/links", pageBase: "https://page.test/")
        let links = try await client.links(sourceUrl: "https://open.spotify.com/track/x", kind: .track, region: "jp")
        XCTAssertEqual(links?.pageUrl, "https://song.link/s/x")
        XCTAssertEqual(links?.urlFor(.tidal), "https://listen.tidal.com/track/1")
        let api = URLComponents(url: log.requests[0].url!, resolvingAgainstBaseURL: false)!
        XCTAssertEqual(api.queryItems?.first { $0.name == "userCountry" }?.value, "JP")
        XCTAssertEqual(api.queryItems?.first { $0.name == "url" }?.value, "https://open.spotify.com/track/x")
        XCTAssertEqual(log.requests[1].url?.absoluteString, "https://page.test/https://open.spotify.com/track/x")
        // Retired for the rest of the process: the next read goes straight to the page.
        let next = try await client.links(sourceUrl: "https://open.spotify.com/track/y", kind: .track, region: "jp")
        XCTAssertEqual(next?.pageUrl, "https://song.link/s/y")
        XCTAssertEqual(log.requests.count, 3)
    }

    func test_should_throwRateLimited_whenSongLinkAnswers429() async {
        let client = OdesliHttpClient(fetch: { _ in (429, Data()) }, apiBase: "https://api.test/links", pageBase: "https://page.test/")
        do {
            _ = try await client.links(sourceUrl: "https://open.spotify.com/track/x", kind: .track, region: "jp")
            XCTFail("expected a rate limit")
        } catch {
            XCTAssertTrue(error is AggregateRateLimited)
        }
    }

    // MARK: Session

    private let spotifySubject = ShareSubject(kind: .track, title: "夜に駆ける", artist: "YOASOBI", durationSec: 261,
                                              isrc: "JPP301900716", sourceName: "Spotify", sourceService: .spotify,
                                              sourceUrl: "https://open.spotify.com/track/3dPtXHP0oXQ4HCWHsOA9js")

    private func c(_ service: OpenInLink.Service, title: String = "夜に駆ける", isrc: String? = nil, url: String? = nil) -> ShareCandidate {
        ShareCandidate(service: service, kind: .track, title: title, artist: "YOASOBI",
                       url: url ?? "https://\(service.storageName)/\(title)", durationSec: 261, isrc: isrc)
    }

    private func session(_ subject: ShareSubject, _ services: [OpenInLink.Service], _ searcher: ShareElsewhereSearcher,
                         _ aggregate: AggregateLinkClient?, timeout: Duration = .seconds(10)) -> ShareElsewhereSession {
        ShareElsewhereSession(subject: subject, services: services, searcher: searcher, aggregate: aggregate, region: "JP",
                              serviceTimeout: timeout)
    }

    /// Lets every task the session started run until it waits again.
    private func settle() async {
        for _ in 0..<30 { await Task.yield() }
        try? await Task.sleep(for: .milliseconds(30))
        for _ in 0..<30 { await Task.yield() }
    }

    private func result(_ s: ShareElsewhereSession, _ service: OpenInLink.Service) -> ServiceResult? {
        s.state.slot(service)?.result
    }

    func test_should_fillEachServiceAsItAnswers() async {
        let searcher = FakeSearcher(searchable: [.appleMusic, .qqMusic])
        let aggregate = FakeAggregate { _ in AggregateLinks(pageUrl: "https://song.link/s/3dPt", platforms: ["tidal": "https://listen.tidal.com/track/1"]) }
        let s = session(spotifySubject, [.appleMusic, .qqMusic, .tidal, .qobuz], searcher, aggregate)
        XCTAssertEqual(s.state.phase, .loading)
        // Yoin can't search TIDAL or Qobuz: their own search pages from the first frame (rows under the tiles).
        XCTAssertTrue(result(s, .tidal)?.isSearchOnWeb == true)
        XCTAssertTrue(result(s, .qobuz)?.isSearchOnWeb == true)
        s.start()
        await settle()
        // song.link answered: its page is the banner's; TIDAL's row stays as it was, its link never read.
        XCTAssertEqual(s.state.aggregate, .ready(url: "https://song.link/s/3dPt", serviceCount: 1))
        XCTAssertTrue(result(s, .tidal)?.isSearchOnWeb == true)
        XCTAssertEqual(searcher.described, [])
        XCTAssertEqual(Set(searcher.calls.map(\.0)), [.appleMusic, .qqMusic])
        XCTAssertEqual(result(s, .appleMusic), .loading)
        // No searched service has answered yet: the rows don't count.
        XCTAssertEqual(s.state.phase, .loading)

        searcher.answer(.appleMusic, [c(.appleMusic, isrc: "JPP301900716")])
        await settle()
        XCTAssertEqual(result(s, .appleMusic)?.candidates?.first?.match, .sameRecording)
        searcher.answer(.qqMusic, [])
        await settle()
        XCTAssertEqual(result(s, .qqMusic), .empty)
        XCTAssertEqual(s.state.phase, .done)
        XCTAssertEqual(s.state.empty, [.qqMusic])
        XCTAssertEqual(s.state.webOnly.map(\.service), [.tidal, .qobuz])
        XCTAssertEqual(s.state.rows.map(\.service), [.tidal, .qobuz])
    }

    func test_should_retryOneServiceOnly_whenItFailed() async {
        let searcher = FakeSearcher(searchable: [.appleMusic, .netEaseMusic])
        let s = session(spotifySubject, [.appleMusic, .netEaseMusic], searcher, nil)
        s.start()
        await settle()
        searcher.answer(.appleMusic, [c(.appleMusic)])
        searcher.fail(.netEaseMusic, URLError(.notConnectedToInternet))
        await settle()
        XCTAssertEqual(result(s, .netEaseMusic), .failed(.network))
        s.retry(.netEaseMusic)
        await settle()
        XCTAssertEqual(result(s, .netEaseMusic), .loading)
        XCTAssertNotNil(result(s, .appleMusic)?.candidates)
        searcher.answer(.netEaseMusic, [c(.netEaseMusic)])
        await settle()
        XCTAssertNotNil(result(s, .netEaseMusic)?.candidates)
        XCTAssertEqual(searcher.calls.filter { $0.0 == .netEaseMusic }.count, 2)
        XCTAssertEqual(searcher.calls.filter { $0.0 == .appleMusic }.count, 1)
    }

    func test_should_failWithTimeout_whenAServiceNeverAnswers_andRateLimitedOn429() async {
        let searcher = FakeSearcher(searchable: [.qqMusic, .deezer])
        let s = session(spotifySubject, [.qqMusic, .deezer], searcher, nil, timeout: .milliseconds(60))
        s.start()
        await settle()
        searcher.fail(.deezer, ShareRateLimited())
        try? await Task.sleep(for: .milliseconds(150))
        await settle()
        XCTAssertEqual(result(s, .qqMusic), .failed(.timeout))
        XCTAssertEqual(result(s, .deezer), .failed(.rateLimited))
    }

    func test_should_searchEveryServiceAgainAndHideSongLink_whenTheQueryIsEdited() async {
        let searcher = FakeSearcher(searchable: [.appleMusic, .qqMusic])
        let aggregate = FakeAggregate { _ in AggregateLinks(pageUrl: "https://song.link/s/3dPt", platforms: [:]) }
        let s = session(spotifySubject, [.appleMusic, .qqMusic, .tidal], searcher, aggregate)
        s.start()
        await settle()
        searcher.answer(.appleMusic, [c(.appleMusic)])
        searcher.answer(.qqMusic, [c(.qqMusic)])
        await settle()
        XCTAssertNotNil(s.state.aggregateCard)

        s.search("Into The Night YOASOBI")
        await settle()
        XCTAssertTrue(s.state.queryEdited)
        XCTAssertNil(s.state.aggregateCard)
        XCTAssertEqual(result(s, .appleMusic), .loading)
        // A service Yoin can't search gets its own search page for the new words, not song.link's old link.
        guard case .searchOnWeb(let url) = result(s, .tidal) else { return XCTFail("TIDAL: \(String(describing: result(s, .tidal)))") }
        XCTAssertTrue(url.contains("Into%20The%20Night"))
        XCTAssertEqual(searcher.calls.last?.1, "Into The Night YOASOBI")
    }

    func test_should_ignoreAStaleAnswer_whenTheQueryChangedMeanwhile() async {
        let searcher = FakeSearcher(searchable: [.qqMusic])
        let s = session(spotifySubject, [.qqMusic], searcher, nil)
        s.start()
        await settle()
        let first = searcher.pending.removeValue(forKey: .qqMusic)
        s.search("First Love")
        await settle()
        first?.resume(returning: [c(.qqMusic, title: "stale")])
        await settle()
        XCTAssertEqual(result(s, .qqMusic), .loading)
    }

    func test_should_seedSongLinkFromTheSameRecording_whenTheSubjectHasNoLink() async {
        var library = spotifySubject
        library.sourceName = "Lyra"
        library.sourceService = nil
        library.sourceUrl = nil
        let searcher = FakeSearcher(searchable: [.appleMusic, .qqMusic])
        let aggregate = FakeAggregate { _ in AggregateLinks(pageUrl: "https://song.link/i/1", platforms: ["tidal": "https://listen.tidal.com/track/9"]) }
        let s = session(library, [.appleMusic, .qqMusic, .tidal], searcher, aggregate)
        s.start()
        await settle()
        XCTAssertEqual(s.state.aggregate, .loading)
        XCTAssertTrue(aggregate.asked.isEmpty)
        searcher.answer(.appleMusic, [c(.appleMusic, isrc: "JPP301900716", url: "https://music.apple.com/jp/song/1")])
        await settle()
        XCTAssertEqual(aggregate.asked, ["https://music.apple.com/jp/song/1"])
        XCTAssertEqual(s.state.aggregate, .ready(url: "https://song.link/i/1", serviceCount: 1))
        // TIDAL is a "Search in the app" row: song.link's page carries it, its own link isn't read.
        XCTAssertTrue(result(s, .tidal)?.isSearchOnWeb == true)
    }

    func test_should_giveUpOnSongLink_whenNoSeedServiceFindsTheRecording() async {
        var library = spotifySubject
        library.sourceService = nil
        library.sourceUrl = nil
        let searcher = FakeSearcher(searchable: [.appleMusic])
        let aggregate = FakeAggregate { _ in XCTFail("never asked"); return nil }
        let s = session(library, [.appleMusic, .tidal], searcher, aggregate)
        s.start()
        await settle()
        searcher.answer(.appleMusic, [])
        await settle()
        XCTAssertEqual(s.state.aggregate, .unavailable)
        XCTAssertTrue(result(s, .tidal)?.isSearchOnWeb == true)
        XCTAssertEqual(s.state.phase, .done)
    }

    func test_should_keepTheOfflineSongLinkPage_whenTheReadFails() async {
        let aggregate = FakeAggregate { _ in throw URLError(.userAuthenticationRequired) }
        let s = session(spotifySubject, [.tidal], FakeSearcher(searchable: []), aggregate)
        s.start()
        await settle()
        XCTAssertEqual(s.state.aggregate, .ready(url: "https://song.link/s/3dPtXHP0oXQ4HCWHsOA9js", serviceCount: nil))
        XCTAssertTrue(result(s, .tidal)?.isSearchOnWeb == true)
    }

    func test_should_skipSongLink_whenSharingAnArtist_andReportNothingFound() async {
        let artist = ShareSubject(kind: .artist, title: "YOASOBI", sourceUrl: "https://open.spotify.com/artist/64t")
        let aggregate = FakeAggregate { _ in XCTFail("never asked"); return nil }
        let searcher = FakeSearcher(searchable: [.qqMusic])
        let s = session(artist, [.amazonMusic, .qqMusic], searcher, aggregate)
        XCTAssertEqual(s.state.aggregate, .unavailable)
        s.start()
        await settle()
        XCTAssertTrue(result(s, .amazonMusic)?.isSearchOnWeb == true)
        XCTAssertFalse(s.state.nothingFound)
        searcher.answer(.qqMusic, [])
        await settle()
        XCTAssertTrue(s.state.nothingFound)
    }

    func test_should_researchOneServiceAndKeepItsTileUntilPicked() async {
        let searcher = FakeSearcher(searchable: [.appleMusic, .qqMusic])
        let s = session(spotifySubject, [.appleMusic, .qqMusic], searcher, nil)
        s.start()
        await settle()
        searcher.answer(.appleMusic, [c(.appleMusic)])
        searcher.answer(.qqMusic, [c(.qqMusic, title: "夜に駆ける (伴奏)")])
        await settle()
        XCTAssertEqual(s.state.shown(.qqMusic)?.title, "夜に駆ける (伴奏)")

        s.searchService(.qqMusic, query: "夜に駆ける YOASOBI THE BOOK")
        await settle()
        XCTAssertEqual(result(s, .qqMusic), .loading)
        XCTAssertNotNil(result(s, .appleMusic)?.candidates)
        XCTAssertEqual(searcher.calls.last?.1, "夜に駆ける YOASOBI THE BOOK")
        XCTAssertEqual(s.state.queryFor(.qqMusic), "夜に駆ける YOASOBI THE BOOK")
        XCTAssertFalse(s.state.queryEdited)

        let better = c(.qqMusic, url: "https://y.qq.com/n/ryqq/songDetail/better")
        searcher.answer(.qqMusic, [better])
        await settle()
        s.pick(.qqMusic, better)
        XCTAssertEqual(s.state.shown(.qqMusic)?.url, better.url)
    }

    func test_should_countTheOthers_andNeverSayNothingFound_whileATileKeepsItsLink() async {
        let searcher = FakeSearcher(searchable: [.qqMusic])
        let s = session(spotifySubject, [.qqMusic], searcher, nil)
        s.start()
        await settle()
        let first = c(.qqMusic, url: "https://y.qq.com/n/ryqq/songDetail/first")
        let second = c(.qqMusic, url: "https://y.qq.com/n/ryqq/songDetail/second")
        searcher.answer(.qqMusic, [first, second])
        await settle()
        let kept = s.state.shown(.qqMusic)
        XCTAssertEqual(s.state.others(.qqMusic), 1)

        // Its own search finds two, neither the link it keeps: two more, not one.
        s.searchService(.qqMusic, query: "other words")
        await settle()
        XCTAssertEqual(s.state.others(.qqMusic), 0)
        searcher.answer(.qqMusic, [c(.qqMusic, url: "https://y.qq.com/n/ryqq/songDetail/third"),
                                   c(.qqMusic, url: "https://y.qq.com/n/ryqq/songDetail/fourth")])
        await settle()
        XCTAssertEqual(s.state.shown(.qqMusic), kept)
        XCTAssertEqual(s.state.others(.qqMusic), 2)

        // Then finds nothing: the tile still has a link, so nothing found isn't said under it.
        s.searchService(.qqMusic, query: "nothing at all")
        await settle()
        searcher.answer(.qqMusic, [])
        await settle()
        XCTAssertEqual(s.state.shown(.qqMusic), kept)
        XCTAssertFalse(s.state.nothingFound)
    }

    func test_should_putFriendsAppsFirst_andKeepTheServiceOrderWhateverAnswersFirst() async {
        let services: [OpenInLink.Service] = [.appleMusic, .qqMusic, .netEaseMusic, .qobuz]
        let searcher = FakeSearcher(searchable: [.appleMusic, .qqMusic, .netEaseMusic])
        let s = session(spotifySubject, services, searcher, nil)
        s.start()
        await settle()
        // Every tile from the start, in the listener's order, and still in it as answers come in (YOI-99).
        XCTAssertEqual(s.state.cards.map(\.service), services)
        searcher.answer(.netEaseMusic, [c(.netEaseMusic)])
        searcher.fail(.appleMusic, URLError(.notConnectedToInternet))
        await settle()
        XCTAssertEqual(s.state.cards.map(\.service), services)
        searcher.answer(.qqMusic, [])
        await settle()
        XCTAssertEqual(s.state.cards.map(\.service), services)

        let friends = ShareElsewhereSession(subject: spotifySubject,
                                            services: ShareElsewhereServices.forSubject(spotifySubject, enabled: Set(OpenInLink.Service.allCases),
                                                                                        friends: [.deezer, .qqMusic]),
                                            searcher: FakeSearcher(searchable: [.qqMusic, .deezer, .appleMusic]), aggregate: nil,
                                            region: "JP", friends: [.deezer, .qqMusic])
        XCTAssertEqual(Array(friends.state.cards.map(\.service).prefix(3)), [.deezer, .qqMusic, .appleMusic])
    }

    func test_should_putUnsearchableServicesLast_fromTheFirstFrame_andNeverMoveThem() async {
        // The listener's order (friends' apps first) puts TIDAL and Qobuz ahead of services Yoin can search.
        let services: [OpenInLink.Service] = [.tidal, .qqMusic, .qobuz, .appleMusic, .netEaseMusic]
        let searcher = FakeSearcher(searchable: [.appleMusic, .qqMusic, .netEaseMusic])
        let aggregate = FakeAggregate { _ in AggregateLinks(pageUrl: "https://song.link/s/3dPt", platforms: ["tidal": "https://listen.tidal.com/track/1"]) }
        let s = ShareElsewhereSession(subject: spotifySubject, services: services, searcher: searcher, aggregate: aggregate,
                                      region: "JP", friends: [.tidal, .qqMusic])
        let expected: [OpenInLink.Service] = [.qqMusic, .appleMusic, .netEaseMusic, .tidal, .qobuz]
        // Before anything is searched, they are already rows at the bottom, in the listener's order, each offering its
        // own search; the searchable tiles wait for their answers.
        let first = s.state
        XCTAssertEqual(first.unsearchable, [.tidal, .qobuz])
        XCTAssertEqual(first.cards.map(\.service), expected)
        XCTAssertEqual(first.tiles.map(\.service), [.qqMusic, .appleMusic, .netEaseMusic])
        XCTAssertEqual(first.rows.map(\.service), [.tidal, .qobuz])
        XCTAssertTrue(first.rows.allSatisfy(\.result.isSearchOnWeb))
        XCTAssertTrue(first.tiles.allSatisfy { $0.result == .loading })
        XCTAssertEqual(first.phase, .loading)
        s.start()
        await settle()
        // song.link lists TIDAL: the rows don't change at all.
        XCTAssertEqual(s.state.rows, first.rows)
        XCTAssertEqual(s.state.cards.map(\.service), expected)
        searcher.answer(.netEaseMusic, [c(.netEaseMusic)])
        await settle()
        XCTAssertEqual(s.state.cards.map(\.service), expected)
        searcher.answer(.qqMusic, [])
        searcher.fail(.appleMusic, URLError(.notConnectedToInternet))
        await settle()
        XCTAssertEqual(s.state.phase, .done)
        XCTAssertEqual(s.state.cards.map(\.service), expected)
        XCTAssertEqual(s.state.rows, first.rows)
    }

    func test_should_readTheSongsIsrcBeforeSearching_whenTheSubjectCameWithoutOne() async {
        var subject = spotifySubject
        subject.isrc = nil
        let searcher = FakeSearcher(searchable: [.deezer])
        let s = ShareElsewhereSession(subject: subject, services: [.deezer], searcher: searcher, aggregate: nil, region: "JP",
                                      isrcLookup: { "JPP301900716" })
        s.start()
        await settle()
        XCTAssertEqual(s.state.subject.isrc, "JPP301900716")
        searcher.answer(.deezer, [c(.deezer, isrc: "JPP301900716")])
        await settle()
        XCTAssertEqual(result(s, .deezer)?.candidates?.first?.match, .sameRecording)
    }

    func test_should_notShowAggregateLoadingOrNothingFound_when_onlyUnsearchableServicesAreEnabled() async {
        // Subsonic track (no sourceUrl) with Spotify enabled-but-unsearchable (signed out) and QQ Music unsearchable:
        // song.link has no searchable seed so aggregate starts .unavailable (no banner flicker), and nothingFound
        // stays false because no service was searched (the "Search in app" rows are ready).
        let subsonicSubject = ShareSubject(kind: .track, title: "夜に駆ける", artist: "YOASOBI", durationSec: 261,
                                           isrc: nil, sourceName: "Navidrome", sourceService: nil, sourceUrl: nil)
        let searcher = FakeSearcher(searchable: [])
        let aggregate = FakeAggregate { _ in AggregateLinks(pageUrl: "https://song.link/s/unused", platforms: [:]) }
        let s = session(subsonicSubject, [.spotify, .qqMusic], searcher, aggregate)
        XCTAssertEqual(s.state.aggregate, .unavailable)
        XCTAssertEqual(s.state.phase, .done)
        XCTAssertFalse(s.state.nothingFound)
        XCTAssertEqual(s.state.tiles.count, 0)
        XCTAssertEqual(s.state.rows.map(\.service), [.spotify, .qqMusic])
        s.start()
        await settle()
        XCTAssertEqual(aggregate.asked, [])
        XCTAssertEqual(s.state.aggregate, .unavailable)
        XCTAssertFalse(s.state.nothingFound)
    }
}

// MARK: - Fakes

/// A searcher whose answers the test hands out one by one.
@MainActor
private final class FakeSearcher: ShareElsewhereSearcher {
    let searchable: Set<OpenInLink.Service>
    var pending: [OpenInLink.Service: CheckedContinuation<[ShareCandidate], Error>] = [:]
    var calls: [(OpenInLink.Service, String)] = []
    var described: [String] = []

    init(searchable: Set<OpenInLink.Service>) { self.searchable = searchable }

    func answer(_ service: OpenInLink.Service, _ results: [ShareCandidate]) {
        pending.removeValue(forKey: service)?.resume(returning: results)
    }

    func fail(_ service: OpenInLink.Service, _ error: Error) {
        pending.removeValue(forKey: service)?.resume(throwing: error)
    }

    func canSearch(_ service: OpenInLink.Service, kind: ShareKind) -> Bool { searchable.contains(service) }

    func search(_ service: OpenInLink.Service, subject: ShareSubject, query: String) async throws -> [ShareCandidate] {
        calls.append((service, query))
        return try await withCheckedThrowingContinuation { pending[service] = $0 }
    }

    func describe(_ service: OpenInLink.Service, kind: ShareKind, url: String) async -> ShareCandidate? {
        described.append(url)
        return ShareCandidate(service: service, kind: kind, title: "夜に駆ける", artist: "YOASOBI", url: url, artworkUrl: "https://art/\(url)")
    }
}

private final class FakeAggregate: AggregateLinkClient, @unchecked Sendable {
    private let lock = NSLock()
    private var _asked: [String] = []
    private let answer: @Sendable (String) throws -> AggregateLinks?

    init(_ answer: @escaping @Sendable (String) throws -> AggregateLinks?) { self.answer = answer }

    var asked: [String] { lock.withLock { _asked } }

    func links(sourceUrl: String, kind: ShareKind, region: String) async throws -> AggregateLinks? {
        lock.withLock { _asked.append(sourceUrl) }
        return try answer(sourceUrl)
    }
}

/// The requests a fake fetch saw, in order.
private final class RequestLog: @unchecked Sendable {
    private let lock = NSLock()
    private var list: [URLRequest] = []

    /// Records [request]; its index.
    func add(_ request: URLRequest) -> Int {
        lock.withLock {
            list.append(request)
            return list.count - 1
        }
    }

    var requests: [URLRequest] { lock.withLock { list } }
}
