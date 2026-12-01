import SwiftUI
import YoinShared

/// Home, ported from Android's phone layout (HomeEditorialContent.kt,
/// HomeWidgetGrid.kt, RediscoverSection.kt, HomeGreetingTitle.kt) at feed
/// density N = 2 (content width < 448). Numbers are cited in
/// iosApp/docs/fidelity-home-np.md.
struct HomeView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @State private var contentWidth: CGFloat = 370
    /// The feed container's resting size, for the density (Android feedUnits).
    @State private var feedSize = CGSize(width: 402, height: 874)
    private var density: HomeDensity { HomeDensity(width: feedSize.width, height: feedSize.height) }
    /// Edit mode and the account's section layout (HomeEdit.swift).
    /// The app's one edit session (AppModel.homeEditor): a rebuilt Home keeps it.
    private var edit: HomeEditController { model.homeEditor }
    /// The Memories bubble's motion and turns (HomeMemoryBubble.swift).
    @State private var bubble = MemoryBubbleController()
    /// The time of day the greeting says (read again at the top of each hour and on coming back to the front):
    /// the greeting that slid away comes back when it moves on (HomeGreetingAwayLatch).
    @State private var dayPart = HomeDayPart.of(Date())
    /// Another Spotify account's playback, shown 5 s in the header (HomeSpotifyElsewhere.swift).
    @State private var spotifyElsewhere = SpotifyElsewhereWatch()
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private var intro: HomeIntro { .shared }
    @State private var scroll = HomeScrollState()
    /// How far the window runs past Home's frame (status bar above, bottom bar below): Memories covers it.
    @State private var pageBleed = EdgeInsets()
    /// The header avatar's target in the window: the account card grows out of it.
    /// Kept in a non-observed box so global-frame updates during scroll never invalidate `HomeView.body`.
    @State private var accountFrameBox = FrameBox()
    private final class FrameBox { var rect: CGRect = .zero }
    #if DEBUG
    /// The live Home's avatar target for `-accountCardOpen`: the hook runs on the first Home, which launch
    /// rebuilds, so that instance's own `accountFrame` stays .zero (the card would grow out of the corner).
    @MainActor private static var liveAccountFrame: CGRect = .zero
    #endif

    /// App-wide tokens follow the playing cover (design.md 颜色系统 3).
    private var scheme: CoverScheme { CoverScheme(seed: model.accent, dark: colorScheme == .dark) }

    /// Signed in: the server's shelves (nil while the first load runs);
    /// signed out: the mock shelf, for screenshots and demos only
    /// (LaunchConfig.demoContent); a real launch with no account gets nil
    /// and the connect prompt.
    private var liveFeed: HomeFeed? {
        let feed = Self.feed(isReal: model.store.isReal, demo: LaunchConfig.demoContent) { model.store.home }
        // The mock shelf is not built from lists: a hidden card is taken off it here.
        return model.store.isReal ? feed : feed?.removingHiddenJbi(model.store.hiddenJbiKeys())
    }

    /// What Home shows: the live feed, except while a page is pushed over it and through the
    /// zoom back. Opening an album logs a visit, which moves it into Activities (and out of
    /// Recently Played); applied under the page, the tile the album opened from was gone or
    /// had moved by the time the page shrank back into it, so the cover jumped. The feed
    /// catches up once Home is in view again, on a spring.
    private var feed: HomeFeed? { held ?? liveFeed }
    @State private var held: HomeFeed?

    static func feed(isReal: Bool, demo: Bool, server: () -> HomeFeed?) -> HomeFeed? {
        if isReal { return server() }
        return demo ? MockLibrary.shared.homeFeed() : nil
    }

    private var memories: MemoriesPresentation { model.memories }

    /// What the bubble can say: the account's latest memory, its others, its notes.
    private var pill: HomeMemoryPill? {
        let store = model.store
        if store.isReal {
            let provider = store.provider
            return HomeMemories.pill(store.memories, noteCount: store.noteCount, scope: store.homeScope) {
                AlbumMemoryStore.shared.memoryTitle(provider: provider, albumId: $0.albumId)
            }
        }
        guard LaunchConfig.demoContent else { return nil }
        return HomeMemories.pill(MemoryDeck.mockMemories(), noteCount: MemoryDeck.mockNotes.values.map(\.count).reduce(0, +),
                                 scope: "mock") { MemoryDeck.mockTitles[$0.albumId] }
    }

    var body: some View {
        ZStack(alignment: .top) {
            // Sized by the space Home is given, not by what it holds: the feed's sections are as wide as the
            // content width, and the scroll view takes its content's width across, so reading the scroll view
            // back kept a feed that had been wide stuck wide when its container narrowed (an iPad column
            // opening, a rotation). The proposal is the one input (Android: the container's width).
            GeometryReader { g in
                feedScroll
                    .frame(width: g.size.width, height: g.size.height)
                    // Edit mode's compact list, over the feed while it is pinched in (HomeEditList).
                    .overlay {
                        if edit.list.shown, let feed {
                            HomeEditList(edit: edit, background: [scheme.surfaceContainer, scheme.background, scheme.surfaceContainerLow],
                                         margin: density.margin) { covers($0, feed) }
                        }
                    }
                    .onChange(of: g.size, initial: true) { _, size in
                        guard abs(size.width - feedSize.width) > 0.5 || abs(size.height - feedSize.height) > 0.5 else { return }
                        // A rotation, a resize or a size-class flip mid-drag: its geometry is gone, it rolls back.
                        if abs(size.width - feedSize.width) > 0.5 { edit.cancelDrag() }
                        feedSize = size
                        let next = HomeDensity(width: size.width, height: size.height)
                        if abs(next.content - contentWidth) > 0.5 { contentWidth = next.content }
                        // The two-column tier (the container's size, not the orientation): an edit draft follows it.
                        edit.setTwoColumn(next.wide)
                    }
            }
                .modifier(IslandPush(bubble: bubble))
                // Under the push, not on the feed: the band the island opens keeps Home's own colour.
                .background(pageBackground)
                .modifier(MemoriesHomeBehind(presentation: memories))
            // Spotify's pill has the header for its 5 s: the bubble keeps quiet.
            MemoryBubbleOverlay(bubble: bubble, memories: memories, pill: pill, scheme: scheme, scroll: scroll,
                                extraCovered: spotifyElsewhereUp, edit: edit)
            if memories.mounted {
                MemoriesView(presentation: memories)
                    // The whole window: under the status bar and the bottom bar too
                    // (Home's frame stops short of both, and no safe area reaches it).
                    // The same band comes back as safe area, so the deck lays out where
                    // it did and only the aurora runs on to the edges.
                    .safeAreaPadding(.top, pageBleed.top)
                    .safeAreaPadding(.bottom, pageBleed.bottom)
                    .padding(.top, -pageBleed.top)
                    .padding(.bottom, -pageBleed.bottom)
                    .modifier(MemoriesPagePose(presentation: memories, bleed: pageBleed))
                    .zIndex(2)
                    .transition(.identity)
            }
        }
        // Memories' page runs the window's height, and travels it.
        .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { frame in
            let window = MemoriesView.windowHeight
            let top = max(frame.minY, 0)
            let bottom = max(window - frame.maxY, 0)
            if abs(top - pageBleed.top) > 0.5 || abs(bottom - pageBleed.bottom) > 0.5 {
                pageBleed = EdgeInsets(top: top, leading: 0, bottom: bottom, trailing: 0)
            }
            let nextHeight = frame.height + top + bottom
            if abs(nextHeight - memories.containerHeight) > 0.5 {
                memories.containerHeight = nextHeight
            }
        }
        .environment(\.homeScheme, scheme)
        .environment(\.homeEdit, edit)
        .task(id: model.store.generation) {
            await model.store.loadHome()
            // Your Playlists reads the library's list (the Library tab's own load, once per account).
            await model.store.loadPlaylists()
            await model.store.loadMadeForYou()
            await loadSpotifyMadeForYou()
            // The albums memories need (the pill, the marks, the deck), after a relaunch or a sync.
            await model.store.hydrateMemoryAlbums()
            // The ledger names songs from the album pages just loaded.
            MemoryLedgerSource.shared.reload(model: model)
            // Songs nothing here names the album of, asked of their service: the grid reads the same ledger,
            // so this runs when the app opens, not only on All Memories (Android LedgerTrackResolver).
            await MemoryLedgerSource.shared.resolveSongs(model: model)
        }
        .onAppear {
            edit.homesShown += 1
            edit.load(scope: model.store.homeScope)
            // ⌘[ ends edit mode (ShellBackOrder.exitHomeEdit).
            model.homeEdit = edit
            if model.store.madeForYou.isEmpty {
                Task { await loadSpotifyMadeForYou() }
            }
        }
        // One look each time the app opens or comes back; none outlives leaving or a switch.
        .task { spotifyElsewhere.look(model) }
        // The time of day, read again at the top of each hour while Home is up.
        .task {
            while !Task.isCancelled {
                let now = Date()
                try? await Task.sleep(for: .seconds(max(HomeDayPart.nextChange(after: now).timeIntervalSince(now), 1)))
                guard !Task.isCancelled else { return }
                let part = HomeDayPart.of(Date())
                if part != dayPart { dayPart = part }
            }
        }
        #if DEBUG
        .task { await OnDeviceAIDemo.runGreetingIfRequested(model) }
        #endif
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { spotifyElsewhere.look(model) } else if phase == .background { spotifyElsewhere.reset() }
            // The greeting: the time of day read again on coming to the front (the hourly wait runs on a clock that
            // stops while the device sleeps), so a new time of day while away shows it again; the return itself never
            // does (Android #421).
            if phase == .active {
                let part = HomeDayPart.of(Date())
                if part != dayPart { dayPart = part }
            }
            // Off to the background: a drag rolls back, then edit mode closes (design.md 退出).
            if phase == .background {
                edit.cancelDrag()
                edit.exit(.programmatic)
            }
            // Lyric Cards pick only while Yoin is in front (Android: the process lifecycle).
            if phase == .active { LyricHighlightProcessor.shared.appBecameActive(model) }
            else { LyricHighlightProcessor.shared.appResignedActive() }
            if phase == .active {
                MemoryLedgerSource.shared.reload(model: model)
                Task { await loadSpotifyMadeForYou() }
            }
        }
        // The memory ledger: read when Home shows, after an account change, and when Memories closes.
        .task(id: model.profiles.activeId) {
            MemoryLedgerSource.shared.reload(model: model)
            LyricHighlightProcessor.shared.appBecameActive(model)
        }
        .onChange(of: memories.isOpen) { _, open in if !open { MemoryLedgerSource.shared.reload(model: model) } }
        // The other accounts' memories for the Memories deck (#178): read when Home shows and after an
        // account is added, removed or switched to, so the deck opens with them.
        .task(id: [model.profiles.activeId ?? ""] + model.profiles.profiles.map(\.id)) {
            await OtherAccountMemories.shared.reload(model: model)
        }
        .onChange(of: model.profiles.activeId) { spotifyElsewhere.reset() }
        .background(HomeCoverEffects(feedLoaded: feed != nil, edit: edit, spotifyElsewhere: spotifyElsewhere))
        #if DEBUG
        .task { await SpotifyElsewhereSeed.run(spotifyElsewhere, model: model) }
        #endif
        // Yoin starts playing: the pill has nothing to offer.
        .onChange(of: model.playback.isPlaying) { _, playing in if playing { spotifyElsewhere.dismiss() } }
        .onChange(of: model.store.homeScope) { _, scope in edit.load(scope: scope) }
        // Another device's layout landed (cloud sync): reread it unless a draft is open.
        .onChange(of: HomeLayoutStore.shared.remoteRevision) { edit.load(scope: model.store.homeScope) }
        // Home leaves the screen (Library): Memories and edit mode go with it,
        // unseen. A page pushed over Home (Go to album from a memory) only
        // covers it: Memories stays open underneath and Back returns to it.
        .onDisappear {
            if !MemoriesPresentation.survivesHomeHidden(onHome: model.section == .home, pushed: !model.path.isEmpty) {
                memories.snapClosed()
            }
            // A Home the shell only rebuilt (its columns appearing or going) appears again at once: the session
            // goes on. Gone for good (Library), it closes.
            edit.homesShown -= 1
            let edit = edit
            Task { @MainActor in if edit.homesShown <= 0 { edit.snapExit() } }
        }
        .onChange(of: model.path.isEmpty) { _, home in
            if !home {
                if held == nil { held = liveFeed }
                return
            }
            Task {
                // The zoom back lands first.
                try? await Task.sleep(for: .milliseconds(650))
                guard model.path.isEmpty, held != nil else { return }
                withAnimation(Yoin.spatial) { held = nil }
            }
        }
        #if DEBUG
        // Recording aids, off the view's lifecycle (Home is rebuilt once at launch).
        .onAppear {
            // `-homeLayoutReset YES` (UI tests): this account's Home back to the default first.
            if UserDefaults.standard.bool(forKey: "homeLayoutReset") {
                HomeLayoutStore.shared.clear(model.store.homeScope)
                edit.load(scope: model.store.homeScope)
            }
            HomeEditScript.edit = edit
            let focus = pill?.recall.dropFirst().first?.albumId
            Task { await MemoriesScript.run(memories, focus: focus) }
            Task { await HomeEditScript.run() }
            debugOpenAccountCard()
        }
        #endif
    }

    #if DEBUG
    /// `-accountCardOpen home`: the account card, a beat after launch (QA screenshots).
    private func debugOpenAccountCard() {
        guard UserDefaults.standard.string(forKey: "accountCardOpen") == "home" else { return }
        Task {
            try? await Task.sleep(for: .seconds(3))
            let edit = edit
            model.openAccountCard(avatarTarget: Self.liveAccountFrame, reduced: reduceMotion) { edit.enter() }
            // `-accountCardPick <n>`: then the n-th other account's row, as a tap.
            let n = UserDefaults.standard.integer(forKey: "accountCardPick") - 1
            // `-accountCardClose YES`: or a plain close (✕), the big avatar flying back into the header.
            if n < 0, UserDefaults.standard.bool(forKey: "accountCardClose") {
                try? await Task.sleep(for: .seconds(1.5))
                AccountSwitcher.shared.close()
            }
            guard n >= 0 else { return }
            try? await Task.sleep(for: .seconds(1.5))
            let others = AccountCardLogic.split(model.profiles.profiles, active: model.profiles.activeId).others
            if others.indices.contains(n) { model.accountCardPick(others[n]) }
        }
    }
    #endif

    private func openAccountCard() {
        let edit = edit
        model.openAccountCard(avatarTarget: accountFrameBox.rect, reduced: reduceMotion) { edit.enter() }
    }

    private var feedScroll: some View {
        ScrollViewReader { proxy in
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                header
                if let feed {
                    let shown = edit.order.filter { edit.isEditing || hasContent($0, feed) }
                    if density.wide {
                        twoColumnRows(shown, feed)
                    } else {
                        ForEach(Array(shown.enumerated()), id: \.element) { i, section in
                            HomeEditBlock(edit: edit, section: section, index: i, covers: covers(section, feed),
                                          rows: rowsHandle(section, feed, .feed(density)),
                                          // Whenever the block shows anything, the Beta intro alone included
                                          // (Android HomeEditBlock: every block that isn't a placeholder).
                                          lyricCount: section == .lyricHighlight && hasContent(section, feed),
                                          count: shown.count) {
                                sectionView(section, feed, .feed(density))
                            }
                        }
                    }
                    if edit.isEditing || edit.progress > 0 {
                        HomeEditTray(edit: edit)
                            .modifier(EditFade(edit: edit, from: 0.3, to: 1))
                            .padding(.top, 6)
                    } else if shown.isEmpty && !feed.isEmpty {
                        Text("Home is empty").homeType(Tokens.type.titleMedium, .semibold).foregroundStyle(scheme.onSurfaceVariant)
                    }
                    if !edit.isEditing { editFooter }
                } else if !model.store.isReal {
                    HomeConnectPrompt(scheme: scheme, hasAccount: model.profiles.active != nil) { model.openSettings() }
                } else if model.store.homePhase == .failed {
                    RetryRow(
                        scheme: scheme,
                        message: model.store.failures["home"],
                        details: model.store.failureReports["home"]
                    ) { Task { await model.store.loadHome(force: true) } }
                } else {
                    HomeSkeleton(width: contentWidth, scheme: scheme)
                }
            }
            .padding(.horizontal, density.margin)
            .coordinateSpace(.named(HomeEditController.feedSpace))
            // Edit mode's gestures (the shared machine) and the drag's host; a lifted block holds the pan off.
            .background(HomeEditTouchView(edit: edit))
            .background(HomePullBridge(memories: memories, edit: edit) {
                bubble.cue(.outOfReach, pill: nil)
            })
        }
        .accessibilityIdentifier("home.feed")
        // The header's Add: the tray, a little below the top.
        .onChange(of: edit.trayRequest) {
            guard !edit.list.on else { return }
            withAnimation(Yoin.spatial) { proxy.scrollTo(HomeEditTray.id, anchor: UnitPoint(x: 0.5, y: 0.1)) }
        }
        }
        .environment(\.homeMargin, density.margin)
        .contentMargins(.bottom, 24, for: .scrollContent)
        // `-screen home-bottom` opens scrolled to the end (screenshots).
        .defaultScrollAnchor(LaunchConfig.screen == "home-bottom" ? .bottom : .top)
        .scrollEdgeEffectStyle(.soft, for: [.top, .bottom])
        // Behind a pull into Memories Home is scaled, and the bottom edge
        // effect then drew as an opaque band under the bar, cutting the feed
        // off with a hard edge. It sits out while Memories is up.
        .scrollEdgeEffectHidden(memories.mounted, for: .bottom)
        .onScrollGeometryChange(for: HomeFeedScrollMetrics.self) {
            HomeFeedScrollMetrics(
                y: $0.contentOffset.y + $0.contentInsets.top,
                maxY: max(0, $0.contentSize.height + $0.contentInsets.top + $0.contentInsets.bottom - $0.containerSize.height)
            )
        } action: { old, now in
            scroll.scrolled = now.y
            // Only the crossing is written: a scroll frame mustn't re-render the shell's band.
            if (now.y > 1) != model.homeScrolledUnder { model.homeScrolledUnder = now.y > 1 }
            model.barScrollHide.handleScrollOffsetChange(oldOffset: old.y, newOffset: now.y, maxOffset: now.maxY)
        }
        .onScrollPhaseChange { oldPhase, newPhase in
            model.barScrollHide.handleScrollPhaseChange(oldPhase: oldPhase, newPhase: newPhase)
        }
        .refreshable {
            if model.store.isReal {
                await model.store.loadHome(force: true)
                await model.store.loadMadeForYou(force: true)
                await loadSpotifyMadeForYou()
            }
        }
        .onAppear { model.barScrollHide.show() }
        // Home comes back at its top (Library in between makes a new feed), so its band starts out.
        .onDisappear {
            model.homeScrolledUnder = false
            model.barScrollHide.showUnseen()
        }
    }

    private struct HomeFeedScrollMetrics: Equatable {
        var y: CGFloat
        var maxY: CGFloat
    }

    /// The page's wash. It stays where it is while the island pushes the feed down (51 2026-11-13:
    /// it rode the feed, and the band it left above showed the window's bare white).
    private var pageBackground: some View {
        LinearGradient(colors: [scheme.surfaceContainer, scheme.background, scheme.surfaceContainerLow],
                       startPoint: .top, endPoint: .bottom)
            .ignoresSafeArea()
    }

    // MARK: Two columns (parity p4 B2; Android HomeFeedRows.kt)

    /// The feed's sections in rows of one full section or two halves 20 pt apart, every row exactly its grid
    /// height (a unit drag's live height while one runs), each cell laid out for its own width (a span drag's live
    /// width while one runs). One flat list keyed by section: a section changing rows moves to its new place.
    @ViewBuilder
    private func twoColumnRows(_ shown: [HomeSection], _ feed: HomeFeed) -> some View {
        let rows = HomeGrid.rows(shown, pairs: edit.pairs, twoColumn: true)
        let layout = edit.shown
        let resize = edit.resize
        let lyricIntro = HomeGrid.lyricIntroPending
        let units = rows.map { HomeGrid.shownUnits(layout.units(ofRow: $0), row: $0, lyricIntro: lyricIntro) }
        let heights = rows.enumerated().map { r, row in resize.liveHeight(row) ?? HomeGrid.height(units: units[r]) }
        let liveSpan = rows.lazy.compactMap { resize.liveSpan($0) }.first
        let enabled = layout.shownSections
        HomeFeedRowsLayout(rows: rows, heights: heights, drag: liveSpan) {
            ForEach(Array(rows.joined().enumerated()), id: \.element) { i, section in
                let r = rows.firstIndex { $0.contains(section) } ?? 0
                let row = rows[r]
                let widths = HomeGrid.cellWidths(row, width: density.content, dragged: resize.liveSpan(row)?.section,
                                                 dragWidth: resize.liveSpan(row)?.width ?? density.content)
                let k = row.firstIndex(of: section) ?? 0
                let cell = HomeCell(density: HomeDensity(column: k < widths.count ? widths[k] : density.content, margin: density.margin),
                                    units: resize.liveHeight(row) != nil ? resize.unitTarget : units[r], half: row.count == 2,
                                    height: heights[r])
                HomeEditBlock(edit: edit, section: section, index: i, covers: covers(section, feed),
                              count: shown.count,
                              place: HomeGridPlace.of(section, rows: rows, enabledOrder: enabled, fullWidth: density.content, layout: layout,
                                                      lyricIntro: lyricIntro)) {
                    sectionView(section, feed, cell)
                }
            }
        }
    }

    /// [s] on the grid (Android's two-column section layouts): Activities the phone's bento for the column at the
    /// units' preset; Jump Back In unit rows of covers; Recently Added three track rows a unit; the cover shelves one
    /// or two rows of cards a unit tall; Rediscover's unit cards; Lyric Cards' unit cards; All Memories' card.
    @ViewBuilder
    private func gridSection(_ s: HomeSection, _ feed: HomeFeed, _ cell: HomeCell, units: Int) -> some View {
        switch s {
        case .activities:
            activities(feed.activities, preset: HomeGrid.activityPreset(units: min(max(units, 1), 3)), cell)
        case .jumpBackIn: gridJumpBackIn(feed, cell, units: units)
        case .recentlyAdded: gridRecentlyAdded(feed, cell, units: units)
        case .rediscover: gridRediscover(feed.rediscover, cell, units: units)
        case .recentlyPlayed:
            gridShelf(HomeSection.recentlyPlayed.title, cell, units: units, items: feed.recentlyPlayed) { album in
                AlbumMini(album: album, mark: feed.memoryMarks[album.id.rawId], tile: "recent-played", size: HomeGrid.cover)
            }
        case .yourPlaylists:
            gridShelf(HomeSection.yourPlaylists.title, cell, units: units, items: feed.playlists) { PlaylistMini(item: $0, size: HomeGrid.cover) }
        case .madeForYou:
            gridShelf(HomeSection.madeForYou.title, cell, units: units, items: model.store.madeForYou) { PlaylistMini(item: $0, size: HomeGrid.cover) }
        case .otherProfiles:
            OtherAccountsShelf(items: otherAccounts, cell: cell)
        case .lyricHighlight:
            HomeLyricCardsSection(cards: Array(lyricCards.prefix(edit.rowsOf(.lyricHighlight).lyricCards)), cell: cell)
        case .memoryGrid:
            if let state = MemoryLedgerSource.shared.state { HomeMemoryLedgerSection(state: state, cell: cell) }
        }
    }

    /// Jump Back In on the grid (Android JbiUnitSection): the title row, then [units] rows of covers (U − 44
    /// square, two caption lines under), as many columns as fit, and the few signal cards two columns wide (lying
    /// beside their copy) that the shelf's budget allows: one at most in a half, covers around them
    /// (HomeGridJbi.swift, Android homeGridJbiSeat). Cards past the last row wait for a larger count.
    private func gridJumpBackIn(_ feed: HomeFeed, _ cell: HomeCell, units: Int) -> some View {
        let cards = tabletJbiCards(feed)
        let columns = HomeGrid.columns(width: cell.width)
        let slots = HomeGrid.jbiSeat(signal: cards.map { if case .signal = $0 { true } else { false } }, columns: columns,
                                     units: min(max(units, 1), 4), half: cell.half)
        let cover = HomeGrid.cover
        return VStack(alignment: .leading, spacing: 0) {
            HomeGridTitleRow(String(localized: "Jump Back In"))
            HomeGridCellsLayout(slots: slots, columns: columns) {
                ForEach(slots, id: \.index) { slot in
                    switch cards[slot.index] {
                    case let .signal(signal):
                        SignalCard(signal: signal, cover: cover).frame(maxWidth: .infinity, alignment: .topLeading)
                    case let .cover(item):
                        JBICell(item: item, marks: feed.memoryMarks, size: cover).frame(maxWidth: .infinity, alignment: .topLeading)
                    }
                }
            }
            .animation(Yoin.spatial, value: slots)
        }
    }

    /// Recently Added on the grid (Android RecentlyAddedSection on the grid): three track rows a unit filling the
    /// box exactly, ⌊W / 280⌋ columns, then the albums stacked one a unit; one shelf, paged in a half (the tracks its
    /// first page), free in a full row.
    private func gridRecentlyAdded(_ feed: HomeFeed, _ cell: HomeCell, units: Int) -> some View {
        let u = min(max(units, 1), 2)
        let tiles = feed.recentTracks
        let columns = HomeGrid.trackColumns(width: cell.width)
        let rows = HomeGrid.trackRows(units: u)
        let rowHeight = HomeGrid.trackRowHeight(units: u)
        let shownTracks = Array(tiles.prefix(columns * rows))
        let stacks = stride(from: 0, to: feed.recentAlbums.count, by: u).map { Array(feed.recentAlbums[$0..<min($0 + u, feed.recentAlbums.count)]) }
        return HomeGridShelf(title: HomeSection.recentlyAdded.title, cell: cell, cardWidth: HomeGrid.cover, cards: stacks.count,
                             hasLead: !shownTracks.isEmpty) { width in
            let slots = HomeGrid.pack(spans: Array(repeating: 1, count: shownTracks.count), columns: columns, rows: rows)
            HomeGridCellsLayout(slots: slots, columns: columns, gap: Tokens.home.RECENTLY_ADDED_TILE_GAP.cg, rowHeight: rowHeight,
                                rowGap: HomeGrid.trackRowGap) {
                ForEach(slots, id: \.index) { slot in
                    recentTrackButton(tiles, index: slot.index, width: nil, cover: rowHeight)
                }
            }
            .frame(width: width, alignment: .topLeading)
        } content: { _ in
            ForEach(Array(stacks.enumerated()), id: \.offset) { si, stack in
                VStack(alignment: .leading, spacing: HomeGrid.gap) {
                    ForEach(Array(stack.enumerated()), id: \.offset) { k, album in
                        AlbumMini(album: album, mark: feed.memoryMarks[album.id.rawId], tile: "recent-added-\(si * u + k)", size: HomeGrid.cover)
                            .frame(height: HomeGrid.unit, alignment: .top)
                    }
                }
            }
        }
    }

    /// A cover shelf on the grid (Android homeShelfCards): a unit's row of cards, two rows at 2 units, every card
    /// one unit tall; paged by whole cards in a half, free in a full row.
    private func gridShelf<Item: Identifiable, Card: View>(_ title: String, _ cell: HomeCell, units: Int, items: [Item],
                                                           @ViewBuilder card: @escaping (Item) -> Card) -> some View {
        let rows = min(max(units, 1), 2)
        let stacks = stride(from: 0, to: items.count, by: rows).map { Array(items[$0..<min($0 + rows, items.count)]) }
        return HomeGridShelf(title: title, cell: cell, cardWidth: HomeGrid.cover, cards: stacks.count) { _ in
            ForEach(Array(stacks.enumerated()), id: \.offset) { _, stack in
                VStack(alignment: .leading, spacing: HomeGrid.gap) {
                    ForEach(stack) { item in card(item).frame(height: HomeGrid.unit, alignment: .top) }
                }
            }
        }
    }

    /// Rediscover on the grid (Android RediscoverSection on the grid): every card one unit tall, a unit's row of
    /// them, two rows at 2 units; two cards a page in a half, the full row's free shelf otherwise.
    private func gridRediscover(_ cards: [RediscoverEntry], _ cell: HomeCell, units: Int) -> some View {
        let rows = min(max(units, 1), 2)
        let width = cell.half ? HomeGrid.cardWidth(page: cell.width, perPage: 2) : min(cell.width * 0.86, 420)
        let stacks = stride(from: 0, to: cards.count, by: rows).map { Array(cards[$0..<min($0 + rows, cards.count)]) }
        return HomeGridShelf(title: String(localized: "Rediscover"), cell: cell, cardWidth: width, cards: stacks.count,
                             fullGap: Tokens.home.REDISCOVER_GAP.cg, minGap: 14) { _ in
            ForEach(Array(stacks.enumerated()), id: \.offset) { _, stack in
                VStack(alignment: .leading, spacing: HomeGrid.gap) {
                    ForEach(Array(stack.enumerated()), id: \.offset) { _, c in
                        Group {
                            if let song = c.song {
                                RediscoverSongCard(entry: song, away: c.away, score: c.score, snippet: c.noteSnippet)
                            } else {
                                RediscoverCard(album: c.album, reason: c.reason, away: c.away, score: c.score,
                                               footnote: (c.footnoteDate, c.footnotePlays))
                            }
                        }
                        .frame(width: width, height: HomeGrid.unit)
                        .clipped()
                    }
                }
            }
        }
    }

    // MARK: Sections (the account's layout, Android HomeSection catalog)

    private func hasContent(_ s: HomeSection, _ feed: HomeFeed) -> Bool {
        switch s {
        case .memoryGrid: !(MemoryLedgerSource.shared.state?.isEmpty ?? true)
        // The intro shows until it's answered, on a device that could run the model.
        case .lyricHighlight: !lyricCards.isEmpty || (!LyricHighlightStore.shared.introSeen && !LyricHighlightStore.shared.optedIn)
        case .otherProfiles: !otherAccounts.isEmpty
        case .madeForYou: !model.store.madeForYou.isEmpty
        default: feed.hasContent(s)
        }
    }

    private func loadSpotifyMadeForYou() async {
        guard model.store.spotify != nil, !Platform.current.isMac, SpotifyRemote.shared.isConnected else { return }
        let containers = await SpotifyRemote.shared.fetchMadeForYouContainers()
        let items = SpotifySource.madeForYouItems(from: containers)
        if !items.isEmpty {
            model.store.setSpotifyMadeForYou(items)
        }
    }

    /// The account in use's lyric cards, the next to show first (Android nextToShow, up to four).
    private var lyricCards: [LyricHighlightRow] {
        let store = LyricHighlightStore.shared
        _ = store.revision
        guard model.store.isReal, let a = model.profiles.active.flatMap(MemoryLedgerSource.account(of:)) else { return [] }
        // Never shown first, then the longest ago (Android nextToShow, without its random draw so the pager
        // keeps its order while Home is open).
        return store.cards(provider: a.provider, scope: a.scope).sorted {
            ($0.lastShownAt ?? .min, $0.id) < ($1.lastShownAt ?? .min, $1.id)
        }
        .prefix(4).map { $0 }
    }

    private var otherAccounts: [OtherAccountItem] { HomeOtherAccounts.items(model: model) }

    @ViewBuilder
    private func sectionView(_ s: HomeSection, _ feed: HomeFeed, _ cell: HomeCell) -> some View {
        if !hasContent(s, feed) {
            // Editing, a section with nothing yet: its panel, its title and its own honest line (Android).
            VStack(alignment: .leading, spacing: 4) {
                if cell.grid { HomeGridTitleRow(s.title) } else { HomeSectionTitle(s.title) }
                Text(s.placeholder).homeType(Tokens.type.bodyMedium).foregroundStyle(scheme.onSurfaceVariant)
            }
            .frame(maxWidth: .infinity, minHeight: 72, alignment: .topLeading)
            .homeGridBox(cell.units, height: cell.height, half: cell.half)
        } else if let units = cell.units {
            // Two columns: the section's own layout on the grid, exactly its row's units tall (HomeFeedRows.swift).
            gridSection(s, feed, cell, units: units)
                .environment(\.homeGridCell, cell)
                .environment(\.homeMargin, cell.bleed)
                .homeGridBox(units, height: cell.height, half: cell.half)
        } else {
            switch s {
            case .activities: activities(feed.activities, preset: edit.rowsOf(.activities), cell)
            case .jumpBackIn: jumpBackIn(feed, preset: edit.rowsOf(.jumpBackIn), cell)
            case .recentlyAdded: recentlyAdded(feed, cell)
            case .rediscover: rediscover(feed.rediscover, cell)
            case .recentlyPlayed: recentlyPlayed(feed, cell)
            case .yourPlaylists: yourPlaylists(feed.playlists, cell)
            case .otherProfiles: OtherAccountsShelf(items: otherAccounts)
            // As many cards as its dots say (Android lyricCards: two to four).
            case .lyricHighlight: HomeLyricCardsSection(cards: Array(lyricCards.prefix(edit.rowsOf(.lyricHighlight).lyricCards)))
            case .memoryGrid:
                if let state = MemoryLedgerSource.shared.state { HomeMemoryLedgerSection(state: state) }
            case .madeForYou: madeForYou(model.store.madeForYou, cell)
            }
        }
    }

    /// A strip's covers: the section's first few.
    private func covers(_ s: HomeSection, _ feed: HomeFeed) -> [CoverPalette] {
        if s == .yourPlaylists { return Array(feed.playlists.prefix(3).map(\.palette)) }
        if s == .madeForYou { return Array(model.store.madeForYou.prefix(3).map(\.palette)) }
        let albums: [Album] = switch s {
        case .activities: feed.activities.map(\.album)
        case .jumpBackIn: feed.signals.map(\.album) + feed.jumpBackIn.compactMap(\.album)
        case .recentlyAdded: feed.recentAlbums + feed.recentTracks.map(\.album)
        case .rediscover: feed.rediscover.map(\.album)
        case .recentlyPlayed: feed.recentlyPlayed
        case .yourPlaylists, .otherProfiles, .lyricHighlight, .memoryGrid, .madeForYou: []
        }
        if s == .otherProfiles { return Array(otherAccounts.prefix(3).map(\.palette)) }
        return Array(albums.prefix(3).map(\.palette))
    }

    /// Discoverability (Android Q6b): Edit Home at the foot of the feed.
    private var editFooter: some View {
        Button { edit.enter() } label: {
            HStack(spacing: 8) {
                YoinIcon("edit", size: 18)
                Text("Edit Home").homeType(Tokens.type.labelLarge, .semibold)
            }
            .foregroundStyle(scheme.onSurfaceVariant)
            .padding(.horizontal, 16)
            .frame(height: 48)
        }
        .buttonStyle(PressScale())
        .frame(maxWidth: .infinity)
        .padding(.top, 6)
        .modifier(EditFrameReport(space: HomeEditController.feedSpace) { edit.reportExcluded("footer", frame: $0, owner: $1) })
    }

    // MARK: Header (HomeGreetingTitle.kt)

    /// Today's on-device line for the slot when Labs' Home greeting is on and one was made (Android
    /// HomeGreetingTitle over HomeGreetingStore.cachedFor), else the static greeting.
    private var greeting: String {
        #if DEBUG
        // `-greetingDemo "…"`: a line standing in for today's (review shots of a long one wrapping; Android
        // LocalHomeGreetingOverride).
        if let demo = UserDefaults.standard.string(forKey: "greetingDemo") { return demo }
        #endif
        _ = dayPart
        let now = Date.now
        if LyricHighlightStore.shared.greetingsEnabled,
           let line = HomeGreetingStore.shared.text(at: now, profileId: model.profiles.active?.id) {
            return line
        }
        return Self.greeting(at: now)
    }

    /// The header's static greeting at [date] (the tip page's demo Home says it too): 5–11 morning, 11–13 noon
    /// (中午好; "Good afternoon" in English), 13–18 afternoon, the rest evening (Android home_greeting_*).
    static func greeting(at date: Date) -> String {
        switch Calendar.current.component(.hour, from: date) {
        case 5..<11: String(localized: "Good morning")
        case 11..<13: String(localized: "home.greeting.noon", defaultValue: "Good afternoon")
        case 13..<18: String(localized: "Good afternoon")
        default: String(localized: "Good evening")
        }
    }

    private var spotifyElsewhereUp: Bool {
        SpotifyElsewhere.visible(spotifyElsewhere.shown, yoinPlaying: model.playback.isPlaying)
    }

    /// One row (owner 2026-11-27, Android HomeContentHeader): "Home" on the left ("Edit Home" over it
    /// through P), the greeting right-aligned beside the account button (HomeGreetingLine.swift), Spotify's
    /// pill over the greeting for its 5 s. On a cold start the Yoin mark blooms at the title first.
    private var header: some View {
        HStack(alignment: .center, spacing: 2) {
            // headlineMedium 28/36, GSF Rounded Medium (ROND 100).
            EditTitleSwap(edit: edit, scheme: scheme)
                .frame(height: 36)
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .opacity(intro.title)
                .offset(y: (1 - intro.title) * 16)
                // An easy way into Glass Lab on a real phone (besides the
                // three-finger long-press).
                .onLongPressGesture { withAnimation(Yoin.spatial) { GlassLab.shared.panelOpen = true } }
                // A cold start: the mark blooms where the title will be, then gives way to it.
                .overlay(alignment: .leading) {
                    if intro.markShown { HomeIntroMark(intro: intro, scheme: scheme) }
                }
                .onAppear { intro.play(reduceMotion: reduceMotion) }
                // The bubble takes the title's place when it speaks.
                .modifier(BubbleTitleShift(bubble: bubble))
                // Where the title rests (outside the shift, so the bubble's own push doesn't move it).
                .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { rect in
                    let prev = bubble.titleFrame
                    let nearTop = scroll.scrolled < 60 || bubble.composed || prev == .zero
                    guard nearTop else { return }
                    if abs(prev.minX - rect.minX) > 0.5 || abs(prev.minY - rect.minY) > 0.5
                        || abs(prev.width - rect.width) > 0.5 || abs(prev.height - rect.height) > 0.5 {
                        bubble.titleFrame = rect
                    }
                }
                .padding(.trailing, Tokens.home.HEADER_TITLE_BREATHING.cg)
            // The span between the title and the account button: the greeting, and Spotify's pill over it.
            ZStack(alignment: .trailing) {
                HomeGreetingLine(text: greeting, edit: edit, bubble: bubble, intro: intro, dayPart: dayPart,
                                 pillUp: spotifyElsewhereUp, scheme: scheme)
                    .padding(.trailing, HomeGreetingMetrics.endGap)
                if spotifyElsewhereUp, let e = spotifyElsewhere.shown {
                    SpotifyElsewherePill(elsewhere: e, scheme: scheme) {
                        spotifyElsewhere.dismiss()
                        // Nothing plays in Yoin while it is up: the switch stops nothing. The Spotify
                        // account picks up its own playback once in use (its watch, Web API first).
                        if let p = model.profiles.profile(e.profileId) { model.quickSwitch(to: p) }
                    }
                    .opacity(Double(1 - smoothstep(0, 0.5, min(max(edit.progress, 0), 1))))
                    .allowsHitTesting(edit.progress < 0.5)
                }
            }
            .frame(maxWidth: .infinity, alignment: .trailing)
            HeaderActions(edit: edit, scheme: scheme) {
                // A short tap: the account card grows out of the avatar (Android HomeAccountSwitcher).
                Button { if !AccountFan.shared.swallowsTap { openAccountCard() } } label: {
                    // 32 dp avatar in a 48 dp target: the account in use (its shape, service colour and
                    // letter); with none, the mock's (profile 0 = Cookie6Sided).
                    HeaderAccountAvatar(profile: model.headerProfile,
                                        shape: model.headerProfileShape,
                                        fallback: BackdropColors(model.playback.album.palette).accent.mix(with: scheme.primary, by: 0.5),
                                        onFallback: scheme.onPrimary, ring: scheme.surfaceContainer,
                                        needsReconnect: model.activeNeedsReconnect, error: scheme.error)
                        // Up there as the card while it is open: steps aside in the same frame.
                        .opacity(AccountSwitcher.shared.shown ? 0 : 1)
                }
                .buttonStyle(.plain).pointerHighlight()
                .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: {
                    accountFrameBox.rect = $0
                    #if DEBUG
                    Self.liveAccountFrame = $0
                    #endif
                }
                .accessibilityLabel("Account")
                .accessibilityValue(model.headerAccountValue)
                // Hold and slide onto another account (Android #162).
                .accountQuickSwitch(accounts: model.quickSwitchAccounts, shapes: model.profiles.avatarShapes) { model.quickSwitch(to: $0) }
            }
            .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minX } action: { x in
                if abs(bubble.freeEnd - x) > 0.5 { bubble.freeEnd = x }
            }
        }
        .frame(minHeight: 48)
        .padding(.top, 12)
        // Out of edit mode the header's own holds (Glass Lab, the account switch) win over entering edit.
        .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(HomeEditController.feedSpace)) } action: {
            edit.reportExcluded(HomeEditController.normalOnly + "header", frame: $0)
        }
    }

    // MARK: Activities (bento, phone preset L)

    /// The bento at [preset] (Android activityCodeRows): the hero, then rows of cards and a strip,
    /// as many as the preset seats and the history fills.
    private func activities(_ a: [ActivityEntry], preset: HomeRowPreset, _ cell: HomeCell) -> some View {
        let gap = Tokens.home.ACTIVITY_ROW_GAP.cg
        let hasHero = a[0].entity != .artist
        // A tablet-wide feed: the unit grid (more cards per row, the same card sizes; Android N ≥ 3).
        let rows = cell.density.isTablet
            ? HomeDensity.activityGrid(units: cell.density.units, hasHero: hasHero, supportingCount: hasHero ? a.count - 1 : a.count,
                                       preset: preset)
            : activityStops(a).stops.stopPayload(for: preset)
        let supporting = hasHero ? Array(a.dropFirst()) : a
        return VStack(alignment: .leading, spacing: gap) {
            HomeSectionTitle(String(localized: "Activities")).padding(.bottom, 6)
            ForEach(Array(rows.enumerated()), id: \.offset) { rowIndex, row in
                switch row.shape {
                case .hero:
                    HeroCard(entry: a[0])
                case .strip:
                    if let e = supporting.entry(at: row.slots[0].entryIndex) { StripCard(entry: e) }
                case .cards:
                    let usable = max(0, cell.width - gap * CGFloat(row.slots.count - 1))
                    let total = CGFloat(row.slots.reduce(0) { $0 + $1.weight })
                    HStack(spacing: gap) {
                        ForEach(Array(row.slots.enumerated()), id: \.offset) { slotIndex, slot in
                            let width = cell.width > 0 ? usable * CGFloat(slot.weight) / total : nil
                            Group {
                                if slot.kind == .hero {
                                    HeroCard(entry: a[0], tile: "act-hero-\(rowIndex)-\(slotIndex)").frame(maxHeight: .infinity)
                                } else if let e = supporting.entry(at: slot.entryIndex) {
                                    let tile = "act-\(rowIndex)-\(slotIndex)"
                                    if slot.kind == .small { SmallCard(entry: e, tile: tile) } else { WideCard(entry: e, tile: tile) }
                                } else {
                                    // An entry past the supply: a spacer of the same weight.
                                    Color.clear
                                }
                            }
                            .frame(width: width)
                        }
                    }
                    // A grid row holding the hero is the hero's height; the cards beside it stretch.
                    .frame(height: row.slots.contains { $0.kind == .hero } ? 132 : Tokens.home.ACTIVITY_ROW_HEIGHT.cg)
                }
            }
        }
    }

    /// The Activities ladder for [a] (hero found as Android's: the first album or playlist).
    private func activityStops(_ a: [ActivityEntry]) -> (hasHero: Bool, stops: [HomeRowStop<[ActivityCodeRow]>]) {
        let hasHero = !a.isEmpty && a[0].entity != .artist
        return (hasHero, HomeRowPresets.activityLadder(hasHero: hasHero, supportingCount: hasHero ? a.count - 1 : a.count))
    }

    /// [section]'s resize handle: its stops on this screen and the one it stands at; nil when the
    /// section takes no presets or the supply leaves a single stop.
    private func rowsHandle(_ s: HomeSection, _ feed: HomeFeed, _ cell: HomeCell) -> HomeRowsHandle? {
        guard s.supportsRows, hasContent(s, feed) else { return nil }
        let current = edit.rowsOf(s)
        switch s {
        case .activities:
            let stops = activityStops(feed.activities).stops
            return HomeRowsHandle(stops: stops.map { ($0.rowCount, $0.presetFrom(current)) }, index: stops.stopIndex(of: current))
        case .jumpBackIn where cell.density.isTablet && !(feed.jumpBackIn.isEmpty && feed.signals.isEmpty):
            let stops = tabletJbiStops(feed, cell)
            return HomeRowsHandle(stops: stops.map { ($0.rowCount, $0.presetFrom(current)) }, index: stops.stopIndex(of: current))
        case .jumpBackIn where feed.layout == .server:
            let stops = jbiStops(feed)
            return HomeRowsHandle(stops: stops.map { ($0.rowCount, $0.presetFrom(current)) }, index: stops.stopIndex(of: current))
        default: return nil
        }
    }

    // MARK: Jump Back In (3 columns, two 1×2 signal cards)

    @ViewBuilder
    private func jumpBackIn(_ feed: HomeFeed, preset: HomeRowPreset, _ cell: HomeCell) -> some View {
        if cell.density.isTablet, !feed.jumpBackIn.isEmpty || !feed.signals.isEmpty {
            tabletJumpBackIn(feed, preset: preset, cell)
        } else if feed.layout == .mock {
            mockJumpBackIn(feed.jumpBackIn.compactMap(\.album), cell)
        } else {
            serverJumpBackIn(feed, preset: preset, cell)
        }
    }

    /// The tablet shelf's cards in ranking order: the signal cards, then the covers.
    private func tabletJbiCards(_ feed: HomeFeed) -> [JBICard] {
        var covers = feed.jumpBackIn
        #if DEBUG
        // QA aid: `-jbiCovers N` trims the shelf's covers (a small library).
        if UserDefaults.standard.object(forKey: "jbiCovers") != nil {
            covers = Array(covers.prefix(max(0, UserDefaults.standard.integer(forKey: "jbiCovers"))))
        }
        #endif
        return feed.signals.map(JBICard.signal) + covers.map(JBICard.cover)
    }

    /// The tablet ladder of [feed] on this width's cover columns (Android jbiRowLadder).
    private func tabletJbiStops(_ feed: HomeFeed, _ cell: HomeCell) -> [HomeRowStop<JbiPresetLayout<JBICard>>] {
        jbiTabletLadder(cards: tabletJbiCards(feed), columns: cell.density.coverColumns)
    }

    /// Jump Back In on a tablet-wide feed (Android HomeJbiTemplate): phone-sized covers in `coverColumns`
    /// lanes, each lane starting 0 / ¼ / ½ row below its neighbour; a signal card stands (1 column × 2 rows,
    /// cover over its copy) or lies (2 columns, cover beside its copy) as the seeded template says, and a
    /// lying card's right neighbour drops half a row. A shelf too short for any template is a plain column
    /// grid. The preset picks the rows (S = L−2 … XL = L+1).
    private func tabletJumpBackIn(_ feed: HomeFeed, preset: HomeRowPreset, _ cell: HomeCell) -> some View {
        let gap = Tokens.home.JBI_COLUMN_GAP.cg
        let rowGap = Tokens.home.JBI_ROW_GAP.cg
        let cols = cell.density.coverColumns
        let (colW, cover) = cell.density.jbiColumn(gap: gap)
        let composition = tabletJbiStops(feed, cell).stopPayload(for: preset)
        let pitch = cover + 50 + rowGap
        let wideWidth = colW * 2 + gap

        func jbiCell(_ card: JBICard, standing: Bool = false, wide: Bool = false) -> some View {
            Group {
                switch card {
                case let .signal(signal):
                    SignalCard(signal: signal, cover: cover, standing: standing)
                        .frame(width: wide ? wideWidth : colW, alignment: .leading)
                case let .cover(item):
                    JBICell(item: item, marks: feed.memoryMarks, size: cover)
                        .frame(width: colW, alignment: .leading)
                }
            }
        }

        return VStack(alignment: .leading, spacing: rowGap) {
            HomeSectionTitle(String(localized: "Jump Back In"))
            switch composition {
            case let .template(layout):
                let t = layout.template
                // As tall as the lowest thing placed: a short supply leaves no empty band under the shelf.
                let height = (t.pieces.map { CGFloat(t.top(of: $0)) + CGFloat($0.kind.rowSpan) }.max() ?? 1) * pitch - rowGap
                ZStack(alignment: .topLeading) {
                    ForEach(layout.cells, id: \.card.stableId) { c in
                        jbiCell(c.card, standing: c.piece.kind == .tallSignal, wide: c.piece.kind == .wideSignal)
                            .offset(x: CGFloat(c.piece.column) * (colW + gap), y: CGFloat(t.top(of: c.piece)) * pitch)
                            .transition(.jbiRemoval)
                    }
                }
                .frame(width: cell.density.content, height: height, alignment: .topLeading)
                // A hidden card folds away and the next one steps up on a spring.
                .animation(Yoin.spatial, value: layout.cells.map { "\($0.card.stableId)@\($0.piece.column),\($0.piece.row)" })
            case let .packed(rows):
                VStack(alignment: .leading, spacing: rowGap) {
                    ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                        HStack(alignment: .top, spacing: gap) {
                            ForEach(row, id: \.stableId) { card in jbiCell(card, wide: card.expanded).transition(.jbiRemoval) }
                        }
                    }
                }
                .frame(width: cell.density.content, alignment: .leading)
                .animation(Yoin.spatial, value: rows.map { $0.map(\.stableId) })
            }
        }
    }

    /// One Jump Back In row of a server's shelf.
    private enum JBIRow: Hashable {
        /// A 1×2 then a cover, or a cover then a 1×2 (the mock's two rows).
        case signal(JBISignal, JBIItem?, leading: Bool)
        case covers([JBIItem])
    }

    /// The shelf's cells (a 1×2 takes two) at [preset]: 2 / 3 / 4 / 6 rows of three. The signal
    /// cards take the first rows (the rated album's, then the noted track's), as many as the
    /// preset's size lets (Android jbiSignalLimit), then plain covers three to a row.
    private func serverRows(_ feed: HomeFeed, preset: HomeRowPreset) -> [JBIRow] {
        var covers = feed.jumpBackIn[...]
        var rows: [JBIRow] = []
        let signals = HomeRowPresets.jbiSignals(preset, available: feed.signals.count)
        for (i, s) in feed.signals.prefix(signals).enumerated() {
            rows.append(.signal(s, covers.popFirst(), leading: i % 2 == 0))
        }
        while !covers.isEmpty && rows.count < HomeRowPresets.jbiRows(preset) {
            let n = min(3, covers.count)
            rows.append(.covers(Array(covers.prefix(n))))
            covers.removeFirst(n)
        }
        return rows
    }

    private func jbiStops(_ feed: HomeFeed) -> [HomeRowStop<[JBIRow]>] {
        homeRowLadder { preset in
            let rows = serverRows(feed, preset: preset)
            return (rows, rows.count)
        }
    }

    /// A server's shelf: the history's 1×2s, then plain cells, three to a row;
    /// covers wear their memory marks.
    private func serverJumpBackIn(_ feed: HomeFeed, preset: HomeRowPreset, _ cell: HomeCell) -> some View {
        let colGap = Tokens.home.JBI_COLUMN_GAP.cg
        let col = (cell.width - 2 * colGap) / 3
        let pairUnit = (cell.width - colGap) / 3
        let rows = jbiStops(feed).stopPayload(for: preset)
        return VStack(alignment: .leading, spacing: Tokens.home.JBI_ROW_GAP.cg) {
            HomeSectionTitle(String(localized: "Jump Back In"))
            ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                HStack(alignment: .top, spacing: colGap) {
                    switch row {
                    case let .signal(signal, cover, leading):
                        if !leading, let cover {
                            JBICell(item: cover, marks: feed.memoryMarks)
                                .frame(width: pairUnit, alignment: .leading).transition(.jbiRemoval)
                        }
                        SignalCard(signal: signal).frame(width: pairUnit * 2, alignment: .leading).transition(.jbiRemoval)
                        if leading, let cover {
                            JBICell(item: cover, marks: feed.memoryMarks)
                                .frame(width: pairUnit, alignment: .leading).transition(.jbiRemoval)
                        }
                    case let .covers(items):
                        ForEach(items, id: \.stableId) { item in
                            JBICell(item: item, marks: feed.memoryMarks)
                                .frame(width: col, alignment: .leading).transition(.jbiRemoval)
                        }
                    }
                }
            }
        }
        .animation(Yoin.spatial, value: feed.signals.map(\.hideKey) + feed.jumpBackIn.map(\.stableId))
    }

    private func mockJumpBackIn(_ a: [Album], _ cell: HomeCell) -> some View {
        // Compose Row weights (HomeWidgetGrid.kt phone path): each row splits
        // what its own 12 dp gaps leave, so a 1×2 row (one gap) gets
        // (C − 12) × 2/3 + (C − 12)/3 and a three-cover row (C − 24)/3 each.
        let colGap = Tokens.home.JBI_COLUMN_GAP.cg
        let col = (cell.width - 2 * colGap) / 3
        let pairUnit = (cell.width - colGap) / 3
        return VStack(alignment: .leading, spacing: Tokens.home.JBI_ROW_GAP.cg) {
            HomeSectionTitle(String(localized: "Jump Back In"))
            VStack(alignment: .leading, spacing: Tokens.home.JBI_ROW_GAP.cg) {
                HStack(alignment: .top, spacing: colGap) {
                    SignalCard(signal: Self.mockSignal(a[0], .ratedAlbum)).frame(width: pairUnit * 2, alignment: .leading)
                    JBICell(album: a[1], mark: .solid).frame(width: pairUnit, alignment: .leading)
                }
                HStack(alignment: .top, spacing: colGap) {
                    JBICell(album: a[2], mark: nil).frame(width: pairUnit, alignment: .leading)
                    SignalCard(signal: Self.mockSignal(a[5], .notedTrack)).frame(width: pairUnit * 2, alignment: .leading)
                }
                ForEach(0..<2, id: \.self) { row in
                    HStack(alignment: .top, spacing: colGap) {
                        ForEach(0..<3, id: \.self) { i in
                            let idx = 3 + row * 3 + i
                            JBICell(album: a[idx], mark: idx == 4 ? .outline : idx == 7 ? .dashed : nil)
                                .frame(width: col, alignment: .leading)
                        }
                    }
                }
            }
        }
    }

    /// The screenshots' hand-set 1×2 copy.
    private static func mockSignal(_ album: Album, _ kind: JBISignal.Kind) -> JBISignal {
        kind == .ratedAlbum
            ? JBISignal(kind: kind, album: album, title: album.title, subtitle: album.artist,
                        score: HomeHistory.scoreText(album.rating), basis: "Oct 28",
                        comment: "A field that stays bright after dark")
            : JBISignal(kind: kind, album: album, title: album.tracks[0].title, subtitle: album.artist,
                        score: "8.0", basis: "Nov 1", comment: "The bridge at 2:10 sounds like summer ending")
    }

    // MARK: Recently Added (2×2 track grid, then album cards)

    private func recentlyAdded(_ feed: HomeFeed, _ cell: HomeCell) -> some View {
        let tiles = feed.recentTracks
        // Tablet: 3 or 4 track columns (only as many as fill two rows), whole 166-wide cells.
        let trackCols = cell.density.isTablet ? min(cell.density.recentTrackColumns, max(2, (min(tiles.count, 8) + 1) / 2)) : 2
        let gridWidth = cell.density.isTablet ? cell.density.recentGridWidth(columns: trackCols)
                                         : min(340, max(226.8, (cell.width - 14) * 2.6 / 3.6))
        let tileGap = Tokens.home.RECENTLY_ADDED_TILE_GAP.cg
        return VStack(alignment: .leading, spacing: 12) {
            HomeSectionTitle(String(localized: "Recently Added"))
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 14) {
                    if !tiles.isEmpty {
                        VStack(alignment: .leading, spacing: 14) {
                            ForEach(Array(stride(from: 0, to: min(tiles.count, trackCols * 2), by: trackCols)), id: \.self) { r in
                                HStack(spacing: tileGap) {
                                    ForEach(r..<min(r + trackCols, tiles.count), id: \.self) { i in
                                        recentTrackButton(tiles, index: i, width: (gridWidth - tileGap * CGFloat(trackCols - 1)) / CGFloat(trackCols))
                                    }
                                }
                            }
                        }
                        .frame(width: gridWidth, alignment: .topLeading)
                    }
                    ForEach(Array(feed.recentAlbums.enumerated()), id: \.offset) { i, album in
                        AlbumMini(album: album, mark: feed.memoryMarks[album.id.rawId], tile: "recent-added-\(i)")
                    }
                }
                .padding(.horizontal, cell.density.margin)
            }
            .scrollIndicators(.hidden)
            .padding(.horizontal, -cell.density.margin)
        }
    }

    @ViewBuilder
    private func recentTrackButton(_ tiles: [PlaylistEntry], index i: Int, width: CGFloat?, cover: CGFloat? = nil) -> some View {
        let entry = tiles[i]
        let isEditing = edit.isEditing
        Button { homeTap(edit) { model.play(tiles, startAt: i) } } label: {
            TrackTile(album: entry.album, track: entry.track, cover: cover ?? Tokens.home.RECENTLY_ADDED_TRACK_COVER.cg)
                .frame(width: width, alignment: .leading)
                .frame(maxWidth: width == nil ? .infinity : nil, maxHeight: width == nil ? .infinity : nil, alignment: .leading)
                .contentShape(.rect)
                .onSecondaryClick {
                    if !isEditing {
                        PlaylistActions.shared.openMenu(entry, context: .library)
                    }
                }
        }
        .buttonStyle(PressScale())
        .pointerHighlight()
        .yoinDraggable { YoinDrag.song(entry, model: model) }
    }

    // MARK: Recently Played, Your Playlists (Android AlbumShelfSection, YourPlaylistsSection)

    /// The source's recent albums: Recently Added's album cards, full bleed.
    private func recentlyPlayed(_ feed: HomeFeed, _ cell: HomeCell) -> some View {
        shelf(HomeSection.recentlyPlayed.title, cell) {
            ForEach(feed.recentlyPlayed) { album in
                AlbumMini(album: album, mark: feed.memoryMarks[album.id.rawId], tile: "recent-played")
            }
        }
    }

    /// The library's playlists: the same card on the playlist shape, its song count under the name.
    private func yourPlaylists(_ playlists: [LibraryItem], _ cell: HomeCell) -> some View {
        shelf(HomeSection.yourPlaylists.title, cell) {
            ForEach(playlists) { PlaylistMini(item: $0) }
        }
    }

    /// Personalized mixes made by Spotify (App Remote) or Apple Music (`/v1/me/recommendations`).
    private func madeForYou(_ items: [LibraryItem], _ cell: HomeCell) -> some View {
        shelf(HomeSection.madeForYou.title, cell) {
            ForEach(items) { PlaylistMini(item: $0) }
        }
    }

    private func shelf<Content: View>(_ title: String, _ cell: HomeCell, @ViewBuilder _ content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HomeSectionTitle(title)
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 14) { content() }
                    .padding(.horizontal, cell.density.margin)
            }
            .scrollIndicators(.hidden)
            .padding(.horizontal, -cell.density.margin)
        }
    }

    // MARK: Rediscover (peeking shelf)

    private func rediscover(_ cards: [RediscoverEntry], _ cell: HomeCell) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HomeSectionTitle(String(localized: "Rediscover"))
            ScrollView(.horizontal) {
                // A smaller song card sits on the album cards' centre line.
                LazyHStack(alignment: .center, spacing: Tokens.home.REDISCOVER_GAP.cg) {
                    ForEach(Array(cards.enumerated()), id: \.offset) { _, c in
                        Group {
                            if let song = c.song {
                                RediscoverSongCard(entry: song, away: c.away, score: c.score, snippet: c.noteSnippet)
                            } else {
                                RediscoverCard(album: c.album, reason: c.reason, away: c.away, score: c.score,
                                               footnote: (c.footnoteDate, c.footnotePlays))
                            }
                        }
                        .frame(width: cell.width * 0.86)
                    }
                }
                .frame(minHeight: cards.contains { $0.song == nil } ? Tokens.home.REDISCOVER_CARD_HEIGHT.cg : nil)
                .padding(.horizontal, cell.density.margin)
            }
            .scrollIndicators(.hidden)
            .padding(.horizontal, -cell.density.margin)
        }
    }
}

