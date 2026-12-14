import XCTest
import YoinShared
@testable import Yoin

/// Add to playlist as "Saved in" (Android #504, YOI-49): the Saved in cache, Spotify's lean read, the
/// shared staging rules as the sheet drives them, the summary line and the "Updated …" label.
@MainActor
final class PlaylistPickerTests: XCTestCase {
    // Names as variables, so the expected lines go through the same localized formats.
    private let A = "A", B = "B", Mix = "Mix"
    private func pick(_ id: String, version: String? = "v1", updated: Date? = nil, index: Int = 0) -> PlaylistActions.Pick {
        PlaylistActions.Pick(id: id, name: id.uppercased(), songCount: 3, palette: CoverPalette(a: .red, b: .blue, c: .green),
                             version: version, updatedAt: updated, libraryIndex: index)
    }

    // MARK: Membership cache

    func testCacheIsFreshOnlyForTheSameVersion() async {
        let m = PlaylistMembership()
        m.sync(generation: 1)
        await m.refresh([pick("a")], read: { _ in .init(trackIds: ["s1"], latestAddedAt: nil) }, onAnswer: { _, _ in })
        XCTAssertEqual(m.peek(pick("a"))?.fresh, true)
        XCTAssertEqual(m.peek(pick("a", version: "v2"))?.fresh, false, "an edit elsewhere: read again")
        XCTAssertEqual(m.peek(pick("a", version: nil))?.fresh, false, "no version: read every open")
        XCTAssertEqual(m.stale([pick("a"), pick("b")]).map(\.id), ["b"])
    }

    func testFailedReadKeepsTheOldAnswer() async {
        let m = PlaylistMembership()
        m.sync(generation: 1)
        await m.refresh([pick("a")], read: { _ in .init(trackIds: ["s1"], latestAddedAt: nil) }, onAnswer: { _, _ in })
        var answers: [String: Bool] = [:]
        await m.refresh([pick("a", version: "v2")], read: { _ in nil }, onAnswer: { p, c in answers[p.id] = c != nil })
        XCTAssertEqual(answers["a"], false)
        XCTAssertEqual(m.peek(pick("a"))?.contents.trackIds, ["s1"])
    }

    func testRefreshReadsInOrderAtMostFourAtOnce() async {
        let m = PlaylistMembership()
        m.sync(generation: 1)
        let picks = (0..<10).map { pick("p\($0)", index: $0) }
        var running = 0, peak = 0
        var started: [String] = []
        await m.refresh(picks, read: { p in
            started.append(p.id)
            running += 1
            peak = max(peak, running)
            try? await Task.sleep(for: .milliseconds(20))
            running -= 1
            return .init(trackIds: [], latestAddedAt: nil)
        }, onAnswer: { _, _ in })
        XCTAssertEqual(started, picks.map(\.id))
        XCTAssertLessThanOrEqual(peak, PlaylistMembership.maxConcurrent)
        XCTAssertGreaterThan(peak, 1)
    }

    func testWritesLayOverTheCacheAndDropItsVersion() async {
        let m = PlaylistMembership()
        m.sync(generation: 1)
        await m.refresh([pick("a")], read: { _ in .init(trackIds: ["s1"], latestAddedAt: nil) }, onAnswer: { _, _ in })
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        m.recordWrite("a", added: ["s2"], now: now)
        XCTAssertEqual(m.peek(pick("a"))?.contents.trackIds, ["s1", "s2"])
        XCTAssertEqual(m.peek(pick("a"))?.contents.latestAddedAt, now)
        XCTAssertEqual(m.peek(pick("a"))?.fresh, false)
        m.recordWrite("a", removed: ["s1"])
        XCTAssertEqual(m.peek(pick("a"))?.contents.trackIds, ["s2"])
        m.sync(generation: 2)
        XCTAssertNil(m.peek(pick("a")), "another account: nothing carried over")
    }

    func testVersionIsSnapshotElseChangedAndCount() {
        XCTAssertEqual(PlaylistMembership.version(snapshot: "snap", changed: "2026", songCount: 3), "snap")
        XCTAssertEqual(PlaylistMembership.version(snapshot: nil, changed: "2026-11-01T00:00:00Z", songCount: 3),
                       "2026-11-01T00:00:00Z#3")
        XCTAssertNil(PlaylistMembership.version(snapshot: "", changed: nil, songCount: 3))
    }

    // MARK: Spotify's lean read

