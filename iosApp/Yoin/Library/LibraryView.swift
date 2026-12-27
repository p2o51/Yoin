import SwiftUI
import YoinShared

/// Library root, ported from Android ui/library/LibraryScreen.kt and LibraryCollection.kt (#436): search
/// pill + avatar header (no title on Compact), filter chips with the ✕ that appears while one is on, then
/// one collection every view shares (LibraryCollection.swift): the head row (the sort, the grid / list
/// switch), and the view's cells in a grid (3 columns on a phone, more on a wider pane; 16 sides, 12 / 16
/// gaps) or in rows. Songs reads the newest albums' songs page by page on Subsonic; Favorites groups starred
/// artists, albums and songs. Numbers are cited in iosApp/docs/fidelity/library.md.
///
/// iOS adaptations: the pill opens the shared Search screen; covers follow
/// the iOS bare-cover rule; the header floats in glass over the grid, the
/// filter chips are the style Glass Lab picks under it (LibraryFilterRow;
/// World: one glass track with a tinted lozenge).
struct LibraryView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.zoomNamespace) private var zoomNS
    @Environment(\.horizontalSizeClass) private var hSize
    @Environment(\.verticalSizeClass) private var vSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// The header avatar's target in the window: the account card grows out of it.
    @State private var accountFrame: CGRect = .zero
    @State private var width: CGFloat = 370
    @State private var position = ScrollPosition()
    @State private var scrollState = LibraryScrollState()
    @State private var naming = false
    @State private var newName = ""
    @State private var order = LibraryOrderMemo()
    @State private var turns = LibraryCollection.Turns()
    /// The Albums view's kind filter (Android PR #343: All / Albums / Singles & EPs / Compilations).
    /// The Inbox's "+" sheet and its capacity page (Android InboxAddSheet / InboxCapacityActivity).
    @State private var inboxAdding = false
    /// The way the Inbox widget asked for (nil: the "+" button's sheet), and which launch it was.
    @State private var inboxWay: WidgetLink.InboxWay?
    @State private var inboxSheetSerial = 0
    @State private var inboxCapacity = false
    /// What the Inbox draws over the whole page: pictures in the air, opened pieces (Android InboxStage).
    @State private var inboxStage = InboxStage()
    /// What the bars leave of the page.
    @State private var inboxHeight: CGFloat = 0
    /// Now, a minute at a time, for the Inbox's days and ages.
    @State private var inboxNow = Date()
    /// True only during the brief grid ↔ list morph transition so settled scrolling uses fast native stacks.
    @State private var morphingLayout = false
    @State private var morphSettleTask: Task<Void, Never>?
    @State private var marqueeScrollGate = MarqueeScrollGate()

    /// Filter, sorts and positions outlive the page (Android keeps them in
    /// its ViewModel): Home → Library comes back to the same view.
    private var memory: LibraryMemory { .shared }
    private var filter: LibraryKind? { LibraryFilterRow.offered(memory.filter, kinds: filterKinds) }
    /// Android LibraryViewModel: Favorites only where the source has favorites of its own (Subsonic's
    /// starred). Apple Music has none, and Spotify's are its Liked Songs, already the Songs view.
    private var filterKinds: [LibraryKind] {
        LibraryFilterRow.kinds(favorites: !model.store.isReal || model.store.client != nil)
    }
    private var tab: LibraryMemory.Tab { LibraryMemory.Tab(filter) }
    private var sort: LibrarySortOrder { memory.sort(for: tab, offered: sortOptions) }

    /// The grid in rows for the shared fast-scroller mapping (FastScrollMath,
    /// YoinShared): Android's knee mapping, where the thumb tracks the top row
    /// and the last stretch of the track covers the final screen.
    struct ScrollMetrics: Equatable {
        var offset: CGFloat = 0, content: CGFloat = 1, viewport: CGFloat = 1, insets: CGFloat = 0

        func rows(_ items: Int, columns: Int) -> Int32 {
            FastScrollMath.shared.lineCount(itemCount: Int32(items), itemsPerLine: Int32(columns))
        }

        func rowHeight(_ items: Int, columns: Int) -> CGFloat { content / CGFloat(max(1, rows(items, columns: columns))) }

        func rowsPerScreen(_ items: Int, columns: Int) -> Float { Float(viewport / rowHeight(items, columns: columns)) }

        func fraction(_ items: Int, columns: Int) -> CGFloat {
            let row = rowHeight(items, columns: columns)
            return CGFloat(FastScrollMath.shared.handleFraction(
                position: Float(offset / row), lines: rows(items, columns: columns),
                linesPerScreen: rowsPerScreen(items, columns: columns)))
        }

        /// The scroll offset for thumb fraction `f`.
        func offset(for f: CGFloat, _ items: Int, columns: Int) -> CGFloat {
            CGFloat(FastScrollMath.shared.positionFor(
                fraction: Float(f), lines: rows(items, columns: columns),
                linesPerScreen: rowsPerScreen(items, columns: columns))) * rowHeight(items, columns: columns)
        }

        func worthShowing(_ items: Int, columns: Int) -> Bool {
            FastScrollMath.shared.isWorthShowing(itemCount: Int32(items), itemsPerLine: Int32(columns),
                                                 linesPerScreen: rowsPerScreen(items, columns: columns))
        }
    }

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark)
                     : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    /// Android libraryGridCells: Fixed(3) on a phone's width; past it the
    /// cells stay phone-sized and the count follows the width (min 96, a
    /// landscape phone's short window 100).
    private func columns(_ itemCount: Int) -> Int {
        let base = LibraryGrid.columns(width: width, regularWidth: hSize == .regular, compactHeight: vSize == .compact)
        // A short view past the phone's width grows its cells (Android LibrarySparseCells, owner 2026-11-12);
        // never the phone's fixed three or a short landscape window.
        guard vSize != .compact, hSize == .regular || width >= 600, gridViewport > 0 else { return base }
        return LibraryGrid.sparseColumns(itemCount: itemCount, baseColumns: base, width: width - 32,
                                         height: gridViewport, leading: LibraryGrid.sparseSortRow)
    }
    /// The grid's visible height: the scroll view less its top bar (header, chips) and bottom inset, and the
    /// grid's top padding (Android: maxHeight − 8 − the floating bar's padding).
    @State private var gridViewport: CGFloat = 0
    /// The song rows (by occurrence key) whose "Apple Music doesn't stream" reason is open.
    @State private var notStreamedReasons: Set<String> = []
    /// The leading lines' height (the head row, Albums' kind tabs, Random mix) over the items.
    @State private var leadingHeight: CGFloat = 0
    private var cell: CGFloat { LibraryGrid.cell(width: width, columns: columns(ordered.items.count)) }

    /// Android librarySortOptions: only orders the data can back (see `LibrarySortOptions`).
    private var sortOptions: [LibrarySortOrder] {
        LibrarySortOptions.options(for: filter, playlistsDated: LibrarySortOptions.playlistsDated(model.store.playlists))
    }

    private var sorter: LibrarySorter {
        LibrarySorter(recents: model.store.libraryRecents(), ignoresArticles: model.store.client != nil)
    }

    /// Sorted items for the current view and sort, with the fast scroller's
    /// sections. Built once per view, sort and data change: body runs every
    /// scroll frame, and sorting a few thousand albums each time pinned the
    /// main thread (build 8: 89% CPU, then a watchdog kill).
    private var ordered: LibraryOrderMemo.Value {
        let sort = sort
        let filter = filter
        return order.value(for: .init(filter: filter, sort: sort, byYou: false, real: model.store.isReal)) {
            let base = filtered
            // Albums: the kinds the shelf holds (the kind tabs show for two or more); the collection narrows
            // the shelf to the one picked (By You likewise narrows Playlists there).
            let kinds = filter == .albums ? ReleaseMarks.offeredFilters(base.map { $0.album?.releaseType }) : []
            let sorter = sorter
            let items = sorter.sorted(base, by: sort)
            return .init(items: items, sections: LibraryScrollIndex.sections(items, sort: sort, sorter: sorter),
                         kindFilters: kinds)
        }
    }

    /// Android PlaylistsByYou: offered only when the playlists are mixed
    /// (some the user's, some someone else's), so it never empties the list.
    private var byYouAvailable: Bool { LibraryFilterRow.byYouAvailable(model.store.playlists) }

    private var filtered: [LibraryItem] {
        if model.store.isReal {
            let store = model.store
            switch filter {
            case .none: return store.libraryItems
            case .albums: return store.libraryItems.filter { $0.kind == .album }
            case .artists: return store.artists
            case .playlists: return store.playlists
            case .songs, .favorites: return []
            }
        }
        var all = model.library.libraryItems()
        #if DEBUG
        // `-libraryKindsDemo YES`: the mock's albums as albums, EPs and singles in turn (Albums' kind tabs, QA).
        if UserDefaults.standard.bool(forKey: "libraryKindsDemo") {
            let kinds: [ReleaseKind] = [.album, .ep, .single]
            var n = 0
            for i in all.indices where all[i].kind == .album {
                all[i].album?.kind = kinds[n % kinds.count]
                n += 1
            }
        }
        #endif
        switch filter {
        case .none: return all
        case .albums: return all.filter { $0.kind == .album }
        case .artists: return all.filter { $0.kind == .artist }
        case .playlists: return all.filter { $0.kind == .playlist }
        case .songs, .favorites: return []
        }
    }

    var body: some View {
        let ordered = ordered
        let collection = collection(ordered)
        let laid = LibraryCollection.groups(collection.cells)
        let gridID = gridID(laid)
        ScrollView {
            // One collection for every view (Android LibraryCollection): the chips filter it, so a switch
            // moves the cells two views share instead of swapping pages. Grid contentPadding top 8.
            VStack(alignment: .leading, spacing: 0) {
                // The Inbox chip on (Android #472): the collection's place takes the Inbox's own view.
                if memory.inbox {
                    InboxPane(width: width, height: max(0, inboxHeight - Tokens.library.GRID_TOP_PADDING.cg), scheme: scheme, stage: inboxStage, now: inboxNow,
                              kindFilter: inboxKindShown, onScroll: scrollInbox) { inboxCapacity = true }
                        .transition(.opacity)
                } else {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(laid.leading) { wideCell($0, ordered: ordered) }
                }
                .padding(.horizontal, 16)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { leadingHeight = $0 }
                collectionGrid(laid)
                    .id(gridID)
                    .transition(.opacity.animation(Yoin.effects))
                ForEach(laid.trailing) { wideCell($0, ordered: ordered) }
                // All with one list failed: the others stay, its Retry under them.
                if model.store.isReal && collection.itemCount > 0 && filter != .songs && filter != .favorites {
                    loadState(empty: false)
                }
                }
            }
            .animation(Yoin.effects, value: memory.inbox)
            .padding(.top, Tokens.library.GRID_TOP_PADDING.cg)
        }
        .offeredWidth { width = $0 }
        // Its own frame is what the bars leave of it.
        .onGeometryChange(for: CGRect.self) { $0.frame(in: .global)
        } action: { frame in
            inboxStage.pageFrame = frame
            if abs(inboxHeight - frame.height) > 0.5 { inboxHeight = frame.height }
        }
        .contentMargins(.bottom, 24, for: .scrollContent)
        .scrollEdgeEffectStyle(.soft, for: [.top, .bottom])
        .scrollPosition($position)
        .environment(\.marqueeScrollGate, marqueeScrollGate)
        .onScrollPhaseChange { _, phase in
            marqueeScrollGate.setScrolling(phase == .interacting || phase == .decelerating)
        }
        .onScrollGeometryChange(for: ScrollMetrics.self) {
            ScrollMetrics(offset: $0.contentOffset.y + $0.contentInsets.top, content: $0.contentSize.height,
                          viewport: $0.containerSize.height, insets: $0.contentInsets.top + $0.contentInsets.bottom)
        } action: { old, m in
            scrollState.update(m)
            let visible = m.viewport - m.insets - Tokens.library.GRID_TOP_PADDING.cg
            if abs(visible - gridViewport) > 0.5 { gridViewport = visible }
            memory.offsets[tab] = m.offset
            if abs(m.offset - old.offset) > 0.5 {
                marqueeScrollGate.noteScrollActivity()
            }
            scrollState.wake()
        }
        .task(id: LoadKey(generation: model.store.generation, filter: filter)) {
            await model.store.loadLibrary(filter)
        }
        .refreshable { if model.store.isReal { await reload(force: true) } }
        // Header and chips stay put (Android: only the grid scrolls) and float
        // over the grid as glass, so they sit in a top safe-area bar and the
        // system soft edge runs under them.
        .safeAreaBar(edge: .top) {
            // Android: the app bar (64), the chips right under it, then the
            // Column's 4 gap. The chips' 4 vertical padding (room for the
            // glass press bloom) overlaps the bar and is that 4 gap.
            // The track styles keep 8 between the field and the track, so
            // the two capsules read as a pair, not one stacked slab.
            // Under it all, the album page's top (TopEdgeBlur).
            Group {
            if wideHeader {
                // Android's wide Library app bar: the search field at its own width, the chips beside it,
                // the account at the end (a full-width field read as a bar across the whole page).
                HStack(spacing: 8) {
                    searchPill.frame(width: Self.wideSearchWidth)
                    chips
                        .opacity(model.searchActive ? 0 : 1)
                        .animation(model.searchActive ? nil : Yoin.effects, value: model.searchActive)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    accountButton
                }
                .padding(.leading, 16)
                .padding(.trailing, 16)
                .padding(.top, SearchView.headerTop)
                .padding(.bottom, 4)
            } else {
            VStack(alignment: .leading, spacing: LibraryFilterRow.Style.current.isTrack ? 0 : -4) {
                header
                chips
                    // Search's own chips come up in this band: Library's
                    // leave at once and Search's arrive a beat later (fade
                    // through), never both at half.
                    .opacity(model.searchActive ? 0 : 1)
                    .animation(model.searchActive ? nil : Yoin.effects, value: model.searchActive)
            }
            }
            }
            .topEdgeBlur(scheme.surfaceContainer)
        }
        .overlay {
            // All, Artists, Albums and Playlists (a handle only), past three screens; not Songs nor Favorites.
            if LibraryCollection.hasFastScroller(tab) && !memory.inbox {
                LibraryScrollerOverlay(
                    scrollState: scrollState,
                    sections: collection.sections,
                    itemCount: collection.itemCount,
                    columns: activeColumns(collection.itemCount),
                    scheme: scheme,
                    wideHeader: wideHeader
                ) { y in
                    position.scrollTo(y: y)
                }
            }
        }
        .overlay(alignment: .bottomTrailing) {
            if memory.inbox {
                InboxAddEntry(stage: inboxStage, scheme: scheme, open: openInboxSheet)
                    .transition(.scale(scale: 0.6).combined(with: .opacity))
            } else if filter == .playlists && canCreatePlaylist {
                newPlaylistButton.transition(.scale(scale: 0.6).combined(with: .opacity))
            }
        }
        // Over the header too: covers fly into its chips.
        .overlay { InboxStageLayer(stage: inboxStage, scheme: scheme, now: inboxNow) }
        .task(id: memory.inbox) {
            guard memory.inbox else { return }
            inboxNow = Date()
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(60))
                inboxNow = Date()
            }
        }
        .sheet(isPresented: $inboxAdding, onDismiss: { inboxWay = nil }) {
            InboxAddSheet(initialMode: inboxWay.map(InboxAddSheet.mode) ?? (InboxDemo.sheet?.hasPrefix("barcode") == true ? .barcode
                              : InboxDemo.sheet == "identify" ? .identify : .pick),
                          pasteOnOpen: inboxWay == .paste,
                          demoPaste: InboxDemo.paste)
                // A new launch from the widget while the sheet is up opens it afresh in that way.
                .id(inboxSheetSerial)
        }
        // The Inbox widget's keys (Android TakeInboxLaunch): the chip on (done by the launch), then the sheet in
        // that way, once.
        .onChange(of: memory.inboxLaunch, initial: true) { _, launch in
            guard launch != nil, let taken = memory.takeInboxLaunch() else { return }
            inboxCapacity = false
            inboxWay = taken.way
            inboxSheetSerial = taken.serial
            inboxAdding = true
        }
        .sheet(isPresented: $inboxCapacity) { InboxCapacitySheet() }
        .task {
            // Screenshots (DEBUG): `-inboxSheetDemo pick|paste|pastefield|pastebad|barcode|identify`, `-inboxCapacityDemo YES`.
            guard memory.inbox else { return }
            try? await Task.sleep(for: .milliseconds(600))
            if InboxDemo.sheet != nil { inboxAdding = true } else if InboxDemo.capacity { inboxCapacity = true }
        }
        .alert("New playlist", isPresented: $naming) {
            TextField("Name", text: $newName)
            Button("Cancel", role: .cancel) {}
            Button("Create") { PlaylistActions.shared.create(newName, with: [], store: model.store) }
                .disabled(newName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .onAppear {
            if LaunchConfig.screen == "library-scroller" {
                Task { @MainActor in
                    try? await Task.sleep(for: .milliseconds(400))
                    position.scrollTo(y: scrollState.metrics.offset(for: 0.45, collection.itemCount,
                                                                    columns: activeColumns(collection.itemCount)))
                }
            } else if let y = memory.offsets[tab], y > 0 {
                // Back where this view was left (Android keeps each tab's state).
                position.scrollTo(y: y)
            }
        }
        #if DEBUG
        // `-libraryLayoutDemo toggle`: the grid ↔ list switch every 2.5 s (motion QA, screen recordings).
        .task {
            guard UserDefaults.standard.string(forKey: "libraryLayoutDemo") == "toggle" else { return }
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(2500))
                switchLayout(to: layout == .grid ? .list : .grid)
            }
        }
        #endif
        .onDisappear {
            scrollState.cancelSleep()
            morphSettleTask?.cancel()
            morphSettleTask = nil
            morphingLayout = false
            marqueeScrollGate.scrolling = false
        }
        .onChange(of: model.store.generation) { _, _ in memory.offsets = [:] }
        // The sorts are the account's own, kept across launches.
        .onChange(of: model.store.homeScope, initial: true) { _, scope in memory.scope = scope }
        .background(
            LinearGradient(colors: [scheme.surfaceContainer, scheme.background, scheme.surfaceContainerLow],
                           startPoint: .top, endPoint: .bottom)
            .ignoresSafeArea()
        )
    }

    // MARK: Header: search pill + avatar

    /// Android Wide (≥ 840): the app bar holds the field and the chips in one row.
    private var wideHeader: Bool { width >= 840 }
    static let wideSearchWidth: CGFloat = 360

    private var header: some View {
        HStack(spacing: 8) {
            searchPill
            accountButton
        }
        .padding(.horizontal, 16)
        .padding(.top, SearchView.headerTop)
        .padding(.bottom, 4)
    }

    private var searchPill: some View {
            Button { model.openSearch(from: .library) } label: {
                LibrarySearchPillLabel()
            }
            .buttonStyle(.plain).pointerHighlight()
            .labSearchGlass(scheme: scheme, in: .capsule)
            // Search's field takes this exact rect. Opened from here the two
            // coincide and the pill simply stays under it; grown from the
            // bar's circle, the pill steps aside so no second field waits here.
            .opacity(model.searchActive && model.searchOrigin == .bar ? 0 : 1)
            .animation(Yoin.effects, value: model.searchActive)
    }

    private var accountButton: some View {
            // The account Library is reading, as on Home (Android: 资料库也要显示当前的账号).
            // A short tap: the account card, minus Home's own Edit Home (Android HomeAccountSwitcherHost).
            Button { if !AccountFan.shared.swallowsTap { openAccountCard() } } label: {
                HeaderAccountAvatar(profile: model.headerProfile,
                                    shape: model.headerProfileShape,
                                    fallback: scheme.primary, onFallback: scheme.onPrimary,
                                    ring: scheme.surfaceContainer,
                                    needsReconnect: model.activeNeedsReconnect, error: scheme.error)
                    .opacity(AccountSwitcher.shared.shown ? 0 : 1)
            }
            // The pointer's highlight round the avatar, not a square behind it (YOI-97).
            .buttonStyle(.plain).contentShape(.hoverEffect, Circle()).pointerHighlight()
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { accountFrame = $0 }
            #if DEBUG
            // `-accountCardOpen library`: the card, a beat after Library shows (QA screenshots).
            .task {
                guard UserDefaults.standard.string(forKey: "accountCardOpen") == "library" else { return }
                try? await Task.sleep(for: .seconds(3))
                openAccountCard()
            }
            #endif
            .accessibilityLabel("Account")
            .accessibilityValue(model.headerAccountValue)
            // Hold and slide onto another account (Android #162).
            .accountQuickSwitch(accounts: model.quickSwitchAccounts, shapes: model.profiles.avatarShapes) { model.quickSwitch(to: $0) }
    }

    private func openAccountCard() {
        model.openAccountCard(avatarTarget: accountFrame, reduced: reduceMotion, editHome: nil)
    }

    // MARK: Chips

    /// Android LibraryFilterRow, in the style Glass Lab picks (see
    /// LibraryFilterRow below; Android-faithful tonal chips by default).
    private var chips: some View {
        LibraryChipsBar(
            scrollState: scrollState,
            filter: Binding(get: { memory.inbox ? nil : filter }, set: { select($0) }),
            kinds: filterKinds,
            inbox: Binding(get: { memory.inbox }, set: { on in
                memory.offsets[tab] = scrollState.metrics.offset
                memory.inbox = on
                position.scrollTo(y: on ? 0 : memory.offsets[tab] ?? 0)
            }),
            inboxFull: InboxStore.shared.full,
            onInboxFull: { inboxCapacity = true },
            stage: inboxStage,
            parts: tabParts,
            onClearParts: clearParts,
            scheme: scheme,
            style: LibraryFilterRow.Style.current
        )
    }

    // MARK: Tab parts

    /// A view's own sub-views for the chip row's split pill (YOI-92, Android rememberLibraryTabParts): Playlists'
    /// All | By You (while the playlists are mixed), Albums' kinds and Favorites' groups (while there are two or
    /// more), the Inbox's kinds (likewise). Each view's pick is kept for the session (LibraryMemory).
    private func tabParts(_ chip: LibraryFilterRow.Chip) -> LibraryTabParts? {
        let all = String(localized: "All")
        switch chip {
        case .inbox:
            let kinds = inboxKindsOffered
            guard !kinds.isEmpty else { return nil }
            return LibraryTabParts(
                labels: [all] + kinds.map(Self.inboxKindLabel),
                selected: memory.inboxKind.flatMap { kinds.firstIndex(of: $0).map { $0 + 1 } } ?? 0,
                keys: ["libraryPart.inbox.all"] + kinds.map { "libraryPart.inbox.\($0.rawValue)" },
                onSelect: { memory.inboxKind = $0 == 0 ? nil : kinds[$0 - 1] })
        case .kind(.playlists):
            guard byYouAvailable else { return nil }
            return LibraryTabParts(
                labels: [all, String(localized: "By You")],
                selected: memory.byYou ? 1 : 0,
                keys: ["libraryPart.playlists.all", "libraryPart.playlists.byYou"],
                onSelect: { memory.byYou = $0 == 1 })
        case .kind(.albums):
            // The kinds the shelf holds, once Albums is the view on (they are read with its list).
            let kinds = filter == .albums ? ordered.kindFilters : []
            guard !kinds.isEmpty else { return nil }
            return LibraryTabParts(
                labels: kinds.map(\.label),
                selected: kinds.firstIndex(of: memory.albumKind) ?? 0,
                keys: kinds.map { "kind.\($0.rawValue)" },
                onSelect: { memory.albumKind = kinds[$0] })
        case .kind(.favorites):
            let sections = favoritesSectionsOffered
            guard !sections.isEmpty else { return nil }
            return LibraryTabParts(
                labels: [all] + sections.map(\.title),
                selected: memory.favoritesSection.flatMap { sections.firstIndex(of: $0).map { $0 + 1 } } ?? 0,
                keys: ["libraryPart.favorites.all"] + sections.map { "libraryPart.favorites.\($0.rawValue)" },
                onSelect: { memory.favoritesSection = $0 == 0 ? nil : sections[$0 - 1] })
        case .kind:
            return nil
        }
    }

    /// The ✕: the view on goes back to its All as well.
    private func clearParts() {
        if memory.inbox { memory.inboxKind = nil; return }
        switch filter {
        case .playlists?: memory.byYou = false
        case .albums?: memory.albumKind = .all
        case .favorites?: memory.favoritesSection = nil
        default: break
        }
    }

    /// The Inbox's add sheet, in one of its ways.
    private func openInboxSheet(_ way: WidgetLink.InboxWay) {
        inboxWay = way
        inboxSheetSerial += 1
        inboxAdding = true
    }

    /// How near its top the page is for a piece that comes in there to bring it up.
    private static let inboxNearTop: CGFloat = 240

    private func scrollInbox(_ to: InboxScroll) {
        let at = scrollState.metrics.offset
        switch to {
        case .by(let distance): withAnimation(Yoin.spatial) { position.scrollTo(y: max(0, at + distance)) }
        case .newOnTop:
            guard at > 0.5, at < Self.inboxNearTop else { return }
            withAnimation(Yoin.spatial) { position.scrollTo(y: 0) }
        }
    }

    private var inboxKindsOffered: [InboxKind] {
        let store = InboxStore.shared
        return LibraryCollection.inboxKindsOffered(store.items.map(\.entry.kind) + store.archived.map(\.kind))
    }

    /// The Inbox's kind picked, while the Inbox still holds it (else every kind).
    private var inboxKindShown: InboxKind? {
        memory.inboxKind.flatMap { inboxKindsOffered.contains($0) ? $0 : nil }
    }

    private var favoritesSectionsOffered: [LibraryFavoritesSection] {
        LibraryCollection.favoritesSectionsOffered(
            LibraryFavorites(artists: favoriteArtists, albums: favoriteAlbums, songs: favoriteEntries))
    }

    private static func inboxKindLabel(_ kind: InboxKind) -> String {
        switch kind {
        case .song: String(localized: "Songs")
        case .album: String(localized: "Albums")
        case .playlist: String(localized: "Playlists")
        case .artist: String(localized: "Artists")
        case .image: InboxImageCopy.filter
        }
    }

    /// Another view: this one's place is kept, the new one's comes back.
    private func select(_ kind: LibraryKind?) {
        memory.offsets[tab] = scrollState.metrics.offset
        memory.inbox = false
        memory.filter = kind
        position.scrollTo(y: memory.offsets[LibraryMemory.Tab(kind)] ?? 0)
    }

    // MARK: Collection

    /// What the view lists, as Android's LibraryUiState.Content holds it: the view's own list (nil while it
    /// hasn't come), By You, Songs' sample and foot, and the scroller's sections.
    private func collectionState(_ ordered: LibraryOrderMemo.Value) -> LibraryCollectionState {
        var s = LibraryCollectionState(tab: tab)
        let demoEmpty = emptyDemo != nil
        let items = demoEmpty ? [] : loadedOrNil(ordered.items)
        switch tab {
        case .all: s.allItems = items
        case .playlists:
            s.playlists = items
            s.playlistsByYou = memory.byYou && byYouAvailable
        case .artists: s.artists = items
        case .albums: s.albums = items
        case .songs:
            s.songs = demoEmpty ? [] : loadedOrNil(songEntries)
            s.canReshuffleSongs = model.store.songsAreRandomMix
            s.songsMore = model.store.isReal ? model.store.songsMore : .none
        case .favorites:
            let starred = LibraryFavorites(artists: favoriteArtists, albums: favoriteAlbums, songs: favoriteEntries)
            let empty = starred.artists.isEmpty && starred.albums.isEmpty && starred.songs.isEmpty
            s.favorites = demoEmpty ? LibraryFavorites(artists: [], albums: [], songs: [])
                : empty && !viewSettled ? nil : starred
        }
        if LibraryCollection.hasScrollSections(tab) { s.scrollSections[tab] = ordered.sections }
        return s
    }

    /// A list that came back empty, or nil while the view's lists are still on their way (a failed read
    /// counts as come: its Retry stands in the empty state).
    private func loadedOrNil<T>(_ list: [T]) -> [T]? {
        list.isEmpty && !viewSettled ? nil : list
    }

    /// Every list the view reads has answered (or one failed); the mock's always have.
    private var viewSettled: Bool {
        guard model.store.isReal else { return true }
        let phases = phaseKeys.map { model.store.phase($0) }
        return phases.contains(.failed) || phases.allSatisfy { $0 == .loaded }
    }

    private func collection(_ ordered: LibraryOrderMemo.Value) -> LibraryCollectionModel {
        LibraryCollection.model(collectionState(ordered), kindFilters: ordered.kindFilters, kindFilter: memory.albumKind,
                                favoritesSection: memory.favoritesSection)
    }

    /// The layout the whole collection is in (one for every view, kept on this device).
    private var layout: LibraryLayout { memory.layout }
    private var listMode: Bool { layout == .list }
    /// The morph's progress: 0 the grid, 1 the list; it runs on the switch's spring.
    private var progress: CGFloat { listMode ? 1 : 0 }

    /// List rows side by side past a phone's width (Android libraryListCells: compact = the phone's
    /// window, not a short landscape one).
    private var listColumns: Int {
        let compact = vSize != .compact && hSize != .regular && width < 600
        return LibraryCollection.listColumns(width: width, compact: compact)
    }

    private var rowWidth: CGFloat { LibraryGrid.cell(width: width, columns: listColumns) }

    /// The grid's columns for [itemCount] cells, or the list's.
    private func activeColumns(_ itemCount: Int) -> Int { listMode ? listColumns : columns(itemCount) }

    /// Grid ↔ list. The first cell shown stays at the top (Android: the lazy grid keeps its first item); at
    /// the top nothing scrolls, so the switch is seen whole. With Reduce Motion, or the morph off, the two
    /// layouts cross-fade.
    private func switchLayout(to next: LibraryLayout) {
        guard next != layout else { return }
        let m = scrollState.metrics
        var target: CGFloat?
        if m.offset > 1 {
            let count = max(1, collection(ordered).itemCount)
            let from = (columns: activeColumns(count), line: lineHeight(listMode))
            let to = (columns: next == .list ? listColumns : columns(count), line: lineHeight(next == .list))
            let first = max(0, Int((m.offset - leadingHeight) / from.line)) * from.columns
            target = leadingHeight + CGFloat(first / max(1, to.columns)) * to.line
        }
        let morph = LibraryCollection.layoutMorph && !reduceMotion
        if morph {
            morphSettleTask?.cancel()
            if !morphingLayout {
                var instant = Transaction()
                instant.disablesAnimations = true
                withTransaction(instant) { morphingLayout = true }
                // Let `LibraryMorphLayout` mount at the starting `progress` before animating to `next`.
                Task { @MainActor in
                    withAnimation(Yoin.spatial) {
                        memory.layout = next
                        if let target { position.scrollTo(y: target) }
                    }
                }
            } else {
                withAnimation(Yoin.spatial) {
                    memory.layout = next
                    if let target { position.scrollTo(y: target) }
                }
            }
            morphSettleTask = Task { @MainActor in
                try? await Task.sleep(for: .milliseconds(650))
                guard !Task.isCancelled else { return }
                var instant = Transaction()
                instant.disablesAnimations = true
                withTransaction(instant) { morphingLayout = false }
            }
        } else {
            withAnimation(Yoin.effects) {
                memory.layout = next
                if let target { position.scrollTo(y: target) }
            }
        }
    }

    /// One line of the grid or the list, gap included (a grid card: cover, 5, title 20, subtitle 16).
    private func lineHeight(_ list: Bool) -> CGFloat {
        list ? LibraryMorph.listThumb + LibraryCollection.listRowGap
            : cell + LibraryMorph.gridTextGap + 36 + Tokens.library.GRID_GUTTER_V.cg
    }

    /// One grid for every order and layout while its cells glide; under Reduce Motion another for each.
    private func gridID(_ laid: LibraryCollection.Groups) -> String {
        if reduceMotion { return "\(layout.rawValue) \(turns.turn(for: laid))" }
        return LibraryCollection.layoutMorph ? "collection" : layout.rawValue
    }

    /// The items, in the grid's columns or the list's, Favorites' groups under their titles. One grid for
    /// every view: a cell the next view lists too glides to its new place, the rest fade. Under Reduce Motion
    /// nothing glides: the grid cross-fades to the new order ([gridID]).
    private func collectionGrid(_ laid: LibraryCollection.Groups) -> some View {
        let groups = laid.groups
        let count = groups.reduce(0) { $0 + $1.cells.count }
        let n = activeColumns(count)
        let side = LibraryGrid.cell(width: width, columns: columns(count))
        let gutter = Tokens.library.GRID_GUTTER_H.cg
        let currentScheme = scheme
        let item = GridItem(.fixed(listMode ? rowWidth : side), spacing: gutter, alignment: .top)
        return LazyVGrid(columns: Array(repeating: item, count: n), alignment: .leading,
                         spacing: listMode ? LibraryCollection.listRowGap : Tokens.library.GRID_GUTTER_V.cg) {
            ForEach(groups) { group in
                Section {
                    ForEach(group.cells) { c in
                        itemCell(c, side: side, scheme: currentScheme)
                            .transition(.opacity.animation(Yoin.effects))
                    }
                } header: {
                    if let title = group.title { sectionHeader(title.title) }
                }
            }
        }
        .padding(.horizontal, 16)
        // Android animateItem: arrivals, removals and a new order move on the
        // spatial spring and fade on the effects one.
        .animation(reduceMotion ? nil : Yoin.spatial, value: laid.signature)
    }

    @ViewBuilder
    private func wideCell(_ c: LibraryCell, ordered: LibraryOrderMemo.Value) -> some View {
        switch c {
        case .head: headRow
        case .status(let loading): statusCell(loading: loading).transition(.opacity.animation(Yoin.effects))
        case .foot: songsFoot
        case .section(let s): sectionHeader(s.title)
        case .artist, .album, .playlist, .song: EmptyView()
        }
    }

    /// The view's list hasn't come yet, or came empty (a failed read: its Retry; a lost sign-in: Reconnect).
    @ViewBuilder
    private func statusCell(loading: Bool) -> some View {
        if let demo = emptyDemo {
            demo
        } else if model.store.isReal {
            loadState(empty: true)
        } else {
            emptyPanel
        }
    }

    /// The head of the collection, Spotify's "↕ Recents ……… ⊞" (Android LibraryCollectionHead): the view's
    /// order on the left where it offers two or more, the grid / list switch at the right end on every view.
    /// One row for every filter, so a switch leaves it in place.
    private var headRow: some View {
        HStack(spacing: 0) {
            if sortOptions.count > 1 {
                sortRow.transition(.opacity.animation(Yoin.effects))
            } else if filter == .songs && model.store.songsAreRandomMix {
                // Songs as a random sample: its order is the sample (Android LibraryCollectionHead's onReshuffle).
                randomMixTool.transition(.opacity.animation(Yoin.effects))
            }
            Spacer(minLength: 0)
            layoutToggle
        }
        .frame(minHeight: 48)
    }

    /// Grid ↔ list at the head's end (Android LibraryLayoutToggle). The mark is the layout a tap switches to:
    /// rows while the grid shows, cards while the list does.
    private var layoutToggle: some View {
        let next: LibraryLayout = layout == .grid ? .list : .grid
        return Button { switchLayout(to: next) } label: {
            ZStack {
                YoinIcon(next == .list ? "view_list" : "view_cards", size: 20)
                    .id(next)
                    .transition(.scale(scale: 0.6).combined(with: .opacity))
            }
            .foregroundStyle(scheme.onSurfaceVariant)
            .frame(width: 48, height: 48)
            .contentShape(.circle)
            .animation(Yoin.effects, value: next)
        }
        .buttonStyle(.plain).pointerHighlight()
        // The mark's own edge sits on the page's: the button's padding reaches into the margin.
        .offset(x: 14)
        .sensoryFeedback(.selection, trigger: layout)
        .accessibilityLabel(next == .list ? String(localized: "Show as list") : String(localized: "Show as grid"))
    }

    @ViewBuilder
    private func itemCell(_ c: LibraryCell, side: CGFloat, scheme: CoverScheme) -> some View {
        switch c {
        case .artist(let item), .album(let item), .playlist(let item):
            entityCell(item, side: side, scheme: scheme)
        case .song(let e, let index, let favorite, _):
            songCell(e, index: index, favorite: favorite, key: c.key, side: side, scheme: scheme)
        default:
            EmptyView()
        }
    }

    /// An artist (round, Android ArtistCell), an album or a playlist: a card in the grid, a row in the list.
    @ViewBuilder
    private func entityCell(_ item: LibraryItem, side: CGFloat, scheme: CoverScheme) -> some View {
        let inAll = tab == .all
        let entity: EntityBackdrop.Entity = switch item.kind {
        case .artist: .artist
        case .album: .album
        case .playlist: .playlist
        }
        let button = SecondaryEntityButton(target: secondaryTarget(for: item), onOpen: { open(item) }, holdOpensMenu: true,
                                           onPrimaryTap: { open(item) }) {
            LibraryMorphCell(progress: progress, list: listMode, gridSide: side, rowWidth: rowWidth,
                             centered: item.kind == .artist, morphing: morphingLayout) {
                LibraryCover(entity: entity, palette: item.palette, seed: item.id.rawId.count, stroke: scheme.primary,
                             settledSide: morphingLayout ? nil : (listMode ? LibraryMorph.listThumb : side),
                             maxPixel: listMode ? 192 : CoverArtwork.gridMaxPixel)
                    .zoomSource(item.id, zoomNS, tile: "library")
            } title: {
                if let album = item.album, item.kind == .album {
                    AlbumVersionTitle(album: album, scheme: scheme, explicitSize: Tokens.type.titleSmall.size.cg,
                                      plainTag: true) { name in cellTitle(name, scheme: scheme, marquee: !listMode) }
                } else {
                    cellTitle(item.title, scheme: scheme)
                }
            } gridSubtitle: {
                if let text = gridSubtitle(item) { cellSubtitle(text, scheme: scheme) }
            } listSubtitle: {
                if item.kind == .playlist && !inAll {
                    PlaylistMetaLine(item: item, scheme: scheme)
                } else if let text = listSubtitle(item, inAll: inAll) {
                    cellSubtitle(text, scheme: scheme)
                }
            } trailing: {
                // The kind at the row's end; All's line already names it.
                if let album = item.album, !inAll, ReleaseMarks.showsKindTag(album.releaseType) {
                    ReleaseLabel(text: album.kind.label, scheme: scheme)
                }
            }
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        if YoinDrag.available {
            button.modifier(GridCellDrag(item: item, ink: scheme.primary))
        } else {
            button
        }
    }

    /// A song (Android SongCell): the one playing says so (its title in the accent, the equalizer before
    /// it); one Apple won't stream is dimmed, and a tap says why in place of its line.
    private func songCell(_ e: PlaylistEntry, index: Int, favorite: Bool, key: String, side: CGFloat, scheme: CoverScheme) -> some View {
        let current = model.playback.track.id == e.track.id
        let reasonShown = notStreamedReasons.contains(key)
        let explain = { withAnimation(Yoin.spatial) { NotStreamedRow.toggle(key, in: &notStreamedReasons) } }
        let reason = String(localized: "Apple Music doesn't stream this song in your region yet.")
        let artist = e.track.artist ?? e.album.artist
        return LibraryMorphCell(progress: progress, list: listMode, gridSide: side, rowWidth: rowWidth,
                                morphing: morphingLayout) {
            LibraryCover(entity: .song, palette: e.album.palette, seed: e.album.seed, stroke: scheme.primary,
                         current: current,
                         settledSide: morphingLayout ? nil : (listMode ? LibraryMorph.listThumb : side),
                         maxPixel: listMode ? 192 : CoverArtwork.gridMaxPixel)
                // Android SongListItem: the "?" on the cover's bottom-left corner.
                .overlay(alignment: .bottomLeading) {
                    if e.track.notStreamed { NotStreamedBadge(scheme: scheme, action: explain) }
                }
        } title: {
            songTitle(e.track, current: current)
        } gridSubtitle: {
            cellSubtitle(reasonShown ? reason : artist, scheme: scheme)
        } listSubtitle: {
            if reasonShown {
                cellSubtitle(reason, scheme: scheme)
            } else {
                // The song's own artist, else the album's (a compilation's rows).
                LibraryMetaLine(parts: [(artist, false), (e.album.title, true)], scheme: scheme)
            }
        } trailing: {
            Text(formatTime(e.track.durationSec))
                .monospacedDigit()
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(scheme.onSurfaceVariant)
        }
        .opacity(e.track.notStreamed ? NotStreamedRow.alpha : 1)
        .contentShape(.rect)
        .trackRow(for: e) {
            // A song Apple won't stream doesn't play: its tap says why (Android SongListItem).
            switch NotStreamedRow.tap(e.track) {
            case .play: model.play(favorite ? favoriteEntries : songEntries, startAt: index)
            case .explain: explain()
            }
        }
    }

    private func songTitle(_ track: Track, current: Bool) -> some View {
        let hasNote = track.id.provider != "mock"
            && !NotesStore.shared.notes(provider: track.id.provider, trackId: track.id.rawId).isEmpty
        return HStack(spacing: 0) {
            if current {
                YoinIcon("equalizer", size: 16).foregroundStyle(scheme.primary).padding(.trailing, 6)
                    .transition(.opacity)
            }
            // The "E" right after the title when the service marks the song explicit (Android PR #343).
            ExplicitTitle(text: track.title, explicit: track.isExplicit,
                          fontSize: Tokens.type.titleSmall.size.cg, color: scheme.onSurfaceVariant) {
                Text(track.title)
                    .lineLimit(1)
                    .yoinRole(Tokens.type.titleSmall)
                    // YOI-72: the playing song's title also goes bold, not only accent-colored.
                    .fontWeight(current ? .bold : nil)
                    .foregroundStyle(current ? scheme.primary : scheme.onSurface)
            }
            // The song has notes (12, primary at 72 %, 6 after the title).
            if hasNote {
                YoinIcon("note", size: 12)
                    .foregroundStyle(scheme.primary.opacity(0.72))
                    .padding(.leading, 6)
                    .accessibilityLabel("Has note")
            }
        }
        .animation(Yoin.effects, value: current)
    }

    /// [marquee]: a grid album's title scrolls when it doesn't fit (Android AlbumCard's MarqueeText); list rows cut.
    @ViewBuilder
    private func cellTitle(_ text: String, scheme: CoverScheme, marquee: Bool = false) -> some View {
        if marquee {
            MarqueeText.card(text, font: .gsf(Tokens.type.titleSmall.size.cg, Font.Weight(gsf: Tokens.type.titleSmall.weight)),
                             color: scheme.onSurface)
                .tracking(Tokens.type.titleSmall.letterSpacing.cg)
                .frame(minHeight: Tokens.type.titleSmall.lineHeight.cg)
        } else {
            Text(text).lineLimit(1).yoinRole(Tokens.type.titleSmall).foregroundStyle(scheme.onSurface)
        }
    }

    private func cellSubtitle(_ text: String, scheme: CoverScheme) -> some View {
        Text(text).lineLimit(1).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant)
    }

    /// Under a card (Android): an artist's album count, an album's artist (its kind too where the cover
    /// has no band to wear it: a single, an EP), a playlist's owner.
    private func gridSubtitle(_ item: LibraryItem) -> String? {
        switch item.kind {
        case .artist: albumCount(item)
        case .album:
            item.album.map { ReleaseMarks.showsKindTag($0.releaseType) ? $0.kindLine : $0.artist }
        case .playlist: item.owner?.trimmingCharacters(in: .whitespaces).nilIfEmpty ?? String(localized: "Playlist")
        }
    }

    /// Beside a row (Android): in All, where the kinds mix, "Kind • creator"; elsewhere what the view is of.
    private func listSubtitle(_ item: LibraryItem, inAll: Bool) -> String? {
        switch item.kind {
        case .artist: inAll ? String(localized: "Artist") : albumCount(item)
        case .album: item.album.map { inAll ? $0.kindLine : $0.artist }
        case .playlist: KindLine.make(String(localized: "Playlist"), item.owner ?? "")
        }
    }

    /// "N albums", where the source counts them (Spotify doesn't); the mock counts its own.
    private func albumCount(_ item: LibraryItem) -> String? {
        guard let n = item.count ?? (item.id.provider == "mock"
            ? model.library.albums().filter { $0.artist == item.title }.count : nil) else { return nil }
        return n == 1 ? String(localized: "1 album") : String(localized: "\(n) albums")
    }
    /// The sort row: label + sort symbol, as the list's first row.
    private var sortRow: some View {
        Menu {
            ForEach(sortOptions, id: \.self) { option in
                Button {
                    withAnimation(Yoin.spatial) { memory.sorts[tab] = option }
                } label: {
                    if option == sort {
                        Label { Text(option.label) } icon: { YoinIcon("check", size: 18) }
                    } else {
                        Text(option.label)
                    }
                }
            }
        } label: {
            HStack(spacing: 6) {
                Text(sort.label).yoinRole(Tokens.type.labelLarge).foregroundStyle(scheme.onSurface)
                YoinIcon("sort", size: 18).foregroundStyle(scheme.onSurfaceVariant)
            }
            .padding(.horizontal, Tokens.library.SORT_ROW_PRESS_BLEED.cg)
            .padding(.vertical, 10)
            .frame(minHeight: 48)
            .contentShape(.rect(cornerRadius: 12))
        }
        .buttonStyle(.plain).pointerHighlight()
        .offset(x: -Tokens.library.SORT_ROW_PRESS_BLEED.cg)
        .accessibilityLabel("Sort")
    }

    private func secondaryTarget(for item: LibraryItem) -> SecondaryMenuTarget {
        switch item.kind {
        case .album:
            if let album = item.album { return .album(album) }
            return .artist(name: item.title, id: nil)
        case .playlist:
            return .playlist(item)
        case .artist:
            return .artist(name: item.title, id: item.id.provider == "mock" ? nil : item.id.rawId)
        }
    }

    private func open(_ item: LibraryItem) {
        switch item.kind {
        case .artist: model.openArtist(item.title, id: item.id.provider == "mock" ? nil : item.id.rawId)
        case .playlist: model.openPlaylist(item.id.rawId)
        case .album: if let album = item.album { model.open(album, tile: "library") }
        }
    }

    private func subtitle(_ item: LibraryItem) -> String {
        switch item.kind {
        case .artist:
            // A service that doesn't count an artist's albums (Spotify) says "Artist", not the mock's count.
            guard let n = item.count ?? (item.id.provider == "mock"
                ? model.library.albums().filter { $0.artist == item.title }.count : nil) else { return String(localized: "Artist") }
            return n == 1 ? String(localized: "1 album") : String(localized: "\(n) albums")
        case .album: return item.album?.artist ?? ""
        case .playlist: return String(localized: "Playlist")
        }
    }


    /// Android PlaylistsTabContent's FAB: Subsonic and Spotify write playlists
    /// here (PlaylistActions.create); Apple Music's are made in its own app.
    private var canCreatePlaylist: Bool { PlaylistActions.shared.canCreate(model.store) }

    /// Android ExtendedFloatingActionButton "New playlist": primaryContainer,
    /// + and the label, bottom-end over the list.
    private var newPlaylistButton: some View {
        Button {
            newName = ""
            naming = true
        } label: {
            HStack(spacing: 12) {
                YoinIcon("add", size: 24)
                Text("New playlist").yoinRole(Tokens.type.labelLarge)
            }
            .foregroundStyle(scheme.onPrimaryContainer)
            .padding(.horizontal, 20)
            .frame(height: 56)
            .background(scheme.primaryContainer, in: .rect(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(PressScale())
        .padding(.trailing, 16)
        .padding(.bottom, 16)
    }

    // MARK: Songs

    /// Songs as a random sample, on the head line where another view's order is (Android LibraryHeadTool):
    /// "Random mix ⤮" in the order's look; a tap plays the songs shuffled.
    private var randomMixTool: some View {
        Button {
            model.play(songEntries, shuffle: true)
        } label: {
            HStack(spacing: 6) {
                Text("Random mix").yoinRole(Tokens.type.labelLarge).foregroundStyle(scheme.onSurface)
                YoinIcon("shuffle", size: 18).foregroundStyle(scheme.onSurfaceVariant)
            }
            .padding(.horizontal, Tokens.library.SORT_ROW_PRESS_BLEED.cg)
            .padding(.vertical, 10)
            .frame(minHeight: 48)
            .contentShape(.rect(cornerRadius: 12))
        }
        .buttonStyle(.plain).pointerHighlight()
        .offset(x: -Tokens.library.SORT_ROW_PRESS_BLEED.cg)
        .accessibilityHint(Text("Reshuffle"))
    }

    /// Android LibrarySongsFoot: a loading indicator while more can follow,
    /// a Retry once a read failed, nothing at the end.
    @ViewBuilder
    private var songsFoot: some View {
        switch model.store.songsMore {
        case .none: EmptyView()
        case .available, .loading:
            RowSkeleton(scheme: scheme, rows: 2)
                .transition(.opacity.animation(Yoin.effects))
                .onAppear { Task { await model.store.loadMoreSongs() } }
        case .failed:
            RetryRow(
                scheme: scheme,
                message: model.store.failures["songsMore"] ?? model.store.failures["songs"],
                details: model.store.failureReports["songsMore"] ?? model.store.failureReports["songs"]
            ) { Task { await model.store.loadMoreSongs() } }
                .padding(.vertical, 12)
                .transition(.opacity.animation(Yoin.effects))
        }
    }

    /// Songs: the source's songs; mock: three per album.
    /// Favorites: the source's starred songs (mock: the starred tracks),
    /// minus any heart taken off here since (FavoritesStore, shared with NP).
    private var songEntries: [PlaylistEntry] {
        if filter == .favorites { return favoriteEntries }
        var entries: [PlaylistEntry]
        if model.store.isReal {
            entries = model.store.songs
        } else {
            guard LaunchConfig.demoContent else { return [] }
            entries = model.library.albums().flatMap { a in a.tracks.prefix(3).map { PlaylistEntry(album: a, track: $0) } }
        }
        #if DEBUG
        // `-notStreamedDemo YES|open`: the third song as one Apple won't stream (`open` opens its reason).
        if UserDefaults.standard.string(forKey: "notStreamedDemo") != nil, entries.indices.contains(2) {
            entries[2].track.notStreamed = true
        }
        #endif
        return entries
    }

    private var favoriteEntries: [PlaylistEntry] {
        let hearts = FavoritesStore.shared
        let all = model.store.isReal
            ? model.store.favorites
            : !LaunchConfig.demoContent ? []
            : model.library.albums().flatMap { a in a.tracks.map { PlaylistEntry(album: a, track: $0) } }
        return all.filter { e in
            hearts.isFavorite(provider: e.track.id.provider, songId: e.track.id.rawId,
                              known: model.store.isReal ? true : e.track.starred)
        }
    }

    /// Starred artists, minus any star taken off on an artist page since.
    private var favoriteArtists: [LibraryItem] {
        guard model.store.isReal else { return [] }
        return model.store.favoriteArtists.filter { model.store.starredOverride["artist:\($0.id.rawId)"] != false }
    }

    private var favoriteAlbums: [Album] { model.store.isReal ? model.store.favoriteAlbums : [] }

    private func sectionHeader(_ title: String) -> some View {
        Text(title)
            .yoinRole(Tokens.type.labelLarge)
            .foregroundStyle(scheme.onSurfaceVariant)
            // The grid's own margin is the page's: no second 16.
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, 18)
            .padding(.bottom, 6)
            .accessibilityAddTraits(.isHeader)
    }

    // MARK: Server load states

    private struct LoadKey: Hashable {
        var generation: Int
        var filter: LibraryKind?
    }

    private var phaseKeys: [String] {
        switch filter {
        case .none: ["albums", "artists", "playlists"]
        case .albums?: ["albums"]
        case .artists?: ["artists"]
        case .playlists?: ["playlists"]
        case .songs?: ["songs"]
        case .favorites?: ["favorites"]
        }
    }

    private func reload(force: Bool) async {
        switch filter {
        case .none:
            async let a: Void = model.store.loadAlbums(force: force)
            async let b: Void = model.store.loadArtists(force: force)
            async let c: Void = model.store.loadPlaylists(force: force)
            _ = await (a, b, c)
        case .albums?: await model.store.loadAlbums(force: force)
        case .artists?: await model.store.loadArtists(force: force)
        case .playlists?: await model.store.loadPlaylists(force: force)
        case .songs?: await model.store.loadSongs(force: force)
        case .favorites?: await model.store.loadFavorites(force: force)
        }
    }

    /// The view's loading, failure and empty states. [empty]: nothing is
    /// shown yet (skeleton, Retry, or the view's empty panel once every list
    /// has answered); otherwise only a failed list's Retry, under the rows.
    @ViewBuilder
    private func loadState(empty: Bool) -> some View {
        let phases = phaseKeys.map { model.store.phase($0) }
        if phases.contains(.failed) {
            let failed = phaseKeys.first { model.store.failures[$0] != nil }
            RetryRow(scheme: scheme, message: failed.flatMap { model.store.failures[$0] },
                     details: failed.flatMap { model.store.failureReports[$0] }, doodle: empty) {
                Task { await reload(force: false) }
            }
                .padding(.top, empty ? 0 : 12)
                .transition(.opacity.animation(Yoin.effects))
        } else if empty && phases.contains(where: { $0 != .loaded }) {
            Group {
                if filter == .playlists {
                    RowSkeleton(scheme: scheme)
                } else {
                    GridSkeleton(cell: cell, gutter: Tokens.library.GRID_GUTTER_H.cg, scheme: scheme)
                        .padding(.horizontal, 16)
                }
            }
            .padding(.top, Tokens.library.GRID_TOP_PADDING.cg)
        } else if empty {
            emptyPanel
        }
    }

    /// Debug `-emptyDemo library|error`: the view's empty state, or its failed load, over the mock (screenshots).
    private var emptyDemo: AnyView? {
        if EmptyDemo.on("library") { return AnyView(viewEmptyPanel) }
        if EmptyDemo.on("error") {
            return AnyView(RetryRow(scheme: scheme, message: String(localized: "Couldn't load your library"),
                                    doodle: true) {})
        }
        return nil
    }

    /// Android EmptyState, per view (strings_library.xml). An account whose sign-in is gone has nothing to
    /// list: it asks to be reconnected instead of saying the library is empty.
    @ViewBuilder
    private var emptyPanel: some View {
        if !model.store.isReal && model.activeNeedsReconnect {
            ReconnectPanel(scheme: scheme)
        } else {
            viewEmptyPanel
        }
    }

    private var viewEmptyPanel: some View {
        let text = switch filter {
        case nil: String(localized: "Your library is empty")
        case .albums?: String(localized: "No albums found")
        case .artists?: String(localized: "No artists found")
        case .playlists?: String(localized: "No playlists")
        case .songs?: String(localized: "No songs found")
        case .favorites?: String(localized: "No favorites yet")
        }
        return EmptyPanel(text: text, scheme: scheme)
    }
}

/// The account in use can't be read (its sign-in is gone, or Spotify revoked it): Library and Search say so
/// and offer Reconnect, as the account card does: one more try in place, then the account's own page.
struct ReconnectPanel: View {
    @Environment(AppModel.self) private var model
    var scheme: CoverScheme
    @State private var reconnecting = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(model.profiles.active?.service == .spotify ? String(localized: "Reconnect Spotify")
                : String(localized: "Sign in again"))
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(scheme.onSurfaceVariant)
            Button {
                guard !reconnecting, let id = model.profiles.activeId else { return }
                reconnecting = true
                Task {
                    _ = await model.profiles.retryActive()
                    reconnecting = false
                    guard model.profiles.activeId == id, model.activeNeedsReconnect else { return }
                    model.openSettings(.account(id))
                }
            } label: {
                Text("Reconnect")
                    .yoinRole(Tokens.type.labelLarge)
                    .opacity(reconnecting ? 0 : 1)
                    .overlay { if reconnecting { ProgressView().controlSize(.small).tint(scheme.onSecondaryContainer) } }
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .padding(.horizontal, 20)
                    .frame(minHeight: 40)
                    .background(scheme.secondaryContainer, in: .capsule)
                    .contentShape(.capsule)
            }
            .disabled(reconnecting)
            .buttonStyle(PressScale())
        }
        .padding(.horizontal, Tokens.library.EMPTY_STATE_PADDING_H.cg)
        .padding(.vertical, Tokens.library.EMPTY_STATE_PADDING_V.cg)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(scheme.surfaceContainerHighest.opacity(Tokens.library.EMPTY_STATE_ALPHA),
                    in: .rect(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
        .padding(.horizontal, 16)
        .padding(.top, 48)
        .transition(.opacity.animation(Yoin.effects))
    }
}

/// Android EmptyState (#440): a view with nothing in it says so in one line centred under the empty crate
/// (`EmptyDoodle.emptyLibrary`; a search's magnifier, `.noResults`), on the page itself: no panel behind it
/// (owner 2026-12-02).
struct EmptyPanel: View {
    var text: String
    var scheme: CoverScheme
    var doodle: EmptyDoodle = .emptyLibrary

    var body: some View {
        EmptyStateLine(text: text, doodle: doodle, scheme: scheme)
            .frame(maxWidth: .infinity)
            .padding(.top, 48)
    }
}

/// Library's grid cell as a drag source and a drop target: an album or a playlist drags out (onto the
/// queue or a playlist); a writable playlist takes songs, albums and playlists dropped on it, lit behind
/// the tile (never on its cover). Artists do neither.
private struct GridCellDrag: ViewModifier {
    var item: LibraryItem
    var ink: Color
    @Environment(AppModel.self) private var model

    func body(content: Content) -> some View {
        switch item.kind {
        case .album:
            if let album = item.album {
                content.yoinDraggable { YoinDrag.album(album, model: model) }
            } else {
                content
            }
        case .playlist:
            content
                .yoinDraggable { YoinDrag.playlist(item, model: model) }
                .yoinDropTarget(in: RoundedRectangle(cornerRadius: Tokens.shape.LIST_ROW.cg, style: .continuous)
                                    .inset(by: -6),
                                ink: ink, accepts: YoinDrag.accepts(item, model: model)) {
                    YoinDrag.add($0, to: item, model: model)
                }
        case .artist:
            content
        }
    }
}

/// Android PlaylistMeta: the owner plain; the count a Stat (number Medium tabular, unit Regular at 60 %);
/// "Playlist" when the source says neither.
struct PlaylistMetaLine: View {
    var item: LibraryItem
    var scheme: CoverScheme

    var body: some View {
        let owner = item.owner?.trimmingCharacters(in: .whitespaces).nilIfEmpty
        let n = item.count ?? item.subtitle.split(separator: " ").compactMap { Int($0) }.first
        if owner == nil && n == nil {
            Text("Playlist").yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant)
        } else {
            HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.GROUP_GAP.cg) {
                if let owner {
                    Text(owner).lineLimit(1).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurface)
                }
                if let n {
                    HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.INNER_GAP.cg) {
                        Text("\(n)").monospacedDigit().yoinRole(Tokens.type.bodySmall, weight: .medium)
                            .foregroundStyle(scheme.onSurface)
                        Text(n == 1 ? "track" : "tracks").yoinRole(Tokens.type.bodySmall)
                            .foregroundStyle(scheme.onSurface.opacity(Tokens.metaLine.MUTED_ALPHA))
                    }
                }
            }
        }
    }
}

private extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}

/// Library's grid geometry, shared with Search (Android libraryGridCells).
enum LibraryGrid {
    /// Fixed 3 in a phone's window (Compact); in a wider window (regular
    /// width, or ≥ 600) the count follows the pane's [width] at a 96 minimum
    /// cell, and in a short landscape window (compact height) at 100; 12
    /// gaps, inside the 16 margins. Android decides by the window, counts by
    /// the pane.
    static func columns(width: CGFloat, regularWidth: Bool, compactHeight: Bool) -> Int {
        let gutter = Tokens.library.GRID_GUTTER_H.cg
        let available = width - 32
        if compactHeight { return max(3, Int((available + gutter) / (100 + gutter))) }
        guard regularWidth || width >= 600 else { return 3 }
        return max(3, Int((available + gutter) / (96 + gutter)))
    }

    /// A short shelf's columns (Android librarySparseColumns, 8f90026d): [baseColumns] (the usual ~96 cells),
    /// or fewer while [itemCount] cells can't fill [height] — from max(3, ⌈base / 2⌉) up, the first count whose
    /// rows (sort row [leading] + rows × (cell + 44) + gaps) fit; none fits → base. [width] is the grid's own
    /// (inside the margins); 12 column / 16 row gaps as the grid's.
    static func sparseColumns(itemCount: Int, baseColumns: Int, width: CGFloat, height: CGFloat,
                              cellExtra: CGFloat = sparseCellExtra, leading: CGFloat = 0,
                              rowGap: CGFloat = 16, columnGap: CGFloat = 12) -> Int {
        guard baseColumns > sparseMinColumns, itemCount > 0 else { return baseColumns }
        let fewest = max(sparseMinColumns, (baseColumns + 1) / 2)
        for columns in fewest..<baseColumns {
            let cell = (width - columnGap * CGFloat(columns - 1)) / CGFloat(columns)
            let rows = (itemCount + columns - 1) / columns
            let content = leading + (cell + cellExtra) * CGFloat(rows) + rowGap * CGFloat(rows - 1)
            if content <= height { return columns }
        }
        return baseColumns
    }

