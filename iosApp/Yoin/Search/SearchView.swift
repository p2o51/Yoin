import SwiftUI
import YoinShared

/// Search, the Apple Music iOS 26 way, with Android's content.
///
/// iOS form: the bar's search circle grows into a glass search field at the
/// top (magnifier, field, clear) with a separate glass close circle, the keyboard
/// up at once, and the bottom bar hidden under the keyboard. Under it,
/// Android's one filter row (scopes | types) in Library's segment chips.
///
/// Android content (library/LibrarySearchFilter.kt, LibraryScreen.kt
/// SearchResultsContent): scopes Library and the provider's catalog (here
/// Apple Music); type filters All / Songs / Albums / Memories / Artists /
/// Playlists (:shared's chips). All is Home's Jump Back In tiles, sections
/// ranked by the hit, the listener's notes and memories from every account
/// merged in (SearchTiles.swift, SearchMemories.swift; parity p3); Memories
/// lists only those; Artists and Albums alone are a grid, Songs and Playlists
/// a list; "No results found" when empty.
/// Android has no recent searches and no voice search: before a query the
/// surface is blank under the chips (SearchResultsContent returns nothing
/// while searchResults is null), and the field's trailing slot is only ever
/// the clear button.
struct SearchView: View {
    enum Scope: String, CaseIterable {
        case catalog = "Apple Music", library = "Library"

        var store: LibraryStore.SearchScope { self == .catalog ? .catalog : .library }
    }
    /// The type chips, in :shared's chip order (`YoinSearchFilter`).
    enum Filter: String, CaseIterable {
        case all = "All", songs = "Songs", albums = "Albums", memories = "Memories", artists = "Artists",
             playlists = "Playlists"

        /// The chip's text in the reader's language (the raw value stays the key).
        var title: String {
            switch self {
            case .all: String(localized: "All")
            case .artists: String(localized: "Artists")
            case .albums: String(localized: "Albums")
            case .songs: String(localized: "Songs")
            case .memories: String(localized: "Memories")
            case .playlists: String(localized: "Playlists")
            }
        }

        /// The one result type a filter lists (nil: All, which never reads more, and Memories, from the ledger).
        var kind: SearchKind? {
            switch self {
            case .all, .memories: nil
            case .artists: .artists
            case .albums: .albums
            case .songs: .songs
            case .playlists: .playlists
            }
        }

        init(_ shared: YoinSearchFilter) {
            self = Filter.allCases.first { $0.shared == shared } ?? .all
        }

        var shared: YoinSearchFilter {
            switch self {
            case .all: .all
            case .songs: .songs
            case .albums: .albums
            case .memories: .memories
            case .artists: .artists
            case .playlists: .playlists
            }
        }

