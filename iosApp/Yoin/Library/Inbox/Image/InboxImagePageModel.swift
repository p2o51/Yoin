import SwiftUI
import UIKit
import YoinShared

/// An Inbox picture opened (YOI-97; YOI-226; Android InboxImageViewModel): the songs on it, as one account has them, to
/// listen to as one list, to keep and to put into a playlist; words chosen right on the picture for more songs, each
/// looked for as soon as it is on the list; and any of them put right here. The reading itself is `InboxImages`'.
@MainActor
@Observable
final class InboxImagePageModel {
    let entryId: String

    /// The words picked, by picture, in the order the pictures were begun on.
    struct Picks: Hashable {
        private(set) var on: [(id: String, picked: Set<Int>)] = []
        subscript(id: String) -> Set<Int> {
            get { on.first { $0.id == id }?.picked ?? [] }
            set {
                if let i = on.firstIndex(where: { $0.id == id }) { on[i].picked = newValue } else { on.append((id, newValue)) }
                on.removeAll { $0.picked.isEmpty }
            }
        }
        var isEmpty: Bool { on.isEmpty }
        static func == (a: Picks, b: Picks) -> Bool { a.on.map(\.id) == b.on.map(\.id) && a.on.map(\.picked) == b.on.map(\.picked) }
        func hash(into hasher: inout Hasher) { on.forEach { hasher.combine($0.id); hasher.combine($0.picked) } }
    }

    // What was done here.
    /// The account chosen here; nil: [pinned].
    private var chosen: String?
    private var words: ImageWordsUI?
    private var picks = Picks()
    private var added: Set<String> = []
    /// The picture in view; nil: the first.
    private var at: String?
    private(set) var clip = false
    /// One of the texts beside the songs, opened to be split another way.
    var split: InboxTextListDraft?
    private(set) var landed: String?
    private(set) var dropped: ImageBeat?
    private(set) var nudged: ImageBeat?
    private var listed = false
    /// The page should go (archived, or another page opened).
    var leave = false

    @ObservationIgnored let images: InboxImages
    @ObservationIgnored let coordinator: InboxCoordinator
    @ObservationIgnored let player: any ImagePlayer
    @ObservationIgnored let app: AppModel
    @ObservationIgnored var useAccount: @MainActor (String) async -> Bool
    @ObservationIgnored var notify: @MainActor (String, PlaylistActions.ToastAction?) -> Void = { text, action in
        PlaylistActions.shared.show(text, action: action)
    }
    /// The account takes songs into its playlists.
    @ObservationIgnored var canAdd: @MainActor (InboxAccount) -> Bool
    @ObservationIgnored var needsReconnect: @MainActor () -> Bool
    @ObservationIgnored var offline: @MainActor () -> Bool = { NetworkPresence.shared.offline }
    /// Yoin's own prompt for a copied link keeps out of it: the page takes that.
    @ObservationIgnored var takesClip: @MainActor () -> Void
    @ObservationIgnored var searchPause: Duration = .milliseconds(250)
    @ObservationIgnored let onArchive: () -> Void

    init(entryId: String, images: InboxImages = .shared, coordinator: InboxCoordinator = .shared, player: (any ImagePlayer)? = nil,
         app: AppModel = .shared, onArchive: @escaping () -> Void = {}) {
        self.entryId = entryId
        self.images = images
        self.coordinator = coordinator
        self.player = player ?? InboxImagesDemo.player ?? AppImagePlayer(entryId: entryId, model: app)
        self.app = app
        self.onArchive = onArchive
        InboxImagesDemo.install(images)
        useAccount = { await InboxPlayback.use($0, model: app) }
        canAdd = { account in
            account.id == coordinator.activeId() ? PlaylistActions.shared.canAddToPlaylist(app.store)
                : account.provider == MediaRef.companion.PROVIDER_SUBSONIC || account.provider == SpotifyMapping.provider
        }
        needsReconnect = { app.activeNeedsReconnect }
        takesClip = { app.clipboardWatcher.taken() }
    }

    var pictures: InboxPictures { images.store.pictures(entryId) }
    var entry: InboxEntry? { images.store.entry(entryId) }

    // MARK: What it shows

    /// The account the songs were first looked at in: it stays, whatever else is found since.
    @ObservationIgnored private var pinned: String?

    private typealias LookUp = InboxLookUps.LookUp

    private func ask(_ key: String, _ profileId: String) -> LookUp { LookUp(entryId: entryId, key: key, profileId: profileId) }