    /// Title + subtitle under a cell's artwork (Android LibrarySparseCellExtra).
    static let sparseCellExtra: CGFloat = 44
    /// The sort row above the first cells (Android LibrarySparseSortRow).
    static let sparseSortRow: CGFloat = 48
    static let sparseMinColumns = 3

    /// A cell's side for [columns] across [width] (16 margins, 12 gaps).
    static func cell(width: CGFloat, columns: Int) -> CGFloat {
        let gutter = Tokens.library.GRID_GUTTER_H.cg
        return (width - 32 - CGFloat(columns - 1) * gutter) / CGFloat(columns)
    }

    /// Unique row keys: each id, and "#2", "#3"… for its repeats.
    static func occurrenceKeys(_ ids: [String]) -> [String] {
        var seen: [String: Int] = [:]
        return ids.map { id in
            let n = (seen[id] ?? 0) + 1
            seen[id] = n
            return n == 1 ? id : "\(id)#\(n)"
        }
    }
}

/// Isolated scroll & fast-scroller state so 120Hz scroll updates only re-render
/// the fast-scroller overlay (and thresholded chip bar), never `LibraryView.body`.
@MainActor
@Observable
final class LibraryScrollState {
    var metrics = LibraryView.ScrollMetrics()
    var awake = LaunchConfig.screen == "library-scroller"
    var held = LaunchConfig.screen == "library-scroller"
    var overContent = false

