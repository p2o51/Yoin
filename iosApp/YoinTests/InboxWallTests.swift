import SwiftUI
import XCTest
import YoinShared
@testable import Yoin

/// The Inbox's wall without its screen: where the pieces lie (Android InboxWallPlanTest), what a tap and a pull do with
/// an entry, the pull itself, the springs' clock, and what leaves with its Undo.
@MainActor
final class InboxWallTests: XCTestCase {
    private var ids = 0
    private var clock: Int64 = 1_000_000

    // MARK: Places

    private let today = Date(timeIntervalSince1970: 1_700_000_000)
    private var yesterday: Date { today.addingTimeInterval(-86_400) }

    private func metrics(_ columns: Int, hero: Bool = false, rtl: Bool = false) -> InboxWallMetrics {
        InboxWallMetrics(width: 32 + CGFloat(columns) * 100 + CGFloat(columns - 1) * 10, lane: 10, columns: columns, cell: 100,
                         words: 40, rowGap: 20, dayGap: 30, hero: hero, rtl: rtl)
    }
    private func names(_ n: Int, from: Int = 0) -> [String] { (0..<n).map { "e\($0 + from)" } }
    private func plan(_ metrics: InboxWallMetrics, _ ids: [String], _ shelves: InboxShelves) -> [String: InboxSlot] {
        Dictionary(uniqueKeysWithValues: InboxWallPlan.make(metrics, days: [(today, ids)], today: today, shelves: shelves).slots.map { ($0.id, $0) })
    }

    func test_should_giveTwoColumnsToAPhone_andMoreToAWiderWindow() {
        func columns(_ width: CGFloat, _ lane: CGFloat, _ height: CGFloat) -> Int {
            InboxWallMetrics.columns(width: width, lane: lane, viewportHeight: height, words: 50, compactHeight: false)
        }
        XCTAssertEqual(columns(370, 12, 700), 2)
        XCTAssertEqual(columns(768, 24, 1_000), 3)
        XCTAssertEqual(columns(1_248, 24, 700), 5)
    }

    func test_should_showAWholeRow_when_theWindowIsShort() {
        let columns = InboxWallMetrics.columns(width: 800, lane: 12, viewportHeight: 330, words: 50, compactHeight: true)
        XCTAssertLessThan((800 - CGFloat(columns - 1) * 12) / CGFloat(columns) + 50, 330)
    }

    func test_should_layEveryPieceOnce_withoutOverlap() {
        for columns in 2...6 {
            for hero in [false, true] {
                let plan = InboxWallPlan.make(metrics(columns, hero: hero), days: [(today, names(7)), (yesterday, names(4, from: 7))],
                                              today: today, shelves: InboxShelves())
                XCTAssertEqual(Set(plan.slots.map(\.id)).count, 11)
                let frames = plan.slots.map { CGRect(x: $0.x, y: $0.y, width: $0.k, height: $0.k) }
                for (i, a) in frames.enumerated() {
                    XCTAssertFalse(frames[(i + 1)...].contains { $0.intersects(a) }, "\(columns) columns, large first \(hero)")
                    XCTAssertGreaterThanOrEqual(a.minX, 16)
                    XCTAssertLessThanOrEqual(a.maxX, plan.metrics.width - 15.9)
                    XCTAssertLessThanOrEqual(a.maxY, plan.height)
                }
            }
        }
    }

    func test_should_makeOnlyTodaysNewestLarge_andOnlyWithMoreThanTwo() {
        func large(_ days: [(day: Date, ids: [String])]) -> [String] {
            InboxWallPlan.make(metrics(3, hero: true), days: days, today: today, shelves: InboxShelves()).slots.filter(\.hero).map(\.id)
        }
        XCTAssertEqual(large([(today, names(4)), (yesterday, names(4, from: 4))]), ["e0"])
        XCTAssertEqual(large([(today, names(2))]), [])
        XCTAssertEqual(large([(yesterday, names(4))]), [])
    }

    func test_should_closeUpOnlyTheColumn_andFindThePlaceAgain_when_aPieceLeavesAndReturns() {
        let shelves = InboxShelves()
        let before = plan(metrics(2), names(6), shelves)
        let after = plan(metrics(2), names(6).filter { $0 != "e2" }, shelves)
        XCTAssertEqual(after["e4"]?.y, before["e2"]?.y, "the one below moves up")
        for id in ["e0", "e1", "e3", "e5"] { XCTAssertEqual(after[id], before[id], id) }
        XCTAssertEqual(plan(metrics(2), names(6), shelves), before, "back where it was")
    }