    var state: InboxImageScreenState {
        let own = pictures
        guard !own.shown.isEmpty else { return InboxImageScreenState() }
        let accounts = coordinator.accounts()
        let active = coordinator.activeId()
        let asked = images.lookUps
        let kept = own.songs.map(\.song)
        let each = own.shown.map(\.reading)
        let unreached = Set(zip(own.shown, each).filter { $0.1 == .unreached }.map(\.0.id))
        let at = place(own, self.at)
        let source = source(accounts, active, kept)
        let here = kept.map { song in source.map(song.inAccount) ?? song }

        var state = InboxImageScreenState()
        state.pictures = own.shown.map(ImagePictureUI.init)
        state.at = at
        state.reading = InboxImageScreenState.reading(each, songs: !kept.isEmpty)
        state.songs = zip(own.songs, here).map { row, song in
            let unasked = source == nil || !song.byHand && row.copies.contains { unreached.contains($0.picture) }
                || source.map { asked.unanswered.contains(ask(song.key, $0)) } == true
            let looked: ImageSongState = if let source, asked.looking.contains(ask(song.key, source)) { .looking } else {
                switch song.state {
                case .unlooked: unasked ? .unlooked : .looking
                case .found: .found
                case .review: .review
                case .notFound: .notFound
                }
            }
            return songUI(row, song, looked, active)
        }
        state.sources = accounts.map { account in
            ImageSourceUI(account: account, songs: kept.count { $0.answers[account.id]?.found == true },
                          asking: asked.looking.contains { $0.entryId == entryId && $0.profileId == account.id })
        }
        state.source = source
        // What plays is the account in use's: another one of the same service may have a song of its own under that id.
        let now = player.now
        if let now, now.entryId == nil, source == active,
           let song = here.first(where: { $0.found && $0.provider == now.provider && $0.mediaId == now.rawId }) {
            state.nowKey = song.key
            state.playing = now.isPlaying
        }
        state.fromHere = player.hasList
        if var words {
            words.on = Dictionary(uniqueKeysWithValues: own.shown.enumerated().filter { abs($0.offset - at) <= 1 }.map {
                ($0.element.id, ImagePicks(tiles: tiles($0.element, letters: words.letters).tiles, picked: picks[$0.element.id]))
            })
            words.hits = words.hits.map { hit in
                var hit = hit
                hit.heard = now.map { $0.isPlaying && isHeard(hit, $0) } ?? false
                return hit
            }
            state.words = words
        }
        state.playlists = lists
        state.listed = listed
        state.clip = clip
        state.copied = copied(accounts, source)
        state.landed = landed
        state.dropped = dropped
        state.nudged = nudged
        state.added = added.filter { key in kept.contains { $0.key == key } }
        if !unreached.isEmpty || state.songs.contains(where: { $0.state == .unlooked }) {
            state.trouble = Self.trouble(noAccount: accounts.isEmpty, needsReconnect: needsReconnect() && (source == nil || source == active),
                                         offline: offline())
        }
        state.canAddAll = accounts.first { $0.id == source }.map(canAdd) ?? false
        return state
    }

    private func songUI(_ row: ItemSong, _ song: ImageSong, _ state: ImageSongState, _ active: String?) -> ImageSongUI {
        ImageSongUI(key: song.key, state: state, words: song.query.isEmpty ? song.calledTitle : song.query, title: song.title ?? song.calledTitle,
                    artist: song.mediaId == nil ? song.calledArtist : song.artist, palette: palette(song, active),
                    saved: song.saved,
                    places: Dictionary(uniqueKeysWithValues: Set(row.copies.filter(\.shown).map(\.picture)).map { ($0, row.places(on: $0)) }))
    }

    /// Its cover in the account looked at; else the one its link came with.
    private func palette(_ song: ImageSong, _ active: String?) -> CoverPalette? {
        if song.mediaId != nil { return ImageSongCovers.palette(song, store: app.store, activeId: active) }
        return song.link?.coverUrl.flatMap(URL.init(string:)).map { AppleMusicMapping.palette($0, key: song.key) }
    }

    /// Why songs couldn't be looked for: no account here, no network, the one in use needs signing in again, or else.
    static func trouble(noAccount: Bool, needsReconnect: Bool, offline: Bool) -> ImageLookupTrouble {
        noAccount ? .noAccount : offline ? .offline : needsReconnect ? .reconnect : .unreachable
    }

    /// The account chosen; else the one in use, unless it has none of the songs and another has. Not asked yet isn't none.
    private func source(_ accounts: [InboxAccount], _ active: String?, _ kept: [ImageSong]) -> String? {
        let ids = accounts.map(\.id)
        if let id = chosen ?? pinned, ids.contains(id) { return id }
        func has(_ id: String) -> Int { kept.count { $0.answers[id]?.found == true } }
        let active = active.flatMap { ids.contains($0) ? $0 : nil }
        if let active, has(active) == 0, kept.contains(where: { $0.answers[active] == nil && !images.lookUps.unanswered.contains(ask($0.key, active)) }) {
            return active
        }
        let best: String? = if let active, has(active) > 0 { active } else {
            ids.map { ($0, has($0)) }.filter { $0.1 > 0 }.reduce(nil as (String, Int)?) { top, one in top.map { $0.1 >= one.1 ? $0 : one } ?? one }?.0
        }
        if let best { pinned = best }
        return best ?? active ?? ids.first
    }

    /// The account the page looks at now.
    private var sourceId: String? { source(coordinator.accounts(), coordinator.activeId(), pictures.songs.map(\.song)) }

    /// The songs as [profileId]'s account has them, as they are kept now.
    private func songs(in profileId: String) -> [ImageSong] { pictures.songs.map { $0.song.inAccount(profileId) } }

    /// What the account looked at has to be asked for: chosen just now, or the names just read (of one more picture).
    struct Wanted: Hashable {
        var profileId: String
        var read: [String]
    }

    var wanted: Wanted? {
        let own = pictures
        guard let source = sourceId, !own.shown.isEmpty,
              InboxImageScreenState.reading(own.shown.map(\.reading), songs: !own.songs.isEmpty) != .working else { return nil }
        return Wanted(profileId: source, read: own.shown.filter { $0.reading != .working }.map(\.id))
    }

    func lookFor(_ wanted: Wanted?) {
        guard let wanted else { return }
        Task { await images.lookIn(entryId, profileId: wanted.profileId) }
    }