    @ObservationIgnored private var lastWakeAt: ContinuousClock.Instant = .now
    @ObservationIgnored private var sleepTask: Task<Void, Never>?
    @ObservationIgnored private var sleepToken = 0

    func update(_ m: LibraryView.ScrollMetrics) {
        if metrics != m { metrics = m }
        let over = m.offset > 1
        if over != overContent { overContent = over }
    }

    func setHeld(_ newValue: Bool) {
        if held != newValue { held = newValue }
        if !newValue { wake() }
    }

    /// Awake while scrolling; asleep 1.6 s after scrolling and holding stop.
    func wake() {
        if !awake { awake = true }
        lastWakeAt = .now
        guard sleepTask == nil else { return }
        sleepToken &+= 1
        let token = sleepToken
        sleepTask = Task { @MainActor [weak self] in
            defer {
                if let self, self.sleepToken == token { self.sleepTask = nil }
            }
            while let self, !Task.isCancelled {
                let now = ContinuousClock.now
                let deadline = lastWakeAt + .milliseconds(1600)
                if now >= deadline {
                    if !held && LaunchConfig.screen != "library-scroller" {
                        awake = false
                    }
                    return
                }
                try? await Task.sleep(for: deadline - now)
            }
        }
    }

    func cancelSleep() {
        sleepToken &+= 1
        sleepTask?.cancel()
        sleepTask = nil
    }
}