    func test_should_keepTheColumnsWithinOnePieceOfEachOther() {
        let shelves = InboxShelves()
        _ = plan(metrics(2), names(8), shelves)
        let left = plan(metrics(2), ["e0", "e2", "e4", "e6"], shelves)
        XCTAssertEqual(left.values.filter { $0.column == 0 }.count, 2)
    }

    func test_should_mirrorThePlaces_when_theLayoutReadsRightToLeft() {
        let ltr = plan(metrics(3), names(5), InboxShelves()), rtl = plan(metrics(3, rtl: true), names(5), InboxShelves())
        for (id, slot) in ltr { XCTAssertEqual(rtl[id]?.x ?? 0, metrics(3).width - slot.x - slot.k, accuracy: 0.01) }
    }

    // MARK: The pull

    func test_should_goThroughPastTheLine_orOnAFling_andSpringBackOtherwise() {
        let pull = SwipePull()
        pull.width = 100
        pull.drag(to: -30)
        XCTAssertFalse(pull.armed)
        XCTAssertEqual(pull.release(0), 0)
        XCTAssertEqual(pull.release(-900), -1, "a fling")
        XCTAssertEqual(pull.release(900), 0, "a fling back is none")
        pull.drag(to: -40)
        XCTAssertTrue(pull.armedStart)
        XCTAssertEqual(pull.release(0), -1)
        pull.allowEnd = false
        pull.drag(to: 60)
        XCTAssertEqual(pull.offset.value, 0, "nothing that way")
        XCTAssertEqual(pull.release(2_000), 0)
    }

    func test_should_reachItsTarget_andTakeItsSpeedAlong() {
        GlideClock.shared.driven = false
        defer { GlideClock.shared.driven = true }
        let glide = Glide(0)
        glide.go(1, Spring(Tokens.motion.expressiveDefaultSpatial))
        for _ in 0..<4 { GlideClock.shared.advance(1.0 / 60) }
        let way = glide.value, speed = glide.velocity
        XCTAssertGreaterThan(way, 0)
        XCTAssertGreaterThan(speed, 0)
        glide.go(0, Spring(Tokens.motion.expressiveDefaultSpatial))
        XCTAssertEqual(glide.velocity, speed, "taken back halfway, it goes on from there")
        for _ in 0..<240 { GlideClock.shared.advance(1.0 / 60) }
        XCTAssertEqual(glide.value, 0)
        XCTAssertFalse(glide.running)
    }

    // MARK: What a tap opens

    private func entry(_ kind: InboxKind, link: String? = nil, origin: InboxOrigin = .searched) -> InboxEntry {
        InboxEntry(id: "x", kind: kind, title: "X", artist: "A", album: nil, artworkUrl: nil, coverKey: nil, coverProfileId: nil, isrc: nil,
                   upc: nil, durationSec: nil, origin: origin, originService: nil, originProvider: nil, originId: nil, linkUrl: link,
                   dedupeKey: "x", state: .inbox, addedAt: 0, listedAt: 0, updatedAt: 0)
    }

    func test_should_openASongAsACard_andTheRestAsPages() {
        func page(_ entry: InboxEntry, matches: [String: InboxMatch] = [:], provider: String = "subsonic", picture: Bool = false) -> InboxPage? {
            InboxPage.of(InboxItem(entry: entry, matches: matches), activeId: "p1", activeProvider: provider, original: nil, picture: picture)
        }
        let found = InboxMatch(provider: "subsonic", state: .found(mediaId: "al1", title: "X", detail: nil, year: nil, trackCount: nil))
        XCTAssertNil(page(entry(.song), matches: ["p1": found]), "a single song is a card")
        XCTAssertEqual(page(entry(.album), matches: ["p1": found]), .detail(.album, provider: "subsonic", rawId: "al1"))
        XCTAssertNil(page(entry(.album)), "found nowhere yet: a card")
        XCTAssertEqual(page(entry(.image), picture: true), .picture)
        XCTAssertEqual(page(entry(.playlist, origin: .text)), .songs)
        let spotify = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"
        XCTAssertEqual(page(entry(.playlist, link: spotify), provider: "spotify"),
                       .detail(.playlist, provider: "spotify", rawId: "37i9dQZF1DXcBWIGoYBM5M"))
        XCTAssertNil(page(entry(.playlist, link: spotify)), "another account's playlist")
    }

