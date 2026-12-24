import AVFoundation
import SwiftUI
import YoinShared
import VisionKit

/// A barcode result in the "+" sheet (Android InboxHitUi).
struct InboxHit: Hashable, Identifiable {
    var key: String
    var kind: InboxKind
    var title: String
    var line: String
    var palette: CoverPalette
    var draft: InboxDraft
    var id: String { key }
    var dedupeKey: String { InboxDedupe.key(draft.kind, draft.title, draft.artist) }
}

/// What 粘贴链接 found wrong (Android InboxPasteProblem).
enum InboxPasteProblem: Equatable {
    /// The clipboard held no music link: the field opens to paste one into.
    case clipboardHasNoLink
    /// Text pasted into the field held no music link (said in the error colour).
    case noLink
    /// A link Yoin reads but doesn't keep (Inbox phase 2): a share on the listener's own server, a link into a
    /// Navidrome web app, a share that is gone.
    case refused(ShareRefusal)

    /// What the field says (Android PasteLink's line for each problem).
    var text: String {
        switch self {
        case .clipboardHasNoLink: InboxCopy.pasteClipboardEmpty
        case .noLink: InboxCopy.pasteNoLink
        case .refused(.ownServer): InboxOriginalCopy.refusalBody(.ownServer)
        case .refused(let why): InboxOriginalCopy.refusalTitle(why)
        }
    }
}

/// A pasted link, kept (Android ShareToInboxState.Kept in the sheet): the receipt follows its read.
struct InboxPasted: Equatable {
    /// The row it went to; once read, the row it ended up in (an entry kept another way, when it was the same).
    var entryId: String
    /// It was in the Inbox already: "Already in your Inbox".
    var again: Bool
    /// The music link kept; nil for a Navidrome public share (Inbox phase 2: no link Yoin opens, it plays as it is).
    var link: OpenInLink?
    /// Its read is under way.
    var reading: Bool
}

/// The "+" sheet's state (Android InboxSheetState / InboxViewModel's sheet half): a pasted link (YOI-63) and the
/// barcode lookup. Searching is Library's (#531: "Add to Inbox" in its menus).
@MainActor
@Observable
final class InboxSheetModel {
    enum Mode: Equatable { case pick, link, barcode, identify, textList }
    enum Barcode: Equatable {
        case idle, scanning, looking(String), found(String, InboxHit), none(String)
        /// MusicBrainz couldn't be reached (offline, timed out, a server error): the same code can be tried again.
        case failed(String)
    }

    var mode: Mode = .pick
    /// 粘贴链接 is a field: the clipboard held no music link.
    private(set) var pasteField = false
    private(set) var pasteProblem: InboxPasteProblem?
    private(set) var pasted: InboxPasted?
    var barcode: Barcode = .idle
    /// What `.textList` confirms: pasted text with no music link that reads as a song list (#yoin:#120).
    var textList: InboxTextListDraft?

    @ObservationIgnored private var pasteTask: Task<Void, Never>?
    @ObservationIgnored private var barcodeTask: Task<Void, Never>?
    @ObservationIgnored var lookup: @Sendable (String) async throws -> BarcodeRelease?
    /// Share to Yoin's pipeline (`ShareToInbox.keep`): a pasted link goes in as a shared one.
    @ObservationIgnored var keep: @MainActor (String) -> ShareToInbox.Kept
    /// Why a share read late wasn't kept after all (`ShareToInbox.refusal(for:)`).
    @ObservationIgnored var refusal: @MainActor (String) -> ShareRefusal? = { ShareToInbox.shared.refusal(for: $0) }
    /// Keeps a confirmed text list (`InboxCoordinator.keepTextPlaylist`): name, artist line, the ticked songs.
    @ObservationIgnored var keepText: @MainActor (String, String, [InboxPlaylistTrack]) -> Void = { name, artists, tracks in
        InboxCoordinator.shared.keepTextPlaylist(name: name, artistLine: artists, tracks: tracks)
    }

    init(lookup: @escaping @Sendable (String) async throws -> BarcodeRelease? = { code in
        try await MusicBrainzBarcodeClient.shared.release(code)
    }, keep: @escaping @MainActor (String) -> ShareToInbox.Kept = { ShareToInbox.shared.keep($0) }) {
        self.lookup = lookup
        self.keep = keep
    }