/// Home with no account (a skipped sign-in, the last account removed, Apple
/// Music's access gone): one line and the way to Settings.
private struct HomeConnectPrompt: View {
    var scheme: CoverScheme
    /// An account is chosen but can't be read (its sign-in is gone, or
    /// Apple Music access is off): Settings has its card.
    var hasAccount = false
    var action: () -> Void

    var body: some View {
        VStack(spacing: 16) {
            Text(hasAccount ? String(localized: "Sign in again") : String(localized: "No account connected"))
                .homeType(Tokens.type.titleMedium, .semibold)
                .foregroundStyle(scheme.onSurfaceVariant)
            Button(action: action) {
                Text(hasAccount ? String(localized: "Open Settings") : String(localized: "Connect an account"))
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .padding(.horizontal, 20)
                    .frame(minHeight: 40)
                    .background(scheme.secondaryContainer, in: .capsule)
                    .contentShape(.capsule)
            }
            .buttonStyle(PressScale())
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 48)
    }
}

// MARK: - Scheme plumbing

/// A card's tap, unless edit mode has it (the long-press that entered edit
/// lands its release on the card under it).
@MainActor func homeTap(_ edit: HomeEditController?, _ action: () -> Void) {
    if edit?.swallowsTap == true { return }
    action()
}

