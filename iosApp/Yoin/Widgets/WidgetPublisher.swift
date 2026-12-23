import CryptoKit
import SwiftUI
import UIKit
import WidgetKit

/*
 * The app's side of the widgets (Android WidgetRefresher): watches what they show — the account's recent
 * listening and album memories, the active account — and, a beat after it changes, writes a new snapshot
 * (WidgetSnapshot) with each cover as a small JPEG, then asks WidgetKit to reload. Playback reaches the widgets
 * only on play, pause and a song change (Continue playing's now playing and resume point, a short beat after it);
 * nothing runs per playback tick, and an unchanged snapshot reloads nothing. The extension ages "3 Months Ago"
 * and turns Memories' day on its own timeline.
 */
@MainActor
final class WidgetPublisher {
    static let shared = WidgetPublisher()

    /// Play shows up to six items; Memories draws from up to 48 (Android MemoryWidgetPool.POOL_LIMIT), its
    /// timeline shows six (TIMELINE_LIMIT).
    static let playLimit = 6
    static let memoryLimit = 48
    static let timelineLimit = 6
    /// The ScoreEmblem's drawn size (points, at 3×): the small widget's emblem is the largest, ~83 pt.
    static let emblemPoints: CGFloat = 96
    /// A burst of changes (a play logs several rows) writes once (Android REFRESH_DEBOUNCE_MS).
    static let debounce: Duration = .seconds(2)
    /// Play, pause and a song change alone: the keys on the home screen answer almost at once.
    static let playbackDebounce: Duration = .milliseconds(300)
    /// Coalesces rapid `@Observable` store mutations (hydration, library paging, cover colors)
    /// before recomputing `input(_:)` on `@MainActor`.
    static let observeCoalesce: Duration = .milliseconds(250)
    /// Cover files' side: a large widget's cover is 96 pt; 3× is plenty.
    static let coverPixels: CGFloat = 288

    struct PlaySource: Equatable {
        var item: WidgetSnapshot.Play
        var cover: CoverRef?
    }

    struct MemorySource: Equatable {
        var item: WidgetSnapshot.Memory
        var cover: CoverRef?
        var palette: CoverPalette
        var emblem: Emblem
    }

    /// What a memory's ScoreEmblem is drawn from (MemoryDeck.card's score, kind and grooves).
    struct Emblem: Equatable {
        var score: Double?
        var kind: ScoreEmblem.Kind
        var rated: [Bool]
        /// Pinned on the cover (every service but Spotify): an unrated emblem gets its opaque ground.
        var onCover: Bool
    }

    /// What the player holds: Continue playing's now playing and the resume point it leaves.
    struct PlaybackSource: Equatable {
        var resume: WidgetSnapshot.Resume
        var resumeCover: CoverRef?
        var now: WidgetSnapshot.NowPlaying
        var nowCover: CoverRef?
    }

    /// What the widgets are built from, as read from the stores.
    struct Input: Equatable {
        var account: String
        var play: [PlaySource]
        var memories: [MemorySource]
        var playback: PlaybackSource? = nil
        /// Indexes into [memories]: the large widget's timeline.
        var timeline: [Int] = []
    }

    private weak var model: AppModel?
    private var last: Input?
    private var pending: Task<Void, Never>?
    private var observePending: Task<Void, Never>?
    /// The resume point the last snapshot carried: kept while the player holds nothing (a fresh launch).
    private var keptResume: (resume: WidgetSnapshot.Resume, cover: String?)?

    func start(_ model: AppModel) {
        guard self.model !== model else { return }
        self.model = model
        WidgetRequests.handler = { [weak model] link in model?.handleWidget(link) }
        if let r = WidgetStore.read()?.resume { keptResume = (r, r.cover) }
        NotificationCenter.default.addObserver(forName: UIApplication.willTerminateNotification, object: nil,
                                               queue: .main) { _ in
            MainActor.assumeIsolated { WidgetPublisher.clearNowPlaying() }
        }
        observe()
    }

    private func scheduleObserve() {
        guard observePending == nil else { return }
        observePending = Task { @MainActor [weak self] in
            try? await Task.sleep(for: Self.observeCoalesce)
            guard !Task.isCancelled, let self else { return }
            self.observePending = nil
            self.observe()
        }
    }

