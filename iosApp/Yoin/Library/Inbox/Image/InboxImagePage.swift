import SwiftUI

struct InboxImagePageRequest: Identifiable, Hashable {
    var entryId: String
    var id: String { entryId }
}

/// An Inbox picture, opened (YOI-97, YOI-226; Android InboxImageScreen): the pictures side by side, under them what can be
/// done with their words, one list of the songs on them, and under the thumb listening to them. Choosing words, putting a
/// song right and the playlists only change what is in the same places; nothing leaves the page.
struct InboxImagePage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.verticalSizeClass) private var tall
    /// Yoin is in front: told by the app itself, as `scenePhase` stands still under a cover.
    @State private var front = true
    /// False while the listener is in the app beside Yoin (iPad).
    @Environment(\.appearsActive) private var used
    @Environment(\.dismiss) private var dismiss

    @State private var page: InboxImagePageModel
    @State private var menu: SongMenu?
    @State private var picking = false
    @State private var trip = ImageLensTrip()
    @State private var handing: Task<Void, Never>?

    /// 归档 closes the page; [onArchive]: the piece then leaves from the wall.
    init(entryId: String, onArchive: @escaping () -> Void = {}) {
        _page = State(initialValue: InboxImagePageModel(entryId: entryId, onArchive: onArchive))
    }

    private struct SongMenu: Identifiable { var id: String }

    private var scheme: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark) : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    var body: some View {
        let state = page.state
        let looks = ImageLooks(scheme: scheme, dark: colorScheme == .dark, springs: .of(reduced: reduceMotion))
        GeometryReader { geo in
            let inset = geo.safeAreaInsets
            let space = ImageSpace(width: geo.size.width + inset.leading + inset.trailing, height: geo.size.height + inset.top + inset.bottom,
                                   top: inset.top, bottom: inset.bottom, left: inset.leading, right: inset.trailing,
                                   controls: geo.containerCornerInsets.topLeading.width, low: tall == .compact)
            InboxImageScreen(state: state, space: space, looks: looks, page: page, does: does, onMenu: { menu = SongMenu(id: $0) },
                             onCopied: open, onBack: back)
                .ignoresSafeArea()
        }
        .background(scheme.surfaceContainerLow.ignoresSafeArea())
        .accessibilityAction(.escape, back)
        .inboxPhotoPicker(isPresented: $picking) { page.addPictures($0.map { .data($0, name: nil) }) }
        .pageSheet(item: $menu) { song in songMenu(song.id) }
        .pageSheet(item: $page.split) { draft in
            ImageTextPage(draft: draft, scheme: scheme) { page.saveText($0) }
        }
        .onChange(of: page.leave) { _, leave in if leave { dismiss() } }
        .onChange(of: page.wanted, initial: true) { _, wanted in page.lookFor(wanted) }
        .onChange(of: page.images.lookUps.same) { _, same in page.same(same) }
        // Whichever app they were in: what they copied there comes back with them.
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.willResignActiveNotification)) { _ in front = false }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in front = true }
        .onChange(of: front && used) { _, here in if here { back(closed: false) } else { trip.leaves() } }
        #if DEBUG
        .onDisappear { InboxImagesDemo.pageShown = false }
        #endif
        .task {
            page.opened()
            #if DEBUG
            InboxImagesDemo.pageShown = true
            if InboxImagesDemo.openWords {
                try? await Task.sleep(for: .milliseconds(700))
                page.openWords()
            }
            await InboxImagesDemo.after(page)
            #endif
        }
    }

    private func back() { if page.state.mode == .songs || page.state.gone { dismiss() } else { page.showSongs() } }

    // MARK: The picture out

    private var does: ImageMenuDoes {
        ImageMenuDoes(savePicture: {
            guard let image = page.state.picture?.image else { return }
            Task {
                let saved = await InboxImageOut.save(page.images.url(image), type: image.mimeType)
                page.notify(saved ? InboxImageCopy.pictureSaved : InboxImageCopy.pictureSaveFailed, nil)
            }
        }, sharePicture: { handOver(lens: false) }, addPictures: { picking = true }, lens: { handOver(lens: true) })
    }

    /// The picture to another app: one tap, one copy.
    private func handOver(lens: Bool) {
        guard handing == nil, let image = page.state.picture?.image else { return }
        handing = Task {
            defer { handing = nil }
            guard let out = await InboxImageOut.handOut(page.images.url(image)),
                  ShareExport.present(file: out, caption: nil, anchor: nil, completion: { _ in if lens { back(closed: true) } }) else {
                return page.notify(InboxImageCopy.lensFailed, nil)
            }
            if lens { trip.leaves(sheet: true) }
        }
    }

    /// Back on the page; [closed]: from the system's sheet.
    private func back(closed: Bool) {
        // While Yoin opens, iOS shows a picture of how it was: what moves in that time isn't seen.
        if trip.back(closed: closed) { page.offerPaste(after: .milliseconds(500)) }
    }

    // MARK: What came back from another app

    private func open(_ thing: ImageCopiedUI) { page.open(thing) { UIApplication.shared.open($0) } }

    // MARK: A song's menu

    /// The app's own, with what this page adds to it: another song for it, or none.
    @ViewBuilder private func songMenu(_ key: String) -> some View {
        if let entry = page.answer(key)?.entry(model.store) {
            let state = page.state
            TrackMenuSheet(track: entry, context: TrackMenuContext(kind: .library, page: .init(
                rows: [.init(label: InboxImageCopy.swap, icon: "repeat") { page.openWords(key) },
                       .init(label: InboxImageCopy.remove, icon: "delete") { page.remove(key) }],
                addToPlaylist: state.canAddAll ? { page.openPlaylists(key) } : nil,
                elsewhere: state.source != page.coordinator.activeId(),
                leave: { page.leave = true })))
                .environment(model)
                .ySolidSheet()
        }
    }
}