private struct LibraryChipsBar: View {
    var scrollState: LibraryScrollState
    var filter: Binding<LibraryKind?>
    var kinds: [LibraryKind]
    var inbox: Binding<Bool>?
    var inboxFull: Bool
    var onInboxFull: () -> Void
    var stage: InboxStage?
    var parts: (LibraryFilterRow.Chip) -> LibraryTabParts?
    var onClearParts: () -> Void
    var scheme: CoverScheme
    var style: LibraryFilterRow.Style

    var body: some View {
        LibraryFilterRow(
            filter: filter,
            kinds: kinds,
            inbox: inbox,
            inboxFull: inboxFull,
            onInboxFull: onInboxFull,
            stage: stage,
            parts: parts,
            onClearParts: onClearParts,
            scheme: scheme,
            style: style,
            overContent: scrollState.overContent
        )
    }
}

private struct LibraryScrollerOverlay: View {
    @Environment(AppModel.self) private var model
    var scrollState: LibraryScrollState
    var sections: [LibraryFastScroller.Section]
    var itemCount: Int
    var columns: Int
    var scheme: CoverScheme
    var wideHeader: Bool
    var onScrollTo: (CGFloat) -> Void

    /// Computes the extra bottom inset beyond what Phone/Pad shell containers already reserve.
    static func bottomInset(isPad: Bool, bottomGroupPadding: CGFloat = Tokens.library.BOTTOM_GROUP_PADDING.cg) -> CGFloat {
        let reserved = ShellBarMetrics.clearance + (isPad ? PadDockMetrics.extraShellClearance : 0)
        return max(0, bottomGroupPadding - reserved)
    }

    var body: some View {
        let m = scrollState.metrics
        let heldBinding = Binding(
            get: { scrollState.held },
            set: { scrollState.setHeld($0) }
        )
        LibraryFastScroller(
            fraction: scrollState.held && LaunchConfig.screen == "library-scroller" && m.offset == 0
                ? 0.45 : m.fraction(itemCount, columns: columns),
            worthShowing: m.worthShowing(itemCount, columns: columns),
            awake: scrollState.awake,
            sections: sections,
            itemCount: itemCount,
            columns: columns,
            scheme: scheme,
            onDrag: { f in
                onScrollTo(m.offset(for: f, itemCount, columns: columns))
                scrollState.wake()
            },
            held: heldBinding
        )
        // Android LibraryGridFastScroller: the grid box (under the 64
        // app bar, 44 chips and 4 gap) plus LibraryScrollerTopInset 8;
        // bottom = floatingBottomGroupContentPadding 108 over the inset,
        // less what the Phone or Pad shell already reserves for its bar/dock.
        .padding(.top, 64 + (wideHeader ? 0 : Tokens.library.CHIP_HEIGHT.cg + 4) + Tokens.library.SCROLLER_TOP_INSET.cg
                 + (LibraryFilterRow.Style.current.isTrack ? 4 : 0))
        .padding(.bottom, LibraryScrollerMetrics.bottomInset(isPad: model.isPad))
    }
}

/// Library's sorted lists, kept until something the build read changes
/// (LibraryStore.home's pattern): the build runs under observation tracking
/// and the first change it saw bumps [revision], which the view reads.
@MainActor
@Observable
final class LibraryOrderMemo {
    struct Key: Equatable {
        var filter: LibraryKind?
        var sort: LibrarySortOrder
        var byYou: Bool
        var real: Bool
        var albumKind: ReleaseMarks.Filter = .all
    }

    struct Value {
        var items: [LibraryItem]
        var sections: [LibraryFastScroller.Section]
        /// Albums: the kind filters the shelf offers (none under two kinds).
        var kindFilters: [ReleaseMarks.Filter] = []
    }

    private var revision = 0
    @ObservationIgnored private var cached: (key: Key, revision: Int, value: Value)?

    func value(for key: Key, build: () -> Value) -> Value {
        let revision = revision
        if let cached, cached.key == key, cached.revision == revision { return cached.value }
        let value = withObservationTracking(build) { [weak self] in
            // Called before the change lands: rebuild on the next turn.
            DispatchQueue.main.async { self?.revision &+= 1 }
        }
        cached = (key, revision, value)
        return value
    }
}

/// Library's retained view state (Android LibraryViewModel holds it): the
/// view picked, each view's sort, each view's scroll offset, By You.
@MainActor
@Observable
final class LibraryMemory {
    static let shared = LibraryMemory()

    enum Tab: Hashable {
        case all, albums, artists, playlists, songs, favorites

        var key: String {
            switch self {
            case .all: "all"
            case .albums: "albums"
            case .artists: "artists"
            case .playlists: "playlists"
            case .songs: "songs"
            case .favorites: "favorites"
            }
        }

        init?(key: String) {
            switch key {
            case "all": self = .all
            case "albums": self = .albums
            case "artists": self = .artists
            case "playlists": self = .playlists
            case "songs": self = .songs
            case "favorites": self = .favorites
            default: return nil
            }
        }

        init(_ kind: LibraryKind?) {
            switch kind {
            case nil: self = .all
            case .albums?: self = .albums
            case .artists?: self = .artists
            case .playlists?: self = .playlists
            case .songs?: self = .songs
            case .favorites?: self = .favorites
            }
        }
    }

    var filter: LibraryKind? = switch LaunchConfig.screen {
    case "library-albums": .albums
    case "library-songs": .songs
    case "library-artists": .artists
    case "library-playlists": .playlists
    case "library-favorites": .favorites
    default: nil
    }
    /// Each view's chosen order, kept per account across launches (Android LibrarySortStore).
    /// The Inbox chip (Library's first, Android #472): on, the collection gives way to the Inbox.
    var inbox = LaunchConfig.screen == "library-inbox"
    /// A way into the Inbox asked for from its widget (Android `InboxLaunches`), taken once by LibraryView; the
    /// newest wins.
    private(set) var inboxLaunch: InboxLaunch?
    private var inboxLaunches = 0

    struct InboxLaunch: Equatable {
        var way: WidgetLink.InboxWay
        var serial: Int
    }

    /// The Inbox chip on, and [way] left for Library's Inbox to take.
    func openInbox(_ way: WidgetLink.InboxWay) {
        inbox = true
        inboxLaunches += 1
        inboxLaunch = InboxLaunch(way: way, serial: inboxLaunches)
    }

    /// The launch waiting, once.
    func takeInboxLaunch() -> InboxLaunch? {
        defer { inboxLaunch = nil }
        return inboxLaunch
    }
    var sorts: [Tab: LibrarySortOrder] = [:] {
        didSet { if sorts != oldValue { Self.save(sorts, scope: scope, defaults: defaults) } }
    }
    var byYou = false
    /// The views' sub-views picked in the chip row's split pills (YOI-92), kept for the session: Albums' kind,
    /// Favorites' group, the Inbox's kind (By You above).
    var albumKind: ReleaseMarks.Filter = .all
    var favoritesSection: LibraryFavoritesSection?
    var inboxKind: InboxKind?
    /// The collection's grid or list, the same for every view and account, kept on this device.
    var layout: LibraryLayout = LibraryLayoutStore.layout() {
        didSet { if layout != oldValue { LibraryLayoutStore.setLayout(layout, defaults: defaults) } }
    }
    /// The account the sorts belong to (`LibraryStore.homeScope`); a switch reads that account's.
    var scope = "" {
        didSet { if scope != oldValue { sorts = Self.load(scope: scope, defaults: defaults) } }
    }
    @ObservationIgnored var defaults: UserDefaults = .standard

    nonisolated static func key(_ scope: String) -> String { "librarySorts.\(scope)" }

    nonisolated static func load(scope: String, defaults: UserDefaults) -> [Tab: LibrarySortOrder] {
        guard let raw = defaults.dictionary(forKey: key(scope)) as? [String: String] else { return [:] }
        var out: [Tab: LibrarySortOrder] = [:]
        for (k, v) in raw { if let t = Tab(key: k), let o = LibrarySortOrder(rawValue: v) { out[t] = o } }
        return out
    }