private struct HomeSchemeKey: EnvironmentKey {
    static let defaultValue: CoverScheme? = nil
}

extension EnvironmentValues {
    /// The feed's page margin (HomeDensity): shelves bleed by it to the container's edge.
    @Entry var homeMargin: CGFloat = 16

    var homeScheme: CoverScheme? {
        get { self[HomeSchemeKey.self] }
        set { self[HomeSchemeKey.self] = newValue }
    }
}

/// Android card wash: container = lerp(surfaceContainerLow, backdrop base, 0.30).
func cardWash(_ scheme: CoverScheme, _ palette: CoverPalette) -> Color {
    scheme.surfaceContainerLow.mix(with: BackdropColors(palette).base, by: Tokens.home.CARD_WASH_FRACTION, in: .perceptual)
}

/// Android's cover-tone accent (ActivityCardColors.ink, the JBI score rule):
/// the palette base reads on a light surface but sinks into a dark one, so
/// dark mode takes the brighter accent.
func cardInk(_ palette: CoverPalette, dark: Bool) -> Color {
    let b = BackdropColors(palette)
    return dark ? b.accent : b.base
}

// MARK: - Type (helpers in Theme/TypeRoles.swift)

/// Section title: titleLarge SemiBold at 18 sp (line height 28).
struct HomeSectionTitle: View {
    @Environment(\.homeScheme) private var scheme
    @Environment(\.homeGridCell) private var gridCell
    var text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        Text(text)
            .homeType(Tokens.type.titleLarge, .semibold, size: 18)
            .foregroundStyle(scheme?.onSurface ?? Yoin.ink)
            .lineLimit(1)
            // Two columns: every title on the centre line of the same 40 pt row, so a row's two halves line up.
            .frame(minHeight: gridCell != nil ? HomeGrid.titleRow : nil, alignment: .leading)
    }
}

