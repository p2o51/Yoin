import SwiftUI

/// The Inbox page inside Library's scroll (Android ui/inbox/InboxPane.kt): the list, newest first, each row with
/// its cover, title, byline and the tiny line (the way in, its age, a glyph per account); a tap opens the
/// per-account lines; the button at the end, or a pull toward the start, adds it to the library of the account in
/// use; a pull toward the end archives it. No count up top (owner 12-04: a count nags); the list's last word is
/// the footnote "7/10" with a link to the capacity page. Nothing listed: the doodle and one line.
struct InboxPane: View {
    @Environment(AppModel.self) private var model
    var width: CGFloat
    var scheme: CoverScheme
    /// The kind the Inbox chip's split pill picked (YOI-92); nil = every kind. The rows and the archive narrow
    /// to it; the cap, the footnote and which row rolls off next still count every row.
    var kindFilter: InboxKind? = nil
    /// The tools line's 已归档: Library scrolls to the archive, which it opens.
    var onShowArchive: () -> Void = {}
    /// The drop area's ways in that go through the "+" sheet (粘贴 with no picture, 听歌识曲, 更多方式).
    var onAddWay: (WidgetLink.InboxWay) -> Void = { _ in }
    var onCapacity: () -> Void

    @State private var expanded: String?
    @State private var archiveOpen = false
    @State private var archiveNote = false
    @State private var now = Date()
    /// A kept playlist's songs page (YOI-63).
    @State private var songsPage: InboxPlaylistPageRequest?
    /// An opened screenshot or photo (YOI-97).
    @State private var imagePage: InboxImagePageRequest?

    private var store: InboxStore { .shared }
    private var coordinator: InboxCoordinator { .shared }
    private var matcher: InboxPlaylistMatcher { .shared }

    /// The scrapbook's lanes (Android ScrapLaneMin): two on a phone, else as many as fit at least 210 wide.
    static func lanes(width: CGFloat) -> Int {
        width < 600 ? 2 : max(2, Int((width - 24 + 4) / (210 + 4)))
    }

    private var rows: [InboxRowUI] {
        InboxRowUI.rows(store.items, accounts: coordinator.accounts(), activeId: coordinator.activeId(),
                        searching: coordinator.searching, playlistMatches: store.book.playlistMatches,
                        active: matcher.active, pending: matcher.pending, saving: matcher.saving,
                        originals: store.originals,
                        nowPlaying: InboxNowPlaying(model.player.currentTrack, isPlaying: model.player.isPlaying))
    }

    /// What the rows do with an entry's own audio (Inbox phase 2).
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

