import XCTest
@testable import Yoin

/// The song sheet's record row (Android TrackMenuRecordRowTest, owner 2026-12-03 c.png): the counts inside the
/// rating bar, a part left out at 0 and no words at 0 / 0; what it counts and which score it shows; a tap or a drag
/// along the bar rates where the finger is; the note button is the way to the Scrapbook.
@MainActor
final class TrackMenuRecordRowTests: XCTestCase {
    private var dir: URL!

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    }

    override func tearDown() async throws {
        LocalRatings.onLocalChange = nil
        try? FileManager.default.removeItem(at: dir)
    }

    private static func bundle(_ language: String) -> Bundle {
        Bundle(path: Bundle.main.path(forResource: language, ofType: "lproj")!)!
    }

    // MARK: The words

    func test_should_joinBothCountsWithAComma_when_bothAreThere() {
        let en = Self.bundle("en")
        XCTAssertEqual(TrackMenuRecordCounts.line(notes: 4, about: 2, bundle: en), "4 notes, 2 About")
        XCTAssertEqual(TrackMenuRecordCounts.line(notes: 1, about: 1, bundle: en), "1 note, 1 About")
    }

    func test_should_leaveOutAPart_when_itsCountIsZero() {
        let en = Self.bundle("en")
        XCTAssertEqual(TrackMenuRecordCounts.line(notes: 4, about: 0, bundle: en), "4 notes")
        XCTAssertEqual(TrackMenuRecordCounts.line(notes: 0, about: 2, bundle: en), "2 About")
        XCTAssertNil(TrackMenuRecordCounts.line(notes: 0, about: 0, bundle: en))
    }

    func test_should_writeChineseCountsWithAFullWidthComma_when_localeIsChinese() {
        let zh = Self.bundle("zh-Hans")
        XCTAssertEqual(TrackMenuRecordCounts.line(notes: 4, about: 2, bundle: zh), "4 条笔记，2 条关于")
        XCTAssertEqual(TrackMenuRecordCounts.line(notes: 1, about: 0, bundle: zh), "1 条笔记")
        XCTAssertEqual(TrackMenuRecordCounts.line(notes: 0, about: 3, bundle: zh), "3 条关于")
    }

    // MARK: What it counts

    private func entry(_ id: String = "t1", title: String = "Lover") -> PlaylistEntry {
        let track = Track(id: MediaId(provider: "subsonic", rawId: id), number: 1, title: title, durationSec: 200,
                          artist: "Taylor Swift")
        let album = Album(id: MediaId(provider: "subsonic", rawId: "std"), title: "Lover", artist: "Taylor Swift",
                          year: 2019, palette: CoverPalette(a: .red, b: .green, c: .blue), tracks: [track])
        return PlaylistEntry(album: album, track: track)
    }

    private func stores() -> (NotesStore, SongAboutStore, LocalRatings) {
        let scopes = AccountScope()
        let notes = NotesStore(fileURL: dir.appendingPathComponent("notes.json"), scopes: scopes)
        let abouts = SongAboutStore(fileURL: dir.appendingPathComponent("about.json"))
        abouts.language = { "en" }
        let ratings = LocalRatings(fileURL: dir.appendingPathComponent("ratings.json"), scopes: scopes)
        return (notes, abouts, ratings)
    }

    func test_should_countNotesQuestionsAndOwnEntries_butNotTheAIsAbout() {
        let (notes, abouts, ratings) = stores()
        let e = entry()
        notes.add(provider: "subsonic", trackId: "t1", content: "the bridge", positionMs: 1_000, title: "Lover", artist: "Taylor Swift")
        notes.add(provider: "subsonic", trackId: "t1", content: "again", positionMs: nil, title: "Lover", artist: "Taylor Swift")
        notes.add(provider: "subsonic", trackId: "t2", content: "another song", positionMs: nil, title: "The Man", artist: "Taylor Swift")
        // The AI's credits and paragraph: not the listener's.
        abouts.saveCanonical(title: "Lover", artist: "Taylor Swift", album: "Lover",
                             values: [.init(key: SongAboutStore.Canon.composer, answer: "Jack Antonoff"),
                                      .init(key: SongAboutStore.Canon.review, answer: "A waltz.")],
                             language: "en")
        abouts.saveAsk(title: "Lover", artist: "Taylor Swift", album: "Lover", question: "Why a waltz?",
                       reply: .init(title: "Waltz", answer: "Three beats."))
        abouts.writeOwn(title: "Lover", artist: "Taylor Swift", album: "Lover", heading: "Mine", text: "First dance.")

        let counts = TrackMenuRecordCounts.read(e, notes: notes, abouts: abouts, ratings: ratings)
        XCTAssertEqual(counts.notes, 2)
        XCTAssertEqual(counts.about, 2, "a question and an own entry")
        XCTAssertNil(counts.rating)
    }

    func test_should_leaveOutAnAboutEntry_when_itWasRemoved() {
        let (notes, abouts, ratings) = stores()
        abouts.saveAsk(title: "Lover", artist: "Taylor Swift", album: "Lover", question: "Why a waltz?",
                       reply: .init(title: "Waltz", answer: "Three beats."))
        let ask = abouts.entries(SongAboutStore.key(title: "Lover", artist: "Taylor Swift", album: "Lover"))[0]
        abouts.edit(ask.ref, title: nil, answer: "  ")
        XCTAssertEqual(TrackMenuRecordCounts.read(entry(), notes: notes, abouts: abouts, ratings: ratings).about, 0)
    }

    func test_should_showItsOwnScore_elseTheLinkedCopys() {
        let (notes, abouts, ratings) = stores()
        ratings.set(8.4, provider: "subsonic", songId: "dlx-t2")
        let linked = TrackMenuRecordCounts.read(entry(), linked: ["dlx-t2"], notes: notes, abouts: abouts, ratings: ratings)
        XCTAssertEqual(linked.rating, 8.4, "the same song on a linked copy")
        ratings.set(9.2, provider: "subsonic", songId: "t1")
        let own = TrackMenuRecordCounts.read(entry(), linked: ["dlx-t2"], notes: notes, abouts: abouts, ratings: ratings)
        XCTAssertEqual(own.rating, 9.2, "its own wins")
        XCTAssertNil(TrackMenuRecordCounts.read(entry("t3"), notes: notes, abouts: abouts, ratings: ratings).rating)
    }

    // MARK: The bar

    func test_should_rateWhereTheFingerIs_inTenthsAlongTheBar() {
        XCTAssertEqual(TrackMenuRecordBar.value(atX: 276, width: 300, rtl: false), 9.2)
        XCTAssertEqual(TrackMenuRecordBar.value(atX: 0, width: 300, rtl: false), 0)
        XCTAssertEqual(TrackMenuRecordBar.value(atX: 320, width: 300, rtl: false), 10, "past the end is 10")
        XCTAssertEqual(TrackMenuRecordBar.value(atX: -8, width: 300, rtl: false), 0)
        XCTAssertEqual(TrackMenuRecordBar.value(atX: 24, width: 300, rtl: true), 9.2, "right to left fills from the right")
    }

    func test_should_openTheScrapbookFromTheNoteButton_andRateWithoutIt_onTheDemoSheet() {
        var opened = 0
        let record = DemoSongSheetRows.record(onOpenScrapbook: { opened += 1 })
        XCTAssertEqual(record.notes, 3)
        XCTAssertEqual(record.about, 1)
        XCTAssertEqual(record.rating, 8.6)
        XCTAssertFalse(record.haptics, "the demo phone is quiet")
        record.onRatingCommit(7)
        XCTAssertEqual(opened, 0, "rating never opens the Scrapbook")
        record.onOpenScrapbook?()
        XCTAssertEqual(opened, 1)
        XCTAssertNil(record.onRatingClear, "the demo writes nothing")
    }
}
