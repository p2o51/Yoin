import SwiftUI
import UIKit
import os

/// Memories, the shell-owned upward overlay (AGENTS.md ShellOverlayUp),
/// ported from Android ui/memories (MemoriesScreen, showcase/*).
///
/// Back surface: it retreats upward to Home. The page has two controllers,
/// never fighting: q (MemoriesPresentation, the retreat to Home: the drag up,
/// the ⌃ Home pill, the bar's Home tap, VoiceOver's escape) and p
/// (MemoriesDiary, card ⇄ diary: the Diary button, a pull past the diary's
/// top, the bar as its handle, the bar cover / ⌄, escape at the diary level).
/// One gesture router (MemoriesGestures) hands each drag to exactly one of
/// them at the slop; sideways turns the deck.
///
/// The container's own size picks the tier (MemoriesLayout): the two states
/// on a phone and a Medium column, the spread (exhibit | diary) when wide.
struct MemoriesView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var presentation: MemoriesPresentation

    @State private var deck: MemoriesDeckModel
    @State private var cards: [MemoryCard] = []
    @State private var cardPalettes: [CoverPalette] = []
    @State private var cardIds: [String] = []
    /// Isolated continuous page state (0 = first card) so 120Hz swipes don't rebuild `MemoriesView.body`.
    @State private var pagerModel = MemoriesPagerModel()
    @State private var axis: MemoriesDragAxis?
    @State private var route: MemoriesVerticalRoute?
    @State private var pagerAxis: MemoriesDragAxis?
    @GestureState private var gestureTouchActive = false
    @State private var dragStartPosition: CGFloat = 0
    @State private var pager = SpringRunner()
    @State private var layout = MemoriesLayouts.layout(width: 390, height: 844)
    @State private var size = CGSize(width: 390, height: 844)
    /// A plain box: it changes every frame of q, and nothing draws from it.
    @State private var surfaceTop = SurfaceTop()
    /// The open the deck was built for. A page pushed over Home (Go to album)
    /// hides Memories without closing it; coming back finds the same open,
    /// so the deck, its position, the diary and the drafts stay as they were.
    @State private var builtFor: Int?
    /// Bumped each time the deck is dealt again past an end (the generation task follows it).
    @State private var dealt = 0
    /// The new deck's entry from the pulled edge (Android MemoriesDeckEnterOffset 44 dp + fade).
    @State private var deckShift: CGFloat = 0
    @State private var deckAlpha: Double = 1
    /// The open the deck's data was last read behind (a plain box: nothing draws from it).
    @State private var loaded = LoadedOpen()
    private let others = OtherAccountMemories.shared

    init(presentation: MemoriesPresentation) {
        self.presentation = presentation
        _deck = State(initialValue: MemoriesDeckModel(presentation: presentation))
    }

    private var scheme: CoverScheme { CoverScheme(seed: model.accent, dark: colorScheme == .dark) }
    private var dark: Bool { colorScheme == .dark }

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width
            // Never read `geo.safeAreaInsets.bottom` here: while `MemoriesPagePose` shifts the page
            // upward by `-q * H` through the bottom safe-area band, SwiftUI expands `safeAreaInsets.bottom`
            // by `+q * H` (then snaps it back once past the band), which pinned the bottom teaser/buttons
            // stationary for the first ~96 pt of a swipe up before snapping them into motion.
            let cardHeight = Self.cardHeight(geoHeight: geo.size.height,
                                             containerHeight: presentation.containerHeight,
                                             safeTop: geo.safeAreaInsets.top)
            ZStack(alignment: .top) {
                MemoriesAurora(palettes: cardPalettes, pager: pagerModel, dark: dark)
                    .background(scheme.background)
                    .ignoresSafeArea()
                if cards.isEmpty || EmptyDemo.on("memories") {
                    // Nothing kept yet (Android MemoriesEmptyState, #440): the blank polaroid, waiting, over the
                    // empty and error pages' one line (bodyLarge, onSurfaceVariant).
                    EmptyDoodleColumn(doodle: .memories, scheme: scheme, reserve: 64) {
                        Text("No memories yet")
                            .homeType(Tokens.type.bodyLarge)
                            .foregroundStyle(scheme.onSurfaceVariant)
                            .multilineTextAlignment(.center)
                    }
                    .padding(.horizontal, 24)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    ForEach(visibleIndices, id: \.self) { i in
                        page(i, size: geo.size, cardHeight: cardHeight)
                            .frame(width: w)
                            // Neighbours slide past at the deck's pace; only ±1 is drawn.
                            .modifier(MemoriesPageOffsetModifier(pager: pagerModel, index: i, width: w, deckShift: deckShift))
                            .opacity(deckAlpha)
                            .accessibilityHidden(i != currentIndex)
                    }
                }
                MemoriesTopBar(cards: cards, pager: pagerModel, deck: deck, layout: layout, scheme: scheme, dark: dark,
                               width: w, onHome: home, onDot: { turn(to: $0, velocity: 0) })
                    .gesture(pageGesture(zone: .bar))
            }
            .coordinateSpace(.named(MemoryPageMorph.space))
            // The page's touch area is the whole window, not this frame: the frame stops at the bottom safe
            // area (Home's bar band, given back as safe area), and a `.contentShape(.rect)` here cut every
            // touch below it — Diary and Go to album sat there and never got their taps (51, 2026-11-16).
            .background { Color.clear.contentShape(.rect).ignoresSafeArea() }
            // The page's own drag: the card body (and the bar band). In the
            // diary the text's scroll has the body; in a spread its left page.
            .gesture(pageGesture(zone: nil), including: layout.twoState && !deck.diary.isDiaryLevel ? .all : .subviews)
            .background(MemoriesAwardDriver(deck: deck, presentation: presentation, keys: cardIds,
                                            pager: pagerModel, spread: layout.isSpread))
            // The container's width (adaptive principle 1) and the window's
            // height, system bars included: Memories always runs the window's
            // full height, and the safe area settles late while the page rides
            // in, so the height is read from the window, not the moving frame.
            // Both dimensions are triggers: a height-only resize (an iPad window) must re-lay out too.
            .onGeometryChange(for: CGSize.self) { $0.size } action: { s in
                resize(CGSize(width: s.width, height: Self.windowHeight))
            }
            // Where this surface's top sits in the window: the pose moves it (q), and the bar band is
            // judged in its own frame while the finger is measured in the window's (see pageGesture).
            .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minY } action: { surfaceTop.y = $0 }
        }
        .ignoresSafeArea(.keyboard)
        .onAppear {
            resize(CGSize(width: size.width, height: Self.windowHeight))
            // Back from a page pushed over it: the same deck, its cards' data refreshed.
            if builtFor == presentation.openCount { refreshInPlace() } else { rebuild() }
            MemoriesQAProbe.swipe = { step in
                guard !cards.isEmpty else { return }
                let start = pagerModel.position
                let dir = CGFloat(step >= 0 ? 1 : -1)
                pagerModel.beginMove()
                Task { @MainActor in
                    let t0 = CACurrentMediaTime()
                    while true {
                        let t = min(1, CGFloat((CACurrentMediaTime() - t0) / 0.24))
                        let eased = 1 - (1 - t) * (1 - t)
                        let raw = start + dir * eased * 0.42
                        let last = CGFloat(max(cards.count - 1, 0))
                        pagerModel.position = raw < 0 ? -rubber(-raw) : raw > last ? last + rubber(raw - last) : raw
                        if t >= 1 { break }
                        try? await Task.sleep(for: .milliseconds(8))
                    }
                    let target = min(max(Int(start.rounded()) + (step >= 0 ? 1 : -1), 0), max(cards.count - 1, 0))
                    turn(to: target, velocity: dir * 1.8)
                }
            }
            MemoriesQAProbe.toggleDiary = {
                guard cards.indices.contains(currentIndex) else { return }
                if deck.diary.isDiaryLevel { deck.closeDiary() } else { deck.openDiary(cards[currentIndex]) }
            }
            #if DEBUG
            MemoriesScript.swipe = { _ in
                let start = pagerModel.position
                Task { @MainActor in
                    await MemoriesScript.finger(0.3) { pagerModel.position = start + $0 * 0.4 }
                    turn(to: MemoryDeck.settlePage(position: pagerModel.position, velocity: 1.5, count: cards.count), velocity: 1.5)
                }
            }
            MemoriesScript.deck = deck
            MemoriesScript.current = { cards.indices.contains(currentIndex) ? cards[currentIndex] : nil }
            MemoriesScript.title = { title($0, $1) }
            MemoriesScript.review = { review($0, $1) }
            MemoriesScript.back = { back() }
            MemoriesScript.show = { other, albumId in
                let i = cards.firstIndex { $0.fromOther == other && $0.albumId == albumId }
                    ?? cards.firstIndex { $0.fromOther == other }
                if let i { turn(to: i, velocity: 0) }
            }
            MemoriesScript.openAlbum = {
                guard cards.indices.contains(currentIndex) else { return }
                let card = cards[currentIndex]
                let surface: MemoryTitleSurface = layout.isSpread ? .spread : deck.diary.isDiaryLevel ? .diary : .card
                open(card, from: MemorySwitchAnchor.album(surface, card))
            }
            // iPad: Home full width (no album column), for the spread's recordings.
            if UserDefaults.standard.bool(forKey: "memoriesNoColumn"), model.padSelection != nil { model.padSelection = nil }
            #endif
        }
        .onChange(of: presentation.openCount) { _, _ in rebuild() }
        // Behind the open deck: the other accounts' memories as they are now (what changed lands through
        // `revision`), and the albums its memories need and the app had no track list for (after a
        // relaunch, a sync). Again when the account changes under it (Go to album or a song of another
        // account's memory switches there): every card then reads its own account's rows afresh.
        .task(id: [String(presentation.openCount), String(presentation.warming), model.profiles.activeId ?? "", String(model.store.generation)]) {
            guard !presentation.warming else { return }
            let open = presentation.openCount, generation = model.store.generation
            let again = loaded.open == open
            loaded.open = open
            await others.reload(model: model)
            let landed = await model.store.hydrateMemoryAlbums()
            guard landed || again, open == presentation.openCount, generation == model.store.generation else { return }
            withAnimation(Yoin.effects) { refreshInPlace() }
        }
        .onChange(of: others.revision) { _, _ in withAnimation(Yoin.effects) { refreshInPlace() } }
        // The account changed: whose card is another account's follows at once (a card that is now
        // read-only takes no write meant for the account before), ahead of the rows read again above.
        .onChange(of: model.profiles.activeId) { _, active in
            deck.editor.end()
            withAnimation(Yoin.spatial) { setCards(cards.map { $0.stamped(active: active) }) }
        }
        // Titles and narration for the cards not yet tried in this language (MemoryGeneration: once per
        // album and language, never again on the next open); each answer lands on its card in place.
        .task(id: [String(presentation.openCount), String(presentation.warming), String(dealt), GeminiSettings.shared.targetLanguage,
                   GeminiSettings.shared.hasKey ? "key" : ""]) {
            guard !presentation.warming else { return }
            let open = presentation.openCount
            await model.generateMemoryText(in: { cardIds }) {
                guard open == presentation.openCount else { return }
                withAnimation(Yoin.effects) { refreshInPlace() }
            }
        }
        .onChange(of: reduceMotion, initial: true) { _, r in deck.diary.reduced = r }
        .onChange(of: gestureTouchActive) { _, active in
            // System gesture cancellation skips DragGesture.onEnded; defer one main-actor turn so a normal
            // lift's onEnded runs first, then settle any stranded drag cleanly.
            guard !active else { return }
            Task { @MainActor in
                guard !gestureTouchActive else { return }
                let wasHorizontal = axis == .horizontal || pagerAxis == .horizontal
                let pendingRoute = route
                if axis != nil || pagerAxis != nil || route != nil {
                    axis = nil
                    pagerAxis = nil
                    route = nil
                    deck.router.lift()
                    if wasHorizontal {
                        turn(to: MemoryDeck.settlePage(position: pagerModel.position, velocity: 0, count: cards.count), velocity: 0)
                    } else if let pendingRoute {
                        deck.router.release(pendingRoute, velocityY: 0)
                    }
                }
            }
        }
        // VoiceOver's two-finger scrub is iOS's back for an overlay: one level at a time.
        .accessibilityAction(.escape) { back() }
        .accessibilityAddTraits(.isModal)
    }

    @ViewBuilder
    private func page(_ i: Int, size: CGSize, cardHeight: CGFloat) -> some View {
        let card = cards[i]
        if layout.isSpread {
            let cover = MemoriesLayouts.spreadCover(layout, room: self.size.height - layout.barHeight - 120)
            MemoriesSpreadPage(card: card, deck: deck, layout: layout, cover: cover, seal: deck.sealSize, size: size,
                               scheme: scheme, dark: dark, current: i == currentIndex,
                               onOpenAlbum: { open(card, from: $0) }, onTitle: { title(card, $0) },
                               onReview: { review(card, $0) },
                               leftGesture: pageGesture(zone: .card), horizontalPager: horizontalPager())
        } else {
            MemoryPageView(card: card, index: i, deck: deck, pager: pagerModel, layout: layout, cardHeight: cardHeight,
                           scheme: scheme, dark: dark, current: i == currentIndex,
                           onOpenAlbum: { open(card, from: $0) }, onTitle: { title(card, $0) },
                           onReview: { review(card, $0) },
                           horizontalPager: horizontalPager())
        }
    }

    private var currentIndex: Int { pagerModel.currentIndex }

    /// Fixed card height from the top safe area to the window's bottom edge, independent of
    /// `geo.safeAreaInsets.bottom` (which shifts during upward `.offset(y:)` drags).
    nonisolated static func cardHeight(geoHeight: CGFloat, containerHeight: CGFloat, safeTop: CGFloat) -> CGFloat {
        max(geoHeight, containerHeight - safeTop)
    }

    static var windowHeight: CGFloat {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return scenes.first { $0.activationState == .foregroundActive }?.keyWindow?.bounds.height
            ?? scenes.first?.keyWindow?.bounds.height ?? 844
    }

    /// The window's bottom inset (the home indicator): the card's buttons keep at least this
    /// much air from the screen's edge.
    static var windowSafeBottom: CGFloat {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return (scenes.first { $0.activationState == .foregroundActive } ?? scenes.first)?.keyWindow?.safeAreaInsets.bottom ?? 0
    }

    private var visibleIndices: [Int] { pagerModel.visibleRange }

    private func setCards(_ next: [MemoryCard]) {
        cards = next
        cardPalettes = next.map(\.album.palette)
        cardIds = next.map(\.id)
        pagerModel.updateCount(next.count)
    }

    // MARK: The deck

    private func resize(_ s: CGSize) {
        size = s
        let l = MemoriesLayouts.layout(width: s.width, height: s.height)
        guard l != layout else { return }
        let sealChanged = seal(for: l) != deck.sealSize
        layout = l
        deck.router.isSpread = l.isSpread
        // A spread has no diary level: p goes back to the card unseen.
        if l.isSpread { deck.diary.snap(to: 0) }
        if sealChanged, !cards.isEmpty { deck.rebuild(cards, seal: seal(for: l)) }
    }

    private func seal(for l: MemoriesLayout) -> CGFloat {
        guard l.isSpread else { return l.seal }
        return MemoriesLayouts.seal(for: l, cover: MemoriesLayouts.spreadCover(l, room: size.height - l.barHeight - 120))
    }

    /// The deck for this open: the pool rebuilt every time, stopped on the focus, every card on its card face.
    private func rebuild() {
        builtFor = presentation.openCount
        let inputs = model.memoryDeckInputs()
        let next = model.voicedMemoryCards(MemoryDeck.deck(inputs, focus: presentation.focusAlbumId), inputs)
        setCards(next)
        pager.stop()
        pagerModel.snap(to: CGFloat(MemoryDeck.startIndex(next, focus: presentation.focusAlbumId)), count: next.count)
        deck.diary.snap(to: 0)
        deck.editor.end()
        deck.router.cardPresent = !next.isEmpty
        deck.router.isSpread = layout.isSpread
        deck.rebuild(next, seal: seal(for: layout))
    }

    /// Every card again from the stores, in place (the deck's order holds
    /// while it is open), each from its own account's rows; memories that now
    /// qualify join at the end. An empty deck is built afresh.
    private func refreshInPlace() {
        guard !cards.isEmpty else { return rebuild() }
        let inputs = model.memoryDeckInputs()
        var next = cards.map { MemoryDeck.refreshed($0, inputs) }
        let have = Set(next.map(\.id))
        next += MemoryDeck.deck(inputs, focus: nil).filter { !have.contains($0.id) }.prefix(max(0, MemoryDeck.limit - next.count))
        next = model.voicedMemoryCards(next, inputs)
        guard next != cards else { return }
        setCards(next)
        for c in next { deck.refresh(c) }
    }

    /// A new group past an end (Android advanceDeck): the memories not just shown first; forward lands
    /// on its first card, backward on its last; it slides in from the pulled edge with a tick.
    private func advanceDeck(forward: Bool) {
        let inputs = model.memoryDeckInputs()
        let next = model.voicedMemoryCards(MemoryDeck.next(inputs, excluding: Set(cardIds)), inputs)
        guard !next.isEmpty else {
            return turn(to: forward ? cards.count - 1 : 0, velocity: 0)
        }
        UIImpactFeedbackGenerator(style: .rigid).impactOccurred()
        pager.stop()
        deck.diary.snap(to: 0)
        deck.editor.end()
        setCards(next)
        let start = forward ? 0 : CGFloat(next.count - 1)
        pagerModel.snap(to: start, count: next.count)
        deck.router.cardPresent = true
        deck.rebuild(next, seal: seal(for: layout))
        dealt += 1
        if reduceMotion {
            deckShift = 0; deckAlpha = 0
            withAnimation(Yoin.effects) { deckAlpha = 1 }
        } else {
            deckShift = (forward ? 1 : -1) * 44; deckAlpha = 0
            withAnimation(Yoin.spatial) { deckShift = 0 }
            withAnimation(Yoin.effects) { deckAlpha = 1 }
        }
        deck.awards.onPagerSettled(next[Int(start)].id)
    }

    /// One card again after a write, in place (the deck's order holds while it is open).
    private func refresh(_ card: MemoryCard) {
        guard let i = cards.firstIndex(where: { $0.id == card.id }) else { return }
        let inputs = model.memoryDeckInputs()
        let fresh = model.voicedMemoryCards([MemoryDeck.card(card.memory, inputs.source(for: card) ?? inputs)], inputs)[0]
        cards[i] = fresh
        cardPalettes[i] = fresh.album.palette
        cardIds[i] = fresh.id
        deck.refresh(fresh)
    }

    private func turn(to page: Int, velocity: CGFloat) {
        let key = cards.indices.contains(page) ? cards[page].id : nil
        pagerModel.beginMove()
        pager.run(from: pagerModel.position, to: CGFloat(page), velocity: velocity, spring: .yoin(Tokens.motion.expressiveDefaultSpatial)) { v in
            pagerModel.position = v
        } completion: { [deck, pagerModel] in
            pagerModel.endMove()
            deck.awards.onPagerSettled(key)
        }
    }

    // MARK: Actions

    /// Go to album. Another account's memory: its album is that account's, so Yoin switches there first
    /// (the deck keeps the card in view across the switch) and opens the album once that account is in
    /// use (Android rememberMemoryAlbumOpen). The first time ever the notice asks before switching, on
    /// the button tapped ([anchor]), since a switch stops what is playing.
    private func open(_ card: MemoryCard, from anchor: String) {
        guard let owner = card.owner else {
            ScrapbookFocusRequest.shared.requestAlbum(card.album.id)
            return model.open(card.album)
        }
        deck.switchGate.request(from: anchor, account: owner.name, subject: card.album.title, opensAlbum: true) {
            Task {
                guard await model.switchAccount(to: owner.profileId, provider: card.album.id.provider) else { return }
                ScrapbookFocusRequest.shared.requestAlbum(card.album.id)
                model.open(card.album)
            }
        }
    }

    private func title(_ card: MemoryCard, _ outcome: MemoryTitles.Outcome) {
        // Another account's memory is read-only here: its title belongs to that account.
        guard !card.fromOther else { return }
        switch outcome {
        case .unchanged: return
        case .restore: MemoryWrites.saveTitle(card, nil)
        case .save(let t): MemoryWrites.saveTitle(card, t)
        }
        withAnimation(Yoin.effects) { refresh(card) }
    }

    private func review(_ card: MemoryCard, _ text: String) -> Bool {
        // Another account's memory is read-only here: its review belongs to that account.
        guard !card.fromOther else { return false }
        guard MemoryWrites.saveReview(card, text: text) else {
            PlaylistActions.shared.show(String(localized: "Couldn't save the review. Your draft is kept."))
            return false
        }
        withAnimation(Yoin.spatial) { refresh(card) }
        return true
    }

    /// NeoDB signs in in Settings: Memories retreats, Settings opens.
    private func home() {
        MemoriesHaptics.click()
        deck.awards.onDismissCommitted()
        presentation.close()
    }

    /// Back, one level at a time: a title being edited, then the diary, then Home.
    private func back() {
        if deck.editor.isEditing { return deck.editor.end() }
        if layout.twoState && deck.diary.isDiaryLevel { return deck.closeDiary() }
        home()
    }

    // MARK: Gestures

    /// The page's one drag: its first movement picks the axis; a vertical
    /// one goes to the router, which picks q or p. [zone] nil = by where it started.
    private func pageGesture(zone fixed: MemoriesDragZone?) -> AnyGesture<DragGesture.Value> {
        // The window's space, not this surface's: q moves it, so a finger measured in its own space
        // read a motion that moved the surface that changed the motion (tracking and the release velocity).
        AnyGesture(DragGesture(minimumDistance: MemoriesBackTokens.touchSlop, coordinateSpace: .global)
            .updating($gestureTouchActive) { _, state, _ in state = true }
            .onChanged { v in
                let router = deck.router
                if axis == nil {
                    router.press()
                    let a = MemoriesRouting.axis(dx: v.translation.width, dy: v.translation.height, slop: 0) ?? .vertical
                    if a == .horizontal && !deck.editor.isEditing && !cards.isEmpty {
                        axis = .horizontal
                        beginPaging()
                    } else {
                        axis = .vertical
                        let zone = fixed ?? (v.startLocation.y - surfaceTop.y < layout.barHeight ? .bar : .card)
                        route = router.begin(zone: zone, translationY: v.translation.height)
                    }
                }
                switch axis {
                case .horizontal: page(v)
                case .vertical: if let route { router.drag(route, translationY: v.translation.height) }
                case nil: break
                }
            }
            .onEnded { v in
                defer { axis = nil; route = nil }
                deck.router.lift()
                switch axis {
                case .horizontal: settlePaging(v)
                case .vertical: if let route { deck.router.release(route, velocityY: v.velocity.height) }
                case nil: break
                }
            })
    }

    /// Sideways over a scroll (the diary, the spread's right page): only a horizontal drag pages.
    private func horizontalPager() -> AnyGesture<DragGesture.Value> {
        AnyGesture(DragGesture(minimumDistance: MemoriesBackTokens.touchSlop, coordinateSpace: .global)
            .updating($gestureTouchActive) { _, state, _ in state = true }
            .onChanged { v in
                if pagerAxis == nil {
                    let a = MemoriesRouting.axis(dx: v.translation.width, dy: v.translation.height, slop: 0) ?? .vertical
                    pagerAxis = a == .horizontal && !deck.editor.isEditing ? .horizontal : .vertical
                    if pagerAxis == .horizontal {
                        deck.router.press()
                        beginPaging()
                    }
                }
                if pagerAxis == .horizontal { page(v) }
            }
            .onEnded { v in
                defer { pagerAxis = nil }
                guard pagerAxis == .horizontal else { return }
                deck.router.lift()
                settlePaging(v)
            })
    }

    private func beginPaging() {
        deck.router.beginHorizontal()
        dragStartPosition = pagerModel.position
        pagerModel.beginMove()
        pager.stop()
    }

    /// 1:1, soft past either end.
    private func page(_ v: DragGesture.Value) {
        let raw = dragStartPosition - v.translation.width / max(size.width, 1)
        let last = CGFloat(max(cards.count - 1, 0))
        pagerModel.position = raw < 0 ? -rubber(-raw) : raw > last ? last + rubber(raw - last) : raw
    }

    private func settlePaging(_ v: DragGesture.Value) {
        let velocity = -v.velocity.width / max(size.width, 1)
        // Past the last (or first) card: a swipe or flick on outward deals the next group (Android edge advance).
        let raw = dragStartPosition - v.translation.width / max(size.width, 1)
        let last = CGFloat(max(cards.count - 1, 0))
        if !cards.isEmpty {
            let w = max(size.width, 1)
            if MemoryDeck.turnsDeck(overshoot: (raw - last) * w, outwardVelocity: -v.velocity.width) {
                return advanceDeck(forward: true)
            }
            if MemoryDeck.turnsDeck(overshoot: -raw * w, outwardVelocity: v.velocity.width) {
                return advanceDeck(forward: false)
            }
        }
        turn(to: MemoryDeck.settlePage(position: pagerModel.position, velocity: velocity, count: cards.count), velocity: velocity)
    }

    private func rubber(_ over: CGFloat) -> CGFloat {
        MemoriesBackTokens.diaryRubberBand * (1 - 1 / (1 + over / MemoriesBackTokens.diaryRubberBand))
    }
}