    /// A read that failed is tried again as the page opens.
    func opened() {
        images.opened(entryId)
        Task { await images.copied.read(entryId) }
    }

    /// A song put on the list was there already: that one stirs.
    func same(_ same: InboxLookUps.Same?) {
        guard let same, same.entryId == entryId else { return }
        nudge(same.key)
    }

    // MARK: The pictures, side by side

    /// Where the picture in view was last: another comes into its place when it goes.
    @ObservationIgnored private var lastPlace = 0

    private func place(_ own: InboxPictures, _ id: String?) -> Int {
        let at = id == nil ? 0 : own.shown.firstIndex { $0.id == id } ?? min(lastPlace, own.shown.count - 1)
        lastPlace = max(at, 0)
        return lastPlace
    }

    /// The picture in view.
    private var here: InboxImage? {
        let own = pictures
        return own.shown.isEmpty ? nil : own.shown[place(own, at)]
    }

    func turnTo(_ index: Int) {
        let shown = pictures.shown
        if shown.indices.contains(index) { at = shown[index].id }
    }

    /// The picture in view, or the first one that names the song [key] when that one doesn't.
    private func turnTo(song key: String) {
        let own = pictures
        guard let row = own.song(key) else { return }
        let on = Set(row.copies.filter(\.shown).map(\.picture))
        if let first = own.shown.first(where: { on.contains($0.id) }), here.map({ on.contains($0.id) }) != true { at = first.id }
    }

    /// 添加图片: [picked] after the ones that are there; the first new one comes in view.
    func addPictures(_ picked: [InboxImages.Source]) {
        guard !picked.isEmpty else { return }
        let there = Set(pictures.shown.map(\.id))
        Task {
            let kept = await images.importTogether(Array(picked.prefix(InboxImages.maxPerShare)), origin: .picked, into: entryId)
            if let shows = kept.pictures.first(where: { !there.contains($0) }) ?? kept.pictures.first {
                at = shows
            } else {
                notify(InboxImageCopy.dropKeptFailed, nil)
            }
        }
    }

    /// 移除这张图片: the one in view, its songs with it, with Undo. The only one: the entry is archived.
    func takeOut() {
        guard let id = here?.id else { return }
        guard pictures.shown.count > 1 else { return archive() }
        guard images.takePictureOut(id) else { return }
        notify(InboxImageCopy.takenOut, .init(label: InboxCopy.undo) { [weak self, images, notify] in
            if images.putPictureBack(id) { self?.at = id } else { notify(InboxImageCopy.gone, nil) }
        })
    }

    // MARK: Listening

    /// The song's row: play the picture's songs from it, or pause and go on when it is what plays.
    func play(_ key: String) {
        turnTo(song: key)
        let now = state
        switch now.songs.first(where: { $0.key == key })?.state {
        case .found: if now.nowKey == key { player.togglePause() } else { startList(key) }
        case .unlooked: if let source = now.source { Task { await images.lookUp(entryId, key: key, profileId: source) } }
        default: break
        }
    }

    /// 聆听: all the songs found, from the first; or pause and go on.
    func playAll() {
        let now = state
        if now.fromHere, now.nowKey != nil { player.togglePause() } else { startList(nil) }
    }

    private func startList(_ key: String?) {
        Task { if !(await list(key)) { notify(InboxOriginalCopy.playFailed, nil) } }
    }

    /// What the page shows as found, as one list, from [key] on (nil: from the first).
    @discardableResult
    private func list(_ key: String?, sec: Double = 0, paused: Bool = false) async -> Bool {
        guard let profileId = sourceId else { return false }
        let songs = songs(in: profileId).filter(\.found)
        guard let from = key == nil ? 0 : songs.firstIndex(where: { $0.key == key }), songs.indices.contains(from) else { return false }
        return await player.playList(profileId, songs.compactMap(\.answer), start: from, sec: sec, paused: paused)
    }

    /// The accounts are shown: each is asked for the songs it wasn't yet.
    func openSources() {
        for account in coordinator.accounts() { Task { await images.lookIn(entryId, profileId: account.id) } }
    }

    /// The songs as [profileId]'s account has them.
    func chooseSource(_ profileId: String) { chosen = profileId }

    // MARK: Keeping

    /// 加入资料库: the song into its account's library; the picture stays in the Inbox (it may hold more).
    func save(_ key: String) {
        guard let source = sourceId else { return }
        Task { if !(await keep(key, source)) { notify(InboxImageCopy.saveFailed, nil) } }
    }

    @ObservationIgnored private var savingAll = false

    /// The song [key] as the account looked at has it.
    func answer(_ key: String) -> ImageMatch? { sourceId.flatMap { songs(in: $0).first { $0.key == key && $0.found }?.answer } }

    /// 全部加入资料库: every song found for sure. Those to check wait until they are.
    func saveAll() {
        guard !savingAll, let source = sourceId else { return }
        savingAll = true
        Task {
            defer { savingAll = false }
            var failed = false
            for song in songs(in: source) where song.found && !song.saved {
                if !(await keep(song.key, source)) { failed = true }
            }
            if failed { notify(InboxImageCopy.saveFailed, nil) }
        }
    }

