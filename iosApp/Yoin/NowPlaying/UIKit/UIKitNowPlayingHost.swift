import SwiftUI
import UIKit

/// SwiftUI host mounting `UIKitNowPlayingViewController` inside `PhoneShell` / `PadShell`
/// when `UIKitNowPlayingLab.shared.enabled` is turned on in Settings › Yoin Labs.
///
/// Deliberately avoids reading `model.np.progress` inside SwiftUI `body` so 120 Hz open/close
/// springs, dismiss dragging, wavy progress, rating drags, and Focus transitions execute inside
/// UIKit with zero SwiftUI view-tree invalidations.
struct UIKitNowPlayingHost: View {
    @Environment(AppModel.self) private var model
    var panel: Bool = false

    var body: some View {
        UIKitNowPlayingRepresentable(
            model: model,
            isPanel: panel,
            isMounted: panel ? true : model.np.mounted,
            onRequestDismiss: {
                if panel {
                    withAnimation(Yoin.spatial) { model.npPanel = false }
                } else {
                    model.setNowPlaying(expanded: false)
                }
            },
            onRequestExpandToFull: panel ? {
                model.npPanelToFull()
            } : nil
        )
        .ignoresSafeArea()
    }
}

private struct UIKitNowPlayingRepresentable: UIViewControllerRepresentable {
    let model: AppModel
    let isPanel: Bool
    let isMounted: Bool
    let onRequestDismiss: () -> Void
    let onRequestExpandToFull: (() -> Void)?

    func makeUIViewController(context: Context) -> UIKitNowPlayingViewController {
        let vc = UIKitNowPlayingViewController(
            model: model,
            isPanel: isPanel,
            onRequestDismiss: onRequestDismiss,
            onRequestExpandToFull: onRequestExpandToFull
        )
        vc.setMounted(isMounted)
        return vc
    }

    func updateUIViewController(_ uiViewController: UIKitNowPlayingViewController, context: Context) {
        uiViewController.setMounted(isMounted)
    }
}