private struct MemoriesPageOffsetModifier: ViewModifier {
    var pager: MemoriesPagerModel
    var index: Int
    var width: CGFloat
    var deckShift: CGFloat

    func body(content: Content) -> some View {
        content.offset(x: (CGFloat(index) - pager.position) * width + deckShift)
    }
}

/// Drives the award lifecycle from the deck (Android MemoriesAwardEffects):
/// q, p and the pager read here, in a view of their own, so their frames
/// re-render only this. A change of inputs replaces a pending lift delay.
private struct MemoriesAwardDriver: View {
    var deck: MemoriesDeckModel
    var presentation: MemoriesPresentation
    var keys: [String]
    var pager: MemoriesPagerModel
    var spread: Bool
    @State private var pending: Task<Void, Never>?

    var body: some View {
        let diary = deck.diary
        let pos = pager.position
        let i = min(max(Int(pos.rounded()), 0), max(keys.count - 1, 0))
        let inputs = MemoriesAwardInputs(
            cardKey: keys.indices.contains(i) ? keys[i] : nil,
            fingerDown: deck.awards.fingerDown,
            nearCard: MemoriesAwardInputs.near(position: pos, card: i),
            revealIn: MemoriesAwardInputs.revealIn(presentation.fraction),
            cardState: spread || MemoriesAwardInputs.cardState(diary.fraction),
            diaryState: !spread && MemoriesAwardInputs.diaryState(diary.fraction, settling: diary.isSettling))
        Color.clear
            .onChange(of: inputs, initial: true) { _, now in
                pending?.cancel()
                let awards = deck.awards
                guard let wait = awards.inputsChanged(now) else { return }
                pending = Task { @MainActor in
                    if wait > 0 { try? await Task.sleep(for: .milliseconds(wait)) }
                    guard !Task.isCancelled else { return }
                    awards.start(now)
                }
            }
    }
}

