import AVFoundation
import XCTest
import YoinShared
@testable import Yoin

/// The Inbox's rules (Android #472 / #473): InboxRepositoryTest, InboxCoordinatorTest, InboxReleaseModeTest,
/// InboxRowsTest and MusicBrainzBarcodeClientTest, ported where they apply.
@MainActor
final class InboxTests: XCTestCase {
    private var clock: Int64 = 1_000_000
    private var ids = 0

    private func draft(_ title: String, artist: String = "Artist", kind: InboxKind = .song,
                       origin: InboxOrigin = .searched) -> InboxDraft {
        InboxDraft(kind: kind, title: title, artist: artist, origin: origin)
    }

    private func makeStore(unlimited: Bool = false) -> InboxStore {
        let defaults = UserDefaults(suiteName: "inbox-tests-\(UUID().uuidString)")!
        let store = InboxStore(fileURL: nil,
                               entitlement: InboxEntitlement(defaults: defaults, mode: unlimited ? .unlimited : .cap10))
        store.clock = { [unowned self] in clock += 1_000; return clock }
        store.newId = { [unowned self] in ids += 1; return "e\(ids)" }
        return store
    }

    private func titles(_ store: InboxStore) -> [String] { store.items.map(\.entry.title) }

    // MARK: Repository

    func test_should_listNewestFirst_when_entriesAreAdded() {
        let store = makeStore()
        ["A", "B", "C"].forEach { store.add(draft($0)) }
        XCTAssertEqual(titles(store), ["C", "B", "A"])
    }

    func test_should_evictTheOldestSilently_when_theEleventhIsAdded() {
        let store = makeStore()
        (1...10).forEach { store.add(draft("S\($0)")) }
        XCTAssertTrue(store.full)
        let result = store.add(draft("S11"))
        XCTAssertEqual(store.items.count, 10)
        XCTAssertEqual(titles(store).first, "S11")
        XCTAssertFalse(titles(store).contains("S1"))
        XCTAssertEqual(result.evicted.map(\.title), ["S1"])
        XCTAssertEqual(store.book.entries[result.evicted[0].id]?.state, .evicted, "kept for 回响, out of the list")
    }

    func test_should_keepRolling_when_manyMoreAreAdded() {
        let store = makeStore()
        (1...25).forEach { store.add(draft("S\($0)")) }
        XCTAssertEqual(titles(store), (16...25).reversed().map { "S\($0)" })
    }

    func test_should_countAnAlbumAsOneEntry_when_full() {
        let store = makeStore()
        (1...9).forEach { store.add(draft("S\($0)")) }
        store.add(draft("Album", kind: .album))
        XCTAssertEqual(store.load, 10)
        XCTAssertTrue(store.full)
    }

    func test_should_bringToTopInsteadOfDuplicating_when_theSameItemIsAddedTwice() {
        let store = makeStore()
        let first = store.add(draft("Café  Song", artist: "Ｂand"))
        store.add(draft("Other"))
        let again = store.add(draft("cafe song", artist: "band", origin: .link))
        XCTAssertFalse(again.created)
        XCTAssertEqual(again.entryId, first.entryId)
        XCTAssertEqual(store.items.count, 2)
        XCTAssertEqual(store.items.first?.entry.id, first.entryId)
        XCTAssertEqual(store.items.first?.entry.origin, .link)
        XCTAssertEqual(store.items.first?.entry.addedAt, store.entry(first.entryId)?.addedAt, "first found stays")
    }

    func test_should_notEvict_when_aFullInboxReAddsOneOfItsOwn() {
        let store = makeStore()
        (1...10).forEach { store.add(draft("S\($0)")) }
        let result = store.add(draft("S1"))
        XCTAssertTrue(result.evicted.isEmpty)
        XCTAssertEqual(store.items.count, 10)
        XCTAssertEqual(titles(store).first, "S1")
    }

    func test_should_treatSongAndAlbumOfTheSameNameApart() {
        let store = makeStore()
        store.add(draft("Same"))
        store.add(draft("Same", kind: .album))
        XCTAssertEqual(store.items.count, 2)
    }

