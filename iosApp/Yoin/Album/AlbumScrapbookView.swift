import SwiftUI
import YoinShared

/// Album page 2, the scrapbook (Android detail/AlbumScrapbookPage.kt,
/// AlbumScrapbook.kt), phone width = one lane, every piece a full-width row
/// 28 pt apart on dot paper. Order: opening cluster (cover + emblem, title,
/// the credits line, review, the album's notes as stickies) → the album's About
/// (AlbumAboutCard.swift) → per track in order: a cluster for tracks
/// with notes or the best score, contact sheets of two for score-only runs →
/// receipt. Tilts come from an FNV-1a hash of "albumId/key" (shared Kotlin; graphics only;
/// layout stays square). A server album shows the listener's own records
/// (AlbumMemoryStore, NotesStore, LocalRatings — filled here or by cloud sync
/// from Android); the mock library keeps its hand-set stand-ins.
///
/// While the pager drags, each piece trails by its depth × 12 % of the page
/// and leans 3° further, settling to its own angle (Android scrapLayer). The
/// page scrolls under the album header with the system's soft scroll edge.
struct AlbumScrapbookView: View {
    var album: Album
    /// The album's plays in Yoin (Data/History); nil = the mock's hand-set ones.
    var plays: LibraryStore.AlbumHistory? = nil
    /// Album links: the copies linked to this album, whose records the page shows too (AlbumLinkMerge), and the hint
    /// offering one when this album holds nothing yet. Values from the host (read once per link change).
    var linked: [AlbumLinkedCopy] = []
    var linkHint: AlbumLinkHint? = nil
    var settled: Bool

    /// The album header's height: the page scrolls under it.
    var topInset: CGFloat = 0
    /// The pager as the pieces read it: 0 settled here, 1 a page away.
    var pageOffset: CGFloat = 0
    var pageWidth: CGFloat = 402
    /// The hero cover is flying here: this page's cover waits hidden until it lands.
    var coverInFlight = false
    /// When `motion` is provided, cover-flight visibility tracks `motion.coverInFlight` directly.
    var coverFlies = false
    /// Isolated pager motion state so 120Hz drags don't rebuild the scrapbook body.
    var motion: AlbumDetailMotionState? = nil
    /// The hero's cover flying in under this page (`AlbumFlyingCover.inFlight`, in the album page's space): the
    /// paper leaves it bare. Read while the paper draws only.
    var coverHole: (() -> AlbumCoverHole?)? = nil
    /// Opens the album's rate + review sheet (the review clipping, the blank pen).
    var onEditReview: (() -> Void)? = nil
    /// The cover's resting rect in `space` and its tilt (the flight's target).
    var onCoverPlaced: (CGRect, Double) -> Void = { _, _ in }
    /// The tip page's demo phone: this made-up album's records and About (nothing read from or written to the
    /// account, no AI asked), and the About card's tap told instead of opening the sheet.
    var demo: ScrapbookDemo? = nil

    /// The coordinate space the cover reports in; the host names it.
    static let space = "albumScrapbook"

    /// A top safe-area bar that only holds room for the album header (which
    /// floats above, outside the scroll view). Not `Color.clear`: an empty bar
    /// draws no scroll edge effect. Under half a step of a screen's 255, or its
    /// foot is a line across the page (at 0.01 it was, in dark).
    static func edgeBar(height: CGFloat) -> some View {
        Rectangle().fill(.white.opacity(0.002)).frame(height: height).allowsHitTesting(false)
    }
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(AppModel.self) private var model
    /// The ticket whose track sheet is open (Android ScrapSheetOpen).
    @State private var trackSheet: ScrapSheetOpen?
    /// In the window (a page being set up off screen never takes a focus request).
    @State private var onScreen = false
    /// The Memory title being renamed in place (Android OpeningTitle).
    @State private var renaming = false
    @State private var titleDraft = ""
    @FocusState private var titleFocused: Bool
    /// The stamp (Android CoverWithEmblem, D3 §8): once per album page, the
    /// emblem's award plays when the pager comes to rest here; until then it
    /// waits uncut. No haptics on the album page (D3 §11.12).
    @State private var stamped = false
    /// View in Scrapbook's song: scrolled to, then [pulsed] while it swells.
    @State private var pointedOut: MediaId?
    @State private var pulsed: MediaId?
    @State private var award: ScoreEmblemAward?
    /// The album sticky being written in place (Android StickyEditing): nil, `ScrapStickyRules.new` (the
    /// dashed sticky or bare paper), or the id of the note being edited; [stickyDraft] holds its words.
    @State private var stickyOpen: String?
    @State private var stickyDraft = ""
    /// The scroll view's visible height: the paper reaches the bottom, so bare paper takes a tap anywhere.
    @State private var paperMinHeight: CGFloat = 0
    /// The album's About sheet (the About card's tap, or the ✦ circle's).
    @State private var aboutSheetOpen = false
    /// This page already asked for the album's About (once per visit; the cache answers after).
    @State private var aboutEnsured = false
    /// What came of writing the About again, said in the open sheet ("<service> had nothing new").
    @State private var aboutNotice: String?
    /// The hint answered (its other album's id): it folds away first, then the answer is written (Android).
    @State private var hintAnswered: String?
    /// The opening cluster's scroll id (a tap on bare paper brings the new sticky into view).
    private static let openingID = "scrap-opening"

    private var s: CoverScheme { CoverScheme(album: album, dark: colorScheme == .dark) }
    /// The Ask cards', About card's and fact tags' roles (calmed in a dark theme whose tertiary container is bright).
    private var aboutRoles: AlbumAboutRoles { s.about }

    /// The Memory title's serif (Android FontFamily.Serif), 22 SemiBold.
    private static let titleFont: UIFont = {
        let base = UIFont.systemFont(ofSize: 22, weight: .semibold)
        return base.fontDescriptor.withDesign(.serif).map { UIFont(descriptor: $0, size: 22) } ?? base
    }()

    // MARK: Records

    private struct Note { var time: String; var text: String; var positionMs: Int64? = nil; var id: String? = nil }

    /// The mock library: hand-set records (screenshots); a server album: the listener's own.
    private var isMock: Bool { album.id.provider == "mock" || demo != nil }
    private var provider: String { album.id.provider }
    private var memories: AlbumMemoryStore { .shared }

    /// Android scrapTitle: the listener's title, else the AI's; nil = none yet.
    private var memoryTitle: String? {
        if demo != nil { return nil }
        return isMock ? String(localized: "Paper moons and late buses")
            : linked.isEmpty ? memories.memoryTitle(provider: provider, albumId: album.id.rawId)
            : AlbumLinkMerge.memoryTitle(album, linked: linked, memories: memories)
    }
    private var review: String? {
        if let demo { return demo.review }
        if isMock {
            return "Warm even on the cold tracks. The middle stretch from 余韻 to Kites in July is the reason I keep coming back; it sounds like the walk home after the last train."
        }
        return AlbumLinkMerge.review(album, linked: linked, memories: memories)?.text
    }
    /// When the review was written (Android reviewAt: "Today", "Oct 5"…).
    private var reviewAt: String? {
        if demo != nil { return nil }
        if isMock { return "Yesterday" }
        guard let at = AlbumLinkMerge.review(album, linked: linked, memories: memories)?.at else { return nil }
        return HomeHistory.relativeDay(at, now: Int64(Date().timeIntervalSince1970 * 1000))
    }
    /// The album's notes (Android album_notes, synced as `album_note`), oldest first; the mock's hand-set one.
    private var albumNotes: [AlbumNote] {
        if demo != nil { return [] }
        if isMock {
            return [AlbumNote(id: "mock-albumnote", provider: provider, albumId: album.id.rawId,
                              content: String(localized: "Bought on a rainy Tuesday in Shimokitazawa."),
                              createdAt: 0, updatedAt: 0, albumName: album.title, artist: album.artist)]
        }
        return AlbumLinkMerge.albumNotes(album, linked: linked)
    }
    /// Every album note as a sticky, leaning against the review and then each other (Android buildAlbumScrapbook).
    private var stickies: [ScrapSticky] {
        ScrapStickyRules.stickies(albumNotes, reviewTilt: tilt("review", Tilt.paper)) { tilt($0, Tilt.paper) }
    }
    /// Stickies are written here on a real album (the mock's stand-in is for screenshots).
    private var stickiesEditable: Bool { !isMock }

    private func notes(_ t: Track) -> [Note]? {
        if let demo { return demo.notes[t.number].map { [Note(time: $0.time, text: $0.text)] } }
        if isMock {
            switch t.number {
            case 3: return [Note(time: "1:14", text: String(localized: "The echo stays after the song is gone")),
                            Note(time: "2:40", text: String(localized: "That piano drop, every single time"))]
            case 9: return [Note(time: "0:52", text: String(localized: "Sounds like a harbor at 6 a.m."))]
            default: return nil
            }
        }
        let list = AlbumLinkMerge.notes(t, linked: linked)
        return list.isEmpty ? nil : list.map {
            Note(time: $0.positionMs.map(NotesStore.formatPosition) ?? "", text: $0.content, positionMs: $0.positionMs,
                 id: $0.id)
        }
    }

    /// The song's questions, About paragraph and facts on the paper (Android buildAlbumScrapbook).
    private func about(_ t: Track) -> ScrapAboutPieces {
        #if DEBUG
        // `-aboutDemo` files About rows under the mock song: page 2 shows them (screenshots).
        let demo = SongAboutDemo.mode != nil
        #else
        let demo = false
        #endif
        guard !isMock || demo else { return .none }
        return ScrapAboutPieces.of(AlbumLinkMerge.aboutEntries(t, album: album, linked: linked))
    }

    /// The listener's own papers (review, stickies, track notes; 51 2026-11-25): primaryContainer with its words
    /// and every mark on it in onPrimaryContainer at full strength (≥ 4.5:1 on every cover, AlbumAboutTests).
    static func paperInk(_ s: CoverScheme) -> (paper: Color, text: Color) { (s.primaryContainer, s.onPrimaryContainer) }

    // MARK: Album About (Android AlbumAbout.kt, AlbumAboutCard.kt)

    /// The album as About reads it (DEBUG `-albumAboutDemo`: the mock album with a label and dates).
    private var aboutAlbum: Album {
        #if DEBUG
        return AlbumAboutDemo.decorate(album)
        #else
        return album
        #endif
    }
    /// The mock album has no About of its own (only `-albumAboutDemo` files one).
    private var aboutShown: Bool {
        if demo != nil { return true }
        #if DEBUG
        if AlbumAboutDemo.mode != nil { return true }
        #endif
        return !isMock
    }
    private var aboutContent: AlbumAboutContent {
        if let demo { return demo.about }
        return aboutShown ? AlbumLinkMerge.aboutContent(album, linked: linked) : YoinAlbumAbout.shared.content(rows: [])
    }
    /// The credits line's items: the service's label and dates first, then the AI's credits.
    private func creditItems(_ content: AlbumAboutContent) -> [AlbumCreditItem] {
        aboutShown ? AlbumCredits.items(aboutAlbum, ai: content.credits) : []
    }
    private func aboutPiece(_ content: AlbumAboutContent) -> AlbumAboutPiece? {
        guard aboutShown else { return nil }
        return AlbumAboutPiece.of(content, serviceNotes: aboutAlbum.editorialNotes,
                                  writing: AlbumAboutLoader.shared.isWriting(album))
    }