    private func observe() {
        guard let model else { return }
        observePending?.cancel()
        observePending = nil
        var input = withObservationTracking { Self.input(model) } onChange: {
            Task { @MainActor [weak self] in self?.scheduleObserve() }
        }
        // Where in the song, read untracked: the 4 Hz playhead never wakes the widgets.
        input.playback?.resume.positionSec = model.player.progress.positionSec.rounded(.down)
        guard input != last else { return }
        let onlyPlayback = last.map { var l = $0; l.playback = input.playback; return l == input } ?? false
        last = input
        pending?.cancel()
        // A pause from Control Center, the Lock Screen or a widget while Yoin is in the background: iOS may
        // suspend it moments after the sound stops, so the write that turns PAUSE back into PLAY runs under a
        // background task (Android's version: WidgetReload, the pause the widget kept missing).
        let task = BackgroundWrite.begin()
        pending = Task { [weak self] in
            defer { BackgroundWrite.end(task) }
            try? await Task.sleep(for: onlyPlayback ? Self.playbackDebounce : Self.debounce)
            guard !Task.isCancelled else { return }
            await self?.publish(input)
        }
    }

    /// A widget's own key just changed the player: the snapshot says so before the intent returns, so the
    /// reload WidgetKit makes after the button's intent already draws PLAY after a pause (the debounced write
    /// follows with the rest).
    func writePlaybackNow(_ model: AppModel) {
        guard let folder = WidgetStore.folder, var s = WidgetStore.read(from: folder) else { return }
        let player = model.player
        if player.currentTrack == nil {
            s.nowPlaying = nil
        } else if s.nowPlaying != nil {
            s.nowPlaying?.isPlaying = player.isPlaying
            if !player.isPlaying { s.resume?.positionSec = player.progress.positionSec.rounded(.down) }
        } else {
            return
        }
        guard let data = try? WidgetStore.encode(s) else { return }
        try? data.write(to: WidgetStore.snapshotURL(in: folder), options: .atomic)
        WidgetCenter.shared.reloadTimelines(ofKind: WidgetStore.playKind)
    }

    /// Yoin is quitting: the player goes with it, so the widgets stop saying it plays.
    static func clearNowPlaying() {
        guard let folder = WidgetStore.folder, var s = WidgetStore.read(from: folder), s.nowPlaying != nil,
              let data = { s.nowPlaying = nil; return try? WidgetStore.encode(s) }() else { return }
        try? data.write(to: WidgetStore.snapshotURL(in: folder), options: .atomic)
        WidgetCenter.shared.reloadAllTimelines()
    }

    // MARK: Reading the stores

    static func input(_ model: AppModel) -> Input {
        let store = model.store
        guard store.isReal, let account = model.profiles.activeId else { return Input(account: "", play: [], memories: []) }
        var seen = Set<String>()
        let play: [PlaySource] = (store.home?.activities ?? []).compactMap { e -> PlaySource? in
            let entity: WidgetSnapshot.Play.Entity
            switch e.entity {
            case .album, .song: entity = .album
            case .playlist: entity = .playlist
            case .artist: entity = .artist
            }
            let id = e.entity == .song ? e.album.id.rawId : e.targetId
            guard !id.isEmpty, !id.hasPrefix("song:") else { return nil }
            let cover = e.album.palette.cover
            let provider = e.album.id.provider
            let title = entity == .album ? WidgetCopy.albumName(e.album.title, provider: provider) : e.album.title
            let item = WidgetSnapshot.Play(entity: entity, provider: provider, id: id, title: title,
                                           subtitle: e.album.artist, cover: nil, spotify: cover?.isSpotify == true)
            guard seen.insert(item.key).inserted else { return nil }
            return PlaySource(item: item, cover: cover)
        }
        let memoryStore = AlbumMemoryStore.shared
        let deck = store.memoryDeckInputs()
        let order = Self.memoryOrder(deck)
        let memories = order.map { m -> MemorySource in
            let provider = m.album.id.provider
            let spotify = m.album.palette.cover?.isSpotify == true || provider == SpotifyMapping.provider
            let albumScore = m.albumRating.flatMap { $0 > 0 ? $0 : nil }
            let average = m.averageSongRating.flatMap { $0 > 0 ? $0 : nil }
            let rated = m.album.tracks.map { deck.rating($0.id.rawId) != nil }
            let albumName = WidgetCopy.albumName(m.album.title, provider: provider)
            let item = WidgetSnapshot.Memory(
                provider: provider, albumId: m.albumId, albumName: albumName,
                artist: m.album.artist.isEmpty ? nil : m.album.artist, cover: nil,
                spotify: spotify, score: albumScore ?? average, lastHeardAt: m.lastPlayedAt,
                title: memoryStore.userTitle(provider: provider, albumId: m.albumId)
                    ?? memoryStore.memoryTitle(provider: provider, albumId: m.albumId),
                excerpts: Self.excerpts(m, deck), palette: .fallback)
            let emblem = Emblem(score: albumScore ?? average, kind: ScoreEmblem.Kind(rating: albumScore, average: average),
                                rated: rated.isEmpty ? Array(repeating: false, count: max(m.totalTracks, 1)) : rated,
                                onCover: !spotify)
            return MemorySource(item: item, cover: m.album.palette.cover, palette: m.album.palette, emblem: emblem)
        }
        return Input(account: account, play: Array(play.prefix(playLimit)), memories: memories,
                     playback: playback(model), timeline: Self.timeline(order))
    }

