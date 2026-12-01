import XCTest
@preconcurrency import YoinShared
@testable import Yoin

/// Album links on iOS (Android PR #389): the shared golden vectors (shared/src/commonTest/resources/golden/
/// album-link.json) replayed through the Swift facade `YoinAlbumLinks`, the store, the `album_link` sync kind over
/// SyncDomainBridge (Fixtures/sync-album-links.json is an Android-shaped state file: a linked pair, a dismissed one,
/// a removed one and one in a state this build doesn't know), the candidates and the hint, the linked page's merge,
/// and one album per group in Memories and the ledger.
@MainActor
final class AlbumLinkTests: XCTestCase {
    private var dir: URL!
    private var clockMs: Int64 = 1_793_000_000_000
    private var spotifyBefore: String?
    private let unscoped = AccountScope()
    private var links: YoinAlbumLinks { YoinAlbumLinks.shared }

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        spotifyBefore = AccountScope.shared.spotify
    }

    override func tearDown() async throws {
        AlbumLinkStore.onLocalChange = nil
        AccountScope.shared.spotify = spotifyBefore
        try? FileManager.default.removeItem(at: dir)
    }

    private func store(scopes: AccountScope? = nil) -> AlbumLinkStore {
        AlbumLinkStore(fileURL: dir.appendingPathComponent("album_links.json"),
                       now: { [unowned self] in Date(timeIntervalSince1970: Double(self.clockMs) / 1000) },
                       scopes: scopes ?? unscoped)
    }

    // MARK: Golden file

    private static let golden: [String: Any] = {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("shared/src/commonTest/resources/golden/album-link.json")
        return try! JSONSerialization.jsonObject(with: Data(contentsOf: url)) as! [String: Any]
    }()

    private func vectors(_ section: String) -> [[String: Any]] { Self.golden[section] as! [[String: Any]] }

    private func edge(_ o: Any?) -> AlbumLinkEdge {
        let e = o as! [String: Any]
        return AlbumLinkEdge(provider: e["provider"] as! String, albumIdA: e["albumIdA"] as! String,
                             albumIdB: e["albumIdB"] as! String,
                             state: links.stateFromWire(wire: e["state"] as? String)!,
                             updatedAt: (e["updatedAt"] as! NSNumber).int64Value)
    }

    private func edges(_ o: Any?) -> [AlbumLinkEdge] { (o as! [Any]).map(edge) }

    private func ref(_ o: Any?) -> AlbumRef {
        let r = o as! [String: Any]
        return AlbumRef(provider: r["provider"] as! String, albumId: r["albumId"] as! String)
    }

    private func refs(_ o: Any?) -> [AlbumRef] { (o as! [Any]).map(ref) }

    private func refText(_ r: AlbumRef) -> String { "\(r.provider)/\(r.albumId)" }

    private func int(_ o: Any?) -> KotlinInt? { (o as? NSNumber).map { KotlinInt(int: $0.int32Value) } }

    private func copy(_ o: Any?) -> AlbumCopy {
        let c = o as! [String: Any]
        return AlbumCopy(name: c["name"] as! String, artist: c["artist"] as? String, releaseDate: c["releaseDate"] as? String,
                         trackCount: int(c["trackCount"]), durationSec: int(c["durationSec"]),
                         rating: YoinReleaseMarks.shared.contentRatingFromStorage(name: c["rating"] as? String),
                         kind: YoinReleaseMarks.shared.releaseTypeFromStorage(name: c["kind"] as? String))
    }

    private func candidate(_ o: Any?) -> AlbumLinkCandidate {
        let c = o as! [String: Any]
        return links.candidate(ref: ref(c["ref"]), album: copy(c["copy"]), trackTitles: c["trackTitles"] as! [String],
                               records: (c["records"] as! NSNumber).int32Value)
    }

    private func track(_ o: Any?) -> AlbumLinkTrack {
        let t = o as! [String: Any]
        return links.track(id: t["id"] as! String, title: t["title"] as! String,
                           number: (t["number"] as? NSNumber)?.int32Value ?? 0, disc: (t["disc"] as? NSNumber)?.int32Value ?? 0)
    }

    private func edgeText(_ e: AlbumLinkEdge) -> String {
        "\(e.provider)|\(e.albumIdA)|\(e.albumIdB)|\(e.state.wire)|\(e.updatedAt)"
    }

    func test_should_answerEveryGoldenVector_throughTheSwiftFacade() throws {
        let constants = Self.golden["constants"] as! [String: Any]
        XCTAssertEqual(constants["kind"] as? String, links.kind)
        XCTAssertEqual((constants["kindVersion"] as? NSNumber)?.int32Value, links.kindVersion)
        XCTAssertEqual((constants["sameSongsMin"] as? NSNumber)?.int32Value, links.sameSongsMin)
        XCTAssertEqual((constants["sameSongsShare"] as? NSNumber)?.doubleValue, links.sameSongsShare)
        XCTAssertEqual(constants["states"] as? [String],
                       ["linked", "removed", "dismissed"].compactMap { links.stateFromWire(wire: $0)?.wire })

        for (i, v) in vectors("groups").enumerated() {
            let got = links.groups(edges: edges(v["edges"])).map { $0.map(refText) }
            XCTAssertEqual(got, (v["groups"] as! [Any]).map { refs($0).map(refText) }, "groups #\(i)")
        }
        for (i, v) in vectors("linkedTo").enumerated() {
            XCTAssertEqual(links.linkedTo(edges: edges(v["edges"]), album: ref(v["album"])).map(refText),
                           refs(v["linked"]).map(refText), "linkedTo #\(i)")
        }
        for (i, v) in vectors("canonical").enumerated() {
            XCTAssertEqual(refText(links.canonical(edges: edges(v["edges"]), album: ref(v["album"]))),
                           refText(ref(v["canonical"])), "canonical #\(i)")
        }
        for (i, v) in vectors("decided").enumerated() {
            XCTAssertEqual(links.decided(edges: edges(v["edges"]), x: ref(v["x"]), y: ref(v["y"])),
                           v["decided"] as? Bool, "decided #\(i)")
        }
        for (i, v) in vectors("unlink").enumerated() {
            let got = links.unlink(edges: edges(v["edges"]), album: ref(v["album"]),
                                   at: (v["at"] as! NSNumber).int64Value)
            XCTAssertEqual(got.map(edgeText), edges(v["writes"]).map(edgeText), "unlink #\(i)")
        }
        for (i, v) in vectors("distinctByGroup").enumerated() {
            let all = refs(v["refs"])
            let kept = links.distinctIndices(refs: all, edges: edges(v["edges"])).map { all[$0.intValue] }
            XCTAssertEqual(kept.map(refText), refs(v["kept"]).map(refText), "distinctByGroup #\(i)")
        }
        for (i, v) in vectors("countDistinct").enumerated() {
            XCTAssertEqual(links.countDistinct(refs: refs(v["refs"]), edges: edges(v["edges"])),
                           (v["count"] as! NSNumber).int32Value, "countDistinct #\(i)")
        }
        for (i, v) in vectors("match").enumerated() {
            let got = links.match(current: copy(v["current"]), currentTitles: v["currentTitles"] as! [String],
                                  candidate: candidate(v["candidate"]))
            XCTAssertEqual(got.name, v["match"] as? String, "match #\(i)")
        }
        for (i, v) in vectors("suggest").enumerated() {
            let pick = links.suggest(current: ref(v["current"]), currentCopy: copy(v["currentCopy"]),
                                     currentTitles: v["currentTitles"] as! [String],
                                     candidates: (v["candidates"] as! [Any]).map(candidate), edges: edges(v["edges"]))
            XCTAssertEqual(pick.map { refText($0.candidate.ref) }, (v["suggestion"] as? [String: Any]).map { refText(ref($0)) },
                           "suggest #\(i)")
            XCTAssertEqual(pick?.match.name, v["suggestionMatch"] as? String, "suggest match #\(i)")
        }
        for (i, v) in vectors("pickerRows").enumerated() {
            let rows = links.pickerRows(current: ref(v["current"]), currentCopy: copy(v["currentCopy"]),
                                        currentTitles: v["currentTitles"] as! [String],
                                        candidates: (v["candidates"] as! [Any]).map(candidate), edges: edges(v["edges"]),
                                        query: v["query"] as! String)
            let want = (v["rows"] as! [[String: String]]).map { "\($0["albumId"]!):\($0["match"]!)" }
            XCTAssertEqual(rows.map { "\($0.candidate.ref.albumId):\($0.match.name)" }, want, "pickerRows #\(i)")
        }
        for (i, v) in vectors("mapTracks").enumerated() {
            let got = links.mapTracks(current: (v["current"] as! [Any]).map(track), other: (v["other"] as! [Any]).map(track))
            XCTAssertEqual(got, v["map"] as? [String: String], "mapTracks #\(i)")
        }
        for (i, v) in vectors("syncCodec").enumerated() {
            let payload = v["payload"] as! [String: Any]
            if v["edge"] != nil {
                let e = edge(v["edge"])
                XCTAssertEqual(links.syncKey(edge: e), (v["key"] as! [String]).joined(separator: "\u{1F}"), "key #\(i)")
                XCTAssertEqual(links.syncKeyParts(key: links.syncKey(edge: e)), v["keyParts"] as? [String], "parts #\(i)")
                let text = links.syncPayloadJson(edge: e)
                let written = try JSONSerialization.jsonObject(with: Data(text.utf8)) as! NSDictionary
                XCTAssertEqual(written, payload as NSDictionary, "payload #\(i)")
                XCTAssertEqual(links.syncParse(payloadJson: text).map(edgeText), edgeText(e), "round trip #\(i)")
            } else {
                let text = String(decoding: try JSONSerialization.data(withJSONObject: payload), as: UTF8.self)
                let parsed = links.syncParse(payloadJson: text)
                XCTAssertEqual(parsed.map(edgeText), (v["parsed"] as? [String: Any]).map { edgeText(edge($0)) },
                               "parse #\(i)")
            }
        }
    }

    // MARK: Store

    func test_should_linkDismissAndUnlink_throughTheSharedRules() throws {
        let s = store()
        var changes = 0
        AlbumLinkStore.onLocalChange = { changes += 1 }
        XCTAssertFalse(s.link(provider: "spotify", albumId: "b", other: "b"), "an album is not linked to itself")
        XCTAssertTrue(s.link(provider: "spotify", albumId: "b", other: "a"))
        XCTAssertEqual(s.everyAccount.map(\.albumIdA), ["a"], "stored in order, the smaller id first")
        XCTAssertEqual(s.linkedTo(provider: "spotify", albumId: "a"), ["b"])
        clockMs += 5
        XCTAssertTrue(s.link(provider: "spotify", albumId: "c", other: "b"))
        XCTAssertEqual(s.linkedTo(provider: "spotify", albumId: "a"), ["b", "c"], "a group is the connected albums")
        XCTAssertEqual(s.canonicalIds(provider: "spotify"), ["a": "a", "b": "a", "c": "a"])
        XCTAssertTrue(s.dismiss(provider: "spotify", albumId: "a", other: "z"))
        XCTAssertFalse(s.isLinked(provider: "spotify", albumId: "z"))

        clockMs += 5
        XCTAssertTrue(s.unlink(provider: "spotify", albumId: "b"))
        XCTAssertTrue(s.linkedTo(provider: "spotify", albumId: "a").isEmpty, "b leaves; a and c had no link of their own")
        let removed = try XCTUnwrap(s.everyAccount.first { $0.albumIdA == "a" && $0.albumIdB == "b" })
        XCTAssertEqual(removed.state, "removed", "an unlink is a state, never a delete")
        XCTAssertEqual(removed.updatedAt, clockMs)
        XCTAssertEqual(s.everyAccount.count, 3)
        XCTAssertFalse(s.unlink(provider: "spotify", albumId: "b"), "nothing left to unlink")
        XCTAssertEqual(changes, 4)

        // Read back from disk, as written.
        let again = store()
        XCTAssertEqual(again.everyAccount, s.everyAccount)
    }

    func test_should_keepAccountsApart_andCarryANewerClientsState() {
        let scopes = AccountScope()
        scopes.spotify = "spotify|ada"
        let s = store(scopes: scopes)
        s.link(provider: "spotify", albumId: "a", other: "b")
        XCTAssertTrue(s.syncPut(AlbumLinkRecord(provider: "spotify", albumIdA: "c", albumIdB: "d", state: "merged",
                                                updatedAt: 9)))
        XCTAssertEqual(s.edges(provider: "spotify").count, 1, "a newer client's state is no edge here")
        XCTAssertEqual(s.syncRow(provider: "spotify", albumIdA: "c", albumIdB: "d")?.state, "merged", "but it is kept")
        scopes.spotify = "spotify|bob"
        XCTAssertTrue(s.edges(provider: "spotify").isEmpty, "another account sees none of Ada's")
        XCTAssertFalse(s.isLinked(provider: "spotify", albumId: "a"))
    }

    // MARK: Sync (SyncDomainBridge + the shared adapter)

    nonisolated private static func clock(_ now: Int64) -> () -> KotlinLong { { KotlinLong(value: now) } }
    nonisolated private static func constant(_ text: String) -> () -> String { { text } }

    private func androidState() throws -> SyncEnvelope {
        let url = Bundle(for: Self.self).url(forResource: "sync-album-links", withExtension: "json")
            ?? URL(fileURLWithPath: #filePath).deletingLastPathComponent()
            .appendingPathComponent("Fixtures/sync-album-links.json")
        return SnapshotCodec.shared.decode(bytes: SyncByteBridge.shared.toByteArray(data: try Data(contentsOf: url)))
    }

    private func linkRecords(_ engine: SyncEngine, at now: Int64) async throws -> [WireRecord] {
        let files = try await engine.outgoingFiles(epoch: 0, writtenAt: now, appVersionCode: 1)
        return files.flatMap { SnapshotCodec.shared.decode(bytes: $0.bytes).records }.filter { $0.kind == "album_link" }
    }

    private func payload(_ record: WireRecord) throws -> [String: Any] {
        let text = record.description
        let start = try XCTUnwrap(text.range(of: "payload="))
        let json = String(text[start.upperBound...].dropLast())
        return try XCTUnwrap(try JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any])
    }

    /// From carrying `album_link` opaquely to applying it: Android's pairs land under their own account with their
    /// states and times, the newer client's state stays carried, records go out as they came, and an unlink here
    /// goes out as Android's `removed` state.
    func test_should_roundTripAndroidAlbumLinks_whenTheAdapterArrives() async throws {
        let android = try androidState()
        let scope = try XCTUnwrap(android.records.first?.scope)
        let ada = SyncDomainBridge.Accounts.Spotify(profileId: "p-spotify-ada", userId: "ada-user", displayName: "Ada",
                                                    createdAt: 1)
        let bob = SyncDomainBridge.Accounts.Spotify(profileId: "p-spotify-bob", userId: "bob-user", displayName: "Bob",
                                                    createdAt: 2)
        AccountScope.shared.spotify = bob.scope
        let linkStore = AlbumLinkStore(fileURL: dir.appendingPathComponent("album_links.json"),
                                       now: { [unowned self] in Date(timeIntervalSince1970: Double(self.clockMs) / 1000) },
                                       scopes: .shared)
        let bridge = SyncDomainBridge(accounts: {
            .init(subsonic: [], appleMusic: false, storefront: nil, spotify: [ada, bob])
        }, notes: { NotesStore(fileURL: self.dir.appendingPathComponent("notes.json"), scopes: .shared) },
           ratings: { LocalRatings(fileURL: self.dir.appendingPathComponent("ratings.json"), scopes: .shared) },
           albums: { AlbumMemoryStore(fileURL: self.dir.appendingPathComponent("albums.json"), scopes: .shared) },
           albumNotes: { AlbumNotesStore(fileURL: self.dir.appendingPathComponent("album_notes.json"), scopes: .shared) },
           albumLinks: { linkStore })
        let binding = ActiveBinding(localProfileId: ada.profileId, syncProfileId: scope, provider: "spotify")
        let syncStore = InMemorySyncStore()
        let now: Int64 = 1_793_000_060_000

        let without = SharedSyncAdapters.shared.create(domain: bridge, syncDb: syncStore).filter { $0.kind != "album_link" }
        let before = SyncEngine(db: syncStore, adapters: without, deviceId: "ios0000000000001",
                                deviceName: Self.constant("iPhone"), clock: Self.clock(now))
        _ = try await before.mergeRemote(
            file: RemoteFile(id: "android-state", name: "yoin-state-a1b2c3d4e5f60718.json.gz", version: 1,
                             modifiedTime: nil, size: nil, appProperties: [:]),
            envelope: android)
        _ = try await before.capture(bindings: [binding])
        _ = try await before.apply(bindings: [binding])
        XCTAssertTrue(linkStore.everyAccount.isEmpty)
        let carried = try await linkRecords(before, at: now)
        XCTAssertEqual(carried.count, 4)

        let after = SyncEngine(db: syncStore, adapters: SharedSyncAdapters.shared.create(domain: bridge, syncDb: syncStore),
                               deviceId: "ios0000000000001", deviceName: Self.constant("iPhone"),
                               clock: Self.clock(now + 60_000))
        let applied = try await after.apply(bindings: [binding])
        XCTAssertEqual(applied.appliedLive[scope]?["album_link"]?.intValue, 3, "the unknown state is skipped")
        XCTAssertEqual(linkStore.everyAccount.map(\.state).sorted(), ["dismissed", "linked", "removed"])
        XCTAssertTrue(linkStore.edges(provider: "spotify").isEmpty, "Ada's, not Bob's (the account in use)")
        let adaLinked = AccountScope.shared.reading(asSubsonic: nil, asSpotify: ada.scope) {
            linkStore.linkedTo(provider: "spotify", albumId: "1Ab2Cd")
        }
        XCTAssertEqual(adaLinked, ["9Zy8Xw"])
        XCTAssertEqual(bridge.albumLink(profileId: ada.profileId, provider: "spotify", albumIdA: "1Ab2Cd",
                                        albumIdB: "9Zy8Xw")?.updatedAt, 1_792_990_000_000)
        XCTAssertTrue(bridge.albumLinks(profileId: bob.profileId).isEmpty)

        let capture = try await after.capture(bindings: [binding])
        XCTAssertNil(capture.newVersions[scope]?["album_link"], "nothing new to say")
        let again = try await after.apply(bindings: [binding])
        XCTAssertEqual(again.totalApplied, 0)
        let republished = try await linkRecords(after, at: now + 60_000)
        XCTAssertEqual(republished, carried, "records go out exactly as they came")

        // 取消链接 on the iPhone: Android's `removed` state, building on Android's version.
        clockMs = now + 30_000
        let unlinked = AccountScope.shared.reading(asSubsonic: nil, asSpotify: ada.scope) {
            linkStore.unlink(provider: "spotify", albumId: "9Zy8Xw")
        }
        XCTAssertTrue(unlinked)
        let local = try await after.capture(bindings: [binding])
        XCTAssertEqual(local.newVersions[scope]?["album_link"]?.intValue, 1)
        let out = try await linkRecords(after, at: now + 60_000)
        let record = try XCTUnwrap(out.first { $0.key == "spotify\u{1F}1Ab2Cd\u{1F}9Zy8Xw" })
        XCTAssertEqual(record.deleted, false, "never a tombstone")
        XCTAssertEqual(record.prevDevice, "a1b2c3d4e5f60718")
        let json = try payload(record)
        XCTAssertEqual(Set(json.keys), ["provider", "albumIdA", "albumIdB", "state", "updatedAt"])
        XCTAssertEqual(json["state"] as? String, "removed")
        XCTAssertEqual((json["updatedAt"] as? NSNumber)?.int64Value, clockMs)
        let merged = try XCTUnwrap(out.first { $0.key == "spotify\u{1F}4Fu5Tr\u{1F}6Ne7Ws" })
        XCTAssertEqual(try payload(merged)["state"] as? String, "merged", "a newer client's state is carried as it came")
    }

    // MARK: Candidates, hint, words

    private func album(_ id: String, title: String, artist: String = "Mira Sol", tracks: [String],
                       date: String? = "2020-05-01") -> Album {
        var a = MockLibrary.allAlbums[0]
        a.id = MediaId(provider: "spotify", rawId: id)
        a.title = title
        a.artist = artist
        a.releaseDate = date
        a.year = 2020
        a.songCount = nil
        a.durationSec = nil
        a.contentRating = nil
        a.tracks = tracks.enumerated().map { i, t in
            Track(id: MediaId(provider: "spotify", rawId: "\(id)-t\(i + 1)"), number: i + 1, title: t, durationSec: 200)
        }
        return a
    }

    func test_should_countRecordsAndSuggestTheLikelySameRelease() {
        let lover = album("cur", title: "Lover", tracks: ["One", "Two", "Three"])
        let copyA = album("a", title: "Lover", tracks: ["One", "Two", "Three"])
        let midnights = album("m", title: "Midnights", tracks: ["Four"])
        var x = AlbumLinkRules.OptionInputs()
        x.plays = [PlayEvent(id: "p1", scope: "s", provider: "spotify", songId: "a-t1", albumId: "a", artistId: nil,
                             title: "One", album: "Lover", artist: "Mira Sol", coverKey: nil, startedAt: 5, durationSec: 200),
                   PlayEvent(id: "p2", scope: "s", provider: "spotify", songId: "m-t1", albumId: "m", artistId: nil,
                             title: "Four", album: "Midnights", artist: "Mira Sol", coverKey: nil, startedAt: 6, durationSec: 200)]
        x.albumRecords = [AlbumMemoryStore.AlbumRecord(provider: "spotify", albumId: "a", rating: 8, review: "warm",
                                                       reviewUpdatedAt: 1, updatedAt: 1)]
        x.songNotes = [SongNote(id: "n1", provider: "spotify", trackId: "a-t2", content: "the bridge", createdAt: 1,
                                updatedAt: 1, title: "Two", artist: "Mira Sol", positionMs: nil)]
        x.ratedSongs = ["a-t1", "a-t3", "m-t1"]
        let songs = ["a-t1": ("a", "One"), "a-t2": ("a", "Two"), "a-t3": ("a", "Three"), "m-t1": ("m", "Four")]
        x.song = { id in songs[id].map { ($0.0, $0.1) } }
        let kept = ["a": copyA, "m": midnights]
        let options = AlbumLinkRules.options(provider: "spotify", inputs: x, detail: { kept[$0] }, palette: { _, _ in nil })
        XCTAssertEqual(options.map(\.id), ["m", "a"], "first seen: the newest play first")
        let a = options.first { $0.id == "a" }!
        XCTAssertEqual(a.counts, AlbumLinkCounts(notes: 2, ratings: 3, plays: 1), "a note and a review; two scores and the album's")
        XCTAssertEqual(a.counts.records, 6)
        XCTAssertEqual(a.year, 2020)

        let hint = AlbumLinkRules.hint(for: lover, ownEmpty: true, options: options, edges: [])
        XCTAssertEqual(hint?.albumId, "a")
        XCTAssertEqual(hint?.subtitle, "Lover · Mira Sol · 2020")
        XCTAssertNil(AlbumLinkRules.hint(for: lover, ownEmpty: false, options: options, edges: []), "only on an empty album")
        let dismissed = links.dismiss(provider: "spotify", x: "cur", y: "a", at: 1)!
        XCTAssertNil(AlbumLinkRules.hint(for: lover, ownEmpty: true, options: options, edges: [dismissed]),
                     "不是同一张 is remembered for the pair")

        let rows = AlbumLinkRules.pickerRows(for: lover, options: options, edges: [], query: "")
        XCTAssertEqual(rows.map(\.id), ["a", "m"], "likely matches first")
        XCTAssertEqual(rows.map(\.likely), [true, false])
        XCTAssertEqual(AlbumLinkRules.pickerRows(for: lover, options: options, edges: [], query: "midn").map(\.id), ["m"])
    }

    private static func bundle(_ language: String) -> Bundle {
        Bundle(path: Bundle.main.path(forResource: language, ofType: "lproj")!)!
    }

    func test_should_wordTheRecordsAsAndroidDoes() {
        let en = Self.bundle("en"), zh = Self.bundle("zh-Hans")
        XCTAssertEqual(AlbumLinkCounts(notes: 3, ratings: 1).words(bundle: en), "3 notes and a rating")
        XCTAssertEqual(AlbumLinkCounts(notes: 1, ratings: 2, plays: 12).words(bundle: en), "1 note, 2 ratings and 12 plays")
        XCTAssertEqual(AlbumLinkCounts(notes: 3, ratings: 1, plays: 12).words(list: true, bundle: en),
                       "3 notes · a rating · 12 plays")
        XCTAssertEqual(AlbumLinkCounts(plays: 1).words(bundle: en), "1 play")
        // Android values-zh-rCN: 你在另一个版本里有 3 条笔记和评分.
        XCTAssertEqual(AlbumLinkCounts(notes: 3, ratings: 1).words(bundle: zh), "3 条笔记和评分")
        XCTAssertEqual(AlbumLinkCounts(notes: 1, ratings: 2, plays: 12).words(bundle: zh), "1 条笔记、2 个评分和12 次播放")
        XCTAssertEqual(AlbumLinkCounts(notes: 3, ratings: 1, plays: 12).words(list: true, bundle: zh), "3 条笔记 · 评分 · 12 次播放")
    }

    // MARK: The linked page

    func test_should_layALinkedCopysRecordsOntoThisAlbum_neverMovingThem() {
        let scopes = AccountScope()
        let ratings = LocalRatings(fileURL: dir.appendingPathComponent("ratings.json"), scopes: scopes)
        let memories = AlbumMemoryStore(fileURL: dir.appendingPathComponent("albums.json"), scopes: scopes)
        let notes = NotesStore(fileURL: dir.appendingPathComponent("notes.json"), scopes: scopes)
        let here = album("cur", title: "Lover", tracks: ["One", "Two", "Three"])
        let there = album("old", title: "Lover", tracks: ["Three", "One", "Bonus"])
        let copy = AlbumLinkedCopy(provider: "spotify", albumId: "old", name: "Lover", artist: "Mira Sol",
                                   tracks: there.tracks,
                                   trackMap: AlbumLinkRules.trackMap(current: here.tracks, other: there.tracks))
        XCTAssertEqual(copy.trackMap, ["old-t1": "cur-t3", "old-t2": "cur-t1"], "by name; the bonus track stays its own")

        ratings.set(9, provider: "spotify", songId: "old-t1")
        ratings.set(4, provider: "spotify", songId: "old-t2")
        ratings.set(7, provider: "spotify", songId: "cur-t1")
        _ = memories.putAlbum(.init(provider: "spotify", albumId: "old", rating: 8.5, review: "warm", reviewUpdatedAt: 3,
                                    updatedAt: 3))
        _ = notes.add(provider: "spotify", trackId: "old-t1", content: "the drop", positionMs: 1000, title: "Three",
                      artist: "Mira Sol")

        let bun = AlbumBun.of(here, ratings: ratings, memories: memories, linked: [copy])
        XCTAssertEqual(bun.trackScores, [7, nil, 9], "this album's own score wins; the other copy's lands by name")
        XCTAssertEqual(bun.albumRating, 8.5)
        XCTAssertEqual(AlbumBun.of(here, ratings: ratings, memories: memories).trackScores, [7, nil, nil], "unlinked: its own")
        XCTAssertEqual(AlbumLinkMerge.review(here, linked: [copy], memories: memories)?.text, "warm")
        XCTAssertEqual(AlbumLinkMerge.notes(here.tracks[2], linked: [copy], notes: notes).map(\.content), ["the drop"])
        XCTAssertEqual(ratings.rating(provider: "spotify", songId: "cur-t3"), nil, "nothing is written to this copy")

        let plays = AlbumLinkMerge.plays(
            LibraryStore.AlbumHistory(playCount: 2, firstPlayedAt: 10, lastPlayedAt: 20, songPlays: ["cur-t1": 2]),
            linked: [(LibraryStore.AlbumHistory(playCount: 3, firstPlayedAt: 5, lastPlayedAt: 15,
                                                songPlays: ["old-t2": 3]), copy)])
        XCTAssertEqual(plays?.playCount, 5)
        XCTAssertEqual(plays?.firstPlayedAt, 5)
        XCTAssertEqual(plays?.lastPlayedAt, 20)
        XCTAssertEqual(plays?.songPlays, ["cur-t1": 5])
    }

    // MARK: One album per group

    func test_should_keepOneMemoryPerLinkedGroup_andCountAGroupOnceInTheLedger() {
        func memory(_ id: String) -> AlbumMemory {
            AlbumMemory(album: album(id, title: id, tracks: []), totalTracks: 10, ratedTrackCount: 8, coverage: 0.8,
                        averageSongRating: 8, albumRating: nil, noteCount: 0, lastWrittenAt: nil, playCount: 1,
                        firstPlayedAt: nil, lastPlayedAt: nil, isMemoryEligible: true)
        }
        let groups = ["b": "a", "a": "a"]
        let kept = HomeHistory.distinctByLinkGroup([memory("b"), memory("c"), memory("a")]) { groups[$0] }
        XCTAssertEqual(kept.map(\.albumId), ["b", "c"], "the strongest copy of a group stays")

        let account = LedgerAccount(provider: "spotify", scope: "spotify|ada")
        func entry(_ id: String) -> LedgerEntry {
            LedgerEntry(id: "rating-\(id)", kind: .albumRating, at: 1, account: account,
                        album: LedgerAlbum(account: account, albumId: id, name: id, artist: ""), score: 8)
        }
        let records = [AlbumLinkRecord(provider: "spotify", albumIdA: "a", albumIdB: "b", state: "linked", updatedAt: 1,
                                       scope: "spotify|ada"),
                       AlbumLinkRecord(provider: "spotify", albumIdA: "c", albumIdB: "d", state: "removed", updatedAt: 1,
                                       scope: "spotify|ada")]
        let keys = MemoryLedger.linkedKeys(records)
        let entries = ["a", "b", "c", "d"].map(entry)
        XCTAssertEqual(MemoryLedger.stats(entries).albums, 4)
        XCTAssertEqual(MemoryLedger.stats(entries) { keys[$0.key] ?? $0.key }.albums, 3)
    }
}
