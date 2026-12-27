import SwiftUI

/// The page's corner: the "+" that grows into the add panel (over the playlists it is 新建), and in the Inbox, beside it
/// for a few seconds, the piece that left last, to call back ([InboxUndoPill]). The pill steps behind the button while
/// that is its panel.
struct InboxAddEntry: View {
    var stage: InboxStage
    var scheme: CoverScheme
    var inbox: Bool
    var playlists: Bool
    var onCreate: (String) -> Void

    private var leavings: InboxLeavings { .shared }

    var body: some View {
        ZStack(alignment: .trailing) {
            if inbox {
                InboxUndoPill(undo: leavings.undo, stage: stage, scheme: scheme,
                              tucked: InboxAddModel.shared.open || stage.open != nil) { leavings.take($0) }
                    .padding(.trailing, InboxUndoPill.button + InboxUndoPill.air)
                    .transition(.opacity)
            }
            // An opened piece has the page to itself.
            LibraryAddButton(inbox: inbox, playlists: playlists, covered: inbox && stage.open != nil, scheme: scheme, onCreate: onCreate)
        }
        .padding(16)
    }
}
