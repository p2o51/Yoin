import SwiftUI
import WidgetKit

/// The extension's widgets (YoinWidgets.swift); kept apart so the render tests can compile the views.
@main
struct YoinWidgetsBundle: WidgetBundle {
    var body: some Widget {
        ContinuePlayingWidget()
        MemoriesWidget()
        // A playlist restore on the Lock Screen and in the Dynamic Island (RestoreActivityViews.swift).
        RestoreActivityWidget()
        // Offline downloads on the Lock Screen and in the Dynamic Island (DownloadActivityViews.swift).
        DownloadActivityWidget()
    }
}
