import AVFoundation
import SwiftUI
import YoinShared
import VisionKit

/// A search or barcode result in the "+" sheet (Android InboxHitUi).
struct InboxHit: Hashable, Identifiable {
    /// An archived Inbox entry found by the sheet's search (the unlimited Inbox): adding it puts it back.
    var archivedId: String? = nil
    var key: String
    var kind: InboxKind
    var title: String
    var line: String
    var palette: CoverPalette
    var draft: InboxDraft
    var id: String { key }
    var dedupeKey: String { InboxDedupe.key(draft.kind, draft.title, draft.artist) }
}

/// The "+" sheet's state (Android InboxSheetState / InboxViewModel's sheet half): the active account's own search
/// (its catalogue on Spotify and Apple Music, `search3` on a server), debounced, and the barcode lookup.
@MainActor
@Observable
final class InboxSheetModel {
    enum Mode: Equatable { case pick, search, barcode, identify }
    enum Barcode: Equatable {
        case idle, scanning, looking(String), found(String, InboxHit), none(String)
    }

    var mode: Mode = .pick
    var query = ""
    private(set) var searching = false
    private(set) var hits: [InboxHit] = []
    private(set) var archivedHits: [InboxHit] = []
    var barcode: Barcode = .idle

    @ObservationIgnored private var searchTask: Task<Void, Never>?
    @ObservationIgnored private var barcodeTask: Task<Void, Never>?
    @ObservationIgnored var lookup: @Sendable (String) async throws -> BarcodeRelease?

    init(lookup: @escaping @Sendable (String) async throws -> BarcodeRelease? = { code in
        try await MusicBrainzBarcodeClient.shared.release(code)
    }) {
        self.lookup = lookup
    }

    static let debounce: Duration = .milliseconds(300)
    static let maxAlbums = 4, leadingAlbums = 2, maxSongs = 6

    func search(_ text: String, model: AppModel) {
        query = text
        mode = .search
        searchTask?.cancel()
        let q = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else {
            hits = []; archivedHits = []; searching = false
            return
        }
        searching = true
        searchTask = Task { [weak self] in
            try? await Task.sleep(for: Self.debounce)
            guard let self, !Task.isCancelled else { return }
            let active = model.profiles.activeId
            archivedHits = InboxStore.shared.searchArchived(q).map { Self.archivedHit($0, store: model.store, activeId: active) }
            let found: [InboxHit]
            if model.store.isReal {
                let r = try? await model.store.mentionSearch(q)
                guard !Task.isCancelled, query == text else { return }
                found = Self.hits(albums: r?.albums ?? [], songs: r?.songs ?? [], activeId: active)
            } else {
                // Signed out (the demo library): its albums and songs, so the sheet reads the same.
                found = Self.mockHits(q, library: model.library)
            }
            guard query == text else { return }
            hits = found
            searching = false
        }
    }

    func close() {
        searchTask?.cancel()
        barcodeTask?.cancel()
    }

    /// Adds a search or barcode result (the sheet stays, the result reading 已在收件箱); an archived one comes back.
    func add(_ hit: InboxHit) {
        if let archived = hit.archivedId {
            InboxCoordinator.shared.unarchive(archived)
            archivedHits.removeAll { $0.archivedId == archived }
        } else {
            InboxCoordinator.shared.add(hit.draft)
        }
    }

    /// A barcode read off an album: its release, as an album to add.
    func onBarcode(_ code: String) {
        barcodeTask?.cancel()
        mode = .barcode
        barcode = .looking(code)
        barcodeTask = Task { [weak self] in
            guard let self else { return }
            let release = (try? await lookup(code)) ?? nil
            guard !Task.isCancelled else { return }
            barcode = release.map { .found(code, Self.barcodeHit(code, $0)) } ?? .none(code)
        }
    }

    // MARK: Hits (Android songHit / albumHit / barcodeHit / archivedHit)

    /// Albums first (two), the songs, then the rest of the albums.
    static func hits(albums: [Album], songs: [PlaylistEntry], activeId: String?) -> [InboxHit] {
        let a = albums.prefix(maxAlbums).map { albumHit($0, activeId: activeId) }
        let s = songs.prefix(maxSongs).map { songHit($0, activeId: activeId) }
        return Array(a.prefix(leadingAlbums)) + s + Array(a.dropFirst(leadingAlbums))
    }

    /// A public cover URL to keep, or a Subsonic cover id (its URL carries credentials).
    private static func cover(_ palette: CoverPalette, provider: String) -> (url: String?, key: String?) {
        guard let url = palette.cover?.url else { return (nil, nil) }
        if provider == MediaRef.companion.PROVIDER_SUBSONIC { return (nil, LibraryStore.coverKey(url, provider: provider)) }
        return (url.absoluteString, nil)
    }