// MARK: - Tones (Android MemoryPalette)

/// One album's card tones (Android `MemoryPalette.fromBackdrop(...).tones(dark)`):
/// a direct sRGB lerp of the backdrop base, held in the ink lightness window.
struct MemoryTones: Sendable {
    var ink: Color
    var button: Color
    var onButton: Color
    var dot: Color

    private struct PaletteCacheKey: Hashable, Sendable {
        var palette: CoverPalette
        var derived: CoverArtwork.Colors?
        var dark: Bool
    }

    private struct CardCacheKey: Hashable {
        var cardId: String
        var dark: Bool
    }

    private struct CardCacheEntry {
        var palette: CoverPalette
        var derived: CoverArtwork.Colors?
        var tones: MemoryTones
    }

    private static let paletteCache = OSAllocatedUnfairLock<[PaletteCacheKey: MemoryTones]>(initialState: [:])
    @MainActor private static var cardCache: [CardCacheKey: CardCacheEntry] = [:]
    @MainActor private static var cardCacheOrder: [CardCacheKey] = []

    @MainActor
    static func cached(for card: MemoryCard, dark: Bool) -> MemoryTones {
        let palette = card.album.palette
        let derived = palette.cover.flatMap { CoverArtwork.shared.colors($0) }
        let key = CardCacheKey(cardId: card.id, dark: dark)
        if let hit = cardCache[key], hit.palette == palette, hit.derived == derived {
            return hit.tones
        }
        let built = MemoryTones(palette: palette, dark: dark)
        if cardCache[key] == nil {
            cardCacheOrder.append(key)
            if cardCacheOrder.count > 64 {
                let evicted = cardCacheOrder.removeFirst()
                cardCache.removeValue(forKey: evicted)
            }
        }
        cardCache[key] = CardCacheEntry(palette: palette, derived: derived, tones: built)
        return built
    }