    /// Android `ensureAlbumAbout`: once the pager rests here, the album's About is written if it never was (once per
    /// visit; cached after that). Not without a key: no card flashing the AI's dots on the way to nothing.
    private func ensureAbout() {
        guard settled, !aboutEnsured, !isMock else { return }
        aboutEnsured = true
        let loader = AlbumAboutLoader.shared
        // A linked copy's About already shown stands in (Android: the merged page has one).
        guard loader.isAiReady, !AlbumLinkMerge.aboutContent(album, linked: linked).generated else { return }
        let target = album
        Task { await loader.ensure(target) }
    }

    /// The sheet's Regenerate: "Regenerated · Undo" in the toast; "<service> had nothing new" or why it failed in
    /// the sheet when it is open, else in the toast.
    private func regenerateAbout() {
        aboutNotice = nil
        let target = aboutAlbum
        let name = AiProviderName.current
        Task {
            guard let result = await AlbumAboutLoader.shared.regenerate(target) else { return }
            let notice: String
            switch result {
            case .success(let before):
                PlaylistActions.shared.show(String(localized: "Regenerated"),
                                            action: .init(label: String(localized: "Undo")) {
                                                AlbumAboutLoader.shared.restore(before)
                                            })
                return
            case .nothingNew: notice = AiProviderName.copy(String(localized: "%@ had nothing new"), name)
            case .apiKeyMissing: notice = AiProviderName.copy(String(localized: "%@ API key missing"), name)
            case .error: notice = AiProviderName.copy(String(localized: "%@ couldn't answer. Try again."), name)
            }
            if aboutSheetOpen {
                withAnimation(Yoin.spatial) { aboutNotice = notice }
            } else {
                PlaylistActions.shared.show(notice)
            }
        }
    }

    /// The sheet's ask field: the answer joins the album's About; a failure is told in the toast.
    private func askAbout(_ question: String) {
        let name = AiProviderName.current
        AlbumAboutLoader.shared.ask(aboutAlbum, question: question) { keyMissing in
            PlaylistActions.shared.show(keyMissing
                ? AiProviderName.copy(String(localized: "%@ API key missing"), name)
                : AiProviderName.copy(String(localized: "%@ couldn't answer. Try again."), name))
        }
    }