    nonisolated static func save(_ sorts: [Tab: LibrarySortOrder], scope: String, defaults: UserDefaults) {
        defaults.set(Dictionary(uniqueKeysWithValues: sorts.map { ($0.key.key, $0.value.rawValue) }), forKey: key(scope))
    }
    @ObservationIgnored var offsets: [Tab: CGFloat] = [:]

    /// The tab's chosen order while still offered, else the default (Recents).
    func sort(for tab: Tab, offered: [LibrarySortOrder]) -> LibrarySortOrder {
        if let chosen = sorts[tab], offered.contains(chosen) { return chosen }
        return offered.first ?? .recents
    }
}

// MARK: Grid cell, search pill

/// A cell of Library's grid (Android AlbumCard / ArtistGridItem): the backdrop by entity (round for an
/// artist), titleSmall over bodySmall. [backdrop] dresses the cover (the grid's zoom source); the tip page's
/// demo phone shows it as is.
struct LibraryGridCellFace<Backdrop: View>: View {
    var item: LibraryItem
    var side: CGFloat
    var scheme: CoverScheme
    @ViewBuilder var backdrop: (EntityBackdrop) -> Backdrop

    var body: some View {
        let isArtist = item.kind == .artist
        VStack(alignment: isArtist ? .center : .leading, spacing: 0) {
            backdrop(EntityBackdrop(entity: isArtist ? .artist : .album, palette: item.palette,
                                    seed: item.id.rawId.count, size: side, stroke: scheme.primary))
            Spacer().frame(height: Tokens.library.COVER_TO_TITLE.cg)
            // AlbumCard / ArtistGridItem: titleSmall over bodySmall (12).
            if let album = item.album, !isArtist {
                AlbumVersionTitle(album: album, scheme: scheme, explicitSize: Tokens.type.titleSmall.size.cg,
                                  plainTag: true) { name in
                    // Android AlbumCard: the title scrolls when it doesn't fit.
                    MarqueeText.card(name, font: .gsf(Tokens.type.titleSmall.size.cg,
                                                      Font.Weight(gsf: Tokens.type.titleSmall.weight)),
                                     color: scheme.onSurface)
                        .tracking(Tokens.type.titleSmall.letterSpacing.cg)
                        .frame(minHeight: Tokens.type.titleSmall.lineHeight.cg)
                }
            } else {
                Text(item.title)
                    .lineLimit(1)
                    .yoinRole(Tokens.type.titleSmall)
                    .foregroundStyle(scheme.onSurface)
            }
            Text(Self.subtitle(item))
                .lineLimit(1)
                .yoinRole(Tokens.type.bodySmall)
                .foregroundStyle(scheme.onSurfaceVariant)
        }
        .frame(width: side, alignment: isArtist ? .center : .leading)
    }

    /// The grid's line under a cover, Spotify's way (51, 2026-11-07): "Album • Artist",
    /// "Single • Artist", "Playlist • owner", "Artist" (round cover) — the grid mixes all three.
    static func subtitle(_ item: LibraryItem) -> String {
        switch item.kind {
        case .artist: String(localized: "Artist")
        case .album: item.album?.kindLine ?? ReleaseKind.album.label
        case .playlist: KindLine.make(String(localized: "Playlist"), item.owner ?? "")
        }
    }
}

extension LibraryGridCellFace where Backdrop == EntityBackdrop {
    init(item: LibraryItem, side: CGFloat, scheme: CoverScheme) {
        self.init(item: item, side: side, scheme: scheme) { $0 }
    }
}

/// Library's search pill as it rests in the header (icon 24, 12 gap, 16 type, 56 tall, 16 in), before its
/// glass: Search's field takes this exact rect.
struct LibrarySearchPillLabel: View {
    var body: some View {
        HStack(spacing: 12) {
            // Adaptive label colors: they flip with the glass over dark content.
            YoinIcon("search", size: 24).foregroundStyle(.secondary)
            Text("Search library").font(.gsf(16)).foregroundStyle(.secondary)
            Spacer()
        }
        .padding(.horizontal, 16)
        .frame(height: SearchView.fieldHeight)
        .contentShape(.capsule)
    }
}

// MARK: Filter row

/// Android ui/library/LibraryFilterRow.kt: one chip per view, none on = All.
/// With a chip on, a ✕ (44, the page margin from the edge) unfolds in front
/// of the row and turns it off again (its view's part back to All too,
/// [onClearParts]), as does tapping the chip that is on. Both of Library's
/// levels sit in this one row (YOI-92): the chip on that has sub-views of its
/// own ([parts]: Playlists' All | By You, Albums' kinds, Favorites' groups,
/// the Inbox's kinds) grows into a split pill holding them, and takes the ink.
struct LibraryFilterRow: View {
    typealias Style = SegmentChipStyle

    @Binding var filter: LibraryKind?
    /// The views offered ([kinds(favorites:)]).
    var kinds: [LibraryKind] = LibraryFilterRow.kinds(favorites: true)
    /// The Inbox chip, first in the row (Android #472); nil leaves it out. One chip on at a time with the views.
    var inbox: Binding<Bool>? = nil
    /// The Inbox is at its cap: a red "!" by the chip's label, which opens the capacity page.
    var inboxFull = false
    var onInboxFull: () -> Void = {}
    /// The Inbox's layer over the page, whose pieces fly into these chips.
    var stage: InboxStage? = nil
    /// A view's own sub-views, offered while it is on (nil: a plain chip).
    var parts: (Chip) -> LibraryTabParts? = { _ in nil }
    /// The ✕ was tapped: the view on goes back to its All too.
    var onClearParts: () -> Void = {}
    var scheme: CoverScheme
    var style: Style
    var overContent = true

    static func kinds(favorites: Bool) -> [LibraryKind] {
        [.playlists, .artists, .albums, .songs] + (favorites ? [.favorites] : [])
    }

    /// A view kept from another account that this one doesn't offer reads as All.
    static func offered(_ kind: LibraryKind?, kinds: [LibraryKind]) -> LibraryKind? {
        kind.flatMap { kinds.contains($0) ? $0 : nil }
    }

    /// Android PlaylistsByYou: offered only when the playlists are mixed (some the user's, some
    /// someone else's, by the source's ownedByMe), so it never empties the list.
    static func byYouAvailable(_ playlists: [LibraryItem]) -> Bool {
        playlists.contains { $0.ownedByMe == true } && playlists.contains { $0.ownedByMe == false }
    }

    enum Chip: Hashable {
        case inbox, kind(LibraryKind)

        var label: String {
            switch self {
            case .inbox: InboxCopy.tab
            case .kind(let k): k.title
            }
        }
    }

    /// The chip's name as a shelf ([InboxShelfKey]).
    private static func shelfName(_ chip: Chip) -> String {
        switch chip {
        case .inbox: InboxStage.inboxShelf
        case .kind(let kind): kind.rawValue
        }
    }

    private var chipGroups: [[Chip]] {
        [(inbox == nil ? [] : [Chip.inbox]) + kinds.map(Chip.kind)]
    }

    private var chipsOn: [Chip] {
        var on: [Chip] = []
        if inbox?.wrappedValue == true { on.append(.inbox) }
        if let filter { on.append(.kind(filter)) }
        return on
    }

    var body: some View {
        SegmentChipRow(
            groups: chipGroups,
            selected: chipsOn,
            label: \.label,
            onTap: { chip in
                withAnimation(Yoin.spatial) {
                    switch chip {
                    case .inbox:
                        let on = !(inbox?.wrappedValue ?? false)
                        if on { filter = nil }
                        inbox?.wrappedValue = on
                    case .kind(let kind):
                        inbox?.wrappedValue = false
                        filter = filter == kind ? nil : kind
                    }
                }
            },
            onClear: filter == nil && inbox?.wrappedValue != true ? nil : {
                withAnimation(Yoin.spatial) {
                    onClearParts()
                    inbox?.wrappedValue = false
                    filter = nil
                }
            },
            scheme: scheme,
            style: style,
            overContent: overContent,
            demoKey: { chip in
                switch chip {
                case .inbox: "libraryChip.inbox"
                case .kind(let kind): "libraryChip.\(kind.rawValue)"
                }
            },
            badge: { $0 == .inbox && inboxFull },
            badgeLabel: InboxCopy.fullBadge,
            onBadge: { _ in onInboxFull() },
            shelf: stage.map { stage in { chip in stage.shelf(Self.shelfName(chip)) } },
            asked: stage?.shelfAsked.flatMap { name in chipGroups.joined().first { Self.shelfName($0) == name } },
            parts: parts,
            inkOn: true
        )
    }
}

// MARK: Shared with Search

/// The look Glass Lab › Filter chips picks (`-libraryFilterStyle 0…4`) for
/// every segment chip row (Library's filters, Search's scopes and types):
/// - glassTrack (World's default): the HIG segmented look. One neutral glass
///   capsule (the search field's glass) holds the chips as plain labels; the
///   chip that is on is a lozenge of tinted glass inside it, concentric with
///   the track, that slides from chip to chip. The row's one accent is the
///   selected Library tab's (secondary); in Search the scope pair's lozenge
///   is a quiet neutral one, so the result type is the only accent.
/// - glassPills: every chip its own glass capsule (Android's 44 / 18 / 8
///   gaps), the chip that is on in the same tinted glass, all in one
///   GlassEffectContainer.
/// - scrollLitTrack: glassTrack, but the track's glass materializes only
///   while content has scrolled under the row; at rest the labels sit flat
///   on the page (R1: no glass until something moves under it).
/// - android: ExpressiveSegmentChip as is: solid 44-high chips, corner 18,
///   surfaceContainerHigh with onSurfaceVariant, on = secondaryContainer
///   with onSecondaryContainer; the ✕ is a tonal circle. No glass.
/// - slidingTonal: the android chips, but the secondaryContainer fill slides
///   from chip to chip instead of cross-fading in place.
enum SegmentChipStyle: Int {
    case glassTrack = 0, android = 1, slidingTonal = 2, glassPills = 3, scrollLitTrack = 4

    /// Glass Lab's choice; Android-faithful when unset.
    @MainActor static var current: SegmentChipStyle {
        SegmentChipStyle(rawValue: Int((GlassLab.shared.extras["libraryFilterStyle"] ?? 1).rounded())) ?? .android
    }

    /// The chips sit in one capsule track.
    var isTrack: Bool { self == .glassTrack || self == .scrollLitTrack }
    /// The chips (or their track) are glass, the ✕ a glass circle.
    var isGlass: Bool { isTrack || self == .glassPills }
}

/// Android ExpressiveSegmentRow of ExpressiveSegmentChips: single-choice
/// groups of chips, 8 apart, a 1 × 24 outlineVariant hairline between groups
/// (Search's scope pair | result types). An optional ✕ ([onClear]) unfolds
/// in front and stays put while the chips scroll; the chips' start inset
/// gives way from 16 to the 8 gap after it. The row fades only at an edge it
/// has been scrolled past (Android horizontalEdgeFadeOnScroll, 24), and a
/// chip turned on scrolls itself into view (rememberRevealOnArrival).
struct SegmentChipRow<ID: Hashable>: View {
    /// Says where the chip is, and hops as it swallows a cover.
    private struct ChipShelf: ViewModifier {
        var shelf: InboxShelf?

        func body(content: Content) -> some View {
            if let shelf {
                content
                    .modifier(GlideScale { 1 + 0.12 * shelf.hop.value })
                    .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { shelf.frame = $0 }
                    .onDisappear { shelf.frame = nil }
            } else {
                content
            }
        }
    }


    var groups: [[ID]]
    /// The chips that are on, at most one per group.
    var selected: [ID]
    var label: (ID) -> String
    var onTap: (ID) -> Void
    var onClear: (() -> Void)?
    var scheme: CoverScheme
    var style: SegmentChipStyle
    /// Content has scrolled under the row (scrollLitTrack lights the track).
    var overContent = true
    /// A chip's name for the tip page's demo touch (nothing outside a demo phone); the ✕ is "chipClear".
    var demoKey: ((ID) -> String)? = nil
    /// A red "!" by a chip's label (the full Inbox), its VoiceOver name, and its own tap.
    var badge: ((ID) -> Bool)? = nil
    var badgeLabel: String = ""
    var onBadge: ((ID) -> Void)? = nil
    /// A chip as a shelf the Inbox's covers fly into; [asked] is brought into view for one on its way.
    var shelf: ((ID) -> InboxShelf)? = nil
    var asked: ID? = nil
    /// Library's tab row (YOI-92): the chip that is on, with sub-views of its own, grows into a split pill holding
    /// them ([LibraryTabParts]); nil everywhere else.
    var parts: ((ID) -> LibraryTabParts?)? = nil
    /// The chip that is on takes the ink (primary), so the views read above their parts (Library's tab row);
    /// the tonal secondary container elsewhere.
    var inkOn = false

    @State private var fadeLeading = false
    @State private var fadeTrailing = false
    /// Each chip's frame in the row's content, for the sliding pill and the
    /// reveal; the scroll view's offset, width and content width.
    @State private var frames: [ID: CGRect] = [:]
    @State private var view = CGSize.zero
    @State private var offset: CGFloat = 0
    @State private var contentWidth: CGFloat = 0
    @State private var position = ScrollPosition()
    /// The chips on at launch are brought into view once, without motion.
    @State private var arrived = false
    /// The split pill's parts' frames, by their keys, for bringing a part picked into view.
    @State private var partFrames: [String: CGRect] = [:]
    @Namespace private var glassNS
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var height: CGFloat { Tokens.library.CHIP_HEIGHT.cg }
    private var corner: CGFloat { Tokens.library.CHIP_CORNER.cg }
    private var gap: CGFloat { Tokens.library.CHIP_GAP.cg }
    /// Android ChipRevealMargin / the edge fade's width.
    private let fade: CGFloat = 24
    /// Android SearchFilterDividerHeight.
    private let hairline: CGFloat = 24
    /// The track's inset around the lozenge: 44 track, 36 lozenge (corner
    /// 18, Android's chip corner), concentric.
    private let trackInset: CGFloat = 4
    private var showsClear: Bool { onClear != nil }
    private var trackLit: Bool { style == .glassTrack || (style == .scrollLitTrack && overContent) }

    var body: some View {
        Group {
            if style == .glassPills {
                GlassEffectContainer(spacing: gap / 2) { row }
            } else {
                row
            }
        }
        .sensoryFeedback(.selection, trigger: selected)
    }