    var body: some View {
        let allRows = rows
        let allArchived = store.archived
        let rows = kindFilter.map { kind in allRows.filter { $0.entry.kind == kind } } ?? allRows
        let archived = kindFilter.map { kind in allArchived.filter { $0.kind == kind } } ?? allArchived
        VStack(alignment: .leading, spacing: 0) {
            // The tools line every view of Library has under its chips (YOI-92): the Inbox's is its archive.
            if !archived.isEmpty { toolsRow }
            if archiveNote {
                InboxArchiveNote(scheme: scheme) {
                    store.entitlement.markArchiveNoteSeen()
                    withAnimation(Yoin.spatial) { archiveNote = false }
                }
                .padding(.top, 8)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
            // 什么都可以丢进来 (YOI-97): the way in, on top, in place of the old "+".
            InboxDropArea(scheme: scheme, onPaste: paste, onPicked: { keep($0, origin: .picked) },
                          onListen: InboxFeatures.recognitionEnabled ? { onAddWay(.identify) } : nil,
                          onMore: { onAddWay(.add) })
            if allRows.isEmpty && allArchived.isEmpty {
                DoodleColumn(marks: InboxDoodle.marks, scheme: scheme, drawKey: "inbox", reserve: 120) {
                    Text(InboxCopy.empty)
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.horizontal, 32)
                .padding(.top, 48)
                .frame(maxWidth: .infinity)
                .transition(.opacity)
            } else {
                scrapbook(rows, oldest: store.full ? allRows.last?.id : nil)
                if !archived.isEmpty { archivedSection(archived) }
                if let limit = store.limit {
                    InboxCapacityFootnote(count: store.load, limit: limit, scheme: scheme, onLearnMore: onCapacity)
                } else if InboxDebug.capacityLink {
                    InboxCapacityFootnote(count: store.load, limit: nil, scheme: scheme, onLearnMore: onCapacity)
                }
            }
        }
        .padding(.bottom, 24)
        .animation(.spring(response: 0.36, dampingFraction: 0.72).speed(LaunchConfig.animationSpeed), value: rows.map(\.id))
        .animation(Yoin.effects, value: rows)
        .onAppear {
            if InboxDemo.expandFirst, expanded == nil { expanded = rows.first?.id }
            if let id = InboxOriginalsDemo.expandId, expanded == nil { expanded = id }
        }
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
            #endif
        }
        // An account added or signed in since (Android: the profiles flow): what it has no answers for is looked for.
        .onChange(of: coordinator.accounts().map(\.id)) {
            coordinator.matchMissing()
            matcher.matchMissing()
            InboxImages.shared.retryUnreached()
        }
        .sheet(item: $songsPage) { InboxPlaylistPage(entryId: $0.entryId) }
        .sheet(item: $imagePage) { InboxImagePage(entryId: $0.entryId) }
        .onAppear {
            // Copies of shared files whose entries left while Yoin wasn't looking (archived, then the app went).
            InboxAudioFiles.shared.sweep()
            InboxImages.shared.sweep()
            // Pictures not read yet (shared while Yoin was away, a read cut short) are read now.
            InboxImages.shared.poke()
        }
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(60))
                now = Date()
            }
        }
    }

    /// Android InboxToolsRow: 已归档 at the line's end, in the order's look; it opens the archive and goes to it.
    private var toolsRow: some View {
        HStack(spacing: 0) {
            Spacer(minLength: 0)
            Button {
                withAnimation(Yoin.spatial) { archiveOpen = true }
                onShowArchive()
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
        }
        .padding(.horizontal, 16)
    }

    /// The scrapbook (YOI-97): each day under its header, its pieces in lanes; an opened entry spans them.
    private func scrapbook(_ rows: [InboxRowUI], oldest: String?) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(InboxDays.group(rows)) { day in
                InboxDayHeader(label: InboxDays.label(day.key, now: now), count: day.rows.count, scheme: scheme)
                InboxLanes(lanes: Self.lanes(width: width)) {
                    ForEach(day.rows) { row in
                        piece(row, oldest: oldest)
                            .inboxLaneFull(expanded == row.id && row.entry.kind != .image)
                            .transition(.asymmetric(
                                insertion: .scale(scale: 0.88, anchor: .top).combined(with: .opacity),
                                removal: .opacity))
                    }
                }
                .padding(.horizontal, 12)
                .padding(.top, 4)
            }
        }
    }

    /// One piece: a picture (it opens its page), else the entry as a sticker, or opened, its full row on a card.
    @ViewBuilder private func piece(_ row: InboxRowUI, oldest: String?) -> some View {
        if row.entry.kind == .image {
            if let image = store.image(row.id) {
                InboxImagePiece(row: row, image: image, now: now, scheme: scheme,
                                onOpen: { imagePage = InboxImagePageRequest(entryId: row.id) },
                                onArchive: { archive(row.id) })
            }
        } else {
            let open = expanded == row.id
            InboxRowView(row: row, now: now, expanded: open, rollsOffNext: oldest == row.id,
                         scheme: scheme,
                         onToggle: { withAnimation(Yoin.spatial) { expanded = expanded == row.id ? nil : row.id } },
                         onAddToLibrary: { addToLibrary(row.id, profileId: $0) },
                         onResearch: { coordinator.research(row.id, profileId: $0) },
                         onArchive: { archive(row.id) },
                         onOpen: { openInYoin(row.entry) },
                         onPlayPlaylist: { profileId in
                             Task { await InboxPlaylistActions.play(row.id, profileId: profileId, model: model) }
                         },
                         onSavePlaylist: { matcher.savePlaylist(row.id, profileId: $0) },
                         actions: originalActions,
                         sticker: true)
                .padding(.vertical, open ? 6 : 0)
                .background(open ? scheme.surfaceContainerLow : .clear, in: .rect(cornerRadius: 24, style: .continuous))
                .padding(.horizontal, open ? 6 : 0)
                .padding(.vertical, open ? 8 : 0)
        }
    }

    /// 粘贴: the pictures on the clipboard come in; with none, the "+" sheet reads it for a link or a list.
    private func paste() {
        let datas = InboxClipboard.images()
        guard !datas.isEmpty else { return onAddWay(.paste) }
        keep(datas, origin: .pasted)
    }

    /// Keeps pictures picked or pasted; a picture that can't be kept says so.
    private func keep(_ datas: [Data], origin: InboxOrigin) {
        guard !datas.isEmpty else { return }
        Task {
            var failed = false
            for data in datas.prefix(InboxImages.maxPerShare) {
                switch await InboxImages.shared.importData(data, name: nil, origin: origin) {
                case .kept: break
                default: failed = true
                }
            }
            if failed { PlaylistActions.shared.show(InboxImageCopy.dropKeptFailed) }
        }
    }

    private func archivedSection(_ archived: [InboxEntry]) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Button {
                withAnimation(Yoin.spatial) { archiveOpen.toggle() }
            } label: {
                HStack(spacing: 10) {
                    YoinIcon("folder", size: 18).foregroundStyle(scheme.onSurfaceVariant)
                    Text("\(InboxCopy.archived) · \(archived.count)")
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(scheme.onSurfaceVariant)
                    Spacer(minLength: 0)
                    YoinIcon("chevron_down", size: 20)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .rotationEffect(.degrees(archiveOpen ? 180 : 0))
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .padding(.top, 16)
            if archiveOpen {
                ForEach(archived) { entry in
                    HStack(spacing: 14) {
                        if entry.kind == .image {
                            let image = store.image(entry.id)
                            if let image {
                                InboxPicture(url: InboxImages.shared.url(image), maxPixel: 200, scheme: scheme)
                                    .aspectRatio(contentMode: .fill)
                                    .frame(width: 48, height: 48)
                                    .clipShape(.rect(cornerRadius: 8, style: .continuous))
                                    .opacity(0.72)
                            } else {
                                InboxCover(kind: entry.kind, palette: palette(entry), size: 48, stroke: scheme.onSurface)
                                    .opacity(0.72)
                            }
                            VStack(alignment: .leading, spacing: 2) {
                                Text(image.map(InboxImageName.of) ?? InboxImageCopy.kind)
                                    .yoinRole(Tokens.type.titleSmall).foregroundStyle(scheme.onSurface).lineLimit(1)
                                if let image {
                                    Text(InboxImageName.state(image))
                                        .yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant).lineLimit(1)
                                }
                            }
                        } else {
                            InboxCover(kind: entry.kind, palette: palette(entry), size: 48, stroke: scheme.onSurface)
                                .opacity(0.72)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(entry.title).yoinRole(Tokens.type.titleSmall).foregroundStyle(scheme.onSurface).lineLimit(1)
                                Text(entry.artist).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant).lineLimit(1)
                            }
                        }
                        Spacer(minLength: 0)
                        Button(InboxCopy.unarchive) { coordinator.unarchive(entry.id) }
                            .font(.gsf(14, .medium))
                            .foregroundStyle(scheme.primary)
                    }
                    .padding(.leading, 16)
                    .padding(.trailing, 8)
                    .padding(.vertical, 4)
                    .transition(.opacity)
                }
            }
        }
    }

    private func palette(_ entry: InboxEntry) -> CoverPalette {
        InboxCovers.palette(entry, store: model.store, activeId: coordinator.activeId())
    }

    private func addToLibrary(_ id: String, profileId: String?) {
        Task {
            if case .failure = await coordinator.addToLibrary(id, profileId: profileId) {
                PlaylistActions.shared.show(InboxCopy.addFailed)
            }
        }
    }

    /// Archives [id] (a pull to the end, or the opened row's 归档): a toast offers Undo; the free Inbox's first
    /// archive also shows the one-time note that archived items aren't kept there.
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

    /// The cover's tap (Android `play`): pause or go on when it is what plays; else its own audio, else the version the
    /// account in use found; a share gone since is tried again (and if it is still gone, the notice says so).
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

    private func archive(_ id: String) {
        guard let result = coordinator.archive(id) else { return }
        // A shared file's copy goes once Undo has had its time (owner's decision: archived means gone).
        if store.original(id)?.type == .file {
            InboxAudioFiles.shared.sweep(after: .milliseconds(InboxAudioFiles.graceMs + 1_000))
        }
        if store.image(id) != nil {
            InboxImages.shared.sweep(after: .milliseconds(InboxImages.graceMs + 1_000))
        }
        if !result.kept, !store.entitlement.archiveNoteSeen {
            withAnimation(Yoin.spatial) { archiveNote = true }
        }
        PlaylistActions.shared.show(InboxCopy.archived, action: .init(label: InboxCopy.undo) {
            InboxCoordinator.shared.undoArchive(result)
        })
    }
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

