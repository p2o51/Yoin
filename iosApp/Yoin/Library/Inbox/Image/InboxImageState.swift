import CoreGraphics

/*
 * What an opened picture's page shows (YOI-226; Android InboxImageUiState.kt).
 */

/// What a song of the picture came to in the account looked at: every one shows, none is dropped quietly. `looking`: that
/// account is being asked now; `unlooked`: it couldn't be asked.
enum ImageSongState: Hashable, Sendable { case found, review, notFound, looking, unlooked }

/// One song of the picture: a name the app read, or words the listener chose (`words`, as they are written there), and the
/// song it is in the account looked at. `places`: where its words stand, on each picture that names it.
struct ImageSongUI: Hashable, Identifiable {
    var key: String
    var state: ImageSongState
    var words: String
    var title: String
    var artist: String?
    var palette: CoverPalette?
    var saved: Bool
    var places: [String: [ImagePlace]] = [:]
    var id: String { key }
    var found: Bool { state == .found }
    /// Not a song for sure: it hangs as a print under the list.
    var hangs: Bool { state == .review || state == .notFound }
}

/// Why songs couldn't be looked for: no account here, the one in use needs signing in again, no network, or no answer.
enum ImageLookupTrouble: Hashable { case noAccount, reconnect, offline, unreachable }

/// A song it may be, in the account looked at. `current`: it is the one now. `heard`: it is being listened to.
struct ImageHitUI: Hashable, Identifiable {
    var key: String
    var title: String
    var line: String
    var palette: CoverPalette
    var length: String?
    var current = false
    var heard = false
    var id: String { key }
}

/// The words of a picture that can be picked, and those that are.
struct ImagePicks: Hashable {
    var tiles: [ImageTile] = []
    var picked: Set<Int> = []
}

/// Words being chosen, on the pictures by their id; and what all that are picked make (`query`, which can be typed too): a
/// title may stand on one picture and its artist on the next. `target`: the song they are put right for, with what the
/// account turns up (`hits`); nil while songs are added.
struct ImageWordsUI: Hashable {
    var target: String?
    /// The picked ones are the song's own, none of them picked by hand yet: a word elsewhere takes their place.
    var given = false
    var letters = false
    var query = ""
    var running = false
    /// The account couldn't be asked.
    var unreached = false
    var hits: [ImageHitUI] = []
    var on: [String: ImagePicks] = [:]
}

/// A playlist the songs can go into; `on`: they are in it (or were just put there).
struct ImageListUI: Hashable, Identifiable {
    var key: String
    var name: String
    var palette: CoverPalette?
    var on = false
    var id: String { key }
}

/// The account's playlists, in the songs' place. `missing`: songs that account hasn't.
struct ImageListsUI: Hashable {
    var loading = true
    var failed = false
    var lists: [ImageListUI] = []
    var canCreate = true
    var missing = 0
}

/// An account to listen in, and how many of the picture's songs it has. `asking`: it is still being asked.
struct ImageSourceUI: Hashable, Identifiable {
    var account: InboxAccount
    var songs: Int
    var asking = false
    var id: String { account.id }
}

/// Something that happened to the song `key` (`words`: what it was asked for by), once (`n` tells one from the next); to
/// all of `keys` at the same time, when a text brought them.
struct ImageBeat: Hashable {
    var key: String
    var n: Int
    var words = ""
    var keys: [String]

    init(key: String, n: Int, words: String = "", keys: [String]? = nil) {
        self.key = key
        self.n = n
        self.words = words
        self.keys = keys ?? [key]
    }
}

/// What stands beside the songs: a text they came in, or a link to something that is no song. `other`: a page Yoin doesn't
/// know.
enum ImageCopiedKind: Hashable, Sendable { case text, album, artist, playlist, other }

/// Something copied in another app that is no song (YOI-243), by its row's `id`. A text has its number of `songs`; a link its
/// `name` (the host until it is read), `artist` and cover. `saveIn`: the account an album can go into the library of.
struct ImageCopiedUI: Hashable, Identifiable {
    var id: String
    var kind: ImageCopiedKind
    var name = ""
    var artist: String?
    var palette: CoverPalette?
    var songs = 0
    var url: String?
    var saveIn: String?