    func test_should_addAPlaylistWhole_onlyWithEverySongFound() {
        func match(_ statuses: [InboxPlaylistTrackMatch.Status], total: Int) -> InboxPlaylistMatch {
            InboxPlaylistMatch(profileId: "p1", provider: "subsonic", checkedCount: statuses.count, totalTracks: total,
                               tracks: statuses.enumerated().map { InboxPlaylistTrackMatch(position: $0, status: $1, trackId: "subsonic:\($0)") },
                               completed: true, updatedAt: 0)
        }
        let list = entry(.playlist, origin: .text)
        func way(_ m: InboxPlaylistMatch?) -> InboxPlaylistAdd? { .of(list, provider: "subsonic", match: m, savable: true) }
        XCTAssertEqual(way(match([.matched, .picked, .removed], total: 3)), .whole)
        XCTAssertEqual(way(match([.matched, .uncertain], total: 2)), .review)
        XCTAssertEqual(way(match([.matched], total: 2)), .review, "not all looked for")
        XCTAssertEqual(way(nil), .review)
        let own = entry(.playlist, link: "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")
        XCTAssertEqual(InboxPlaylistAdd.of(own, provider: "spotify", match: nil, savable: true), .original)
        XCTAssertNil(InboxPlaylistAdd.of(own, provider: "spotify", match: nil, savable: false))
        XCTAssertNil(InboxPlaylistAdd.of(entry(.song), provider: "spotify", match: nil, savable: true))
    }

    // MARK: What the add panel sends

    private func wallPiece(_ id: String, _ kind: InboxKind = .song) -> InboxPiece {
        var e = entry(kind)
        e.id = id
        return InboxPiece(row: InboxRowUI(entry: e, accounts: []), palette: AppleMusicMapping.palette(nil, key: id))
    }

    private func take(_ stage: InboxStage, _ pieces: [InboxPiece], still: Bool = false) {
        let plan = InboxWallPlan.make(metrics(2), days: [(today, pieces.map(\.id))], today: today, shelves: stage.wall.shelves)
        stage.wall.take(plan, Dictionary(uniqueKeysWithValues: pieces.map { ($0.id, $0) }), still: still, seen: 0...2_000, stage: stage)
    }

    private func advance(_ seconds: Double) { for _ in 0..<Int(seconds * 60) { GlideClock.shared.advance(1.0 / 60) } }

    func test_should_keepAPlaceFree_untilThePanelsFlightIsThere() throws {
        GlideClock.shared.driven = false
        defer { GlideClock.shared.driven = true }
        let stage = InboxStage()
        stage.wallOrigin = CGPoint(x: 0, y: 100)
        var coming: Set<String> = ["new"]
        stage.takeLandings { coming.contains($0) }
        take(stage, [wallPiece("old")], still: true)
        take(stage, [wallPiece("new"), wallPiece("old")])
        let node = try XCTUnwrap(stage.wall["new"])
        XCTAssertTrue(node.awaited)
        XCTAssertFalse(node.live, "neither seen nor touched yet")
        XCTAssertEqual(stage.wall["old"]?.awaited, false)
        // The flight goes to the cover itself, in the square's lower corner.
        let place = try XCTUnwrap(InboxLandings.shared.place("new"))
        XCTAssertEqual(place.rect.width, 76, accuracy: 0.01)
        XCTAssertEqual(place.rect.maxX, node.slot.x + 100, accuracy: 0.01)
        XCTAssertEqual(place.rect.maxY, 100 + node.slot.y + 100, accuracy: 0.01)
        XCTAssertNil(InboxLandings.shared.place("nobody"))
        coming = []
        InboxLandings.shared.arrived("new", true)
        XCTAssertTrue(node.live)
        XCTAssertEqual(node.grown.value, 1, "whole at once")
        XCTAssertEqual(node.shape.value, 1)
        XCTAssertEqual(node.words.value, 0, "its words come in now")
        advance(3)
        XCTAssertEqual(node.words.value, 1)
    }

    func test_should_growIn_whenNothingBringsIt() throws {
        GlideClock.shared.driven = false
        defer { GlideClock.shared.driven = true }
        let stage = InboxStage()
        var coming: Set<String> = ["a", "b"]
        stage.takeLandings { coming.contains($0) }
        take(stage, [], still: true)
        take(stage, [wallPiece("a"), wallPiece("b")])
        InboxLandings.shared.arrived("a", false)
        let a = try XCTUnwrap(stage.wall["a"]), b = try XCTUnwrap(stage.wall["b"])
        XCTAssertFalse(a.awaited)
        XCTAssertEqual(a.grown.value, 0)
        // The panel went on to something else: b is simply there as well.
        coming = []
        stage.expect(nil, awaits: { coming.contains($0) }) {}
        XCTAssertFalse(b.awaited)
        advance(3)
        XCTAssertEqual([a.grown.value, b.grown.value], [1, 1])
    }