    func testSpotifyContentsTakeTrackIdsAndTheNewestAddedAt() throws {
        let json = """
        [{"added_at":"2026-01-02T00:00:00Z","item":{"uri":"spotify:track:A"}},
         {"added_at":"2026-03-04T05:06:07Z","track":{"uri":"spotify:track:B"}},
         {"added_at":"2027-01-01T00:00:00Z","item":{"uri":"spotify:episode:E"}},
         {"added_at":"2026-02-01T00:00:00Z","item":{"uri":"spotify:local:x:y:z:1"}}]
        """
        let items = try SpotifyWebAPI.decoder.decode([SpotifySource.LeanPlaylistItem].self, from: Data(json.utf8))
        let c = SpotifySource.contents(items, complete: true)
        XCTAssertEqual(c.trackIds, ["A", "B"])
        XCTAssertEqual(c.latestAddedAt, PlaylistMembership.date("2026-03-04T05:06:07Z"))
        XCTAssertEqual(SpotifySource.membershipFields, "items(added_at,item(uri),track(uri)),next")
    }

    // MARK: Staging (shared PlaylistPicks, as the sheet drives it)

    func testStagingPlansAddsRemovesCreatesAndTheHeart() {
        var p = PlaylistPicks(holding: ["a": KotlinBoolean(bool: true)], staged: [:], creates: [],
                              likedInitial: KotlinBoolean(bool: false), likedStaged: nil)
        p = p.toggle(id: "a").toggle(id: "b").stageCreate(name: "Mix").toggleLiked()
        let plan = p.plan(order: ["b", "a"])
        XCTAssertEqual(plan.adds, ["b"])
        XCTAssertEqual(plan.removes, ["a"])
        XCTAssertEqual(plan.creates, ["Mix"])
        XCTAssertEqual(plan.like?.boolValue, true)
        XCTAssertTrue(p.toggle(id: "a").toggle(id: "b").unstageCreate(name: "Mix").toggleLiked().plan(order: []).isEmpty,
                      "flipping back stages nothing: a dismiss just closes")
    }

    // MARK: Words

    func testSummaryLine() {
        let a = pick("a"), b = pick("b")
        XCTAssertEqual(PlaylistActions.summary([.add(a)], liked: nil), String(localized: "Added to \(A)"))
        XCTAssertEqual(PlaylistActions.summary([.add(a), .create("New"), .like(true)], liked: .likedSongs),
                       String(localized: "Added to \(A) and \(2) more"))
        XCTAssertEqual(PlaylistActions.summary([.remove(b)], liked: nil), String(localized: "Removed from \(B)"))
        XCTAssertEqual(PlaylistActions.summary([.add(a), .remove(b)], liked: nil), String(localized: "Updated \(2) playlists"))
        XCTAssertNil(PlaylistActions.summary([], liked: nil))
    }

    func testFailureLineNamesEachPlaylist() {
        XCTAssertEqual(PlaylistActions.failureText([.remove(pick("b"))], created: [:], liked: nil),
                       String(localized: "Couldn't remove from \(B)"))
        XCTAssertEqual(PlaylistActions.failureText([.create("Mix")], created: ["Mix": "id"], liked: nil),
                       String(localized: "Created \(Mix) but couldn't add tracks"))
        XCTAssertNotNil(PlaylistActions.failureText([.add(pick("a")), .remove(pick("b"))], created: [:], liked: nil)?
            .range(of: "A"))
        XCTAssertNil(PlaylistActions.failureText([], created: [:], liked: nil))
    }

    func testUpdatedLabel() {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC")!
        let now = ISO8601DateFormatter().date(from: "2026-12-07T12:00:00Z")!
        func ago(_ d: Double) -> Date { now.addingTimeInterval(-d * 86_400) }
        XCTAssertNil(PlaylistPickerSession.updatedLabel(nil, now: now, calendar: cal))
        XCTAssertEqual(PlaylistPickerSession.updatedLabel(ago(0), now: now, calendar: cal), String(localized: "Updated today"))
        XCTAssertEqual(PlaylistPickerSession.updatedLabel(ago(1), now: now, calendar: cal), String(localized: "Updated yesterday"))
        XCTAssertEqual(PlaylistPickerSession.updatedLabel(ago(3), now: now, calendar: cal), String(localized: "Updated \(3) days ago"))
        XCTAssertEqual(PlaylistPickerSession.updatedLabel(ago(9), now: now, calendar: cal), String(localized: "Updated last week"))
        XCTAssertNotNil(PlaylistPickerSession.updatedLabel(ago(40), now: now, calendar: cal))
    }
}
