import XCTest
@testable import Yoin
import YoinShared

/// Unit tests for YOI-84 iOS / iPadOS P1 batch A:
/// - MentionSearchSheet model state (open, pick, close)
/// - Track-level NoteBacklinks (empty Now Playing Note pane hint)
/// - Focus v15 no-lyrics centred layout geometry & loading hold
/// - iPad Home YOI-53 helpers (half-track columns, LyricBackdropSpec, MemoryUnitLayout, rated albums)
final class Yoi84ParityTests: XCTestCase {

    // MARK: - MentionSearchSheet (NoteEditorModel)

    @MainActor
    func test_mentionSearchSheet_opensWithTriggerQueryAndReplacesOnPick() {
        struct EmptySource: MentionRowSource {
            func rows(query: String, limit: Int) async -> MentionRows { .empty }
        }
        let model = NoteEditorModel(text: "Listen to @harb", source: EmptySource())
        model.focusChanged(true)
        XCTAssertTrue(model.popupOpen)

        model.openSearchSheet()
        XCTAssertTrue(model.searchSheetOpen)
        XCTAssertEqual(model.searchSheetInitialQuery, "harb")
        XCTAssertFalse(model.popupOpen, "Accessory popup hides while the search sheet is up")

        // Losing focus while sheet is presented must still preserve the saved trigger for insertion.
        model.focusChanged(false)
        let row = MentionRow(kind: .track, provider: "subsonic", rawId: "t1", title: "Harbour Lights",
                             artist: "Mira Sol", album: "Harbour", cover: nil, source: .search)
        model.pickFromSearchSheet(row)

        XCTAssertFalse(model.searchSheetOpen)
        XCTAssertTrue(model.text.contains("[@Harbour Lights]"), "Picked mention replaces @harb: \(model.text)")
    }

    // MARK: - Track-level NoteBacklinks

    func test_trackBacklinks_findsSongMentionsAndExcludesOwnSongNotes() {
        let editor = YoinNoteEditor.shared
        let targetMention = editor.mention(kind: .track, provider: "subsonic", id: "t-target",
                                           title: "Northbound", artist: "Mira Sol", album: "Harbour Lights")
            .flatMap(editor.serializeMention) ?? ""
        let otherMention = editor.mention(kind: .track, provider: "subsonic", id: "t-other",
                                          title: "Other Song", artist: "Mira Sol", album: "Harbour Lights")
            .flatMap(editor.serializeMention) ?? ""
        let albumMention = editor.mention(kind: .album, provider: "subsonic", id: "a-1",
                                          title: "Harbour Lights", artist: "Mira Sol", album: nil)
            .flatMap(editor.serializeMention) ?? ""

        let writings = [
            BacklinkWriting(source: .songNote(noteId: "own", trackId: "t-target", title: "Northbound",
                                              artist: "Mira Sol", positionMs: 1000, albumId: "a-1", coverKey: nil),
                            text: "Self mention \(targetMention)", at: 300),
            BacklinkWriting(source: .songNote(noteId: "n1", trackId: "t-else", title: "Paper Moons",
                                              artist: "The Lanterns", positionMs: 5000, albumId: "a-2", coverKey: nil),
                            text: "Reminds me of \(targetMention)", at: 200),
            BacklinkWriting(source: .albumNote(noteId: "a1", albumId: "a-2", albumName: "Paper Moons",
                                               artist: "The Lanterns"),
                            text: "Opening echoes \(targetMention)", at: 250),
            BacklinkWriting(source: .review(albumId: "a-3", albumName: "Night Garden", artist: "Okto"),
                            text: "Mentions album \(albumMention) and \(otherMention)", at: 400),
        ]

        let target = BacklinkTrack(provider: "subsonic", id: "t-target", title: "Northbound",
                                   artist: "Mira Sol", album: "Harbour Lights")
        let links = NoteBacklinks.find(writings, track: target)

        XCTAssertEqual(links.count, 2)
        XCTAssertEqual(links[0].source.sortKey, "a:a1", "Newest mentioning writing comes first")
        XCTAssertEqual(links[1].source.sortKey, "n:n1")
    }

    // MARK: - Focus v15 No-Lyrics Centred Composition

    func test_focusLyricsLaidTarget_holdsWhileLoadingThenDropsToCentred() {
        XCTAssertEqual(focusLyricsLaidTarget(hasLines: true, loading: false, loadingHeld: false, last: 0), 1)
        XCTAssertEqual(focusLyricsLaidTarget(hasLines: false, loading: false, loadingHeld: false, last: 1), 0)
        XCTAssertEqual(focusLyricsLaidTarget(hasLines: false, loading: true, loadingHeld: false, last: 1), 1)
        XCTAssertEqual(focusLyricsLaidTarget(hasLines: false, loading: true, loadingHeld: true, last: 1), 0)
    }