    static func songHit(_ e: PlaylistEntry, activeId: String?) -> InboxHit {
        let t = e.track
        let provider = t.id.provider
        let artist = t.artist ?? e.album.artist
        let (url, key) = cover(e.album.palette, provider: provider)
        let draft = InboxDraft(
            kind: .song, title: t.title, artist: artist, album: e.album.title.isEmpty ? nil : e.album.title,
            artworkUrl: url, coverKey: key, coverProfileId: key == nil ? nil : activeId,
            durationSec: t.durationSec > 0 ? t.durationSec : nil, origin: .searched,
            originProvider: provider, originId: t.id.rawId,
            known: activeId.map {
                InboxKnownMatch(profileId: $0, match: InboxMatch(provider: provider, state: .found(
                    mediaId: t.id.rawId, title: t.title, detail: e.album.title.isEmpty ? nil : e.album.title,
                    year: e.album.year > 0 ? e.album.year : nil, inLibrary: t.starred)))
            })
        return InboxHit(key: "song:\(provider):\(t.id.rawId)", kind: .song, title: t.title,
                        line: [artist, e.album.title].filter { !$0.isEmpty }.joined(separator: " · "),
                        palette: e.album.palette, draft: draft)
    }

    static func albumHit(_ a: Album, activeId: String?) -> InboxHit {
        let provider = a.id.provider
        let (url, key) = cover(a.palette, provider: provider)
        let draft = InboxDraft(
            kind: .album, title: a.title, artist: a.artist, artworkUrl: url, coverKey: key,
            coverProfileId: key == nil ? nil : activeId, origin: .searched, originProvider: provider, originId: a.id.rawId,
            known: activeId.map {
                InboxKnownMatch(profileId: $0, match: InboxMatch(provider: provider, state: .found(
                    mediaId: a.id.rawId, title: a.title, detail: a.artist, year: a.year > 0 ? a.year : nil,
                    trackCount: a.tracks.isEmpty ? nil : a.tracks.count, inLibrary: a.starred)))
            })
        return InboxHit(key: "album:\(provider):\(a.id.rawId)", kind: .album, title: a.title,
                        line: [a.artist, a.year > 0 ? String(a.year) : ""].filter { !$0.isEmpty }.joined(separator: " · "),
                        palette: a.palette, draft: draft)
    }

    static func barcodeHit(_ code: String, _ r: BarcodeRelease) -> InboxHit {
        let draft = InboxDraft(kind: .album, title: r.title, artist: r.artist, artworkUrl: r.coverUrl, upc: code,
                               origin: .scanned)
        return InboxHit(key: "barcode:\(code)", kind: .album, title: r.title,
                        line: [r.artist, r.year.map(String.init) ?? ""].filter { !$0.isEmpty }.joined(separator: " · "),
                        palette: AppleMusicMapping.palette(r.coverUrl.flatMap(URL.init(string:)), key: code), draft: draft)
    }

    static func archivedHit(_ e: InboxEntry, store: LibraryStore, activeId: String?) -> InboxHit {
        InboxHit(archivedId: e.id, key: "archived:\(e.id)", kind: e.kind, title: e.title,
                 line: [e.artist, e.album ?? ""].filter { !$0.isEmpty }.joined(separator: " · "),
                 palette: InboxCovers.palette(e, store: store, activeId: activeId),
                 draft: InboxDraft(kind: e.kind, title: e.title, artist: e.artist, origin: e.origin))
    }

    static func mockHits(_ q: String, library: any MusicLibrary) -> [InboxHit] {
        let albums = library.albums()
        let words = q.lowercased()
        let matched = albums.filter { "\($0.title) \($0.artist)".lowercased().contains(words) }
        let pool = matched.isEmpty ? albums : matched
        let songs = pool.flatMap { a in a.tracks.prefix(2).map { PlaylistEntry(album: a, track: $0) } }
        return hits(albums: Array(pool), songs: songs, activeId: nil)
    }
}