    func test_should_leaveTheList_when_markedInLibrary_and_comeBack_when_restored() {
        let store = makeStore()
        let r = store.add(draft("A"))
        store.markInLibrary(r.entryId)
        XCTAssertTrue(store.items.isEmpty)
        store.restore(r.entryId)
        XCTAssertEqual(titles(store), ["A"])
    }

    func test_should_relistAnEntryThatWentToTheLibrary_when_addedAgain() {
        let store = makeStore()
        let r = store.add(draft("A"))
        store.markInLibrary(r.entryId)
        let again = store.add(draft("A"))
        XCTAssertEqual(again.entryId, r.entryId)
        XCTAssertEqual(titles(store), ["A"])
    }

    func test_should_undoAnAdd_andBringBackWhatItPushedOff() {
        let store = makeStore()
        (1...10).forEach { store.add(draft("S\($0)")) }
        let r = store.add(draft("S11"))
        store.undo(r)
        XCTAssertEqual(titles(store), (1...10).reversed().map { "S\($0)" })
        XCTAssertNil(store.entry(r.entryId))
    }

    func test_should_undoAReAdd_byPuttingItBackWhereItWas() {
        let store = makeStore()
        store.add(draft("A"))
        store.add(draft("B"))
        let r = store.add(draft("A"))
        XCTAssertEqual(titles(store), ["A", "B"])
        store.undo(r)
        XCTAssertEqual(titles(store), ["B", "A"])
    }

    func test_should_neverEvict_when_unlimited() {
        let store = makeStore(unlimited: true)
        (1...25).forEach { store.add(draft("S\($0)")) }
        XCTAssertEqual(store.items.count, 25)
        XCTAssertNil(store.limit)
        XCTAssertFalse(store.full)
    }

    func test_should_keepMatchesPerAccount_withTheEntry() {
        let store = makeStore()
        let known = InboxKnownMatch(profileId: "p1", match: InboxMatch(provider: "spotify", state: .found(
            mediaId: "x", title: "A", detail: "Album")))
        var d = draft("A")
        d.known = known
        let r = store.add(d)
        store.saveMatch(r.entryId, profileId: "p2", InboxMatch(provider: "subsonic", state: .notFound))
        XCTAssertEqual(store.matches(r.entryId)["p1"], known.match)
        XCTAssertEqual(store.matches(r.entryId)["p2"]?.state, .notFound)
        store.forgetProfiles(except: ["p1"])
        XCTAssertEqual(Array(store.matches(r.entryId).keys), ["p1"])
    }