    private func keep(_ key: String, _ profileId: String) async -> Bool {
        guard let song = songs(in: profileId).first(where: { $0.key == key }), let provider = song.provider, let id = song.mediaId else { return true }
        do { try await coordinator.write(profileId, .song, provider, id) } catch { return false }
        // Only if it is still that song: it may have been put right meanwhile.
        images.updateSong(entryId, key: key) { song in
            song.changed(profileId) {
                guard $0.mediaId == id else { return }
                $0.saved = true
                $0.state = .found
                $0.fixed = true
            }
        }
        return true
    }

    /// 就是这首.
    func confirm(_ key: String) {
        guard let source = sourceId else { return }
        images.updateSong(entryId, key: key) { song in
            song.changed(source) {
                $0.state = .found
                $0.fixed = true
            }
        }
    }

    /// 从图片中移除, with Undo. The line of a text it came from goes with it.
    func remove(_ key: String) {
        let from = pictures.song(key)?.song.from
        guard let torn = images.remove(entryId, key: key) else { return }
        if let from { images.copied.tick(from, key: key, on: false) }
        notify(InboxImageCopy.removed, .init(label: InboxCopy.undo) { [images, entryId] in
            images.putBack(entryId, torn)
            if let from { images.copied.tick(from, key: key, on: true) }
        })
    }

    // MARK: 分词: words chosen on the picture, each time one more song

    /// Words for more songs; or [target]'s own, taken already (its song's, when the picture doesn't spell it out), with
    /// what they turn up. The list pauses then: the ears are wanted.
    func openWords(_ target: String? = nil) {
        let now = state
        let song = target.flatMap { key in now.songs.first { $0.key == key } }
        if target != nil, song == nil { return }
        if let target { turnTo(song: target) }
        let own = song.map(ownWords) ?? Picks()
        let query = song?.words ?? ""
        endLists()
        heard = nil
        listPlace = nil
        paused = song != nil && now.playing && now.fromHere
        if paused { player.togglePause() }
        hits = [:]
        added = []
        picks = own
        words = ImageWordsUI(target: song?.key, given: !own.isEmpty, query: query)
        if song != nil { look(query, after: .zero) }
    }

    /// The words of [song] on the picture in view; one put together from several pictures has them on each.
    private func ownWords(_ song: ImageSongUI) -> Picks {
        let own = pictures
        guard let row = own.song(song.key) else { return Picks() }
        let parts = row.copies.filter { $0.shown && $0.song.added && !$0.song.spans.isEmpty }.map(\.picture)
        let on = parts.count > 1 ? own.shown.filter { parts.contains($0.id) } : here.map { [$0] } ?? []
        var picks = Picks()
        for image in on {
            picks[image.id] = ImageWords.tiles(image.lines, tiles(image, letters: false).tiles,
                                               in: ImageWords.ownSpans(image.lines, song.places[image.id] ?? []))
        }
        return picks
    }

    private struct Tiled {
        var text: String
        var letters: Bool
        var kotlin: [WordTile]
        var tiles: [ImageTile]
    }

    /// A picture's words, cut out once.
    @ObservationIgnored private var tiled: [String: Tiled] = [:]

    private func tiles(_ image: InboxImage, letters: Bool) -> Tiled {
        let text = image.text ?? ""
        if let done = tiled[image.id], done.text == text, done.letters == letters { return done }
        let kotlin = YoinInboxPictures.shared.words(text: text, characters: letters).filter { image.lines.indices.contains(Int($0.line)) }
        let made = Tiled(text: text, letters: letters, kotlin: kotlin, tiles: kotlin.map(ImageTile.init))
        tiled[image.id] = made
        return made
    }

    /// 逐字选: a tile for each character, or the words again.
    func byLetter(_ on: Bool) {
        guard var words, words.letters != on else { return }
        var now = Picks()
        for (id, picked) in picks.on {
            guard let image = images.store.picture(id) else { continue }
            let before = tiles(image, letters: words.letters).tiles.filter { picked.contains($0.index) }
            now[id] = Set(tiles(image, letters: on).tiles.filter { t in before.contains { $0.start < t.end && $0.end > t.start } }.map(\.index))
        }
        words.letters = on
        self.words = words
        picks = now
    }

    /// The words [indices] of the picture in view taken, or let go.
    func pickWords(_ indices: Set<Int>, on: Bool) {
        guard var words, let image = here else { return }
        let tiles = tiles(image, letters: words.letters).tiles
        let before = picks[image.id]
        let lines = Set(tiles.filter { indices.contains($0.index) }.map(\.line))
        let elsewhere = words.given && !tiles.contains { before.contains($0.index) && lines.contains($0.line) }
        let picked = on ? (elsewhere ? [] : before).union(indices) : before.subtracting(indices)
        guard picked != before else { return }
        words.given = false
        // One picture's words after the other's, in the order they were begun on.
        var now = on && elsewhere ? Picks() : picks
        now[image.id] = picked
        words.query = now.on.flatMap { parts($0.id, words.letters, $0.picked) }.map(\.said).joined(separator: " ")
        meant(words, now)
    }

    /// Typed, pasted or cleared: the words on the picture are no longer what is meant.
    func setQuery(_ query: String) {
        guard var words, words.query != query else { return }
        words.given = false
        words.query = query
        meant(words, Picks())
    }

    private func meant(_ words: ImageWordsUI, _ picks: Picks) {
        self.words = words
        self.picks = picks
        if words.target != nil { look(words.query, after: searchPause) }
    }

    /// What was chosen in one line of the picture: a name may go on in the next line, or the next line be the artist.
    private struct ChosenLine {
        var said: String
        var spans: [ImageSpan]
    }

