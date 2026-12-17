import SwiftUI
import UIKit
import YoinShared

/// A song a search turned up on the picture's page (Android ImageHitUi): the hit, its account's name, the version
/// words its title spells ("live", "remix"), and whether it was saved from here.
struct ImageHitUI: Identifiable, Hashable {
    var hit: ImageSearchHit
    var accountName: String?
    var tags: [String]
    var saved: Bool
    var id: String { hit.key }
}

/// The search field's (or 改's) state (Android ImageSearchUi).
struct ImageSearchUI: Equatable {
    var query = ""
    var running = false
    var searched = false
    var noAccount = false
    var hits: [ImageHitUI] = []
}

/// One word tile (`:shared`'s WordTile, as the page draws it).
struct ImageTileUI: Identifiable, Hashable {
    var index: Int
    var text: String
    var id: Int { index }
}

/// 选词 open (Android BigBangUi): the tiles, 逐字 or not, those picked and the words to search (editable).
struct ImageWordsUI: Equatable {
    var characters = false
    var tiles: [ImageTileUI] = []
    var picked: Set<Int> = []
    var query = ""
}

/// 改 open for one song: its own search.
struct ImageFixUI: Identifiable, Equatable {
    var key: String
    var search: ImageSearchUI
    var id: String { key }
}

/// The opened picture's page (Android InboxImageViewModel): what it shows beyond the store's own record, and what it
/// does: play and save a song, confirm, tear off (with Undo), 改, search, 选词, archive.
@MainActor
@Observable
final class InboxImagePageModel {
    let entryId: String
    var highlight: String?
    var search = ImageSearchUI()
    /// True when [search] was started from 选词, so closing 选词 clears it instead of leaking results to the dock.
    var searchFromWords = false
    var words: ImageWordsUI?
    var fix: ImageFixUI?
    /// The page should go (archived, handed to Library search).
    var leave = false

    @ObservationIgnored private var savedHits: Set<String> = []
    /// `:shared`'s tiles for the open picker, to join the picked ones as they were written.
    @ObservationIgnored private var kotlinTiles: [WordTile] = []
    @ObservationIgnored private var highlightTask: Task<Void, Never>?
    @ObservationIgnored private var fixTask: Task<Void, Never>?
    @ObservationIgnored private var searchTask: Task<Void, Never>?

    @ObservationIgnored var images: InboxImages = .shared
    @ObservationIgnored var playback: InboxPlayback = .shared
    @ObservationIgnored var coordinator: InboxCoordinator = .shared
    @ObservationIgnored var notify: @MainActor (String, PlaylistActions.ToastAction?) -> Void = { text, action in
        PlaylistActions.shared.show(text, action: action)
    }

    init(entryId: String) { self.entryId = entryId }

    var image: InboxImage? { images.store.image(entryId) }
    var entry: InboxEntry? { images.store.entry(entryId) }

    private func song(_ key: String) -> ImageSong? { image?.songs.first { $0.key == key } }

    /// The account a song or hit is in, by name ("在 Spotify 里"), when there is more than one account.
    func accountName(_ profileId: String?) -> String? {
        let accounts = coordinator.accounts()
        guard accounts.count > 1, let profileId else { return nil }
        return accounts.first { $0.id == profileId }?.name
    }

    // MARK: Songs

