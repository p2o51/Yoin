import SwiftUI
import YoinShared

/// The Inbox chip's view inside Library's scroll (Android ui/inbox/InboxPane.kt): the wall ([InboxWall]) or, with
/// nothing in it, one drawing, and under it the capacity footnote and the archive. What flies over the page and what is
/// opened are drawn by the page's [InboxStageLayer]; the add button and Undo lie in its corner ([InboxAddEntry]). A
/// song, a link and a file open as a card on the wall; a picture, a playlist, an album and an artist as their page.
struct InboxPane: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var zoom
    var width: CGFloat
    /// The height of the page's window onto the wall.
    var height: CGFloat
    var scheme: CoverScheme
    var stage: InboxStage
    var now: Date
    /// The kind the Inbox chip's split pill picked (YOI-92); nil = every kind. The wall and the archive narrow
    /// to it; the cap, the footnote and which piece rolls off next still count every one.
    var kindFilter: InboxKind? = nil
    /// Scrolls the page by this much, or to its top.
    var onScroll: (InboxScroll) -> Void = { _ in }
    var onCapacity: () -> Void

    @State private var archiveOpen = false
    @State private var archiveNote = false
    @State private var archiveTop: CGFloat = 0
    /// The empty Inbox's drawing is still to be seen: the footnote comes once it has gone.
    @State private var drawing: Bool?
    /// A page is on its way up: a second tap before it is there would open it twice.
    @State private var opening = false
    /// A kept playlist's songs page (YOI-63).
    @State private var songsPage: InboxPlaylistPageRequest?
    /// An opened screenshot or photo (YOI-97).
    @State private var imagePage: InboxImagePageRequest?

    private var store: InboxStore { .shared }
    private var coordinator: InboxCoordinator { .shared }
    private var matcher: InboxPlaylistMatcher { .shared }
    private var leavings: InboxLeavings { .shared }
    private var adding: InboxAddModel { .shared }

    private var rows: [InboxRowUI] {
        InboxRowUI.rows(store.items, accounts: coordinator.accounts(), activeId: coordinator.activeId(),
                        searching: coordinator.searching, playlistMatches: store.book.playlistMatches,
                        active: matcher.active, pending: matcher.pending, saving: matcher.saving,
                        originals: store.originals,
                        nowPlaying: InboxNowPlaying(model.player.currentTrack, isPlaying: model.player.isPlaying))
    }

    /// The provider of the account in use.
    private var activeProvider: String? {
        let id = coordinator.activeId()
        return coordinator.accounts().first { $0.id == id }?.provider
    }

    /// What an opened piece does with an entry's own audio (Inbox phase 2).
    private var originalActions: InboxOriginalActions {
        InboxOriginalActions(
            play: { play($0) },
            playOriginal: { id in Task { await InboxPlayback.shared.playOriginal(id) } },
            playOn: { id, profileId in Task { await InboxPlayback.shared.playOn(id, profileId: profileId) } },
            rename: { id, title, artist in
                if InboxStore.shared.rename(id, title: title, artist: artist) { InboxCoordinator.shared.matchMissing(id) }
            },
            download: { id in download(id) },
            openLink: { id in
                guard let url = store.entry(id)?.linkUrl.flatMap(URL.init(string:)) else { return }
                UIApplication.shared.open(url)
            })
    }

    private var wallActions: InboxWallActions {
        InboxWallActions(open: open, leave: leave, delete: { leavings.delete($0.piece) }, play: { play($0.entryId) })
    }

    var body: some View {
        let all = InboxPiece.all(rows, store: store, library: model.store, activeId: coordinator.activeId(),
                                 activeProvider: activeProvider, unsavable: leavings.unsavable)
        let allArchived = store.archived
        let pieces = kindFilter.map { kind in all.filter { $0.kind == kind } } ?? all
        let archived = kindFilter.map { kind in allArchived.filter { $0.kind == kind } } ?? allArchived
        let empty = all.isEmpty && allArchived.isEmpty
        ZStack(alignment: .top) {
            // Under the wall: the first piece that comes lands on it as it draws back.
            InboxEmptyArt(shown: empty, wall: stage.wall, scheme: scheme) { drawing = $0 }
                .frame(width: width, height: max(0, height))
            VStack(alignment: .leading, spacing: 0) {
                if archiveNote {
                    InboxArchiveNote(scheme: scheme) {
                        store.entitlement.markArchiveNoteSeen()
                        withAnimation(Yoin.spatial) { archiveNote = false }
                    }
                    .padding(.top, 8)
                    .transition(.opacity.combined(with: .move(edge: .top)))
                }
                InboxWall(pieces: pieces, oldest: store.full ? all.last?.id : nil, now: now, stage: stage, scheme: scheme,
                          width: width, height: height, actions: wallActions) {
                    if !archived.isEmpty { archiveTool.transition(.opacity) }
                } foot: {
                    VStack(spacing: 0) {
                        if store.limit != nil || InboxDebug.capacityLink, !pieces.isEmpty, !(drawing ?? empty) {
                            InboxCapacityFootnote(count: store.load, limit: store.limit, scheme: scheme, onLearnMore: onCapacity)
                                .transition(.opacity)
                        }
                        if !archived.isEmpty { archivedSection(archived).transition(.opacity) }
                    }
                    .animation(Yoin.effects, value: archived.isEmpty)
                    .animation(Yoin.effects, value: drawing)
                }
            }
            .padding(.bottom, InboxUndoPill.button + 32)
        }
        .frame(minHeight: max(0, height), alignment: .top)
        .onChange(of: all, initial: true) { old, now in follow(old, now) }
        .onChange(of: Coming(entry: adding.landing?.entryId, landed: adding.landing?.landed == true, leaving: adding.leaving)) {
            expect()
        }
        // An audio file just added opens (Android: its row's own page).
        .onChange(of: adding.reveal, initial: true) { _, id in if let id { reveal(id) } }
        .onAppear {
            stage.takeLandings { InboxAddModel.shared.awaits($0) }
            stage.cardActions = InboxCardActions(
                play: play,
                playOn: { id, profileId in play(id, on: profileId) },
                research: { coordinator.research($0, profileId: $1) },
                addTo: { addToLibrary($0, profileId: $1) },
                openInYoin: openInYoin,
                original: originalActions,
                leave: { leave($0, $1, 0) })
            // Copies of shared files whose entries left while Yoin wasn't looking (archived, then the app went).
            InboxAudioFiles.shared.sweep()
            InboxImages.shared.sweep()
            // Pictures not read yet (shared while Yoin was away, a read cut short) are read now.
            InboxImages.shared.poke()
        }
        .onAppear {
            stage.there = true
            if let what = InboxOpened.shared.came() { reopen(what) }
        }
        .onDisappear {
            InboxOpened.shared.left()
            stage.leftPage()
        }
        .onChange(of: opened) { _, what in if stage.there { InboxOpened.shared.say(what) } }
        .task {
            // Accounts an entry has no answer from yet (one added since, a search cut short) are looked for now.
            coordinator.pruneProfiles()
            coordinator.matchMissing()
            // Shared links not read yet are read again (at most once a minute each).
            ShareToInbox.shared.rereadPending()
            // Kept playlists' songs missing answers from an account are looked for (YOI-63).
            matcher.matchMissing()
            InboxImages.shared.retryUnreached()
            #if DEBUG
            await demo()
            #endif
        }
        // An account added or signed in since (Android: the profiles flow): what it has no answers for is looked for.
        .onChange(of: coordinator.accounts().map(\.id)) {
            coordinator.matchMissing()
            matcher.matchMissing()
            InboxImages.shared.retryUnreached()
        }
        .pageCover(item: $songsPage) { page in
            InboxPlaylistPage(entryId: page.entryId)
                .navigationTransition(.zoom(sourceID: InboxZoom.source(page.entryId), in: zoom))
        }
        .pageCover(item: $imagePage) { page in
            InboxImagePage(entryId: page.entryId, onArchive: { archivedOnPage(page.entryId) })
                .navigationTransition(.zoom(sourceID: InboxZoom.source(page.entryId), in: zoom))
        }
        .environment(\.inboxZoom, zoom)
    }

    /// What the list says now: the layer over the page reads it, a card whose entry has gone goes too, and a new piece
    /// on top is seen coming when the page is near its top.
    private func follow(_ old: [InboxPiece], _ now: [InboxPiece]) {
        stage.pieces = Dictionary(now.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        if let open = stage.open, stage.pieces[open.entryId] == nil { stage.close(open, away: true) }
        if let first = now.first, !old.isEmpty, !old.contains(where: { $0.id == first.id }) { onScroll(.newOnTop) }
    }

    /// What is on its way from the add panel.
    private struct Coming: Equatable {
        var entry: String?
        var landed: Bool
        var leaving: Bool
    }

    private func expect() {
        let landing = adding.landing.flatMap { $0.landed ? nil : $0 }
        // Of another kind than the one picked, it would land nowhere.
        if let landing, let kind = LibraryMemory.shared.inboxKind, kind != landing.hit.kind { LibraryMemory.shared.inboxKind = nil }
        stage.expect(landing?.entryId, awaits: { InboxAddModel.shared.awaits($0) }) { onScroll(.top) }
    }

    /// Opens [id] once it stands on the wall.
    private func reveal(_ id: String) {
        adding.revealed()
        Task {
            for _ in 0..<40 {
                if let node = stage.wall[id], node.live, stage.there { return open(node) }
                try? await Task.sleep(for: .milliseconds(50))
            }
        }
    }

    #if DEBUG
    private func demo() async {
        // `-inboxDemo pictures -inboxImageOpen YES`: the chat screenshot's page (screenshots). The Inbox is built more
        // than once while Library settles, and a page on a pane that went goes with it: asked again while not up.
        if let id = InboxImagesDemo.openId {
            for _ in 0..<15 where !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(800))
                if InboxImagesDemo.pageShown { continue }
                imagePage = nil
                try? await Task.sleep(for: .milliseconds(100))
                imagePage = InboxImagePageRequest(entryId: id)
            }
        }
        InboxDemo.seedTextList()
        // `-inboxSongsPageDemo YES`: the first kept playlist's songs page (screenshots).
        if UserDefaults.standard.bool(forKey: "inboxSongsPageDemo"),
           let first = store.items.first(where: { $0.entry.keepsSongs }) {
            try? await Task.sleep(for: .milliseconds(800))
            songsPage = InboxPlaylistPageRequest(entryId: first.id)
        }
        // `-inboxExpand YES` (or an entry of `originals`): opened, once the wall is there.
        guard InboxOriginalsDemo.expandId != nil || InboxDemo.expandFirst else { return }
        try? await Task.sleep(for: .milliseconds(1_500))
        if !Task.isCancelled, let id = InboxOriginalsDemo.expandId ?? stage.wall.pieces.first?.entryId,
           let node = stage.wall[id], node.live { stage.open(node) }
    }
    #endif

    // MARK: Opening and leaving

    private var opened: InboxOpened.What? {
        songsPage.map { .songs($0.entryId) } ?? imagePage.map { .picture($0.entryId) } ?? stage.open.map { .card($0.entryId) }
    }

    /// Opens again what was open on the Inbox this one stands in for: a page as it was, a card out of its piece.
    private func reopen(_ what: InboxOpened.What) {
        Task {
            var still = Transaction()
            still.disablesAnimations = true
            switch what {
            case .songs(let id): withTransaction(still) { songsPage = InboxPlaylistPageRequest(entryId: id) }
            case .picture(let id): withTransaction(still) { imagePage = InboxImagePageRequest(entryId: id) }
            case .card(let id):
                for _ in 0..<20 {
                    try? await Task.sleep(for: .milliseconds(50))
                    guard stage.open == nil else { return }
                    if let node = stage.wall[id], node.live { return stage.open(node) }
                }
            }
        }
    }

    /// Opens [node]: its page, grown out of its cover or its print, or a card where it has none.
    private func open(_ node: InboxWallNode) {
        guard let page = node.piece.page else { return stage.open(node) }
        guard !opening else { return }
        opening = true
        Task {
            try? await Task.sleep(for: .milliseconds(600))
            opening = false
        }
        let id = node.entryId, entry = node.piece.row.entry
        switch page {
        case .picture: imagePage = InboxImagePageRequest(entryId: id)
        case .songs: songsPage = InboxPlaylistPageRequest(entryId: id)
        case let .detail(kind, provider, rawId):
            switch kind {
            case .album: model.open(InboxPane.album(entry, provider: provider, rawId: rawId, palette: node.piece.palette),
                                    tile: InboxZoom.source(id))
            case .playlist: model.openPlaylist(rawId)
            case .artist: model.openArtist(entry.title, id: rawId)
            case .song, .image: break
            }
        }
    }

    /// The album an entry names, enough for its page to open on; the page reads the rest.
    static func album(_ entry: InboxEntry, provider: String, rawId: String, palette: CoverPalette) -> Album {
        if let mock = InboxDemo.album(entry) { return mock }
        return Album(id: MediaId(provider: provider, rawId: rawId), title: entry.title, artist: entry.artist, year: 0,
                     palette: palette, tracks: [])
    }

    /// [node] let go of to a side: into the Library (-1), or out of the way (1). A playlist with songs still missing and
    /// a picture open their songs to be looked at, and spring home.
    private func leave(_ node: InboxWallNode, _ way: Int, _ velocity: CGFloat) {
        let piece = node.piece
        if way < 0 {
            if piece.checksSongs {
                UISelectionFeedbackGenerator().selectionChanged()
                if piece.isPrint { open(node) } else { songsPage = InboxPlaylistPageRequest(entryId: piece.id) }
                return
            }
            guard piece.canAddHere else { return }
        }
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        stage.leave(node, way, velocity: velocity)
        if way < 0 {
            leavings.add(piece, provider: activeProvider)
        } else {
            archive(piece)
        }
    }

    private func archive(_ piece: InboxPiece) {
        if leavings.archive(piece) == false, !store.entitlement.archiveNoteSeen {
            withAnimation(Yoin.spatial) { archiveNote = true }
        }
    }

    /// Archived on its own page: that goes back into its piece first, and the piece leaves from there.
    private func archivedOnPage(_ id: String) {
        Task {
            try? await Task.sleep(for: .milliseconds(reduceMotion ? 300 : 620))
            if let node = stage.wall[id], node.live {
                leave(node, 1, 0)
            } else if let piece = stage.pieces[id] {
                archive(piece)
            }
        }
    }

    // MARK: Under the wall

    /// Android's head tool: 已归档 at the end of the first day's line, in the order's look; it opens the archive and
    /// goes to it.
    private var archiveTool: some View {
        Button {
            UISelectionFeedbackGenerator().selectionChanged()
            withAnimation(Yoin.spatial) { archiveOpen = true }
            onScroll(.by(archiveTop - stage.pageFrame.minY))
        } label: {
            HStack(spacing: 6) {
                Text(InboxCopy.archived).yoinRole(Tokens.type.labelLarge).foregroundStyle(scheme.onSurface)
                YoinIcon("folder", size: 18).foregroundStyle(scheme.onSurfaceVariant)
            }
            .padding(.horizontal, Tokens.library.SORT_ROW_PRESS_BLEED.cg)
            .padding(.vertical, 10)
            .frame(minHeight: 48)
            .contentShape(.rect(cornerRadius: 12))
        }
        .buttonStyle(.plain).pointerHighlight()
        .offset(x: Tokens.library.SORT_ROW_PRESS_BLEED.cg)
        .accessibilityIdentifier("inboxArchiveTool")
    }

    /// 已归档 and how many, folded until tapped (the unlimited Inbox).
    private func archivedSection(_ archived: [InboxEntry]) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Button {
                withAnimation(Yoin.spatial) { archiveOpen.toggle() }
            } label: {
                HStack(spacing: 0) {
                    YoinIcon("folder", size: 18).foregroundStyle(scheme.onSurfaceVariant)
                    Text(InboxCopy.archived)
                        .yoinRole(Tokens.type.titleSmall)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .padding(.leading, 10)
                    Text(archived.count, format: .number)
                        .yoinRole(Tokens.type.labelMedium)
                        .foregroundStyle(scheme.onSurfaceVariant.opacity(0.72))
                        .contentTransition(.numericText())
                        .padding(.leading, 8)
                    Spacer(minLength: 0)
                    YoinIcon("chevron_down", size: 20)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .rotationEffect(.degrees(archiveOpen ? 180 : 0))
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
                .contentShape(.rect)
            }
            .buttonStyle(.plain).pointerHighlight()
            .sensoryFeedback(.selection, trigger: archiveOpen)
            .padding(.top, 16)
            .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minY } action: { archiveTop = $0 }
            LazyVStack(spacing: 0) {
                if archiveOpen {
                    ForEach(archived) { entry in archivedRow(entry).transition(.opacity) }
                }
            }
            .clipped()
            .animation(Yoin.spatial, value: archived.map(\.id))
        }
    }

    /// An archived entry: quieter, with the way back to the top of the list.
    private func archivedRow(_ entry: InboxEntry) -> some View {
        let pictures = entry.kind == .image ? store.pictures(entry.id) : nil
        return HStack(spacing: 14) {
            Group {
                if let image = pictures?.shown.first {
                    Color.clear
                        .overlay {
                            InboxPicture(url: InboxImages.shared.url(image), maxPixel: 200, scheme: scheme).scaledToFill()
                        }
                        .frame(width: 48, height: 48)
                        .clipShape(.rect(cornerRadius: 8, style: .continuous))
                } else {
                    InboxCover(kind: entry.kind, palette: palette(entry), size: 48, stroke: scheme.onSurface)
                }
            }
            .opacity(0.72)
            VStack(alignment: .leading, spacing: 0) {
                Text(pictures.map(InboxImageName.of) ?? InboxCopy.title(entry))
                    .yoinRole(Tokens.type.titleSmall)
                Text(pictures.map(InboxImageName.state) ?? entry.artist)
                    .yoinRole(Tokens.type.bodySmall)
            }
            .foregroundStyle(scheme.onSurfaceVariant)
            .lineLimit(1)
            .frame(maxWidth: .infinity, alignment: .leading)
            Button { withAnimation(Yoin.spatial) { coordinator.unarchive(entry.id) } } label: {
                YoinIcon("undo", size: 24)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .frame(width: 48, height: 48)
                    .contentShape(.circle)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(InboxCopy.unarchive)
            .accessibilityIdentifier("inboxUnarchive-\(entry.id)")
        }
        .padding(.leading, 16)
        .padding(.trailing, 8)
        .padding(.vertical, 4)
        .frame(minHeight: 56)
    }

    private func palette(_ entry: InboxEntry) -> CoverPalette {
        InboxCovers.palette(entry, store: model.store, activeId: coordinator.activeId())
    }

    // MARK: What an opened piece asks for

    /// Another account's Add: at once, the entry stays where it is.
    private func addToLibrary(_ id: String, profileId: String?) {
        Task {
            if case .failure = await coordinator.addToLibrary(id, profileId: profileId) {
                PlaylistActions.shared.show(InboxCopy.addFailed)
            }
        }
    }

    /// A shared entry opened through Open in Yoin's routing (its own service's account, else a search), with no
    /// card (Android #493: the row's end button and 在 Yoin 中打开).
    private func openInYoin(_ entry: InboxEntry) {
        // A Navidrome share (Inbox phase 2): several songs open as their list, one plays.
        if entry.fromNavidromeShare {
            if store.playlist(entry.id) != nil {
                songsPage = InboxPlaylistPageRequest(entryId: entry.id)
            } else {
                Task { await InboxPlayback.shared.playOriginal(entry.id) }
            }
            return
        }
        // A playlist whose songs are kept (a NetEase / QQ Music playlist, a list split from text): its songs' page.
        if entry.keepsSongs {
            songsPage = InboxPlaylistPageRequest(entryId: entry.id)
            return
        }
        // An artist put in from a menu with no public link: Yoin's own page, in the account it came from.
        if entry.opensArtistPage { return InboxQuickAdd.shared.openArtist(entry, model: model) }
        guard let url = entry.linkUrl, let link = OpenInLink.findFirst(url) else { return }
        model.openIn.open(link)
    }

    /// The version one account found; a kept playlist's found songs there.
    private func play(_ id: String, on profileId: String) {
        Task {
            if store.entry(id)?.keepsSongs == true {
                await InboxPlaylistActions.play(id, profileId: profileId, model: model)
            } else {
                await InboxPlayback.shared.playOn(id, profileId: profileId)
            }
        }
    }

    /// Android `play`: pause or go on when it is what plays; else its own audio, else the version the account in use
    /// found; a share gone since is tried again (and if it is still gone, the notice says so).
    private func play(_ id: String) {
        guard let row = rows.first(where: { $0.id == id }) else { return }
        let here = row.accounts.first { $0.isActive && $0.isFound }
        if row.playState != .idle {
            model.player.togglePlayPause()
        } else if row.original?.playable == true {
            Task { await InboxPlayback.shared.playOriginal(id) }
        } else if let here {
            Task { await InboxPlayback.shared.playOn(id, profileId: here.profileId) }
        } else if row.original != nil {
            Task { await InboxPlayback.shared.playOriginal(id) }
        }
    }

    /// 下载到手机文件: the share's zip fetched, then the system's share sheet (Save to Files) takes it.
    private func download(_ id: String) {
        Task {
            guard let file = await InboxPlayback.shared.download(id) else { return }
            _ = ShareExport.present(file: file, caption: nil, anchor: nil) { saved in
                if saved { PlaylistActions.shared.show(InboxOriginalCopy.downloadSaved) }
                try? FileManager.default.removeItem(at: file)
            }
        }
    }
}