// MARK: - Row

/// One entry (Android InboxRow). A pull toward the start past 38 % of the row (or a fling) adds it to the library
/// of the account in use, toward the end archives it; the pill behind turns to the accent with the done mark as the
/// pull crosses the line (a tick), and the row folds away once committed.
struct InboxRowView: View {
    var row: InboxRowUI
    var now: Date
    var expanded: Bool
    var rollsOffNext: Bool
    var scheme: CoverScheme
    var onToggle: () -> Void
    var onAddToLibrary: (_ profileId: String?) -> Void
    var onResearch: (_ profileId: String) -> Void
    var onArchive: () -> Void
    /// Open in Yoin (a shared playlist, artist or link not read yet; and any entry kept from a link); a playlist whose
    /// songs are kept opens its songs' page.
    var onOpen: () -> Void = {}
    /// A kept playlist's Play and Save playlist in one account.
    var onPlayPlaylist: (_ profileId: String) -> Void = { _ in }
    var onSavePlaylist: (_ profileId: String) -> Void = { _ in }
    /// An entry's own audio and the versions its accounts found (Inbox phase 2).
    var actions = InboxOriginalActions()
    /// The scrapbook's face (YOI-97, Android InboxSongSticker): closed, a sticker in its lane (the cover, a small
    /// label with the title, the byline and the row's one button); opened, the full row with its accounts.
    var sticker = false

    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var offset: CGFloat = 0
    @State private var rowWidth: CGFloat = 1
    @State private var committed = 0
    @State private var landingPop = false

    static let cover: CGFloat = 64
    static let commitFraction: CGFloat = 0.38
    static let commitVelocity: CGFloat = 1_400

    private var line: CGFloat { rowWidth * Self.commitFraction }
    /// Negative offset = toward the start in a left-to-right layout.
    private var towardStart: CGFloat { direction == .rightToLeft ? offset : -offset }
    private var armedAdd: Bool { towardStart > line && row.canAddHere }
    private var armedArchive: Bool { -towardStart > line }