    func test_should_findEarlierYearsFinds_onTheSameMonthDay() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        func ms(_ y: Int, _ m: Int, _ d: Int) -> Int64 {
            Int64(calendar.date(from: DateComponents(year: y, month: m, day: d, hour: 12))!.timeIntervalSince1970 * 1000)
        }
        let store = makeStore()
        clock = ms(2024, 2, 29) - 1_000
        store.add(draft("Leap"))
        clock = ms(2025, 12, 7) - 1_000
        store.add(draft("Last year"))
        clock = ms(2023, 12, 7) - 1_000
        store.add(draft("Three years"))
        let finds = store.findsOn(calendar.date(from: DateComponents(year: 2026, month: 12, day: 7))!, calendar: calendar)
        XCTAssertEqual(finds.map(\.entry.title), ["Last year", "Three years"])
        XCTAssertEqual(finds.map(\.yearsAgo), [1, 3])
        let feb = store.findsOn(calendar.date(from: DateComponents(year: 2025, month: 2, day: 28))!, calendar: calendar)
        XCTAssertEqual(feb.map(\.entry.title), ["Leap"], "a Feb 29 find shows on a common year's Feb 28")
    }

    func test_should_foldTitlesForDedupe() {
        XCTAssertEqual(InboxDedupe.key(.song, "  Beyoncé   Song ", "ＡＢＣ"), InboxDedupe.key(.song, "beyonce song", "abc"))
        XCTAssertNotEqual(InboxDedupe.key(.song, "A", "B"), InboxDedupe.key(.album, "A", "B"))
        XCTAssertTrue(InboxDedupe.matches("cafe night", "Café", "The Night"))
        XCTAssertFalse(InboxDedupe.matches("   ", "Anything"))
    }

    // MARK: Archive

    func test_should_dropTheEntryForGood_when_archivedOnTheFreeInbox() throws {
        let store = makeStore()
        let r = store.add(draft("A"))
        let archived = try XCTUnwrap(store.archive(r.entryId))
        XCTAssertFalse(archived.kept)
        XCTAssertTrue(store.items.isEmpty)
        XCTAssertTrue(store.archived.isEmpty)
        XCTAssertEqual(store.entry(r.entryId)?.state, .discarded)
        XCTAssertTrue(store.searchArchived("A").isEmpty)
    }

    func test_should_keepTheEntryUnderArchived_when_archivedOnTheUnlimitedInbox() throws {
        let store = makeStore(unlimited: true)
        let r = store.add(draft("Night Drive"))
        let archived = try XCTUnwrap(store.archive(r.entryId))
        XCTAssertTrue(archived.kept)
        XCTAssertEqual(store.archived.map(\.title), ["Night Drive"])
        XCTAssertEqual(store.searchArchived("night").map(\.title), ["Night Drive"])
    }

    func test_should_putItBackWhereItWas_when_anArchiveIsUndone() throws {
        let store = makeStore()
        ["A", "B", "C"].forEach { store.add(draft($0)) }
        let b = try XCTUnwrap(store.items.first { $0.entry.title == "B" })
        let result = try XCTUnwrap(store.archive(b.entry.id))
        store.undoArchive(result)
        XCTAssertEqual(titles(store), ["C", "B", "A"])
    }

    /// Rebecca's review of #497: the free Inbox's archive drops the entry's matches; Undo brings them back with it.
    func test_should_restoreTheMatches_when_aFreeInboxArchiveIsUndone() throws {
        let store = makeStore()
        var d = draft("A")
        let found = InboxMatch(provider: "spotify", state: .found(mediaId: "x", title: "A", detail: "Album"))
        d.known = InboxKnownMatch(profileId: "p1", match: found)
        let r = store.add(d)
        store.saveMatch(r.entryId, profileId: "p2", InboxMatch(provider: "subsonic", state: .notFound))

        let archived = try XCTUnwrap(store.archive(r.entryId))
        XCTAssertFalse(archived.kept)
        XCTAssertTrue(store.matches(r.entryId).isEmpty, "the free Inbox keeps no matches for what it let go")
        XCTAssertEqual(archived.previousMatches.count, 2)

        store.undoArchive(archived)
        XCTAssertEqual(titles(store), ["A"])
        XCTAssertEqual(store.matches(r.entryId)["p1"], found)
        XCTAssertEqual(store.matches(r.entryId)["p2"]?.state, .notFound)
        XCTAssertEqual(store.items.first?.matches.count, 2, "the row shows its account lines again")
    }

    func test_should_keepTheMatches_when_anUnlimitedInboxArchiveIsUndone() throws {
        let store = makeStore(unlimited: true)
        var d = draft("A")
        let found = InboxMatch(provider: "spotify", state: .found(mediaId: "x", title: "A", detail: "Album"))
        d.known = InboxKnownMatch(profileId: "p1", match: found)
        let r = store.add(d)
        let archived = try XCTUnwrap(store.archive(r.entryId))
        XCTAssertEqual(store.matches(r.entryId)["p1"], found, "kept under 已归档 with its matches")
        store.undoArchive(archived)
        XCTAssertEqual(store.matches(r.entryId)["p1"], found)
    }

    func test_should_comeBackOnTop_when_unarchived() throws {
        let store = makeStore(unlimited: true)
        ["A", "B"].forEach { store.add(draft($0)) }
        let a = try XCTUnwrap(store.items.last)
        _ = store.archive(a.entry.id)
        store.unarchive(a.entry.id)
        XCTAssertEqual(titles(store), ["A", "B"])
    }

    func test_should_freeAPlace_when_archivingFromAFullInbox() {
        let store = makeStore()
        (1...10).forEach { store.add(draft("S\($0)")) }
        _ = store.archive(store.items[0].entry.id)
        XCTAssertFalse(store.full)
        let r = store.add(draft("New"))
        XCTAssertTrue(r.evicted.isEmpty)
    }

    func test_should_notArchive_whatIsNotListed() {
        let store = makeStore()
        let r = store.add(draft("A"))
        store.markInLibrary(r.entryId)
        XCTAssertNil(store.archive(r.entryId))
        XCTAssertNil(store.archive("missing"))
    }

    func test_should_keepTheBookAcrossLaunches_when_writtenToItsFile() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("inbox-\(UUID().uuidString).json")
        defer { try? FileManager.default.removeItem(at: url) }
        let defaults = UserDefaults(suiteName: "inbox-tests-\(UUID().uuidString)")!
        let a = InboxStore(fileURL: url, entitlement: InboxEntitlement(defaults: defaults))
        a.add(draft("Kept"))
        let b = InboxStore(fileURL: url, entitlement: InboxEntitlement(defaults: defaults))
        XCTAssertEqual(b.items.map(\.entry.title), ["Kept"])
    }

    // MARK: Release mode (#473)

    func test_should_shipCap10_withoutPurchase_byDefault() {
        XCTAssertEqual(InboxRelease.mode, .cap10)
        XCTAssertFalse(InboxRelease.showsPurchase)
        XCTAssertEqual(InboxCapacity.freeLimit, 10)
        XCTAssertTrue(InboxFeatures.recognitionEnabled, "ShazamKit is native on iOS (#488)")
    }

    func test_should_letTheDebugSwitchFlipEitherMode_onlyInADebugBuild() {
        let defaults = UserDefaults(suiteName: "inbox-tests-\(UUID().uuidString)")!
        var e = InboxEntitlement(defaults: defaults, mode: .cap10)
        XCTAssertFalse(e.unlimited)
        e.setDebugUnlimited(true)
        XCTAssertEqual(e.unlimited, e.debug)
        e.debug = false
        XCTAssertFalse(e.unlimited, "a release build reads the mode alone")
        let u = InboxEntitlement(defaults: UserDefaults(suiteName: "inbox-tests-\(UUID().uuidString)")!, mode: .unlimited)
        XCTAssertTrue(u.unlimited)
    }

    // MARK: Coordinator

    private struct Unreachable: Error {}

    private func coordinator(_ store: InboxStore, active: String = "p1",
                             find: @escaping @MainActor (InboxEntry, InboxAccount) async throws -> InboxFound? = { _, a in
                                 InboxFound(match: InboxMatch(provider: a.provider, state: .found(mediaId: "m", title: "T", detail: nil)))
                             },
                             write: @escaping @MainActor (String, InboxKind, String, String) async throws -> Void = { _, _, _, _ in })
        -> InboxCoordinator {
        let c = InboxCoordinator(store: store)
        c.accounts = { [InboxAccount(id: "p1", provider: "subsonic", name: "Server"),
                        InboxAccount(id: "p2", provider: "spotify", name: "Spotify")] }
        c.activeId = { active }
        c.find = find
        c.write = write
        return c
    }

    private func settle(_ c: InboxCoordinator) async {
        for _ in 0..<50 where !c.searching.isEmpty { try? await Task.sleep(for: .milliseconds(10)) }
    }

    func test_should_findTheNewEntryInEveryAccount_when_added() async {
        let store = makeStore()
        let c = coordinator(store, find: { _, a in
            a.id == "p1" ? InboxFound(match: InboxMatch(provider: a.provider, state: .found(mediaId: "s1", title: "A", detail: "Al")),
                                      artworkUrl: "https://example.com/a.jpg")
                : nil
        })
        let r = c.add(draft("A"))
        XCTAssertEqual(c.searching.count, 2)
        await settle(c)
        XCTAssertEqual(store.matches(r.entryId)["p1"]?.found?.mediaId, "s1")
        XCTAssertEqual(store.matches(r.entryId)["p2"]?.state, .notFound, "no catalog reads as not found")
        XCTAssertEqual(store.entry(r.entryId)?.artworkUrl, "https://example.com/a.jpg")
    }

    func test_should_sayNotFound_when_theServiceCannotBeReached() async {
        let store = makeStore()
        let c = coordinator(store, find: { _, _ in throw Unreachable() })
        let r = c.add(draft("A"))
        await settle(c)
        XCTAssertEqual(store.matches(r.entryId)["p1"]?.state, .notFound)
    }

    func test_should_removeTheEntry_when_addedToTheLibraryOfTheAccountInUse() async {
        let store = makeStore()
        var wrote: [String] = []
        let c = coordinator(store, write: { p, _, _, id in wrote.append("\(p):\(id)") })
        let r = c.add(draft("A"))
        await settle(c)
        let result = await c.addToLibrary(r.entryId)
        XCTAssertNoThrow(try result.get())
        XCTAssertEqual(wrote, ["p1:m"])
        XCTAssertTrue(store.items.isEmpty)
        XCTAssertEqual(store.entry(r.entryId)?.state, .library)
        XCTAssertEqual(store.matches(r.entryId)["p1"]?.found?.inLibrary, true)
    }

    func test_should_comeBack_when_theLibraryWriteFails() async {
        let store = makeStore()
        let c = coordinator(store, write: { _, _, _, _ in throw Unreachable() })
        let r = c.add(draft("A"))
        await settle(c)
        let result = await c.addToLibrary(r.entryId)
        if case .success = result { XCTFail("the write failed") }
        XCTAssertEqual(titles(store), ["A"])
        XCTAssertTrue(c.adding.isEmpty)
    }

    func test_should_keepTheEntry_when_addedInAnotherAccount() async {
        let store = makeStore()
        let c = coordinator(store)
        let r = c.add(draft("A"))
        await settle(c)
        _ = await c.addToLibrary(r.entryId, profileId: "p2")
        XCTAssertEqual(titles(store), ["A"])
        XCTAssertEqual(store.matches(r.entryId)["p2"]?.found?.inLibrary, true)
        XCTAssertEqual(store.matches(r.entryId)["p1"]?.found?.inLibrary, false)
    }

    func test_should_refuse_when_theAccountInUseHasNoMatch() async {
        let store = makeStore()
        let c = coordinator(store, find: { _, a in InboxFound(match: InboxMatch(provider: a.provider, state: .notFound)) })
        let r = c.add(draft("A"))
        await settle(c)
        let result = await c.addToLibrary(r.entryId)
        if case .success = result { XCTFail("nothing to add") }
        XCTAssertEqual(titles(store), ["A"])
    }

    func test_should_searchAgain_when_aNotFoundLineIsTapped() async {
        let store = makeStore()
        var answers = 0
        let c = coordinator(store, find: { _, a in
            answers += 1
            return InboxFound(match: InboxMatch(provider: a.provider, state: answers > 2
                ? .found(mediaId: "late", title: "A", detail: nil) : .notFound))
        })
        let r = c.add(draft("A"))
        await settle(c)
        c.research(r.entryId, profileId: "p1")
        await settle(c)
        XCTAssertEqual(store.matches(r.entryId)["p1"]?.found?.mediaId, "late")
    }

    func test_should_favoriteSongs_and_saveAlbums_byWhatTheServiceCanDo() {
        XCTAssertEqual(InboxLibraryRoute.of(.song, provider: SpotifyMapping.provider), .favorite)
        XCTAssertEqual(InboxLibraryRoute.of(.song, provider: MediaRef.companion.PROVIDER_SUBSONIC), .favorite)
        XCTAssertEqual(InboxLibraryRoute.of(.song, provider: AppleMusicMapping.provider), .addToLibrary)
        XCTAssertEqual(InboxLibraryRoute.of(.album, provider: SpotifyMapping.provider), .saveAlbum)
        XCTAssertEqual(InboxLibraryRoute.of(.album, provider: MediaRef.companion.PROVIDER_SUBSONIC), .favorite)
        XCTAssertEqual(InboxLibraryRoute.of(.album, provider: AppleMusicMapping.provider), .addAlbumTracks)
        XCTAssertEqual(InboxLibraryRoute.of(.song, provider: "mock"), .unsupported)
    }

    func test_should_stopAtTheFirstSongThatFails_when_addingAnAlbumSongBySong() async {
        var sent: [Int] = []
        do {
            try await inboxAddEveryTrack([1, 2, 3]) { n in
                sent.append(n)
                if n == 1 { throw Unreachable() }
            }
            XCTFail("the first song failed")
        } catch {}
        XCTAssertEqual(sent, [1])
        do {
            try await inboxAddEveryTrack([Int]()) { _ in }
            XCTFail("an album with no songs fails")
        } catch {}
    }

    // MARK: Rows

    func test_should_putTheAccountInUseFirst_and_readUnansweredAccountsAsSearching() {
        let store = makeStore()
        var d = draft("A")
        d.known = InboxKnownMatch(profileId: "p2", match: InboxMatch(provider: "spotify", state: .found(
            mediaId: "x", title: "A", detail: "Al")))
        store.add(d)
        let accounts = [InboxAccount(id: "p1", provider: "subsonic", name: "S"),
                        InboxAccount(id: "p2", provider: "spotify", name: "Sp")]
        let rows = InboxRowUI.rows(store.items, accounts: accounts, activeId: "p2", searching: [])
        XCTAssertEqual(rows[0].accounts.map(\.profileId), ["p2", "p1"])
        XCTAssertEqual(rows[0].accounts[1].state, .searching)
        XCTAssertTrue(rows[0].canAddHere)
        let busy = InboxRowUI.rows(store.items, accounts: accounts, activeId: "p2",
                                   searching: [InboxSearchKey(entryId: rows[0].id, profileId: "p2")])
        XCTAssertEqual(busy[0].accounts[0].state, .searching)
        XCTAssertFalse(busy[0].canAddHere)
    }

    func test_should_offerNoAdd_when_theAccountInUseHasNoMatch() {
        let store = makeStore()
        let r = store.add(draft("A"))
        store.saveMatch(r.entryId, profileId: "p1", InboxMatch(provider: "subsonic", state: .notFound))
        let rows = InboxRowUI.rows(store.items, accounts: [InboxAccount(id: "p1", provider: "subsonic", name: "S")],
                                   activeId: "p1", searching: [])
        XCTAssertFalse(rows[0].canAddHere)
    }

    func test_should_writeTheFoundLine_asAndroidDoes() {
        XCTAssertEqual(InboxRowUI.foundLine(title: "Song", detail: "Album", year: nil, trackCount: nil), "Song · Album")
        XCTAssertTrue(InboxRowUI.foundLine(title: "LP", detail: "Artist", year: 2020, trackCount: 9).hasPrefix("LP · 2020 · 9"))
        XCTAssertEqual(InboxRowUI.foundLine(title: "LP", detail: nil, year: 2020, trackCount: nil), "LP · 2020")
    }

    func test_should_sayTheAge_inMinutesHoursDaysAndWeeks() {
        XCTAssertNotEqual(InboxCopy.age(minutes: 0), InboxCopy.age(minutes: 120))
        XCTAssertEqual(InboxCopy.age(minutes: 0), InboxCopy.age(minutes: 1), "never 0 minutes")
        XCTAssertEqual(InboxCopy.age(minutes: 60 * 30), InboxCopy.age(minutes: 60 * 47), "yesterday")
        XCTAssertTrue(InboxCopy.age(minutes: 60 * 24 * 14).contains("2"))
    }

    func test_should_layTwoLanesOnAPhone_andLanesOfAtLeast210_when_theWindowIsWide() {
        XCTAssertEqual(InboxPane.lanes(width: 402), 2)
        XCTAssertEqual(InboxPane.lanes(width: 800), 3)
        XCTAssertEqual(InboxPane.lanes(width: 1366), 6)
    }

    // MARK: "+" sheet barcode

    func test_should_parseTheFirstTitledRelease_when_musicBrainzAnswers() throws {
        let json = """
        {"releases":[{"title":""},{"id":"abc-123","title":" OK Computer ","date":"1997-05-21","track-count":12,
        "artist-credit":[{"name":"Radiohead","joinphrase":" & "},{"name":"Friend"}]}]}
        """
        let r = try XCTUnwrap(MusicBrainzBarcodeClient.parse(Data(json.utf8)))
        XCTAssertEqual(r.title, "OK Computer")
        XCTAssertEqual(r.artist, "Radiohead & Friend")
        XCTAssertEqual(r.year, 1997)
        XCTAssertEqual(r.trackCount, 12)
        XCTAssertEqual(r.coverUrl, "https://coverartarchive.org/release/abc-123/front-500")
        XCTAssertNil(MusicBrainzBarcodeClient.parse(Data(#"{"releases":[]}"#.utf8)))
    }

    func test_should_offerTheSameCodeAgain_when_theLookUpCouldNotConnect() async throws {
        final class Net: @unchecked Sendable { var down = true; var asked: [String] = [] }
        let net = Net()
        let sheet = InboxSheetModel(lookup: { code in
            net.asked.append(code)
            if net.down { throw URLError(.notConnectedToInternet) }
            return BarcodeRelease(title: "OK Computer", artist: "Radiohead", year: 1997, trackCount: 12, coverUrl: nil)
        })
        func settle() async { for _ in 0..<200 { if case .looking = sheet.barcode { try? await Task.sleep(for: .milliseconds(5)) } } }
        sheet.onBarcode("0724385522925")
        await settle()
        XCTAssertEqual(sheet.barcode, .failed("0724385522925"), "not reached is no \"no album\"")
        net.down = false
        sheet.retryBarcode()
        await settle()
        guard case .found(_, let hit) = sheet.barcode else { return XCTFail("\(sheet.barcode)") }
        XCTAssertEqual(hit.title, "OK Computer")
        XCTAssertEqual(net.asked, ["0724385522925", "0724385522925"])
    }

    func test_should_takeOnlyBarcodeDigits() {
        XCTAssertEqual(MusicBrainzBarcodeClient.normalize("0 724385 522925"), "0724385522925")
        XCTAssertNil(MusicBrainzBarcodeClient.normalize("1234"))
        XCTAssertNil(MusicBrainzBarcodeClient.normalize("123456789012345"))
    }

    func test_should_keepAScannedAlbum_asAScannedEntry() {
        let hit = InboxSheetModel.barcodeHit("0724385522925", BarcodeRelease(title: "OK Computer", artist: "Radiohead",
                                                                             year: 1997, trackCount: 12, coverUrl: nil))
        XCTAssertEqual(hit.draft.kind, .album)
        XCTAssertEqual(hit.draft.origin, .scanned)
        XCTAssertEqual(hit.draft.upc, "0724385522925")
    }

    /// Rebecca's review of #497: the scanner only where the camera works, read again as access changes, the digits
    /// field otherwise; its button says what it does.
    func test_should_offerTheScanner_onlyWhereTheCameraWorks() {
        XCTAssertEqual(InboxCameraGate.state(supported: false, status: .authorized, available: true), .digits)
        XCTAssertEqual(InboxCameraGate.state(supported: true, status: .authorized, available: true), .scanner)
        XCTAssertEqual(InboxCameraGate.state(supported: true, status: .authorized, available: false), .digits)
        XCTAssertEqual(InboxCameraGate.state(supported: true, status: .notDetermined, available: false), .asking)
        XCTAssertEqual(InboxCameraGate.state(supported: true, status: .denied, available: false), .digits)
        XCTAssertEqual(InboxCameraGate.state(supported: true, status: .restricted, available: true), .digits)
    }

    func test_should_fallBackToDigits_when_theCameraIsDenied_andComeBack_whenAllowedLater() async {
        var status = AVAuthorizationStatus.notDetermined
        var asked = 0
        var answer = AVAuthorizationStatus.denied
        let gate = InboxCameraGate(supported: { true }, available: { status == .authorized },
                                   status: { status },
                                   requestAccess: { asked += 1; status = answer; return answer == .authorized })
        XCTAssertEqual(gate.now, .asking)
        let notAsked = await gate.check(ask: false)
        XCTAssertEqual(notAsked, .digits, "undecided and not asked: the digits, never a scanner that can't start")
        XCTAssertEqual(asked, 0)

        // Asked when the barcode pane opens; the user says no.
        let denied = await gate.check(ask: true)
        XCTAssertEqual(denied, .digits)
        XCTAssertEqual(asked, 1)
        let again = await gate.check(ask: true)
        XCTAssertEqual(again, .digits)
        XCTAssertEqual(asked, 1, "asked once")

        // Turned on in Settings, read again on coming back.
        status = .authorized
        let allowed = await gate.check(ask: false)
        XCTAssertEqual(allowed, .scanner)

        // Granted at the prompt.
        status = .notDetermined
        answer = .authorized
        let granted = await gate.check(ask: true)
        XCTAssertEqual(granted, .scanner)
    }

    func test_should_labelTheTypedBarcodesButton_lookUp() throws {
        func copy(_ key: String, _ lang: String, table: String? = nil) throws -> String {
            let path = try XCTUnwrap(Bundle.main.path(forResource: lang, ofType: "lproj"), lang)
            return try XCTUnwrap(Bundle(path: path)).localizedString(forKey: key, value: "?", table: table)
        }
        XCTAssertEqual(try copy("inbox.sheet.barcode_lookup", "en"), "Look up")
        XCTAssertEqual(try copy("inbox.sheet.barcode_lookup", "zh-Hans"), "查找")
        XCTAssertEqual(try copy("inbox.sheet.barcode_type", "en"), "Enter barcode digits")
        XCTAssertEqual(try copy("inbox.sheet.barcode_type", "zh-Hans"), "输入条码数字")
        XCTAssertEqual(try copy("NSCameraUsageDescription", "zh-Hans", table: "InfoPlist"), "Yoin 使用相机扫描专辑条码，以加入收件箱。")
        XCTAssertEqual(try copy("NSCameraUsageDescription", "en", table: "InfoPlist"),
                       "Yoin uses the camera to read an album's barcode for your Inbox.")
        XCTAssertNotEqual(InboxCopy.barcodeLookup, InboxCopy.scan)
    }

    // MARK: Open in Yoin card

    func test_should_keepASharedSong_asASharedEntry() throws {
        let link = try XCTUnwrap(OpenInLink.parse("https://open.spotify.com/track/003vvx7Niy0yvhvHt4a68B"))
        let prompt = OpenInPrompt(serial: 1, link: link,
                                  metadata: MusicLinkMetadata(kind: .track, title: " Mr. Brightside ", artist: "The Killers",
                                                              album: "Hot Fuss", isrc: "USIR20400274", durationSec: 222),
                                  fromShare: true)
        let d = try XCTUnwrap(OpenInToInbox.draft(prompt, serviceName: "Spotify"))
        XCTAssertEqual(d.kind, .song)
        XCTAssertEqual(d.title, "Mr. Brightside")
        XCTAssertEqual(d.album, "Hot Fuss")
        XCTAssertEqual(d.isrc, "USIR20400274")
        XCTAssertEqual(d.origin, .shared)
        XCTAssertEqual(d.originService, "Spotify")
    }

    func test_should_keepACopiedAlbum_asALinkEntry_and_skipPlaylistsAndUntitledLinks() throws {
        let album = try XCTUnwrap(OpenInLink.parse("https://music.apple.com/jp/album/the-book/1544390454"))
        let d = try XCTUnwrap(OpenInToInbox.draft(OpenInPrompt(serial: 2, link: album,
            metadata: MusicLinkMetadata(kind: .album, title: "THE BOOK", artist: "YOASOBI", album: "ignored")),
            serviceName: "Apple Music"))
        XCTAssertEqual(d.kind, .album)
        XCTAssertNil(d.album)
        XCTAssertEqual(d.origin, .link)
        XCTAssertNil(OpenInToInbox.draft(OpenInPrompt(serial: 3, link: album, metadata: nil), serviceName: ""))
        XCTAssertNil(OpenInToInbox.draft(OpenInPrompt(serial: 4, link: album,
            metadata: MusicLinkMetadata(kind: .album, title: "  ", artist: "X")), serviceName: ""))
        let playlist = try XCTUnwrap(OpenInLink.parse("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        XCTAssertNil(OpenInToInbox.draft(OpenInPrompt(serial: 5, link: playlist,
            metadata: MusicLinkMetadata(kind: .playlist, title: "Today's Top Hits", artist: "Spotify")), serviceName: ""))
    }
}
