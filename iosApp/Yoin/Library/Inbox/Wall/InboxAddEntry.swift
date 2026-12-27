import SwiftUI
import YoinShared

/// The one way into adding to the Inbox: the "+" in the page's corner, and beside it, for a few seconds, the piece that
/// left last, to call back ([InboxUndoPill]). For now the "+" is a menu of the ways in there were (paste, pictures,
/// listen, the whole sheet); the add panel grows out of it in its place ([adding] says it is open, and the Undo pill
/// steps behind it).
struct InboxAddEntry: View {
    var stage: InboxStage
    var scheme: CoverScheme
    /// Opens the add sheet in one of its ways.
    var open: (WidgetLink.InboxWay) -> Void
    var adding = false

    @State private var picking = false
    @State private var there = Glide(1)

    private var leavings: InboxLeavings { .shared }

    var body: some View {
        ZStack(alignment: .trailing) {
            InboxUndoPill(undo: leavings.undo, stage: stage, scheme: scheme, tucked: adding || stage.open != nil) { leavings.take($0) }
                .padding(.trailing, InboxUndoPill.button + InboxUndoPill.air)
            button
        }
        .padding(.trailing, 16)
        .padding(.bottom, 16)
        .inboxPhotoPicker(isPresented: $picking) { keep($0, origin: .picked) }
        // An opened piece has the page to itself.
        .onChange(of: stage.open != nil) { _, opened in
            there.go(opened ? 0 : 1, opened ? stage.springs.close : stage.springs.place)
        }
    }

    private var button: some View {
        Menu {
            Button(action: paste) { Label { Text(InboxImageCopy.dropPaste) } icon: { YoinIcon("copy") } }
            Button { picking = true } label: { Label { Text(InboxImageCopy.dropPick) } icon: { YoinIcon("image") } }
            if InboxFeatures.recognitionEnabled {
                Button { open(.identify) } label: { Label { Text(InboxImageCopy.dropListen) } icon: { YoinIcon("mic") } }
            }
            Button { open(.add) } label: { Label { Text(InboxImageCopy.dropMore) } icon: { YoinIcon("add") } }
        } label: {
            YoinIcon("add", size: 28)
                .foregroundStyle(scheme.onPrimaryContainer)
                .frame(width: InboxUndoPill.button, height: InboxUndoPill.button)
                .background(scheme.primaryContainer, in: .rect(cornerRadius: 20, style: .continuous))
                .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .modifier(GlideScale { there.value })
        .disabled(stage.open != nil)
        .accessibilityLabel(InboxWallCopy.add)
        .accessibilityIdentifier("inboxAdd")
        .demoTarget("inboxAdd")
    }

    /// 粘贴: the pictures on the clipboard come in; with none, the sheet reads it for a link or a list.
    private func paste() {
        let datas = InboxClipboard.images()
        guard !datas.isEmpty else { return open(.paste) }
        keep(datas, origin: .pasted)
    }

    /// Keeps pictures picked or pasted; a picture that can't be kept says so.
    private func keep(_ datas: [Data], origin: InboxOrigin) {
        guard !datas.isEmpty else { return }
        Task {
            var failed = false
            for data in datas.prefix(InboxImages.maxPerShare) {
                switch await InboxImages.shared.importData(data, name: nil, origin: origin) {
                case .kept: break
                default: failed = true
                }
            }
            if failed { PlaylistActions.shared.show(InboxImageCopy.dropKeptFailed) }
        }
    }
}