    /// The player's song and where it plays from (tracked: the song, play / pause, the source).
    static func playback(_ model: AppModel) -> PlaybackSource? {
        let player = model.player
        guard let t = player.currentTrack else { return nil }
        let spotify = player.externalTrack != nil || t.provider == SpotifyMapping.provider
        let trackCover = t.coverURL.map(CoverRef.init(url:))
        var resume: WidgetSnapshot.Resume
        let resumeCover: CoverRef?
        switch model.playingFrom {
        case .album(let a):
            resume = .init(entity: .album, provider: a.id.provider, id: a.id.rawId,
                           title: WidgetCopy.albumName(a.title, provider: a.id.provider), subtitle: a.artist,
                           cover: nil, spotify: spotify, trackId: t.id, trackTitle: t.title, positionSec: 0)
            resumeCover = a.palette.cover ?? trackCover
        case .playlist(let id, let title):
            let info = model.store.playlist(id)
            resume = .init(entity: .playlist, provider: t.provider, id: id, title: title,
                           subtitle: info?.owner ?? "", cover: nil, spotify: spotify, trackId: t.id,
                           trackTitle: t.title, positionSec: 0,
                           trackAlbum: t.album.isEmpty ? nil : WidgetCopy.albumName(t.album, provider: t.provider))
            resumeCover = info?.palette.cover ?? trackCover
        case .artist, nil:
            guard let albumId = t.albumId, !albumId.isEmpty else { return nil }
            resume = .init(entity: .album, provider: t.provider, id: albumId,
                           title: WidgetCopy.albumName(t.album, provider: t.provider), subtitle: t.artist,
                           cover: nil, spotify: spotify, trackId: t.id, trackTitle: t.title, positionSec: 0)
            resumeCover = trackCover
        }
        var resumeAt = resume
        resumeAt.trackIndex = player.currentIndex ?? 0
        resumeAt.durationSec = t.durationSec
        resume = resumeAt
        let now = WidgetSnapshot.NowPlaying(title: t.title, album: WidgetCopy.albumName(t.album, provider: t.provider),
                                            artist: t.artist, cover: nil,
                                            isPlaying: player.isPlaying, spotify: spotify,
                                            canSkip: player.externalTrack != nil || !player.upcoming.isEmpty)
        return PlaybackSource(resume: resume, resumeCover: resumeCover, now: now, nowCover: trackCover)
    }

    /// Memories' excerpt candidates (WidgetCopy.excerptCandidates): your review, else your notes, newest first
    /// as the Memories card reads them.
    static func excerpts(_ m: AlbumMemory, _ x: MemoryDeck.Inputs) -> [String] {
        let notes = (x.notes[m.albumId] ?? [])
            .sorted { ($0.updatedAt, $0.createdAt) > ($1.updatedAt, $1.createdAt) }
            .map { NoteMarkupRender.words($0.content) }
        return WidgetCopy.excerptCandidates(review: x.review(m.albumId)?.text, notes: notes)
    }