/// Where the Inbox asks Library's page to scroll.
enum InboxScroll: Equatable {
    /// This many points further down.
    case by(CGFloat)
    /// To its top, wherever it is.
    case top
    /// A piece has come in on top: up to it, when the page is near enough.
    case newOnTop
}

/// Debug builds: the capacity page (its debug switch) stays one link away even when the Inbox has no cap.
enum InboxDebug {
    static var capacityLink: Bool {
        #if DEBUG
        true
        #else
        false
        #endif
    }
}

/// The free Inbox's one-time note after a first archive (Android InboxArchiveNote).
struct InboxArchiveNote: View {
    var scheme: CoverScheme
    var onDismiss: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            YoinIcon("info", size: 20).foregroundStyle(scheme.onSurfaceVariant)
            Text(InboxCopy.archiveNote)
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(scheme.onSurfaceVariant)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button(InboxCopy.archiveNoteOK, action: onDismiss)
                .font(.gsf(14, .medium))
                .foregroundStyle(scheme.primary)
                .padding(.horizontal, 8)
        }
        .padding(.leading, 16)
        .padding(.vertical, 12)
        .padding(.trailing, 8)
        .background(scheme.surfaceContainerHigh, in: .rect(cornerRadius: 16, style: .continuous))
        .padding(.horizontal, 16)
        .padding(.vertical, 4)
    }
}

/// The list's last word, small and out of the way (owner 12-04): "7/10", and under it, smaller, an underlined link
/// to the capacity page. Nothing up top counts; only this footnote does.
struct InboxCapacityFootnote: View {
    var count: Int
    var limit: Int?
    var scheme: CoverScheme
    var onLearnMore: () -> Void

    var body: some View {
        VStack(spacing: 0) {
            if let limit {
                Text(InboxCopy.footnoteCount(count, limit))
                    .yoinRole(Tokens.type.labelSmall)
                    .foregroundStyle(scheme.onSurfaceVariant.opacity(0.8))
                    .accessibilityLabel(InboxCopy.footnoteCountSpoken(count, limit))
            }
            Button(action: onLearnMore) {
                Text(InboxCopy.footnoteLearn)
                    .font(.gsf(10, .medium))
                    .underline()
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .contentShape(.capsule)
            }
            .buttonStyle(.plain)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 20)
        .padding(.bottom, 4)
    }
}