    /// The About piece after the opening cluster (Android ScrapPiece.AlbumAbout): the paragraph card (the shimmering
    /// lines while it is first written, then the text drawing in, in the same card), the newest question, or the ✦
    /// circle. Changing form crossfades with the height on the spatial spring (the paper's own animation).
    @ViewBuilder
    private func aboutPieceView(_ piece: AlbumAboutPiece) -> some View {
        let tiltValue = tilt("albumabout", Tilt.card)
        switch piece.paperForm {
        case .card:
            // One card for writing and written, so the text reveals in place (AboutReveal), never a swap.
            let text: String? = if case .paragraph(let t, _, _) = piece { t } else { nil }
            let asks: [AlbumAboutAsk] = if case .paragraph(_, _, let a) = piece { a } else { [] }
            AlbumAboutParagraphCard(text: text, fromService: piece.fromService, hasQuestions: !asks.isEmpty,
                                    albumName: album.title, scheme: s) { if text != nil { openAbout() } }
                .demoTarget("aboutCard")
                .frame(maxWidth: AlbumAboutLayout.cardMaxWidth, alignment: .leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                .modifier(layer(tiltValue, depth: 0.35))
                .transition(.opacity)
        case .ask:
            // No paragraph, but questions about the album: the newest as the Ask index card songs get.
            if case .questions(let asks) = piece, let ask = asks.first {
                askIndexCard(question: ask.question, title: ask.title, answer: ask.answer, more: asks.count - 1,
                             tiltValue: tiltValue, subject: album.title) { openAbout() }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .transition(.opacity)
            }
        case .empty:
            AlbumAboutEmptyMark(scheme: s) { openAbout() }
                .frame(maxWidth: .infinity, alignment: .leading)
                .transition(.opacity)
        }
    }

    /// A ticket's tap (Android onSongClick): the album from this song; a note's from its moment. The
    /// song already current isn't restarted: it seeks there and plays on.
    private func play(_ t: Track, at ms: Int64? = nil) {
        guard !isMock, let index = album.tracks.firstIndex(where: { $0.id == t.id }) else { return }
        let current = model.player.currentTrack?.id == t.id.rawId
        if !current {
            model.play(album.tracks.map { PlaylistEntry(album: album, track: $0) }, startAt: index)
        }
        if let ms { model.player.seek(to: Double(ms) / 1000) }
        if current { model.player.resume() }
    }
    private func starred(_ t: Track) -> Bool { isMock ? [2, 3].contains(t.number) : t.starred }
    /// The Bun's inputs from the local stores (AlbumBun: what page 1 reads too).
    private var bun: AlbumBun {
        if demo != nil { return AlbumBun(albumRating: album.rating, trackScores: album.tracks.map(\.rating)) }
        return AlbumBun.of(album, memories: memories, linked: linked)
    }

    /// The About card's tap: its sheet (the demo phone's own, there).
    private func openAbout() {
        if let demo { demo.onOpenAbout() } else { aboutSheetOpen = true }
    }
    /// The track's score: this device's (or a synced) rating; Android never shows the server's here.
    private func score(_ t: Track, in scores: [Double?]) -> Double? {
        guard let i = album.tracks.firstIndex(where: { $0.id == t.id }), scores.indices.contains(i) else { return nil }
        return scores[i]
    }
    /// The song's plays in Yoin (Android AlbumScrapbookData.playCounts: the local history, linked copies' added),
    /// not the server's count: Spotify and Apple Music have none, so every ticket read "0 plays". Signed out
    /// (no history) the server's count stands in.
    private func playCount(_ t: Track) -> Int {
        if isMock { return t.number * 3 + 5 }
        if let plays { return plays.songPlays[t.id.rawId] ?? 0 }
        return t.playCount ?? 0
    }
    /// The album's own score: the synced album rating (Android album_ratings).
    private var albumScore: Double? { bun.albumRating }
    private var averageScore: Double? { bun.average }

    var body: some View {
        let currentBun = bun
        let trackScores = currentBun.trackScores
        let bestTrackId = bestTrack(in: trackScores)?.id
        let builtBlocks = blocks(trackScores: trackScores, bestTrackId: bestTrackId)
        let emblemKey = "\(currentBun.score)|\(currentBun.kind)|\(currentBun.rated)"
        let about = aboutContent
        let credits = creditItems(about)
        let piece = aboutPiece(about)
        ScrollViewReader { proxy in
        ScrollView {
            VStack(alignment: .leading, spacing: Tokens.detail.SCRAPBOOK_PIECE_GAP.cg) {
                opening(bun: currentBun, credits: credits)
                    .id(Self.openingID)
                // Album links, right under the opening: the hint (at most one), or the linked page's quiet line.
                if let linkHint, hintAnswered != linkHint.albumId {
                    linkHintCard(linkHint)
                        .transition(.asymmetric(insertion: .opacity.combined(with: .scale(scale: 0.96, anchor: .top)),
                                                removal: .opacity.combined(with: .scale(scale: 0.9, anchor: .top))))
                }
                if linked.contains(where: { $0.name.nonBlank != nil }) {
                    AlbumLinkedLine(copies: linked.filter { $0.name.nonBlank != nil }, scheme: s)
                        .transition(.opacity)
                }
                // The album's About: after the opening, before the tracks (owner + Carbon 2026-11-25).
                // A card the AI starts on while the page is open grows into the paper (the tickets under it move
                // down); a first try that fails folds it away (the piece leaves the book). A cached one just shows.
                if let piece {
                    aboutPieceView(piece)
                        .transition(piece == .pending ? AboutPresence.transition(reduceMotion: reduceMotion) : .opacity)
                }
                ForEach(Array(builtBlocks.enumerated()), id: \.element.id) { i, b in
                    block(b, mirrored: (i + mirrorSeed).isMultiple(of: 2),
                          trackScores: trackScores, bestTrackId: bestTrackId)
                        .transition(reduceMotion ? .opacity : .opacity.combined(with: .scale(scale: 0.96)))
                }
                // Android: the receipt only once the album has played here.
                if plays.map({ $0.playCount > 0 }) ?? true {
                    receipt(trackScores: trackScores, albumAsks: about.asks.count)
                        .frame(maxWidth: .infinity)
                }
                // Android: the page's last block, the writings elsewhere that mention this album or its songs.
                backlinks
            }
            .padding(.horizontal, 16)
            .padding(.top, 4)
            .padding(.bottom, 112)
            .animation(Yoin.spatial, value: piece)
            // A note or the album's best score regroups the tickets: they make room, not swap places.
            .animation(reduceMotion ? Yoin.effects : Yoin.spatial, value: pieceKeys(builtBlocks))
            .animation(Yoin.spatial, value: linkHint)
            .animation(Yoin.spatial, value: linked.map(\.albumId))
            .frame(minHeight: paperMinHeight, alignment: .top)
            .background {
                // None of its dots on the hero's cover flying in under the page (Android dottedPaper's hole).
                DotPaper(color: s.outlineVariant.opacity(colorScheme == .dark ? 0.35 : 0.45),
                         hole: coverHole, holeSpace: AlbumDetailView.pageSpace)
                    .contentShape(.rect)
                    // A tap on bare paper starts an album note at the top (Android prototype scenario 5);
                    // the pieces take their own taps first.
                    .onTapGesture {
                        guard stickiesEditable, stickyOpen == nil else { return }
                        startNewSticky()
                        withAnimation(Yoin.spatial) { proxy.scrollTo(Self.openingID, anchor: .top) }
                    }
            }
        }
        .onScrollGeometryChange(for: CGFloat.self) { g in
            g.containerSize.height - g.contentInsets.top - g.contentInsets.bottom
        } action: { _, height in
            paperMinHeight = max(0, height)
        }
        .scrollIndicators(.hidden)
        // The header's room as a bar: pieces fade under the status bar with
        // the system's soft edge; the host lays the page's
        // colour behind the header's lines (AlbumHeaderEdge). Its foot is as soft under the shell's bar.
        .scrollEdgeEffectStyle(.soft, for: [.top, .bottom])
        .safeAreaBar(edge: .top) { Self.edgeBar(height: topInset) }
        .defaultScrollAnchor(LaunchConfig.screen == "album-scrapbook-bottom" ? .bottom : .top)
        .onChange(of: emblemKey, initial: true) { _, _ in
            // Built from the emblem's own inputs; rebuilt (at rest once stamped) when they change.
            let a = ScoreEmblemAward(score: currentBun.score, kind: currentBun.kind, rated: currentBun.rated,
                                     size: Tokens.detail.SCRAPBOOK_BADGE.cg, haptics: false)
            if !stamped { a.setPending(true) }
            award = a
            stampIfSettled()
        }
        .onChange(of: settled) { _, _ in
            stampIfSettled()
            openFocus()
            ensureAbout()
            #if DEBUG
            openAboutDemoSheet()
            #endif
        }
        .onAppear {
            onScreen = true
            openFocus()
            ensureAbout()
            #if DEBUG
            AlbumAboutDemo.seed(aboutAlbum)
            openAboutDemoSheet()
            #endif
            #if DEBUG
            openNotesDemo()
            #endif
        }
        .onDisappear { onScreen = false }
        .onChange(of: ScrapbookFocusRequest.shared.pending) { _, _ in openFocus() }
        .onChange(of: ScrapbookFocusRequest.shared.pendingAlbum) { _, _ in openFocus() }
        .onChange(of: album.tracks.map(\.id)) { _, _ in
            openFocus()
            #if DEBUG
            openNotesDemo()
            #endif
        }
        .onChange(of: pointedOut) { _, id in
            // View in Scrapbook: the song's piece comes into view and swells a touch, then settles.
            guard let id else { return }
            withAnimation(Yoin.spatial) { proxy.scrollTo(id, anchor: UnitPoint(x: 0.5, y: 0.3)) }
            Task {
                try? await Task.sleep(for: .milliseconds(650))
                withAnimation(Yoin.spatial) { pulsed = id }
                try? await Task.sleep(for: .milliseconds(320))
                withAnimation(Yoin.spatial) { pulsed = nil }
                pointedOut = nil
            }
        }
        .sheet(item: $trackSheet) { open in
            ScrapTrackSheet(track: open.track, album: album, scheme: s, store: model.store,
                            scoreEditable: !isMock, initialEditing: open.editing, initialTab: open.tab,
                            initialNote: open.note, onPlayFrom: { ms in play(open.track, at: ms) })
                .reportsSheetRise()
                .ySolidSheet(s.surfaceContainerLow)
        }
        .sheet(isPresented: $aboutSheetOpen, onDismiss: { aboutNotice = nil }) {
            AlbumAboutSheet(album: aboutAlbum, content: aboutContent, piece: aboutPiece(aboutContent),
                            credits: creditItems(aboutContent), scheme: s, notice: aboutNotice,
                            onRegenerate: regenerateAbout, onAsk: askAbout)
                .reportsSheetRise()
                // Always opaque (not the system glass `ySolidSheet` leaves on): the receipt and the paragraph are
                // reading text, and the page's tertiary About card right under the sheet bled through them.
                .presentationBackground(s.surfaceContainerLow)
        }
        }
    }

    #if DEBUG
    /// `-scrapNotesDemo …`: the first song's sheet on Notes, once the tracks are here (ScrapNotesTab.swift).
    private func openNotesDemo() {
        guard !isMock || ScrapNotesDemo.onMock, ScrapNotesDemo.mode != nil, trackSheet == nil else { return }
        Task {
            try? await Task.sleep(for: .milliseconds(isMock ? 1_600 : 0))
            // On the mock the page is there at once: seed only once this copy of it is on screen and settled.
            guard onScreen, trackSheet == nil, let t = ScrapNotesDemo.seed(album, store: model.store) else { return }
            try? await Task.sleep(for: .milliseconds(900))
            trackSheet = ScrapSheetOpen(track: t, tab: .notes)
        }
    }

    /// `-albumAboutSheet YES`: the About sheet opens once the page has settled here.
    private func openAboutDemoSheet() {
        guard settled, AlbumAboutDemo.opensSheet, AlbumAboutDemo.mode != nil, !aboutSheetOpen else { return }
        Task {
            try? await Task.sleep(for: .milliseconds(900))
            aboutSheetOpen = true
        }
    }
    #endif

    /// Now Playing's "Manage in Scrapbook" (ScrapbookFocusRequest): once the
    /// pager has come to rest here, the song's sheet opens at that row's editor.
    /// A note's album mention wanted just this page: it is taken and that's all.
    private func openFocus() {
        let request = ScrapbookFocusRequest.shared
        guard settled, request.pending != nil || request.pendingAlbum != nil else { return }
        // Next turn: a sheet state written during the page's first update is dropped.
        Task {
            guard onScreen else { return }
            _ = request.takeAlbum(album.id)
            guard let focus = request.take(for: album.tracks.map(\.id)),
                  let t = album.tracks.first(where: { $0.id == focus.songId }) else { return }
            guard focus.openSheet else { return pointedOut = t.id }
            trackSheet = ScrapSheetOpen(track: t, editing: focus.edit)
        }
    }

    // MARK: Album links

    /// The hint, leaning half the paper's tilt (Android `tilt("linkhint") / 2`). An answer folds it away first
    /// (spatial spring), then writes: 链接起来 links the two, 不是同一张 remembers the pair.
    private func linkHintCard(_ hint: AlbumLinkHint) -> some View {
        AlbumLinkHintCard(hint: hint, scheme: s,
                          onLink: { answerHint(hint, link: true) },
                          onDismiss: { answerHint(hint, link: false) })
            .frame(maxWidth: .infinity, alignment: .leading)
            .modifier(layer(tilt("linkhint", Tilt.paper) / 2, depth: 0.35))
    }

    private func answerHint(_ hint: AlbumLinkHint, link: Bool) {
        guard hintAnswered != hint.albumId, !isMock else { return }
        withAnimation(Yoin.spatial) { hintAnswered = hint.albumId }
        let target = album
        Task {
            try? await Task.sleep(for: .milliseconds(360))
            if link {
                AlbumLinkCenter.shared.link(target, to: hint.albumId)
            } else {
                AlbumLinkCenter.shared.dismissHint(target, otherId: hint.albumId)
            }
        }
    }

    // MARK: Stamp

    private var emblemKind: ScoreEmblem.Kind { bun.kind }
    private var emblemScore: Double { bun.score }
    private var emblemRated: [Bool] { bun.rated }
    private var awardKey: String { "\(emblemScore)|\(emblemKind)|\(emblemRated)" }

    private func stampIfSettled() {
        guard settled, !stamped, let award else { return }
        award.play()
        stamped = true
    }

    // MARK: Opening cluster

    private func opening(bun currentBun: AlbumBun, credits: [AlbumCreditItem]) -> some View {
        let kind = currentBun.kind
        let emblemScore = currentBun.score
        let emblemRated = currentBun.rated
        let cover = Tokens.detail.SCRAPBOOK_COVER.cg
        let badge = Tokens.detail.SCRAPBOOK_BADGE.cg
        let overhangX = Tokens.detail.SCRAPBOOK_BADGE_OVERHANG_X.cg
        // A Spotify cover: the stamp beside it, level with its foot (CoverMarks).
        let onCover = CoverMarks.onCover(provider: provider)
        let stampX = onCover ? overhangX * badge : badge + CoverMarks.gap
        return VStack(alignment: .leading, spacing: 4) {
            HStack(alignment: .top, spacing: 0) {
                ZStack(alignment: .bottomTrailing) {
                    // Where the hero's cover lands: the slot's resting rect,
                    // measured outside the piece's own drift and tilt (Android
                    // restRect), so the target holds still while the pager moves.
                    Color.clear
                        .frame(width: cover, height: cover)
                        .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(Self.space)) } action: {
                            onCoverPlaced($0, tilt("cover", Tilt.cover))
                        }
                        .overlay {
                            CoverArt(palette: album.palette, cornerRadius: 0, seed: album.seed)
                                .frame(width: cover, height: cover)
                                .clipShape(.rect(cornerRadius: Tokens.shape.HERO.cg, style: .continuous))
                                // Hidden until the hero's cover has landed: one cover on screen, never two.
                                .modifier(ScrapCoverFlightOpacity(motion: motion, coverFlies: coverFlies,
                                                                  fallbackInFlight: coverInFlight))
                                .modifier(layer(tilt("cover", Tilt.cover), depth: 0.25))
                        }
                        .frame(width: cover, height: cover + Tokens.detail.SCRAPBOOK_BADGE_OVERHANG_Y.cg * badge, alignment: .top)
                    ScoreEmblem(score: emblemScore, kind: kind, rated: emblemRated,
                                palette: album.palette, size: badge,
                                // nothing rated: the empty mould, no ceremony (GrooveScript tier 0)
                                award: kind == .unrated ? nil : award, onCover: onCover)
                        .offset(x: stampX)
                        .modifier(layer(0, depth: 0.6))
                }
                Spacer().frame(width: stampX + 8)
                VStack(alignment: .leading, spacing: 0) {
                    // OpeningTitle: the serif (a title someone or the AI wrote),
                    // 22 SemiBold, line 1.25 em (27.5).
                    if let memoryTitle {
                        openingTitle(memoryTitle)
                    }
                    // The credits line, where Last Play was (owner + Carbon 2026-11-25: Last Play stays on page 1
                    // and on the receipt); with no title yet it still sits beside the cover.
                    AlbumCreditsLineView(items: credits, scheme: s)
                        .padding(.top, memoryTitle != nil ? 12 : 0)
                }
                .padding(.top, 4)
            }
            // Air above the cover and the title beside it (51, 2026-11-25: the header breathes).
            .padding(.top, AlbumAboutLayout.openingTopGap)
            // Title present → the review goes below, full width.
            if let review {
            Button {
                guard !NoteMentions.shared.recentlyOpened() else { return }
                onEditReview?()
            } label: {
            VStack(alignment: .leading, spacing: 6) {
                // ReviewClipping: GSF 15, line 1.55 em; its date in labelMedium.
                let ink = Self.paperInk(s)
                NoteMarkupText(text: review, size: 15, mentionColor: ink.text, glyphColor: ink.text)
                    .lineSpacing(YoinType.lineSpacing(size: 15, lineHeight: 15 * 1.55))
                    .foregroundStyle(ink.text)
                if let reviewAt {
                    Text(reviewAt)
                        .yoinRole(Tokens.type.labelMedium)
                        .foregroundStyle(ink.text)
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Self.paperInk(s).paper, in: .rect(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
            .contentShape(.rect(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
            }
            .buttonStyle(.plain).pointerHighlight()
            // Not `.disabled`: a disabled button fades its label, and the listener's words stay at full ink.
            .allowsHitTesting(!isMock && onEditReview != nil)
            .accessibilityLabel("Edit comment")
            .modifier(layer(tilt("review", Tilt.paper), depth: 0.35))
            } else if !isMock, let onEditReview {
                // BlankReview: a 48 dashed circle with the pen, at the row's start.
                Button(action: onEditReview) {
                    YoinIcon("edit", size: 20)
                        .foregroundStyle(s.onSurface)
                        .frame(width: 48, height: 48)
                        .overlay {
                            Circle().strokeBorder(s.outline, style: StrokeStyle(lineWidth: 1.5, dash: [5, 5]))
                        }
                        .contentShape(.circle)
                }
                .buttonStyle(PressScale())
                .accessibilityLabel("Write a comment")
                .modifier(layer(tilt("review", Tilt.paper), depth: 0.35))
                .padding(.top, 8)
            }
            // The album's notes: a sticky each, then the dashed one to write the next (Android StickyPile); a
            // row of their own on the end side, 72 % of the width (at most 280), tucked 6 over the review.
            if stickiesEditable || !stickies.isEmpty {
                stickyPile
                    .frame(width: min(0.72 * max(0, pageWidth - 32), Tokens.detail.SCRAPBOOK_STICKY_MAX_WIDTH.cg),
                           alignment: .leading)
                    .frame(maxWidth: .infinity, alignment: .trailing)
                    .padding(.top, -Tokens.detail.SCRAPBOOK_STICKY_TUCK.cg)
            }
        }
    }

    // MARK: Album stickies (Android AlbumScrapbookNotes.kt)

    /// The stickies, oldest first, and the dashed sticky (or an editor in place of one).
    private var stickyPile: some View {
        VStack(alignment: .leading, spacing: 10) {
            ForEach(stickies) { sticky in
                if stickyOpen == sticky.noteId {
                    ScrapStickyEditor(text: $stickyDraft, scheme: s,
                                      onSave: { saveSticky(sticky.noteId) }, onCancel: closeSticky)
                        .modifier(layer(sticky.tilt * 0.4, depth: 0.45))
                } else if stickiesEditable {
                    let words = NoteMarkupRender.words(sticky.text)
                    Button { openSticky(sticky) } label: {
                        ScrapStickyCard(text: sticky.text, scheme: s,
                                        onToggleChecklist: { NoteChecklist.toggleAlbumNote(sticky.noteId, line: $0) })
                    }
                        .buttonStyle(.plain).pointerHighlight()
                        .accessibilityLabel(Text("Album note: \(words)"))
                        .accessibilityHint(Text("Edit album note: \(words)"))
                        .modifier(layer(sticky.tilt, depth: 0.45))
                } else {
                    // The mock's stand-in: looked at, not written (no dimmed, disabled button).
                    ScrapStickyCard(text: sticky.text, scheme: s)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(Text("Album note: \(NoteMarkupRender.words(sticky.text))"))
                        .modifier(layer(sticky.tilt, depth: 0.45))
                }
            }
            if stickyOpen == ScrapStickyRules.new {
                // Android: a new sticky's editor leans 0.6°, at 0.4 of it while open.
                ScrapStickyEditor(text: $stickyDraft, scheme: s,
                                  onSave: { saveSticky(ScrapStickyRules.new) }, onCancel: closeSticky)
                    .modifier(layer(0.6 * 0.4, depth: 0.45))
            } else if stickyOpen == nil, stickiesEditable {
                DashedSticky(scheme: s, action: startNewSticky)
            }
        }
        .animation(Yoin.spatial, value: stickyOpen)
        .animation(Yoin.spatial, value: stickies)
    }

    private func startNewSticky() {
        guard stickiesEditable else { return }
        stickyDraft = ""
        withAnimation(Yoin.spatial) { stickyOpen = ScrapStickyRules.new }
    }

    /// A sticky opens in place with its words (another open sticky closes, unsaved, as on Android).
    private func openSticky(_ sticky: ScrapSticky) {
        guard stickiesEditable, stickyOpen != sticky.noteId else { return }
        stickyDraft = sticky.text
        withAnimation(Yoin.spatial) { stickyOpen = sticky.noteId }
    }

    private func closeSticky() {
        withAnimation(Yoin.spatial) { stickyOpen = nil }
    }

    /// Saves the open sticky (Android stickySave + the page's notice): a new note, new words, or a delete
    /// with Undo. A write that didn't reach the disk keeps the editor open with its words.
    private func saveSticky(_ open: String) {
        let store = AlbumNotesStore.shared
        let toast = PlaylistActions.shared
        switch ScrapStickyRules.save(open: open, text: stickyDraft) {
        case nil:
            break
        case .add(let words):
            guard store.add(provider: provider, albumId: album.id.rawId, content: words, albumName: album.title,
                            artist: album.artist) != nil
            else { return toast.show(String(localized: "Couldn't save the note")) }
        case .text(let noteId, let text):
            guard store.edit(id: noteId, content: text) != nil
            else { return toast.show(String(localized: "Couldn't save the note")) }
        case .delete(let noteId):
            guard let gone = store.delete(id: noteId)
            else { return toast.show(String(localized: "Couldn't delete the note. Try again")) }
            toast.show(String(localized: "Album note deleted"), action: .init(label: String(localized: "Undo")) {
                if !AlbumNotesStore.shared.restore(gone) {
                    PlaylistActions.shared.show(String(localized: "Couldn't restore the note. Try again"))
                }
            })
        }
        closeSticky()
    }

    // MARK: Memory title (Android OpeningTitle)

    /// The listener renamed it (the sparkle then restores the AI's).
    private var userTitle: String? { memories.userTitle(provider: provider, albumId: album.id.rawId) }
    private var aiTitle: String? {
        let t = memories.memory(provider: provider, entityId: album.id.rawId)?.title?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return t?.isEmpty == false ? t : nil
    }
    /// Matches Android AlbumMemoryTitleStore's cap.
    private static let titleMaxLength = 80

    /// The serif title beside the cover (a title someone or the AI wrote;
    /// 22 SemiBold, line 1.25 em). Tap to rename in place: the line becomes
    /// the field, Return or leaving it saves, blank goes back to Yoin's
    /// title; once renamed, the sparkle restores the AI title. No outlined
    /// field, no labels.
    @ViewBuilder
    private func openingTitle(_ title: String) -> some View {
        let lineGap = max(0, 22 * 1.25 - Self.titleFont.lineHeight)
        if renaming {
            HStack(alignment: .top, spacing: 4) {
                TextField("", text: $titleDraft, axis: .vertical)
                    .font(Font(Self.titleFont))
                    .lineSpacing(lineGap)
                    .foregroundStyle(s.onSurface)
                    .tint(s.primary)
                    .focused($titleFocused)
                    .submitLabel(.done)
                    .textInputAutocapitalization(.sentences)
                    .onChange(of: titleDraft) { _, text in
                        // One line of meaning: Return saves; pasted breaks become spaces.
                        if text.hasSuffix("\n") && !text.dropLast().contains("\n") {
                            titleDraft = String(text.dropLast())
                            titleFocused = false
                        } else if text.contains("\n") || text.count > Self.titleMaxLength {
                            titleDraft = String(text.replacingOccurrences(of: "\n", with: " ").prefix(Self.titleMaxLength))
                        }
                    }
                if userTitle != nil, aiTitle != nil {
                    Button {
                        renaming = false
                        setTitle(nil)
                    } label: {
                        YoinIcon("sparkle", size: 20)
                            .foregroundStyle(s.onSurfaceVariant)
                            .frame(width: 40, height: 40)
                            .contentShape(.circle)
                    }
                    .buttonStyle(PressScale())
                    .accessibilityLabel("Restore title")
                }
            }
            .onAppear { titleFocused = true }
            .onChange(of: titleFocused) { was, now in
                if was, !now { commitTitle(was: title) }
            }
        } else {
            Text(title)
                .font(Font(Self.titleFont))
                .lineSpacing(lineGap)
                .foregroundStyle(s.onSurface)
                .contentShape(.rect)
                .onTapGesture {
                    guard !isMock else { return }
                    titleDraft = userTitle ?? title
                    renaming = true
                }
                .accessibilityAddTraits(isMock ? [] : .isButton)
                .accessibilityHint(isMock ? "" : String(localized: "Rename"))
        }
    }

    private func commitTitle(was title: String) {
        guard renaming else { return }
        renaming = false
        let text = titleDraft.replacingOccurrences(of: "\n", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        guard text != title else { return }
        setTitle(text.isEmpty ? nil : String(text.prefix(Self.titleMaxLength)))
    }

    /// nil = Yoin's title again (the user title's row goes; sync carries the delete).
    private func setTitle(_ text: String?) {
        withAnimation(Yoin.effects) {
            if let text {
                memories.putTitle(.init(provider: provider, albumId: album.id.rawId, title: text,
                                        updatedAt: Int64(Date().timeIntervalSince1970 * 1000)))
            } else {
                memories.removeTitle(provider: provider, albumId: album.id.rawId)
            }
        }
        CloudSync.shared.localChanged()
    }

    // MARK: Track blocks

    enum Block: Identifiable {
        case cluster(Track), sheet([Track])

        /// Named for its first song, so a block that moves is the same block (a track isn't twice on an album).
        var id: String {
            switch self {
            case .cluster(let t): "cluster|\(t.id.provider)|\(t.id.rawId)"
            case .sheet(let ts): "sheet|\(ts.first?.id.provider ?? "")|\(ts.first?.id.rawId ?? "")"
            }
        }
        var tracks: [Track] {
            switch self {
            case .cluster(let t): [t]
            case .sheet(let ts): ts
            }
        }
    }

    /// What the tickets' places follow: the blocks, the songs in them, and how many notes hang on each.
    private func pieceKeys(_ blocks: [Block]) -> [String] {
        blocks.map { b in b.id + b.tracks.map { "|\($0.id.rawId)+\(notes($0)?.count ?? 0)" }.joined() }
    }

    /// Tracks with notes or the best score get a cluster; runs of score-only
    /// tracks become contact sheets of two; untouched tracks are skipped.
    private func blocks(trackScores: [Double?], bestTrackId: MediaId?) -> [Block] {
        var out: [Block] = []
        var run: [Track] = []
        func flush() {
            var i = 0
            while i < run.count { out.append(.sheet(Array(run[i..<min(i + 2, run.count)]))); i += 2 }
            run.removeAll()
        }
        for t in album.tracks {
            let a = about(t)
            if notes(t) != nil || t.id == bestTrackId || a.needsCluster {
                flush(); out.append(.cluster(t))
            } else if score(t, in: trackScores) != nil || a.touches {
                run.append(t)
            }
        }
        flush()
        return out
    }

    private func bestTrack(in trackScores: [Double?]) -> Track? {
        album.tracks.enumerated().compactMap { i, t -> (Track, Double)? in
            guard trackScores.indices.contains(i), let s = trackScores[i], s >= 9 else { return nil }
            return (t, s)
        }.max { $0.1 < $1.1 }?.0
    }

    private var mirrorSeed: Int { ScrapbookTilt.shared.startsMirrored(seed: album.id.rawId) ? 1 : 0 }

    @ViewBuilder
    private func block(_ b: Block, mirrored: Bool, trackScores: [Double?], bestTrackId: MediaId?) -> some View {
        switch b {
        case .cluster(let t):
            VStack(alignment: mirrored ? .trailing : .leading, spacing: -Tokens.detail.SCRAPBOOK_PIECE_OVERLAP.cg) {
                ticket(t, width: min(280, max(200, 0.66 * 368)), mini: false,
                       trackScores: trackScores, bestTrackId: bestTrackId)
                    .zIndex(0)
                if let ns = notes(t) {
                    notesClipping(t, ns)
                        .frame(maxWidth: .infinity, alignment: mirrored ? .leading : .trailing)
                        .zIndex(1)
                }
                let a = about(t)
                if let ask = a.ask {
                    askCard(t, ask, more: a.moreAsks)
                        .frame(maxWidth: .infinity, alignment: mirrored ? .trailing : .leading)
                        .padding(.top, Tokens.detail.SCRAPBOOK_PIECE_OVERLAP.cg + 6)
                        .zIndex(2)
                } else if let line = a.aboutLine {
                    aboutCard(t, line)
                        .frame(maxWidth: .infinity, alignment: mirrored ? .trailing : .leading)
                        .padding(.top, Tokens.detail.SCRAPBOOK_PIECE_OVERLAP.cg + 6)
                        .zIndex(2)
                }
                ForEach(Array(a.tags.enumerated()), id: \.offset) { i, tag in
                    factTag(t, tag, index: i, extra: i == a.tags.count - 1 ? a.hiddenTags : 0)
                        .frame(maxWidth: .infinity, alignment: mirrored ? .leading : .trailing)
                        .padding(.horizontal, 12)
                        .padding(.top, Tokens.detail.SCRAPBOOK_PIECE_OVERLAP.cg + (i == 0 ? 8 : 6))
                        .zIndex(3)
                }
            }
            .frame(maxWidth: .infinity, alignment: mirrored ? .trailing : .leading)
            .padding(.top, 6)
        case .sheet(let ts):
            if ts.count == 2 {
                HStack(alignment: .top, spacing: 14) {
                    ticket(ts[0], width: nil, mini: true, trackScores: trackScores, bestTrackId: bestTrackId)
                    ticket(ts[1], width: nil, mini: true, trackScores: trackScores, bestTrackId: bestTrackId).padding(.top, 12)
                }
                .padding(.top, 6)
            } else {
                ticket(ts[0], width: min(220, max(168, 0.52 * 368)), mini: true,
                       trackScores: trackScores, bestTrackId: bestTrackId)
                    .frame(maxWidth: .infinity, alignment: mirrored ? .trailing : .leading)
                    .padding(.top, 6)
            }
        }
    }

    private func ticket(_ t: Track, width: CGFloat?, mini: Bool, trackScores: [Double?], bestTrackId: MediaId?) -> some View {
        let best = t.id == bestTrackId
        let fill = best ? s.primary : s.surfaceContainerHigh
        let ink = best ? s.onPrimary : s.onSurface
        let scoreText = score(t, in: trackScores).map { String(format: "%.1f", $0) } ?? ""
        return HStack(spacing: 0) {
            Text(String(format: "%02d", t.number))
                .font(.gsf(mini ? 16 : 18, .medium)).monospacedDigit()
                .foregroundStyle(ink.opacity(0.72))
                .frame(width: Tokens.detail.SCRAPBOOK_TICKET_STUB.cg)
            VStack(alignment: .leading, spacing: 3) {
                // titleMedium SemiBold at 15 / 16, line 1.25 em.
                Text(t.title).font(.gsf(mini ? 15 : 16, .semibold)).foregroundStyle(ink).lineLimit(2)
                    .lineSpacing(YoinType.lineSpacing(size: mini ? 15 : 16, lineHeight: (mini ? 15 : 16) * 1.25))
                // Duration and plays on one row; when it doesn't fit, plays
                // wrap under the duration (both kept). Mini tickets trail the score.
                // ScrapTicketMetaLine: Stat groups in labelMedium at 12,
                // tracking 0: numbers Medium tabular, the unit Regular at 60 %.
                let duration = Text(formatTime(t.durationSec)).font(.gsf(12, .medium))
                // A song never played in Yoin says nothing rather than "0 plays" (Android scrapTicketMeta).
                let count = playCount(t)
                let plays = HStack(alignment: .firstTextBaseline, spacing: 4) {
                    Text("\(count)").font(.gsf(12, .medium))
                    Text("plays").font(.gsf(12)).opacity(0.6)
                }
                let miniScore = Text(scoreText).font(.gsf(15, .semibold)).foregroundStyle(best ? ink : s.primary)
                ViewThatFits(in: .horizontal) {
                    HStack(alignment: .firstTextBaseline, spacing: 12) {
                        duration
                        if count > 0 { plays }
                        if mini { Spacer(minLength: 4); miniScore }
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 12) {
                            duration
                            if mini { Spacer(minLength: 4); miniScore }
                        }
                        if count > 0 { plays }
                    }
                }
                .lineLimit(1)
                .monospacedDigit()
                .frame(minHeight: 16)
                .foregroundStyle(ink.opacity(0.72))
            }
            // The body takes the rest (weight 1): a mini ticket's score sits at
            // its end, 12 from the edge; a full one's column ends 8 before the score.
            .padding(.leading, 13).padding(.vertical, 10).padding(.trailing, mini ? 12 : 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            if !mini {
                Text(scoreText)
                    .font(.gsf(best ? 22 : 16, .semibold)).monospacedDigit()
                    .foregroundStyle(best ? ink : s.primary)
                    .padding(.trailing, 14)
            }
        }
        .frame(minHeight: mini ? 56 : 64)
        .frame(width: width)
        .frame(maxWidth: width == nil ? .infinity : nil)
        .background { TicketShape().fill(fill) }
        .overlay(alignment: .leading) {
            // Perforation at the stub.
            let stub = Tokens.detail.SCRAPBOOK_TICKET_STUB.cg
            Path { p in p.move(to: CGPoint(x: stub, y: 8)); p.addLine(to: CGPoint(x: stub, y: 200)) }
                .stroke(ink.opacity(0.24), style: StrokeStyle(lineWidth: 1.5, dash: [4, 4]))
                .mask(Rectangle().padding(.vertical, 8))
        }
        .overlay(alignment: .topLeading) {
            if starred(t) {
                YoinIcon("favorite_filled", size: 26)
                    .foregroundStyle(s.primary)
                    // Rides on the ticket's layer: only a little extra lag of its own.
                    .modifier(layer(tilt("\(t.number)/heart", Tilt.sticker), depth: 0.1))
                    .offset(x: -9, y: -10)
            }
        }
        .contentShape(TicketShape())
        .pointerHighlight()
        // Android Ticket: a tap plays the album from the song, a long press opens its sheet (score,
        // About, Notes). The mock's are hand-set and do neither. A right-click opens the sheet as the long
        // press does (it played the song: a secondary click is a tap to SwiftUI).
        .onSecondaryClick { if !isMock { trackSheet = ScrapSheetOpen(track: t) } }
        .onTapGesture { play(t) }
        .onLongPressGesture { if !isMock { trackSheet = ScrapSheetOpen(track: t) } }
        .accessibilityAddTraits(isMock ? [] : .isButton)
        .accessibilityAction(named: "Score and edit") { if !isMock { trackSheet = ScrapSheetOpen(track: t) } }
        .scaleEffect(pulsed == t.id ? 1.05 : 1)
        .modifier(layer(tilt("\(t.number)/tk", Tilt.ticket), depth: 0.5))
        .id(t.id)
    }

    private func notesClipping(_ t: Track, _ ns: [Note]) -> some View {
        ZStack(alignment: .leading) {
            Capsule().fill(s.onPrimaryContainer).frame(width: 3).padding(.vertical, 14).padding(.leading, 11)
            VStack(alignment: .leading, spacing: 0) {
                ForEach(Array(ns.prefix(ScrapbookRules.notesShown).enumerated()), id: \.offset) { _, n in
                    // A note opens itself (owner 2026-11-24, no longer plays): the sheet's Notes page, the note
                    // brought into view and ringed, Edit and Play from a tap away.
                    Button {
                        guard !NoteMentions.shared.recentlyOpened() else { return }
                        trackSheet = ScrapSheetOpen(track: t, tab: .notes, note: n.id)
                    } label: {
                        HStack(alignment: .firstTextBaseline, spacing: 0) {
                            Text(n.time).font(.gsf(12, .medium)).monospacedDigit().foregroundStyle(s.onPrimaryContainer)
                                .frame(width: 42, alignment: .leading)
                            // userTextStyle: GSF 15, line 1.5 em.
                            NoteMarkupText(text: n.text, size: 15, mentionColor: s.onPrimaryContainer, glyphColor: s.onPrimaryContainer,
                                           onToggleChecklist: n.id.map { id in { NoteChecklist.toggleSongNote(id, line: $0) } })
                                .lineSpacing(YoinType.lineSpacing(size: 15, lineHeight: 15 * 1.5))
                                .foregroundStyle(s.onPrimaryContainer)
                                .multilineTextAlignment(.leading)
                        }
                        .padding(.vertical, 4)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain).pointerHighlight()
                    .allowsHitTesting(!isMock)
                    .accessibilityLabel(n.time.isEmpty ? String(localized: "Note: \(NoteMarkupRender.words(n.text))")
                        : String(localized: "Note at \(n.time): \(NoteMarkupRender.words(n.text))"))
                }
                if ns.count > ScrapbookRules.notesShown {
                    // Android "+N notes": the rest in the sheet's Notes tab.
                    Button { trackSheet = ScrapSheetOpen(track: t, tab: .notes) } label: {
                        Text(ScrapbookText.hiddenNotes(ns.count - ScrapbookRules.notesShown))
                            .yoinRole(Tokens.type.labelLarge, weight: .semibold)
                            .foregroundStyle(s.onPrimaryContainer)
                            .padding(.leading, 42).padding(.top, 6).padding(.bottom, 4).padding(.trailing, 8)
                            .contentShape(.rect)
                    }
                    .buttonStyle(.plain).pointerHighlight()
                    .allowsHitTesting(!isMock)
                }
            }
            .padding(.leading, 24).padding(.trailing, 12).padding(.vertical, 8)
        }
        .frame(width: min(330, 0.78 * 368), alignment: .leading)
        // The listener's words: primaryContainer paper, its marks in the paper's own ink (51, 2026-11-25: what the
        // listener writes is one colour family; the album's primary on primaryContainer read as nothing on device).
        .background(s.primaryContainer, in: .rect(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
        .modifier(layer(-sign(tilt("\(t.number)/tk", Tilt.ticket)) * abs(tilt("\(t.number)/nt", Tilt.paper)), depth: 0.4))
    }

    // MARK: About on the paper (Android AskCard / AboutCard / FactTag)

    /// A question asked in Now Playing: the listener's words, Gemini's title and whole sentences of
    /// its answer; "Read all" (and +N more questions) when the sheet holds more. Opens the sheet.
    private func askCard(_ t: Track, _ ask: ScrapAboutPieces.Ask, more: Int) -> some View {
        askIndexCard(question: ask.question, title: ask.title, answer: ask.answer, more: more,
                     tiltValue: tilt("\(t.number)/qa", Tilt.card), subject: t.title) {
            trackSheet = ScrapSheetOpen(track: t)
        }
    }

    /// The Ask index card (Android AskCard), for a song's question or, with no About paragraph, the album's.
    private func askIndexCard(question: String, title: String?, answer: String, more: Int, tiltValue: Double,
                              subject: String, action: @escaping () -> Void) -> some View {
        let excerpt = ScrapbookText.answerExcerpt(answer, budget: ScrapbookRules.answerBudget)
        return Button(action: action) {
            VStack(alignment: .leading, spacing: 0) {
                Text(question)
                    .font(.gsf(14)).lineSpacing(YoinType.lineSpacing(size: 14, lineHeight: 14 * 1.45))
                    .foregroundStyle(aboutRoles.content.opacity(0.8))
                if let title {
                    Text(title).font(.gsf(16, .semibold))
                        .foregroundStyle(aboutRoles.content)
                        .padding(.top, 8)
                }
                Text(Self.bold(excerpt.text))
                    .font(.gsf(14.5)).lineSpacing(YoinType.lineSpacing(size: 14.5, lineHeight: 14.5 * 1.55))
                    .foregroundStyle(aboutRoles.content)
                    .padding(.top, 4)
                if excerpt.truncated || more > 0 {
                    HStack(spacing: 8) {
                        // Android colors it askMark; on a light container that read as nothing.
                        Text("Read all").yoinRole(Tokens.type.labelLarge, weight: .semibold)
                            .foregroundStyle(aboutRoles.content)
                        if more > 0 {
                            Text("+\(more)").font(.gsf(11, .medium)).monospacedDigit()
                                .foregroundStyle(s.onTertiary)
                                .padding(.horizontal, 6).padding(.vertical, 1)
                                .background(aboutRoles.mark, in: .capsule)
                        }
                    }
                    .padding(.top, 6)
                }
            }
            .multilineTextAlignment(.leading)
            .padding(.horizontal, 16).padding(.top, 16).padding(.bottom, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(aboutRoles.container, in: .rect(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
            .overlay(alignment: .topLeading) {
                Text("Q").font(.gsf(14, .semibold)).foregroundStyle(s.onTertiary)
                    .frame(width: 28, height: 28)
                    .background(aboutRoles.mark, in: .circle)
                    .rotationEffect(.degrees(tiltValue * 6))
                    .offset(x: -11, y: -12)
            }
        }
        .buttonStyle(.plain).pointerHighlight()
        .accessibilityLabel("Asked about \(subject): \(title ?? question)")
        .accessibilityHint("Read all")
        .frame(maxWidth: 380)
        .containerRelativeFrame(.horizontal) { w, _ in min(w * 0.92, 380) }
        .modifier(layer(tiltValue, depth: 0.35))
    }

    /// The About paragraph's first sentence, for a song with About but no question.
    private func aboutCard(_ t: Track, _ line: String) -> some View {
        Button { trackSheet = ScrapSheetOpen(track: t) } label: {
            VStack(alignment: .leading, spacing: 6) {
                Text("About").yoinRole(Tokens.type.labelLarge, weight: .semibold)
                    .foregroundStyle(aboutRoles.content.opacity(0.8))
                Text(Self.bold(line))
                    .font(.gsf(14.5)).lineSpacing(YoinType.lineSpacing(size: 14.5, lineHeight: 14.5 * 1.55))
                    .foregroundStyle(aboutRoles.content)
            }
            .multilineTextAlignment(.leading)
            .padding(.horizontal, 16).padding(.vertical, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(aboutRoles.container, in: .rect(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
        }
        .buttonStyle(.plain).pointerHighlight()
        .accessibilityLabel("About \(t.title): \(line)")
        .accessibilityHint("Read all")
        .containerRelativeFrame(.horizontal) { w, _ in min(w * 0.92, 380) }
        .modifier(layer(tilt("\(t.number)/qa", Tilt.card), depth: 0.35))
    }

    /// A short fact as a tag (the last one says how many more the sheet has).
    private func factTag(_ t: Track, _ tag: ScrapAboutPieces.Tag, index: Int, extra: Int) -> some View {
        Button { trackSheet = ScrapSheetOpen(track: t) } label: {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(tag.label).font(.gsf(11.5, .medium)).foregroundStyle(aboutRoles.content.opacity(0.75))
                Text(extra > 0 ? String(localized: "\(tag.value)  +\(extra)") : tag.value)
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(aboutRoles.content)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
            }
            .padding(.horizontal, 14).padding(.vertical, 7)
            // A capped radius, not a capsule: a long value wraps (Android FactTagShape). Generated: tertiary, with
            // the Ask card it sits under (51, 2026-11-25; was secondaryContainer).
            .background(aboutRoles.container, in: .rect(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(.plain).pointerHighlight()
        .frame(maxWidth: 340, alignment: .leading)
        .modifier(layer(tilt("\(t.number)/fact\(index)", Tilt.tag), depth: 0.7))
    }

    /// `**bold**` runs as bold (Android markdownBoldAnnotatedString).
    private static func bold(_ text: String) -> AttributedString {
        (try? AttributedString(markdown: text, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace)))
            ?? AttributedString(text)
    }

    // MARK: Mentioned in (Android AlbumScrapbookNotes.kt BacklinksSection)

    @ViewBuilder
    private var backlinks: some View {
        let links = NoteBacklinks.current(album)
        if !links.isEmpty {
            VStack(alignment: .leading, spacing: 14) {
                ScrapBacklinksHeader(count: links.count, scheme: s)
                ForEach(links) { link in
                    ScrapBacklinkCard(link: link, scheme: s) {
                        NoteMentions.shared.openBacklink(link, provider: album.id.provider, anchor: "backlink|\(link.id)")
                    }
                    // Another account's clipping asks before switching (YOI-100); the notice comes out of the card.
                    .accountSwitchNotice(NoteMentions.shared.gate, anchor: "backlink|\(link.id)")
                    .modifier(layer(tilt("bl/\(link.source.sortKey)", Tilt.card) * 0.6, depth: 0.3))
                }
            }
            .padding(.top, 8)
            .transition(.opacity)
        }
    }

    // MARK: Receipt

    private func receipt(trackScores: [Double?], albumAsks: Int) -> some View {
        var rows: [(String, String)] = [("Plays in Yoin", "42"), ("Days since first play", "18"),
                                        ("Last played", "Yesterday")]
        // What the album is, before what Yoin knows of it (Android receiptLines): when it came out, how long it runs.
        let facts = AlbumReleaseDateText.receiptRows(album)
        if let plays {
            // AlbumScrapbook receiptLines: plays here, then the first / last play when known.
            let now = Int64(Date().timeIntervalSince1970 * 1000)
            rows = [("Plays in Yoin", "\(plays.playCount)")]
            if let first = plays.firstPlayedAt {
                rows.append(("Days since first play", "\(HomeHistory.calendarDays(from: first, to: now))"))
            }
            if let last = plays.lastPlayedAt { rows.append(("Last played", HomeHistory.relativeDay(last, now: now))) }
        }
        if isMock {
            rows += [("Rated", "\(album.ratedCount) / \(album.tracks.count)"), ("Notes", "4")]
        } else {
            // Android receiptLines: rated tracks on this page, track notes (+ the album notes), questions asked
            // about the songs and about the album itself (its About sheet's Ask) alike.
            let noteCount = album.tracks.reduce(0) { $0 + (notes($1)?.count ?? 0) } + stickies.count
            let asked = album.tracks.reduce(0) { n, t in
                n + SongAboutStore.shared.entries(SongAboutStore.key(title: t.title, artist: t.artist ?? album.artist,
                                                                     album: album.title))
                    .filter { $0.kind == SongAboutStore.Kind.ask }.count
            } + albumAsks
            let ratedTracksCount = trackScores.reduce(0) { $0 + ($1 != nil ? 1 : 0) }
            rows += [("Rated", "\(ratedTracksCount) / \(album.tracks.count)"),
                     ("Notes", "\(noteCount)"), ("Asked", "\(asked)")]
        }
        rows = facts + rows
        return VStack(alignment: .leading, spacing: 0) {
            Text("\(album.title) — \(album.artist)".uppercased())
                .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                .foregroundStyle(s.onSurface.opacity(0.7))
                .padding(.bottom, 6)
            ForEach(rows, id: \.0) { label, value in
                HStack(alignment: .lastTextBaseline, spacing: 0) {
                    Text(label)
                    Path { p in p.move(to: CGPoint(x: 0, y: 8)); p.addLine(to: CGPoint(x: 400, y: 8)) }
                        .stroke(s.onSurface.opacity(0.3), style: StrokeStyle(lineWidth: 1.5, lineCap: .round, dash: [0.1, 4]))
                        .frame(height: 12)
                        .padding(.horizontal, 6)
                        .clipped()
                    Text(value)
                }
                .font(.system(size: 12.5, design: .monospaced))
                .foregroundStyle(s.onSurface)
                .frame(height: 24)
            }
        }
        .padding(.leading, 18).padding(.trailing, 18).padding(.top, 16).padding(.bottom, 24)
        .frame(maxWidth: 330)
        .background { ReceiptShape().fill(s.surfaceContainer) }
        .modifier(layer(tilt("receipt", Tilt.paper), depth: 0.35))
    }

    // MARK: Tilt

    /// The tilt sets and the FNV-1a hash are the shared Kotlin (ScrapbookTilt, YoinShared).
    private enum Tilt {
        static var paper: KotlinFloatArray { ScrapbookTilt.shared.PAPER }
        static var ticket: KotlinFloatArray { ScrapbookTilt.shared.TICKET }
        static var sticker: KotlinFloatArray { ScrapbookTilt.shared.STICKER }
        static var cover: KotlinFloatArray { ScrapbookTilt.shared.COVER }
        static var card: KotlinFloatArray { ScrapbookTilt.shared.CARD }
        static var tag: KotlinFloatArray { ScrapbookTilt.shared.TAG }
    }

    private func tilt(_ key: String, _ set: KotlinFloatArray) -> Double {
        Double(ScrapbookTilt.shared.tilt(seed: album.id.rawId, key: key, set: set))
    }

    private func sign(_ x: Double) -> Double { x < 0 ? -1 : 1 }

    private func layer(_ tilt: Double, depth: CGFloat) -> ScrapLayer {
        ScrapLayer(tilt: tilt, depth: depth, motion: motion, fallbackOffset: pageOffset, width: pageWidth)
    }
}

/// Cover-flight opacity isolated to its own modifier so 120Hz pager drags don't rebuild `AlbumScrapbookView`.
private struct ScrapCoverFlightOpacity: ViewModifier {
    var motion: AlbumDetailMotionState?
    var coverFlies: Bool
    var fallbackInFlight: Bool

    func body(content: Content) -> some View {
        let hidden = motion.map { coverFlies && $0.coverInFlight } ?? fallbackInFlight
        content.opacity(hidden ? 0 : 1)
    }
}

/// A piece's resting tilt plus its share of the pager drag (Android
/// scrapLayer): it trails by depth × 12 % of the page and leans 3° further
/// while away. Transform only; layout and hit areas stay square.
private struct ScrapLayer: ViewModifier {
    static var share: CGFloat { Tokens.detail.SCRAPBOOK_PARALLAX_SHARE.cg }
    static var leanDegrees: Double { Tokens.detail.SCRAPBOOK_LEAN_DEGREES }
    var tilt: Double
    var depth: CGFloat
    var motion: AlbumDetailMotionState?
    var fallbackOffset: CGFloat
    var width: CGFloat

    func body(content: Content) -> some View {
        let offset = motion.map { 1 - $0.pageFrac } ?? fallbackOffset
        let lean = tilt == 0 ? 0 : (tilt < 0 ? -1 : 1) * Self.leanDegrees * Double(offset)
        content
            .rotationEffect(.degrees(tilt + lean))
            .offset(x: offset * width * depth * Self.share)
    }
}

// MARK: - Shapes

/// Card-cornered (16) ticket with 7 pt half-circle notches top and bottom at
/// the stub's edge (x = 48).
struct TicketShape: Shape {
    func path(in r: CGRect) -> Path {
        let card = Path(roundedRect: r, cornerRadius: Tokens.shape.CARD.cg, style: .continuous)
        let x = r.minX + Tokens.detail.SCRAPBOOK_TICKET_STUB.cg, n = Tokens.detail.SCRAPBOOK_TICKET_NOTCH.cg
        var notches = Path()
        notches.addEllipse(in: CGRect(x: x - n, y: r.minY - n, width: 2 * n, height: 2 * n))
        notches.addEllipse(in: CGRect(x: x - n, y: r.maxY - n, width: 2 * n, height: 2 * n))
        return card.subtracting(notches)
    }
}

/// The sticky's outline (Android StickyShape): 16 pt corners, the bottom-right corner cut on the diagonal
/// from (w−17, h) to (w, h−17), where it folds over.
struct StickyOutline: Shape {
    func path(in r: CGRect) -> Path {
        let w = r.width, h = r.height, c = Tokens.shape.CARD.cg
        var p = Path()
        p.move(to: CGPoint(x: c, y: 0))
        p.addLine(to: CGPoint(x: w - c, y: 0))
        p.addQuadCurve(to: CGPoint(x: w, y: c), control: CGPoint(x: w, y: 0))
        p.addLine(to: CGPoint(x: w, y: h - 17))
        p.addLine(to: CGPoint(x: w - 17, y: h))
        p.addLine(to: CGPoint(x: c, y: h))
        p.addQuadCurve(to: CGPoint(x: 0, y: h - c), control: CGPoint(x: 0, y: h))
        p.addLine(to: CGPoint(x: 0, y: c))
        p.addQuadCurve(to: CGPoint(x: c, y: 0), control: .zero)
        return p.offsetBy(dx: r.minX, dy: r.minY)
    }
}

/// Sticky note: the sticky outline filled, with the folded flap drawn in the flap color.
struct StickyNote: View {
    var fill: Color
    var flap: Color
    var body: some View {
        GeometryReader { g in
            let w = g.size.width, h = g.size.height
            ZStack {
                StickyOutline().fill(fill)
                Path { p in
                    p.move(to: CGPoint(x: w - 17, y: h))
                    p.addLine(to: CGPoint(x: w - 17, y: h - 13))
                    p.addQuadCurve(to: CGPoint(x: w - 13, y: h - 17), control: CGPoint(x: w - 17, y: h - 17))
                    p.addLine(to: CGPoint(x: w, y: h - 17))
                    p.closeSubpath()
                }
                .fill(flap)
            }
        }
    }
}

/// Receipt: 20 pt top corners, zig-zag bottom (≈14 pt teeth, 8 pt deep).
struct ReceiptShape: Shape {
    func path(in r: CGRect) -> Path {
        var p = Path()
        let teeth = max(1, Int((r.width / 14).rounded()))
        let tw = r.width / CGFloat(teeth)
        // Circular 20 pt arcs, as Compose's arcTo.
        let c = min(20, min(r.width, r.height) / 2)
        p.move(to: CGPoint(x: r.minX, y: r.minY + c))
        p.addArc(center: CGPoint(x: r.minX + c, y: r.minY + c), radius: c,
                 startAngle: .degrees(180), endAngle: .degrees(270), clockwise: false)
        p.addLine(to: CGPoint(x: r.maxX - c, y: r.minY))
        p.addArc(center: CGPoint(x: r.maxX - c, y: r.minY + c), radius: c,
                 startAngle: .degrees(270), endAngle: .degrees(0), clockwise: false)
        p.addLine(to: CGPoint(x: r.maxX, y: r.maxY - 8))
        for i in (0..<teeth).reversed() {
            let x0 = r.minX + CGFloat(i) * tw
            p.addLine(to: CGPoint(x: x0 + tw / 2, y: r.maxY))
            p.addLine(to: CGPoint(x: x0, y: r.maxY - 8))
        }
        p.closeSubpath()
        return p
    }
}

/// The album cover as drawn over the scrapbook while it flies there: its frame (in `holeSpace`), its tilt about
/// its centre (degrees) and its corner.
struct AlbumCoverHole: Equatable {
    var rect: CGRect
    var tilt: Double
    var corner: CGFloat
}

/// 16 pt tiles with a 1.2 pt dot at the centre.
///
/// [hole]: the album's hero cover flying in under the scrapbook (Android `dottedPaper(hole:)`, owner 2026-11-30).
/// The cover flies under the pager (above it the pull-up's touches would land on it, and the page's emblem must
/// stay over the landing cover), so the sliding-in paper printed its dots over the art; the paper now leaves the
/// cover's current frame bare, in its own tilt. The page's pieces still draw over it. Read in this view's own
/// body only, so the pager's frames re-render the paper alone, and only while the cover is in the air.
struct DotPaper: View {
    var color: Color
    var hole: (() -> AlbumCoverHole?)? = nil
    /// The named space [hole]'s frame is in.
    var holeSpace: String = ""
    @Environment(\.displayScale) private var displayScale

    var body: some View {
        let tile = Self.tileImage(color: color, scale: displayScale)
        let paper = Rectangle()
            .fill(ImagePaint(image: Image(uiImage: tile)))
            .padding(.horizontal, -16)
        if let cover = hole?() {
            paper.mask { DotPaperHole(cover: cover, space: holeSpace) }
        } else {
            paper
        }
    }

    private struct TileKey: Hashable {
        var r: UInt8
        var g: UInt8
        var b: UInt8
        var a: UInt8
        var scale: Int
        var pitch: Int
        var dot: Int
    }

    @MainActor private static var tileCache: [TileKey: UIImage] = [:]
    @MainActor private static var tileOrder: [TileKey] = []

    @MainActor
    private static func tileImage(color: Color, scale: CGFloat) -> UIImage {
        let pitch = Tokens.detail.SCRAPBOOK_DOT_SPACING.cg
        let dot = Tokens.detail.SCRAPBOOK_DOT_RADIUS.cg
        let uiColor = UIColor(color)
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        uiColor.getRed(&r, green: &g, blue: &b, alpha: &a)
        func q(_ v: CGFloat) -> UInt8 { UInt8(min(255, max(0, (v * 255).rounded()))) }
        let s = max(1, scale)
        let key = TileKey(r: q(r), g: q(g), b: q(b), a: q(a),
                          scale: Int((s * 10).rounded()),
                          pitch: Int((pitch * 10).rounded()),
                          dot: Int((dot * 10).rounded()))
        if let hit = tileCache[key] { return hit }
        let format = UIGraphicsImageRendererFormat()
        format.scale = s
        format.opaque = false
        let image = UIGraphicsImageRenderer(size: CGSize(width: pitch, height: pitch), format: format).image { ctx in
            uiColor.setFill()
            ctx.cgContext.fillEllipse(in: CGRect(x: pitch / 2 - dot, y: pitch / 2 - dot,
                                                 width: dot * 2, height: dot * 2))
        }
        tileOrder.append(key)
        if tileOrder.count > 32 {
            let evicted = tileOrder.removeFirst()
            tileCache.removeValue(forKey: evicted)
        }
        tileCache[key] = image
        return image
    }
}

/// A progressive blur for content passing under a floating header: a thin
/// material plus the page's own color, solid at the top and fading out over
/// the lower 45 %. Draws only; touches pass through.
struct ProgressiveEdgeBlur: View {
    var tint: Color
    /// The album's Strip top bar: a thicker blur that holds longer and falls
    /// off over a shorter edge (51, 2026-11-06: stronger, steeper).
    var strong = false
    /// Nearly the page's colour itself: the artist page's top, where the big
    /// ring otherwise glows through behind the title (51, 2026-11-15). With
    /// the strong falloff unless [fadeFrom] says where to start.
    var dense = false
    /// Where it starts to fall off (0–1 of its height), in place of the fixed
    /// falloff: from there it eases to clear at its foot, with no slope at
    /// either end to show as an edge. Home's band, which has no header under
    /// it, is solid through the status bar only (51, 2026-11-15: its short
    /// falloff showed as an edge in dark).
    var fadeFrom: Double? = nil

    var body: some View {
        ZStack {
            if dense {
                Rectangle().fill(.ultraThickMaterial)
            } else if strong {
                Rectangle().fill(.regularMaterial)
            } else {
                Rectangle().fill(.thinMaterial)
            }
            Rectangle().fill(tint.opacity(dense ? 0.95 : strong ? 0.8 : 0.72))
        }
        .mask { LinearGradient(stops: stops, startPoint: .top, endPoint: .bottom) }
        .allowsHitTesting(false)
    }

    private var stops: [Gradient.Stop] {
        if let fadeFrom { return Self.easedFalloff(from: fadeFrom) }
        return strong || dense
            ? [.init(color: .black, location: 0), .init(color: .black, location: 0.74),
               .init(color: .black.opacity(0.55), location: 0.87), .init(color: .clear, location: 1)]
            : [.init(color: .black, location: 0), .init(color: .black, location: 0.55),
               .init(color: .black.opacity(0.6), location: 0.75), .init(color: .clear, location: 1)]
    }

    /// Solid to [from], then half a cosine down to clear at the foot.
    static func easedFalloff(from: Double, steps: Int = 8) -> [Gradient.Stop] {
        let from = min(max(from, 0), 1)
        var stops = [Gradient.Stop(color: .black, location: 0)]
        for i in 0...steps {
            let t = Double(i) / Double(steps)
            stops.append(Gradient.Stop(color: .black.opacity(0.5 * (1 + cos(Double.pi * t))),
                                       location: CGFloat(from + (1 - from) * t)))
        }
        return stops
    }
}

/// A ticket's score (Android AlbumScrapbookTrackSheet, score row, minimal):
/// the number pill ("—" unrated), a horizontal bar that rates where the
/// finger lands and commits on release, and Clear, the one place a song goes
/// back to never rated (51, 2026-11-04). Clear offers Undo in a dark pill.
/// `embedded`: the head of the track sheet (ScrapTrackSheet), which brings
/// its own sheet chrome; the Undo then rides the shell's toast.
struct ScrapScoreSheet: View {
    var track: Track
    var scheme: CoverScheme
    var store: LibraryStore
    var embedded = false

    @State private var draft: Double?
    @State private var undo: (value: Double, id: UUID)?

    private var ratings: LocalRatings { .shared }
    private var stored: Double? { ratings.rating(provider: track.id.provider, songId: track.id.rawId) }
    private var live: Double? { draft ?? stored }

    var body: some View {
        if embedded {
            score
        } else {
            score
                .padding(.horizontal, 24)
                .padding(.top, 28)
                .frame(maxHeight: .infinity, alignment: .top)
                .overlay(alignment: .bottom) { undoPill }
                .background(scheme.surfaceContainerLow)
                .animation(Yoin.spatial, value: undo?.id)
        }
    }

    private var score: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 12) {
                Text(String(format: "%02d", track.number))
                    .font(.gsf(14, .medium)).monospacedDigit()
                    .foregroundStyle(scheme.onSurfaceVariant)
                Text(track.title)
                    .font(.gsf(22, .semibold)).lineLimit(1)
                    .foregroundStyle(scheme.onSurface)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Text(RatingBar.label(live) ?? "—")
                    .font(.gsf(16, .semibold)).monospacedDigit()
                    .foregroundStyle(scheme.onPrimaryContainer)
                    .padding(.horizontal, 16)
                    .frame(minWidth: 60, minHeight: 40)
                    .background(scheme.primaryContainer, in: .capsule)
                    .contentTransition(.numericText())
                    .accessibilityLabel(live == nil ? String(localized: "Not rated") : "Score \(RatingBar.label(live) ?? "")")
            }
            HStack(spacing: 8) {
                ScrapScoreBar(value: live, scheme: scheme, onChange: { draft = $0 }, onCommit: commit)
                // Its width is held when it fades, so clearing doesn't shift the bar.
                Button("Clear", action: clear)
                    .font(.gsf(15, .medium))
                    .foregroundStyle(scheme.primary)
                    .frame(width: 64)
                    .opacity(live == nil ? 0 : 1)
                    .disabled(live == nil)
                    .animation(Yoin.effects, value: live == nil)
            }
        }
    }

    @ViewBuilder
    private var undoPill: some View {
        if let u = undo {
            HStack(spacing: 16) {
                Text("Rating cleared").font(.gsf(15, .medium))
                Button("Undo") { restore(u.value) }
                    .font(.gsf(15, .semibold))
                    .foregroundStyle(scheme.inversePrimary)
            }
            .foregroundStyle(scheme.inverseOnSurface)
            .padding(.horizontal, 20)
            .frame(height: 48)
            .background(scheme.inverseSurface, in: .capsule)
            .padding(.bottom, 12)
            .transition(.move(edge: .bottom).combined(with: .opacity))
            .id(u.id)
        }
    }

    private func commit() {
        guard let v = draft else { return }
        ratings.set(v, provider: track.id.provider, songId: track.id.rawId)
        draft = nil
        Task { _ = await store.setRating(track, rating: v) }
    }

    private func clear() {
        guard let was = stored else { return }
        draft = nil
        withAnimation(Yoin.spatial) {
            ratings.clear(provider: track.id.provider, songId: track.id.rawId)
        }
        // Subsonic: 0 stars removes the server's rating.
        Task { _ = await store.setRating(track, rating: nil) }
        if embedded {
            PlaylistActions.shared.show(String(localized: "Rating cleared"), action: .init(label: String(localized: "Undo")) { restore(was) })
            return
        }
        let id = UUID()
        undo = (was, id)
        Task {
            try? await Task.sleep(for: .seconds(4))
            if undo?.id == id { undo = nil }
        }
    }

    private func restore(_ v: Double) {
        undo = nil
        withAnimation(Yoin.spatial) {
            ratings.set(v, provider: track.id.provider, songId: track.id.rawId)
        }
        Task { _ = await store.setRating(track, rating: v) }
    }
}

/// The sheet's horizontal score bar (Android RatingSlider, horizontal): the
/// primary fill from the leading edge, empty while unrated; touch-down rates
/// where the finger lands, release commits.
private struct ScrapScoreBar: View {
    var value: Double?
    var scheme: CoverScheme
    var onChange: (Double) -> Void
    var onCommit: () -> Void

    var body: some View {
        GeometryReader { g in
            let w = g.size.width
            ZStack(alignment: .leading) {
                Capsule().fill(scheme.surfaceContainerHighest)
                Capsule().fill(scheme.primary)
                    .frame(width: value == nil ? 0 : max(48, w * (value ?? 0) / 10))
                    .animation(Yoin.spatial, value: value == nil)
            }
            .animation(Yoin.spatialFast, value: value)
            .contentShape(.capsule)
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { v in
                        let raw = Double(v.location.x / max(w, 1) * 10)
                        onChange((min(10, max(0, raw)) * 10).rounded() / 10)
                    }
                    .onEnded { _ in onCommit() }
            )
        }
        .frame(height: 48)
        .accessibilityElement()
        .accessibilityLabel("Score")
        .accessibilityValue(RatingBar.label(value) ?? String(localized: "Not rated"))
    }
}

/// The album's rate + review sheet (Android AlbumRateSheet): "Rate" and the
/// album at the top left beside the emblem, the score bar in the cover's
/// colors, then the review. A score commits on release (0 = no album
/// rating, the emblem goes back to the tracks' average); the words save
/// when the sheet closes. No Clear here: clearing a song's score lives in
/// the scrapbook's score sheet. Written to AlbumMemoryStore (Android
/// album_ratings) and handed to cloud sync; the closed sheet hands changes
/// to NeoDB when signed in (AlbumNeoDBLine.swift: the last line, the push).
struct AlbumRateSheet: View {
    var album: Album
    var scheme: CoverScheme

    @State private var draft: Double?
    @State private var dragging = false
    @State private var text = ""
    /// The review field's keyboard (the note editor is a UIKit text view: a plain flag, not a FocusState).
    @State private var focused = false
    @State private var editor = NoteEditorModel(source: AccountMentionRows())
    @Environment(AppModel.self) private var model: AppModel?
    @Environment(\.dismiss) private var dismiss

    private var memories: AlbumMemoryStore { .shared }
    /// NeoDB's line and push (AlbumNeoDBLine.swift).
    private var neo: AlbumNeoDBSync { .shared }
    private var neoState: AlbumNeoDBState { neo.state(album) }
    private var record: AlbumMemoryStore.AlbumRecord? {
        memories.album(provider: album.id.provider, albumId: album.id.rawId)
    }
    /// The album's own score; nil = not rated (album_ratings keeps 0 for that).
    private var stored: Double? { record.flatMap { $0.rating > 0 ? $0.rating : nil } }
    private var live: Double? {
        guard let draft else { return stored }
        return draft > 0 ? draft : nil
    }
    private var bun: AlbumBun {
        var b = AlbumBun.of(album)
        b.albumRating = live
        return b
    }
    private var open: Bool { focused || !text.isEmpty }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                HStack(alignment: .top, spacing: 16) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Rate")
                            .yoinRole(Tokens.type.labelLarge)
                            .foregroundStyle(scheme.onSurfaceVariant)
                        Text(album.title)
                            .lineLimit(3)
                            .yoinRole(Tokens.type.titleLarge, weight: .semibold)
                            .foregroundStyle(scheme.onSurface)
                    }
                    .padding(.top, 8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityElement(children: .combine)
                    .accessibilityAddTraits(.isHeader)
                    // Lifts and leans with the score while the bar is held.
                    ScoreEmblem(score: bun.score, kind: bun.kind, rated: bun.rated, palette: album.palette,
                                size: 120, neutrals: scheme)
                        .scaleEffect(dragging ? 1.06 : 1)
                        .rotationEffect(.degrees(dragging ? ((live ?? 0) - 5) * 1.4 : 0))
                        .animation(Yoin.spatial, value: dragging)
                }
                ScrapScoreBar(value: live, scheme: scheme, onChange: { v in
                    draft = v
                    dragging = true
                }, onCommit: commit)
                reviewField
                if neoState.isShown {
                    AlbumNeoDBLine(state: neoState, scheme: scheme, onSignIn: openNeoDBSettings,
                                   onRetry: { Task { await neo.retry(album) } }, onVoices: openNeoDBVoices)
                        .transition(.opacity)
                }
            }
            .animation(Yoin.spatial, value: neoState.isShown)
            .padding(.horizontal, 24)
            .padding(.top, 28)
            .padding(.bottom, 20)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(scheme.surfaceContainerLow)
        .onAppear {
            // Words a failed save left behind come back first.
            text = Self.unsaved.removeValue(forKey: album.id) ?? record?.review ?? ""
            neo.sheetOpened(album)
        }
        .onChange(of: text) { _, _ in neo.edited(album, unsavedWords: wordsUnsaved) }
        // Saved as they are typed (a second after the last key), not only when the sheet goes: a sheet
        // that never closes cleanly kept nothing (Codex 11-07).
        .task(id: text) {
            try? await Task.sleep(for: .seconds(1))
            guard !Task.isCancelled else { return }
            saveReview()
        }
        .onDisappear {
            if !saveReview() {
                Self.unsaved[album.id] = text
                PlaylistActions.shared.show(String(localized: "Couldn't save the review. Your draft is kept."))
            }
            let album = album
            Task { await AlbumNeoDBSync.shared.sheetClosed(album) }
        }
    }

    /// Words that differ from the saved review (whitespace around them aside).
    private var wordsUnsaved: Bool { normalizedText != record?.review && !NotesStore.sameWords(text, record?.review) }

    private var normalizedText: String? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    /// "Sign in to sync": Settings, where NeoDB signs in (Android opens Settings › NeoDB).
    private func openNeoDBSettings() {
        dismiss()
        model?.openSettings(.neodb)
    }

    /// What others say on NeoDB: the sheet goes, the page is pushed over the album.
    private func openNeoDBVoices() {
        dismiss()
        model?.openNeoDBVoices(album)
    }

    /// AlbumReviewField: a borderless field on surfaceContainerHigh, 28
    /// corners closed, 20 once open (a spatial spring); "Review" as its hint.
    private var reviewField: some View {
        VStack(alignment: .leading, spacing: 8) {
            // It grows with the words and never scrolls inside (Android, owner 10-06).
            NoteMarkupEditor(model: editor, text: $text, prompt: Text("Review").foregroundStyle(scheme.onSurfaceVariant),
                             size: Tokens.type.bodyLarge.size.cg, textColor: scheme.onSurface, mentionColor: scheme.primary,
                             tint: scheme.primary, scheme: scheme, lines: 3...400,
                             lineSpacing: YoinType.lineSpacing(Tokens.type.bodyLarge), focused: $focused)
                .accessibilityLabel(Text("Review"))
            // Where the words go on NeoDB: a short comment (with its count) or a review.
            if !text.isEmpty {
                AlbumReviewRoute(text: text, scheme: scheme)
                    .transition(.opacity)
            }
        }
        .animation(Yoin.spatial, value: text.isEmpty)
        .padding(.horizontal, 20)
        .padding(.vertical, 16)
        .background(scheme.surfaceContainerHigh,
                    in: .rect(cornerRadius: open ? 20 : 28, style: .continuous))
        .animation(Yoin.spatial, value: open)
    }

    private var now: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    private func commit() {
        dragging = false
        guard let v = draft else { return }
        draft = nil
        let was = record
        withAnimation(Yoin.effects) {
            memories.putAlbum(.init(provider: album.id.provider, albumId: album.id.rawId,
                                    rating: min(10, max(0, v)), review: was?.review,
                                    reviewUpdatedAt: was?.reviewUpdatedAt, updatedAt: now))
        }
        NeoDBPendingStore.shared.markRatingChanged(provider: album.id.provider, albumId: album.id.rawId)
        neo.edited(album, unsavedWords: wordsUnsaved)
        CloudSync.shared.localChanged()
    }

    /// Android setAlbumReview: trimmed, blank = none; the written date moves
    /// only when the words do.
    /// false: the words couldn't be written (they are kept for the next open).
    @discardableResult
    private func saveReview() -> Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalized = trimmed.isEmpty ? nil : trimmed
        let was = record
        // Unchanged words keep the stored review byte for byte (an Android review's markup and spacing).
        if NotesStore.sameWords(text, was?.review) { return true }
        guard normalized != was?.review, was != nil || normalized != nil else { return true }
        guard memories.putAlbum(.init(provider: album.id.provider, albumId: album.id.rawId,
                                      rating: was?.rating ?? 0, review: normalized,
                                      reviewUpdatedAt: normalized == nil ? nil : now, updatedAt: now))
        else { return false }
        NeoDBPendingStore.shared.markReviewChanged(provider: album.id.provider, albumId: album.id.rawId)
        CloudSync.shared.localChanged()
        return true
    }

    /// Review words a failed save left, per album, until the sheet opens again (this run).
    @MainActor static var unsaved: [MediaId: String] = [:]
}

/// The paper's mask while the cover flies over it: everything but the cover's frame (rounded as the cover is,
/// turned by its tilt about its centre), placed from the cover's space into the paper's own.
private struct DotPaperHole: View {
    var cover: AlbumCoverHole
    var space: String

    var body: some View {
        GeometryReader { geo in
            let origin = geo.frame(in: .named(space)).origin
            let r = cover.rect.offsetBy(dx: -origin.x, dy: -origin.y)
            Path { p in
                p.addRect(CGRect(origin: .zero, size: geo.size))
                let shape = RoundedRectangle(cornerRadius: cover.corner, style: .continuous)
                    .path(in: CGRect(x: -r.width / 2, y: -r.height / 2, width: r.width, height: r.height))
                p.addPath(shape, transform: CGAffineTransform(rotationAngle: cover.tilt * .pi / 180)
                    .concatenating(CGAffineTransform(translationX: r.midX, y: r.midY)))
            }
            .fill(style: FillStyle(eoFill: true))
        }
    }
}

/// What the tip page's demo phone hands the scrapbook (`AlbumScrapbookView(demo:)`): the review, a note per track
/// number, the album's About, and where the About card's tap goes.
struct ScrapbookDemo {
    var review: String?
    var notes: [Int: (time: String, text: String)] = [:]
    var about: AlbumAboutContent
    var onOpenAbout: () -> Void
}