    /// The account's Memory pool (MemoryDeck.pool: the eligible memories, else every memory with something
    /// kept), at most [memoryLimit], in the widget's fixed daily order (WidgetMemoryPick.dailyOrder).
    static func memoryOrder(_ x: MemoryDeck.Inputs) -> [AlbumMemory] {
        WidgetMemoryPick.dailyOrder(Array(MemoryDeck.pool(x).prefix(memoryLimit))) { "\($0.album.id.provider):\($0.albumId)" }
    }

    /// The timeline: the most recently heard, as indexes into [order] (Android MemoryWidgetPool.timeline).
    static func timeline(_ order: [AlbumMemory]) -> [Int] {
        Array(order.enumerated().sorted { a, b in
            let x = a.element.lastPlayedAt ?? a.element.firstPlayedAt ?? 0
            let y = b.element.lastPlayedAt ?? b.element.firstPlayedAt ?? 0
            return x != y ? x > y : a.offset < b.offset
        }.map(\.offset).prefix(timelineLimit))
    }

    // MARK: Writing

    private func publish(_ input: Input) async {
        guard let folder = WidgetStore.folder else { return }
        let covers = WidgetStore.coversURL(in: folder)
        // Snapshot the covers directory once off-main instead of ~150 sequential fileExists hops.
        var existingFiles: Set<String> = await Task.detached(priority: .utility) {
            Set((try? FileManager.default.contentsOfDirectory(atPath: covers.path)) ?? [])
        }.value
        var used = Set<String>()
        func file(_ ref: CoverRef?) async -> String? {
            guard let ref else { return nil }
            let name = Self.coverName(ref)
            if !existingFiles.contains(name) {
                let url = covers.appendingPathComponent(name)
                await CoverArtwork.shared.load(ref)
                guard let image = CoverArtwork.shared.image(ref) else { return nil }
                let maxPixels = Self.coverPixels
                let wrote = await Task.detached(priority: .utility) { () -> Bool in
                    try? FileManager.default.createDirectory(at: covers, withIntermediateDirectories: true)
                    guard let data = Self.thumbnail(image, maxPixels: maxPixels)?.jpegData(compressionQuality: 0.85) else { return false }
                    do {
                        try data.write(to: url, options: .atomic)
                        return true
                    } catch {
                        return false
                    }
                }.value
                guard wrote else { return nil }
                existingFiles.insert(name)
            }
            used.insert(name)
            return name
        }
        /// The memory's ScoreEmblem as a PNG (SwiftUI renders CGImage on main; PNG zlib compression + I/O run off-main).
        func emblemFile(_ m: MemorySource, dark: Bool) async -> String? {
            let name = Self.emblemName(m.emblem, palette: m.palette, dark: dark)
            if !existingFiles.contains(name) {
                // Yield before rendering each missing emblem so cold-start bursts don't bunch into a main-thread hitch.
                await Task.yield()
                guard !Task.isCancelled,
                      let cgImage = Self.emblemCGImage(m.emblem, palette: m.palette, dark: dark) else { return nil }
                let url = covers.appendingPathComponent(name)
                let wrote = await Task.detached(priority: .utility) { () -> Bool in
                    guard let data = UIImage(cgImage: cgImage, scale: 3, orientation: .up).pngData() else { return false }
                    try? FileManager.default.createDirectory(at: covers, withIntermediateDirectories: true)
                    return (try? data.write(to: url, options: .atomic)) != nil
                }.value
                guard wrote else { return nil }
                existingFiles.insert(name)
            }
            used.insert(name)
            return name
        }
        /// A playlist's letter cover as PNGs, light and dark (the letter's, so playlists share them).
        func letterCover(_ name: String) async -> WidgetSnapshot.LetterCover? {
            func png(dark: Bool) async -> String? {
                let file = Self.letterCoverName(name, dark: dark)
                if !existingFiles.contains(file) {
                    guard !Task.isCancelled, let image = Self.letterCoverImage(name, dark: dark) else { return nil }
                    let url = covers.appendingPathComponent(file)
                    let wrote = await Task.detached(priority: .utility) { () -> Bool in
                        guard let data = image.pngData() else { return false }
                        try? FileManager.default.createDirectory(at: covers, withIntermediateDirectories: true)
                        return (try? data.write(to: url, options: .atomic)) != nil
                    }.value
                    guard wrote else { return nil }
                    existingFiles.insert(file)
                }
                used.insert(file)
                return file
            }
            guard let light = await png(dark: false), let dark = await png(dark: true) else { return nil }
            return Self.letterCover(name, file: light, fileDark: dark)
        }
        var play: [WidgetSnapshot.Play] = []
        for s in input.play {
            var item = s.item
            item.cover = await file(s.cover)
            if item.entity == .playlist, item.cover == nil { item.letterCover = await letterCover(item.title) }
            play.append(item)
        }
        var memories: [WidgetSnapshot.Memory] = []
        for s in input.memories {
            var item = s.item
            item.cover = await file(s.cover)
            // After the cover landed, its colours are the real ones.
            item.palette = Self.palette(s.palette)
            item.emblem = await emblemFile(s, dark: false)
            item.emblemDark = await emblemFile(s, dark: true)
            memories.append(item)
        }
        var resume: WidgetSnapshot.Resume?
        var nowPlaying: WidgetSnapshot.NowPlaying?
        if let p = input.playback {
            var r = p.resume
            r.cover = await file(p.resumeCover)
            if r.entity == .playlist { r.trackAlbumCover = p.nowCover == p.resumeCover ? r.cover : await file(p.nowCover) }
            if r.entity == .playlist, r.cover == nil { r.letterCover = await letterCover(r.title) }
            var n = p.now
            n.cover = p.nowCover == p.resumeCover ? r.cover : await file(p.nowCover)
            resume = r
            nowPlaying = n
            keptResume = (r, r.cover)
        } else if let kept = keptResume, kept.resume.provider == input.play.first?.item.provider ?? kept.resume.provider {
            resume = kept.resume
            func keep(_ c: String?) -> String? {
                guard let c, existingFiles.contains(c) else { return nil }
                used.insert(c)
                return c
            }
            resume?.cover = keep(kept.cover)
            resume?.trackAlbumCover = keep(kept.resume.trackAlbumCover)
            if let letter = kept.resume.letterCover, keep(letter.file) == nil || keep(letter.fileDark) == nil {
                resume?.letterCover = nil
            }
        }
        guard !Task.isCancelled else { return }
        let snapshot = WidgetSnapshot(account: input.account, play: play, memories: memories, neutral: Self.neutral(),
                                      resume: resume, nowPlaying: nowPlaying, memoryTimeline: input.timeline)
        let usedCovers = used
        let didWrite = await Task.detached(priority: .utility) { () -> Bool in
            try? FileManager.default.createDirectory(at: covers, withIntermediateDirectories: true)
            guard Self.shouldWrite(old: WidgetStore.read(from: folder), new: snapshot),
                  let data = try? WidgetStore.encode(snapshot) else { return false }
            try? data.write(to: WidgetStore.snapshotURL(in: folder), options: .atomic)
            Self.removeCovers(in: covers, keeping: usedCovers)
            return true
        }.value
        if didWrite {
            WidgetCenter.shared.reloadAllTimelines()
        }
    }