    /// A tap on a song's words: its lines lit on the picture for a moment.
    func light(_ key: String) {
        highlightTask?.cancel()
        withAnimation(Yoin.effects) { highlight = key }
        highlightTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(2.4))
            guard !Task.isCancelled else { return }
            withAnimation(Yoin.effects) { self?.highlight = nil }
        }
    }

    func play(_ key: String) {
        guard let song = song(key), let profileId = song.profileId, let provider = song.provider,
              let id = song.mediaId else { return }
        Task {
            if !(await playback.playMatch(profileId, .song, provider, id, song.title ?? song.candidateTitle)) {
                notify(InboxOriginalCopy.playFailed, nil)
            }
        }
    }

    /// 收进资料库: the song into its account's library; the picture stays in the Inbox (it may hold more). Saving a
    /// likely one says it's the one.
    func save(_ key: String) {
        guard let song = song(key), let profileId = song.profileId, let provider = song.provider,
              let id = song.mediaId else { return }
        Task {
            do {
                try await coordinator.write(profileId, .song, provider, id)
                images.updateSong(entryId, key: key) { s in
                    guard var s else { return nil }
                    s.saved = true
                    s.state = .found
                    return s
                }
            } catch {
                notify(InboxImageCopy.saveFailed, nil)
            }
        }
    }

    /// 就是这首.
    func confirm(_ key: String) {
        images.updateSong(entryId, key: key) { s in
            guard var s else { return nil }
            s.state = .found
            s.fixed = true
            return s
        }
    }

    /// ✕: the sticker torn off (kept, so it isn't looked for again), with Undo.
    func tearOff(_ key: String) {
        set(key, dismissed: true)
        notify(InboxImageCopy.torn, .init(label: InboxCopy.undo) { [weak self] in self?.set(key, dismissed: false) })
    }

    private func set(_ key: String, dismissed: Bool) {
        images.updateSong(entryId, key: key) { s in
            guard var s else { return nil }
            s.dismissed = dismissed
            return s
        }
    }

    /// 去资料库搜索: the words in Yoin's own search; the page goes.
    func searchElsewhere(_ query: String, model: AppModel) {
        let words = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !words.isEmpty else { return }
        leave = true
        Task {
            // The sheet is down first: Search opens over the shell, not under a sheet.
            try? await Task.sleep(for: .milliseconds(350))
            model.searchStartQuery = words
            model.searchStartMetadata = nil
            model.searchUnresolvedURL = nil
            if model.searchActive {
                NotificationCenter.default.post(name: .yoinSearchStartQuery, object: nil)
            } else {
                model.openSearch(from: .bar)
            }
        }
    }

    // MARK: 改

    func openFix(_ key: String) {
        guard let song = song(key) else { return }
        fix = ImageFixUI(key: key, search: ImageSearchUI(query: song.query))
        runFix()
    }

    func runFix() {
        fixTask?.cancel()
        guard let current = fix else { return }
        let query = current.search.query
        guard !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            fix?.search.running = false
            return
        }
        fix?.search.running = true
        fixTask = Task {
            let result = await run(query, limit: 8)
            guard !Task.isCancelled, fix?.key == current.key, fix?.search.query == query else { return }
            fix?.search = result
        }
    }

    /// The right song picked by hand: it becomes the found one.
    func pickFix(_ hit: ImageHitUI) {
        fixTask?.cancel()
        guard let key = fix?.key else { return }
        fix = nil
        images.updateSong(entryId, key: key) { song in
            song.map { Self.into($0, hit.hit) }
        }
    }

    static func into(_ song: ImageSong, _ hit: ImageSearchHit) -> ImageSong {
        var s = song
        s.profileId = hit.profileId
        s.provider = hit.provider
        s.mediaId = hit.mediaId
        s.title = hit.title
        s.artist = hit.artist
        s.album = hit.album
        s.artworkUrl = hit.artworkUrl
        s.coverKey = hit.coverKey
        s.durationSec = hit.durationSec
        s.state = .found
        s.fixed = true
        return s
    }

    // MARK: Search (the field, 选词, 改)

    /// Version words as catalogues spell them, mapped strictly to the three badges we show (Android `tagsOf`).
    static func tagsOf(_ raw: [String]) -> [String] {
        let lower = raw.map { $0.lowercased() }
        var out: [String] = []
        if lower.contains(where: { $0.contains("live") || $0.contains("现场") || $0.contains("ライブ") }) {
            out.append("live")
        }
        if lower.contains(where: { $0.contains("cover") || $0.contains("翻唱") || $0.contains("カバー") }) {
            out.append("cover")
        }
        if lower.contains(where: { $0.contains("remix") || $0.contains("mix") }) {
            out.append("remix")
        }
        return out
    }

    private func run(_ query: String, limit: Int) async -> ImageSearchUI {
        let words = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !words.isEmpty else { return ImageSearchUI(query: query) }
        if coordinator.accounts().isEmpty { return ImageSearchUI(query: query, searched: true, noAccount: true) }
        let found = await images.choices(words)
        let shown = found.prefix(limit).map { hit in
            ImageHitUI(hit: hit, accountName: accountName(hit.profileId),
                       tags: Self.tagsOf(YoinInboxPictures.shared.versionTags(title: hit.title)),
                       saved: savedHits.contains(hit.key))
        }
        return ImageSearchUI(query: query, searched: true, hits: Array(shown))
    }

    /// The field's search, or 选词's Yoin 搜索 (the top three, right here).
    func runSearch(_ query: String? = nil, fromWords: Bool = false) {
        searchTask?.cancel()
        let q = query ?? search.query
        search.query = q
        searchFromWords = fromWords
        guard !q.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            search.running = false
            return
        }
        search.running = true
        searchTask = Task {
            let result = await run(q, limit: 3)
            guard !Task.isCancelled, search.query == q else { return }
            search = result
        }
    }

    func playHit(_ hit: ImageHitUI) {
        Task {
            if !(await playback.playMatch(hit.hit.profileId, .song, hit.hit.provider, hit.hit.mediaId, hit.hit.title ?? "")) {
                notify(InboxOriginalCopy.playFailed, nil)
            }
        }
    }

    /// A song found by hand, saved: into the library, and onto the picture as found (it shows on the wall).
    func saveHit(_ hit: ImageHitUI) {
        let query = words.map(\.query).flatMap { $0.isEmpty ? nil : $0 } ?? search.query
        Task {
            do {
                try await coordinator.write(hit.hit.profileId, .song, hit.hit.provider, hit.hit.mediaId)
            } catch {
                notify(InboxImageCopy.saveFailed, nil)
                return
            }
            savedHits.insert(hit.id)
            if let i = search.hits.firstIndex(where: { $0.id == hit.id }) { search.hits[i].saved = true }
            let key = "hand|" + YoinInboxPictures.shared.key(text: hit.hit.title ?? "")
            images.updateSong(entryId, key: key) { existing in
                var s = Self.into(existing ?? ImageSong(key: key, candidateTitle: query, state: .found), hit.hit)
                s.saved = true
                return s
            }
        }
    }

    // MARK: 选词

    func openWords() {
        withAnimation(Yoin.spatial) { words = ImageWordsUI() }
        retile(characters: false)
    }

    func closeWords() {
        withAnimation(Yoin.spatial) { words = nil }
        kotlinTiles = []
        if searchFromWords {
            searchTask?.cancel()
            search = ImageSearchUI()
            searchFromWords = false
        }
    }

    func setCharacters(_ on: Bool) { retile(characters: on) }

    private func retile(characters: Bool) {
        let text = image?.text ?? ""
        kotlinTiles = YoinInboxPictures.shared.words(text: text, characters: characters)
        let tiles = kotlinTiles.map { ImageTileUI(index: Int($0.index), text: $0.text) }
        words = ImageWordsUI(characters: characters, tiles: tiles, picked: [], query: "")
    }

    func toggle(_ index: Int) {
        guard var w = words else { return }
        if w.picked.contains(index) { w.picked.remove(index) } else { w.picked.insert(index) }
        w.query = join(w.picked)
        words = w
    }

    /// A slide from [from] to [to]: the run crossed picked (or let go, when the slide began on a picked tile),
    /// over what was picked when it began ([base]).
    func pickRange(from: Int, to: Int, adding: Bool, base: Set<Int>) {
        guard var w = words else { return }
        let run = Set(YoinInboxPictures.shared.range(from: Int32(from), to: Int32(to)).map { Int($0.intValue) })
        w.picked = adding ? base.union(run) : base.subtracting(run)
        w.query = join(w.picked)
        words = w
    }

    /// 全选, or 清空 when all are picked.
    func pickAll() {
        guard var w = words else { return }
        w.picked = w.picked.count == w.tiles.count ? [] : Set(w.tiles.map(\.index))
        w.query = join(w.picked)
        words = w
    }

    func setWordsQuery(_ query: String) { words?.query = query }

    private func join(_ picked: Set<Int>) -> String {
        YoinInboxPictures.shared.join(text: image?.text ?? "", tiles: kotlinTiles,
                                      picked: picked.sorted().map { KotlinInt(int: Int32($0)) })
    }

    // MARK: The menu

    func reread() { images.reread(entryId) }
    func clearReading() {
        highlightTask?.cancel()
        fixTask?.cancel()
        words = nil
        kotlinTiles = []
        fix = nil
        highlight = nil
        if searchFromWords {
            searchTask?.cancel()
            search = ImageSearchUI()
            searchFromWords = false
        }
        images.clear(entryId)
    }
    func lookAgain() { images.recheck(entryId) }

    func copy(_ text: String) {
        UIPasteboard.general.string = text
        notify(InboxImageCopy.copied, nil)
    }

    /// 归档: the picture leaves the list (with Undo), and the page goes.
    func archive() {
        guard let result = coordinator.archive(entryId) else { return }
        images.sweep(after: .milliseconds(InboxImages.graceMs + 1_000))
        notify(InboxCopy.archived, .init(label: InboxCopy.undo) { InboxCoordinator.shared.undoArchive(result) })
        leave = true
    }

    // MARK: Out of the app

    /// Google 搜索: a web search for the words picked, in the browser.
    static func googleURL(_ words: String) -> URL? {
        var c = URLComponents(string: "https://www.google.com/search")
        c?.queryItems = [URLQueryItem(name: "q", value: words.trimmingCharacters(in: .whitespacesAndNewlines))]
        return c?.url
    }

    func google(_ words: String) {
        guard let url = Self.googleURL(words) else { return }
        UIApplication.shared.open(url) { [weak self] opened in
            if !opened { self?.notify(InboxImageCopy.googleFailed, nil) }
        }
    }
}