/// The page itself, wherever its parts have to be ([ImagePlan]).
struct InboxImageScreen: View {
    var state: InboxImageScreenState
    var space: ImageSpace
    var looks: ImageLooks
    var page: InboxImagePageModel
    var does: ImageMenuDoes
    var onMenu: (String) -> Void
    /// A text or a link beside the songs was tapped.
    var onCopied: (ImageCopiedUI) -> Void
    var onBack: () -> Void

    @Environment(\.layoutDirection) private var direction
    @Environment(\.dynamicTypeSize) private var typeSize
    @ScaledMetric(relativeTo: .body) private var twoLines: CGFloat = 36
    @ScaledMetric(relativeTo: .headline) private var oneLine: CGFloat = 24
    @ScaledMetric(relativeTo: .body) private var printGrown: CGFloat = InboxMatchPrint.width
    @ScaledMetric(relativeTo: .body) private var printLines: CGFloat = 56

    @State private var stage = ImageStage(at: 0, fresh: nil)
    @State private var big = false
    /// Where the picture was tapped to be enlarged, a share of its height: that stays in sight.
    @State private var looked: CGFloat?
    @State private var falling = ImageFalling()
    @State private var counted = 0
    @State private var stirs = false
    @State private var landedFrom = 0
    /// The window as it was last laid out. Another one (turned, resized): everything is there at once.
    @State private var window: ImageSpace?

