import SwiftUI
import YoinShared

/// Looking for a song by hand (Android InboxPlaylistReplaceSheet): the account's search in the app's own field, the
/// song's title and artist to start with; what is tapped stands in for it.
struct InboxPlaylistReplaceSheet: View {
    var request: InboxPlaylistPage.Replace
    var scheme: CoverScheme
    var palette: (CatalogTrack) -> CoverPalette
    var onPick: (CatalogTrack) -> Void

    @State private var query = ""
    @State var search = InboxReplaceSearch()
    @FocusState private var focused: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                Text(InboxPlaylistCopy.searchTitle)
                    .yoinRole(Tokens.type.titleMedium)
                    .foregroundStyle(scheme.onSurface)
                    .accessibilityAddTraits(.isHeader)
                Text([request.title, request.artist].filter { !$0.isEmpty }.joined(separator: " · "))
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .lineLimit(1)
                SearchFieldPill(placeholder: InboxPlaylistCopy.searchHint, text: $query, focus: $focused, scheme: scheme,
                                searching: search.loading)
                    .autocorrectionDisabled()
                    .padding(.top, 12)
                    .accessibilityIdentifier("inboxReplaceField")
            }
            .padding(.horizontal, 20)
            .padding(.top, 28)
            // One place for the rows and what stands in for them: they fade over each other.
            ZStack(alignment: .top) {
                ScrollView {
                    LazyVStack(spacing: 4) {
                        ForEach(search.results, id: \.track.id) { hit in
                            result(hit).transition(.opacity)
                        }
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 12)
                    .animation(reduceMotion ? Yoin.effects : Yoin.spatial, value: search.results.map(\.track.id))
                }
                .scrollDismissesKeyboard(.interactively)
                if search.failed {
                    SearchFailureLine(message: InboxRecognizeCopy.failedNetwork, scheme: scheme) {
                        Task { await search.run(query, now: true, in: request.profileId) }
                    }
                    .padding(.horizontal, 24)
                    .padding(.top, 40)
                    .transition(.opacity)
                } else if search.loading && search.results.isEmpty {
                    AboutMorphIndicator(color: scheme.primary, size: 40)
                        .frame(maxWidth: .infinity)
                        .padding(.top, 48)
                        .transition(.opacity)
                } else if search.foundNothing {
                    Text(InboxPlaylistCopy.searchEmpty)
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .frame(maxWidth: .infinity)
                        .padding(.top, 48)
                        .transition(.opacity)
                }
            }
            .animation(Yoin.effects, value: search.shows)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(scheme.surfaceContainerLow.ignoresSafeArea())
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .onAppear {
            if query.isEmpty { query = [request.title, request.artist].filter { !$0.isEmpty }.joined(separator: " ") }
        }
        .task(id: query) { await search.run(query, in: request.profileId) }
    }

    private func result(_ hit: CatalogTrack) -> some View {
        Button { onPick(hit) } label: {
            HStack(spacing: 0) {
                CoverArt(palette: palette(hit), cornerRadius: 0, maxPixel: 200).frame(width: 64, height: 64).clipped()
                VStack(alignment: .leading, spacing: 0) {
                    Text(hit.track.title ?? "").yoinRole(Tokens.type.bodyLarge).foregroundStyle(scheme.onSurface)
                    let line = [hit.track.artist, hit.track.album].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
                    if !line.isEmpty {
                        Text(line).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant)
                    }
                }
                .lineLimit(1)
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .frame(maxWidth: .infinity, alignment: .leading)
                if let seconds = hit.track.durationSec?.int32Value, seconds > 0 {
                    Text(formatTime(Int(seconds)))
                        .yoinRole(Tokens.type.labelSmall)
                        .monospacedDigit()
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .padding(.trailing, 16)
                }
            }
            .background(scheme.surfaceContainerHigh)
            .clipShape(.rect(cornerRadius: 16, style: .continuous))
            .contentShape(.rect(cornerRadius: 16))
        }
        .buttonStyle(PressScale())
        .accessibilityElement(children: .combine)
    }
}

/// The replace sheet's search of one account. The rows stay while the words change; "No matching songs" is said
/// only of the words it has searched, and an account that can't be reached is a failure, not "no songs".
@MainActor
@Observable
final class InboxReplaceSearch {
    typealias Search = @MainActor (_ profileId: String, _ query: String) async throws -> [CatalogTrack]
    /// Android SEARCH_DEBOUNCE_MS: each change waits a beat; the first search runs at once.
    static let pause: Duration = .milliseconds(320)

    private(set) var results: [CatalogTrack] = []
    private(set) var loading = false
    private(set) var failed = false
    /// The words [results] answer (trimmed); empty: none yet.
    private(set) var answered = ""
    @ObservationIgnored private let find: Search
    @ObservationIgnored private let pause: Duration
    @ObservationIgnored private var asked = 0

    init(pause: Duration = InboxReplaceSearch.pause, find: @escaping Search = InboxReplaceSearch.catalog) {
        self.pause = pause
        self.find = find
    }

    /// What the sheet shows under its field.
    enum Shows { case rows, searching, nothing, failure }
    var shows: Shows {
        if failed { return .failure }
        if loading && results.isEmpty { return .searching }
        return foundNothing ? .nothing : .rows
    }

    var foundNothing: Bool { !answered.isEmpty && !loading && !failed && results.isEmpty }

    func run(_ query: String, now: Bool = false, in profileId: String) async {
        asked += 1
        let turn = asked
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        failed = false
        guard !q.isEmpty else {
            results = []
            answered = ""
            loading = false
            return
        }
        // Nothing searched and nothing under way: the words the sheet fills in, which don't wait.
        let first = answered.isEmpty && !loading
        // Searching from the first letter on: a search dropped for the next one never says it is over.
        loading = true
        if !now, !first { try? await Task.sleep(for: pause) }
        guard turn == asked, !Task.isCancelled else { return }
        do {
            let found = try await find(profileId, q)
            guard turn == asked, !Task.isCancelled else { return }
            results = found
        } catch {
            guard turn == asked, !Task.isCancelled else { return }
            results = []
            failed = true
        }
        answered = q
        loading = false
    }

    /// The account's own catalogue, without switching the app to it.
    static func catalog(_ profileId: String, _ query: String) async throws -> [CatalogTrack] {
        if let demo = InboxDemo.search(query) {
            try await Task.sleep(for: .milliseconds(700))
            return demo
        }
        guard let catalog = MemoryCatalogs.make(target: profileId, source: nil) else { throw InboxTextReadError() }
        defer { catalog.close() }
        return try await catalog.searchTracksOrThrow(query)
    }
}