        /// A section's own chip (All's Show all).
        init(_ section: YoinSearchSection) {
            self = section == .songs ? .songs : section == .albums ? .albums : section == .artists ? .artists : .playlists
        }
    }

    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.openURL) private var openURL
    var npNamespace: Namespace.ID
    /// iPad: Search is a tab of its own (PadShell), and ✕ leaves it for the
    /// tab it came from. Nil on the phone, where ✕ folds Search away.
    var onClose: (() -> Void)? = nil
    @FocusState private var focused: Bool
    @State private var query = LaunchConfig.searchQuery
    @State private var scope: Scope = LaunchConfig.screen == "search-catalog" || AppModel.shared.searchStartsOnCatalog
        ? .catalog : .library
    @State private var filter: Filter = LaunchConfig.searchFilter
    /// The results column's width (inside the 16 margins), for the 3-column cells.
    @State private var width: CGFloat = 370
    /// The + / ✓ of Apple Music's song results.
    @State private var libraryAdder = SongLibraryAdder()
    /// The listener's notes and memories the query met, every account's (the ledger, local: before the service).
    @State private var memories = SearchMemories()
    /// The ones that went with the service's rows still on screen, once a newer query's have been read.
    @State private var keptMemories: SearchMemories?
    /// Another account's note or memory asks before it switches, once (Home's and All Memories' notice).
    @State private var switchGate = AccountSwitchGate()
    /// The result songs (by position and id) whose "Apple Music doesn't stream" reason is open.
    @State private var notStreamedReasons: Set<String> = []
    @Environment(\.horizontalSizeClass) private var hSize
    @Environment(\.verticalSizeClass) private var vSize
    @State private var scrollPosition = ScrollPosition()
    /// Android LibrarySearchScrollMemory: one position per (scope, filter)
    /// for the current query, so All → Songs → All lands where All was left.
    /// Another query forgets them all.
    @MainActor private final class OffsetBox { var value: CGFloat = 0 }

    @State private var savedOffsets: [String: CGFloat] = [:]
    @State private var offsetBox = OffsetBox()
    /// Results have scrolled under the pinned header (scrollLitTrack).
    @State private var scrolledUnder = false
    /// Active URL -> keyword morph state inside the field when Enter resolves a music link.
    @State private var activeRewrite: (id: Int, from: String, to: String)?
    @State private var rewriteProgress: CGFloat = 1
    @State private var rewriteSerial = 0
    @State private var linkResolveTask: Task<Bool, Never>?
    @State private var resolvingQuery: String?
    @State private var immediateSearchQuery: String?
    @State private var activeLinkMatch: (query: String, metadata: MusicLinkMetadata)?
    @State private var rewriteAnimTask: Task<Void, Never>?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// The open staging: false on the first frame, then true on the effects
    /// spring. The field never waits on it (it is the object that moves); the
    /// surface fades in over the page, the rest a beat behind it, so the
    /// page's own header and chips never read through Search's (fade-through).
    @State private var staged = false
    /// The field has grown out of the bar's circle (false: the circle
    /// stand-in shows where the bar's circle rests). Library's pill is the
    /// field already, so from there it starts grown.
    @State private var grown = false
    @State private var hasMounted = false
    @State private var needsPhoneReset = false
    @State private var focusTask: Task<Void, Never>?
    @State private var closeResetTask: Task<Void, Never>?
    @Namespace private var morph
    /// Reduce Motion: the field never leaves its place, it fades in with the rest.
    private var showsField: Bool { grown || model.searchOrigin != .bar || reduceMotion }
    private var fieldOpacity: Double {
        if reduceMotion, model.searchOrigin == .bar { return staged ? 1 : 0 }
        return showsField || !model.searchActive ? 1 : 0
    }
    private var isPadHosted: Bool { onClose != nil }

    /// Search's own content arrives a beat after its surface (fade through).
    @MainActor static var fadeThrough: Animation {
        Yoin.effects.delay(0.08 / LaunchConfig.animationSpeed)
    }

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark)
                     : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    var body: some View {
        ScrollView {
            content
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 16)
                .padding(.top, 8)
                .padding(.bottom, Tokens.search.RESULTS_BOTTOM_RESERVE.cg)
        }
        // The content's width is the offered width less the 16 margins (see `offeredWidth`).
        .offeredWidth {
            let next = max(0, $0 - 32)
            if abs(next - width) > 0.5 { width = next }
        }
        // Empty query has no results or empty-state card to center above the keyboard:
        // ignoring keyboard safe-area avoids 120 Hz ScrollView/GeometryReader relayouts on open/close.
        .ignoresSafeArea(query.isEmpty ? .keyboard : [], edges: .bottom)
        .scrollPosition($scrollPosition)
        .onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y + $0.contentInsets.top } action: { _, y in
            offsetBox.value = y
            let under = y > 1
            if under != scrolledUnder { scrolledUnder = under }
        }
        .onChange(of: query) { _, newValue in
            if !savedOffsets.isEmpty { savedOffsets = [:] }
            if !newValue.isEmpty, model.searchUnresolvedURL != nil { model.searchUnresolvedURL = nil }
            model.dropSearchStart(unless: newValue)
        }
        // Another query's rows start from their best (the ones before stayed where they were scrolled to).
        .onChange(of: rows.query) { _, _ in
            guard offsetBox.value > 1, !trimmedQuery.isEmpty else { return }
            withAnimation(rowsMotion) { scrollPosition.scrollTo(edge: .top) }
        }
        .opacity(staged ? 1 : 0)
        .animation(Self.fadeThrough, value: staged)
        .overlay { if showsNoResults { noResults.transition(.opacity.animation(Yoin.effects)) } }
        .scrollDismissesKeyboard(.interactively)
        .scrollEdgeEffectStyle(.soft, for: .top)
        // The header is a safe-area bar so the system soft edge runs under it, and the album page's top
        // (TopEdgeBlur) with it, in Search's own colour as its surface comes up.
        .safeAreaBar(edge: .top) {
            header.background(alignment: .top) {
                TopEdgeBlur(tint: scheme.surfaceContainerHigh)
                    .opacity(staged ? 1 : 0)
                    .animation(Yoin.effects, value: staged)
            }
        }
        // Android ExpandedFullScreenSearchBar: SearchBarDefaults.colors()
        // container = surfaceContainerHigh of the playing scheme.
        .background(scheme.surfaceContainerHigh.opacity(staged ? 1 : 0).ignoresSafeArea())
        .animation(Yoin.effects, value: staged)
        .overlay { circleStandIn }
        .onAppear { hasMounted = true }
        .onChange(of: model.store.searchesCatalog) { _, searchesCatalog in
            if model.store.isReal, !searchesCatalog, scope == .catalog {
                scope = .library
            }
        }
        // The chip that was on may go with the account (Playlists, on a server): back to All.
        .onChange(of: availableFilters) { _, available in
            let kept = Self.keptFilter(filter, among: available)
            if kept != filter { filter = kept }
        }
        // However Search closes, the field folds back into the circle as it fades.
        .onChange(of: model.searchActive) { _, active in
            focusTask?.cancel()
            closeResetTask?.cancel()
            if active {
                if !isPadHosted, needsPhoneReset {
                    var t = Transaction()
                    t.disablesAnimations = true
                    withTransaction(t) { resetPhoneSession() }
                }
                if hasMounted {
                    beginStagedOpen()
                } else {
                    focusTask = Task { await start() }
                }
                return
            }
            model.dropSearchStart()
            focused = false
            withAnimation(Yoin.spatial) { grown = false }
            // iPad's PadShell intentionally retains Search's query and results across visits (`onClose != nil`).
            // Only the phone's resident SearchView resets once its fold-out fade completes.
            guard !isPadHosted else { return }
            needsPhoneReset = true
            closeResetTask = Task { @MainActor in
                try? await Task.sleep(for: .milliseconds(Int(420 / LaunchConfig.animationSpeed)))
                guard !Task.isCancelled, !model.searchActive else { return }
                var t = Transaction()
                t.disablesAnimations = true
                withTransaction(t) { resetPhoneSession() }
            }
        }
        // Open in Yoin hands an open Search its text.
        .onReceive(NotificationCenter.default.publisher(for: .yoinSearchStartQuery)) { _ in takeStartQuery() }
        // `-searchFocused YES`: screenshots of typing, the keyboard up over results.
        .task { if model.searchActive, !staged { await start() } }
        .task {
            // Screenshots: `-screen search-scrolled` runs the results under the chips.
            guard LaunchConfig.searchScrolled else { return }
            try? await Task.sleep(for: .milliseconds(600))
            scrollPosition.scrollTo(y: 380)
        }
        #if DEBUG
        .task {
            // Screenshots: `-searchThen`, `-searchScrollY` once the first results are in.
            guard model.searchActive, LaunchConfig.searchThen != nil || LaunchConfig.searchScrollY > 0 else { return }
            for _ in 0..<100 where model.store.searchPhase != .loaded { try? await Task.sleep(for: .milliseconds(100)) }
            try? await Task.sleep(for: .seconds(1))
            if LaunchConfig.searchScrollY > 0 { scrollPosition.scrollTo(y: LaunchConfig.searchScrollY) }
            if let then = LaunchConfig.searchThen { query = then }
        }
        #endif
        // Source search once typing pauses (300 ms); a scope change asks again. The ledger is local: its hits
        // land first (Android observeSearch), every account's whatever the scope.
        .task(id: "\(model.store.generation)|\(scope)|\(query)") {
            let currentQuery = query
            let trimmed = currentQuery.trimmingCharacters(in: .whitespacesAndNewlines)
            if let rq = resolvingQuery, rq != currentQuery {
                linkResolveTask?.cancel()
                resolvingQuery = nil
            }
            if let active = activeRewrite, currentQuery != active.from && currentQuery != active.to {
                rewriteAnimTask?.cancel()
                activeRewrite = nil
                rewriteProgress = 1
            }
            let skipDebounce = immediateSearchQuery == currentQuery
            if skipDebounce { immediateSearchQuery = nil }
            if trimmed.isEmpty {
                immediateSearchQuery = nil
                linkResolveTask?.cancel()
                resolvingQuery = nil
                memories = SearchMemories()
                keptMemories = nil
                if model.store.isReal { await model.store.runSearch("", scope: scope.store) }
                return
            }
            if !skipDebounce {
                try? await Task.sleep(for: .milliseconds(300))
                guard !Task.isCancelled else { return }
            }
            if let inFlight = linkResolveTask, resolvingQuery == currentQuery {
                if await inFlight.value { return }
            } else if OpenInLink.parse(trimmed) != nil {
                let task = startLinkResolve(currentQuery, allowEmbedded: false)
                if let handled = await task?.value, handled { return }
            }
            let read = SearchMemories()
            read.run(trimmed, ledger: MemorySearchLedger.current(model: model), activeProfileId: model.searchProfileId)
            // The rows on screen keep the notes they came with until the service answers.
            if memories.query == model.store.search?.query { keptMemories = memories }
            withAnimation(rowsMotion) { memories = read }
            guard model.store.isReal else { return }
            let hint = activeLinkMatch?.query == trimmed ? activeLinkMatch?.metadata : nil
            await model.store.runSearch(currentQuery, scope: scope.store, matchMetadata: hint)
        }
    }

    /// Open in Yoin's shared text, a picture's words or cross-service link keywords: the field opens holding it. It
    /// stays the model's until the field says something else or Search closes: iPad's one stack (a window under 840)
    /// builds Search twice as it first opens, and only the second one stays.
    private func takeStartQuery() {
        guard let start = model.searchStartQuery else { return }
        let meta = model.searchStartMetadata
        if model.searchStartsOnCatalog {
            let canSearchCatalog = !model.store.isReal || model.store.searchesCatalog
            if canSearchCatalog { scope = .catalog }
        }
        let trimmedStart = start.trimmingCharacters(in: .whitespacesAndNewlines)
        activeLinkMatch = meta.flatMap { trimmedStart.isEmpty ? nil : (trimmedStart, $0) }
        if !trimmedStart.isEmpty {
            focused = false
            AppModel.dismissKeyboard()
        }
        immediateSearchQuery = start
        if query != start { query = start }
    }

    private func resetPhoneSession() {
        needsPhoneReset = false
        staged = false
        activeLinkMatch = nil
        if model.searchUnresolvedURL != nil { model.searchUnresolvedURL = nil }
        if LaunchConfig.searchQuery.isEmpty, !query.isEmpty { query = "" }
        let defaultScope: Scope = LaunchConfig.screen == "search-catalog" ? .catalog : .library
        if scope != defaultScope { scope = defaultScope }
        if filter != LaunchConfig.searchFilter { filter = LaunchConfig.searchFilter }
        if !savedOffsets.isEmpty { savedOffsets = [:] }
        if !notStreamedReasons.isEmpty { notStreamedReasons = [] }
        if scrolledUnder { scrolledUnder = false }
        offsetBox.value = 0
        scrollPosition.scrollTo(edge: .top)
    }

    static func resolvedOpenScope(
        current: Scope,
        isPadHosted: Bool,
        startsOnCatalog: Bool,
        canSearchCatalog: Bool,
        launchScreen: String = LaunchConfig.screen
    ) -> Scope {
        if isPadHosted {
            if startsOnCatalog, canSearchCatalog { return .catalog }
            if !canSearchCatalog, current == .catalog { return .library }
            return current
        }
        return ((startsOnCatalog || launchScreen == "search-catalog") && canSearchCatalog) ? .catalog : .library
    }

    /// Synchronous open path when SearchView was already prewarmed or resident in the hierarchy:
    /// starts the circle-to-field morph and surface fade-through on frame 0 without an async hop.
    private func beginStagedOpen() {
        let canSearchCatalog = !model.store.isReal || model.store.searchesCatalog
        let targetScope = Self.resolvedOpenScope(
            current: scope,
            isPadHosted: isPadHosted,
            startsOnCatalog: model.searchStartsOnCatalog,
            canSearchCatalog: canSearchCatalog
        )
        if scope != targetScope { scope = targetScope }
        takeStartQuery()
        staged = true
        let focus = (LaunchConfig.searchQuery.isEmpty && trimmedQuery.isEmpty)
            || UserDefaults.standard.bool(forKey: "searchFocused")
        if !focus {
            focused = false
            AppModel.dismissKeyboard()
        }
        let fromBar = model.searchOrigin == .bar && !grown
        if fromBar {
            withAnimation(Yoin.spatial) { grown = true }
        }
        guard focus else { return }
        let waitMs = Int((fromBar ? Self.morphSettleMs : Self.morphSettleMs / 2) / LaunchConfig.animationSpeed)
        focusTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(waitMs))
            guard !Task.isCancelled, model.searchActive else { return }
            focused = true
        }
    }

    /// Cold-mount open path: waits one turn so `circleStandIn` establishes its source anchor first.
    private func start() async {
        beginStagedOpen()
    }

    // MARK: No results

    private var showsNoResults: Bool {
        guard !trimmedQuery.isEmpty, filter != .memories, answersTyped else { return false }
        return Self.isEmpty(filter, results: results, memories: rows.memories)
    }

    /// The chip lists nothing.
    static func isEmpty(_ filter: Filter, results r: SearchResultSet, memories: SearchMemories) -> Bool {
        switch filter {
        case .all: r.isEmpty && memories.isEmpty
        case .memories: false
        case .artists: r.artists.isEmpty
        case .albums: r.albums.isEmpty
        case .songs: r.tracks.isEmpty
        case .playlists: r.playlists.isEmpty
        }
    }

    /// The type chip after the account changes: the one that was on, or All when the new account has no such chip.
    static func keptFilter(_ filter: Filter, among available: [Filter]) -> Filter {
        available.contains(filter) ? filter : .all
    }

    /// The rows on screen answer the words typed: finding nothing is then an answer. All waits for the ledger
    /// too: it may answer what the service doesn't.
    private var answersTyped: Bool {
        guard rows.query == trimmedQuery || !model.store.isReal else { return false }
        if filter == .all, !memoriesAnswered { return false }
        return !model.store.isReal || realState == .loaded
    }

    /// What the chip lists, and the query it answers: the last query's rows until this one's come.
    private var rows: SearchRows {
        let store = model.store
        let typed = trimmedQuery
        guard store.isReal else { return SearchRows(query: typed, hits: nil, memories: memories) }
        let wanted = store.searchesCatalog ? scope.store : .library
        return filter == .memories
            ? .memories(typed: typed, scope: wanted, hits: store.search, memories: memories, kept: keptMemories)
            : .service(typed: typed, scope: wanted, hits: store.search, memories: memories, kept: keptMemories)
    }

    /// How rows go to their places when the next answer lands.
    private var rowsMotion: Animation { reduceMotion ? Yoin.effects : Yoin.spatial }

    /// The service is asked for the words typed (the pause before it too).
    private var isSearching: Bool { model.store.isReal && !trimmedQuery.isEmpty && realState == .loading }

    private var trimmedQuery: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }

    /// The ledger has answered the query on screen.
    private var memoriesAnswered: Bool { !trimmedQuery.isEmpty && memories.query == trimmedQuery }

    /// What the source says about this query and scope (Android
    /// SearchResultsContent): loading while it is asked (or the 300 ms pause
    /// before), the failure with its Retry, else its results. A failure for
    /// another query or scope is never shown under this one.
    private var realState: LibraryStore.Phase {
        let store = model.store
        let request = LibraryStore.SearchRequest(query: query.trimmingCharacters(in: .whitespacesAndNewlines),
                                                 scope: store.searchesCatalog ? scope.store : .library)
        guard store.searchRequest == request else { return .loading }
        return store.searchPhase == .idle ? .loading : store.searchPhase
    }

    /// Android EmptyState (#440): one bodyLarge onSurfaceVariant line under the
    /// magnifier doodle (`EmptyDoodle.noResults`), no panel, centred in the
    /// results area (the search surface yields to the keyboard, so the centre
    /// is above it; the doodle drops out when the keyboard leaves too little
    /// room). Labels only, no prompt.
    @ViewBuilder
    private var noResults: some View {
        if !model.store.isReal && model.activeNeedsReconnect {
            // Nothing can be searched until the account is signed in again: not "No results".
            ReconnectPanel(scheme: scheme)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        } else {
            noResultsLabel
        }
    }

    private var noResultsLabel: some View {
        EmptyStateLine(text: String(localized: "No results found"), doodle: .noResults, scheme: scheme)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .allowsHitTesting(false)
    }

    // MARK: Header

    private var header: some View {
        // Android LibrarySearchFilterRow sits 8 under the field (its vertical 8).
        VStack(spacing: Tokens.search.FILTER_ROW_PADDING_V.cg) {
            // No GlassEffectContainer: inside one, a child's opacity doesn't
            // reach its glass, and the ✕ has to fade in on its own.
            HStack(spacing: 8) {
                // Same field as Library's header pill (icon 24, 12 gap,
                // 16 type, 56 tall, 16 in), so from there nothing moves.
                SearchFieldPill(placeholder: scope == .library ? String(localized: "Search library")
                                    : String(localized: "Search \(catalogName)"),
                                text: $query, focus: $focused, scheme: scheme, textHidden: activeRewrite != nil,
                                searching: isSearching, onSubmit: { _ = startLinkResolve(query, allowEmbedded: true) }) {
                    if let active = activeRewrite {
                        // The field's whole height (Android matchParentSize): the sweep is a band 8 in from the
                        // 56 pt field's top and bottom.
                        SearchLinkRewriteText(fromQuery: active.from, toQuery: active.to, progress: rewriteProgress, scheme: scheme)
                            .frame(maxHeight: .infinity)
                            .allowsHitTesting(false)
                    }
                }
                // The keyboard is up only while Search is open: SearchView stays mounted once closed, so its field
                // is disabled then. It gives the keyboard up however Search closes, and can't get it back late or
                // from a sheet that goes after Search did (YOI-173). `focused = false` can't do this: on iOS 26.5
                // a FocusState outside a safeAreaBar gives focus to a field in it, but always reads false and
                // doesn't clear it (iOS 27.2 does).
                .disabled(!model.searchActive)
                // Until it has grown, it rides on the circle stand-in.
                // Swapped with the stand-in in one frame, at the circle's size,
                // where the magnifier sits at the same centre: one object.
                // Closing, the field itself folds back (the stand-in stays out).
                // (Inside the matched effect: a nil animation outside it would
                // cancel the morph too.)
                .opacity(fieldOpacity)
                .animation(nil, value: showsField)
                .matchedGeometryEffect(id: "search.field", in: morph, isSource: showsField)

                Button { close() } label: {
                    YoinIcon("close", size: 20)
                        .foregroundStyle(Yoin.ink)
                        .frame(width: 48, height: 48)
                        .contentShape(.circle)
                }
                .buttonStyle(.plain).pointerHighlight()
                .labSearchGlass(scheme: scheme, in: .circle)
                .opacity(staged ? 1 : 0)
                .animation(Self.fadeThrough, value: staged)
                .accessibilityLabel("Close search")
            }
            // A Subsonic server has no catalog apart from the library, so
            // no scope pair there.
            filterRow
                // SegmentChipRow keeps 4 above and below for its press
                // scale; Android's row sits exactly 8 under the field and 8
                // over the results, so give those 4s back here.
                .padding(.vertical, -4)
                .opacity(staged ? 1 : 0)
                .animation(Self.fadeThrough, value: staged)
        }
        .padding(.horizontal, 16)
        // Library's header: 4 over the field (its 64 app bar), so the two
        // fields share one rect.
        .padding(.top, Self.headerTop)
        .padding(.bottom, Tokens.search.FILTER_ROW_PADDING_V.cg)
    }

    /// About when Yoin.spatial (response 0.42, damping 0.78) has settled.
    static let morphSettleMs = 520.0

    /// Android SearchBarDefaults.InputFieldHeight, for Library's pill and this field alike.
    static let fieldHeight: CGFloat = 56
    /// The 4 over the field in the 64 app bar (Library header, this header).
    static let headerTop: CGFloat = 4

    /// Android LibrarySearchFilterRow: one full-bleed row of segment chips,
    /// the scope pair (catalog | library, only where the provider searches a
    /// catalog), a hairline, then the result types. Same chips as Library's
    /// filters (SegmentChipRow, in the style Glass Lab picks): the chip that
    /// is on is secondaryContainer, as ExpressiveSegmentChip is everywhere.
    private var filterRow: some View {
        SegmentChipRow(
            groups: (model.store.isReal && !model.store.searchesCatalog ? [] : [Scope.allCases.map(SearchChip.scope)])
                + [availableFilters.map(SearchChip.filter)],
            selected: [.scope(scope), .filter(filter)],
            label: { $0.label(catalog: catalogName) },
            onTap: { chip in
                savedOffsets[positionKey] = offsetBox.value
                withAnimation(Yoin.spatial) {
                    switch chip {
                    case .scope(let s): scope = s
                    case .filter(let f): filter = f
                    }
                }
                scrollPosition.scrollTo(y: savedOffsets[positionKey] ?? 0)
            },
            scheme: scheme,
            style: .current,
            overContent: scrolledUnder
        )
        // Full bleed: the resting first chip sits on the results' 16 edge,
        // scrolled chips run out under the screen's edges.
        .padding(.horizontal, -16)
    }

    /// Android searchFiltersFor (:shared's `filters`): Playlists only where search returns them
    /// (Apple Music and Spotify, in either scope, Codex N14; not Subsonic's search3).
    private var availableFilters: [Filter] {
        let searchesPlaylists = !(model.store.isReal && !model.store.searchesCatalog)
        return YoinMemorySearch.companion.filters(canSearchPlaylists: searchesPlaylists, canReadPlaylists: true,
                                                  savedLibrary: scope == .library).map(Filter.init)
    }

    /// The provider whose whole catalog the catalog scope searches.
    private var catalogName: String { model.store.spotify != nil ? String(localized: "Spotify") : "Apple Music" }

    private var positionKey: String { "\(scope)|\(filter)" }

    private enum SearchChip: Hashable {
        case scope(Scope), filter(Filter)

        func label(catalog: String) -> String {
            switch self {
            case .scope(let s): s == .catalog ? catalog : String(localized: "Library")
            case .filter(let f): f.title
            }
        }
    }

    // MARK: Content

    @ViewBuilder
    private var content: some View {
        if trimmedQuery.isEmpty {
            if let unresolvedURL = model.searchUnresolvedURL {
                HStack(spacing: 10) {
                    Text(String(localized: "Couldn't read details from this link"))
                        .font(.subheadline)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Button(String(localized: "Open in browser")) { openURL(unresolvedURL) }
                        .font(.subheadline.weight(.medium))
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .background(scheme.surfaceContainerHigh, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            } else {
                // Android: nothing until there is a query (no icon, no prompt;
                // the field's placeholder already names the scope).
                Color.clear.frame(height: 1)
            }
        } else {
            let ranking = ranked
            let r = ranking.results
            let shownEmpty = Self.isEmpty(filter, results: r, memories: rows.memories)
            let failed = model.store.isReal && realState == .failed
            if filter == .memories {
                VStack(alignment: .leading, spacing: 0) {
                    if failed { failureLine }
                    memoriesList(r)
                }
            } else if failed && shownEmpty {
                RetryRow(
                    scheme: scheme,
                    message: model.store.searchFailure,
                    details: model.store.failureReports["search"],
                    doodle: true
                ) {
                    Task { await model.store.runSearch(query, scope: scope.store) }
                }
                    .transition(.opacity.animation(Yoin.effects))
            } else if shownEmpty && !answersTyped {
                RowSkeleton(scheme: scheme, rows: 5)
                    .transition(.opacity.animation(Yoin.effects))
            } else if shownEmpty {
                // Drawn by `noResults`, centred in what the header and the
                // keyboard leave of the screen.
                Color.clear.frame(height: 1)
            } else {
                VStack(alignment: .leading, spacing: 0) {
                    // What this device found stays under the service's failure.
                    if failed { failureLine }
                    switch filter {
                    case .all: allResults(ranking)
                    case .memories: EmptyView()
                    case .artists: artistGrid(r.artists)
                    case .albums: grid(r.albums.map { ($0, false) })
                    case .songs: songList(r.tracks)
                    case .playlists: playlistList(r.playlists)
                    }
                    // No page more of the query before while this one is asked.
                    if let kind = filter.kind, answersTyped { searchFoot(kind) }
                }
            }
        }
    }

    private var failureLine: some View {
        SearchFailureLine(message: model.store.searchFailure ?? String(localized: "Couldn't reach the server"),
                          scheme: scheme) {
            Task { await model.store.runSearch(query, scope: scope.store) }
        }
        .transition(.opacity.animation(Yoin.effects))
    }

    /// Android LibrarySongsFoot under a type's own list: a loading indicator while Spotify
    /// has more (reading the next page as it shows), a Retry once a read failed, nothing at the end.
    @ViewBuilder
    private func searchFoot(_ kind: SearchKind) -> some View {
        switch model.store.searchMore(kind) {
        case .none: EmptyView()
        case .available, .loading:
            // The id outermost: each page's foot is a new view, so it asks for the page after
            // (an id inside the onAppear left the foot's appearance as it was: only page 2 was read).
            RowSkeleton(scheme: scheme, rows: 2)
                .transition(.opacity.animation(Yoin.effects))
                // Once it scrolls into view: the rows aren't lazy, so its onAppear read every page at once.
                .onScrollVisibilityChange(threshold: 0.01) { visible in
                    if visible { Task { await model.store.loadMoreSearch(kind) } }
                }
                .id(model.store.search?.offsets[kind])
        case .failed:
            RetryRow(
                scheme: scheme,
                details: model.store.failureReports["searchMore:\(kind.rawValue)"] ?? model.store.failureReports["search"]
            ) { Task { await model.store.loadMoreSearch(kind) } }
                .padding(.vertical, 12)
                .transition(.opacity.animation(Yoin.effects))
        }
    }

    /// An artist result: the mock borrows its first album's cover.
    struct ArtistHit: Identifiable {
        var id: MediaId
        var name: String
        var serverId: String?
        var palette: CoverPalette
        var seed: Int
        /// nil: the service doesn't say (Spotify, Apple Music): the row says "Artist", not "0 albums".
        var albumCount: Int?
    }

    /// Mock search over the mock library. The catalog scope pretends to be
    /// the whole service, so it searches everything with artist names too.
    private var results: SearchResultSet {
        if model.store.isReal {
            return rows.hits?.resultSet ?? SearchResultSet()
        }
        // No source and no demo arguments: nothing to search.
        guard LaunchConfig.demoContent else { return SearchResultSet() }
        let q = query.lowercased()
        let all = model.library.albums()
        var r = SearchResultSet()
        var seenArtists = Set<String>()
        for a in all where a.artist.lowercased().contains(q) && seenArtists.insert(a.artist).inserted {
            r.artists.append(ArtistHit(id: a.id, name: a.artist, serverId: nil, palette: a.palette, seed: a.seed,
                                       albumCount: all.filter { $0.artist == a.artist }.count))
        }
        r.albums = all.filter { $0.title.lowercased().contains(q) || (scope == .catalog && $0.artist.lowercased().contains(q)) }
        r.tracks = all.flatMap { a in a.tracks.filter { $0.title.lowercased().contains(q) }.map { (a, $0) } }
        r.playlists = model.library.libraryItems().filter { $0.kind == .playlist && $0.title.lowercased().contains(q) }
        if scope == .library {
            // Mock "in the library": every other album.
            r.albums = r.albums.filter { (Int($0.id.rawId.dropFirst(2)) ?? 0) % 2 == 1 }
            r.tracks = Array(r.tracks.prefix(6))
        }
        return r
    }

    private var ranked: OpenInSearchRanking {
        let hint = activeLinkMatch?.query == rows.query ? activeLinkMatch?.metadata : nil
        return OpenInMatcher.rankResults(metadata: hint, results: results)
    }

    /// The All page (Android SearchAllTiles): the best match, then each section as Home's tiles, best first, the
    /// listener's notes and memories merged into Songs and Albums; Show all opens a section's own chip.
    private func allResults(_ ranking: OpenInSearchRanking) -> some View {
        let r = ranking.results
        let rows = rows
        let page = rows.memories.page(r.names, query: rows.query, columns: tileColumns,
                                      pinnedBest: ranking.pinnedBest, pinnedRelevantKeys: ranking.relevantKeys)
        return SearchAllTiles(page: page, query: rows.query, results: r, memories: rows.memories,
                              width: width, columns: tileColumns,
                              scheme: scheme, actions: tileActions(r), gate: switchGate)
            .animation(rowsMotion, value: page.rowKeys)
    }

    /// The Memories chip: every note and memory the query met, or the line that says none did.
    @ViewBuilder
    private func memoriesList(_ r: SearchResultSet) -> some View {
        let rows = rows
        let page = rows.memories.page(r.names, query: rows.query, columns: tileColumns)
        if !page.memories.isEmpty {
            SearchMemoriesList(page: page, query: rows.query, results: r, memories: rows.memories, width: width,
                               columns: tileColumns, scheme: scheme, actions: tileActions(r), gate: switchGate)
                .animation(rowsMotion, value: page.memories.map(\.key))
        } else if memoriesAnswered {
            SearchNoMemories(scheme: scheme)
                .frame(minHeight: 240)
        } else {
            Color.clear.frame(height: 1)
        }
    }

    /// The All page's tile columns: Home's three on a phone, the Library grid's count wider (iPad, Mac).
    private var tileColumns: Int {
        SearchMemories.columns(width: width + 32, regularWidth: hSize == .regular, compactHeight: vSize == .compact)
    }

    /// Leaves Search for what a tile opens (the phone folds it away; iPad's tab gives way the same).
    private func leaveSearch() {
        withAnimation(Yoin.spatial) { model.searchActive = false }
    }

    private var currentSearchService: OpenInLink.Service? {
        guard model.store.isReal else { return nil }
        if model.store.spotify != nil { return .spotify }
        if model.store.apple != nil { return .appleMusic }
        return nil
    }

    /// What the tiles do (Android SearchTileActions): a song plays the songs found from it, a note plays from its
    /// second or opens its album (noteTarget), an album with a memory opens on its scrapbook.
    private func tileActions(_ r: SearchResultSet) -> SearchTileActions {
        SearchTileActions(
            onSong: { i in
                guard r.tracks.indices.contains(i) else { return }
                switch NotStreamedRow.tap(r.tracks[i].1) {
                case .play: model.play(r.tracks.map { PlaylistEntry(album: $0.0, track: $0.1) }, startAt: i)
                case .explain: PlaylistActions.shared.show(String(localized: "Apple Music doesn't stream this song in your region yet."))
                }
            },
            onNote: { note, song, anchor in
                let entry = song.flatMap { r.tracks.indices.contains($0) ? PlaylistEntry(album: r.tracks[$0].0, track: r.tracks[$0].1) : nil }
                model.openSearchNote(note, song: entry, gate: switchGate, anchor: anchor, leave: leaveSearch)
            },
            onAlbum: { i, memory in
                guard r.albums.indices.contains(i) else { return }
                leaveSearch()
                model.openSearchAlbum(r.albums[i], holdsMemory: memory)
            },
            onLedgerAlbum: { album, anchor in
                model.openSearchLedgerAlbum(album, gate: switchGate, anchor: anchor, leave: leaveSearch)
            },
            onArtist: { i in if r.artists.indices.contains(i) { openArtist(r.artists[i]) } },
            onPlaylist: { i in
                guard r.playlists.indices.contains(i) else { return }
                leaveSearch()
                model.openPlaylist(r.playlists[i].id.rawId)
            },
            onShowAll: { section in select(Filter(section)) })
    }

    /// Switches the type chip, keeping each chip's place (Android LibrarySearchScrollMemory).
    private func select(_ next: Filter) {
        savedOffsets[positionKey] = offsetBox.value
        withAnimation(Yoin.spatial) { filter = next }
        scrollPosition.scrollTo(y: savedOffsets[positionKey] ?? 0)
    }

    /// Library's grid (LibraryGrid): 3 columns on a phone, more on a wider
    /// pane at Library's cell size. [width] is inside the 16 margins.
    private var columns: Int {
        LibraryGrid.columns(width: width + 32, regularWidth: hSize == .regular, compactHeight: vSize == .compact)
    }
    private var cell: CGFloat { LibraryGrid.cell(width: width + 32, columns: columns) }

    /// An artist's line: "N albums", or "Artist" where the service doesn't say.
    static func albumCount(_ n: Int?) -> String {
        guard let n else { return String(localized: "Artist") }
        return n == 1 ? String(localized: "1 album") : String(localized: "\(n) albums")
    }

    private func openArtist(_ a: ArtistHit) {
        withAnimation(Yoin.spatial) { model.searchActive = false }
        model.openArtist(a.name, id: a.serverId)
    }

    /// Artists alone: the Library grid's circles.
    private func artistGrid(_ artists: [ArtistHit]) -> some View {
        LazyVGrid(columns: Array(repeating: GridItem(.fixed(cell), spacing: Tokens.library.GRID_GUTTER_H.cg, alignment: .top), count: columns),
                  alignment: .leading, spacing: Tokens.library.GRID_GUTTER_V.cg) {
            ForEach(artists) { a in
                SecondaryEntityButton(
                    target: .artist(name: a.name, id: a.serverId),
                    onOpen: { openArtist(a) },
                    holdOpensMenu: true,
                    onPrimaryTap: { openArtist(a) }
                ) {
                    SearchArtistCellFace(name: a.name, palette: a.palette, seed: a.seed,
                                         subtitle: Self.albumCount(a.albumCount), cell: cell, scheme: scheme)
                }
                .buttonStyle(PressScale())
            }
        }
        .animation(rowsMotion, value: artists.map(\.id))
    }

    /// Android SearchResultsGrid: the Library grid (LibraryGrid columns, 12 / 16).
    private func grid(_ items: [(Album, Bool)]) -> some View {
        LazyVGrid(columns: Array(repeating: GridItem(.fixed(cell), spacing: Tokens.library.GRID_GUTTER_H.cg, alignment: .top), count: columns),
                  alignment: .leading, spacing: Tokens.library.GRID_GUTTER_V.cg) {
            ForEach(items, id: \.0.id) { a, isArtist in gridCell(a, isArtist: isArtist) }
        }
        .animation(rowsMotion, value: items.map(\.0.id))
    }

    /// AlbumCard / ArtistGridItem: cover, 5, titleSmall, bodySmall (12). An album drags out onto the queue
    /// or a playlist, as Library's cells do; an artist doesn't.
    @ViewBuilder
    private func gridCell(_ a: Album, isArtist: Bool) -> some View {
        if isArtist {
            gridButton(a, isArtist: true)
        } else {
            gridButton(a, isArtist: false).yoinDraggable { YoinDrag.album(a, model: model) }
        }
    }

    private func gridButton(_ a: Album, isArtist: Bool) -> some View {
        let openAction: () -> Void = {
            if isArtist {
                withAnimation(Yoin.spatial) { model.searchActive = false }
                model.openArtist(a.artist, id: a.artistId)
            } else {
                withAnimation(Yoin.spatial) { model.searchActive = false }
                model.open(a)
            }
        }
        return SecondaryEntityButton(
            target: isArtist ? .artist(name: a.artist, id: a.artistId) : .album(a),
            onOpen: openAction,
            holdOpensMenu: true,
            onPrimaryTap: openAction
        ) {
            SearchAlbumCellFace(album: a, isArtist: isArtist,
                                subtitle: isArtist ? Self.albumCount(model.library.albums().filter { $0.artist == a.artist }.count)
                                    : a.artist,
                                cell: cell, scheme: scheme)
        }
        .buttonStyle(PressScale())
    }

    /// The + / ✓ of a result song, where the service adds songs to a library (Android SearchSongRow's
    /// canAddToLibrary): Apple Music's.
    private func libraryAdd(_ track: Track) -> LibrarySongRow.LibraryAddControl? {
        guard model.store.apple != nil, track.id.provider == AppleMusicMapping.provider else { return nil }
        let id = track.id.rawId
        return .init(membership: libraryAdder.state(id), working: libraryAdder.working.contains(id),
                     feedback: libraryAdder.feedback[id]) { [libraryAdder] in Task { await libraryAdder.add(id) } }
    }

    /// Android SearchSongRow = SongListItem (Library's song row).
    private func songList(_ tracks: [(Album, Track)]) -> some View {
        let ids = tracks.filter { $0.1.id.provider == AppleMusicMapping.provider }.map(\.1.id.rawId)
        let keys = searchRowKeys(tracks.map(\.1.id))
        return VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(zip(tracks.indices, keys)), id: \.1) { i, key in
                let item = tracks[i]
                let explain = { withAnimation(Yoin.spatial) { NotStreamedRow.toggle(key, in: &notStreamedReasons) } }
                LibrarySongRow(album: item.0, track: item.1, current: model.playback.track.id == item.1.id,
                               scheme: scheme, horizontalPadding: 0, libraryAdd: libraryAdd(item.1),
                               reasonShown: notStreamedReasons.contains(key), explain: explain)
                    .trackRow(for: PlaylistEntry(album: item.0, track: item.1)) {
                        // A song Apple won't stream doesn't play: its tap says why (Android SearchSongRow).
                        switch NotStreamedRow.tap(item.1) {
                        case .play: model.play(tracks.map { PlaylistEntry(album: $0.0, track: $0.1) }, startAt: i)
                        case .explain: explain()
                        }
                    }
            }
        }
        .animation(rowsMotion, value: keys)
        .task(id: "\(model.store.generation)|\(ids.joined(separator: ","))") {
            libraryAdder.use(model.store.apple)
            await libraryAdder.refresh(ids)
        }
    }

    /// Android PlaylistListItem: 16 × 10 padding, 48 Thumb (4), 12,
    /// titleSmall over PlaylistMeta (owner, then "N tracks" as a stat).
    private func playlistList(_ items: [LibraryItem]) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(items) { p in
                SecondaryEntityButton(
                    target: .playlist(p),
                    onOpen: {
                        withAnimation(Yoin.spatial) { model.searchActive = false }
                        model.openPlaylist(p.id.rawId)
                    },
                    onPrimaryTap: {
                        withAnimation(Yoin.spatial) { model.searchActive = false }
                        model.openPlaylist(p.id.rawId)
                    }
                ) {
                    HStack(spacing: Tokens.library.ROW_GAP.cg) {
                        CoverArt(palette: p.palette, cornerRadius: 0, seed: 3)
                            .frame(width: Tokens.library.ROW_THUMB.cg, height: Tokens.library.ROW_THUMB.cg)
                            .clipShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
                        VStack(alignment: .leading, spacing: 0) {
                            Text(p.title)
                                .lineLimit(1)
                                .yoinRole(Tokens.type.titleSmall)
                                .foregroundStyle(scheme.onSurface)
                            playlistMeta(p)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(.vertical, Tokens.library.ROW_PADDING_V.cg)
                    .contentShape(.rect)
                }
                .buttonStyle(.plain).pointerHighlight()
                // As Library's playlist row: dragged onto the queue; a playlist the user can write takes
                // songs, albums and playlists dropped on it.
                .yoinDraggable { YoinDrag.playlist(p, model: model) }
                .yoinDropTarget(in: RoundedRectangle(cornerRadius: Tokens.shape.LIST_ROW.cg, style: .continuous),
                                ink: scheme.primary, accepts: YoinDrag.accepts(p, model: model)) {
                    YoinDrag.add($0, to: p, model: model)
                }
            }
        }
        .animation(rowsMotion, value: items.map(\.id))
    }

    /// MetaLine Stat: the number in Medium, tabular; the unit Regular at 60 %.
    @ViewBuilder
    private func playlistMeta(_ p: LibraryItem) -> some View {
        if let n = p.count ?? p.subtitle.split(separator: " ").compactMap({ Int($0) }).first {
            HStack(spacing: Tokens.metaLine.INNER_GAP.cg) {
                Text("\(n)").monospacedDigit().yoinRole(Tokens.type.bodySmall, weight: .medium)
                    .foregroundStyle(scheme.onSurface)
                Text(n == 1 ? "track" : "tracks").yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(scheme.onSurface.opacity(Tokens.metaLine.MUTED_ALPHA))
            }
        } else {
            Text("Playlist").yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant)
        }
    }

    @discardableResult
    private func startLinkResolve(_ submitted: String, allowEmbedded: Bool) -> Task<Bool, Never>? {
        let trimmed = submitted.trimmingCharacters(in: .whitespacesAndNewlines)
        guard OpenInLink.parse(trimmed) != nil || (allowEmbedded && OpenInLink.findFirst(submitted) != nil) else {
            return nil
        }
        if resolvingQuery == submitted, let inFlight = linkResolveTask {
            return inFlight
        }
        linkResolveTask?.cancel()
        resolvingQuery = submitted
        let task = Task { @MainActor in
            let handled = await resolveMusicLink(submitted, allowEmbedded: allowEmbedded)
            if resolvingQuery == submitted {
                resolvingQuery = nil
            }
            return handled
        }
        linkResolveTask = task
        return task
    }

    private func resolveMusicLink(_ submitted: String, allowEmbedded: Bool) async -> Bool {
        let trimmed = submitted.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let parsed = OpenInLink.parse(trimmed) ?? (allowEmbedded ? OpenInLink.findFirst(submitted) : nil) else {
            return false
        }
        let resolved: OpenInLink?
        if parsed.needsRedirectResolution {
            resolved = await model.openIn.lookup.resolve(parsed)
        } else {
            resolved = parsed
        }
        guard !Task.isCancelled, query == submitted, let resolved else { return false }
        if let action = OpenInRouting.directSearchAction(resolved, currentService: currentSearchService) {
            switch action {
            case .openAlbum(let id):
                await model.store.loadAlbum(id)
                if !Task.isCancelled, query == submitted, let album = model.store.album(id) {
                    leaveSearch()
                    query = ""
                    model.open(album)
                    return true
                }
            case .openArtist(let id):
                let meta = await model.openIn.lookup.metadata(resolved)
                guard !Task.isCancelled, query == submitted else { return false }
                leaveSearch()
                query = ""
                model.openArtist(meta?.title ?? "", id: id)
                return true
            case .openPlaylist(let id):
                leaveSearch()
                query = ""
                model.openPlaylist(id)
                return true
            case .lookupTrackAlbum(let service, let trackId):
                let entry: PlaylistEntry? = switch service {
                case .spotify: try? await model.store.spotify?.track(trackId)
                case .appleMusic: await model.store.apple?.catalogEntry(trackId)
                case .tidal, .qobuz, .qqMusic, .netEaseMusic, .amazonMusic, .lineMusic, .deezer: nil
                }
                if !Task.isCancelled, query == submitted, let entry {
                    let albumId = entry.album.id.rawId
                    await model.store.loadAlbum(albumId)
                    guard !Task.isCancelled, query == submitted else { return false }
                    let album = model.store.album(albumId) ?? entry.album
                    leaveSearch()
                    query = ""
                    AlbumTrackFocusRequest.shared.request(songId: entry.track.id, albumId: album.id)
                    model.open(album)
                    return true
                }
            }
        }
        guard !Task.isCancelled, query == submitted else { return false }
        let meta = await model.openIn.lookup.metadata(resolved)
        guard !Task.isCancelled, query == submitted else { return false }
        let keyword = OpenInMatcher.searchKeyword(meta) ?? OpenInMatcher.offlineKeyword(for: resolved)
        guard let keyword, !keyword.isEmpty else { return false }
        if scope == .library && (!model.store.isReal || model.store.searchesCatalog) {
            scope = .catalog
        }
        let trimmedKeyword = keyword.trimmingCharacters(in: .whitespacesAndNewlines)
        activeLinkMatch = meta.flatMap { trimmedKeyword.isEmpty ? nil : (trimmedKeyword, $0) }
        playLinkRewrite(from: submitted, to: keyword)
        return true
    }

    private func playLinkRewrite(from: String, to: String) {
        rewriteAnimTask?.cancel()
        focused = false
        AppModel.dismissKeyboard()
        immediateSearchQuery = to
        query = to
        guard !reduceMotion, from != to else {
            activeRewrite = nil
            rewriteProgress = 1
            return
        }
        rewriteSerial += 1
        let id = rewriteSerial
        activeRewrite = (id: id, from: from, to: to)
        rewriteProgress = 0
        rewriteAnimTask = Task { @MainActor in
            await Task.yield()
            guard !Task.isCancelled, activeRewrite?.id == id else { return }
            // Android LibraryScreen: slowEffectsSpec(Expressive), the expressive slow effects spring.
            withAnimation(Yoin.slowEffects) {
                rewriteProgress = 1
            }
            try? await Task.sleep(for: .milliseconds(Int(520 / LaunchConfig.animationSpeed)))
            guard !Task.isCancelled, activeRewrite?.id == id else { return }
            activeRewrite = nil
        }
    }

    private func close() {
        // Closing puts the keyboard away (the field's `disabled`). Not by hand here first: resigned in the same
        // pass as the fold, it sometimes left the shell's bar hidden (iOS 26.5).
        if let onClose { return onClose() }
        // The field folds back into the circle as Search fades out.
        withAnimation(Yoin.spatial) {
            grown = false
            model.searchActive = false
        }
    }

    /// The bar's search circle, drawn where it rests, while the field hasn't
    /// grown out of it yet (and again as it folds back). Same glyph and size,
    /// matched with the field: one object changes shape.
    /// Always mounted, the source role handed back and forth: a removed
    /// source stays a source through its fade, and the field stopped
    /// mid-way until it was gone (the 11-04 "ghost field").
    @ViewBuilder
    private var circleStandIn: some View {
        let r = model.searchCircleFrame
        if r.width > 0 {
            GeometryReader { g in
                let o = g.frame(in: .global).origin
                YoinIcon("search", size: 24)
                    .foregroundStyle(Yoin.ink)
                    .frame(width: r.width, height: r.height)
                    .labSearchGlass(scheme: scheme, in: .capsule)
                    .opacity(!showsField && model.searchActive ? 1 : 0)
                    .animation(nil, value: showsField)
                    .matchedGeometryEffect(id: "search.field", in: morph, isSource: !showsField)
                    .padding(.leading, r.minX - o.x)
                    .padding(.top, r.minY - o.y)
            }
            .ignoresSafeArea()
            .allowsHitTesting(false)
        }
    }
}