    var title: String { kind == .text ? InboxImageCopy.text : name }
    /// What it is, in a word or a number.
    var line: String {
        switch kind {
        case .text: InboxImageCopy.songs(songs)
        case .album: InboxCopy.albumKind
        case .artist: InboxCopy.artistKind
        case .playlist: InboxCopy.playlistKind
        case .other: InboxImageCopy.link
        }
    }
}

/// What the page is for now: its songs, choosing words for more, putting one right, or the playlists.
enum ImageMode: Hashable { case songs, words, fix, playlists }

/// One of the page's pictures, and what was read off it.
struct ImagePictureUI: Hashable, Identifiable {
    var image: InboxImage
    var id: String { image.id }
    var ratio: CGFloat { image.aspect }
    var lines: [InboxImageLine] { image.lines }
    var working: Bool { image.reading == .working }
    /// Nothing on it to pick.
    var wordless: Bool { image.lines.isEmpty && !working }
}

struct InboxImageScreenState: Hashable {
    /// Side by side in their order, and the one in view. None: the entry left the Inbox.
    var pictures: [ImagePictureUI] = []
    var at = 0
    /// How far they have got together.
    var reading = InboxImageReading.working
    /// The songs of all of them, each once.
    var songs: [ImageSongUI] = []
    /// The accounts, and the one the songs are looked at in.
    var sources: [ImageSourceUI] = []
    var source: String?
    /// The song of these that is in the player, playing or paused.
    var nowKey: String?
    var playing = false
    /// What the player has was started here: Listen pauses it and goes on.
    var fromHere = false
    var words: ImageWordsUI?
    var playlists: ImageListsUI?
    /// They have just gone into a playlist: the bar's key says so for a moment.
    var listed = false
    /// Something was copied in another app since: the system's Paste is on offer.
    var clip = false
    /// The texts and links that came back from another app, the newest first: they stand between the keys and the songs.
    var copied: [ImageCopiedUI] = []
    /// The song last put right: its row comes from where it was picked.
    var landed: String?
    /// What was last sent to the list, with ↓ or from another app: it falls into it.
    var dropped: ImageBeat?
    /// They were on it already: that one stirs.
    var nudged: ImageBeat?
    /// The songs put on it since words are chosen, still there: Done counts them.
    var added: Set<String> = []
    /// Songs that couldn't be looked for: why, for the way on.
    var trouble: ImageLookupTrouble?
    /// The account looked at takes songs into its playlists.
    var canAddAll = true

    var gone: Bool { pictures.isEmpty }
    /// The picture in view.
    var picture: ImagePictureUI? { pictures.indices.contains(at) ? pictures[at] : nil }
    var several: Bool { pictures.count > 1 }

    var mode: ImageMode {
        if let words { return words.target == nil ? .words : .fix }
        return playlists != nil ? .playlists : .songs
    }

    /// The text went to the AI service set up in Settings: the menu says so (reading on the device goes unsaid).
    var textSent: Bool { pictures.contains { $0.image.textSent } }
    /// Being read, or its names looked for: nothing to press yet.
    var busy: Bool { reading == .working }
    /// One of the pictures is still being read, and there are songs of the others to go on with.
    var more: Bool { !busy && pictures.contains(where: \.working) }
    /// The words read of one of them are gone, or never came.
    var unread: Bool { !busy && pictures.contains { $0.image.reading == .notRead } }
    /// The list: what is there for sure, and what is still to be known.
    var list: [ImageSongUI] { songs.filter { !$0.hangs } }
    /// The prints under it: not sure, or not there.
    var hanging: [ImageSongUI] { songs.filter(\.hangs) }
    var found: [ImageSongUI] { songs.filter(\.found) }
    var anyFound: Bool { songs.contains(where: \.found) }
    /// Every song found for sure is in the library.
    var allSaved: Bool { anyFound && found.allSatisfy(\.saved) }
    var account: InboxAccount? { sources.first { $0.id == source }?.account }

