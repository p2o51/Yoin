import SwiftUI
import YoinShared

/// A held piece's menu (Android InboxPieceMenu.kt, YOI-170), in the app's own hold-menu look: 加入资料库 (or a
/// playlist's or a picture's songs to look at first), 归档, 删除. What is chosen happens once the menu has gone, so the cover's own
/// way out is seen.
struct InboxPieceMenu: View {
    var piece: InboxPiece
    var choose: (@escaping (InboxWallActions, InboxWallNode) -> Void) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if piece.addable {
                if piece.checksSongs {
                    row("playlist", InboxPlaylistCopy.check) { $0.leave($1, -1, 0) }
                } else {
                    row("library_add", InboxCopy.addToLibrary) { $0.leave($1, -1, 0) }
                }
            }
            row("folder", InboxCopy.archive) { $0.leave($1, 1, 0) }
            row("delete", InboxWallCopy.delete) { $0.delete($1) }
        }
        .frame(minWidth: 200)
        .presentationCompactAdaptation(.popover)
    }

    private func row(_ icon: String, _ title: String, _ action: @escaping (InboxWallActions, InboxWallNode) -> Void) -> some View {
        Button { choose(action) } label: {
            HStack(spacing: 12) {
                YoinIcon(icon, size: 18)
                Text(title).font(.body)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .pointerHighlight()
    }
}