    /// 粘贴链接 (YOI-63, Android `pasteLink`): [text] is what the clipboard held (read on the tap; nil when it held
    /// nothing) or what was pasted into the field ([fromField]). A music link in it goes into the Inbox exactly as
    /// sharing it in does (kept first, then read; a playlist is one entry; the same item again is "Already in your
    /// Inbox") and the sheet shows the receipt, which follows the read. No link, but text that reads as a song list
    /// (#yoin:#120): the confirm page (`.textList`). Neither: the field opens (or stays) and says why.
    func paste(_ text: String?, fromField: Bool = false) {
        pasteTask?.cancel()
        let pastedText = (text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let noLink: InboxPasteProblem = fromField ? .noLink : .clipboardHasNoLink
        guard !pastedText.isEmpty else {
            pasteField = true
            pasteProblem = fromField ? nil : noLink
            return
        }
        let kept = keep(pastedText)
        if case .refused(let why) = kept.outcome {
            pasteField = true
            pasteProblem = .refused(why)
            return
        }
        guard case let .saved(entryId, again) = kept.outcome, kept.link != nil || kept.navidrome else {
            if let list = InboxTextListDraft.parse(pastedText) {
                textList = list
                pasteField = false
                pasteProblem = nil
                mode = .textList
                return
            }
            pasteField = true
            pasteProblem = noLink
            return
        }
        pasted = InboxPasted(entryId: entryId, again: again, link: kept.link, reading: kept.reading != nil)
        pasteField = false
        pasteProblem = nil
        mode = .link
        guard let reading = kept.reading else { return }
        pasteTask = Task { [weak self] in
            let id = await reading.value
            guard let self, !Task.isCancelled, var shown = pasted, shown.entryId == entryId else { return }
            // A Navidrome share that turned out gone, or no share at all (Inbox phase 2): nothing kept, the field says why.
            if kept.navidrome, id == nil, InboxStore.shared.entry(entryId) == nil {
                pasted = nil
                mode = .pick
                pasteField = true
                pasteProblem = refusal(entryId).map(InboxPasteProblem.refused) ?? .noLink
                return
            }
            if let id { shown.entryId = id }
            shown.reading = false
            pasted = shown
        }
    }

    /// Keeps the confirm page's ticked songs as one playlist entry named [name]; false when none is ticked.
    @discardableResult
    func keepTextList(name: String, artistLine: String) -> Bool {
        guard let tracks = textList?.tracks, !tracks.isEmpty else { return false }
        keepText(name, artistLine, tracks)
        textList = nil
        return true
    }

    /// Typing in the paste field: what it said about the last paste goes.
    func clearPasteProblem() {
        if pasteProblem != nil { pasteProblem = nil }
    }

    func close() {
        pasteTask?.cancel()
        barcodeTask?.cancel()
    }

    /// Adds a barcode result (the sheet stays, the result reading 已在收件箱).
    func add(_ hit: InboxHit) {
        InboxCoordinator.shared.add(hit.draft)
    }

    /// A barcode read off an album: its release, as an album to add.
    func onBarcode(_ code: String) {
        barcodeTask?.cancel()
        mode = .barcode
        barcode = .looking(code)
        barcodeTask = Task { [weak self] in
            guard let self else { return }
            let next: Barcode
            do {
                next = try await lookup(code).map { .found(code, Self.barcodeHit(code, $0)) } ?? .none(code)
            } catch {
                next = .failed(code)
            }
            guard !Task.isCancelled else { return }
            barcode = next
        }
    }

    /// Try again after MusicBrainz couldn't be reached: the same code looked up again.
    func retryBarcode() {
        guard case .failed(let code) = barcode else { return }
        onBarcode(code)
    }

    static func barcodeHit(_ code: String, _ r: BarcodeRelease) -> InboxHit {
        let draft = InboxDraft(kind: .album, title: r.title, artist: r.artist, artworkUrl: r.coverUrl, upc: code,
                               origin: .scanned)
        return InboxHit(key: "barcode:\(code)", kind: .album, title: r.title,
                        line: [r.artist, r.year.map(String.init) ?? ""].filter { !$0.isEmpty }.joined(separator: " · "),
                        palette: AppleMusicMapping.palette(r.coverUrl.flatMap(URL.init(string:)), key: code), draft: draft)
    }
}

/// The line under 粘贴链接 (Android `linkSourcesLine`, owner's call on #528): the first four services whose links
/// Yoin reads now, the big four first (Spotify, Apple Music, QQ Music, NetEase Cloud Music, whichever are on), then
/// the rest as a count: "… NetEase Cloud Music and 5 more" (the rest) / 「…网易云音乐等 9 个平台的链接」 (all of
/// them). Built from the shared parser's services less those turned off in Magic links, so it can't drift.
struct InboxLinkSources: Equatable {
    var named: [OpenInLink.Service]
    var more: Int
    var total: Int