    init(palette: CoverPalette, dark: Bool) {
        let derived = palette.cover.flatMap { CoverArtwork.shared.colors($0) }
        let key = PaletteCacheKey(palette: palette, derived: derived, dark: dark)
        if let hit = Self.paletteCache.withLock({ $0[key] }) {
            self = hit
            return
        }
        let base = Self.hold(UIColor(BackdropColors(palette).base), min: 0.22, max: 0.46)
        let deep = Self.mix(base, .black, 0.55), soft = Self.mix(base, .white, 0.8)
        if dark {
            let lift = Self.mix(base, soft, 0.6)
            ink = Color(lift); button = Color(lift); onButton = Color(deep); dot = Color(lift)
        } else {
            ink = Color(base); button = Color(base); onButton = .white; dot = Color(base)
        }
        let built = self
        Self.paletteCache.withLock { all in
            if all.count >= 128 { all.removeAll(keepingCapacity: true) }
            all[key] = built
        }
    }

    static func rgb(_ c: UIColor) -> (CGFloat, CGFloat, CGFloat) {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        c.getRed(&r, green: &g, blue: &b, alpha: &a)
        return (r, g, b)
    }

    static func mix(_ a: UIColor, _ b: UIColor, _ t: CGFloat) -> UIColor {
        let x = rgb(a), y = rgb(b)
        return UIColor(red: x.0 + (y.0 - x.0) * t, green: x.1 + (y.1 - x.1) * t, blue: x.2 + (y.2 - x.2) * t, alpha: 1)
    }