    var body: some View {
        let folds = state.mode == .words
        let rowHeight = max(64, twoLines + 24)
        let printsHeight = InboxMatchPrint.width(printGrown) + 14 + printLines + 32
        let tools = ImageToolsLook(key: max(56, oneLine + 24), stacked: !space.wide && typeSize >= .accessibility1)
        let listed = ImageRow.of(state)
        let copied = state.mode == .songs ? state.copied : []
        let hung = state.mode == .songs || folds ? state.hanging : []
        let shut = state.busy || state.mode == .playlists
        let plan = ImagePlan.of(space, state.pictures.map(\.ratio), ImageWants(
            rows: listed.count, rowHeight: rowHeight, extra: hung.isEmpty ? 0 : printsHeight,
            copied: copied.isEmpty ? 0 : max(56, twoLines + 20), tools: shut ? 0 : tools.height,
            bar: state.mode != .fix, big: big && state.mode == .songs, words: folds, dots: state.several))
        // Folded away the list goes, and comes back with what was put on it.
        let rows = plan.folds ? [] : listed
        let prints = plan.folds ? [] : hung
        let place = looks.springs.animation(looks.springs.place)
        let moves = window == nil || window == own(space)
        let rowsDo = ImageRowsDo(page: page, menu: onMenu) { hit, at in
            landedFrom = at
            page.pickHit(hit)
        }
        let _ = stage.take(state, plan, looks.springs)
        ZStack(alignment: .topLeading) {
            Color.clear
            if !state.gone {
                Group {
                    ZStack(alignment: .top) {
                        if !(rows.isEmpty && prints.isEmpty) {
                            InboxImageRows(state: state, rows: rows, prints: prints, rowHeight: rowHeight, printsHeight: printsHeight, looks: looks,
                                           falling: falling, landedFrom: landedFrom, does: rowsDo)
                                .transition(.opacity.animation(looks.springs.animation(looks.springs.close)))
                        }
                    }
                    .environment(\.layoutDirection, direction)
                    .frame(width: plan.columnWidth, height: plan.rowsHeight)
                    .offset(x: plan.columnLeft, y: plan.rowsTop)
                    ZStack {
                        if !copied.isEmpty {
                            InboxImageCopied(things: copied, nudged: state.nudged, looks: looks, page: page, onOpen: onCopied)
                                .transition(.opacity.animation(looks.springs.animation(looks.springs.close)))
                        }
                    }
                    .environment(\.layoutDirection, direction)
                    .frame(width: plan.columnWidth, height: plan.copiedHeight > 0 ? plan.copiedHeight : nil)
                    .offset(x: plan.columnLeft, y: plan.copiedTop)
                    // Over the list: while the picture has all the room, or gives it back, that lies under it.
                    InboxImagePictures(state: state, plan: plan, space: space, stage: stage, looks: looks, big: big, looked: looked)
                    fallingDrops(plan, rows, rowHeight, tools, rowsDo, toList: true)
                    InboxImageTools(state: state, width: plan.toolsWidth, look: tools, beside: space.sideBySide, pastes: state.clip && plan.folds || state.clip && state.mode == .fix,
                                    looks: looks, page: page, does: does)
                        .environment(\.layoutDirection, direction)
                        .scaleEffect(shut ? 0.9 : 1)
                        .opacity(shut ? 0 : 1)
                        .allowsHitTesting(!shut)
                        .accessibilityHidden(shut)
                        .offset(x: plan.toolsLeft, y: plan.toolsTop)
                    fallingDrops(plan, rows, rowHeight, tools, rowsDo, toList: false)
                    InboxImageBar(state: state, width: plan.columnWidth, counted: counted, stirs: stirs, looks: looks, page: page)
                        .environment(\.layoutDirection, direction)
                        .offset(x: plan.columnLeft, y: plan.barTop)
                }
                .animation(moves ? place : nil, value: plan)
                .animation(moves ? place : nil, value: shut)
                .transition(.opacity)
            } else {
                Text(InboxImageCopy.gone)
                    .yoinRole(Tokens.type.bodyLarge)
                    .foregroundStyle(looks.scheme.onSurfaceVariant)
                    .multilineTextAlignment(.center)
                    .padding(32)
                    .frame(width: space.width, height: space.height)
                    .transition(.opacity)
            }
            roundKeys
            toast(plan)
        }
        .environment(\.layoutDirection, .leftToRight)
        .frame(width: space.width, height: space.height, alignment: .topLeading)
        .animation(Yoin.effects, value: state.gone)
        .onChange(of: own(space), initial: true) { _, now in window = now }
        .onChange(of: state.mode) { _, mode in if mode != .songs { big = false } }
        .modifier(Beats(state: state, folds: plan.folds, springs: looks.springs, falling: $falling, counted: $counted, stirs: $stirs))
        .modifier(Announced(state: state))
        .onAppear {
            stage.onTurn = { page.turnTo($0) }
            stage.onSwap = { page.openWords($0) }
            stage.onPick = { page.pickWords($0, on: $1) }
            stage.onBig = { at in
                looked = at
                big.toggle()
            }
        }
        .onChange(of: At(at: state.at, pictures: state.pictures.map(\.id)), initial: true) { was, now in
            // Where one was taken out or put in, the one in view stays or slides in from beside.
            if was == now { stage.at.snap(CGFloat(now.at)) } else { stage.at.go(CGFloat(now.at), looks.springs.place) }
        }
    }

