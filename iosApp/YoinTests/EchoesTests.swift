import XCTest
@preconcurrency import YoinShared
@testable import Yoin

/// 回响 / Echoes on iOS (Android PR #396): the shared golden vectors (shared/src/commonTest/resources/golden/
/// echoes.json) replayed through `YoinEchoes` as Swift calls it, the iOS rows as the rules' inputs (ledger entries,
/// plays, the album list's release dates), and the words.
@MainActor
final class EchoesTests: XCTestCase {
    private var echoes: YoinEchoes { YoinEchoes.shared }

    // MARK: Golden file

    private static let golden: [String: Any] = {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("shared/src/commonTest/resources/golden/echoes.json")
        return try! JSONSerialization.jsonObject(with: Data(contentsOf: url)) as! [String: Any]
    }()

    private func vectors(_ section: String) -> [[String: Any]] { Self.golden[section] as! [[String: Any]] }

    private func int(_ o: Any?) -> Int32 { (o as! NSNumber).int32Value }
    private func str(_ o: Any?) -> String? { o as? String }

    private func date(_ o: Any?) -> EchoDate {
        let d = o as! [String: Any]
        return EchoDate(year: int(d["year"]), month: int(d["month"]), day: int(d["day"]))
    }

    private func writing(_ o: Any?) -> EchoWriting {
        let w = o as! [String: Any]
        let kind: EchoWritingKind = switch w["kind"] as! String {
        case "Review": .review
        case "AlbumNote": .albumnote
        case "SongNote": .songnote
        case "AlbumRating": .albumrating
        default: .trackrating
        }
        return EchoWriting(id: w["id"] as! String, kind: kind, date: date(w["date"]), at: (w["at"] as! NSNumber).int64Value,
                           albumKey: str(w["albumKey"]), albumName: str(w["albumName"]), artist: str(w["artist"]),
                           coverKey: str(w["coverKey"]), songKey: str(w["songKey"]), trackTitle: str(w["trackTitle"]),
                           text: str(w["text"]), score: (w["score"] as? NSNumber).map { KotlinFloat(value: $0.floatValue) },
                           positionMs: (w["positionMs"] as? NSNumber).map { KotlinLong(value: $0.int64Value) })
    }

    private func release(_ o: Any?) -> EchoRelease {
        let r = o as! [String: Any]
        return EchoRelease(albumKey: r["albumKey"] as! String, albumName: r["albumName"] as! String,
                           artist: r["artist"] as! String, coverKey: str(r["coverKey"]), released: date(r["released"]))
    }

    private func listen(_ o: Any?) -> EchoListen {
        let l = o as! [String: Any]
        return EchoListen(date: date(l["date"]), albumKey: l["albumKey"] as! String, albumName: l["albumName"] as! String,
                          artist: l["artist"] as! String, coverKey: str(l["coverKey"]), plays: int(l["plays"]),
                          lastAt: (l["lastAt"] as! NSNumber).int64Value)
    }

    private func anniversary(_ o: Any?) -> EchoAnniversary {
        let a = o as! [String: Any]
        return EchoAnniversary(release: release(a["release"]), years: int(a["years"]))
    }

    private func pick(_ o: Any?) -> EchoPick {
        let p = o as! [String: Any]
        let kind: EchoPickKind = switch p["kind"] as! String {
        case "Writing": .writing
        case "Anniversary": .anniversary
        default: .listen
        }
        return EchoPick(kind: kind, years: int(p["years"]), writing: p["writing"] is NSNull ? nil : writing(p["writing"]),
                        anniversary: p["anniversary"] is NSNull ? nil : anniversary(p["anniversary"]),
                        listen: p["listen"] is NSNull ? nil : listen(p["listen"]))
    }

    private func upcoming(_ o: Any?) -> EchoUpcoming? {
        guard let u = o as? [String: Any] else { return nil }
        return EchoUpcoming(release: release(u["release"]), on: date(u["on"]), years: int(u["years"]), daysAway: int(u["daysAway"]))
    }

    private func day(_ o: Any?) -> EchoesDay {
        let d = o as! [String: Any]
        let years = (d["years"] as! [[String: Any]]).map { y in
            EchoYear(year: int(y["year"]), yearsAgo: int(y["yearsAgo"]), writings: (y["writings"] as! [Any]).map(writing),
                     listen: y["listen"] is NSNull ? nil : listen(y["listen"]))
        }
        return EchoesDay(today: date(d["today"]), years: years, anniversaries: (d["anniversaries"] as! [Any]).map(anniversary),
                         picks: (d["picks"] as! [Any]).map(pick), upcoming: upcoming(d["upcoming"]))
    }

    private func inputs(_ v: [String: Any]) -> (EchoDate, [EchoWriting], [EchoRelease], [EchoListen]) {
        (date(v["today"]), (v["writings"] as! [Any]).map(writing), (v["releases"] as! [Any]).map(release),
         (v["listens"] as! [Any]).map(listen))
    }

