import SwiftUI
import UIKit
import XCTest
@testable import Yoin

/// YOI-21: `SideClip` must keep the mask mounted and widen off-edges rather than
/// branching with `if/else`, so toggling Focus on iPad portrait never tears down
/// and rebuilds the Now Playing column's structural identity (artist/title tear
/// and duplicate Pause/rating ghosting), while keeping the trailing edge clipped
/// so the fading About neighbour never peeks on the right.
final class NowPlayingSideClipTests: XCTestCase {
    func test_should_keepTrailingClippedAndWidenLeading_when_enteringFocusOnEnlargedColumn() {
        let reach: CGFloat = 1366

        let rest = SideClip(leading: true, trailing: true, reach: reach)
        XCTAssertEqual(rest.leadingPadding, 0)
        XCTAssertEqual(rest.trailingPadding, 0)

        let focus = SideClip(leading: false, trailing: true, reach: reach)
        XCTAssertEqual(focus.leadingPadding, -reach)
        XCTAssertEqual(focus.trailingPadding, 0)

        let compact = SideClip(leading: false, trailing: false, reach: reach)
        XCTAssertEqual(compact.leadingPadding, -reach)
        XCTAssertEqual(compact.trailingPadding, -reach)
    }

    @MainActor
    func test_should_preserveChildIdentity_when_togglingSideClipEdges() {
        final class Model: ObservableObject {
            @Published var leading = true
            @Published var trailing = true
        }

        final class TokenBox {
            var seen: [UUID] = []
        }

        struct ProbeChild: View {
            @State private var token = UUID()
            let box: TokenBox

            var body: some View {
                let _ = {
                    if box.seen.last != token { box.seen.append(token) }
                }()
                Text(token.uuidString)
            }
        }

        struct HostView: View {
            @ObservedObject var model: Model
            let box: TokenBox

            var body: some View {
                ProbeChild(box: box)
                    .frame(width: 640, height: 900)
                    .modifier(SideClip(leading: model.leading, trailing: model.trailing, reach: 1366))
            }
        }

        let model = Model()
        let box = TokenBox()
        let host = UIHostingController(rootView: HostView(model: model, box: box))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 1024, height: 1366))
        window.rootViewController = host
        window.makeKeyAndVisible()

        func flush() {
            host.view.setNeedsLayout()
            host.view.layoutIfNeeded()
            RunLoop.main.run(until: Date().addingTimeInterval(0.05))
        }

        flush()
        XCTAssertEqual(box.seen.count, 1, "initial mount creates one child state")
        let initialToken = box.seen.first

        // Enter Focus on enlarged column: leading widens, trailing stays clipped.
        model.leading = false
        flush()
        XCTAssertEqual(box.seen, [initialToken!], "entering Focus must preserve column identity")

        // Exit Focus back to rest: leading re-clips.
        model.leading = true
        flush()
        XCTAssertEqual(box.seen, [initialToken!], "exiting Focus must preserve column identity")

        // Resize across enlarged threshold: both widen and re-clip without identity tear.
        model.leading = false
        model.trailing = false
        flush()
        XCTAssertEqual(box.seen, [initialToken!], "widening both edges must preserve column identity")

        window.isHidden = true
    }
}