    /// The lines chosen of the picture [id], with one name where running text only breaks it ("…「また明日の駅" / "で」…" is
    /// one word).
    private func parts(_ id: String, _ letters: Bool, _ picked: Set<Int>) -> [ChosenLine] {
        guard let image = images.store.picture(id) else { return [] }
        let cut = tiles(image, letters: letters)
        let starts = ImageWords.starts(image.lines)
        let lines = Dictionary(grouping: cut.tiles.filter { picked.contains($0.index) }, by: \.line).sorted { $0.key < $1.key }
        let ocr = InboxImageText.kotlin(image.lines)
        func ints(_ tiles: [ImageTile]) -> [KotlinInt] { tiles.map { KotlinInt(int: Int32($0.index)) } }
        var parts: [ChosenLine] = []
        for (i, (line, own)) in lines.enumerated() {
            let said = YoinInboxPictures.shared.join(text: cut.text, tiles: cut.kotlin, picked: ints(own))
            let part = ChosenLine(said: said, spans: Self.runs(line, own, starts[line]))
            if i > 0, WordTiles.shared.goesOn(lines: ocr, text: cut.text, tiles: cut.kotlin, above: Set(ints(lines[i - 1].value)), below: Set(ints(own))) {
                parts[parts.count - 1].said += part.said
                parts[parts.count - 1].spans += part.spans
            } else {
                parts.append(part)
            }
        }
        return parts
    }

    /// Words side by side are one place on the picture.
    private static func runs(_ line: Int, _ own: [ImageTile], _ at: Int) -> [ImageSpan] {
        var runs: [ImageSpan] = []
        var last = -2
        for tile in own.sorted(by: { $0.start < $1.start }) {
            if tile.index == last + 1 {
                runs[runs.count - 1].end = tile.end - at
            } else {
                runs.append(ImageSpan(line: line, start: tile.start - at, end: tile.end - at))
            }
            last = tile.index
        }
        return runs
    }

    /// ↓: the words chosen are a song of the list; the next ones can be chosen.
    func drop() {
        guard var words, words.target == nil, let query = Self.said(words.query) else { return }
        let parts = picks.on.map { ($0.id, self.parts($0.id, words.letters, $0.picked)) }
        words.query = ""
        self.words = words
        picks = Picks()
        // It is named on every picture its words are from; typed, it goes with the one in view.
        let on = parts.isEmpty ? nil : Dictionary(uniqueKeysWithValues: parts.map { ($0.0, $0.1.flatMap(\.spans)) })
        put(.added(query, wordsPerLine: parts.flatMap(\.1).map { $0.said.split(separator: " ").count }), on: on)
    }

    private static func said(_ text: String) -> String? {
        let words = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return words.isEmpty ? nil : words
    }

    @ObservationIgnored private var beats = 0

    private func beat(_ key: String, _ words: String = "", keys: [String]? = nil) -> ImageBeat {
        beats += 1
        return ImageBeat(key: key, n: beats, words: words, keys: keys)
    }

    private func nudge(_ key: String) { nudged = beat(key) }

    /// On top of the list, and looked for at once; what is there already stirs instead (false).
    @discardableResult
    private func put(_ song: ImageSong, on: [String: [ImageSpan]]? = nil) -> Bool {
        dropped = beat(song.key, song.query)
        landed = nil
        let there = images.add(entryId, song, on: on ?? here.map { [$0.id: []] } ?? [:])
        if there.isNew {
            added.insert(there.key)
            if let source = sourceId { Task { await images.lookUp(entryId, key: there.key, profileId: source, justAdded: true) } }
        } else {
            nudge(there.key)
        }
        return there.isNew
    }

    /// 完成: the words still chosen are the last song.
    func done() {
        drop()
        showSongs()
    }

    // MARK: What was copied in another app

    /// Back from another app with something copied there: the system's own Paste is offered. What it is, is only known once
    /// that is pressed ([pasted]); reading it before makes iOS ask. The playlists make way: the offer stands on the list.
    func offerPaste(after wait: Duration? = nil) {
        takesClip()
        if let wait {
            Task { [weak self] in
                try? await Task.sleep(for: wait)
                self?.offerPaste()
            }
            return
        }
        if listing != nil, listing?.written == nil { showSongs() }
        clip = true
    }

    /// What was copied goes where it belongs by itself (`YoinCopiedTextReader`), with one Undo for all of it; a name goes
    /// into the field while that is open.
    func pasted(_ text: String) {
        clip = false
        let copied = YoinCopiedTextReader.shared.read(text: text)
        switch copied.kind {
        case .songs, .links: bring(copied, text)
        case .name:
            let name = copied.name.joined(separator: " ")
            if words != nil { return setQuery(name) }
            let song = ImageSong.added(name, wordsPerLine: copied.name.map { $0.split(separator: " ").count })
            if put(song) {
                notify(InboxImageCopy.inList, undo { [images, entryId] in _ = images.remove(entryId, key: song.key) })
            } else {
                // Said too: a row that stirs while the page is still coming back isn't seen.
                notify(InboxImageCopy.there, nil)
            }
        default: notify(InboxImageCopy.noSongInText, nil)
        }
    }

    private func undo(_ does: @escaping @MainActor () -> Void) -> PlaylistActions.ToastAction { .init(label: InboxCopy.undo, run: does) }

