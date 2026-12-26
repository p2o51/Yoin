import SwiftUI
import XCTest
@testable import Yoin

/// The keyboard leaves with Search (YOI-173). SearchView stays mounted once closed, so its field has to give the
/// keyboard up itself: ✕ left it over Home, covering the bar.
@MainActor
final class SearchKeyboardTests: XCTestCase {
    private struct Host: View {
        let model: AppModel
        let isPad: Bool
        @Namespace private var ns

        var body: some View {
            NavigationStack {
                SearchView(npNamespace: ns, onClose: isPad ? { model.searchActive = false } : nil)
            }
            .environment(model)
        }
    }

    private var window: UIWindow?

    override func tearDown() async throws {
        window?.endEditing(true)
        window?.isHidden = true
        window?.rootViewController = nil
        window = nil
    }

    /// Search mounted and closed, as the shell keeps it.
    private func mount(isPad: Bool = false) throws -> AppModel {
        let model = AppModel(library: MockLibrary.shared, playback: MockLibrary.shared)
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: Host(model: model, isPad: isPad))
        window.makeKeyAndVisible()
        self.window = window
        spin(0.3)
        return model
    }

    private func spin(_ seconds: TimeInterval) { RunLoop.main.run(until: Date().addingTimeInterval(seconds)) }

    private func field() throws -> UITextField {
        func find(_ view: UIView) -> UITextField? {
            (view as? UITextField) ?? view.subviews.lazy.compactMap(find).first
        }
        return try XCTUnwrap(find(XCTUnwrap(window)))
    }

    private func openAndFocus(_ model: AppModel, line: UInt = #line) throws {
        model.openSearch(from: .bar)
        let deadline = Date().addingTimeInterval(5)
        while try !field().isFirstResponder, Date() < deadline { spin(0.05) }
        XCTAssertTrue(try field().isFirstResponder, "opening Search raises the keyboard", line: line)
    }

    func test_should_putTheKeyboardAway_when_searchCloses() throws {
        for isPad in [false, true] {
            let model = try mount(isPad: isPad)
            // Twice: the second open still raises it.
            for _ in 0..<2 {
                try openAndFocus(model)
                withAnimation(Yoin.spatial) { model.searchActive = false }
                spin(1)
                XCTAssertFalse(try field().isFirstResponder, "the keyboard leaves with Search (iPad: \(isPad))")
            }
        }
    }

    func test_should_keepTheKeyboardAway_when_searchClosesBeforeItsFieldIsFocused() throws {
        let model = try mount()
        // Before, around and after the field's delayed focus (morphSettleMs).
        for delay in [0.1, 0.45, 0.5, 0.52, 0.54, 0.56, 0.6] {
            model.openSearch(from: .bar)
            spin(delay)
            withAnimation(Yoin.spatial) { model.searchActive = false }
            spin(1)
            XCTAssertFalse(try field().isFirstResponder, "closed \(delay) s after opening")
        }
    }

    /// UIKit hands focus back to the field that had it when a sheet over Search goes: a song's menu, Go to album.
    func test_should_refuseTheKeyboard_when_focusComesBackToAClosedSearch() throws {
        let model = try mount()
        try openAndFocus(model)
        withAnimation(Yoin.spatial) { model.searchActive = false }
        spin(1)
        XCTAssertFalse(try field().becomeFirstResponder())
        XCTAssertFalse(try field().isFirstResponder)
    }
}
