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
    enum Mode: Equatable { case pick, search, barcode }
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
    @State private var sheet = InboxSheetModel()
    @State private var typed = ""
    @FocusState private var searchFocused: Bool
    var initialMode: InboxSheetModel.Mode = .pick
    var demoQuery: String? = nil

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark) : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    private var listed: Set<String> { InboxStore.shared.listedKeys }

    static var scannerAvailable: Bool {
        DataScannerViewController.isSupported && DataScannerViewController.isAvailable
    }

    var body: some View {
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
                    case .pick: scanRow
                    case .search: searchResults
                    case .barcode: barcodePane
                    }
                }
                .padding(.vertical, 12)
                .animation(Yoin.spatial, value: sheet.mode)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .background(scheme.surfaceContainerLow.ignoresSafeArea())
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
        .onAppear {
            sheet.mode = initialMode
            if let demoQuery {
                typed = demoQuery
                sheet.search(demoQuery, model: model)
            }
        }
        .onDisappear { sheet.close() }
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
            if Self.scannerAvailable {
                InboxBarcodeScanner { code in sheet.onBarcode(code) }
                    .frame(height: 320)
                    .clipShape(.rect(cornerRadius: 24, style: .continuous))
                    .padding(.horizontal, 16)
                Text(InboxCopy.scanHint)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .frame(maxWidth: .infinity)
                    .padding(.top, 12)
            } else {
                // No camera scanner here (a Mac, the simulator, an older iPad): the digits by hand.
                HStack(spacing: 12) {
                    YoinIcon("qr", size: 22).foregroundStyle(scheme.onSurfaceVariant)
                    TextField(InboxCopy.barcodeType, text: $typed)
                        .keyboardType(.numberPad)
                        .font(.gsf(16))
                        .onSubmit { if let code = MusicBrainzBarcodeClient.normalize(typed) { sheet.onBarcode(code) } }
                    Button(InboxCopy.scan) {
                        if let code = MusicBrainzBarcodeClient.normalize(typed) { sheet.onBarcode(code) }
                    }
                    .font(.gsf(14, .medium))
                    .foregroundStyle(scheme.primary)
                    .disabled(MusicBrainzBarcodeClient.normalize(typed) == nil)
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
            typed = ""
            sheet.barcode = .scanning
        }
        .font(.gsf(14, .medium))
        .foregroundStyle(scheme.primary)
        .frame(maxWidth: .infinity)
        .padding(.top, 16)
    }
}

/// VisionKit's live scanner for EAN / UPC barcodes; the first one read is handed over once.
struct InboxBarcodeScanner: UIViewControllerRepresentable {
    var onCode: (String) -> Void

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let vc = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.ean13, .ean8, .upce])],
                                           qualityLevel: .balanced, recognizesMultipleItems: false,
                                           isHighFrameRateTrackingEnabled: false, isHighlightingEnabled: true)
        vc.delegate = context.coordinator
        try? vc.startScanning()
        return vc
    }

    func updateUIViewController(_ vc: DataScannerViewController, context: Context) {
        context.coordinator.onCode = onCode
    }

    static func dismantleUIViewController(_ vc: DataScannerViewController, coordinator: Coordinator) {
        vc.stopScanning()
    }

    func makeCoordinator() -> Coordinator { Coordinator(onCode: onCode) }

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        var onCode: (String) -> Void
        private var done = false

        init(onCode: @escaping (String) -> Void) { self.onCode = onCode }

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