    /// Reload only for a real change: the same snapshot again (the app opened, a row re-read) costs nothing.
    nonisolated static func shouldWrite(old: WidgetSnapshot?, new: WidgetSnapshot) -> Bool { old != new }

    /// A cover's file: its cache key hashed (the key has no sign-in; the URL would).
    nonisolated static func coverName(_ ref: CoverRef) -> String {
        let digest = SHA256.hash(data: Data(ref.key.utf8))
        return digest.prefix(12).map { String(format: "%02x", $0) }.joined() + ".jpg"
    }

    /// An emblem's file: what it is drawn from, hashed (the same emblem is drawn once).
    static func emblemName(_ e: Emblem, palette: CoverPalette, dark: Bool) -> String {
        let key = [e.score.map { String($0) } ?? "-", "\(e.kind)", e.rated.map { $0 ? "1" : "0" }.joined(),
                   "\(palette.seedArgb)", "\(palette.bArgb)", dark ? "d" : "l", e.onCover ? "c" : "f"].joined(separator: "|")
        let digest = SHA256.hash(data: Data(key.utf8))
        return "emblem-" + digest.prefix(10).map { String(format: "%02x", $0) }.joined() + ".png"
    }

    /// Renders the app's ScoreEmblem at rest into a CGImage on `@MainActor` (PNG encoding runs off-main).
    static func emblemCGImage(_ e: Emblem, palette: CoverPalette, dark: Bool) -> CGImage? {
        let view = ScoreEmblem(score: e.score ?? 0, kind: e.score == nil ? .unrated : e.kind, rated: e.rated,
                               palette: palette, size: emblemPoints, onCover: e.onCover)
            .environment(\.colorScheme, dark ? .dark : .light)
            .frame(width: emblemPoints, height: emblemPoints)
        let renderer = ImageRenderer(content: view)
        renderer.scale = 3
        renderer.isOpaque = false
        return renderer.cgImage
    }