    private struct At: Equatable {
        var at: Int
        var pictures: [String]
    }

    /// The window without what only covers it for a while.
    private func own(_ space: ImageSpace) -> ImageSpace {
        var own = space
        own.bottom = 0
        return own
    }

    private func toast(_ plan: ImagePlan) -> some View {
        ZStack(alignment: .bottom) {
            Color.clear.allowsHitTesting(false)
            if let t = PlaylistActions.shared.toast {
                ToastPill(toast: t)
                    .environment(\.layoutDirection, direction)
                    .padding(.horizontal, 24)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .id(t.id)
            }
        }
        .frame(width: space.width, height: max(0, plan.barTop - 12))
        .animation(Yoin.spatial, value: PlaylistActions.shared.toast)
    }

    // MARK: Falling

    @ViewBuilder
    private func fallingDrops(_ plan: ImagePlan, _ rows: [ImageRow], _ rowHeight: CGFloat, _ tools: ImageToolsLook, _ does: ImageRowsDo,
                              toList: Bool) -> some View {
        let wide = InboxImageTools.field(.words, wordless: false, width: plan.toolsWidth, look: tools)
        let left = plan.toolsLeft + (direction == .rightToLeft ? plan.toolsWidth - wide : 0)
        ForEach(falling.drops.filter { $0.toList == toList }) { drop in
            let i = rows.firstIndex { $0.id == ImageRow.song(drop.key) }
            let last = min(wide, plan.columnWidth * 0.6)
            let to = toList
                ? CGRect(x: plan.columnLeft, y: plan.rowsTop + CGFloat(i ?? 0) * rowHeight, width: plan.columnWidth, height: rowHeight)
                : CGRect(x: plan.columnLeft + (plan.columnWidth - last) / 2, y: plan.barTop + ImageLook.barHeight * 0.2,
                         width: last, height: ImageLook.barHeight * 0.6)
            // One that would land out of sight is there with the rest.
            if toList, to.maxY > plan.rowsTop + plan.rowsHeight + rowHeight / 2 {
                Color.clear.frame(width: 0, height: 0).onAppear { falling.drops.removeAll { $0.id == drop.id } }
            } else {
                ImageFallingDrop(drop: drop, row: toList ? i.map { rows[$0] } : nil,
                                 from: CGRect(x: left, y: plan.toolsTop, width: wide, height: tools.key), to: to, looks: looks, does: does,
                                 direction: direction) { falling.drops.removeAll { $0.id == drop.id } }
            }
        }
    }

    // MARK: The round keys

    /// The two over the picture: back, and into the archive.
    @ViewBuilder private var roundKeys: some View {
        let y = space.top + (space.wide ? 8 : 6)
        let first = space.left + space.edge, last = space.width - space.right - space.edge - 48
        let rtl = direction == .rightToLeft
        // Beside the controls of an iPad's window, not under them.
        let aside = max(0, space.controls + 8 - space.edge) * (space.controls > 0 ? rtl ? -1 : 1 : 0)
        RoundKey(icon: "back", label: InboxCopy.fullBack, scheme: looks.scheme, action: onBack)
            .environment(\.layoutDirection, direction)
            .offset(x: (rtl ? last : first) + aside, y: y)
            .accessibilityIdentifier("inboxImageBack")
        ZStack {
            if !state.gone, state.mode == .songs {
                RoundKey(icon: "folder", label: InboxCopy.archive, scheme: looks.scheme) { page.archive() }
                    .accessibilityIdentifier("inboxImageArchive")
                    .transition(.scale(scale: 0.01).combined(with: .opacity))
            }
        }
        .frame(width: 48, height: 48)
        .animation(looks.springs.animation(looks.springs.place), value: state.mode)
        .offset(x: rtl ? first : last, y: y)
    }