/// The Inbox's "+" (Android InboxAddSheet): a search field (the account in use's own search) and "Scan album
/// barcode" (VisionKit's data scanner reads an EAN / UPC; MusicBrainz names the album). Adding keeps the sheet up,
/// the result reading 已在收件箱.
struct InboxAddSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @State private var sheet = InboxSheetModel()
    @State private var typed = ""
    /// The barcode typed by hand (its own field: typing in the search one would leave the barcode pane).
    @State private var digits = ""
    /// The camera scanner, or the digits field when there is none (re-read as camera access changes).
    @State private var scanner: InboxScannerState = InboxCameraGate().now
    @FocusState private var searchFocused: Bool
    /// 识别歌曲 while it is on (the sheet is the recognition then).
    @State private var recognize: InboxRecognizeModel?
    var initialMode: InboxSheetModel.Mode = .pick
    var demoQuery: String? = nil

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark) : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    private var listed: Set<String> { InboxStore.shared.listedKeys }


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
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
        .onDisappear { recognize?.stop() }
    }

    private func openIdentify() {
        searchFocused = false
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
            Text(InboxCopy.sheetTitle)
                .yoinRole(Tokens.type.titleLarge)
                .foregroundStyle(scheme.onSurface)
                .padding(.horizontal, 24)
                .padding(.top, 24)
                .padding(.bottom, 16)
            searchField
                .padding(.horizontal, 16)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    switch sheet.mode {
                    case .pick:
                        if InboxFeatures.recognitionEnabled { identifyRow }
                        scanRow
                    case .search: searchResults
                    case .barcode: barcodePane
                    case .identify: EmptyView()
                    }
                }
                .padding(.vertical, 12)
                .animation(Yoin.spatial, value: sheet.mode)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .background(scheme.surfaceContainerLow.ignoresSafeArea())
        .onAppear {
            if initialMode == .identify { return openIdentify() }
            sheet.mode = initialMode
            if let demoQuery {
                typed = demoQuery
                sheet.search(demoQuery, model: model)
            }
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
    }

    private func checkScanner(ask: Bool) async {
        let state = await InboxCameraGate().check(ask: ask)
        guard state != scanner else { return }
        withAnimation(Yoin.spatial) { scanner = state }
    }

    private var searchField: some View {
        HStack(spacing: 12) {
            YoinIcon("search", size: 22).foregroundStyle(scheme.onSurfaceVariant)
            TextField(InboxCopy.searchHint, text: $typed)
                .font(.gsf(16))
                .foregroundStyle(scheme.onSurface)
                .focused($searchFocused)
                .submitLabel(.search)
                .autocorrectionDisabled()
                .onChange(of: typed) { _, q in sheet.search(q, model: model) }
            if !typed.isEmpty {
                Button {
                    typed = ""
                    sheet.mode = .pick
                } label: {
                    YoinIcon("close", size: 20).foregroundStyle(scheme.onSurfaceVariant).frame(width: 32, height: 32)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Clear")
            }
        }
        .padding(.horizontal, 16)
        .frame(height: 56)
        .background(scheme.surfaceContainerHigh, in: .capsule)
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
            searchFocused = false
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

    @ViewBuilder
    private var searchResults: some View {
        if !sheet.archivedHits.isEmpty {
            sectionHeader(InboxCopy.archived)
            ForEach(sheet.archivedHits) { hitRow($0) }
        }
        if sheet.searching && sheet.hits.isEmpty {
            ProgressView().frame(maxWidth: .infinity).padding(.top, 32)
        } else if sheet.hits.isEmpty && sheet.archivedHits.isEmpty {
            Text(InboxCopy.noResults)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(scheme.onSurfaceVariant)
                .frame(maxWidth: .infinity)
                .padding(.top, 32)
        } else {
            ForEach(sheet.hits) { hitRow($0) }
        }
    }

    private func sectionHeader(_ text: String) -> some View {
        Text(text)
            .yoinRole(Tokens.type.labelLarge)
            .foregroundStyle(scheme.onSurfaceVariant)
            .padding(.horizontal, 24)
            .padding(.top, 8)
            .padding(.bottom, 4)
    }

    private func hitRow(_ hit: InboxHit) -> some View {
        let inInbox = hit.archivedId == nil && listed.contains(hit.dedupeKey)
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
                YoinIcon(hit.archivedId != nil ? "undo" : "add", size: 22)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: 40, height: 40)
                    .background(scheme.secondaryContainer, in: .circle)
                    .frame(width: 48, height: 48)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(hit.archivedId != nil ? InboxCopy.unarchive : InboxCopy.sheetAdd)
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
        VStack(spacing: 0) {
            HStack {
                Button { dismiss() } label: {
                    YoinIcon("back", size: 24).foregroundStyle(scheme.onSurface).frame(width: 48, height: 48)
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(InboxCopy.fullBack)
                Spacer()
            }
            .padding(.leading, 4)
            .padding(.top, 4)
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
        }
        .background(scheme.surface.ignoresSafeArea())
    }
}