    func test_should_flyToThePlaceAsItWillBe_whileThePageGoesToItsTop() throws {
        let stage = InboxStage()
        var down: CGFloat = 300, asked = 0
        stage.wallOrigin = CGPoint(x: 0, y: 100 - down)
        stage.scrolled = { down }
        stage.takeLandings { $0 == "new" }
        take(stage, [wallPiece("new")])
        stage.expect("new", awaits: { $0 == "new" }) { asked += 1 }
        XCTAssertEqual(asked, 1)
        let first = try XCTUnwrap(InboxLandings.shared.place("new"))
        down = 120
        stage.wallOrigin.y = 100 - down
        XCTAssertEqual(InboxLandings.shared.place("new"), first, "nothing to run after")
        down = 0
        stage.wallOrigin.y = 100
        XCTAssertEqual(InboxLandings.shared.place("new"), first)
        // There, and scrolled by hand: it follows the page.
        down = 40
        stage.wallOrigin.y = 60
        XCTAssertEqual(try XCTUnwrap(InboxLandings.shared.place("new")).rect.minY, first.rect.minY - 40, accuracy: 0.01)
    }

    /// Added again, one further down goes to the top unseen: the flight goes there, not after it.
    func test_should_flyToTheTop_whileThePieceKeptBeforeIsOnItsWayThere() throws {
        GlideClock.shared.driven = false
        defer { GlideClock.shared.driven = true }
        let stage = InboxStage()
        stage.takeLandings { $0 == "e5" }
        let pieces = (0..<6).map { wallPiece("e\($0)") }
        take(stage, pieces, still: true)
        let below = try XCTUnwrap(InboxLandings.shared.place("e5"))
        take(stage, [pieces[5]] + pieces[0..<5])
        let node = try XCTUnwrap(stage.wall["e5"])
        let top = try XCTUnwrap(InboxLandings.shared.place("e5"))
        XCTAssertGreaterThan(node.y.value, node.slot.y + 50, "still on its way")
        XCTAssertLessThan(top.rect.midY, below.rect.midY - 50)
        advance(0.1)
        XCTAssertEqual(InboxLandings.shared.place("e5"), top, "nothing to run after")
        advance(3)
        XCTAssertEqual(node.y.value, node.slot.y, accuracy: 0.5)
        XCTAssertEqual(InboxLandings.shared.place("e5"), top)
    }

    // MARK: Leaving, and Undo

    /// Undo's time, passed by hand.
    @MainActor
    private final class Time {
        private var waits: [CheckedContinuation<Void, Never>] = []
        func sleep() async { await withCheckedContinuation { waits.append($0) } }
        func pass() async {
            for _ in 0..<2 {
                await InboxWallTests.settle()
                let all = waits
                waits = []
                all.forEach { $0.resume() }
            }
            await InboxWallTests.settle()
        }
    }

    private static func settle() async { for _ in 0..<40 { await Task.yield() } }

    @MainActor
    private struct Bench {
        var store: InboxStore
        var leavings: InboxLeavings
        var time = Time()
        var defaults: UserDefaults
        var file: URL
        var writes: () -> [String]
        var said: () -> [String]
    }

    private final class Box { var writes: [String] = []; var said: [String] = [] }

    private func bench(unlimited: Bool = false, fails: Bool = false) -> Bench {
        let suite = "inbox-wall-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("\(suite).json")
        addTeardownBlock {
            UserDefaults().removePersistentDomain(forName: suite)
            try? FileManager.default.removeItem(at: file)
        }
        let store = InboxStore(fileURL: file, entitlement: InboxEntitlement(defaults: defaults, mode: unlimited ? .unlimited : .cap10))
        store.clock = { [unowned self] in clock += 1_000; return clock }
        store.newId = { [unowned self] in ids += 1; return "e\(ids)" }
        let coordinator = InboxCoordinator(store: store)
        coordinator.accounts = { [InboxAccount(id: "p1", provider: "subsonic", name: "Server")] }
        coordinator.activeId = { "p1" }
        let box = Box()
        coordinator.write = { _, _, _, id in
            if fails { throw InboxWriteError(message: "no") }
            box.writes.append(id)
        }
        let leavings = InboxLeavings(store: store, coordinator: coordinator, defaults: defaults)
        let time = Time()
        leavings.sleep = { _ in
            await time.sleep()
            try Task.checkCancellation()
        }
        leavings.notify = { box.said.append($0) }
        leavings.sweep = {}
        return Bench(store: store, leavings: leavings, time: time, defaults: defaults, file: file, writes: { box.writes }, said: { box.said })
    }