    private func bring(_ copied: YoinCopiedText, _ text: String) {
        // One song put right, or the playlists: the list is wanted now.
        if words?.target != nil || listing != nil { showSongs() }
        let arrival = images.copied.bring(entryId, copied, text: text, on: here?.id)
        guard arrival.isNew else {
            if let first = arrival.there.first { nudge(first) }
            return notify(InboxImageCopy.there, nil)
        }
        if let first = arrival.songs.first {
            dropped = beat(first, copied.list.songs.first?.title ?? copied.links.first?.host ?? "", keys: arrival.songs)
            landed = nil
            added.formUnion(arrival.songs)
        }
        let songs = copied.list.songs.count
        notify(copied.kind == .songs ? InboxImageCopy.textCame(songs) : InboxImageCopy.inList, undo { [images] in images.copied.takeBack(arrival) })
        Task { await images.copied.read(entryId) }
        lookUp(arrival.songs)
    }

    private func lookUp(_ keys: [String]) {
        guard !keys.isEmpty, let source = sourceId else { return }
        Task { await images.lookUp(keys.map { ask($0, source) }, justAdded: true) }
    }

    /// The texts and links beside the songs, the newest first.
    private func copied(_ accounts: [InboxAccount], _ source: String?) -> [ImageCopiedUI] {
        images.store.copied(of: entryId).sorted { ($1.at, $0.position) < ($0.at, $1.position) }.compactMap { thing in
            if let text = thing.text { return ImageCopiedUI(id: thing.id, kind: .text, songs: text.picked) }
            return thing.link.map { linkUI(thing.id, $0, accounts, source) }
        }
    }

    private func linkUI(_ id: String, _ link: CopiedLink, _ accounts: [InboxAccount], _ source: String?) -> ImageCopiedUI {
        let music = link.music
        let kind: ImageCopiedKind = switch music?.kind {
        case .album: .album
        case .artist: .artist
        case .playlist: .playlist
        default: .other
        }
        let name = link.title ?? link.host
        let own = kind != .album ? [] : accounts.filter { $0.provider == music?.service.provider }
        return ImageCopiedUI(id: id, kind: kind, name: name, artist: link.artist,
                             palette: kind == .other ? nil : InboxImagesDemo.palette(link.key)
                                 ?? AppleMusicMapping.palette(link.coverUrl.flatMap(URL.init(string:)), key: link.key, letterName: kind == .playlist ? name : nil),
                             url: link.url, saveIn: (own.first { $0.id == source } ?? own.first)?.id)
    }

    /// Tapped: a text opens to be split another way. An album or an artist of the account in use opens as its page; any
    /// other link goes the way every kept link does, and what nothing in Yoin opens goes [outside].
    func open(_ thing: ImageCopiedUI, outside: (URL) -> Void) {
        guard let address = thing.url else { return openText(thing.id) }
        guard let link = OpenInLink.parse(address) else {
            if let url = URL(string: address) { outside(url) }
            return
        }
        if case .external(let address) = OpenInRouting.way(link, profiles: app.profiles.profiles, activeId: app.profiles.activeId) {
            if let url = URL(string: address) { outside(url) }
            return
        }
        leave = true
        let here = coordinator.accounts().contains { $0.id == coordinator.activeId() && $0.provider == link.service.provider }
        if here, link.kind == .album {
            app.open(Album(id: MediaId(provider: link.service.provider, rawId: link.id), title: thing.name, artist: thing.artist ?? "", year: 0,
                           palette: thing.palette ?? AppleMusicMapping.palette(nil, key: link.key), tracks: []))
        } else if here, link.kind == .artist {
            app.openArtist(thing.name, id: link.id)
        } else {
            app.openIn.open(link)
        }
    }

    func openText(_ id: String) {
        guard let text = images.store.book.copied[id]?.text else { return }
        split = InboxTextListDraft(name: nil, text: text, id: id)
    }

    /// The list follows the text as it is now; with no song taken from it, it goes.
    func saveText(_ draft: InboxTextListDraft) {
        split = nil
        guard let id = draft.id else { return }
        if draft.picked == 0 { removeCopied(id) } else { lookUp(images.copied.split(id, draft.text)) }
    }

    /// A text with its songs, or a link, taken off the page, with Undo.
    func removeCopied(_ id: String) {
        guard let thing = images.store.book.copied[id] else { return }
        if thing.text != nil {
            guard let again = images.copied.removeText(id) else { return }
            notify(InboxImageCopy.removed, undo { [weak self] in
                let keys = again()
                self?.lookUp(keys)
            })
        } else if let again = images.copied.removeLink(id) {
            notify(InboxImageCopy.removed, undo(again))
        }
    }

    @ObservationIgnored private var savingAlbum = false

    /// The album a link leads to, into its account's library.
    func saveAlbum(_ id: String) {
        guard !savingAlbum, let album = state.copied.first(where: { $0.id == id }), let account = album.saveIn,
              let link = album.url.flatMap(OpenInLink.parse) else { return }
        savingAlbum = true
        Task {
            defer { savingAlbum = false }
            do {
                try await coordinator.write(account, .album, link.service.provider, link.id)
                notify(InboxImageCopy.saved, nil)
            } catch {
                notify(InboxImageCopy.saveFailed, nil)
            }
        }
    }

    /// The Inbox takes the link as an entry of its own.
    func keepsLink(_ thing: ImageCopiedUI) -> Bool {
        thing.kind != .other && thing.url.flatMap(OpenInLink.parse).map { OpenInSettings.shared.isServiceEnabled($0.service) } == true
    }