    var body: some View {
        VStack(spacing: 0) {
            face
                .offset(x: offset)
                .background { pills }
                .gesture(InboxRowPan(changed: dragged, ended: released))
            if expanded, let original = row.original {
                InboxOriginalPanel(
                    row: row, original: original, scheme: scheme,
                    onPlayOriginal: { actions.playOriginal(row.id) },
                    onRename: { title, artist in actions.rename(row.id, title, artist) },
                    onDownload: { actions.download(row.id) },
                    onPlayOn: { actions.playOn(row.id, $0) },
                    onAdd: { account in account.isActive ? commit(add: true) : onAddToLibrary(account.profileId) },
                    onPlayPlaylist: onPlayPlaylist,
                    onArchive: { commit(add: false) },
                    onOpenLink: original.type == .navidromeShare ? { actions.openLink(row.id) } : nil,
                    onOpenTracks: row.opensTrackList ? onOpen : nil)
                    .transition(.opacity.combined(with: .move(edge: .top)))
            } else if expanded {
                InboxMatchPanel(accounts: row.entry.kind.matchable && !row.entry.pending ? row.accounts : [],
                                playlistAccounts: row.playlistAccounts,
                                scheme: scheme,
                                onAdd: { account in account.isActive ? commit(add: true) : onAddToLibrary(account.profileId) },
                                onResearch: { onResearch($0.profileId) },
                                onPlayPlaylist: onPlayPlaylist,
                                onSavePlaylist: onSavePlaylist,
                                onArchive: { commit(add: false) },
                                onOpen: row.entry.opensInYoin || row.entry.keepsSongs ? onOpen : nil,
                                opensSongs: row.entry.keepsSongs)
                    .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .clipped()
        .scaleEffect(landingPop ? 0.88 : 1, anchor: .leading)
        .offset(y: landingPop ? 26 : 0)
        .opacity(landingPop ? 0 : 1)
        .onAppear {
            guard !reduceMotion, InboxRecognizeModel.recentLandingId == row.id else { return }
            InboxRecognizeModel.recentLandingId = nil
            landingPop = true
            Task { @MainActor in
                try? await Task.sleep(for: .milliseconds(190))
                withAnimation(.spring(response: 0.36, dampingFraction: 0.66).speed(LaunchConfig.animationSpeed)) {
                    landingPop = false
                }
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { rowWidth = max(1, $0) }
        .sensoryFeedback(.impact(weight: .light), trigger: armedAdd || armedArchive)
        .accessibilityElement(children: .contain)
        .accessibilityActions {
            if row.canPlay {
                Button(row.playState == .playing ? InboxOriginalCopy.pause : InboxOriginalCopy.play) { actions.play(row.id) }
            }
            if row.canAddHere { Button(InboxCopy.addToLibrary) { commit(add: true) } }
            if row.entry.keepsSongs {
                Button(InboxPlaylistCopy.view, action: onOpen)
            } else if row.entry.opensInYoin {
                Button(InboxCopy.openInYoin, action: onOpen)
            }
            Button(InboxCopy.archive) { commit(add: false) }
        }
    }

    @ViewBuilder private var face: some View {
        if sticker && !expanded { stickerFace } else { main }
    }

    /// A sticker: the cover in its own shape (it plays, as the row's does; else it opens), and under it a small label
    /// (a tap opens the full row) with the title, the byline, and the mark line beside the row's one button.
    private var stickerFace: some View {
        let lean = ScrapLean(row.id)
        return VStack(spacing: 6) {
            InboxCover(kind: row.entry.kind, palette: InboxCovers.palette(row.entry, store: model.store,
                                                                         activeId: model.profiles.activeId),
                       size: nil, stroke: scheme.onSurface)
                .dotDissolve(rollsOffNext ? 0.42 : 0)
                .animation(Yoin.slowEffects, value: rollsOffNext)
                .overlay { InboxCoverPlayMark(state: row.playState, scheme: scheme) }
                .animation(Yoin.effects, value: row.playState)
                .padding(.horizontal, rowWidth * 0.07)
                .contentShape(.rect)
                .onTapGesture { row.canPlay ? actions.play(row.id) : onToggle() }
                .sensoryFeedback(.selection, trigger: row.playState)
            VStack(alignment: .leading, spacing: 1) {
                Text(InboxCopy.title(row.entry))
                    .yoinRole(Tokens.type.titleSmall)
                    .foregroundStyle(scheme.onSurface)
                    .lineLimit(2)
                    .padding(.trailing, 8)
                byline.yoinRole(Tokens.type.bodySmall).lineLimit(1).padding(.trailing, 8)
                HStack(spacing: 0) {
                    markLine.frame(maxWidth: .infinity, alignment: .leading)
                    action
                }
            }
            .padding(.leading, 12)
            .padding(.trailing, 4)
            .padding(.top, 8)
            .padding(.bottom, 4)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(scheme.surfaceContainerHigh, in: .rect(cornerRadius: 14, style: .continuous))
            .contentShape(.rect)
            .onTapGesture(perform: onToggle)
        }
        .rotationEffect(.degrees(lean.tilt))
        .padding(.horizontal, 6)
        .padding(.top, 12)
        .padding(.bottom, 8)
    }

    private var main: some View {
        HStack(spacing: 0) {
            InboxCover(kind: row.entry.kind, palette: InboxCovers.palette(row.entry, store: model.store,
                                                                         activeId: model.profiles.activeId),
                       size: Self.cover, stroke: scheme.onSurface)
                // The oldest, in a full Inbox, breaks up into dots: it rolls off next (no words).
                .dotDissolve(rollsOffNext ? 0.42 : 0)
                .animation(Yoin.slowEffects, value: rollsOffNext)
                // The playing or paused mark while it is what plays (Inbox phase 2).
                .overlay { InboxCoverPlayMark(state: row.playState, scheme: scheme) }
                .animation(Yoin.effects, value: row.playState)
                // The cover plays (Inbox phase 2): its own audio, else the version the account in use has.
                .contentShape(.rect)
                .highPriorityGesture(TapGesture().onEnded { if row.canPlay { actions.play(row.id) } }, including: row.canPlay ? .all : .subviews)
                .sensoryFeedback(.selection, trigger: row.playState)
            Spacer().frame(width: 14)
            VStack(alignment: .leading, spacing: 2) {
                Text(InboxCopy.title(row.entry))
                    .yoinRole(Tokens.type.titleMedium)
                    .foregroundStyle(scheme.onSurface)
                    .lineLimit(1)
                byline.yoinRole(Tokens.type.bodySmall).lineLimit(1)
                markLine.padding(.top, 2)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Spacer().frame(width: 8)
            action
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .contentShape(.rect)
        .onTapGesture(perform: onToggle)
        .background(Color.clear)
    }

    /// The row's one button: Add to the account in use, else ▶ (or its songs), its songs' page, Open in Yoin, or
    /// search again.
    @ViewBuilder private var action: some View {
        if let progress = row.progress {
            // Its songs being matched: Android's wavy ring and "32/64" (a plain ring here); a tap opens the page.
            InboxPlaylistRing(progress: progress, scheme: scheme, action: onOpen)
        } else if row.canAddHere {
            Button { commit(add: true) } label: {
                YoinIcon("library_add", size: 24)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: 40, height: 40)
                    .background(scheme.secondaryContainer, in: .circle)
                    .frame(width: 48, height: 48)
                    .contentShape(.circle)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(InboxCopy.addToLibrary)
        } else if row.original?.playable == true {
            // Nowhere to add it yet, but it plays (Inbox phase 2): ▶, or its songs for an album or playlist.
            Button { row.opensTrackList ? onOpen() : actions.play(row.id) } label: {
                YoinIcon(row.playState == .playing && !row.opensTrackList ? "pause_filled" : "play_filled", size: 24)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: 40, height: 40)
                    .background(scheme.secondaryContainer, in: .circle)
                    .frame(width: 48, height: 48)
                    .contentShape(.circle)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(row.opensTrackList ? InboxOriginalCopy.openTracks : InboxOriginalCopy.play)
        } else if row.entry.keepsSongs {
            // A playlist whose songs are kept: its songs' page.
            Button(action: onOpen) {
                YoinIcon("playlist", size: 22)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: 40, height: 40)
                    .background(scheme.secondaryContainer, in: .circle)
                    .frame(width: 48, height: 48)
                    .contentShape(.circle)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(InboxPlaylistCopy.view)
        } else if row.entry.opensInYoin {
            // A playlist, an artist, a link not read yet: no library to add it to here, it opens in Yoin.
            Button(action: onOpen) {
                YoinIcon("launch", size: 22)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: 40, height: 40)
                    .background(scheme.secondaryContainer, in: .circle)
                    .frame(width: 48, height: 48)
                    .contentShape(.circle)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(InboxCopy.openInYoin)
        } else {
            Button(action: onToggle) {
                YoinIcon("refresh", size: 24)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .frame(width: 48, height: 48)
                    .contentShape(.circle)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(InboxCopy.notFound)
        }
    }

    /// "Artist · album" for a song; "Album · artist", "Playlist · curator", "Artist" otherwise, the second part
    /// quieter; a link not read yet "Will match later".
    private var byline: Text {
        let muted = scheme.onSurfaceVariant
        if row.entry.pending { return Text(InboxCopy.matchLater).foregroundStyle(muted) }
        let kindWord = InboxCopy.kind(row.entry.kind)
        let first = kindWord ?? row.entry.artist
        let second = kindWord != nil ? row.entry.artist : row.entry.album
        var t = Text(first).foregroundStyle(muted)
        if let second, !second.isEmpty { t = Text("\(t)\(Text(" · \(second)").foregroundStyle(muted.opacity(0.72)))") }
        return t
    }

    /// The tiny line: the way in, its age, and a glyph per account (dim where it isn't found).
    private var markLine: AnyView {
        let muted = scheme.onSurfaceVariant
        let minutes = Int(max(0, now.timeIntervalSince1970 * 1000 - Double(row.entry.listedAt)) / 60_000)
        if let original = row.original {
            // Audio of its own (Inbox phase 2): where it is from, then whether it plays ("Navidrome 分享  可直接播").
            return AnyView(HStack(spacing: 0) {
                YoinIcon(original.icon, size: 13).foregroundStyle(muted)
                Spacer().frame(width: 4)
                Text(original.sourceLabel)
                    .yoinRole(Tokens.type.labelSmall)
                    .foregroundStyle(muted)
                    .lineLimit(1)
                    .layoutPriority(1)
                Spacer().frame(width: 6)
                Text(original.stateLabel)
                    .yoinRole(Tokens.type.labelSmall)
                    .foregroundStyle(original.expired ? scheme.error.opacity(0.8) : scheme.primary)
                    .lineLimit(1)
                    .layoutPriority(1)
                Spacer().frame(width: 8)
                // Android: the age ends the line (no account glyphs: the opened row lists where it can go).
                Text(InboxCopy.age(minutes: minutes))
                    .yoinRole(Tokens.type.labelSmall)
                    .foregroundStyle(muted.opacity(0.72))
                    .lineLimit(1)
            })
        }
        return AnyView(HStack(spacing: 0) {
            YoinIcon(InboxCopy.originIcon(row.entry.origin), size: 13).foregroundStyle(muted)
            Spacer().frame(width: 4)
            Text("\(InboxCopy.origin(row.entry.origin, service: row.entry.originService)) · \(InboxCopy.age(minutes: minutes))")
                .yoinRole(Tokens.type.labelSmall)
                .foregroundStyle(muted)
                .lineLimit(1)
            Spacer().frame(width: 8)
            // A playlist, an artist or a link not read yet isn't matched: no account glyphs. A playlist whose songs are
            // kept: one per account, bright where any song was found.
            ForEach(row.entry.kind.matchable && !row.entry.pending ? row.accounts : []) { account in
                YoinIcon(InboxCovers.glyph(account.provider), size: 12)
                    .foregroundStyle(account.isFound ? muted : scheme.outlineVariant.opacity(0.7))
                    .padding(.leading, 3)
                    .accessibilityHidden(true)
            }
            ForEach(row.playlistAccounts) { account in
                YoinIcon(InboxCovers.glyph(account.provider), size: 12)
                    .foregroundStyle(account.foundCount > 0 ? muted : scheme.outlineVariant.opacity(0.7))
                    .padding(.leading, 3)
                    .accessibilityHidden(true)
            }
        })
    }

    /// The pills a pull opens behind the row: toward the start 加入资料库 (primary), toward the end 归档 (tertiary).
    private var pills: some View {
        let pulled = abs(offset)
        let toStart = towardStart > 0
        let armed = toStart ? armedAdd : armedArchive
        let fill = toStart ? (armed ? scheme.primary : scheme.secondaryContainer) : (armed ? scheme.tertiary : scheme.tertiaryContainer)
        let ink = toStart ? (armed ? scheme.onPrimary : scheme.onSecondaryContainer) : (armed ? scheme.onTertiary : scheme.onTertiaryContainer)
        let icon = toStart ? (armed ? "library_added" : "library_add") : (armed ? "check" : "folder")
        let label = toStart ? (committed < 0 ? InboxCopy.addedToLibrary : InboxCopy.addToLibrary)
            : (committed > 0 ? InboxCopy.archived : InboxCopy.archive)
        let width = max(0, pulled - 8)
        // The pill opens on the side the row left (absolute: content moved left opens the right end).
        return HStack(spacing: 0) {
            if offset < 0 { Spacer(minLength: 0) }
            if pulled > 0.5 {
                HStack(spacing: 8) {
                    YoinIcon(icon, size: 24)
                        .scaleEffect(min(1.15, 0.6 + 0.4 * pulled / max(1, line)))
                    if armed && width > 150 {
                        Text(label).yoinRole(Tokens.type.labelLarge).lineLimit(1)
                            .opacity(Double(min(1, (width - 150) / 60)))
                    }
                }
                .foregroundStyle(ink)
                .frame(width: width)
                .frame(maxHeight: .infinity)
                .background(fill, in: .capsule)
                .padding(.vertical, 6)
                .animation(Yoin.effects, value: armed)
            }
            if offset > 0 { Spacer(minLength: 0) }
        }
        .environment(\.layoutDirection, .leftToRight)
        .frame(maxWidth: .infinity)
    }

    private func dragged(_ dx: CGFloat) {
        guard committed == 0 else { return }
        var next = dx
        // No add here (not found in the account in use): the pull toward the start only gives a little.
        let start = direction == .rightToLeft ? next : -next
        if start > 0 && !row.canAddHere { next = (direction == .rightToLeft ? 1 : -1) * min(start, 24 + (start - 24) * 0.15) }
        offset = next
    }

    private func released(_ velocity: CGFloat) {
        guard committed == 0 else { return }
        let towardStartVelocity = direction == .rightToLeft ? velocity : -velocity
        if (armedAdd || (towardStartVelocity > Self.commitVelocity && row.canAddHere && towardStart > 24)) {
            commit(add: true)
        } else if armedArchive || (-towardStartVelocity > Self.commitVelocity && -towardStart > 24) {
            commit(add: false)
        } else {
            withAnimation(Yoin.spatial) { offset = 0 }
        }
    }

    /// Slides the row out the way it went (or the way the action goes, from a button), then the action runs and the
    /// list folds the row away.
    private func commit(add: Bool) {
        guard committed == 0 else { return }
        if add && !row.canAddHere { return }
        committed = add ? -1 : 1
        let sign: CGFloat = (add ? -1 : 1) * (direction == .rightToLeft ? -1 : 1)
        if reduceMotion {
            add ? onAddToLibrary(nil) : onArchive()
            return
        }
        withAnimation(Yoin.spatial) { offset = sign * rowWidth } completion: {
            withAnimation(Yoin.spatial) { add ? onAddToLibrary(nil) : onArchive() }
        }
    }
}

/// Where it is, account by account (Android InboxMatchPanel): found (as that account has it, with its own Add),
/// already in that library, not found (tap: search again), or searching; then 归档 for those who don't pull.
struct InboxMatchPanel: View {
    var accounts: [InboxAccountUI]
    /// A playlist whose songs are kept: each account's count, Play and Save playlist (YOI-63).
    var playlistAccounts: [InboxPlaylistAccountUI] = []
    var scheme: CoverScheme
    var onAdd: (InboxAccountUI) -> Void
    var onResearch: (InboxAccountUI) -> Void
    var onPlayPlaylist: (_ profileId: String) -> Void = { _ in }
    var onSavePlaylist: (_ profileId: String) -> Void = { _ in }
    var onArchive: () -> Void
    /// 在 Yoin 中打开, for an entry kept from a link; 查看歌单 for a playlist whose songs are kept ([opensSongs]).
    var onOpen: (() -> Void)? = nil
    var opensSongs = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if !accounts.isEmpty || !playlistAccounts.isEmpty {
                Text(InboxCopy.matchesHeader)
                    .yoinRole(Tokens.type.labelMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .padding(.leading, 14)
                    .padding(.top, 6)
                    .padding(.bottom, 2)
            }
            ForEach(accounts) { account in matchRow(account) }
            ForEach(playlistAccounts) { account in playlistRow(account) }
            if let onOpen {
                Button(action: onOpen) {
                    HStack(spacing: 8) {
                        YoinIcon(opensSongs ? "playlist" : "launch", size: 18)
                        Text(opensSongs ? InboxPlaylistCopy.view : InboxCopy.openInYoin).yoinRole(Tokens.type.labelLarge)
                    }
                    .foregroundStyle(scheme.primary)
                    .padding(.horizontal, 12)
                    .frame(height: 40)
                    .contentShape(.capsule)
                }
                .buttonStyle(PressScale())
                .padding(.leading, 4)
            }
            Button(action: onArchive) {
                HStack(spacing: 8) {
                    YoinIcon("folder", size: 18)
                    Text(InboxCopy.archive).yoinRole(Tokens.type.labelLarge)
                }
                .foregroundStyle(scheme.primary)
                .padding(.horizontal, 12)
                .frame(height: 40)
                .contentShape(.capsule)
            }
            .buttonStyle(PressScale())
            .padding(.leading, 4)
        }
        .padding(.vertical, 6)
        .background(scheme.surfaceContainerHigh, in: .rect(cornerRadius: 16, style: .continuous))
        // The row's full width, not under its words only (YOI-97: it read as a sliver).
        .padding(.leading, 16)
        .padding(.trailing, 16)
        .padding(.bottom, 8)
    }

    @ViewBuilder
    private func matchRow(_ account: InboxAccountUI) -> some View {
        HStack(spacing: 12) {
            YoinIcon(InboxCovers.glyph(account.provider), size: 18).foregroundStyle(scheme.onSurfaceVariant)
            VStack(alignment: .leading, spacing: 0) {
                Text(account.name).yoinRole(Tokens.type.labelLarge).foregroundStyle(scheme.onSurface).lineLimit(1)
                Text(line(account.state))
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(account.state == .notFound ? scheme.onSurfaceVariant.opacity(0.72) : scheme.onSurfaceVariant)
                    .lineLimit(1)
                    .contentTransition(.opacity)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            switch account.state {
            case .found(_, _, _, _, let inLibrary):
                if inLibrary {
                    HStack(spacing: 4) {
                        YoinIcon("library_added", size: 16)
                        Text(InboxCopy.inLibrary).yoinRole(Tokens.type.labelMedium)
                    }
                    .foregroundStyle(scheme.primary)
                    .padding(.trailing, 10)
                } else {
                    Button { onAdd(account) } label: {
                        HStack(spacing: 4) {
                            YoinIcon("library_add", size: 16)
                            Text(InboxCopy.matchAdd).yoinRole(Tokens.type.labelLarge)
                        }
                        .foregroundStyle(scheme.onSecondaryContainer)
                        .padding(.leading, 10)
                        .padding(.trailing, 12)
                        .padding(.vertical, 6)
                        .background(scheme.secondaryContainer, in: .capsule)
                    }
                    .buttonStyle(PressScale())
                    .padding(.trailing, 4)
                }
            case .notFound:
                Button { onResearch(account) } label: {
                    YoinIcon("refresh", size: 24).foregroundStyle(scheme.onSurfaceVariant).frame(width: 48, height: 48)
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(InboxCopy.notFound)
            case .searching:
                ProgressView().frame(width: 48, height: 48)
            }
        }
        .frame(minHeight: 52)
        .padding(.leading, 14)
        .padding(.trailing, 6)
        .contentShape(.rect)
        .onTapGesture { if account.state == .notFound { onResearch(account) } }
    }

    /// One account's line under a kept playlist (Android InboxPlaylistAccountRow): its count, Play and Save playlist
    /// once a song is found there.
    private func playlistRow(_ account: InboxPlaylistAccountUI) -> some View {
        HStack(spacing: 12) {
            YoinIcon(InboxCovers.glyph(account.provider), size: 18).foregroundStyle(scheme.onSurfaceVariant)
            VStack(alignment: .leading, spacing: 0) {
                Text(account.name).yoinRole(Tokens.type.labelLarge).foregroundStyle(scheme.onSurface).lineLimit(1)
                Text(account.line)
                    .yoinRole(Tokens.type.bodySmall)
                    .monospacedDigit()
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .lineLimit(1)
                    .contentTransition(.numericText())
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if account.foundCount > 0 {
                Button { onPlayPlaylist(account.profileId) } label: {
                    HStack(spacing: 4) {
                        YoinIcon("play_filled", size: 16)
                        Text(InboxPlaylistCopy.play).yoinRole(Tokens.type.labelLarge)
                    }
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .padding(.leading, 10)
                    .padding(.trailing, 12)
                    .frame(height: 34)
                    .background(scheme.secondaryContainer, in: .capsule)
                }
                .buttonStyle(PressScale())
                Button { onSavePlaylist(account.profileId) } label: {
                    Text(InboxPlaylistCopy.save)
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(scheme.primary)
                        .padding(.horizontal, 8)
                        .frame(height: 34)
                        .contentShape(.capsule)
                }
                .buttonStyle(PressScale())
                .disabled(account.saving)
                .opacity(account.saving ? 0.38 : 1)
            }
        }
        .frame(minHeight: 56)
        .padding(.leading, 14)
        .padding(.trailing, 6)
    }

    private func line(_ state: InboxAccountState) -> String {
        switch state {
        case let .found(title, detail, year, count, _):
            InboxRowUI.foundLine(title: title, detail: detail, year: year, trackCount: count)
        case .notFound: InboxCopy.notFound
        case .searching: InboxCopy.searching
        }
    }
}

/// A sideways drag on a row: it begins only when the first movement runs sideways, so a vertical swipe stays the
/// scroll's. Reports the translation and, at the end, the velocity.
private struct InboxRowPan: UIGestureRecognizerRepresentable {
    var changed: (CGFloat) -> Void
    var ended: (CGFloat) -> Void

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
            guard let pan = g as? UIPanGestureRecognizer else { return false }
            let t = pan.translation(in: pan.view)
            let v = pan.velocity(in: pan.view)
            let d = hypot(t.x, t.y) >= 4 ? t : v
            return abs(d.x) > abs(d.y) * 1.2
        }
    }

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator() }

    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        pan.maximumNumberOfTouches = 1
        pan.delegate = context.coordinator
        return pan
    }

    func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
        switch pan.state {
        case .began, .changed: changed(pan.translation(in: pan.view).x)
        case .ended, .cancelled, .failed: ended(pan.velocity(in: pan.view).x)
        default: break
        }
    }
}

/// A kept playlist's songs being matched (Android InboxPlaylistWavyProgress): a ring filling as they are looked for,
/// and "32/64" under it; a tap opens its songs' page.
struct InboxPlaylistRing: View {
    var progress: InboxPlaylistProgress
    var scheme: CoverScheme
    var action: () -> Void

    var body: some View {
        let fraction = progress.total > 0 ? min(1, max(0, Double(progress.done) / Double(progress.total))) : 0
        Button(action: action) {
            VStack(spacing: 2) {
                ZStack {
                    Circle().stroke(scheme.surfaceContainerHighest, lineWidth: 3)
                    Circle()
                        .trim(from: 0, to: progress.done > 0 ? fraction : 0.18)
                        .stroke(scheme.primary, style: StrokeStyle(lineWidth: 3, lineCap: .round))
                        .rotationEffect(.degrees(-90))
                        .animation(Yoin.effects, value: fraction)
                }
                .frame(width: 26, height: 26)
                Text(InboxPlaylistCopy.progress(progress.done, progress.total))
                    .font(.gsf(11, .medium))
                    .monospacedDigit()
                    .foregroundStyle(scheme.primary)
                    .lineLimit(1)
                    .contentTransition(.numericText())
            }
            .padding(.horizontal, 6)
            .padding(.vertical, 4)
            .frame(minWidth: 48, minHeight: 48)
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(InboxPlaylistCopy.matchingCount(progress.done, progress.total))
    }
}
