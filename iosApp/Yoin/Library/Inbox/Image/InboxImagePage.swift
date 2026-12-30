import SwiftUI

struct InboxImagePageRequest: Identifiable, Hashable {
    var entryId: String
    var id: String { entryId }
}

/// The opened picture (YOI-97; Android InboxImageScreen), as a sheet: the picture with the lines its songs came from
/// underlined, where reading got and whether the text left the device, the songs in three groups (认出的歌, 待确认,
/// 没找到), 选词 (a pill that opens into the word picker, in place) with Google Lens beside it, and a search field at
/// the foot that hands its words to Yoin's one Search (the page goes). When a model named the songs they lead; when
/// only the rules did, picking words comes first.
struct InboxImagePage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var page: InboxImagePageModel
    @FocusState private var dockFocused: Bool

    /// 归档 closes the page; [onArchive]: the piece then leaves from the wall.
    init(entryId: String, onArchive: @escaping () -> Void = {}) {
        _page = State(initialValue: InboxImagePageModel(entryId: entryId, onArchive: onArchive))
    }

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark) : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    var body: some View {
        let image = page.image
        let listed = page.entry?.state == .inbox
        GeometryReader { geo in
            let wide = geo.size.width >= 700
            Group {
                if let image, listed {
                    if wide {
                        HStack(alignment: .top, spacing: 24) {
                            ScrollView { picture(image, maxHeight: nil).padding(.bottom, 24) }
                            ScrollView { panel(image).frame(maxWidth: 560).padding(.bottom, 24) }
                        }
                        .padding(.horizontal, 16)
                    } else {
                        ScrollViewReader { proxy in
                            ScrollView {
                                VStack(alignment: .leading, spacing: 0) {
                                    picture(image, maxHeight: min(520, geo.size.height * 0.42))
                                    panel(image).padding(.top, 12)
                                }
                                .padding(.horizontal, 16)
                                .padding(.bottom, 24)
                            }
                            .scrollDismissesKeyboard(.interactively)
                            .onChange(of: page.words != nil, initial: true) { _, open in
                                guard open else { return }
                                Task {
                                    try? await Task.sleep(for: .milliseconds(450))
                                    withAnimation(Yoin.spatial) { proxy.scrollTo("words", anchor: .top) }
                                }
                            }
                        }
                    }
                } else {
                    Text(InboxImageCopy.gone)
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                        .padding(32)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
        }
        .pageTopBar(scheme.surface, lines: 14...42, band: .dense) { topRow(image, listed: listed) }
        .safeAreaInset(edge: .bottom) {
            // While picking words, the picker's own field and Yoin 搜索 stand in for the dock.
            if image != nil, listed, page.words == nil { dock }
        }
        .overlay(alignment: .bottom) {
            if let t = PlaylistActions.shared.toast {
                ToastPill(toast: t)
                    .padding(.horizontal, 24)
                    .padding(.bottom, 84)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .id(t.id)
            }
        }
        .animation(Yoin.spatial, value: PlaylistActions.shared.toast)
        .background(scheme.surface.ignoresSafeArea())
        .pageSheet(item: $page.fix) { _ in InboxImageFixSheet(page: page, scheme: scheme) }
        .onChange(of: page.leave) { _, leave in if leave { dismiss() } }
        #if DEBUG
        .onDisappear { InboxImagesDemo.pageShown = false }
        #endif
        .task {
            page.images.opened(page.entryId)
            #if DEBUG
            InboxImagesDemo.pageShown = true
            if InboxImagesDemo.openWords {
                try? await Task.sleep(for: .milliseconds(700))
                page.openWords()
                InboxImagesDemo.pickDemoWords(page)
            }
            #endif
        }
    }

    // MARK: Top

    private func topRow(_ image: InboxImage?, listed: Bool) -> some View {
        HStack(spacing: 4) {
            Button { dismiss() } label: {
                YoinIcon("back", size: 22)
                    .foregroundStyle(scheme.onSurface)
                    .frame(width: 40, height: 40)
                    .contentShape(.circle)
            }
            .buttonStyle(.plain).pointerHighlight()
            .yGlassEffect(.regular.interactive(), in: .circle)
            .frame(width: 48, height: 48)
            .accessibilityLabel(InboxCopy.fullBack)
            Text(image.map(InboxImageName.of) ?? "")
                .yoinRole(Tokens.type.titleLarge)
                .foregroundStyle(scheme.onSurface)
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let image, listed { menu(image) }
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
    }

    private func menu(_ image: InboxImage) -> some View {
        Menu {
            if let text = image.text, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Button { page.copy(text) } label: { Label { Text(InboxImageCopy.copyText) } icon: { YoinIcon("copy") } }
            }
            Button { page.reread() } label: { Label { Text(InboxImageCopy.reread) } icon: { YoinIcon("refresh") } }
                .disabled(image.reading == .working)
            if image.textState != .cleared && image.reading != .working {
                Button { page.clearReading() } label: {
                    Label { Text(InboxImageCopy.clear) } icon: { YoinIcon("delete_sweep") }
                }
            }
            Button { page.archive() } label: { Label { Text(InboxCopy.archive) } icon: { YoinIcon("folder") } }
        } label: {
            YoinIcon("more_horizontal", size: 22)
                .foregroundStyle(scheme.onSurface)
                .frame(width: 40, height: 40)
                .contentShape(.circle)
        }
        .buttonStyle(.plain).pointerHighlight()
        .yGlassEffect(.regular.interactive(), in: .circle)
        .frame(width: 48, height: 48)
        .accessibilityLabel(InboxImageCopy.more)
    }

    // MARK: The picture

    private func picture(_ image: InboxImage, maxHeight: CGFloat?) -> some View {
        InboxImagePicture(image: image, highlight: page.highlight, maxHeight: maxHeight, scheme: scheme)
    }

    // MARK: The panel

    @ViewBuilder
    private func panel(_ image: InboxImage) -> some View {
        let wordsFirst = !image.modelRead
        let found = image.foundSongs
        let review = image.reviewSongs
        let notFound = image.shownSongs.filter { $0.state == .notFound || ($0.mediaId == nil && $0.state != .unlooked) }
        let unlooked = image.shownSongs.filter { $0.state == .unlooked }
        let noAccount = image.reading == .unreached && InboxCoordinator.shared.accounts().isEmpty
        VStack(alignment: .leading, spacing: 0) {
            privacyLine(image)
            if wordsFirst { tools(image).padding(.top, 12) }
            if !found.isEmpty {
                section(InboxImageCopy.sectionFound)
                ForEach(found) { songRow($0) }
            }
            if !review.isEmpty {
                section(InboxImageCopy.sectionReview)
                Text(InboxImageCopy.sectionReviewBody)
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .padding(.bottom, 4)
                ForEach(review) { songRow($0) }
            }
            if !notFound.isEmpty {
                section(InboxImageCopy.sectionNotFound)
                ForEach(notFound) { notFoundRow($0) }
            }
            // The names no account could be asked about yet: why, the way on, then the names.
            if let quiet = noAccount ? InboxImageCopy.noAccount : quiet(image) {
                Text(quiet)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 12)
            }
            if (image.reading == .unreached && !noAccount) || (image.reading == .done && !image.shownSongs.isEmpty && found.isEmpty) {
                Button { page.lookAgain() } label: {
                    HStack(spacing: 8) {
                        YoinIcon("refresh", size: 18)
                        Text(InboxImageCopy.lookAgain).yoinRole(Tokens.type.labelLarge)
                    }
                    .foregroundStyle(scheme.primary)
                    .frame(minHeight: 44)
                    .contentShape(.rect)
                }
                .buttonStyle(PressScale())
                .padding(.top, 4)
            }
            if !unlooked.isEmpty {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(unlooked) { notFoundRow($0) }
                }
                .padding(.top, 8)
            }
            if !wordsFirst { tools(image).padding(.top, 16) }
        }
        .animation(Yoin.spatial, value: image.songs)
    }

    private func quiet(_ image: InboxImage) -> String? {
        switch image.textState {
        case .none: return InboxImageCopy.noTextBody
        case .cleared: return InboxImageCopy.clearedBody
        case .failed: return InboxImageCopy.failedBody
        case .read where image.reading == .unreached: return InboxImageCopy.unreached
        default: return image.reading == .done && image.shownSongs.isEmpty ? InboxImageCopy.noneBody : nil
        }
    }

    /// 文字在本机识别，不上传; or, when the names were (or are being) asked of the AI service in Settings, that the
    /// text goes there.
    private func privacyLine(_ image: InboxImage) -> some View {
        let cloud = image.textSent || (image.reading == .working && page.images.names.willUseCloud)
        return HStack(spacing: 6) {
            YoinIcon(cloud ? "send" : "lock", size: 14).foregroundStyle(scheme.onSurfaceVariant)
            Text(cloud ? InboxImageCopy.privacyCloud : InboxImageCopy.privacy)
                .yoinRole(Tokens.type.labelMedium)
                .foregroundStyle(scheme.onSurfaceVariant)
                .frame(maxWidth: .infinity, alignment: .leading)
            if image.reading == .working {
                Text(image.text == nil ? InboxImageCopy.reading : InboxImageCopy.looking)
                    .yoinRole(Tokens.type.labelMedium)
                    .foregroundStyle(scheme.primary)
                ProgressView().controlSize(.small)
            }
        }
        .padding(.vertical, 4)
    }

    private func section(_ text: String) -> some View {
        Text(text)
            .yoinRole(Tokens.type.titleSmall)
            .foregroundStyle(scheme.onSurface)
            .padding(.top, 16)
            .padding(.bottom, 4)
            .accessibilityAddTraits(.isHeader)
    }

    /// A song found (or likely): cover (tap plays), title and artist (tap lights its words on the picture), then
    /// 收进资料库 (a faint tick once in) and ✕ to tear it off. A likely one also has 就是这首 and 改.
    private func songRow(_ song: ImageSong) -> some View {
        HStack(spacing: 0) {
            Button { page.play(song.key) } label: {
                CoverArt(palette: ImageSongCovers.palette(song, store: model.store, activeId: model.profiles.activeId),
                         cornerRadius: 0)
                    .frame(width: 52, height: 52)
                    .clipShape(.circle)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel("\(InboxOriginalCopy.play) \(song.title ?? song.candidateTitle)")
            VStack(alignment: .leading, spacing: 1) {
                Text(song.title ?? song.candidateTitle)
                    .yoinRole(Tokens.type.titleMedium)
                    .foregroundStyle(scheme.onSurface)
                    .lineLimit(1)
                let line = [song.artist, page.accountName(song.profileId).map(InboxImageCopy.inAccount)]
                    .compactMap { $0 }.filter { !$0.isEmpty }
                if !line.isEmpty {
                    Text(line.joined(separator: "  "))
                        .yoinRole(Tokens.type.bodySmall)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .lineLimit(1)
                }
                if song.state == .review {
                    HStack(spacing: 6) {
                        smallAction(InboxImageCopy.confirm) { page.confirm(song.key) }
                        smallAction(InboxImageCopy.fix) { page.openFix(song.key) }
                    }
                    .padding(.top, 4)
                }
            }
            .padding(.leading, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(.rect)
            .onTapGesture { page.light(song.key) }
            if song.state == .found {
                iconButton("edit", InboxImageCopy.fix, tint: scheme.onSurfaceVariant) { page.openFix(song.key) }
            }
            saveButton(saved: song.saved) { page.save(song.key) }
            iconButton("close", InboxImageCopy.tearOff, tint: scheme.onSurfaceVariant) { page.tearOff(song.key) }
        }
        .frame(minHeight: 64)
        .padding(.vertical, 4)
        .transition(.opacity)
    }

    /// A name read but not found: the words, 改 (pick the song for it here) and Yoin's Search.
    private func notFoundRow(_ song: ImageSong) -> some View {
        HStack(spacing: 0) {
            YoinIcon("music_note", size: 18)
                .foregroundStyle(scheme.onSurfaceVariant)
                .frame(width: 36, height: 36)
                .background(scheme.surfaceContainerHigh, in: .circle)
            Text(song.query)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(scheme.onSurfaceVariant)
                .lineLimit(1)
                .padding(.leading, 12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(.rect)
                .onTapGesture { page.light(song.key) }
            smallAction(InboxImageCopy.fix) { page.openFix(song.key) }
            iconButton("search", InboxImageCopy.elsewhere, tint: scheme.primary) { page.searchElsewhere(song.query, model: model) }
            iconButton("close", InboxImageCopy.tearOff, tint: scheme.onSurfaceVariant) { page.tearOff(song.key) }
        }
        .frame(minHeight: 52)
        .padding(.vertical, 2)
        .transition(.opacity)
    }

    // MARK: 选词 and Lens

    /// 选词 as a wide pill with Google Lens as a round button beside it (51's sketch, 2026-12-16). A picture with no
    /// words has only Lens, as a pill of its own.
    @ViewBuilder
    private func tools(_ image: InboxImage) -> some View {
        let hasWords = image.textState != .none && !(image.text ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        if !hasWords {
            Button { lens(image) } label: {
                HStack(spacing: 10) {
                    YoinIcon("camera", size: 20)
                    Text(InboxImageCopy.toolsLens).yoinRole(Tokens.type.titleMedium)
                }
                .foregroundStyle(image.reading == .noText ? scheme.onPrimary : scheme.onSecondaryContainer)
                .padding(.horizontal, 22)
                .frame(height: InboxWordPicker.pillHeight)
                .background(image.reading == .noText ? scheme.primary : scheme.secondaryContainer, in: .capsule)
            }
            .buttonStyle(PressScale())
        } else {
            HStack(alignment: .top, spacing: 10) {
                InboxWordPicker(page: page, scheme: scheme, primary: !image.modelRead || image.foundSongs.isEmpty,
                                onGoogle: { page.google($0) }, onCopy: { page.copy($0) })
                    .id("words")
                if page.words == nil {
                    Button { lens(image) } label: {
                        YoinIcon("camera", size: 24)
                            .foregroundStyle(scheme.onSecondaryContainer)
                            .frame(width: InboxWordPicker.pillHeight, height: InboxWordPicker.pillHeight)
                            .background(scheme.secondaryContainer, in: .circle)
                    }
                    .buttonStyle(PressScale())
                    .accessibilityLabel(InboxImageCopy.toolsLens)
                    .transition(.scale(scale: 0.4).combined(with: .opacity))
                }
            }
        }
    }

    /// Google Lens: the picture handed over through the share sheet, where the Google app takes it (its 用 Google
    /// 搜索 / Lens extension). iOS has no way to open Lens on a given picture directly.
    private func lens(_ image: InboxImage) {
        let url = InboxImages.shared.url(image)
        if !ShareExport.present(file: url, caption: nil, anchor: nil, completion: { _ in }) {
            PlaylistActions.shared.show(InboxImageCopy.lensFailed)
        }
    }

    // MARK: The dock

    /// The search field: sent, its words open in Yoin's Search and the page goes (no results here).
    private var dock: some View {
        InboxLightField(text: $page.dockQuery, placeholder: InboxImageCopy.searchHint, scheme: scheme,
                        focused: $dockFocused) {
            dockFocused = false
            page.submitDock(model: model)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(scheme.surfaceContainerLow.ignoresSafeArea(edges: .bottom))
    }

    // MARK: Pieces

    private func smallAction(_ label: String, action: @escaping () -> Void) -> some View {
        InboxSmallAction(label: label, scheme: scheme, action: action)
    }

    private func iconButton(_ icon: String, _ label: String, tint: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            YoinIcon(icon, size: 22).foregroundStyle(tint).frame(width: 44, height: 48).contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(label)
    }

    private func saveButton(saved: Bool, action: @escaping () -> Void) -> some View {
        InboxSaveButton(saved: saved, scheme: scheme, action: action)
    }
}

struct InboxSaveButton: View {
    var saved: Bool
    var scheme: CoverScheme
    var action: () -> Void

    var body: some View {
        Group {
            if saved {
                YoinIcon("library_added", size: 22)
                    .foregroundStyle(scheme.primary.opacity(0.6))
                    .frame(width: 48, height: 48)
                    .accessibilityLabel(InboxImageCopy.saved)
            } else {
                Button(action: action) {
                    YoinIcon("library_add", size: 20)
                        .foregroundStyle(scheme.onSecondaryContainer)
                        .frame(width: 40, height: 40)
                        .background(scheme.secondaryContainer, in: .circle)
                        .frame(width: 48, height: 48)
                        .contentShape(.circle)
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(InboxImageCopy.save)
            }
        }
        .sensoryFeedback(.success, trigger: saved) { _, now in now }
    }
}

struct InboxSmallAction: View {
    var label: String
    var scheme: CoverScheme
    var action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(label)
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(scheme.onSecondaryContainer)
                .padding(.horizontal, 12)
                .frame(height: 32)
                .background(scheme.secondaryContainer, in: .capsule)
                .frame(minHeight: 40)
                .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
    }
}

/// The light search field: one line, a search key on the keyboard and (with [send]) beside it.
struct InboxLightField: View {
    @Binding var text: String
    var placeholder: String
    var scheme: CoverScheme
    var focused: FocusState<Bool>.Binding
    var send = true
    var onSubmit: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            HStack(spacing: 10) {
                YoinIcon("search", size: 20).foregroundStyle(scheme.onSurfaceVariant)
                TextField(placeholder, text: $text)
                    .yoinRole(Tokens.type.bodyLarge)
                    .foregroundStyle(scheme.onSurface)
                    .submitLabel(.search)
                    .focused(focused)
                    .onSubmit(onSubmit)
                ClearSearchButton(text: $text, color: scheme.onSurfaceVariant)
            }
            .padding(.leading, 16)
            .padding(.trailing, text.isEmpty ? 16 : 8)
            .frame(height: 48)
            .background(focused.wrappedValue ? scheme.surfaceContainerHighest : scheme.surfaceContainerHigh, in: .capsule)
            if send {
                let empty = text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                Button(action: onSubmit) {
                    YoinIcon("send", size: 22)
                        .foregroundStyle(scheme.onSurface)
                        .frame(width: 44, height: 48)
                        .contentShape(.rect)
                }
                .buttonStyle(PressScale())
                .disabled(empty)
                .opacity(empty ? 0.38 : 1)
                .accessibilityLabel(InboxImageCopy.search)
            }
        }
    }
}

/// The songs 改's search found, each with play (its cover); a tap on its words picks it. Nothing found: the words in
/// Yoin's Search instead.
struct InboxImageResults: View {
    var search: ImageSearchUI
    var page: InboxImagePageModel
    var scheme: CoverScheme
    var onPick: (ImageHitUI) -> Void

    @Environment(AppModel.self) private var model

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if search.running {
                ProgressView().frame(maxWidth: .infinity).frame(height: 56)
            } else if search.searched {
                if search.noAccount {
                    quiet(InboxImageCopy.noAccount)
                } else if search.failed {
                    SearchFailureLine(message: InboxRecognizeCopy.failedNetwork, scheme: scheme) { page.runFix() }
                } else if search.hits.isEmpty {
                    HStack {
                        quiet(InboxImageCopy.fixNone)
                        Spacer(minLength: 8)
                        InboxSmallAction(label: InboxImageCopy.elsewhere, scheme: scheme) {
                            page.searchElsewhere(search.query, model: model)
                        }
                    }
                } else {
                    ForEach(search.hits) { hitRow($0) }
                }
            }
        }
        .padding(.bottom, search.running || search.searched ? 6 : 0)
        .animation(Yoin.spatial, value: search)
    }

    private func quiet(_ text: String) -> some View {
        Text(text).yoinRole(Tokens.type.bodyMedium).foregroundStyle(scheme.onSurfaceVariant).padding(.vertical, 12)
    }

    private func hitRow(_ hit: ImageHitUI) -> some View {
        let palette = hit.hit.artworkUrl.flatMap(URL.init(string:)).map { AppleMusicMapping.palette($0, key: hit.id) }
            ?? (hit.hit.coverKey != nil && hit.hit.profileId == model.profiles.activeId && model.store.mapping != nil
                ? model.store.placeholderPalette(coverId: hit.hit.coverKey) : AppleMusicMapping.palette(nil, key: hit.id))
        let title = hit.hit.title ?? ""
        let labels = hit.tags.compactMap(Self.tagLabel)
        let info = VStack(alignment: .leading, spacing: 1) {
            HStack(spacing: 6) {
                Text(title).yoinRole(Tokens.type.titleSmall).foregroundStyle(scheme.onSurface).lineLimit(1)
                ForEach(labels, id: \.self) { label in
                    Text(label)
                        .yoinRole(Tokens.type.labelSmall)
                        .foregroundStyle(scheme.onTertiaryContainer)
                        .padding(.horizontal, 5)
                        .padding(.vertical, 1)
                        .background(scheme.tertiaryContainer, in: .rect(cornerRadius: 4))
                }
            }
            let line = [hit.hit.artist, hit.hit.album, hit.accountName.map(InboxImageCopy.inAccount)]
                .compactMap { $0 }.filter { !$0.isEmpty }
            Text(line.joined(separator: "  "))
                .yoinRole(Tokens.type.bodySmall)
                .foregroundStyle(scheme.onSurfaceVariant)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        return HStack(spacing: 12) {
            Button { page.playHit(hit) } label: {
                CoverArt(palette: palette, cornerRadius: 0).frame(width: 44, height: 44).clipShape(.circle)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(title.isEmpty ? InboxOriginalCopy.play : "\(InboxOriginalCopy.play) \(title)")
            Button { onPick(hit) } label: {
                info.contentShape(.rect)
            }
            .buttonStyle(.plain)
        }
        .frame(minHeight: 56)
        .padding(.vertical, 2)
        .accessibilityElement(children: .contain)
    }

    static func tagLabel(_ tag: String) -> String? {
        switch tag {
        case "live": InboxImageCopy.tagLive
        case "cover": InboxImageCopy.tagCover
        case "remix": InboxImageCopy.tagRemix
        default: nil
        }
    }
}

/// 改: pick the right song for one name, searching the words read (editable).
struct InboxImageFixSheet: View {
    @Bindable var page: InboxImagePageModel
    var scheme: CoverScheme
    @FocusState private var focused: Bool

    var body: some View {
        ScrollView {
            if let search = page.fix?.search {
                InboxImageResults(search: search, page: page, scheme: scheme) { page.pickFix($0) }
                    .padding(.horizontal, 16)
            }
        }
        .sheetHead(page: scheme.surfaceContainerLow, titleInsets: (20, 64)) {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text(InboxImageCopy.fixTitle).yoinRole(Tokens.type.titleLarge).foregroundStyle(scheme.onSurface)
                    Spacer()
                }
                .padding(.top, 20)
                InboxLightField(text: Binding(get: { page.fix?.search.query ?? "" }, set: { page.fix?.search.query = $0 }),
                                placeholder: InboxImageCopy.searchHint, scheme: scheme, focused: $focused) { page.runFix() }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 8)
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .background(scheme.surfaceContainerLow.ignoresSafeArea())
    }
}

/// The picture at the page's width, the lines of the songs found faintly underlined and the tapped song's lit for a
/// moment. [maxHeight]: a long screenshot shows its top.
struct InboxImagePicture: View {
    var image: InboxImage
    var highlight: String?
    var maxHeight: CGFloat?
    var scheme: CoverScheme

    @State private var width: CGFloat = 0

    var body: some View {
        let matched = image.matchedLines
        let lit = Set(image.songs.first { $0.key == highlight }?.lines ?? [])
        let full = width * image.aspect
        let shown = maxHeight.map { min(full, $0) } ?? full
        let scale = image.width > 0 ? width / CGFloat(image.width) : 1
        Color.clear
            .frame(maxWidth: .infinity)
            .frame(height: max(1, shown))
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            .overlay(alignment: .top) {
                ZStack(alignment: .topLeading) {
                    InboxPicture(url: InboxImages.shared.url(image), maxPixel: 1600, scheme: scheme)
                        .frame(width: width, height: full)
                    Canvas { ctx, _ in
                        for (i, line) in image.lines.enumerated() {
                            let box = CGRect(x: CGFloat(line.left) * scale, y: CGFloat(line.top) * scale,
                                             width: CGFloat(line.right - line.left) * scale,
                                             height: CGFloat(line.bottom - line.top) * scale)
                            if lit.contains(i) {
                                ctx.fill(Path(roundedRect: box.insetBy(dx: -4, dy: -4), cornerRadius: 8),
                                         with: .color(scheme.primary.opacity(0.22)))
                            }
                            if matched.contains(i) {
                                var p = Path()
                                p.move(to: CGPoint(x: box.minX, y: box.maxY + 2))
                                p.addLine(to: CGPoint(x: box.maxX, y: box.maxY + 2))
                                ctx.stroke(p, with: .color(scheme.primary.opacity(0.55)), lineWidth: 2)
                            }
                        }
                    }
                    .frame(width: width, height: full)
                    .allowsHitTesting(false)
                }
            }
            .clipShape(.rect(cornerRadius: 16, style: .continuous))
            .background(scheme.surfaceContainerHigh, in: .rect(cornerRadius: 16, style: .continuous))
            .animation(Yoin.effects, value: highlight)
            .accessibilityElement()
            .accessibilityLabel(InboxImageName.of(image))
            .accessibilityAddTraits(.isImage)
    }
}