    func testGoldenCalendarRules() {
        for v in vectors("isLeapYear") {
            XCTAssertEqual(echoes.isLeapYear(year: int(v["year"])), v["leap"] as! Bool)
        }
        for v in vectors("observedOn") {
            XCTAssertEqual(echoes.observedOn(month: int(v["month"]), day: int(v["day"]), year: int(v["year"])), date(v["observed"]))
        }
        for v in vectors("onThisDay") {
            XCTAssertEqual(echoes.onThisDay(date: date(v["date"]), today: date(v["today"])), v["echoes"] as! Bool)
        }
        for v in vectors("queryDays") {
            XCTAssertEqual(echoes.queryDays(today: date(v["today"])), (v["days"] as! [Any]).map(date))
        }
        for v in vectors("anniversaryYears") {
            XCTAssertEqual(echoes.anniversaryYears(released: date(v["released"]), today: date(v["today"])), int(v["years"]))
        }
        for v in vectors("daysBetween") {
            XCTAssertEqual(echoes.daysBetween(from: date(v["from"]), to: date(v["to"])), int(v["days"]))
        }
    }

    func testGoldenDays() {
        for v in vectors("day") {
            let (today, writings, releases, listens) = inputs(v)
            let got = echoes.day(today: today, writings: writings, releases: releases, listens: listens)
            XCTAssertEqual(got, day(v["day"]), v["name"] as! String)
        }
        for v in vectors("upcoming") {
            let got = echoes.upcoming(today: date(v["today"]), releases: (v["releases"] as! [Any]).map(release))
            XCTAssertEqual(got, upcoming(v["upcoming"]))
        }
    }

    func testGoldenHome() {
        for v in vectors("home") {
            let (today, writings, releases, listens) = inputs(v)
            let d = echoes.day(today: today, writings: writings, releases: releases, listens: listens)
            let got = echoes.home(day: d, maxCards: int(v["maxCards"]), fallbackCount: int(v["fallbackCount"]))
            let want = v["home"] as! [String: Any]
            XCTAssertEqual(got.mode.name, want["mode"] as! String, v["name"] as! String)
            XCTAssertEqual(got.cards, (want["cards"] as! [Any]).map(pick), v["name"] as! String)
            XCTAssertEqual(got.row, (want["row"] as! [Any]).map(pick), v["name"] as! String)
        }
        XCTAssertEqual(echoes.HOME_MAX_CARDS, 5)
    }

    // MARK: Inputs