    /// What is written down of a leaving is forgotten once the list is on disk.
    private func written(_ bench: Bench) async {
        await Self.settle()
        await bench.store.written()
        await Self.settle()
    }

    private func keep(_ title: String, in bench: Bench) -> InboxPiece {
        let id = bench.store.add(InboxDraft(kind: .song, title: title, artist: "A", origin: .searched)).entryId
        bench.store.mutate {
            $0.matches[id] = ["p1": InboxMatch(provider: "subsonic", state: .found(mediaId: "s-\(title)", title: title, detail: nil, year: nil, trackCount: nil))]
        }
        return piece(id, bench)
    }

    private func piece(_ id: String, _ bench: Bench) -> InboxPiece {
        let rows = InboxRowUI.rows(bench.store.items, accounts: [InboxAccount(id: "p1", provider: "subsonic", name: "Server")], activeId: "p1",
                                   searching: [])
        return InboxPiece.all(rows, store: bench.store, library: AppModel.shared.store, activeId: "p1", activeProvider: "subsonic", unsavable: [])
            .first { $0.id == id }!
    }

    private func listed(_ bench: Bench) -> [String] { bench.store.items.map(\.entry.title) }

    func test_should_writeAnAdd_onlyOnceUndoHasHadItsTime() async {
        let b = bench()
        b.leavings.add(keep("A", in: b), provider: "subsonic")
        XCTAssertEqual(listed(b), [], "out of the list at once")
        XCTAssertEqual(b.leavings.undo?.way, .added)
        await Self.settle()
        XCTAssertEqual(b.writes(), [])
        await b.time.pass()
        XCTAssertEqual(b.writes(), ["s-A"])
        XCTAssertNil(b.leavings.undo)
        await written(b)
        XCTAssertNil(b.defaults.stringArray(forKey: InboxLeavings.addsKey))
    }

    func test_should_neverTouchTheAccount_when_anAddIsTakenBack() async {
        let b = bench()
        b.leavings.add(keep("A", in: b), provider: "subsonic")
        b.leavings.take(b.leavings.undo!)
        XCTAssertEqual(listed(b), ["A"])
        await b.time.pass()
        XCTAssertEqual(b.writes(), [])
        XCTAssertEqual(listed(b), ["A"])
    }

    func test_should_comeBack_andSayIt_when_theWriteFails() async {
        let b = bench(fails: true)
        b.leavings.add(keep("A", in: b), provider: "subsonic")
        await b.time.pass()
        XCTAssertEqual(listed(b), ["A"])
        XCTAssertEqual(b.said(), [InboxCopy.addFailed])
    }

    func test_should_endTheOneBefore_when_theNextLeaves() async {
        let b = bench()
        let first = keep("A", in: b), second = keep("B", in: b)
        b.leavings.add(first, provider: "subsonic")
        let old = b.leavings.undo!
        b.leavings.archive(second)
        await Self.settle()
        XCTAssertEqual(b.writes(), ["s-A"], "written now")
        XCTAssertEqual(b.leavings.undo?.way, .archived)
        b.leavings.take(old)
        XCTAssertEqual(listed(b), [], "its time is over")
        b.leavings.take(b.leavings.undo!)
        XCTAssertEqual(listed(b), ["B"])
    }

    /// Background time, given by hand.
    private final class Awake {
        var given: [Int] = [], back: [Int] = []
        var takeBack: [@MainActor @Sendable () -> Void] = []
        @MainActor func make() -> InboxAwake {
            InboxAwake(ask: { expired in
                self.given.append(self.given.count + 1)
                self.takeBack.append(expired)
                return UIBackgroundTaskIdentifier(rawValue: self.given.count)
            }, giveBack: { self.back.append($0.rawValue) })
        }
    }

    func test_should_giveBackgroundTimeBack_once() {
        let awake = Awake()
        let time = awake.make()
        awake.takeBack[0]()
        XCTAssertEqual(awake.back, [1], "the system wants it back")
        time.end()
        XCTAssertEqual(awake.back, [1], "done after that: not twice")
        awake.make().end()
        awake.takeBack[1]()
        XCTAssertEqual(awake.back, [1, 2])
    }