/// Android MetaLine (component/MetaLine.kt): groups 12 dp apart, never joined
/// by a glyph. A Stat is its number in Medium (tabular) + 4 dp + its unit in
/// Normal at 60 %; a Plain group takes the line's own style.
private struct MetaLine: View {
    var groups: [(String, String?)]
    var style: YoinTokens.TypographyStyle = Tokens.type.labelSmall
    var color: Color
    var body: some View {
        // Groups on one baseline, not centred (Android MetaLine 2026-11-24: a digits-only group sat above a
        // Chinese one, whose CJK fallback font has a taller line).
        HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.GROUP_GAP.cg) {
            ForEach(Array(groups.enumerated()), id: \.offset) { _, g in
                if let unit = g.1 {
                    HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.INNER_GAP.cg) {
                        Text(g.0).homeType(style, .medium, digits: true)
                        Text(unit).homeType(style, .regular).opacity(Tokens.metaLine.MUTED_ALPHA)
                    }
                } else {
                    Text(g.0).homeType(style)
                }
            }
        }
        .foregroundStyle(color)
        .lineLimit(1)
    }
}

// MARK: - Activities cards

private struct HeroCard: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    @Environment(\.zoomNamespace) private var zoomNS
    var entry: ActivityEntry
    var tile: String = "act-hero"
    private var album: Album { entry.album }
    private var timeAgo: String { entry.eyebrow }

    /// [year] [N songs] [M min]; the mock keeps its hand-set 48 min.
    private var heroMeta: [(String, String?)] {
        var g: [(String, String?)] = []
        if album.year > 0 { g.append(("\(album.year)", nil)) }
        g.append(("\(album.trackCount)", String(localized: "songs")))
        let mins = album.id.provider == "mock" ? 48 : album.totalSec / 60
        if mins > 0 { g.append(("\(mins)", String(localized: "min"))) }
        return g
    }

    var body: some View {
        let s = scheme!
        let muted = s.onSurfaceVariant
        SecondaryEntityButton(
            target: .album(album),
            onOpen: { model.open(album, tile: tile) },
            onSecondaryIntercept: { edit?.isEditing == true },
            onPrimaryTap: { homeTap(edit) { model.openActivity(entry, tile: tile) } }
        ) {
            HStack(spacing: 14) {
                EntityBackdrop(entity: entry.backdrop, palette: album.palette, seed: album.seed, size: 104, stroke: s.primary)
                    .zoomSource(album.id, entry.entity == .album ? zoomNS : nil, tile: tile)
                VStack(alignment: .leading, spacing: 3) {
                    Text(timeAgo).homeType(Tokens.type.labelSmall).foregroundStyle(muted)
                    Text(album.title).homeType(Tokens.type.titleLarge, .semibold).foregroundStyle(s.onSurface)
                    Text(entry.kindLine).homeType(Tokens.type.bodySmall).foregroundStyle(muted)
                    MetaLine(groups: heroMeta, color: muted)
                }
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(14)
            .homeGlassCard(album.palette, scheme: s, shape: RoundedRectangle(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
        }
        .buttonStyle(PressScale())
    }
}

private struct SmallCard: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    var entry: ActivityEntry
    var tile: String
    private var album: Album { entry.album }
    @Environment(\.zoomNamespace) private var zoomNS

    var body: some View {
        let s = scheme!
        SecondaryEntityButton(
            target: .album(album),
            onOpen: { model.open(album, tile: tile) },
            onSecondaryIntercept: { edit?.isEditing == true },
            onPrimaryTap: { homeTap(edit) { model.openActivity(entry, tile: tile) } }
        ) {
            VStack(alignment: .leading, spacing: 4) {
                HStack(alignment: .center, spacing: 10) {
                    EntityBackdrop(entity: entry.backdrop, palette: album.palette, seed: album.seed, size: 52, stroke: s.primary)
                        .zoomSource(album.id, entry.entity == .album ? zoomNS : nil, tile: tile)
                    VStack(alignment: .leading, spacing: 0) {
                        // Too narrow for "Album • Artist": the kind alone (the title names the rest).
                        Text(entry.typeLabel).homeType(Tokens.type.labelSmall)
                        Text(entry.eyebrow).homeType(Tokens.type.labelSmall)
                    }
                    .foregroundStyle(s.onSurfaceVariant)
                    .lineLimit(1)
                }
                Spacer(minLength: 0)
                // titleSmall SemiBold, leading tightened to 17 so two lines read as one block.
                Text(album.title)
                    .homeType(Tokens.type.titleSmall, .semibold, lineHeight: 17)
                    .foregroundStyle(s.onSurface)
                    .lineLimit(2)
            }
            .padding(10)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
            .homeGlassCard(album.palette, scheme: s, shape: RoundedRectangle(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
        }
        .buttonStyle(PressScale())
    }
}

private struct WideCard: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    @Environment(\.zoomNamespace) private var zoomNS
    var entry: ActivityEntry
    var tile: String
    private var album: Album { entry.album }
    private var timeAgo: String { entry.eyebrow }

    var body: some View {
        let s = scheme!
        SecondaryEntityButton(
            target: .album(album),
            onOpen: { model.open(album, tile: tile) },
            onSecondaryIntercept: { edit?.isEditing == true },
            onPrimaryTap: { homeTap(edit) { model.openActivity(entry, tile: tile) } }
        ) {
            HStack(spacing: 12) {
                EntityBackdrop(entity: entry.backdrop, palette: album.palette, seed: album.seed, size: 88, stroke: s.primary)
                    .zoomSource(album.id, entry.entity == .album ? zoomNS : nil, tile: tile)
                VStack(alignment: .leading, spacing: 2) {
                    Text(timeAgo).homeType(Tokens.type.labelSmall).foregroundStyle(s.onSurfaceVariant)
                    Text(album.title).homeType(Tokens.type.titleMedium, .semibold).foregroundStyle(s.onSurface)
                    Text(entry.kindLine).homeType(Tokens.type.bodySmall).foregroundStyle(s.onSurfaceVariant)
                }
                .lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(12)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .homeGlassCard(album.palette, scheme: s, shape: RoundedRectangle(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
        }
        .buttonStyle(PressScale())
    }
}

private struct StripCard: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    var entry: ActivityEntry
    private var album: Album { entry.album }
    private var timeAgo: String { entry.eyebrow }

    var body: some View {
        let s = scheme!
        SecondaryEntityButton(
            target: .album(album),
            onOpen: { model.open(album) },
            onSecondaryIntercept: { edit?.isEditing == true },
            onPrimaryTap: { homeTap(edit) { model.openActivity(entry) } }
        ) {
            HStack(spacing: 10) {
                HStack(spacing: 12) {
                    Text(album.title).homeType(Tokens.type.bodyMedium, .semibold).foregroundStyle(s.onSurface)
                    Text(entry.kindLine).homeType(Tokens.type.bodyMedium).foregroundStyle(s.onSurface.opacity(0.6))
                }
                Spacer(minLength: 0)
                Text(timeAgo).homeType(Tokens.type.labelSmall).foregroundStyle(s.onSurfaceVariant)
            }
            .lineLimit(1)
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .homeGlassCard(album.palette, scheme: s, shape: Capsule())
        }
        .buttonStyle(PressScale())
    }
}

// MARK: - Jump Back In cells

/// Memory mark on a plain album cover: 16 dp disc + 12 dp Cookie12Sided.
private typealias MemoryMark = AlbumMemoryMark

/// A card of the tablet shelf, seated on Android's template: a signal (rating / note) card or a cover.
enum JBICard: JbiCard {
    case signal(JBISignal)
    case cover(JBIItem)

    var stableId: String {
        switch self {
        case let .signal(s): "signal:\(s.kind == .ratedAlbum ? "rated" : "noted"):\(s.album.id.provider):\(s.album.id.rawId)"
        case let .cover(item): item.stableId
        }
    }

    var expanded: Bool {
        if case .signal = self { true } else { false }
    }
}

/// One Jump Back In cover: an album (opens it), a song (plays it, as Android's PlaySong card) or a playlist
/// (opens it). The subtitle carries the kind, since the shelf mixes them.
private struct JBICell: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    @Environment(\.zoomNamespace) private var zoomNS
    var item: JBIItem
    /// Raw album id → memory mark; only an album's own cover wears one.
    var marks: [String: AlbumMemoryMark] = [:]
    /// The cover's size: the phone's, or a tablet column's (HomeDensity.jbiColumn).
    var size: CGFloat = Tokens.home.JBI_COVER.cg
    var tile: String = "jbi"
    @Environment(\.colorScheme) private var colorScheme

    init(item: JBIItem, marks: [String: AlbumMemoryMark] = [:], size: CGFloat = Tokens.home.JBI_COVER.cg,
         tile: String = "jbi") {
        self.item = item
        self.marks = marks
        self.size = size
        self.tile = tile
    }

    /// The mock shelf's album cover with its hand-set mark.
    init(album: Album, mark: AlbumMemoryMark?) {
        self.init(item: .album(album), marks: mark.map { [album.id.rawId: $0] } ?? [:])
    }

    @State private var hideOpen = false

    var body: some View {
        content.jbiHideMenu(key: item.hideKey, open: $hideOpen)
        #if DEBUG
            // QA aid: `-jbiHideDemo menu` opens the first album's "not now" menu, `-jbiHideDemo hide` hides it.
            .task {
                guard case .album = item, let mode = UserDefaults.standard.string(forKey: "jbiHideDemo"),
                      Self.claimDemo(item.stableId) else { return }
                try? await Task.sleep(for: .seconds(mode == "menu" ? 5 : 5))
                if mode == "menu" { hideOpen = true } else {
                    withAnimation(Yoin.spatial) { model.store.hideJbi(key: item.hideKey, span: .threeDays) }
                }
            }
        #endif
    }
    #if DEBUG
    @MainActor private static var demoId: String? = nil
    @MainActor private static func claimDemo(_ id: String) -> Bool {
        if demoId == nil { demoId = id }
        return demoId == id
    }
    #endif

    /// A tap: edit mode opens the "not now" menu (Android HomeJbiHidden), otherwise the card's own action.
    private func jbiTap(_ action: () -> Void) {
        jbiCardTap(edit, open: $hideOpen, action)
    }

    @ViewBuilder
    private var content: some View {
        switch item {
        case let .album(album):
            let mark = marks[album.id.rawId]
            let s = scheme!
            SecondaryEntityButton(
                target: .album(album),
                onOpen: { model.open(album, tile: tile) },
                onSecondaryIntercept: {
                    if edit?.isEditing == true { hideOpen = true; return true }
                    return false
                },
                onPrimaryTap: { jbiTap { model.open(album, tile: tile) } }
            ) {
                AlbumItem(album: album, size: size, subtitle: album.kindLine) {
                    // albumMemoryMarkInk: palette base, accent in dark mode.
                    if let mark { MemoryMarkView(mark: mark, ink: cardInk(album.palette, dark: colorScheme == .dark), bg: s.background) }
                }
                .zoomSource(album.id, zoomNS, tile: tile)
            }
            .buttonStyle(PressScale())
            // Dragged onto the queue or a playlist, as Library's cells are.
            .yoinDraggable { YoinDrag.album(album, model: model) }
        case let .track(entry):
            Button { jbiTap { model.play([entry]) } } label: {
                plainCover(entity: .song, palette: entry.album.palette, seed: entry.album.seed, title: entry.track.title,
                           subtitle: KindLine.make(String(localized: "Track"), entry.track.artist ?? entry.album.artist))
                    .onSecondaryClick {
                        if edit?.isEditing == true {
                            hideOpen = true
                        } else {
                            PlaylistActions.shared.openMenu(entry, context: .library)
                        }
                    }
            }
            .buttonStyle(PressScale())
            .yoinDraggable { YoinDrag.song(entry, model: model) }
        case let .playlist(playlist):
            SecondaryEntityButton(
                target: .playlist(playlist),
                onOpen: { model.openPlaylist(playlist.id.rawId) },
                onSecondaryIntercept: {
                    if edit?.isEditing == true { hideOpen = true; return true }
                    return false
                },
                onPrimaryTap: { jbiTap { model.openPlaylist(playlist.id.rawId) } }
            ) {
                plainCover(entity: .playlist, palette: playlist.palette, seed: playlist.id.rawId.count, title: playlist.title,
                           subtitle: KindLine.make(String(localized: "Playlist"), playlist.owner ?? ""))
            }
            .buttonStyle(PressScale())
            .yoinDraggable { YoinDrag.playlist(playlist, model: model) }
        }
    }

    /// A song's or playlist's cover and caption, set like an album's (JBI 1×1: 5 gap, title 16/22, bodySmall).
    private func plainCover(entity: EntityBackdrop.Entity, palette: CoverPalette, seed: Int, title: String,
                            subtitle: String) -> some View {
        let s = scheme!
        return VStack(alignment: .leading, spacing: 5) {
            EntityBackdrop(entity: entity, palette: palette, seed: seed, size: size, stroke: s.primary)
            VStack(alignment: .leading, spacing: 0) {
                Text(title)
                    .font(YoinFont.font(size: 16, YoinFont.Axes(weight: 600, round: 100)))
                    .homeLine(16, 22)
                    .foregroundStyle(s.onSurface)
                Text(subtitle)
                    .homeType(Tokens.type.bodySmall)
                    .foregroundStyle(s.onSurfaceVariant)
            }
            .lineLimit(1)
        }
        .frame(width: size, alignment: .leading)
    }
}

/// Memory mark: 16 dp disc + 12 dp Cookie12Sided, on the cover's top-trailing corner (also Search's tiles).
struct MemoryMarkView: View {
    var mark: AlbumMemoryMark
    var ink: Color
    var bg: Color

    var body: some View {
        let m = mark
        return ZStack {
            Circle().fill(bg).frame(width: 16, height: 16)
            switch m {
            case .solid: CookieShape(lobes: 12, depth: 0.12).fill(ink).frame(width: 12, height: 12)
            case .outline: CookieShape(lobes: 12, depth: 0.12).stroke(ink, lineWidth: 1.25).frame(width: 11, height: 11)
            case .dashed:
                CookieShape(lobes: 12, depth: 0.12)
                    .stroke(ink.opacity(0.6), style: StrokeStyle(lineWidth: 1.25, dash: [2, 1.5]))
                    .frame(width: 11, height: 11)
            }
        }
        .padding(8)
    }
}

/// One album on Home: bare cover, then title (GSF SemiBold, ROND 100: iOS
/// decision) and artist, flush as one text cluster. Defaults are the JBI 1×1
/// (HomeWidgetGrid.kt WidgetCoverBlock / WidgetCoverCaption): 5 gap, title
/// 16/22, subtitle bodySmall 12/16.
struct AlbumItem<Mark: View>: View {
    @Environment(\.homeScheme) private var scheme
    var album: Album
    var size: CGFloat
    var titleSize: CGFloat = 16
    var titleLineHeight: CGFloat = 22
    var artistStyle: YoinTokens.TypographyStyle = Tokens.type.bodySmall
    var gap: CGFloat = 5
    /// Under the title: the artist, or a mixed list's "Album · Artist".
    var subtitle: String? = nil
    @ViewBuilder var mark: () -> Mark

    var body: some View {
        let s = scheme!
        VStack(alignment: .leading, spacing: gap) {
            let onCover = CoverMarks.onCover(provider: album.id.provider)
            EntityBackdrop(entity: .album, palette: album.palette, seed: album.seed, size: size, stroke: s.primary)
                .overlay(alignment: .topTrailing) { if onCover { mark() } }
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 2) {
                    AlbumVersionTitle(album: album, scheme: s, explicitSize: titleSize, plainTag: true) { name in
                        Text(name)
                            .font(YoinFont.font(size: titleSize, YoinFont.Axes(weight: 600, round: 100)))
                            .homeLine(titleSize, titleLineHeight)
                            .foregroundStyle(s.onSurface)
                    }
                    // A Spotify cover: the mark at the title's end instead (CoverMarks).
                    if !onCover {
                        Spacer(minLength: 0)
                        mark().padding(-8)
                    }
                }
                Text(subtitle ?? album.artist)
                    .homeType(artistStyle)
                    .foregroundStyle(s.onSurfaceVariant)
            }
            .lineLimit(1)
        }
        .frame(width: size, alignment: .leading)
    }
}

extension AlbumItem where Mark == EmptyView {
    init(album: Album, size: CGFloat, titleSize: CGFloat = 16, titleLineHeight: CGFloat = 22,
         artistStyle: YoinTokens.TypographyStyle = Tokens.type.bodySmall, gap: CGFloat = 5) {
        self.init(album: album, size: size, titleSize: titleSize, titleLineHeight: titleLineHeight,
                  artistStyle: artistStyle, gap: gap) { EmptyView() }
    }
}

/// A Jump Back In 1×2 (Figma Widget 1×2): the cover and its caption, then
/// the score over its basis and the words. A noted track plays its song.
private struct SignalCard: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    var signal: JBISignal
    /// The cover's size: the phone's, or a tablet column's.
    var cover: CGFloat = Tokens.home.JBI_COVER.cg
    /// A tablet's standing 1×2: the cover over its copy instead of beside it.
    var standing = false

    @Environment(\.colorScheme) private var colorScheme

    private var album: Album { signal.album }

    /// The cover and its caption (a tablet column's cover size, or the phone's).
    @ViewBuilder
    private func coverBlock(_ s: CoverScheme) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            EntityBackdrop(entity: .album, palette: album.palette, seed: album.seed, size: cover,
                           stroke: s.primary)
            VStack(alignment: .leading, spacing: 0) {
                Text(signal.title)
                    .font(YoinFont.font(size: 16, YoinFont.Axes(weight: 600, round: 100)))
                    .homeLine(16, 22)
                    .foregroundStyle(s.onSurface)
                Text(signal.kind == .ratedAlbum ? album.kindLine : signal.subtitle)
                    .homeType(Tokens.type.bodySmall).foregroundStyle(s.onSurfaceVariant)
            }
            .lineLimit(1)
            .frame(width: cover, alignment: .leading)
        }
    }

    /// The score over its basis, then the words.
    @ViewBuilder
    private func ratingColumn(_ s: CoverScheme, ink: Color) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            // Row(verticalAlignment = Bottom): the basis sits 3 dp off the score's line-box bottom.
            HStack(alignment: .bottom, spacing: 6) {
                Text(signal.score)
                    .homeType(Tokens.type.headlineSmall, .bold, digits: true)
                if let basis = signal.basis {
                    Text(basis)
                        .homeType(Tokens.type.labelSmall, digits: true)
                        .opacity(0.85)
                        .padding(.bottom, 3)
                }
            }
            .foregroundStyle(ink)
            if let comment = signal.comment {
                // A memory's title in the headline face; a note is body text.
                if signal.kind == .ratedAlbum {
                    Text(comment)
                        .homeType(Tokens.type.titleMedium, .semibold, size: 17, lineHeight: 24)
                        .foregroundStyle(s.onSurface)
                        .lineLimit(3)
                } else {
                    Text(comment)
                        .homeType(Tokens.type.bodyMedium)
                        .foregroundStyle(s.onSurface)
                        .lineLimit(3)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @State private var hideOpen = false

    var body: some View {
        content.jbiHideMenu(key: signal.hideKey, open: $hideOpen)
    }

    @ViewBuilder
    private var content: some View {
        let s = scheme!
        let ink = cardInk(album.palette, dark: colorScheme == .dark)
        Group {
            if let song = signal.song {
                Button {
                    jbiCardTap(edit, open: $hideOpen) { model.play([song]) }
                } label: {
                    signalLabel(s: s, ink: ink)
                        .onSecondaryClick {
                            if edit?.isEditing == true {
                                hideOpen = true
                            } else {
                                PlaylistActions.shared.openMenu(song, context: .library)
                            }
                        }
                }
            } else {
                SecondaryEntityButton(
                    target: .album(album),
                    onOpen: { model.open(album) },
                    onSecondaryIntercept: {
                        if edit?.isEditing == true { hideOpen = true; return true }
                        return false
                    },
                    onPrimaryTap: {
                        jbiCardTap(edit, open: $hideOpen) {
                            // A memory 1×2 opens Memories stopped on its album (Android onOpenMemoryFocus);
                            // a noted track plays its song.
                            if signal.kind == .ratedAlbum {
                                model.memories.open(focus: album.id.rawId)
                            } else {
                                model.open(album)
                            }
                        }
                    }
                ) {
                    signalLabel(s: s, ink: ink)
                }
            }
        }
        .buttonStyle(PressScale())
        // Dragged out as what a tap opens: the noted song, else the album.
        .yoinDraggable { signal.song.map { YoinDrag.song($0, model: model) } ?? YoinDrag.album(album, model: model) }
    }

    private func signalLabel(s: CoverScheme, ink: Color) -> some View {
        Group {
            if standing {
                // Standing (tablet 1×2): the cover block over its copy, one column wide.
                VStack(alignment: .leading, spacing: 10) {
                    coverBlock(s)
                    ratingColumn(s, ink: ink)
                }
            } else {
                HStack(alignment: .top, spacing: 16) {
                    coverBlock(s)
                    ratingColumn(s, ink: ink)
                }
            }
        }
        .contentShape(.rect)
    }
}

// MARK: - Recently Added

private struct TrackTile: View {
    @Environment(\.homeScheme) private var scheme
    var album: Album
    var track: Track
    /// The cover's side: the phone's, or on the grid a track row's height.
    var cover: CGFloat = Tokens.home.RECENTLY_ADDED_TRACK_COVER.cg

    var body: some View {
        let s = scheme!
        HStack(spacing: 8) {
            CoverArt(palette: album.palette, cornerRadius: Tokens.shape.THUMB.cg, seed: album.seed)
                .frame(width: cover, height: cover)
            VStack(alignment: .leading, spacing: 0) {
                // bodyMedium at 13 sp Medium (line height stays 20).
                Text(track.title).homeType(Tokens.type.bodyMedium, .medium, size: 13).foregroundStyle(s.onSurface)
                Text(album.artist).homeType(Tokens.type.labelSmall).foregroundStyle(s.onSurfaceVariant)
            }
            .lineLimit(1)
        }
    }
}

private struct AlbumMini: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    @Environment(\.colorScheme) private var colorScheme
    var album: Album
    var mark: MemoryMark? = nil
    var tile: String
    /// The cover's side: the phone's 82, or the grid's U − 44.
    var size: CGFloat = Tokens.home.RECENTLY_ADDED_ALBUM_COVER.cg
    @Environment(\.zoomNamespace) private var zoomNS

    var body: some View {
        SecondaryEntityButton(
            target: .album(album),
            onOpen: { model.open(album, tile: tile) },
            onSecondaryIntercept: { edit?.isEditing == true },
            onPrimaryTap: { homeTap(edit) { model.open(album, tile: tile) } }
        ) {
            // RecentlyAddedAlbumCard: 82 cover, 6 gap, bodySmall 12/16, labelSmall artist.
            AlbumItem(album: album, size: size, titleSize: 12, titleLineHeight: 16,
                      artistStyle: Tokens.type.labelSmall, gap: 6) {
                if let mark, let s = scheme {
                    MemoryMarkView(mark: mark, ink: cardInk(album.palette, dark: colorScheme == .dark), bg: s.background)
                }
            }
            .zoomSource(album.id, zoomNS, tile: tile)
        }
        .buttonStyle(PressScale())
        .yoinDraggable { YoinDrag.album(album, model: model) }
    }
}