    /// `holdLightness`: moved straight toward black or white into [min, max] (HSL L).
    static func hold(_ c: UIColor, min lo: CGFloat, max hi: CGFloat) -> UIColor {
        let (r, g, b) = rgb(c)
        let l = (Swift.max(r, g, b) + Swift.min(r, g, b)) / 2
        if l > hi { return mix(c, .black, 1 - hi / l) }
        if l < lo { return mix(c, .white, (lo - l) / (1 - l)) }
        return c
    }
}

// MARK: - Aurora

/// Android memoriesAuroraBackground: three soft radial blooms in the current
/// memory's palette, turned by the deck's position (not the clock): a swipe
/// re-tints and moves the field, a deck at rest draws nothing new. (The tips'
/// demo Memories draws it too.)
struct MemoriesAurora: View {
    var palettes: [CoverPalette]
    var pager: MemoriesPagerModel?
    var position: CGFloat
    var dark: Bool

    init(palettes: [CoverPalette], position: CGFloat, dark: Bool) {
        self.palettes = palettes
        self.pager = nil
        self.position = position
        self.dark = dark
    }

    init(palettes: [CoverPalette], pager: MemoriesPagerModel?, dark: Bool) {
        self.palettes = palettes
        self.pager = pager
        self.position = 0
        self.dark = dark
    }