/// Morphs a pasted music link into its resolved search keyword inside SearchView and SearchByLinkDemo.
struct SearchLinkRewriteText: View, @preconcurrency Animatable {
    var fromQuery: String
    var toQuery: String
    var progress: CGFloat
    var scheme: CoverScheme

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    var body: some View {
        let clamped = min(max(progress, 0), 1)
        let outP = min(max(clamped / 0.45, 0), 1)
        let inP = min(max((clamped - 0.25) / 0.75, 0), 1)
        let sweepAlpha = sin(clamped * .pi) * 0.14
        ZStack(alignment: .leading) {
            if sweepAlpha > 0.002 {
                // Android: RoundedCornerShape(10.dp), 8 dp in from the field's top and bottom.
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(scheme.primary.opacity(sweepAlpha))
                    .padding(.vertical, 8)
            }
            if outP < 1 {
                Text(fromQuery)
                    .font(.gsf(16))
                    .lineLimit(1)
                    .foregroundStyle(Yoin.inkVariant.opacity(1 - outP))
                    .offset(y: -10 * outP)
                    .scaleEffect(1 - 0.04 * outP, anchor: .leading)
            }
            if inP > 0 {
                Text(toQuery)
                    .font(.gsf(16))
                    .lineLimit(1)
                    .foregroundStyle(Yoin.ink.opacity(inP))
                    .offset(y: 10 * (1 - inP))
                    .scaleEffect(0.96 + 0.04 * inP, anchor: .leading)
            }
        }
        .clipped()
    }
}