    static let leading: [OpenInLink.Service] = [.spotify, .appleMusic, .qqMusic, .netEaseMusic]
    static let namedCount = 4

    init(enabled: [OpenInLink.Service]) {
        var ordered: [OpenInLink.Service] = []
        for service in Self.leading + OpenInLink.Service.allCases where enabled.contains(service) && !ordered.contains(service) {
            ordered.append(service)
        }
        named = Array(ordered.prefix(Self.namedCount))
        more = ordered.count - named.count
        total = ordered.count
    }

    /// The line; nil with every service off.
    var text: String? {
        guard !named.isEmpty else { return nil }
        let names = named.map(\.displayName).joined(separator: InboxCopy.sourcesSeparator)
        return more == 0 ? InboxCopy.sources(names) : InboxCopy.sourcesMore(names, more: more, total: total)
    }
}

/// The Inbox's "+" (Android InboxAddSheet, YOI-63): the ways in. 粘贴链接 (for when a music app's share sheet didn't
/// offer Yoin: the link goes in as sharing it does, and the sheet shows the receipt, then leaves), with the line of
/// services it reads; 识别歌曲 (ShazamKit); and 扫描专辑条码 (VisionKit's data scanner reads an EAN / UPC;
/// MusicBrainz names the album). Searching is Library's: a result goes in from its menu.
struct InboxAddSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var sheet = InboxSheetModel()
    /// What is typed or pasted into 粘贴链接's field.
    @State private var typed = ""
    /// The barcode typed by hand.
    @State private var digits = ""
    /// The camera scanner, or the digits field when there is none (re-read as camera access changes).
    @State private var scanner: InboxScannerState = InboxCameraGate().now
    @FocusState private var pasteFocused: Bool
    /// 识别歌曲 while it is on (the sheet is the recognition then).
    @State private var recognize: InboxRecognizeModel?
    /// The pick and receipt panes' own height: the sheet fits them (the barcode pane and recognition take it all).
    @State private var fitted: CGFloat = 0
    /// Touches on the receipt: each one holds off its leaving.
    @State private var touches = 0
    /// The receipt has waited long enough for a slow read: it may leave all the same.
    @State private var waitedOut = false
    var initialMode: InboxSheetModel.Mode = .pick
    /// Opened from the Inbox widget's Paste link: the clipboard is read once Yoin is in front (iOS only lets the
    /// app in front read it, and may ask to allow it), and the receipt or the field follows.
    var pasteOnOpen = false
    /// Screenshots (DEBUG): a paste as if it came off the clipboard (`-inboxSheetDemo paste|pastefield|pastebad`).
    var demoPaste: (text: String?, fromField: Bool)? = nil

    /// The receipt leaves about 2.5 s after it settles with no touch (Android `LeaveWhenIdle`, the share sheet's
    /// own timing); a read slower than [readWait] doesn't hold it up.
    static let idleLeave: Duration = .milliseconds(2500)
    static let readWait: Duration = .seconds(8)

    /// The sheet's way in for a widget key.
    static func mode(_ way: WidgetLink.InboxWay) -> InboxSheetModel.Mode {
        switch way {
        case .add, .paste: .pick
        case .identify: InboxFeatures.recognitionEnabled ? .identify : .pick
        case .scan: .barcode
        }
    }