    func keepLink(_ thing: ImageCopiedUI) {
        guard let url = thing.url, case .saved(_, let again) = keep(url) else { return }
        notify(again ? InboxCopy.quickMoved : InboxCopy.quickAdded, nil)
    }

    @ObservationIgnored var keep: @MainActor (String) -> ShareToInbox.Outcome = { ShareToInbox.shared.keep($0).outcome }

    // MARK: 换一首: one song put right

    @ObservationIgnored private var hits: [String: ImageMatch] = [:]
    @ObservationIgnored private var looking: Task<Void, Never>?

    /// What [query] is, as soon as it stands still for a moment.
    private func look(_ query: String, after pause: Duration) {
        looking?.cancel()
        let asked = Self.said(query)
        words?.running = asked != nil
        words?.unreached = false
        guard let asked else {
            let own = currentHit()
            words?.hits = own.map { [$0] } ?? []
            return
        }
        looking = Task {
            if pause > .zero { try? await Task.sleep(for: pause) }
            guard !Task.isCancelled else { return }
            let found = await search(asked)
            guard !Task.isCancelled, words?.query == query else { return }
            words?.running = false
            words?.unreached = found == nil
            let own = currentHit()
            words?.hits = (own.map { [$0] } ?? []) + (found ?? [])
        }
    }

    /// What the song is now, or may be: it leads what else it could be.
    private func currentHit() -> ImageHitUI? {
        guard let source = sourceId, let key = words?.target, let song = pictures.song(key)?.song.inAccount(source).answer else { return nil }
        return hit(song, source, current: true)
    }

    /// Nil: the account couldn't be asked.
    private func search(_ query: String) async -> [ImageHitUI]? {
        guard let source = sourceId, let found = await images.choices(source, query) else { return nil }
        var seen = Set([currentHit()?.key].compactMap { $0 })
        return found.map { hit(ImageMatch($0, state: .found), source, current: false) }.filter { seen.insert($0.key).inserted }
    }

    private func hit(_ song: ImageMatch, _ profileId: String, current: Bool) -> ImageHitUI {
        let key = "\(song.provider ?? ""):\(song.mediaId ?? "")"
        hits[key] = song
        return ImageHitUI(key: key, title: song.title ?? "",
                          line: [song.artist, song.album].compactMap { $0 }.filter { !$0.isEmpty }.uniqued().joined(separator: " · "),
                          palette: ImageSongCovers.palette(key: key, artworkUrl: song.artworkUrl, coverKey: song.coverKey, provider: song.provider,
                                                           profileId: profileId, store: app.store, activeId: coordinator.activeId()),
                          length: song.durationSec.flatMap { $0 > 0 ? SongFacts.duration($0) : nil }, current: current)
    }

    /// The list paused for [openWords].
    @ObservationIgnored private var paused = false
    /// The song last listened to on its cover.
    private var heard: String?
    /// Where the list was when another song was listened to first; nil: there was none.
    @ObservationIgnored private var listPlace: (key: String, sec: Double)?

    private func isHeard(_ hit: ImageHitUI, _ now: InboxNowPlaying) -> Bool {
        heard == hit.key && now.entryId == nil && hits[hit.key].map { $0.provider == now.provider && $0.mediaId == now.rawId } == true
    }

    /// Is this the song? Heard first, or paused.
    func hear(_ hit: ImageHitUI) {
        guard let song = hits[hit.key], let source = sourceId else { return }
        if heard == hit.key { return player.togglePause() }
        let now = state
        if heard == nil, now.fromHere { listPlace = now.nowKey.map { ($0, player.positionSec) } }
        heard = hit.key
        Task { if !(await player.hear(source, song)) { notify(InboxOriginalCopy.playFailed, nil) } }
    }

    /// This is the song.
    func pickHit(_ hit: ImageHitUI) {
        guard let song = hits[hit.key], let key = words?.target, let source = sourceId, let provider = song.provider, let id = song.mediaId else { return }
        looking?.cancel()
        let old = songs(in: source).first { $0.key == key && $0.found }?.mediaId
        images.updateSong(entryId, key: key) {
            $0.corrected(ImageSearchHit(profileId: source, provider: provider, mediaId: id, title: song.title, artist: song.artist, album: song.album,
                                        artworkUrl: song.artworkUrl, coverKey: song.coverKey, durationSec: song.durationSec))
        }
        if heard == nil, let old, old != id, source == coordinator.activeId() { player.replace(old, with: song) }
        words = nil
        picks = Picks()
        landed = key
        backToList(key, taken: hit.key)
    }

    /// The list is what is heard again. [taken] was chosen for [key]: the list has it now, and goes on with it if it is what
    /// was being listened to. Else it goes on where it was.
    private func backToList(_ key: String? = nil, taken: String? = nil) {
        let was = listPlace, hearing = heard, resume = paused
        let on = hearing.flatMap { hits[$0] }.map { song in
            player.now.map { $0.isPlaying && $0.entryId == nil && $0.provider == song.provider && $0.rawId == song.mediaId } ?? false
        } ?? false
        listPlace = nil
        heard = nil
        paused = false
        guard hearing != nil else {
            if resume { player.togglePause() }
            return
        }
        if taken != nil, hearing == taken, on {
            let sec = player.positionSec
            Task { await list(key, sec: sec) }
        } else if let was {
            Task { await list(was.key, sec: was.key == key ? 0 : was.sec, paused: !resume) }
        } else if on {
            player.togglePause()
        }
    }