    /// The app's ScoreEmblem at rest, transparent around it.
    static func emblemPNG(_ e: Emblem, palette: CoverPalette, dark: Bool) -> Data? {
        guard let cg = emblemCGImage(e, palette: palette, dark: dark) else { return nil }
        return UIImage(cgImage: cg, scale: 3, orientation: .up).pngData()
    }

    // MARK: Letter covers

    /// The letter cover [name] wears on the widgets, in Yoin's brand scheme as their neutrals are.
    static func letterCover(_ name: String, file: String, fileDark: String) -> WidgetSnapshot.LetterCover {
        func backdrop(_ dark: Bool) -> UInt32 {
            argb(UIColor(LetterCover.colors(LetterCover.letter(name), scheme: .brand(dark: dark)).backdrop))
        }
        return .init(file: file, fileDark: fileDark, backdrop: backdrop(false), backdropDark: backdrop(true))
    }

    /// A letter cover's file: its letter hashed.
    static func letterCoverName(_ name: String, dark: Bool) -> String {
        let digest = SHA256.hash(data: Data("\(LetterCover.letter(name))|\(dark ? "d" : "l")".utf8))
        return "letter-" + digest.prefix(10).map { String(format: "%02x", $0) }.joined() + ".png"
    }

    static func letterCoverImage(_ name: String, dark: Bool) -> UIImage? {
        let renderer = ImageRenderer(content: LetterCoverFace(name: name, scheme: .brand(dark: dark))
            .frame(width: coverPixels, height: coverPixels))
        renderer.scale = 1
        renderer.isOpaque = true
        return renderer.uiImage
    }

    nonisolated private static func thumbnail(_ image: UIImage, maxPixels: CGFloat) -> UIImage? {
        let side = min(image.size.width, image.size.height)
        guard side > 0 else { return nil }
        let target = min(maxPixels, side * image.scale)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: target, height: target), format: format).image { _ in
            // Centre-cropped square.
            let s = target / side
            let w = image.size.width * s, h = image.size.height * s
            image.draw(in: CGRect(x: (target - w) / 2, y: (target - h) / 2, width: w, height: h))
        }
    }

    nonisolated private static func removeCovers(in folder: URL, keeping used: Set<String>) {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []
        for n in names where !used.contains(n) {
            try? FileManager.default.removeItem(at: folder.appendingPathComponent(n))
        }
    }

    // MARK: Colours

    /// Android WidgetPalette from the cover's Memories colours (MemoryTones' base, deep and soft).
    static func palette(_ p: CoverPalette) -> WidgetSnapshot.Palette {
        let bd = BackdropColors(p)
        let base = MemoryTones.hold(UIColor(bd.base), min: 0.22, max: 0.46)
        let accent = MemoryTones.hold(UIColor(bd.accent), min: 0.62, max: 0.8)
        return .init(base: argb(base), accent: argb(accent), deep: argb(MemoryTones.mix(base, .black, 0.55)),
                     soft: argb(MemoryTones.mix(base, .white, 0.8)))
    }

    /// Yoin's brand scheme, light and dark (Android: the wallpaper's dynamic neutrals).
    static func neutral() -> WidgetSnapshot.Neutral {
        func colors(_ s: CoverScheme) -> WidgetSnapshot.Neutral.Colors {
            .init(background: argb(UIColor(s.surfaceContainer)), onSurface: argb(UIColor(s.onSurface)),
                  onSurfaceVariant: argb(UIColor(s.onSurfaceVariant)), primary: argb(UIColor(s.primary)),
                  onPrimary: argb(UIColor(s.onPrimary)), shelf: argb(UIColor(s.secondaryContainer)),
                  outline: argb(UIColor(s.outlineVariant)))
        }
        return .init(light: colors(.brand(dark: false)), dark: colors(.brand(dark: true)))
    }

    static func argb(_ c: UIColor) -> UInt32 {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        c.getRed(&r, green: &g, blue: &b, alpha: &a)
        func ch(_ v: CGFloat) -> UInt32 { UInt32(max(0, min(255, (v * 255).rounded()))) }
        return ch(a) << 24 | ch(r) << 16 | ch(g) << 8 | ch(b)
    }
}