/// Your Playlists' card (Android YourPlaylistCard): Recently Added's size and
/// type on the playlist shape, the song count under the name.
private struct PlaylistMini: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    var item: LibraryItem
    /// The cover's side: the phone's 82, or the grid's U − 44.
    var size: CGFloat = Tokens.home.RECENTLY_ADDED_ALBUM_COVER.cg

    var body: some View {
        let s = scheme!
        SecondaryEntityButton(
            target: .playlist(item),
            onOpen: { model.openPlaylist(item.id.rawId) },
            onSecondaryIntercept: { edit?.isEditing == true },
            onPrimaryTap: { homeTap(edit) { model.openPlaylist(item.id.rawId) } }
        ) {
            VStack(alignment: .leading, spacing: 6) {
                EntityBackdrop(entity: .playlist, palette: item.palette, seed: item.id.rawId.count, size: size,
                               stroke: s.primary)
                VStack(alignment: .leading, spacing: 0) {
                    Text(item.title)
                        .font(YoinFont.font(size: 12, YoinFont.Axes(weight: 600, round: 100)))
                        .homeLine(12, 16)
                        .foregroundStyle(s.onSurface)
                    if let n = item.count {
                        Text(n == 1 ? String(localized: "1 song") : String(localized: "\(n) songs"))
                            .homeType(Tokens.type.labelSmall)
                            .foregroundStyle(s.onSurfaceVariant)
                    } else if !item.subtitle.isEmpty {
                        Text(item.subtitle)
                            .homeType(Tokens.type.labelSmall)
                            .foregroundStyle(s.onSurfaceVariant)
                    }
                }
                .lineLimit(1)
            }
            .frame(width: size, alignment: .leading)
        }
        .buttonStyle(PressScale())
        // As Library's playlist cell: dragged onto the queue; songs, albums and playlists dropped here go in.
        .yoinDraggable { YoinDrag.playlist(item, model: model) }
        .yoinDropTarget(in: RoundedRectangle(cornerRadius: Tokens.shape.LIST_ROW.cg, style: .continuous).inset(by: -6),
                        ink: s.primary, accepts: YoinDrag.accepts(item, model: model)) {
            YoinDrag.add($0, to: item, model: model)
        }
        .accessibilityLabel(item.title)
    }
}

