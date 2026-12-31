import SwiftUI

/// What came back from another app and is no song (YOI-243; Android ImageCopiedRow), between the keys and the songs, all in
/// one shape: a text opens to be split another way, an album, an artist or a playlist opens where it is. Held, each has its
/// menu.
struct InboxImageCopied: View {
    var things: [ImageCopiedUI]
    var nudged: ImageBeat?
    var looks: ImageLooks
    var page: InboxImagePageModel
    var onOpen: (ImageCopiedUI) -> Void

    @State private var stirring: String?
    @State private var passed = Passed()

    /// Whether some of them are out of sight on either side.
    private struct Passed: Equatable {
        var first = false
        var last = false
    }

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(things) { thing in
                        CopiedThing(thing: thing, looks: looks, page: page) { onOpen(thing) }
                            .scaleEffect(stirring == thing.id ? 0.94 : 1)
                            .transition(.scale(scale: 0.6).combined(with: .opacity))
                    }
                }
                .animation(looks.springs.animation(looks.springs.place), value: things.map(\.id))
            }
            .scrollIndicators(.hidden)
            .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
            .onScrollGeometryChange(for: Passed.self) { at in
                Passed(first: at.contentOffset.x > 1, last: at.contentOffset.x + at.containerSize.width < at.contentSize.width - 1)
            } action: { _, now in withAnimation(Yoin.effects) { passed = now } }
            .mask { edges }
            // The newest stands first: it comes in sight.
            .onChange(of: things.first?.id) { _, first in
                guard let first else { return }
                withAnimation(looks.springs.animation(looks.springs.place)) { proxy.scrollTo(first, anchor: .leading) }
            }
            .onChange(of: nudged) { _, beat in
                guard let beat, things.contains(where: { $0.id == beat.key }) else { return }
                withAnimation(looks.springs.animation(looks.springs.place)) { proxy.scrollTo(beat.key) }
                guard !looks.springs.reduced else { return }
                withAnimation(looks.springs.animation(looks.springs.quick)) { stirring = beat.key }
                Task {
                    await GlideClock.shared.beat(160)
                    withAnimation(looks.springs.animation(looks.springs.place)) { stirring = nil }
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("inboxImageCopied")
    }

    private var edges: some View {
        HStack(spacing: 0) {
            edge(passed.first, from: .leading)
            Rectangle()
            edge(passed.last, from: .trailing)
        }
    }

    private func edge(_ fades: Bool, from: UnitPoint) -> some View {
        ZStack {
            Rectangle().opacity(fades ? 0 : 1)
            LinearGradient(colors: [.clear, .black], startPoint: from, endPoint: from == .leading ? .trailing : .leading).opacity(fades ? 1 : 0)
        }
        .frame(width: 24)
    }
}

private struct CopiedThing: View {
    var thing: ImageCopiedUI
    var looks: ImageLooks
    var page: InboxImagePageModel
    var onOpen: () -> Void

    @State private var pressed = false
    /// Round the cover's own corners, with the air between them.
    private static let shape = RoundedRectangle(cornerRadius: 20, style: .continuous)

    var body: some View {
        let scheme = looks.scheme
        Button {
            ImageFeel.tick()
            onOpen()
        } label: {
            HStack(spacing: 12) {
                cover.frame(width: 40, height: 40)
                VStack(alignment: .leading, spacing: 0) {
                    Text(thing.title).yoinRole(Tokens.type.titleSmall).foregroundStyle(scheme.onSurface)
                    Text(thing.line).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant).contentTransition(.numericText())
                }
                .lineLimit(1)
                .frame(maxWidth: 200, alignment: .leading)
                .fixedSize(horizontal: true, vertical: false)
            }
            .padding(.leading, 8)
            .padding(.trailing, 20)
            .frame(maxHeight: .infinity)
            .contentShape(Self.shape)
        }
        .buttonStyle(ImagePressing(pressed: $pressed))
        .pointerHighlight()
        .background { Self.shape.fill(looks.quiet).overlay { Self.shape.fill(scheme.onSurface.opacity(pressed ? 0.06 : 0)) } }
        .scaleEffect(pressed ? 0.96 : 1)
        .animation(Yoin.spatialFast, value: pressed)
        .contentShape(.contextMenuPreview, Self.shape)
        .contextMenu { menu }
        .accessibilityLabel([thing.title, thing.artist ?? "", thing.line].filter { !$0.isEmpty }.joined(separator: ", "))
        .accessibilityIdentifier("inboxImageCopied-\(thing.id)")
    }

    /// An artist's is round, as everywhere; a text and a page Yoin doesn't know have a mark of their own.
    @ViewBuilder private var cover: some View {
        if let palette = thing.palette {
            CoverArt(palette: palette, cornerRadius: 0, maxPixel: 160)
                .clipShape(.rect(cornerRadius: thing.kind == .artist ? 20 : 12, style: thing.kind == .artist ? .circular : .continuous))
        } else {
            YoinIcon(thing.kind == .text ? "article" : "link", size: 24)
                .foregroundStyle(looks.scheme.onSurface)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(looks.scheme.surfaceContainerLow, in: .circle)
        }
    }

    @ViewBuilder private var menu: some View {
        if let url = thing.url.flatMap(URL.init(string:)) {
            Section {
                if thing.saveIn != nil { Button { page.saveAlbum(thing.id) } label: { item(InboxImageCopy.save, "library_add") } }
                if page.keepsLink(thing) { Button { page.keepLink(thing) } label: { item(InboxCopy.menuAdd, "watch_later") } }
                ShareLink(item: WebLinks.shareText(title: thing.name, url: url)) { item(String(localized: "Share"), "share") }
                if let label = WebLinks.openInLabel(url) { Button { UIApplication.shared.open(url) } label: { item(label, "launch") } }
            }
            .tint(looks.scheme.onSurface)
        }
        Section {
            Button(role: .destructive) { page.removeCopied(thing.id) } label: { item(InboxImageCopy.remove, "delete") }
                .tint(.red)
        }
    }

    private func item(_ text: String, _ icon: String) -> some View { Label { Text(text) } icon: { YoinIcon(icon) } }
}

/// A text that came back to the picture, line by line: the page pasted text has, over this one. Closing it changes nothing.
struct ImageTextPage: View {
    @State var draft: InboxTextListDraft
    var scheme: CoverScheme
    var onSave: (InboxTextListDraft) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        InboxTextListView(draft: $draft, scheme: scheme) { _, _ in
            onSave(draft)
            dismiss()
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
        .presentationBackground(scheme.surfaceContainerLow)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("inboxImageText")
    }
}
