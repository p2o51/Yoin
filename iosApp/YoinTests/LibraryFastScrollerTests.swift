import XCTest
import YoinShared
@testable import Yoin

/// Library's fast scroller (Android LibraryFastScrollerTest), as far as it is the app's own logic: dropped on a
/// tick, the row holding that section's first item comes to the top, in the grid at every column count a
/// window gives it and in the list's one or more columns; the bubble names that section; All, Artists,
/// Albums and Playlists have a scroller (Playlists a handle only), Songs and Favorites none. The handle's
/// touch and look stay with device QA.
@MainActor
final class LibraryFastScrollerTests: XCTestCase {
    private static let items = 280
    // Every 10 items: 100 starts mid-row at 3, 5, 6, 7 and 11 columns alike.
    private let sections = stride(from: 0, to: items, by: 10).enumerated()
        .map { LibraryFastScroller.Section(label: "S\($0.offset)", start: $0.element) }
    private let target = 100

    /// The scroll metrics of a collection of [items] in [columns], each line [line] tall, under [viewport].
    private func metrics(columns: Int, line: CGFloat, viewport: CGFloat) -> LibraryView.ScrollMetrics {
        let lines = (Self.items + columns - 1) / columns
        return .init(offset: 0, content: CGFloat(lines) * line, viewport: viewport, insets: 0)
    }

    private func assertJumpLands(columns: Int, line: CGFloat, viewport: CGFloat, file: StaticString = #filePath,
                                 line testLine: UInt = #line) {
        let m = metrics(columns: columns, line: line, viewport: viewport)
        XCTAssertTrue(m.worthShowing(Self.items, columns: columns), "worth showing at \(columns)", file: file,
                      line: testLine)
        let tick = CGFloat(FastScrollMath.shared.tickFraction(startIndex: Int32(target), itemCount: Int32(Self.items),
                                                              itemsPerLine: Int32(columns)))
        let offset = m.offset(for: tick, Self.items, columns: columns)
        let topRow = Int((offset / line + 0.001).rounded(.down))
        XCTAssertEqual(topRow, target / columns, "top row at \(columns) columns", file: file, line: testLine)

        // The bubble names the section dropped on.
        let math = FastScrollMath.shared
        let starts = KotlinIntArray(size: Int32(sections.count))
        for (i, s) in sections.enumerated() { starts.set(index: Int32(i), value: Int32(s.start)) }
        let named = math.sectionAt(starts: starts, index: math.labelIndex(fraction: Float(tick),
                                                                            itemCount: Int32(Self.items),
                                                                            itemsPerLine: Int32(columns)))
        XCTAssertLessThanOrEqual(sections[Int(named)].start, target / columns * columns + columns - 1,
                                 file: file, line: testLine)
        XCTAssertEqual(sections[Int(named)].start / columns, target / columns, "bubble at \(columns) columns",
                       file: file, line: testLine)
    }

    // ── Every layout: a phone, a tablet in portrait and landscape, a landscape phone ──

    func test_should_put_the_section_row_on_top_when_dropped_on_its_tick_on_a_phone() {
        assertJumpLands(columns: 3, line: 182, viewport: 640)
    }

    func test_should_put_the_section_row_on_top_when_dropped_on_its_tick_on_a_tablet_in_portrait() {
        assertJumpLands(columns: 7, line: 150, viewport: 1000)
    }

    func test_should_put_the_section_row_on_top_when_dropped_on_its_tick_on_a_tablet_in_landscape() {
        assertJumpLands(columns: 11, line: 150, viewport: 700)
    }

    func test_should_put_the_section_row_on_top_when_dropped_on_its_tick_on_a_phone_in_landscape() {
        assertJumpLands(columns: 6, line: 160, viewport: 300)
    }

    func test_should_put_the_section_row_on_top_when_dropped_on_its_tick_at_five_columns() {
        assertJumpLands(columns: 5, line: 170, viewport: 800)
    }

    // ── The list: one column on a phone, rows side by side past it ──

    func test_should_put_the_section_row_on_top_when_dropped_on_its_tick_in_the_list() {
        assertJumpLands(columns: 1, line: LibraryMorph.listThumb + LibraryCollection.listRowGap, viewport: 640)
        assertJumpLands(columns: 2, line: LibraryMorph.listThumb + LibraryCollection.listRowGap, viewport: 1000)
    }

    // ── Views with a scroller, and with sections ──

    func test_should_show_a_scroller_in_the_grid_views_and_playlists_but_not_songs_or_favorites() {
        let tabs: [LibraryMemory.Tab] = [.all, .artists, .albums, .playlists, .songs, .favorites]
        XCTAssertEqual(tabs.filter(LibraryCollection.hasFastScroller), [.all, .artists, .albums, .playlists])
    }

    func test_should_show_only_the_handle_when_the_view_has_no_sections() {
        // Playlists (owner 2026-12-02): a handle, no ticks nor bubble.
        XCTAssertTrue(LibraryCollection.hasFastScroller(.playlists))
        XCTAssertFalse(LibraryCollection.hasScrollSections(.playlists))
        let model = LibraryCollection.model(
            LibraryCollectionState(tab: .playlists, playlists: []), kindFilters: [], kindFilter: .all)
        XCTAssertTrue(model.sections.isEmpty)
    }

    func test_should_hand_the_scroller_the_views_own_sections() {
        let state = LibraryCollectionState(tab: .artists, artists: [], scrollSections: [.artists: sections, .albums: []])
        XCTAssertEqual(LibraryCollection.model(state, kindFilters: [], kindFilter: .all).sections, sections)
    }
}