    private var utc: Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "Asia/Shanghai")!
        return c
    }

    private func ms(_ y: Int, _ m: Int, _ d: Int, _ h: Int = 12) -> Int64 {
        Int64(utc.date(from: DateComponents(year: y, month: m, day: d, hour: h))!.timeIntervalSince1970 * 1000)
    }

    func testDayPreciseDatesOnly() {
        XCTAssertEqual(EchoesInputs.dayPrecise("2024-10-25")?.month, 10)
        XCTAssertEqual(EchoesInputs.dayPrecise("2024-10-25T00:00:00Z")?.day, 25)
        XCTAssertNil(EchoesInputs.dayPrecise("2024"))
        XCTAssertNil(EchoesInputs.dayPrecise("2024-10"))
        XCTAssertNil(EchoesInputs.dayPrecise(nil))
    }

    func testLedgerEntriesOnThisDayBecomeWritings() {
        let album = YoinLedgerAlbum(profileId: "p1", provider: "spotify", albumId: "a1", name: "Charm", artist: "Clairo",
                                    coverKey: "https://img/charm.jpg")
        let entries = [
            YoinLedgerEntry(id: "song-note:1", kind: .songnote, at: ms(2025, 10, 25, 23), profileId: "p1", album: album,
                            text: "bass", trackTitle: "Slow Dance", songId: "s1", songProvider: "spotify",
                            positionMs: KotlinLong(value: 153_000), score: nil),
            YoinLedgerEntry(id: "title:1", kind: .title, at: ms(2025, 10, 25), profileId: "p1", album: album, text: "T",
                            trackTitle: nil, songId: nil, songProvider: nil, positionMs: nil, score: nil),
            YoinLedgerEntry(id: "review:1", kind: .review, at: ms(2025, 10, 26, 0), profileId: "p1", album: album, text: "next day",
                            trackTitle: nil, songId: nil, songProvider: nil, positionMs: nil, score: nil),
            YoinLedgerEntry(id: "review:2", kind: .review, at: ms(2026, 10, 25), profileId: "p1", album: album, text: "today",
                            trackTitle: nil, songId: nil, songProvider: nil, positionMs: nil, score: nil),
        ]
        let today = EchoDate(year: 2026, month: 10, day: 25)
        let got = EchoesInputs.writings(entries, today: today, calendar: utc)
        XCTAssertEqual(got.map(\.id), ["song-note:1"], "the day in the device's time zone, past years only, no titles")
        XCTAssertEqual(got.first?.albumKey, "p1|spotify|a1")
        XCTAssertEqual(got.first?.songKey, "p1|spotify|s1")
        XCTAssertEqual(got.first?.date, EchoDate(year: 2025, month: 10, day: 25))
    }

    func testPlaysBecomeOneListenPerAlbumPerDay() {
        func play(_ id: String, _ album: String?, _ at: Int64, scope: String = "srv", title: String = "A") -> PlayEvent {
            PlayEvent(id: id, scope: scope, provider: "subsonic", songId: id, albumId: album, artistId: nil, title: "t",
                      album: title, artist: "X", coverKey: "c-\(id)", startedAt: at, durationSec: 200)
        }
        let plays = [
            play("1", "al", ms(2024, 10, 25, 9)),
            play("2", "al", ms(2024, 10, 25, 21), title: "A (newest name)"),
            play("3", "al", ms(2023, 10, 25)),
            play("4", "other", ms(2024, 10, 24)),
            play("5", nil, ms(2024, 10, 25)),
            play("6", "al", ms(2024, 10, 25), scope: "gone"),
        ]
        let got = EchoesInputs.listens(plays, today: EchoDate(year: 2026, month: 10, day: 25),
                                       profileIds: ["srv|subsonic": "p1"], calendar: utc)
        XCTAssertEqual(got.count, 2)
        let y2024 = got.first { $0.date.year == 2024 }!
        XCTAssertEqual(y2024.plays, 2)
        XCTAssertEqual(y2024.albumKey, "p1|subsonic|al")
        XCTAssertEqual(y2024.albumName, "A (newest name)")
        XCTAssertEqual(y2024.coverKey, "c-2")
        XCTAssertEqual(y2024.lastAt, ms(2024, 10, 25, 21))
    }

    func testFebruary29EchoesOnACommonYearsFebruary28() {
        let days = EchoesInputs.monthDays(EchoDate(year: 2027, month: 2, day: 28))
        XCTAssertTrue(EchoesInputs.echoes(EchoDate(year: 2024, month: 2, day: 29), today: EchoDate(year: 2027, month: 2, day: 28), monthDays: days))
        XCTAssertTrue(EchoesInputs.echoes(EchoDate(year: 2025, month: 2, day: 28), today: EchoDate(year: 2027, month: 2, day: 28), monthDays: days))
    }

    func testReleaseDatesKeepDayPreciseAlbumsPerAccount() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".json")
        defer { try? FileManager.default.removeItem(at: url) }
        let store = EchoesReleaseDates(fileURL: url)
        var dated = MockLibrary.allAlbums[0]
        dated.releaseDate = "2024-10-25"
        var yearOnly = MockLibrary.allAlbums[1]
        yearOnly.releaseDate = "2019"
        store.record(profileId: "p1", albums: [dated, yearOnly])
        XCTAssertEqual(store.accounts["p1"]?.rows.count, 1)
        let onDay = store.releases(profileOrder: ["p1"], provider: { _ in "mock" }, monthDays: [1025])
        XCTAssertEqual(onDay.map(\.albumKey), ["p1|mock|\(dated.id.rawId)"])
        XCTAssertTrue(store.releases(profileOrder: ["p1"], provider: { _ in "mock" }, monthDays: [1026]).isEmpty)
        store.keep(only: [])
        XCTAssertNil(store.accounts["p1"])
    }

    // MARK: Words

    func testCardsAndRowAreWorded() {
        let copy = EchoesCopy.of(EchoesDemo.sample())
        XCTAssertEqual(copy.cards.count, 3, "the song note, the review, the album note")
        XCTAssertTrue(copy.cards.allSatisfy(\.written))
        XCTAssertEqual(copy.cards.first?.title, "Slow Dance")
        XCTAssertEqual(copy.cards.first?.song, true)
        let review = copy.cards.first { $0.key == "w:r1" }!
        XCTAssertEqual(review.score ?? 0, 8.6, accuracy: 0.001, "the same day's score merged into the review")
        XCTAssertTrue(review.footer.contains("2024"))
        XCTAssertFalse(copy.row.isEmpty)
        XCTAssertTrue(copy.row.contains { $0.kind == .anniversary })
        XCTAssertTrue(copy.row.contains { $0.kind == .listen })
        XCTAssertEqual(copy.mode(fallbackCount: 0), .cards)
        XCTAssertEqual(copy.cards.first?.openable(EchoesDemo.profileId), MediaId(provider: "mock", rawId: "al1"))
        XCTAssertNil(copy.cards.first?.openable("someone-else"), "another account's writing opens All Memories")
    }

    func testModesFallBackToRediscoverThenHide() {
        let empty = EchoesCopy.of(YoinEchoes.shared.day(today: EchoesDemo.today, writings: [], releases: [], listens: []))
        XCTAssertEqual(empty.mode(fallbackCount: 3), .fallback)
        XCTAssertEqual(empty.mode(fallbackCount: 0), .hidden)
        XCTAssertEqual(homeEchoesMode(nil, fallbackCount: 2), .fallback)
        XCTAssertEqual(homeEchoesMode(nil, fallbackCount: 0), .hidden)
    }

    func testRowTileSize() {
        XCTAssertEqual(HomeEchoesSection.tileSize(370), 115.33, accuracy: 0.01)
        XCTAssertEqual(HomeEchoesSection.tileSize(250), 96)
        XCTAssertEqual(HomeEchoesSection.tileSize(900), 128)
    }
}