    func test_should_stayAwakeForEachWrite_alsoWhenTheNextLeaves() async {
        let b = bench()
        let awake = Awake()
        b.leavings.stayAwake = awake.make
        let write = Time()
        b.leavings.saveOriginal = { _, _ in await write.sleep() }
        var list = entry(.playlist, link: "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")
        list.id = "list"
        b.store.mutate { [list] in $0.entries["list"] = list }
        let first = InboxPiece(row: InboxRowUI(entry: list, accounts: []), palette: AppleMusicMapping.palette(nil, key: "x"), playlistAdd: .original)
        let second = keep("B", in: b)
        b.leavings.add(first, provider: "spotify")
        b.leavings.archive(second)
        await Self.settle()
        XCTAssertEqual(awake.given, [1, 2], "each its own")
        XCTAssertEqual(awake.back, [], "the first is still being written")
        await write.pass()
        await written(b)
        XCTAssertEqual(awake.back, [1])
        b.leavings.take(b.leavings.undo!)
        XCTAssertEqual(awake.back, [1, 2], "taken back: nothing left to do")
        await b.time.pass()
        XCTAssertEqual(awake.back, [1, 2])
    }

    func test_should_checkItsSongs_andAddNothing_when_aPictureIsPulledToTheStart() {
        let b = bench()
        let id = b.store.keepImages([InboxNewPicture(hash: "h") { id in
            InboxImage(entryId: id, fileName: "h.png", mimeType: "image/png", width: 400, height: 800, sizeBytes: 1, contentHash: "h",
                       screenshot: true, appName: nil, textState: .read, text: "", readAt: 1, songsState: .checked, songs: [], checkedAt: 1)
        }], origin: .picked, appName: nil, copyExists: { _ in true }).result.entryId
        let picture = piece(id, b)
        XCTAssertTrue(picture.checksSongs)
        XCTAssertTrue(picture.addable, "the pull does something")
        XCTAssertFalse(picture.canAddHere, "but nothing goes into the Library")
        XCTAssertEqual(picture.page, .picture, "its page opens")
        let song = keep("A", in: b)
        XCTAssertFalse(song.checksSongs)
        XCTAssertTrue(song.addable)
    }

    func test_should_keepEverythingOfADeletedOne_untilItsTimeIsOver() async {
        let b = bench(unlimited: true)
        let gone = keep("A", in: b)
        b.leavings.delete(gone)
        XCTAssertEqual(listed(b), [])
        XCTAssertTrue(b.store.archived.isEmpty, "not in the archive either")
        XCTAssertNotNil(b.store.matches(gone.id)["p1"])
        b.leavings.take(b.leavings.undo!)
        XCTAssertEqual(listed(b), ["A"])
        XCTAssertTrue(piece(gone.id, b).canAddHere, "with what was found for it")
        b.leavings.delete(piece(gone.id, b))
        await b.time.pass()
        XCTAssertNil(b.store.entry(gone.id))
        XCTAssertTrue(b.store.matches(gone.id).isEmpty)
        await written(b)
        XCTAssertNil(b.defaults.stringArray(forKey: InboxLeavings.deletesKey))
    }

    func test_should_finishADelete_andBringBackAnUnwrittenAdd_when_yoinWentInBetween() async {
        let b = bench()
        let added = keep("A", in: b), other = keep("C", in: b)
        b.leavings.add(added, provider: "subsonic")
        // The app goes: a new one reads what was written down.
        func relaunch() -> (InboxStore, InboxLeavings) {
            let store = InboxStore(fileURL: b.file, entitlement: InboxEntitlement(defaults: b.defaults, mode: .cap10))
            let coordinator = InboxCoordinator(store: store)
            let leavings = InboxLeavings(store: store, coordinator: coordinator, defaults: b.defaults)
            return (store, leavings)
        }
        await b.store.written()
        let (again, _) = relaunch()
        XCTAssertEqual(Set(again.items.map(\.entry.title)), ["A", "C"], "never lost, never half added")
        await again.written()
        b.leavings.take(b.leavings.undo!)
        b.leavings.delete(other)
        await b.store.written()
        let (last, _) = relaunch()
        XCTAssertEqual(last.items.map(\.entry.title), ["A"])
        XCTAssertNil(last.entry(other.id))
    }
}