/// A write that must finish though Yoin is going into the background (a pause from Control Center).
@MainActor
enum BackgroundWrite {
    private final class Box: @unchecked Sendable { var id = UIBackgroundTaskIdentifier.invalid }

    static func begin() -> UIBackgroundTaskIdentifier {
        let box = Box()
        box.id = UIApplication.shared.beginBackgroundTask(withName: "Widgets") {
            MainActor.assumeIsolated {
                guard box.id != .invalid else { return }
                UIApplication.shared.endBackgroundTask(box.id)
                box.id = .invalid
            }
        }
        return box.id
    }

    static func end(_ id: UIBackgroundTaskIdentifier) {
        guard id != .invalid else { return }
        UIApplication.shared.endBackgroundTask(id)
    }
}

/// The widgets' words that need the app (MemorySentences, the shared release marks): app target only.
extension WidgetCopy {
    /// Android MemoryExcerpt.MEDIUM_TEASER_MAX_SENTENCES / _MAX_WEIGHT: the widget's teaser is capped.
    static let teaserMaxSentences = 2
    static let teaserMaxWeight = 60.0

    /// The excerpt's candidates, best first (Android MemoryExcerpt.candidates with `capped`): from a review, its
    /// first paragraph's first two sentences (if they weigh at most 60) then the first alone; else the note; then
    /// the shortest note. Whole sentences only; a size shows the first that fits and nothing when none does.
    static func excerptCandidates(review: String?, notes: [String]) -> [String] {
        let notes = notes.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
        var out: [String] = []
        if let review = review?.trimmingCharacters(in: .whitespacesAndNewlines), !review.isEmpty {
            let paragraph = review.split(separator: "\n", maxSplits: 1, omittingEmptySubsequences: true).first.map(String.init) ?? review
            let sentences = MemorySentences.split(paragraph)
            for k in stride(from: min(teaserMaxSentences, sentences.count), through: 1, by: -1) {
                let text = MemorySentences.join(Array(sentences.prefix(k)))
                if k == 1 || weightedLength(text) <= teaserMaxWeight { out.append(text) }
            }
        } else if let first = notes.first {
            out.append(first)
        } else {
            return []
        }
        if let shortest = notes.min(by: { $0.count < $1.count }) { out.append(shortest) }
        var seen = Set<String>()
        return out.filter { seen.insert($0).inserted }
    }

    /// Android MemorySentences.weightedLength: a Han character or full-width mark counts 1, anything else ½.
    static func weightedLength(_ text: String) -> Double {
        text.unicodeScalars.reduce(0) { sum, u in
            sum + ((0x2E80...0x9FFF).contains(u.value) || (0xF900...0xFFEF).contains(u.value) ? 1 : 0.5)
        }
    }

    /// An album's name as the widgets show it (Android albumDisplayName): Apple Music's " - EP" / " - Single"
    /// dropped (the shared YoinReleaseMarks rule); every other service's name as it is.
    static func albumName(_ name: String, provider: String) -> String {
        guard provider == AppleMusicMapping.provider else { return name }
        return ReleaseMarks.nameWithoutKindSuffix(name, ReleaseMarks.appleMusicKind(name: name, isCompilation: nil, isSingle: nil))
    }
}