// MARK: - Rediscover

private struct RediscoverCard: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    var album: Album
    var reason: String
    var away: String
    var score: Double?
    var footnote: (String, String)

    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let s = scheme!
        let ink = cardInk(album.palette, dark: colorScheme == .dark)
        let container = cardWash(s, album.palette)
        SecondaryEntityButton(
            target: .album(album),
            onOpen: { model.open(album) },
            onSecondaryIntercept: { edit?.isEditing == true },
            onPrimaryTap: { homeTap(edit) { model.open(album) } }
        ) {
            HStack(spacing: 14) {
                EntityBackdrop(entity: .album, palette: album.palette, seed: album.seed,
                               size: Tokens.home.REDISCOVER_BACKDROP.cg, stroke: s.primary)
                    .overlay(alignment: .bottomTrailing) {
                        if let score, CoverMarks.onCover(provider: album.id.provider) {
                            Text(String(format: "%.1f", score))
                                .homeType(Tokens.type.labelLarge, .bold, digits: true)
                                .foregroundStyle(container)
                                .padding(.horizontal, Tokens.home.REDISCOVER_BADGE_PADDING.cg)
                                .frame(height: Tokens.home.REDISCOVER_BADGE_HEIGHT.cg)
                                .background(ink, in: .capsule)
                                .offset(x: Tokens.home.REDISCOVER_BADGE_HANG.cg)
                        }
                    }
                VStack(alignment: .leading, spacing: 0) {
                    // A Spotify cover: the score heads the text instead (CoverMarks).
                    if let score, !CoverMarks.onCover(provider: album.id.provider) {
                        Text(String(format: "%.1f", score))
                            .homeType(Tokens.type.labelLarge, .bold, digits: true)
                            .foregroundStyle(container)
                            .padding(.horizontal, Tokens.home.REDISCOVER_BADGE_PADDING.cg)
                            .frame(height: Tokens.home.REDISCOVER_BADGE_HEIGHT.cg)
                            .background(ink, in: .capsule)
                            .padding(.bottom, 4)
                    }
                    // A scored card has no reason line; a note card no away line.
                    if !reason.isEmpty { Text(reason).homeType(Tokens.type.labelMedium).foregroundStyle(ink) }
                    if !away.isEmpty { Text(away).homeType(Tokens.type.labelMedium).foregroundStyle(ink) }
                    Text(album.title)
                        .homeType(Tokens.type.titleLarge, .semibold, size: 20, lineHeight: 26)
                        .foregroundStyle(s.onSurface)
                        .padding(.top, 2)
                    Text(album.artist).homeType(Tokens.type.bodyMedium).foregroundStyle(s.onSurfaceVariant)
                    // First-play month and plays in Yoin; either half drops when unknown.
                    let groups: [(String, String?)] = (footnote.0.isEmpty ? [] : [(footnote.0, nil)])
                        + (footnote.1.isEmpty ? [] : [(footnote.1, footnote.1 == "1" ? String(localized: "play") : String(localized: "plays"))])
                    if !groups.isEmpty {
                        MetaLine(groups: groups, color: s.onSurfaceVariant)
                            .padding(.top, 4)
                    }
                }
                .lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(Tokens.home.REDISCOVER_PADDING.cg)
            .frame(height: Tokens.home.REDISCOVER_CARD_HEIGHT.cg)
            .homeGlassCard(album.palette, scheme: s, shape: RoundedRectangle(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
        }
        .buttonStyle(PressScale())
        .yoinDraggable { YoinDrag.album(album, model: model) }
    }
}

/// A song you rated or noted, as the album card's smaller sibling (Android RediscoverSongCard):
/// the song's circle backdrop at 76, the away line, title, artist and album, and, with no score
/// to badge, one line of its newest note on a rail. Tapping plays it alone.
private struct RediscoverSongCard: View {
    @Environment(AppModel.self) private var model
    @Environment(\.homeEdit) private var edit
    @Environment(\.homeScheme) private var scheme
    @Environment(\.colorScheme) private var colorScheme
    var entry: PlaylistEntry
    var away: String
    var score: Double?
    var snippet: String?

    /// Android RediscoverSongCardHeight / BackdropSize / CardPadding.
    private static let height: CGFloat = 116, backdrop: CGFloat = 76, padding: CGFloat = 12

    var body: some View {
        let s = scheme!
        let album = entry.album
        let ink = cardInk(album.palette, dark: colorScheme == .dark)
        let container = cardWash(s, album.palette)
        let onCover = CoverMarks.onCover(provider: album.id.provider)
        Button { homeTap(edit) { model.play([entry]) } } label: {
            HStack(spacing: Self.padding) {
                EntityBackdrop(entity: .song, palette: album.palette, seed: album.seed, size: Self.backdrop, stroke: s.primary)
                    .overlay(alignment: .bottomTrailing) { if onCover { badge(ink, container) } }
                VStack(alignment: .leading, spacing: 0) {
                    if !onCover { badge(ink, container).padding(.bottom, 4) }
                    Text(away).homeType(Tokens.type.labelMedium).foregroundStyle(ink)
                    Text(entry.track.title)
                        .homeType(Tokens.type.titleMedium, .semibold, size: 17, lineHeight: 22)
                        .foregroundStyle(s.onSurface)
                        .padding(.top, 2)
                    HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.GROUP_GAP.cg) {
                        if let artist = entry.track.artist, !artist.isEmpty { Text(artist) }
                        if !album.title.isEmpty { Text(album.title).opacity(Tokens.metaLine.MUTED_ALPHA) }
                    }
                    .homeType(Tokens.type.bodyMedium)
                    .foregroundStyle(s.onSurfaceVariant)
                    if let snippet, !snippet.isEmpty {
                        Text(snippet)
                            .homeType(Tokens.type.bodySmall)
                            .foregroundStyle(s.onSurface)
                            .padding(.top, 2)
                            .padding(.leading, 10)
                            .overlay(alignment: .leading) { Capsule().fill(ink).frame(width: 2).padding(.vertical, 2) }
                    }
                }
                .lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(Self.padding)
            .frame(height: Self.height)
            .homeGlassCard(album.palette, scheme: s, shape: RoundedRectangle(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
            .onSecondaryClick {
                if edit?.isEditing != true {
                    PlaylistActions.shared.openMenu(entry, context: .library)
                }
            }
        }
        .buttonStyle(PressScale())
        .yoinDraggable { YoinDrag.song(entry, model: model) }
        .accessibilityHint(String(localized: "Play"))
    }

    @ViewBuilder
    private func badge(_ ink: Color, _ container: Color) -> some View {
        if let score {
            Text(String(format: "%.1f", score))
                .homeType(Tokens.type.labelLarge, .bold, digits: true)
                .foregroundStyle(container)
                .padding(.horizontal, Tokens.home.REDISCOVER_BADGE_PADDING.cg)
                .frame(height: Tokens.home.REDISCOVER_BADGE_HEIGHT.cg)
                .background(ink, in: .capsule)
                .offset(x: CoverMarks.onCover(provider: entry.album.id.provider) ? Tokens.home.REDISCOVER_BADGE_HANG.cg : 0)
        }
    }
}

// MARK: - Glass cards

/// Pre-blurred cover wash for Home cards (pre-blurred 48x48 real cover when loaded, smooth
/// three-color gradient fallback otherwise or for mock covers).
private struct HomeCardBackdrop<S: InsettableShape>: View {
    var palette: CoverPalette
    var strength: Double
    var shape: S

    var body: some View {
        Group {
            if strength <= 0.001 {
                Color.clear
                    .task(id: palette.cover?.key) {
                        if let ref = palette.cover { await CoverArtwork.shared.load(ref) }
                    }
            } else if let ref = palette.cover {
                LinearGradient(colors: [palette.a, palette.b, palette.c],
                               startPoint: .topLeading, endPoint: .bottomTrailing)
                    .overlay {
                        if let image = CoverArtwork.shared.cardImage(ref) {
                            Image(uiImage: image)
                                .resizable()
                                .scaledToFill()
                        }
                    }
                    .opacity(strength)
                    .task(id: ref.key) { await CoverArtwork.shared.load(ref) }
            } else {
                LinearGradient(colors: [palette.a, palette.b, palette.c],
                               startPoint: .topLeading, endPoint: .bottomTrailing)
                    .opacity(strength)
            }
        }
        .clipShape(shape)
    }
}

extension View {
    /// Home's cover-color cards as Liquid Glass. Glass needs something to
    /// refract, so a lightweight wash of the card's own cover sits behind it,
    /// clipped to the card; the glass on top is tinted with the card wash so
    /// text keeps the solid card's contrast.
    func homeGlassCard<S: InsettableShape>(_ palette: CoverPalette, scheme: CoverScheme, shape: S) -> some View {
        let lab = GlassLab.shared
        return background {
            ZStack {
                HomeCardBackdrop(palette: palette, strength: lab.extra("coverStrength"), shape: shape)
                shape.fill(.clear)
                    .labGlass("homeCards", scheme: scheme, brand: .brand(dark: false),
                              auto: cardWash(scheme, palette), in: shape)
            }
            .allowsHitTesting(false)
        }
        // The backdrop doesn't hit-test, so without this only the card's
        // text and art take a tap and its padding and gaps let it fall
        // through: the whole card is the target, like Android's Surface(onClick).
        .contentShape(shape)
    }

}

extension HomeFeed {
    /// Whether [s] has anything to show (an empty section is left out unless Home is being edited).
    /// Jump Back In: its memory / note signal cards count on their own (Android HomeViewModel: the
    /// signals or the grid, parity A-F2).
    func hasContent(_ s: HomeSection) -> Bool {
        switch s {
        case .activities: !activities.isEmpty
        case .jumpBackIn: !jumpBackIn.isEmpty || !signals.isEmpty
        case .recentlyAdded: !recentTracks.isEmpty || !recentAlbums.isEmpty
        case .rediscover: !rediscover.isEmpty
        case .recentlyPlayed: !recentlyPlayed.isEmpty
        case .yourPlaylists: !playlists.isEmpty
        // Read from their own stores (HomeView.hasContent).
        case .otherProfiles, .lyricHighlight, .memoryGrid, .madeForYou: false
        }
    }
}

/// Observes `npExpanded`, `np.mounted`, and `searchActive` outside `HomeView.body`
/// so opening/closing Now Playing or Search never re-evaluates Home's feed sections.
private struct HomeCoverEffects: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var scenePhase
    var feedLoaded: Bool
    var edit: HomeEditController
    var spotifyElsewhere: SpotifyElsewhereWatch

    private var covered: Bool {
        !model.path.isEmpty || model.npExpanded || model.np.mounted || model.searchActive
    }

    private var spotifyElsewhereOnScreen: Bool {
        SpotifyElsewhere.headerOnScreen(
            feedLoaded: feedLoaded, sceneActive: scenePhase == .active,
            nowPlaying: model.npExpanded || model.np.mounted, detailColumn: model.isPad && model.padSelection != nil,
            pushed: !model.path.isEmpty, search: model.searchActive, memories: model.memories.mounted)
    }

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .onChange(of: covered) { _, c in if c { edit.exit(.programmatic) } }
            .onChange(of: spotifyElsewhereOnScreen, initial: true) { _, on in spotifyElsewhere.setOnScreen(on) }
    }
}

/// Isolates `covered` reads for the pull-to-Memories scroll observer.
private struct HomePullBridge: View {
    @Environment(AppModel.self) private var model
    var memories: MemoriesPresentation
    var edit: HomeEditController
    var onEngage: () -> Void

    private var covered: Bool {
        !model.path.isEmpty || model.npExpanded || model.np.mounted || model.searchActive
    }

    var body: some View {
        ScrollPullObserver(presentation: memories, enabled: !edit.isEditing && !covered, onEngage: onEngage)
    }
}
