import Testing
@testable import Yoin

/// Android `LyricsTitleCardTest` (YOI-48): the expanded lyrics list's rows and their ids.
struct LyricsTitleCardTests {
    @Test func keepsTheTitleCardId_whenLyricsArrive() {
        let loading = LyricsListRow.rows(hasHeader: true, lineCount: 0)
        let loaded = LyricsListRow.rows(hasHeader: true, lineCount: 3)
        #expect(loading == [.header, .status, .tail])
        #expect(loaded == [.header, .line(0), .line(1), .line(2), .tail])
        #expect(loading.map(\.id) == [-1, -2, -3])
        #expect(loaded.map(\.id) == [-1, 0, 1, 2, -3])
        // The card is row 0 on both sides, with the same id: the arrival never moves it.
        #expect(loading.first == loaded.first)
        #expect(loading.first?.id == loaded.first?.id)
    }

    @Test func idsDependOnlyOnContent() {
        // The same content gives the same ids, whatever the playhead (the rows take no position).
        #expect(LyricsListRow.rows(hasHeader: true, lineCount: 5).map(\.id)
                == LyricsListRow.rows(hasHeader: true, lineCount: 5).map(\.id))
        // A line keeps its id as more lines exist after it.
        let short = LyricsListRow.rows(hasHeader: true, lineCount: 2).map(\.id)
        let long = LyricsListRow.rows(hasHeader: true, lineCount: 4).map(\.id)
        #expect(Array(long.prefix(3)) == Array(short.prefix(3)))
    }

    @Test func idsAreUnique() {
        let ids = LyricsListRow.rows(hasHeader: true, lineCount: 40).map(\.id)
        #expect(ids.count == Set(ids).count)
        let loading = LyricsListRow.rows(hasHeader: true, lineCount: 0).map(\.id)
        #expect(loading.count == Set(loading).count)
    }

    @Test func noCardMeansNoStatusRow() {
        #expect(LyricsListRow.rows(hasHeader: false, lineCount: 0) == [.tail])
        #expect(LyricsListRow.rows(hasHeader: false, lineCount: 2) == [.line(0), .line(1), .tail])
    }

    @Test func titleCardIsFaint() {
        #expect(ExpandedLyricsList.titleCardAlpha == 0.5)
        #expect(LyricsListRow.header.id == -1)
    }
}
