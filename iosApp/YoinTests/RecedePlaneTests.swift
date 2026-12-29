import SwiftUI
import UIKit
import XCTest
@testable import Yoin

/// The phone's shell steps back under Now Playing on its layer alone. Scaled in SwiftUI, UIKit worked out new
/// safe-area insets for every page in the stack on every frame, and each page was laid out again with them.
@MainActor
final class RecedePlaneTests: XCTestCase {
    @Observable final class Model { var depth: CGFloat = 0 }
    final class Seen { var insets: [CGFloat] = [] }

    private struct Page: View {
        let seen: Seen
        var body: some View {
            GeometryReader { geo in
                let _ = seen.insets.append(geo.safeAreaInsets.top)
                Color.clear
            }
            .toolbar(.hidden, for: .navigationBar)
            .recedesWithPlane()
        }
    }

    private struct Shell: View {
        let model: Model
        let seen: Seen
        let plane: RecedePlane?
        var body: some View {
            NavigationStack { Page(seen: seen) }
                .environment(\.recedePlane, plane)
                .labRecede(model.depth, plane: plane)
        }
    }

    /// The safe-area tops a page is laid out with while the shell steps back.
    private func insetsWhileReceding(plane: RecedePlane?) async throws -> (rest: CGFloat, moved: Set<CGFloat>, root: UIView) {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        let model = Model(), seen = Seen()
        window.rootViewController = UIHostingController(rootView: Shell(model: model, seen: seen, plane: plane))
        window.isHidden = false
        addTeardownBlock { @MainActor in window.isHidden = true }
        try await Task.sleep(for: .milliseconds(400))
        let rest = try XCTUnwrap(seen.insets.last)
        seen.insets = []
        for depth in [0.25, 0.5, 0.75, 1] as [CGFloat] {
            model.depth = depth
            try await Task.sleep(for: .milliseconds(60))
        }
        return (rest, Set(seen.insets), try XCTUnwrap(window.rootViewController?.view))
    }

    func test_should_keepThePagesInsets_when_theShellStepsBack() async throws {
        try XCTSkipIf(GlassLab.shared.extra("recedeScale") == 0, "this preset doesn't scale the shell")
        let plane = RecedePlane()
        let (rest, moved, root) = try await insetsWhileReceding(plane: plane)
        XCTAssertGreaterThan(rest, 0, "needs a device with a safe area at the top")
        XCTAssertTrue(moved.isSubset(of: [rest]), "\(rest) became \(moved)")

        let navigation = try XCTUnwrap(root.firstNavigationController)
        XCTAssertEqual(navigation.view.layer.sublayerTransform.m11,
                       1 - GlassLab.shared.extra("recedeScale"), accuracy: 0.0001)
    }

    func test_should_scaleAboutTheSafeAreasCentre_when_theInsetsDiffer() {
        let bounds = CGRect(x: 0, y: 0, width: 420, height: 912)
        let t = RecedePlane.transform(0.94, bounds: bounds, insets: UIEdgeInsets(top: 68, left: 0, bottom: 34, right: 0))
        // The layer's transform is about its centre (456); the safe area's (473) must not move.
        XCTAssertEqual(456 + (473 - 456) * t.m22 + t.m42, 473, accuracy: 0.001)
        XCTAssertTrue(CATransform3DIsIdentity(RecedePlane.transform(1, bounds: bounds, insets: .zero)))
    }

    func test_should_moveTheBarWithTheStack_when_bothStepBack() {
        // The bar's foot is the safe area's foot (878 of 912), 62 high: its middle is at 847.
        let bar = RecedeBarScale(scale: 0.94, safeHeight: 810).effectValue(size: CGSize(width: 420, height: 62))
        let mid = CGPoint(x: 210, y: 31).applying(CGAffineTransform(bar))
        XCTAssertEqual(mid.x, 210, accuracy: 0.001)
        XCTAssertEqual(816 + mid.y, 473 + (847 - 473) * 0.94, accuracy: 0.001)
    }
}

private extension CGAffineTransform {
    init(_ t: ProjectionTransform) { self.init(a: t.m11, b: t.m12, c: t.m21, d: t.m22, tx: t.m31, ty: t.m32) }
}

private extension UIView {
    var firstNavigationController: UINavigationController? {
        if let found = next as? UINavigationController { return found }
        for view in subviews { if let found = view.firstNavigationController { return found } }
        return nil
    }
}
