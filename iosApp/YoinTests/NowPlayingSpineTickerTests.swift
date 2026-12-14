import SwiftUI
import XCTest
@testable import Yoin

/// The spine laid flat (Android #486 `NowPlayingSpineTickerTest`), on iPad's two columns.
@MainActor
final class NowPlayingSpineTickerTests: XCTestCase {
    private let facts = [SpineItem(label: "Lyricist", value: "Annie Clark"), SpineItem(label: "Composer", value: "Jack Antonoff"),
                         SpineItem(label: "Genre", value: "Art pop")]

    func test_should_show_only_labelled_facts_when_the_spine_has_its_fallback() {
        XCTAssertEqual(SpineTicker.items(facts + [SpineItem(label: "", value: "Masseduction · St. Vincent · Los Ageless")]), facts)
        XCTAssertEqual(SpineTicker.items([SpineItem(label: "", value: "Album · Artist · Title")]), [])
    }

    func test_should_hold_each_fact_for_the_spines_dwell_and_twice_it_with_reduce_motion() {
        XCTAssertEqual(SpineTicker.dwell(reduced: false, first: false, besideSpine: false), 9)
        XCTAssertEqual(SpineTicker.dwell(reduced: true, first: false, besideSpine: false), 18)
        // Beside the spine, the first fact holds half as long so the two never turn at once.
        XCTAssertEqual(SpineTicker.dwell(reduced: false, first: true, besideSpine: true), 4.5)
        XCTAssertEqual(SpineTicker.dwell(reduced: false, first: true, besideSpine: false), 9)
    }

    func test_should_step_in_order_and_around_the_spines_fact() {
        XCTAssertEqual((0..<5).map { SpineTicker.index(raw: $0, size: 3, spineCurrent: nil) }, [0, 1, 2, 0, 1])
        XCTAssertEqual(SpineTicker.index(raw: 1, size: 3, spineCurrent: 1), 2)
        XCTAssertEqual(SpineTicker.index(raw: 2, size: 3, spineCurrent: 2), 0)
        XCTAssertEqual(SpineTicker.index(raw: 0, size: 1, spineCurrent: 0), 0, "a single fact is shown anyway")
        XCTAssertEqual(SpineTicker.index(raw: 4, size: 0, spineCurrent: nil), 0)
    }

    /// The left block has a line's room on a 13-inch landscape window at rest (its cover is held by the column's
    /// width); where the height holds the cover (11-inch, short windows) there is none, and a title in the top bar
    /// never takes a ticker.
    func test_should_fit_the_ticker_only_where_the_rest_pose_leaves_a_line() {
        let F = DualPaneBudget.self
        let metrics = F.metrics(controlSize: Tokens.np.CONTROL_SIZE.cg, rowGap: Tokens.np.CONTROL_ROW_GAP.cg,
                                labelLine: Tokens.type.labelLarge.lineHeight.cg,
                                artistLine: Tokens.type.titleMedium.lineHeight.cg,
                                titleLine: Tokens.type.headlineMedium.lineHeight.cg, navBottom: 20)
        func fits(_ w: CGFloat, _ h: CGFloat) -> Bool {
            let b = F.resolve(rowWidth: w - F.framePadding * 2, contentHeight: h, metrics: metrics)
            return SpineTicker.fits(rowHeight: b.rowHeight, block: b.rest.block, titleInBar: b.titleForm == .topBar)
        }
        XCTAssertTrue(fits(1376, 1032 - 24), "13-inch landscape")
        // The 11-inch cover is already held by the height (432): a line there would shrink it, so no ticker.
        XCTAssertFalse(fits(1210, 834 - 24), "11-inch landscape")
        XCTAssertFalse(fits(1100, 560), "a short Stage Manager window: the cover keeps its room")
        XCTAssertFalse(SpineTicker.fits(rowHeight: 900, block: 600, titleInBar: true))
        XCTAssertTrue(SpineTicker.fits(rowHeight: 644, block: 600, titleInBar: false))
        XCTAssertFalse(SpineTicker.fits(rowHeight: 643, block: 600, titleInBar: false))
    }

    func test_should_render_one_line_with_its_voiceover_action_when_shown() {
        var opened = 0
        let view = NowPlayingSpineTickerView(items: facts, songKey: "s", ink: .gray) { opened += 1 }
            .frame(width: 500)
        let r = ImageRenderer(content: view)
        r.proposedSize = .init(width: 500, height: nil)
        let image = r.uiImage
        XCTAssertNotNil(image)
        XCTAssertEqual(image?.size.height ?? 0, SpineTicker.height, accuracy: 1, "one line in a 44 pt target")
        XCTAssertEqual(opened, 0)
    }
}
