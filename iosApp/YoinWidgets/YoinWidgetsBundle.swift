import SwiftUI
import WidgetKit

/// The extension's widgets (YoinWidgets.swift); kept apart so the render tests can compile the views.
@main
struct YoinWidgetsBundle: WidgetBundle {
    var body: some Widget {
        ContinuePlayingWidget()
        MemoriesWidget()
        // The Inbox's ways in: paste a link, identify a song, scan a barcode (InboxWidgetView.swift).
        InboxWidget()
        // A playlist restore on the Lock Screen and in the Dynamic Island (RestoreActivityViews.swift).
        RestoreActivityWidget()
        // Offline downloads on the Lock Screen and in the Dynamic Island (DownloadActivityViews.swift).
        DownloadActivityWidget()
    }
}
