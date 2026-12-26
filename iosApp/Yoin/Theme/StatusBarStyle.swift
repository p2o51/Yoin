import SwiftUI
import UIKit

/// The status bar's icons: light over something dark, dark over something light.
enum StatusBarIcons { case light, dark }

/// Light status bar icons over a page's own formed top bar (Android AlbumBarStatusBarEffect): the album or
/// playlist page's spectrum once the track list is pulled up, All Memories' bar once the grid's squares have
/// formed it, in the light scheme (in the dark one the icons are light already); over Now Playing's Focus either kind, as the
/// cover's top needs in either scheme. Everywhere else the
/// scheme's own icons, as before.
///
/// SwiftUI names no status bar style per view, and under the SwiftUI app life cycle the window's root hosting
/// controller can't be subclassed. So while a page asks for its icons a transparent window that takes no
/// touches stands just above the app's window and its controller names the style; when no page asks, it is
/// hidden and the app's window decides as it always did. Never on a Mac (no status bar there).
@MainActor
final class StatusBarStyleOverlay {
    static let shared = StatusBarStyleOverlay()

    private struct Ask: Equatable {
        var scene: ObjectIdentifier
        var icons: StatusBarIcons
    }

    /// The pages asking for their icons now, with the window scene each is in.
    private var asking: [UUID: Ask] = [:]
    /// One overlay per window scene that has needed one (an iPad may show several windows).
    private var windows: [ObjectIdentifier: UIWindow] = [:]

    func set(_ id: UUID, icons: StatusBarIcons?, scene: UIWindowScene?) {
        let before = asking
        if let icons, let scene, !Platform.current.isMac {
            asking[id] = Ask(scene: ObjectIdentifier(scene), icons: icons)
            if windows[ObjectIdentifier(scene)] == nil { windows[ObjectIdentifier(scene)] = Self.makeWindow(scene) }
        } else {
            asking[id] = nil
        }
        guard asking != before else { return }
        for (key, window) in windows {
            if window.windowScene == nil { windows[key] = nil; continue }
            // light wins where two pages ask in one window (one of them is on its way out)
            let icons = asking.values.filter { $0.scene == key }.map(\.icons)
            let show = !icons.isEmpty
            let bar = window.rootViewController as? StatusBarController
            let style: UIStatusBarStyle = icons.contains(.light) ? .lightContent : .darkContent
            guard window.isHidden == show || (show && bar?.style != style) else { continue }
            if show { bar?.style = style }
            window.isHidden = !show
            bar?.setNeedsStatusBarAppearanceUpdate()
        }
    }

    private static func makeWindow(_ scene: UIWindowScene) -> UIWindow {
        let w = PassThroughWindow(windowScene: scene)
        // Just above the app's window (sheets and alerts present inside it), far below the system's.
        w.windowLevel = .normal + 1
        w.backgroundColor = .clear
        w.isUserInteractionEnabled = false
        w.accessibilityElementsHidden = true
        w.rootViewController = StatusBarController()
        w.isHidden = true
        return w
    }

    /// Takes no touch, pointer or drop: they all reach the app's window under it.
    private final class PassThroughWindow: UIWindow {
        override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? { nil }
    }

    private final class StatusBarController: UIViewController {
        var style: UIStatusBarStyle = .lightContent
        override var preferredStatusBarStyle: UIStatusBarStyle { style }
        override func loadView() {
            let v = UIView()
            v.backgroundColor = .clear
            v.isUserInteractionEnabled = false
            view = v
        }
    }
}

extension View {
    /// Light status bar icons while [light] and this view is in a window (StatusBarStyleOverlay).
    func statusBarLight(_ light: Bool) -> some View {
        statusBar(light ? .light : nil)
    }

    /// These status bar icons while this view is in a window; nil: the scheme's own.
    func statusBar(_ icons: StatusBarIcons?) -> some View {
        background(StatusBarProbe(icons: icons).allowsHitTesting(false).accessibilityHidden(true))
    }
}

/// Reports its page's ask with the window scene the page is in; a page off screen (a page under another in
/// a navigation stack leaves the window) or gone asks for nothing.
private struct StatusBarProbe: UIViewRepresentable {
    var icons: StatusBarIcons?

    func makeUIView(context: Context) -> Probe { Probe() }

    func updateUIView(_ uiView: Probe, context: Context) { uiView.icons = icons }

    static func dismantleUIView(_ uiView: Probe, coordinator: ()) { uiView.withdraw() }

    final class Probe: UIView {
        private let id = UUID()
        var icons: StatusBarIcons? {
            didSet { if icons != oldValue { publish() } }
        }

        override init(frame: CGRect) {
            super.init(frame: frame)
            isUserInteractionEnabled = false
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { fatalError("not in a nib") }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            publish()
        }

        private func publish() {
            StatusBarStyleOverlay.shared.set(id, icons: window != nil ? icons : nil, scene: window?.windowScene)
        }

        func withdraw() {
            icons = nil
            StatusBarStyleOverlay.shared.set(id, icons: nil, scene: nil)
        }
    }
}