    /// The words that can be picked in the picture in view.
    var here: ImagePicks { picture.flatMap { words?.on[$0.id] } ?? ImagePicks() }
}

/// The bar's keys. The first is what is wanted most here, and the widest.
enum ImageKey: Hashable { case play, source, saveAll, toPlaylist, done }

/// The keys under the picture.
enum ImageTool: Hashable { case words, lens }

extension InboxImageScreenState {
    /// What the bar offers: listen, in which account, keep, into a playlist. While words are chosen, Done alone; while one
    /// song is put right, nothing. With no song found there is nothing to listen to, only another account to look in.
    var keys: [ImageKey] {
        if gone { return [] }
        if mode == .words { return [.done] }
        if mode != .songs || busy { return [] }
        var keys: [ImageKey] = anyFound ? [.play] : []
        if sources.count > 1, !songs.isEmpty { keys.append(.source) }
        if anyFound { keys += canAddAll ? [.saveAll, .toPlaylist] : [.saveAll] }
        return keys
    }

    /// Which of the two is filled: only while there is nothing to listen to, and one filled key is enough. Words, where
    /// there are any; else Lens is the likelier way.
    var leadingTool: ImageTool? {
        if mode != .songs || anyFound { return nil }
        return picture?.wordless == true ? .lens : .words
    }

    /// How far pictures got together, on their page: at work only while there is nothing to go on with.
    static func reading(_ each: [InboxImageReading], songs: Bool) -> InboxImageReading {
        if each.contains(.working), !songs || each.allSatisfy({ $0 == .working }) { return .working }
        return [InboxImageReading.unreached, .done, .notRead].first(where: each.contains) ?? .noText
    }
}

/// What lies under the picture's keys: its songs, what a song may be, or the playlists.
enum ImageRow: Hashable, Identifiable {
    case song(ImageSongUI, now: Bool, playing: Bool)
    /// What was copied in another app, on offer.
    case clip
    /// Songs couldn't be looked for: why, and the way on.
    case trouble(ImageLookupTrouble)
    /// The words read went: the way to read them again.
    case unread
    case hit(ImageHitUI)
    case list(ImageListUI)
    /// A line of words alone.
    case said(String)
    case seeking

    var id: String {
        switch self {
        case .song(let song, _, _): Self.song(song.key)
        case .clip: "clip"
        case .trouble: "trouble"
        case .unread: "unread"
        case .hit(let hit): "hit:" + hit.key
        case .list(let list): "list:" + list.key
        case .said: "said"
        case .seeking: "seeking"
        }
    }

    static func song(_ key: String) -> String { "song:" + key }

    static func of(_ state: InboxImageScreenState) -> [ImageRow] {
        switch state.mode {
        case .songs, .words:
            var rows = state.clip ? [ImageRow.clip] : []
            rows += state.list.map { .song($0, now: $0.key == state.nowKey, playing: $0.key == state.nowKey && state.playing) }
            guard !state.busy else { return rows }
            if let trouble = state.trouble { rows.append(.trouble(trouble)) }
            if state.unread { rows.append(.unread) }
            // One of several still being read: more may come.
            if state.more { rows.append(.seeking) }
            return rows
        case .fix:
            guard let words = state.words else { return [] }
            let hits = words.hits.map(ImageRow.hit)
            let others = words.hits.contains { !$0.current }
            if words.running, !others { return hits + [.seeking] }
            if words.unreached { return hits + [.trouble(state.trouble ?? .unreachable)] }
            if !words.query.allSatisfy(\.isWhitespace), !others { return hits + [.said(InboxImageCopy.notFound)] }
            return hits
        case .playlists:
            guard let lists = state.playlists else { return [] }
            if lists.failed { return [.said(String(localized: "Couldn't load playlists"))] }
            if lists.loading { return [.seeking] }
            return (lists.missing > 0 ? [.said(InboxImageCopy.leftOut(lists.missing))] : []) + lists.lists.map(ImageRow.list)
        }
    }
}