    func test_focusFloatingLayout_dissolvesAllFourEdgesAndSetsLayK() {
        let phone = FocusInkLayout.phone(393, 852)
        XCTAssertEqual(phone.effectiveLayK, 0)
        let floating = focusFloatingLayout(phone, 1)
        XCTAssertEqual(floating.edges, [1, 1, 1, 1])
        XCTAssertEqual(floating.far, [0, 0, 0, 0])
        XCTAssertEqual(floating.effectiveLayK, 1)
        XCTAssertEqual(floating.bottomFeather, focusFloatingFeather)
        XCTAssertEqual(floating.sideFeather, focusFloatingSideFeather)
        XCTAssertEqual(floating.flowTear, 0)

        let cover = focusFloatingCover(widthDp: 393, heightDp: 852, controlsTopDp: 620, titleTopDp: 700, twoColumn: false)
        XCTAssertEqual(cover[2], cover[3], accuracy: 0.01, "Floating cover stays square")
        XCTAssertEqual(cover[0] + cover[2] * 0.5, 393 * 0.5, accuracy: 0.5, "Floating cover is horizontally centred")
    }

    // MARK: - iPad Home YOI-53 Helpers

    func test_homeGridHalfTrackColumns_switchesToTwoAt368pt() {
        XCTAssertEqual(HomeGrid.halfTrackColumns(width: 360), 1)
        XCTAssertEqual(HomeGrid.halfTrackColumns(width: 368), 2)
        XCTAssertEqual(HomeGrid.halfTrackColumns(width: 420), 2)
    }

    func test_lyricBackdropSpec_scrimStopsAndUnits() {
        let one = LyricBackdropSpec.forUnits(1)
        XCTAssertEqual(one.maxSize, 20)
        XCTAssertTrue(one.songOnOneLine)

        let two = LyricBackdropSpec.forUnits(2)
        XCTAssertEqual(two.maxSize, 28)
        XCTAssertFalse(two.songOnOneLine)

        let stops = LyricBackdropSpec.scrimStops(width: 400, coverStart: 100, textEnd: 320)
        XCTAssertEqual(stops.count, 4)
        XCTAssertEqual(stops[1].0, 0.25, accuracy: 0.001)
        XCTAssertEqual(stops[1].1, 1.0, accuracy: 0.001)
        XCTAssertEqual(stops[2].1, LyricBackdropSpec.textScrim, accuracy: 0.001)
        XCTAssertEqual(stops[3].1, LyricBackdropSpec.endScrim, accuracy: 0.001)
    }

    func test_memoryUnitLayout_andRatedAlbumsDeduplicateNewestFirst() {
        XCTAssertEqual(MemoryUnitLayout.forCell(half: true, units: 1), MemoryUnitLayout(side: false, wallUnits: 1, albumRows: 0))
        XCTAssertEqual(MemoryUnitLayout.forCell(half: true, units: 2), MemoryUnitLayout(side: false, wallUnits: 1, albumRows: 1))
        XCTAssertEqual(MemoryUnitLayout.forCell(half: false, units: 2), MemoryUnitLayout(side: true, wallUnits: 2, albumRows: 2))

        let acc = LedgerAccount(provider: "subsonic", scope: "s1")
        let a1 = LedgerAlbum(account: acc, albumId: "1", name: "Harbour Lights", artist: "Mira Sol", coverKey: nil)
        let a2 = LedgerAlbum(account: acc, albumId: "2", name: "Paper Moons", artist: "The Lanterns", coverKey: nil)
        let entries = [
            LedgerEntry(id: "e1", kind: .albumRating, at: 100, account: acc, album: a1, score: 7.5),
            LedgerEntry(id: "e2", kind: .albumRating, at: 300, account: acc, album: a1, score: 8.8),
            LedgerEntry(id: "e3", kind: .albumRating, at: 200, account: acc, album: a2, score: 9.0),
            LedgerEntry(id: "e4", kind: .songNote, at: 400, account: acc, album: a2, text: "Nice"),
        ]
        let rated = memoryRatedAlbums(entries: entries, activeAccount: acc)
        XCTAssertEqual(rated.map(\.album.albumId), ["1", "2"])
        XCTAssertEqual(rated[0].score, 8.8, accuracy: 0.001)
    }
}