    private var row: some View {
        HStack(spacing: 0) {
            if showsClear {
                clearButton
                    .padding(.leading, 16)
                    .transition(.scale(scale: 0.6, anchor: .leading).combined(with: .opacity))
            }
            if style.isTrack {
                scroller
                    .clipShape(.capsule)
                    // The track glass sits behind the labels, in no container
                    // (a container lifts background glass over them; as the
                    // glass's content they'd lose the edge fade's mask).
                    .background { Color.clear.modifier(TrackGlass(lit: trackLit, scheme: scheme)) }
                    .animation(Yoin.effects, value: trackLit)
                    .padding(.leading, showsClear ? gap : 16)
                    .padding(.trailing, 16)
            } else {
                scroller
            }
        }
        .padding(.vertical, 4)
    }

    private var clearButton: some View {
        Button { onClear?() } label: {
            YoinIcon("close", size: Tokens.library.CLEAR_ICON.cg)
                .foregroundStyle(style.isGlass ? AnyShapeStyle(.primary) : AnyShapeStyle(scheme.onSurfaceVariant))
                .frame(width: height, height: height)
                .background {
                    if !style.isGlass { Circle().fill(scheme.surfaceContainerHigh) }
                }
                .contentShape(.circle)
        }
        .buttonStyle(PressScale())
        .modifier(GlassIf(on: style.isGlass, scheme: scheme))
        .demoTarget("chipClear")
        .accessibilityLabel("Clear filter")
    }

    private var scroller: some View {
        ScrollView(.horizontal) {
            HStack(spacing: style.isTrack ? 0 : gap) {
                ForEach(Array(groups.enumerated()), id: \.offset) { i, group in
                    if i > 0 { divider }
                    ForEach(group, id: \.self) { id in
                        chip(id, accent: i == groups.count - 1)
                            .modifier(ChipShelf(shelf: shelf?(id)))
                            .demoTarget(demoKey?(id) ?? "")
                            .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(Self.space)) } action: {
                                guard !(frames[id]?.nearlyMatches($0) ?? false) else { return }
                                frames[id] = $0
                                revealOnArrival()
                            }
                    }
                }
            }
            // The sliding styles draw every fill in one layer under all the
            // labels, so the pill never passes over a neighbour's label. The
            // frames are the HStack's own, so the inset giving way to the ✕
            // carries fills and labels together.
            .background(alignment: .topLeading) {
                if style == .slidingTonal { slidingFills } else if style.isTrack { lozenges }
            }
            .coordinateSpace(.named(Self.space))
            .padding(.leading, leadingInset)
            .padding(.trailing, style.isTrack ? trackInset : 16)
        }
        .scrollIndicators(.hidden)
        .scrollPosition($position)
        .onScrollGeometryChange(for: [CGFloat].self) { g in
            [g.contentOffset.x + g.contentInsets.leading, g.containerSize.width, g.contentSize.width]
        } action: { _, m in
            let changed = abs(offset - m[0]) > 0.5 || abs(view.width - m[1]) > 0.5 || abs(contentWidth - m[2]) > 0.5
            guard changed else { return }
            offset = m[0]; view.width = m[1]; contentWidth = m[2]
            let edges = (offset > 1, offset + view.width < contentWidth - 1)
            if edges != (fadeLeading, fadeTrailing) {
                withAnimation(Yoin.effects) { fadeLeading = edges.0; fadeTrailing = edges.1 }
            }
            revealOnArrival()
        }
        .mask { edgeFade }
        .onChange(of: asked) { _, id in if let id { reveal(id) } }
        .onChange(of: selected) { old, new in
            for id in new where !old.contains(id) {
                reveal(id)
                // Again as a ✕ lands: unfolding in front of the row, it narrows it.
                Task { @MainActor in
                    try? await Task.sleep(for: .milliseconds(380))
                    if selected.contains(id) { reveal(id) }
                }
            }
        }
    }

    /// Fades only an edge the row has been scrolled past. In the track the
    /// fade runs out to the rim, so a label dissolves into the capsule's
    /// round end instead of being cut by it; it eases (no hard start).
    private var edgeFade: some View {
        let w = style.isTrack ? fade + 8 : fade
        let stops: [Gradient.Stop] = [.init(color: .clear, location: 0), .init(color: .black.opacity(0.35), location: 0.35),
                                      .init(color: .black.opacity(0.85), location: 0.7), .init(color: .black, location: 1)]
        return HStack(spacing: 0) {
            LinearGradient(stops: stops, startPoint: .leading, endPoint: .trailing)
                .frame(width: fadeLeading ? w : 0)
            Rectangle()
            LinearGradient(stops: stops, startPoint: .trailing, endPoint: .leading)
                .frame(width: fadeTrailing ? w : 0)
        }
        .padding(.vertical, -8)
    }

    /// Between groups (Search's scope pair | result types). In the track a
    /// short, faint rule with room either side, so it reads as a pause
    /// rather than a stroke; Android's 1 × 24 outlineVariant elsewhere.
    private var divider: some View {
        Rectangle()
            .fill(style.isTrack ? scheme.onSurface.opacity(colorScheme == .dark ? 0.22 : 0.16) : scheme.outlineVariant)
            .frame(width: 1, height: style.isTrack ? 18 : hairline)
            .padding(.horizontal, style.isTrack ? 8 : 0)
    }

    /// Scrolls only as far as it takes to bring the chip whole into view,
    /// the fade's width clear of either end.
    private func reveal(_ id: ID, animated: Bool = true) {
        guard let r = frames[id] else { return }
        reveal(rect: r, animated: animated)
    }

    /// [r] in the chips' own space. One wider than the row (a phone's Inbox pill) lands with its start in view;
    /// the row, not the pill, scrolls on to the rest.
    private func reveal(rect r: CGRect, animated: Bool = true) {
        guard view.width > 0 else { return }
        let f = r.offsetBy(dx: leadingInset, dy: 0)
        let maxOffset = max(contentWidth - view.width, 0)
        var target = offset
        if f.minX < offset + fade || f.width > view.width - fade * 2 { target = f.minX - fade }
        else if f.maxX > offset + view.width - fade { target = f.maxX + fade - view.width }
        target = min(max(target, 0), maxOffset)
        guard abs(target - offset) > 0.5 else { return }
        if animated {
            withAnimation(Yoin.spatial) { position.scrollTo(x: target) }
        } else {
            position.scrollTo(x: target)
        }
    }

    /// Opening on a chip that is on past the edge (Search's type, say)
    /// starts scrolled to it.
    private func revealOnArrival() {
        guard !arrived, view.width > 0, contentWidth > 0,
              selected.allSatisfy({ frames[$0] != nil }) else { return }
        arrived = true
        if let last = selected.last { reveal(last, animated: false) }
    }

    private static var space: String { "segmentChips" }

    /// 16 at rest; the 8 gap after the ✕ while it shows. The track's own
    /// inset inside it.
    private var leadingInset: CGFloat {
        style.isTrack ? trackInset : (showsClear ? gap : 16)
    }

    /// `accent`: the chip's group is the row's last (the one accent; an
    /// earlier group, Search's scope pair, gets a quiet lozenge in a track).
    @ViewBuilder
    private func chip(_ id: ID, accent: Bool) -> some View {
        if selected.contains(id), let p = parts?(id) {
            splitPill(id, parts: p)
        } else {
            plainChip(id, accent: accent)
        }
    }

    /// The chip's own fill is drawn under it (not the row's sliding fill or lozenge): Library's split pill.
    private func ownsFill(_ id: ID) -> Bool { selected.contains(id) && parts?(id) != nil }

    /// A red "!" by a chip's label (the full Inbox).
    private var badgeMark: some View {
        Text(verbatim: "!")
            .font(.gsf(11, .bold))
            .foregroundStyle(scheme.onError)
            .frame(width: 16, height: 16)
            .background(scheme.error, in: .circle)
            .transition(.scale(scale: 0.4).combined(with: .opacity))
    }

    /// The red mark's own tap: the capacity page (Android: the chip's "!" opens InboxCapacityActivity).
    @ViewBuilder
    private func badgeTap(_ id: ID, badged: Bool) -> some View {
        if badged {
            Color.clear
                .frame(width: 32)
                .contentShape(.rect)
                .onTapGesture { onBadge?(id) }
                .accessibilityElement()
                .accessibilityLabel(badgeLabel)
                .accessibilityAddTraits(.isButton)
        }
    }

    /// YOI-92 (Android LibraryTabChip): the chip that is on as a split pill on the primary container: its name
    /// (a tap turns the view off, as the chip's would), a ›, then its parts as M3 Expressive filter chips (32
    /// high, a full pill and a check on the one in use, in the ink). The parts unfold from the name on the
    /// spatial spring (a fade with Reduce Motion).
    private func splitPill(_ id: ID, parts p: LibraryTabParts) -> some View {
        let badged = badge?(id) == true
        return HStack(spacing: 0) {
            Button { onTap(id) } label: {
                HStack(spacing: 6) {
                    Text(label(id))
                        .lineLimit(1)
                        .yoinRole(Tokens.type.labelLarge)
                        .fontWeight(.semibold)
                    if badged { badgeMark }
                }
                .fixedSize()
                .foregroundStyle(scheme.onPrimaryContainer)
                .padding(.leading, Tokens.library.CHIP_PADDING_H.cg)
                .padding(.trailing, 4)
                .frame(minHeight: height)
                .contentShape(.rect)
            }
            .buttonStyle(PressScale())
            .overlay(alignment: .trailing) { badgeTap(id, badged: badged) }
            .accessibilityAddTraits(.isSelected)
            HStack(spacing: 2) {
                YoinIcon("chevron_right", size: 18)
                    .foregroundStyle(scheme.onPrimaryContainer)
                    .accessibilityHidden(true)
                ForEach(Array(p.labels.enumerated()), id: \.offset) { i, text in
                    part(text, on: i == p.selected, key: p.keys.indices.contains(i) ? p.keys[i] : "") {
                        withAnimation(reduceMotion ? Yoin.effects : Yoin.spatial) { p.onSelect(i) }
                    }
                }
            }
            .padding(.trailing, 6)
            .accessibilityElement(children: .contain)
            .transition(reduceMotion ? .opacity : .scale(scale: 0.6, anchor: .leading).combined(with: .opacity))
        }
        .background(scheme.primaryContainer, in: RoundedRectangle(cornerRadius: height / 2, style: .continuous))
        .padding(.vertical, style.isTrack ? trackInset : 0)
    }

    /// One part of the split pill: an M3 Expressive filter chip (32 high; padding 16, 8 before the check).
    private func part(_ text: String, on: Bool, key: String, select: @escaping () -> Void) -> some View {
        Button {
            if !on { select() }
            if let f = partFrames[key] { reveal(rect: f) }
        } label: {
            HStack(spacing: 8) {
                if on { YoinIcon("check", size: 18) }
                Text(text).lineLimit(1).yoinRole(Tokens.type.labelLarge)
            }
            // Its own width whatever the row proposes: a part never shortens to "…".
            .fixedSize()
            .foregroundStyle(on ? scheme.onPrimary : scheme.onPrimaryContainer)
            .padding(.leading, on ? 8 : 16)
            .padding(.trailing, 16)
            .frame(height: 32)
            .background { if on { Capsule().fill(scheme.primary) } }
            .contentShape(.capsule)
            .animation(reduceMotion ? nil : Yoin.spatial, value: on)
        }
        .buttonStyle(PressScale())
        .demoTarget(key)
        .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(Self.space)) } action: { partFrames[key] = $0 }
        .sensoryFeedback(.selection, trigger: on)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private func plainChip(_ id: ID, accent: Bool) -> some View {
        let on = selected.contains(id)
        let pillShape = RoundedRectangle(cornerRadius: corner, style: .continuous)
        let badged = badge?(id) == true
        return Button { onTap(id) } label: {
            HStack(spacing: 6) {
                Text(label(id))
                    .lineLimit(1)
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(ink(on: on, accent: accent))
                    .animation(Yoin.effects, value: on)
                if badged { badgeMark }
            }
                .padding(.horizontal, Tokens.library.CHIP_PADDING_H.cg)
                .padding(.vertical, Tokens.library.CHIP_PADDING_V.cg)
                .frame(minHeight: style.isTrack ? height - trackInset * 2 : height)
                .background {
                    if style == .android {
                        RoundedRectangle(cornerRadius: corner, style: .circular)
                            .fill(on ? (inkOn ? scheme.primary : scheme.secondaryContainer) : scheme.surfaceContainerHigh)
                            .animation(Yoin.effects, value: on)
                    }
                }
                .modifier(ChipPillGlass(on: style == .glassPills ? on : nil, accent: accent,
                                        scheme: scheme, shape: pillShape))
                .padding(.vertical, style.isTrack ? trackInset : 0)
                .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .overlay(alignment: .trailing) { badgeTap(id, badged: badged) }
        .animation(Yoin.spatial, value: badged)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private func ink(on: Bool, accent: Bool) -> Color {
        switch style {
        case .android, .slidingTonal: on ? (inkOn ? scheme.onPrimary : scheme.onSecondaryContainer) : scheme.onSurfaceVariant
        default: on && accent ? (inkOn ? scheme.onPrimary : scheme.onSecondary) : scheme.onSurface
        }
    }

    /// slidingTonal: a surfaceContainerHigh fill on every chip, then one
    /// pill per group. A group's pill moves to its chip that is on with the
    /// selection's spatial spring.
    private var slidingFills: some View {
        ZStack(alignment: .topLeading) {
            ForEach(groups.flatMap { $0 }, id: \.self) { id in
                if !ownsFill(id), let f = frames[id] { fill(scheme.surfaceContainerHigh, f) }
            }
            ForEach(Array(groups.enumerated()), id: \.offset) { _, group in
                if let on = group.first(where: selected.contains), !ownsFill(on), let f = frames[on] {
                    fill(inkOn ? scheme.primary : scheme.secondaryContainer, f)
                        .transition(.opacity.animation(Yoin.effects))
                }
            }
        }
    }

    private func fill(_ color: Color, _ f: CGRect) -> some View {
        RoundedRectangle(cornerRadius: corner, style: .circular)
            .fill(color)
            .frame(width: f.width, height: f.height)
            .offset(x: f.minX, y: f.minY)
    }

    /// The track styles' lozenges: one per group, tinted glass sliding
    /// between that group's chips with the selection's spring (the frame
    /// and offset animate; the glass keeps its identity per group, so it
    /// moves rather than reappears). Turning a group off dematerializes it.
    private var lozenges: some View {
        // Their own container (labels stay out of it, drawn over them), so
        // a lozenge morphs by its ID and materializes in and out.
        GlassEffectContainer {
        ZStack(alignment: .topLeading) {
            ForEach(Array(groups.enumerated()), id: \.offset) { i, group in
                if let on = group.first(where: selected.contains), !ownsFill(on), let f = frames[on] {
                    let accent = i == groups.count - 1
                    let r = f.insetBy(dx: 0, dy: trackInset)
                    Capsule().fill(.clear)
                        .yGlassEffect(accent
                                     ? .regular.tint((inkOn ? scheme.primary : scheme.secondary).opacity(lozengeOpacity)).interactive()
                                     : .regular.tint(scheme.surfaceContainerHighest.opacity(0.7)).interactive(),
                                     in: .capsule)
                        .glassEffectID("lozenge\(i)", in: glassNS)
                        .glassEffectTransition(.materialize)
                        .frame(width: r.width, height: r.height)
                        .offset(x: r.minX, y: r.minY)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
    }

    /// The bar's selected tab strength (World 0.85), so the lozenge and the
    /// Library tab read as one accent.
    private var lozengeOpacity: Double {
        GlassLab.shared.tintOpacity("barSelected", dark: colorScheme == .dark)
    }
}

/// The track: the search field's glass (one pinned header), or none yet
/// (scrollLitTrack at rest).
private struct TrackGlass: ViewModifier {
    var lit: Bool
    var scheme: CoverScheme

    func body(content: Content) -> some View {
        let o = GlassLab.shared.extra("searchChromeTint")
        let glass: Glass = o > 0 ? .regular.tint(scheme.surfaceContainerHighest.opacity(o)) : .regular
        content.yGlassEffect(glass, in: .capsule, enabled: lit)
    }
}

/// glassPills: each chip its own glass, the one that is on in the accent.
private struct ChipPillGlass<S: Shape>: ViewModifier {
    /// nil: not the pills style.
    var on: Bool?
    var accent: Bool
    var scheme: CoverScheme
    var shape: S
    @Environment(\.colorScheme) private var colorScheme

    func body(content: Content) -> some View {
        if let on {
            content.yGlassEffect(
                on && accent ? .regular.tint(scheme.secondary.opacity(GlassLab.shared.tintOpacity("barSelected", dark: colorScheme == .dark))).interactive()
                    : on ? .regular.tint(scheme.surfaceContainerHighest.opacity(0.9)).interactive()
                    : .regular.tint(scheme.surfaceContainerHighest.opacity(GlassLab.shared.extra("searchChromeTint"))).interactive(),
                in: shape)
        } else {
            content
        }
    }
}

/// Interactive circle glass for the glass-track ✕ only.
private struct GlassIf: ViewModifier {
    var on: Bool
    var scheme: CoverScheme
    func body(content: Content) -> some View {
        if on { content.labSearchGlass(scheme: scheme, in: .circle) } else { content }
    }
}

/// Android component/SongListItem.kt: 16 × 10 padding, 48 Thumb cover
/// (corner 4), 12 gap; titleSmall (primary with the equalizer when current)
/// over MetaLine (bodySmall: artist onSurface, 12, album onSurface at 60 %);
/// 6, then the duration in labelLarge tabular, onSurfaceVariant. 68 tall.
struct LibrarySongRow: View {
    var album: Album
    var track: Track
    var current: Bool
    var scheme: CoverScheme
    var horizontalPadding: CGFloat = Tokens.library.ROW_PADDING_H.cg
    /// Search results of a service that adds to a library: the + / ✓ at the row's end (Android SearchSongRow).
    var libraryAdd: LibraryAddControl? = nil
    /// A song Apple won't stream ([Track.notStreamed]): whether its reason is open under the row, and what
    /// its "?" does (the list keeps the state, so the row's tap and the "?" toggle the same reason).
    var reasonShown: Bool = false
    var explain: () -> Void = {}

    /// What the + / ✓ shows and does for this row.
    struct LibraryAddControl {
        var membership: LibraryMembership
        var working: Bool
        var feedback: LibraryAddFeedback?
        var add: () -> Void
    }

    private var hasNote: Bool {
        track.id.provider != "mock" && !NotesStore.shared.notes(provider: track.id.provider, trackId: track.id.rawId).isEmpty
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            line
            // Android SongListItem: UnavailableTrackReason under the row, indented to the title, 16 from the end.
            if track.notStreamed && reasonShown {
                NotStreamedReason(scheme: scheme,
                                  leading: horizontalPadding + Tokens.library.ROW_THUMB.cg + Tokens.library.ROW_GAP.cg,
                                  trailing: horizontalPadding)
            }
        }
        .clipped()
    }

    private var line: some View {
        HStack(spacing: Tokens.library.ROW_GAP.cg) {
            CoverArt(palette: album.palette, cornerRadius: 0, seed: album.seed)
                .frame(width: Tokens.library.ROW_THUMB.cg, height: Tokens.library.ROW_THUMB.cg)
                .clipShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
                // Android SongListItem: the "?" on the cover's bottom-left corner.
                .overlay(alignment: .bottomLeading) {
                    if track.notStreamed { NotStreamedBadge(scheme: scheme, action: explain) }
                }
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 0) {
                    if current {
                        YoinIcon("equalizer", size: 16).foregroundStyle(scheme.primary).padding(.trailing, 6)
                            .transition(.opacity)
                    }
                    // The "E" right after the title when the service marks the song explicit (Android PR #343).
                    ExplicitTitle(text: track.title, explicit: track.isExplicit,
                                  fontSize: Tokens.type.titleSmall.size.cg, color: scheme.onSurfaceVariant) {
                        Text(track.title)
                            .lineLimit(1)
                            .yoinRole(Tokens.type.titleSmall)
                            .foregroundStyle(current ? scheme.primary : scheme.onSurface)
                    }
                    // Android SongListItem: the song has notes (12, primary at 72 %, 6 after the title).
                    if hasNote {
                        YoinIcon("note", size: 12)
                            .foregroundStyle(scheme.primary.opacity(0.72))
                            .padding(.leading, 6)
                            .accessibilityLabel("Has note")
                    }
                }
                // As the library's own song title: the mark fades in, the title turns and makes room for it.
                .animation(Yoin.effects, value: current)
                // The song's own artist, else the album's (a compilation's rows).
                LibraryMetaLine(parts: [(track.artist ?? album.artist, false), (album.title, true)], scheme: scheme)
            }
            Spacer(minLength: 6)
            Text(formatTime(track.durationSec))
                .monospacedDigit()
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(scheme.onSurfaceVariant)
            // Android SearchSongRow: no + / ✓ on a song Apple won't stream.
            if let libraryAdd, !track.notStreamed {
                SongLibraryButton(membership: libraryAdd.membership, working: libraryAdd.working, scheme: scheme,
                                  action: libraryAdd.add)
                    .padding(.trailing, -8)
            }
        }
        .padding(.horizontal, horizontalPadding)
        .padding(.vertical, Tokens.library.ROW_PADDING_V.cg)
        .opacity(track.notStreamed ? NotStreamedRow.alpha : 1)
        .contentShape(.rect)
        .overlay(alignment: .bottomLeading) { addedFeedback }
    }

    /// The inline answer under the row once the song was added or failed (Android: bodySmall, primary /
    /// error, indented to the title).
    @ViewBuilder private var addedFeedback: some View {
        if let f = libraryAdd?.feedback {
            Text(f.message)
                .yoinRole(Tokens.type.bodySmall)
                .foregroundStyle(f.isError ? Color.red : libraryAdd?.membership == .added ? scheme.primary : scheme.onSurfaceVariant)
                .padding(.leading, horizontalPadding + Tokens.library.ROW_THUMB.cg + Tokens.library.ROW_GAP.cg)
                .padding(.bottom, 1)
                .transition(.opacity)
        }
    }
}

/// Android component/MetaLine.kt: groups 12 apart, no separator glyph; a
/// muted group is the ink at 60 %. bodySmall, ink onSurface.
struct LibraryMetaLine: View {
    var parts: [(String, Bool)]
    var scheme: CoverScheme

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.GROUP_GAP.cg) {
            ForEach(Array(parts.enumerated()), id: \.offset) { _, part in
                Text(part.0)
                    .lineLimit(1)
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(scheme.onSurface.opacity(part.1 ? Tokens.metaLine.MUTED_ALPHA : 1))
            }
        }
    }
}