    // MARK: 全部添加到播放列表

    /// The playlists open in the songs' place: what the sheet everywhere else works with, without the sheet.
    private struct Listing {
        var session: PlaylistPickerSession?
        var failed = false
        var missing = 0
        /// The one just written to: it says so for a beat. [new]: made for them.
        var written: String?
        var new: String?
    }

    static let newList = "new"

    private var listing: Listing?
    @ObservationIgnored private var listingTask: Task<Void, Never>?

    private var lists: ImageListsUI? {
        guard let listing else { return nil }
        var ui = ImageListsUI(loading: !listing.failed, failed: listing.failed, missing: listing.missing)
        if let session = listing.session {
            switch session.list {
            case .loading: break
            case .failed: (ui.loading, ui.failed) = (false, true)
            default: ui.loading = false
            }
            ui.lists = session.order.compactMap { id in
                session.rows[id].map { ImageListUI(key: id, name: $0.name, palette: $0.palette, on: listing.written == id || session.isOn(id)) }
            }
            ui.canCreate = session.canCreate
        } else {
            ui.canCreate = false
        }
        if let new = listing.new { ui.lists.insert(ImageListUI(key: Self.newList, name: new, on: true), at: 0) }
        return ui
    }

    /// Every song found on the pictures (or [key] alone) into a playlist of the account looked at, which is put in use as
    /// playing from it does. How many it hasn't is said over the playlists.
    func openPlaylists(_ key: String? = nil) {
        guard let source = sourceId, state.canAddAll else { return }
        listingTask?.cancel()
        listing = Listing()
        words = nil
        picks = Picks()
        listingTask = Task {
            if coordinator.activeId() != source, !(await useAccount(source)) {
                listing?.failed = true
                return
            }
            guard !Task.isCancelled else { return }
            var songs: [ImageMatch] = []
            if let key {
                songs = self.songs(in: source).first { $0.key == key }?.answer.map { [$0] } ?? []
            } else {
                let found = await images.foundIn(entryId, profileId: source)
                guard !Task.isCancelled else { return }
                songs = found.matches
                listing?.missing = found.missing
            }
            let entries = songs.compactMap { $0.entry(app.store) }
            guard !entries.isEmpty else {
                notify(InboxImageCopy.addAllNone, nil)
                showSongs()
                return
            }
            let session = PlaylistPickerSession(entries: entries, canCreate: PlaylistActions.shared.canCreate(app.store) || !app.store.isReal)
            listing?.session = session
            await session.load(app)
        }
    }

    private func endLists() {
        listingTask?.cancel()
        listing = nil
    }

    func addToPlaylist(_ key: String) {
        guard let session = listing?.session, listing?.written == nil, key != Self.newList else { return }
        // It holds the one song already: there is nothing to write.
        if !session.isOn(key) { session.toggle(key) }
        write(session, key)
    }

    func newPlaylist(_ name: String) {
        guard let session = listing?.session, listing?.written == nil, session.canCreate, let called = Self.said(name) else { return }
        session.stageCreate(called)
        listing?.new = called
        write(session, Self.newList)
    }

    /// Written at once (its notice has Undo); the row says so for a beat, and the songs are back.
    private func write(_ session: PlaylistPickerSession, _ key: String) {
        listingTask?.cancel()
        PlaylistActions.shared.commitPicker(session)
        listing?.written = key
        listed = true
        Task {
            try? await Task.sleep(for: .milliseconds(620))
            if listing?.written != nil { showSongs() }
            try? await Task.sleep(for: .seconds(2))
            listed = false
        }
    }

    /// Back to the songs.
    func showSongs() {
        looking?.cancel()
        endLists()
        words = nil
        picks = Picks()
        landed = nil
        backToList()
    }

    // MARK: The picture

    /// 清除结果: the words read and the songs found go (the picture stays); read again only when asked.
    func clearReading() {
        showSongs()
        if let id = here?.id { images.clear(id) }
    }

    func reread() {
        showSongs()
        if let id = here?.id { images.reread(id) }
    }

    /// The pictures that weren't read (any more) are.
    func readUnread() { pictures.shown.filter { $0.reading == .notRead }.forEach { images.reread($0.id) } }

    func lookAgain() {
        if pictures.shown.contains(where: { $0.reading == .unreached }) { images.recheck(entryId) }
        if let source = sourceId { Task { await images.lookIn(entryId, profileId: source) } }
    }

    /// One more try at the account in use, as Home's Reconnect does; its own page opens when that didn't fix it.
    func reconnect() {
        Task {
            _ = await app.profiles.retryActive()
            if !needsReconnect() { lookAgain() } else if let id = coordinator.activeId() { openSettings(.account(id)) }
        }
    }

    func addAccount() { openSettings(nil) }

    private func openSettings(_ destination: SettingsDestination?) {
        leave = true
        app.openSettings(destination)
    }

    /// The words read on the picture in view.
    var textHere: String? { here?.text.flatMap(Self.said) }

    func copy(_ text: String) {
        UIPasteboard.general.string = text
        notify(InboxImageCopy.copied, nil)
    }

    /// 归档: the page goes, and the picture leaves from its place on the wall (with Undo there).
    func archive() {
        leave = true
        onArchive()
    }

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