    /// The widget's paste, still to read (once Yoin is in front).
    @State private var pendingPaste = false

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark) : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    private var listed: Set<String> { InboxStore.shared.listedKeys }

    private var fits: Bool { sheet.mode == .pick || sheet.mode == .link }

    var body: some View {
        Group {
            if sheet.mode == .identify, let recognize {
                InboxRecognizeView(model: recognize, scheme: scheme, dark: colorScheme == .dark,
                                   onNotNow: { closeIdentify() },
                                   onAdded: { dismiss() })
                    .transition(.opacity)
            } else {
                content
            }
        }
        .animation(Yoin.effects, value: sheet.mode == .identify)
        .presentationDetents(fits && fitted > 0 ? [.height(fitted)] : [.large])
        .presentationDragIndicator(.visible)
        .onDisappear { recognize?.stop() }
    }

    private func openIdentify() {
        pasteFocused = false
        let model = InboxRecognizeModel()
        recognize = model
        sheet.mode = .identify
        model.begin()
    }

    private func closeIdentify() {
        recognize?.stop()
        recognize = nil
        sheet.mode = .pick
    }

    private var content: some View {
        VStack(alignment: .leading, spacing: 0) {
            switch sheet.mode {
            case .pick:
                pick.transition(.opacity)
            case .link:
                receipt.transition(.opacity.combined(with: .scale(scale: 0.96, anchor: .top)))
            case .textList:
                if sheet.textList != nil {
                    InboxTextListView(draft: Binding(get: { sheet.textList ?? InboxTextListDraft(name: nil, songs: []) },
                                                     set: { sheet.textList = $0 }),
                                      scheme: scheme) { name, artistLine in
                        if sheet.keepTextList(name: name, artistLine: artistLine) { dismiss() }
                    }
                    .transition(.opacity)
                }
            case .barcode:
                title
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) { barcodePane }
                        .padding(.vertical, 12)
                }
                .transition(.opacity)
            case .identify:
                EmptyView()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: fits ? nil : .infinity, alignment: .top)
        .animation(Yoin.spatial, value: sheet.mode)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height in
            guard fits, height > 0 else { return }
            withAnimation(Yoin.spatial) { fitted = height }
        }
        .frame(maxHeight: .infinity, alignment: .top)
        .background(scheme.surfaceContainerLow.ignoresSafeArea())
        .onAppear {
            if initialMode == .identify { return openIdentify() }
            sheet.mode = initialMode
            if initialMode == .barcode { sheet.barcode = .scanning }
            #if DEBUG
            if InboxDemo.sheet == "barcodefailed" { sheet.barcode = .failed("0724385522925") }
            #endif
            if let demoPaste { sheet.paste(demoPaste.text, fromField: demoPaste.fromField) }
            if pasteOnOpen { pendingPaste = true }
        }
        .onChange(of: PasteLaunch(pending: pendingPaste, active: scenePhase == .active), initial: true) { _, now in
            guard now.pending, now.active else { return }
            pendingPaste = false
            readClipboard()
        }
        .onDisappear { sheet.close() }
        // The camera, asked for once when the barcode pane opens; read again on coming back (from Settings, say),
        // so a camera turned off goes to the digits field and one turned on to the scanner.
        .task(id: sheet.mode == .barcode) {
            guard sheet.mode == .barcode else { return }
            await checkScanner(ask: true)
        }
        .onChange(of: scenePhase) { _, phase in
            guard phase == .active else { return }
            Task { await checkScanner(ask: false) }
        }
        // The receipt waits for a slow read only so long.
        .task(id: sheet.mode == .link) {
            waitedOut = false
            guard sheet.mode == .link else { return }
            try? await Task.sleep(for: Self.readWait)
            if !Task.isCancelled { waitedOut = true }
        }
        // …and leaves once settled and left alone (not for VoiceOver: it stays until Done, as the share card does).
        .task(id: LeaveKey(settled: settled, touches: touches)) {
            guard settled, !UIAccessibility.isVoiceOverRunning else { return }
            try? await Task.sleep(for: Self.idleLeave)
            if !Task.isCancelled { dismiss() }
        }
    }

    private struct PasteLaunch: Equatable {
        var pending: Bool
        var active: Bool
    }

    private struct LeaveKey: Hashable {
        var settled: Bool
        var touches: Int
    }

    /// The receipt is settled: the link read (or not readable), or read for long enough.
    private var settled: Bool {
        guard sheet.mode == .link, let pasted = sheet.pasted else { return false }
        return !pasted.reading || waitedOut
    }

    private func checkScanner(ask: Bool) async {
        let state = await InboxCameraGate().check(ask: ask)
        guard state != scanner else { return }
        withAnimation(Yoin.spatial) { scanner = state }
    }

    private var title: some View {
        Text(InboxCopy.sheetTitle)
            .yoinRole(Tokens.type.titleLarge)
            .foregroundStyle(scheme.onSurface)
            .padding(.horizontal, 24)
            .padding(.top, 24)
            .padding(.bottom, 16)
    }

    // MARK: Pick

    private var pick: some View {
        VStack(alignment: .leading, spacing: 0) {
            title
            pasteLink.padding(.horizontal, 16)
            Spacer().frame(height: 16)
            if InboxFeatures.recognitionEnabled { identifyRow }
            scanRow
        }
        .padding(.bottom, 16)
        .fixedSize(horizontal: false, vertical: true)
    }

    /// 粘贴链接 (YOI-63), the small way in: a pill that reads the clipboard when tapped (iOS may ask to allow it; the
    /// system Paste control at its end pastes without asking); when that held no music link it is a field to paste
    /// one into instead, saying why. Under it, the services whose links Yoin reads.
    private var pasteLink: some View {
        VStack(alignment: .leading, spacing: 0) {
            Group {
                if sheet.pasteField { pasteFieldView } else { pastePill }
            }
            .transition(.opacity)
            if let problem = sheet.pasteProblem {
                Text(problem.text)
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(problem != .clipboardHasNoLink ? scheme.error : scheme.onSurfaceVariant)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, 16)
                    .padding(.top, 6)
                    .transition(.opacity.combined(with: .move(edge: .top)))
            }
            if let line = InboxLinkSources(enabled: OpenInSettings.shared.enabledServices).text {
                Text(line)
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, 16)
                    .padding(.top, 6)
            }
        }
        .animation(Yoin.spatial, value: sheet.pasteField)
        .animation(Yoin.spatial, value: sheet.pasteProblem)
    }

    private static let pasteHeight: CGFloat = 52

    private var pastePill: some View {
        HStack(spacing: 8) {
            Button(action: readClipboard) {
                HStack(spacing: 12) {
                    YoinIcon("link", size: 20).foregroundStyle(scheme.primary)
                    Text(InboxCopy.paste)
                        .yoinRole(Tokens.type.titleSmall)
                        .foregroundStyle(scheme.onSurface)
                        .lineLimit(1)
                    Spacer(minLength: 0)
                }
                .padding(.leading, 16)
                .frame(maxHeight: .infinity)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .sensoryFeedback(.selection, trigger: sheet.pasteField)
            // The system's Paste control: reads the clipboard on the tap, without asking.
            PasteButton(payloadType: PastedLink.self) { items in
                Task { @MainActor in sheet.paste(items.first?.text) }
            }
            .buttonBorderShape(.capsule)
            .labelStyle(.titleAndIcon)
            .tint(scheme.primary)
            .padding(.trailing, 8)
        }
        .frame(height: Self.pasteHeight)
        .background(scheme.surfaceContainerHighest, in: .capsule)
    }

    /// The field the pill becomes when the clipboard had no link: paste one, then add it (the keyboard's Done too).
    private var pasteFieldView: some View {
        let empty = typed.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return HStack(spacing: 12) {
            YoinIcon("link", size: 20).foregroundStyle(scheme.onSurfaceVariant)
            TextField(InboxCopy.pasteHint, text: $typed)
                .font(.gsf(16))
                .foregroundStyle(scheme.onSurface)
                .focused($pasteFocused)
                .keyboardType(.URL)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.done)
                .onSubmit(submitTyped)
                .onChange(of: typed) { sheet.clearPasteProblem() }
            Button(action: submitTyped) {
                YoinIcon("add", size: 22)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: 40, height: 40)
                    .background(scheme.secondaryContainer, in: .circle)
            }
            .buttonStyle(PressScale())
            .disabled(empty)
            .opacity(empty ? 0.38 : 1)
            .accessibilityLabel(InboxCopy.sheetAdd)
        }
        .padding(.leading, 16)
        .padding(.trailing, 6)
        .frame(height: Self.pasteHeight)
        .background(scheme.surfaceContainerHighest, in: .capsule)
        .onAppear { if demoPaste == nil { pasteFocused = true } }
    }

    /// The pill's tap: the clipboard read now, never ahead of it.
    private func readClipboard() {
        let board = UIPasteboard.general
        sheet.paste(board.string ?? board.url?.absoluteString)
    }

    private func submitTyped() {
        guard !typed.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        sheet.paste(typed, fromField: true)
    }

    /// 识别歌曲 (Android #488): the sheet becomes the recognition.
    private var identifyRow: some View {
        Button(action: openIdentify) {
            HStack(spacing: 16) {
                YoinIcon("mic", size: 24)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: 48, height: 48)
                    .background(scheme.secondaryContainer, in: .rect(cornerRadius: 14, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(InboxRecognizeCopy.title).yoinRole(Tokens.type.titleMedium).foregroundStyle(scheme.onSurface)
                    Text(InboxRecognizeCopy.hint).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 8)
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
    }

    private var scanRow: some View {
        Button {
            pasteFocused = false
            sheet.mode = .barcode
            sheet.barcode = .scanning
        } label: {
            HStack(spacing: 16) {
                YoinIcon("qr", size: 24)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: 48, height: 48)
                    .background(scheme.secondaryContainer, in: .rect(cornerRadius: 14, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(InboxCopy.scan).yoinRole(Tokens.type.titleMedium).foregroundStyle(scheme.onSurface)
                    Text(InboxCopy.scanHint).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 8)
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
    }

    // MARK: Receipt

    /// The pasted link, kept: the share sheet's receipt, in the sheet (Android `ShareToInboxSheetContent`, its
    /// "Find it in Library › Inbox" left out inside the Inbox). It leaves by itself once settled.
    private var receipt: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let pasted = sheet.pasted {
                InboxPastedReceipt(pasted: pasted, scheme: scheme, reduceMotion: reduceMotion,
                                   onOpen: { open(pasted) }, onDone: { dismiss() })
            }
        }
        .padding(.top, 28)
        .padding(.bottom, 16)
        .fixedSize(horizontal: false, vertical: true)
        .simultaneousGesture(DragGesture(minimumDistance: 0).onChanged { _ in touches += 1 })
    }

    /// 在 Yoin 中打开: the sheet goes, then the link opens through Open in Yoin's routing (no card), as its row does.
    private func open(_ pasted: InboxPasted) {
        // A Navidrome share has no link Yoin opens: its row is right there (Inbox phase 2).
        guard let link = InboxStore.shared.entry(pasted.entryId)?.linkUrl.flatMap(OpenInLink.findFirst) ?? pasted.link else {
            return dismiss()
        }
        dismiss()
        let openIn = model.openIn
        Task {
            try? await Task.sleep(for: .milliseconds(300))
            openIn.open(link)
        }
    }

    // MARK: Barcode

    private func sectionHeader(_ text: String) -> some View {
        Text(text)
            .yoinRole(Tokens.type.labelLarge)
            .foregroundStyle(scheme.onSurfaceVariant)
            .padding(.horizontal, 24)
            .padding(.top, 8)
            .padding(.bottom, 4)
    }

    private func hitRow(_ hit: InboxHit) -> some View {
        let inInbox = listed.contains(hit.dedupeKey)
        return HStack(spacing: 14) {
            InboxCover(kind: hit.kind, palette: hit.palette, size: 48, stroke: scheme.onSurface)
            VStack(alignment: .leading, spacing: 2) {
                Text(hit.title).yoinRole(Tokens.type.titleSmall).foregroundStyle(scheme.onSurface).lineLimit(1)
                Text(hit.kind == .album ? [InboxCopy.albumKind, hit.line].filter { !$0.isEmpty }.joined(separator: " · ") : hit.line)
                    .yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant).lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            addButton(hit, inInbox: inInbox)
        }
        .padding(.leading, 24)
        .padding(.trailing, 16)
        .padding(.vertical, 6)
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder
    private func addButton(_ hit: InboxHit, inInbox: Bool) -> some View {
        if inInbox {
            HStack(spacing: 4) {
                YoinIcon("check", size: 16)
                Text(InboxCopy.sheetAdded).yoinRole(Tokens.type.labelMedium)
            }
            .foregroundStyle(scheme.primary)
            .padding(.horizontal, 8)
            .transition(.opacity.combined(with: .scale(scale: 0.8)))
        } else {
            Button {
                withAnimation(Yoin.spatial) { sheet.add(hit) }
            } label: {
                YoinIcon("add", size: 22)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: 40, height: 40)
                    .background(scheme.secondaryContainer, in: .circle)
                    .frame(width: 48, height: 48)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(InboxCopy.sheetAdd)
            .sensoryFeedback(.success, trigger: inInbox)
        }
    }

    @ViewBuilder
    private var barcodePane: some View {
        switch sheet.barcode {
        case .idle, .scanning:
            switch scanner {
            case .scanner, .asking:
                Group {
                    if scanner == .scanner {
                        InboxBarcodeScanner(onCode: { code in sheet.onBarcode(code) },
                                            onUnavailable: { withAnimation(Yoin.spatial) { scanner = .digits } })
                    } else {
                        // The camera question is up: the scanner comes once it is answered.
                        scheme.surfaceContainerHigh
                    }
                }
                .frame(height: 320)
                .clipShape(.rect(cornerRadius: 24, style: .continuous))
                .padding(.horizontal, 16)
                Text(InboxCopy.scanHint)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .frame(maxWidth: .infinity)
                    .padding(.top, 12)
            case .digits:
                // No camera scanner here (a Mac, the simulator, an older iPad, the camera turned off): the digits
                // by hand.
                HStack(spacing: 12) {
                    YoinIcon("qr", size: 22).foregroundStyle(scheme.onSurfaceVariant)
                    TextField(InboxCopy.barcodeType, text: $digits)
                        .keyboardType(.numberPad)
                        .font(.gsf(16))
                        .foregroundStyle(scheme.onSurface)
                        .onSubmit { if let code = MusicBrainzBarcodeClient.normalize(digits) { sheet.onBarcode(code) } }
                    Button(InboxCopy.barcodeLookup) {
                        if let code = MusicBrainzBarcodeClient.normalize(digits) { sheet.onBarcode(code) }
                    }
                    .font(.gsf(14, .medium))
                    .foregroundStyle(scheme.primary)
                    .disabled(MusicBrainzBarcodeClient.normalize(digits) == nil)
                }
                .padding(.horizontal, 16)
                .frame(height: 56)
                .background(scheme.surfaceContainerHigh, in: .capsule)
                .padding(.horizontal, 16)
                Text(InboxCopy.scanHint)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .frame(maxWidth: .infinity)
                    .padding(.top, 12)
            }
        case .looking:
            ProgressView().frame(maxWidth: .infinity).padding(.top, 48)
        case .found(_, let hit):
            sectionHeader(InboxCopy.barcodeFound)
            hitRow(hit)
            scanAgain
        case .none:
            Text(InboxCopy.barcodeNone)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(scheme.onSurfaceVariant)
                .frame(maxWidth: .infinity)
                .padding(.top, 32)
            scanAgain
        case .failed:
            Text(InboxCopy.barcodeFailed)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(scheme.onSurfaceVariant)
                .frame(maxWidth: .infinity)
                .padding(.top, 32)
            Button { sheet.retryBarcode() } label: {
                Text("Try again")
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .padding(.horizontal, 24)
                    .frame(minHeight: 48)
                    .background(scheme.secondaryContainer, in: .capsule)
                    .contentShape(.capsule)
            }
            .buttonStyle(PressScale())
            .frame(maxWidth: .infinity)
            .padding(.top, 16)
            scanAgain
        }
    }

    private var scanAgain: some View {
        Button(InboxCopy.scanAgain) {
            digits = ""
            sheet.barcode = .scanning
        }
        .font(.gsf(14, .medium))
        .foregroundStyle(scheme.primary)
        .frame(maxWidth: .infinity)
        .padding(.top, 16)
    }
}

/// Whether the "+" sheet's barcode pane shows the camera scanner (Rebecca's review of #497).
enum InboxScannerState: Equatable {
    /// The camera works: VisionKit's scanner.
    case scanner
    /// The camera hasn't been asked for yet: asked when the pane opens, then the scanner or the digits field.
    case asking
    /// No scanner (no camera, a Mac, the simulator, camera access denied or restricted): the digits by hand.
    case digits
}

/// Camera access and VisionKit's scanner, read where the sheet decides between the scanner and typed digits: on
/// opening the barcode pane (asking once when undecided), on coming back to the app (Settings may have changed
/// it), and never cached, so a camera turned off falls back to the digits field and one turned on brings the
/// scanner back.
@MainActor
struct InboxCameraGate {
    var supported: () -> Bool = { DataScannerViewController.isSupported }
    var available: () -> Bool = { DataScannerViewController.isAvailable }
    var status: () -> AVAuthorizationStatus = { AVCaptureDevice.authorizationStatus(for: .video) }
    var requestAccess: () async -> Bool = { await AVCaptureDevice.requestAccess(for: .video) }

    nonisolated static func state(supported: Bool, status: AVAuthorizationStatus, available: Bool) -> InboxScannerState {
        guard supported else { return .digits }
        switch status {
        case .notDetermined: return .asking
        case .authorized: return available ? .scanner : .digits
        default: return .digits
        }
    }

    /// What to show now, without asking.
    var now: InboxScannerState { Self.state(supported: supported(), status: status(), available: available()) }

    /// What to show, asking for the camera first when it is undecided and [ask]; read again after the answer
    /// (`DataScannerViewController.isAvailable` follows it). Undecided and not asked: the digits field.
    func check(ask: Bool) async -> InboxScannerState {
        var state = now
        if state == .asking, ask {
            _ = await requestAccess()
            state = now
        }
        return state == .asking ? .digits : state
    }
}

/// VisionKit's live scanner for EAN / UPC barcodes; the first one read is handed over once. It starts once it is
/// on screen ([InboxScannerHost]); one that can't start says so ([onUnavailable]) and the sheet offers the digits.
struct InboxBarcodeScanner: UIViewControllerRepresentable {
    var onCode: (String) -> Void
    var onUnavailable: () -> Void = {}

    func makeUIViewController(context: Context) -> InboxScannerHost {
        let vc = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.ean13, .ean8, .upce])],
                                           qualityLevel: .balanced, recognizesMultipleItems: false,
                                           isHighFrameRateTrackingEnabled: false, isHighlightingEnabled: true)
        vc.delegate = context.coordinator
        let host = InboxScannerHost(scanner: vc)
        let coordinator = context.coordinator
        host.onUnavailable = { [weak coordinator] in coordinator?.onUnavailable() }
        return host
    }

    func updateUIViewController(_ host: InboxScannerHost, context: Context) {
        context.coordinator.onCode = onCode
        context.coordinator.onUnavailable = onUnavailable
    }

    static func dismantleUIViewController(_ host: InboxScannerHost, coordinator: Coordinator) {
        host.scanner.stopScanning()
    }

    func makeCoordinator() -> Coordinator { Coordinator(onCode: onCode, onUnavailable: onUnavailable) }

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        var onCode: (String) -> Void
        var onUnavailable: () -> Void
        private var done = false

        init(onCode: @escaping (String) -> Void, onUnavailable: @escaping () -> Void) {
            self.onCode = onCode
            self.onUnavailable = onUnavailable
        }

        func dataScanner(_ scanner: DataScannerViewController, didAdd items: [RecognizedItem], allItems: [RecognizedItem]) {
            guard !done else { return }
            for item in items {
                if case .barcode(let b) = item, let code = b.payloadStringValue.flatMap(MusicBrainzBarcodeClient.normalize) {
                    done = true
                    scanner.stopScanning()
                    onCode(code)
                    return
                }
            }
        }

        func dataScanner(_ scanner: DataScannerViewController, becameUnavailableWithError error: DataScannerViewController.ScanningUnavailable) {
            onUnavailable()
        }
    }
}