/// Entity target for secondary-click / pointer context menus on albums, playlists, and artists.
enum SecondaryMenuTarget {
    case album(Album)
    case playlist(LibraryItem)
    case artist(name: String, id: String?)
}

/// Button wrapper that consumes secondary clicks inside its label (matching `SecondaryClick.swift`)
/// and opens a context popover anchored to the item without triggering the primary tap action.
///
/// [holdOpensMenu] (YOI-63, Android #531's album and artist long-press): on an iPhone a hold on an album or an
/// artist opens the same menu (its 加入收件箱 among the rest); a tap still opens the page. Off where rows drag
/// (`YoinDrag.available`: an iPad, the iPad app on a Mac), whose hold lifts the cell, and where a hold already means
/// something else (Home's edit).
struct SecondaryEntityButton<Label: View>: View {
    var target: SecondaryMenuTarget
    var onOpen: () -> Void
    var onSecondaryIntercept: (() -> Bool)? = nil
    var holdOpensMenu = false
    var onPrimaryTap: () -> Void
    @ViewBuilder var label: () -> Label

    @State private var menuOpen = false
    /// The hold opened the menu: the release that follows isn't a tap.
    @State private var held = false

    private var holdsMenu: Bool {
        guard holdOpensMenu, !YoinDrag.available else { return false }
        switch target {
        case .album, .artist: return true
        case .playlist: return false
        }
    }

    var body: some View {
        Button {
            if held { held = false; return }
            onPrimaryTap()
        } label: {
            label()
                .onSecondaryClick {
                    if onSecondaryIntercept?() == true { return }
                    menuOpen = true
                }
        }
        .simultaneousGesture(LongPressGesture(minimumDuration: HoldReleaseRecognizer.hold).onEnded { _ in
            held = true
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
            menuOpen = true
        }, isEnabled: holdsMenu)
        .overlay {
            // Defer popover presentation host creation until this cell's menu actually opens,
            // avoiding per-cell UIPopoverPresentationController graph nodes during LazyVGrid scroll.
            if menuOpen {
                Color.clear
                    .allowsHitTesting(false)
                    .popover(isPresented: $menuOpen, attachmentAnchor: .rect(.bounds), arrowEdge: .top) {
                        SecondaryEntityMenuContent(target: target, open: $menuOpen, onOpen: onOpen)
                    }
                    .onDisappear { held = false }
            }
        }
    }
}

private struct SecondaryEntityMenuContent: View {
    @Environment(AppModel.self) private var model
    var target: SecondaryMenuTarget
    @Binding var open: Bool
    var onOpen: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            switch target {
            case .album(let album):
                menuRow(icon: "play_filled", title: String(localized: "Play")) {
                    model.play(loading: { await albumEntries(album) })
                }
                menuRow(icon: "shuffle", title: String(localized: "Shuffle")) {
                    model.play(loading: { await albumEntries(album) }, shuffle: true)
                }
                if model.player.externalTrack == nil {
                    menuRow(icon: "skip_next_filled", title: String(localized: "Play next")) {
                        Task {
                            let entries = await albumEntries(album)
                            await MainActor.run { model.enqueue(entries, next: true) }
                        }
                    }
                }
                menuRow(icon: "queue", title: String(localized: "Add to queue")) {
                    Task {
                        let entries = await albumEntries(album)
                        await MainActor.run { model.enqueue(entries, next: false) }
                    }
                }
                // YOI-63 (Android #531's album long-press): into the Inbox, a toast with Undo.
                menuRow(icon: "watch_later", title: InboxCopy.menuAdd) { InboxQuickAdd.shared.album(album) }
                menuRow(icon: "album", title: String(localized: "Go to album"), action: onOpen)
            case .playlist(let item):
                menuRow(icon: "play_filled", title: String(localized: "Play")) {
                    model.play(loading: { await playlistEntries(item.id.rawId) })
                }
                menuRow(icon: "shuffle", title: String(localized: "Shuffle")) {
                    model.play(loading: { await playlistEntries(item.id.rawId) }, shuffle: true)
                }
                menuRow(icon: "queue", title: String(localized: "Add to queue")) {
                    Task {
                        let entries = await playlistEntries(item.id.rawId)
                        await MainActor.run { model.enqueue(entries, next: false) }
                    }
                }
                menuRow(icon: "playlist", title: String(localized: "Open"), action: onOpen)
            case .artist(let name, let id):
                menuRow(icon: "play_filled", title: String(localized: "Play")) {
                    model.play(loading: { await artistEntries(name: name, id: id) })
                }
                menuRow(icon: "shuffle", title: String(localized: "Shuffle")) {
                    model.play(loading: { await artistEntries(name: name, id: id) }, shuffle: true)
                }
                menuRow(icon: "watch_later", title: InboxCopy.menuAdd) {
                    InboxQuickAdd.shared.artist(ArtistRef(name, id: id), model: model)
                }
                menuRow(icon: "artist", title: String(localized: "Go to artist"), action: onOpen)
            }
        }
        .frame(minWidth: 200)
        .presentationCompactAdaptation(.popover)
    }

    private func menuRow(icon: String, title: String, action: @escaping () -> Void) -> some View {
        Button {
            open = false
            action()
        } label: {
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

    private func albumEntries(_ album: Album) async -> [PlaylistEntry] {
        let full = await model.store.fullAlbum(model.resolved(album))
        return full.tracks.map { PlaylistEntry(album: full, track: $0) }
    }

    private func playlistEntries(_ id: String) async -> [PlaylistEntry] {
        await model.store.loadPlaylist(id)
        return model.playlistInfo(id).entries
    }

    private func artistEntries(name: String, id: String?) async -> [PlaylistEntry] {
        if let id, !id.isEmpty { await model.store.loadArtist(id) }
        let page = model.artistPage(ArtistRef(name, id: id))
        let limit = model.store.provider == MediaRef.companion.PROVIDER_SUBSONIC ? Int.max : 100
        var out: [PlaylistEntry] = []
        // One edition of an explicit / clean pair, as the artist page lists it.
        for release in model.discography(page) where out.count < limit {
            let full = await model.store.fullAlbum(release)
            out += full.tracks.map { PlaylistEntry(album: full, track: $0) }
        }
        if out.isEmpty { return page.mostPlayed }
        return Array(out.prefix(limit))
    }
}

/// Shared scroller bottom inset helper exposed for unit verification.
enum LibraryScrollerMetrics {
    static func bottomInset(isPad: Bool, bottomGroupPadding: CGFloat = Tokens.library.BOTTOM_GROUP_PADDING.cg) -> CGFloat {
        let reserved = ShellBarMetrics.clearance + (isPad ? PadDockMetrics.extraShellClearance : 0)
        return max(0, bottomGroupPadding - reserved)
    }
}