    var body: some View {
        let pos = pager?.position ?? position
        Canvas { gc, size in
            guard !palettes.isEmpty, size.width > 0 else { return }
            let at = min(max(pos, 0), CGFloat(palettes.count - 1))
            let from = Int(at.rounded(.down)), to = min(from + 1, palettes.count - 1)
            let f = at - CGFloat(from)
            let a = BackdropColors(palettes[from]), b = BackdropColors(palettes[to])
            let base = a.base.mix(with: b.base, by: f), accent = a.accent.mix(with: b.accent, by: f)
            let blooms = [base, accent, base.mix(with: accent, by: 0.5)]
            let w = size.width, h = size.height, maxDim = max(w, h)
            let cap: CGFloat = dark ? 0.26 : 0.2
            let flow = pos * 0.18
            let breath: CGFloat = 0.5 + 0.5 * CGFloat(sin(Double(pos) * 1.9))
            let anchors = [CGPoint(x: w * 0.24, y: h * 0.22), CGPoint(x: w * 0.78, y: h * 0.44), CGPoint(x: w * 0.34, y: h * 0.80)]
            if dark { gc.blendMode = .screen }
            for i in 0..<3 {
                let angle = 2 * .pi * flow * (0.6 + 0.4 * CGFloat(i)) + CGFloat(i) * 2 * .pi / 3
                let center = CGPoint(x: anchors[i].x + cos(angle) * w * 0.2, y: anchors[i].y + sin(angle * 1.3) * h * 0.16)
                let wobble = sin(2 * .pi * breath + CGFloat(i))
                let depth = 1 - CGFloat(i) * 0.18
                let color = blooms[i].mix(with: blooms[(i + 1) % 3], by: Double(0.5 + 0.5 * sin(2 * CGFloat.pi * flow + CGFloat(i))))
                let radius = maxDim * (0.5 + 0.12 * wobble) * depth
                let alpha = cap * (0.8 + 0.2 * wobble) * (0.72 + 0.28 * depth)
                let rect = CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2)
                gc.fill(Path(ellipseIn: rect), with: .radialGradient(
                    Gradient(colors: [color.opacity(alpha), color.opacity(0)]),
                    center: center, startRadius: 0, endRadius: radius))
            }
        }
        .allowsHitTesting(false)
    }
}

/// The surface's top edge in the window, written per frame without invalidating the view.
@MainActor
private final class SurfaceTop {
    var y: CGFloat = 0
}

/// The open whose data load already ran once: a second run in the same open is an account change.
@MainActor
private final class LoadedOpen {
    var open: Int?
}

@MainActor
enum MemoriesQAProbe {
    static var swipe: ((Int) -> Void)?
    static var toggleDiary: (() -> Void)?
}