    private struct RoundKey: View {
        var icon: String
        var label: String
        var scheme: CoverScheme
        var action: () -> Void

        var body: some View {
            Button {
                ImageFeel.tick()
                action()
            } label: {
                YoinIcon(icon, size: 24).foregroundStyle(scheme.onSurface)
                    .flipsForRightToLeftLayoutDirection(icon == "back")
                    .frame(width: 48, height: 48).contentShape(.circle)
            }
            .buttonStyle(.plain).pointerHighlight()
            .yGlassEffect(.regular.interactive(), in: .circle)
            .accessibilityLabel(label)
        }
    }
}

/// What ↓ sends off, and what becomes of it: into its row where the list is; else into Done, which counts it once it is there
/// and gives a little under it. One that was on the list already only does that (Android rememberDropping).
private struct Beats: ViewModifier {
    var state: InboxImageScreenState
    var folds: Bool
    var springs: InboxSprings
    @Binding var falling: ImageFalling
    @Binding var counted: Int
    @Binding var stirs: Bool

    private struct Count: Equatable {
        var added: Int
        var still: Bool
        var mode: ImageMode
    }

    func body(content: Content) -> some View {
        content
            .onChange(of: state.dropped) { _, beat in
                guard let beat, !springs.reduced else { return }
                // It is on the list already: that one stirs.
                let there = state.nudged.map { $0.key == beat.key && $0.n == beat.n + 1 } ?? false
                if folds || !there { falling.drops += ImageFalling.drops(beat, toList: !folds) }
            }
            .onChange(of: state.nudged) { _, beat in if beat != nil, folds { stir() } }
            .onChange(of: folds) { falling.drops.removeAll { $0.toList == folds } }
            .onChange(of: Count(added: state.added.count, still: falling.drops.isEmpty, mode: state.mode), initial: true) { _, now in
                // Once Done is pressed it goes as it is.
                guard now.mode == .words, now.still, counted != now.added else { return }
                let more = now.added > counted
                counted = now.added
                if more { stir() }
            }
    }

    private func stir() {
        guard !springs.reduced else { return }
        withAnimation(springs.animation(springs.quick)) { stirs = true }
        Task {
            await GlideClock.shared.beat(160)
            withAnimation(springs.animation(springs.place)) { stirs = false }
        }
    }
}

/// What a song looked for came to, said once as it is known: whoever can't see the row change hears it.
private struct Announced: ViewModifier {
    var state: InboxImageScreenState

    func body(content: Content) -> some View {
        content
            .onChange(of: state.nudged) { _, beat in
                // Sent to the list again while that is out of sight.
                guard state.mode == .words, let song = state.songs.first(where: { $0.key == beat?.key }) else { return }
                UIAccessibility.post(notification: .announcement, argument: "\(song.words), \(InboxImageCopy.there)")
            }
            .onChange(of: state.songs) { was, now in
                let said = InboxImageScreenState.news(was, now)
                if !said.isEmpty { UIAccessibility.post(notification: .announcement, argument: said) }
            }
    }
}

extension InboxImageScreenState {
    /// What became of the songs that were being looked for.
    static func news(_ was: [ImageSongUI], _ now: [ImageSongUI]) -> String {
        let looking = Set(was.filter { $0.state == .looking }.map(\.key))
        return now.filter { looking.contains($0.key) }.compactMap { song in
            switch song.state {
            case .found: [song.title, song.artist ?? ""].filter { !$0.isEmpty }.joined(separator: ", ")
            case .review: "\(song.words), \(InboxImageCopy.unsure)"
            case .notFound: "\(song.words), \(InboxImageCopy.notFound)"
            default: nil
            }
        }.joined(separator: ", ")
    }
}