extension AppModel {
    /// A widget tap (WidgetLink): the page it names, Memories at that memory, or a play from it.
    func handleWidget(_ link: WidgetLink) {
        if npExpanded { setNowPlaying(expanded: false) }
        switch link {
        case .app:
            return
        case .inbox(let way):
            // Library › Inbox, the page in front, then the "+" sheet's way in (LibraryView takes it once).
            path.removeAll()
            if searchActive { withAnimation(Yoin.spatial) { searchActive = false } }
            if memories.isOpen { memories.close() }
            section = .library
            LibraryMemory.shared.openInbox(way)
        case .nowPlaying:
            guard player.currentTrack != nil else { return }
            setNowPlaying(expanded: true)
        case .memory(let provider, let albumId):
            guard provider == store.provider else { return }
            path.removeAll()
            section = .home
            memories.open(focus: albumId)
        case .open(let entity, let provider, let id), .play(let entity, let provider, let id):
            // A widget left over from another account opens the app as it is.
            guard provider == store.provider else { return }
            let play: Bool = if case .play = link { true } else { false }
            Task { await openFromWidget(entity, id: id, play: play) }
        }
    }

    /// A widget's play / pause / next (WidgetPlaybackIntent): what is loaded first; with nothing loaded (Yoin
    /// just woke for it) Play picks up at the snapshot's resume point — the album or playlist, the song and the
    /// second the listener stopped at (Android WidgetPlayActivity used to start from the first song).
    func performWidget(_ action: WidgetPlaybackAction) async {
        WidgetPublisher.shared.start(self)
        if player.currentTrack != nil {
            switch action {
            case .resume: if !player.isPlaying { player.resume() }
            case .toggle: player.togglePlayPause()
            case .next: player.next()
            }
            if action != .next { WidgetPublisher.shared.writePlaybackNow(self) }
            return
        }
        // Woken in the background: the account's library comes up first (a few seconds at most).
        for _ in 0..<50 where !store.isReal { try? await Task.sleep(for: .milliseconds(100)) }
        guard let r = WidgetStore.read()?.resumeOrLatest, r.provider == store.provider else { return }
        await resumeFromWidget(r)
    }

    /// Play with nothing loaded: the album or playlist read again, at the song and second the listener stopped
    /// (WidgetResume.start: by id, else the old place from the top; near the end, the next song).
    private func resumeFromWidget(_ r: WidgetSnapshot.Resume) async {
        switch r.entity {
        case .album:
            await store.loadAlbum(r.id)
            guard let a = store.album(r.id), !a.tracks.isEmpty,
                  let at = WidgetResume.start(r, ids: a.tracks.map(\.id.rawId), durations: a.tracks.map { Double($0.durationSec) })
            else { return }
            play(a.tracks.map { PlaylistEntry(album: a, track: $0) }, startAt: at.index, from: .album(a), startSec: at.sec)
        case .playlist:
            await store.loadPlaylist(r.id)
            guard let p = store.playlist(r.id), !p.entries.isEmpty,
                  let at = WidgetResume.start(r, ids: p.entries.map(\.track.id.rawId),
                                              durations: p.entries.map { Double($0.track.durationSec) })
            else { return }
            play(p.entries, startAt: at.index, from: .playlist(id: r.id, title: p.title), startSec: at.sec)
        case .artist:
            return
        }
    }

    private func openFromWidget(_ entity: WidgetSnapshot.Play.Entity, id: String, play: Bool) async {
        path.removeAll()
        switch entity {
        case .artist:
            openArtist("", id: id)
        case .album:
            await store.loadAlbum(id)
            guard let a = store.album(id) else { return }
            open(a)
            if play { self.play(a.tracks.map { PlaylistEntry(album: a, track: $0) }) }
        case .playlist:
            openPlaylist(id)
            guard play else { return }
            await store.loadPlaylist(id)
            if let p = store.playlist(id) { self.play(p.entries) }
        }
    }
}