/// Holds the DataScannerViewController and starts it only once it is in a window (`startScanning()` before that
/// throws ScanningUnavailable or stalls on a device), stopping it when it leaves.
final class InboxScannerHost: UIViewController {
    let scanner: DataScannerViewController
    var onUnavailable: () -> Void = {}

    init(scanner: DataScannerViewController) {
        self.scanner = scanner
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    override func viewDidLoad() {
        super.viewDidLoad()
        addChild(scanner)
        scanner.view.frame = view.bounds
        scanner.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(scanner.view)
        scanner.didMove(toParent: self)
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        guard !scanner.isScanning else { return }
        do {
            try scanner.startScanning()
        } catch {
            onUnavailable()
        }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        scanner.stopScanning()
    }
}

/// The Inbox's capacity page (Android InboxCapacityPage, presented as a sheet here): the oldest entry's cover
/// breaking up, what the free Inbox holds and that the oldest makes room, and OK. No price or unlock while there
/// is no purchase (`InboxRelease.showsPurchase`, owner 12-04). Debug builds: the unlimited switch.
struct InboxCapacitySheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var unlimited = InboxStore.shared.unlimited

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark) : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    var body: some View {
        let oldest = InboxStore.shared.items.last?.entry
        ScrollView {
            VStack(spacing: 0) {
                InboxCover(kind: oldest?.kind ?? .song,
                           palette: oldest.map { InboxCovers.palette($0, store: model.store, activeId: model.profiles.activeId) }
                               ?? AppleMusicMapping.palette(nil, key: "inbox"),
                           size: 148, stroke: scheme.onSurface)
                    .dotDissolve(0.42)
                Spacer().frame(height: 28)
                Text(InboxCopy.fullTitle)
                    .yoinRole(Tokens.type.headlineSmall)
                    .foregroundStyle(scheme.onSurface)
                    .multilineTextAlignment(.center)
                Spacer().frame(height: 12)
                Text(InboxCopy.fullBody(InboxCapacity.freeLimit))
                    .yoinRole(Tokens.type.bodyLarge)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: 420)
                Spacer().frame(height: 36)
                Button { dismiss() } label: {
                    Text(InboxCopy.fullOK)
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(scheme.onPrimary)
                        .padding(.horizontal, 28)
                        .frame(height: 48)
                        .background(scheme.primary, in: .capsule)
                }
                .buttonStyle(PressScale())
                if InboxDebug.capacityLink {
                    Toggle(InboxCopy.debugUnlimited, isOn: $unlimited)
                        .font(.gsf(14))
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .frame(maxWidth: 320)
                        .padding(.top, 32)
                        .onChange(of: unlimited) { _, on in InboxStore.shared.setDebugUnlimited(on) }
                }
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 32)
            .frame(maxWidth: .infinity)
        }
        .safeAreaBar(edge: .top) {
            HStack {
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
                Spacer()
            }
            .padding(.leading, 8)
            .padding(.vertical, 4)
            .topEdgeBlur(scheme.surface)
        }
        .background(scheme.surface.ignoresSafeArea())
    }
}
