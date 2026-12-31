import Foundation

/*
 * The pictures of one Inbox entry and the one list their songs make (YOI-226, Android InboxPictures.kt and ItemEdits.kt:
 * several screenshots of one thing are one entry). Each picture is read by itself and keeps what was found on it; the
 * list is made out of those, never kept, so a picture that comes or goes takes nothing apart. What the listener does to
 * a song of the list is done to every copy of it.
 */

/// An entry's pictures in their order: the [shown] ones, and in [rows] also those just taken out, till their Undo is over.
struct InboxPictures: Hashable, Sendable {
    let rows: [InboxImage]
    let shown: [InboxImage]
    /// The songs of all of them, each once.
    let songs: [ItemSong]

    init(_ rows: [InboxImage]) {
        self.rows = rows.sorted { ($0.position, $0.id) < ($1.position, $1.id) }
        shown = self.rows.filter { $0.takenOutAt == nil }
        songs = Self.itemSongs(self.rows)
    }

    subscript(_ picture: String) -> InboxImage? { rows.first { $0.id == picture } }

    func song(_ key: String) -> ItemSong? { songs.first { $0.key == key } ?? songs.first { $0.isKnownAs(key) } }

    /// What the pictures [song] is named on say.
    func text(of song: ItemSong) -> String {
        let on = Set(song.copies.map(\.picture))
        return shown.filter { on.contains($0.id) }.compactMap(\.text).joined(separator: "\n")
    }

    var found: [ImageSong] { songs.map(\.song).filter(\.found) }
    var review: [ImageSong] { songs.map(\.song).filter { $0.state == .review && $0.mediaId != nil } }

    /// Where reading them got, as the piece says it: at work while one is, and as far as the furthest behind.
    var reading: InboxImageReading {
        let all = shown.map(\.reading)
        return [InboxImageReading.working, .unreached, .done, .notRead].first(where: all.contains) ?? .noText
    }

    /// The text of one went to the AI service set up in Settings.
    var textSent: Bool { shown.contains(where: \.textSent) }
}

/// [song] as the picture [picture] keeps it. [shown]: that picture is there; one just taken out names nothing any more.
struct SongCopy: Hashable, Sendable {
    var picture: String
    var song: ImageSong
    var shown = true
}

/// One song of an entry's list, and its [copies]: a picture that names it, or that it was put on the list from, has one.
struct ItemSong: Hashable, Sendable, Identifiable {
    var song: ImageSong
    var copies: [SongCopy]

    var key: String { song.key }
    var id: String { song.key }

    func isKnownAs(_ key: String) -> Bool { self.key == key || copies.contains { $0.song.key == key } }

    /// Where the picture [id] names it.
    func places(on id: String) -> [ImagePlace] {
        copies.filter { $0.shown && $0.picture == id }.flatMap { copy in
            [ImagePlace(title: copy.song.candidateTitle, artist: copy.song.candidateArtist, lines: copy.song.lines, spans: copy.song.spans)]
                + copy.song.also
        }
    }
}

extension InboxPictures {
    /// First the songs the listener put there, the newest on top; then the ones read, in the order of the pictures and of
    /// the lines in them. The same song on two pictures is one row, where it is named first. A picture just taken out has
    /// none left but the listener's own.
    private static func itemSongs(_ rows: [InboxImage]) -> [ItemSong] {
        struct Placed { var at: Int; var copy: SongCopy }
        let copies = rows.flatMap { row in
            let shown = row.takenOutAt == nil
            return row.songs.filter { !$0.dismissed && (shown || $0.byHand) }.map { SongCopy(picture: row.id, song: $0, shown: shown) }
        }.enumerated().map { Placed(at: $0.offset, copy: $0.element) }
        var groups: [[Placed]] = []
        func turn(_ s: ImageSong) -> Int { s.added ? 0 : s.found ? 1 : 2 }
        // The listener's own first, then the found ones, so that a likely one finds its row wherever it stands.
        for one in copies.sorted(by: { (turn($0.copy.song), $0.at) < (turn($1.copy.song), $1.at) }) {
            let row = groups.firstIndex { own in
                own.allSatisfy { $0.copy.picture != one.copy.picture } && own.contains { $0.copy.song.isOneWith(one.copy.song) }
            }
            if let row { groups[row].append(one) } else { groups.append([one]) }
        }
        let sorted = groups.map { own in
            own.sorted { a, b in
                (a.copy.song.added ? 0 : 1, a.copy.shown ? 0 : 1, a.at) < (b.copy.song.added ? 0 : 1, b.copy.shown ? 0 : 1, b.at)
            }
        }
        func order(_ own: [Placed]) -> (Int, Int64, Int) {
            let first = own[0].copy.song
            return (first.added ? 0 : 1, first.added ? -(first.addedAt ?? 0) : 0, own.map(\.at).min() ?? 0)
        }
        var taken = Set<String>()
        return sorted.sorted { order($0) < order($1) }.map { own in
            var song = own.map(\.copy.song).asOne()
            // Two songs read by the same words: each has a name of its own in the list.
            if !taken.insert(song.key).inserted {
                song.key = "\(song.key)@\(own[0].copy.picture)"
                taken.insert(song.key)
            }
            return ItemSong(song: song, copies: own.map(\.copy))
        }
    }
}

private extension ImageSong {
    /// Whether [other], on another picture, is this song: by the same words, unless they turned out to be two; or by what
    /// was found.
    func isOneWith(_ other: ImageSong) -> Bool {
        if key == other.key {
            let theirs = other.answers
            return !answers.contains { id, own in own.found && theirs[id].map { $0.found && $0.mediaId != own.mediaId } == true }
        }
        if added { return alsoNamed(other.candidateTitle, other.candidateArtist) || reads(other.query) || oneSongAs(other) && other.found }
        if other.added { return false }
        return found && isReadAs(other)
    }
}

private extension [ImageSong] {
    /// The first of these copies, with the best there is from every one of them.
    func asOne() -> ImageSong {
        let first = self[0]
        guard count > 1 else { return first }
        let at = firstIndex { $0.answers.values.contains(where: \.fixed) } ?? 0
        let lead = self[at]
        let known = lead.answers
        var told: [String: ImageMatch] = [:]
        for (i, own) in enumerated() where i != at && lead.isStill(own) {
            for (id, answer) in own.answers where Self.rank(answer) < ((told[id] ?? known[id]).map(Self.rank) ?? .max) { told[id] = answer }
        }
        return first.like(lead.withAnswers(told))
    }

    static func rank(_ answer: ImageMatch) -> Int {
        answer.fixed ? 0 : answer.saved ? 1 : answer.found ? 2 : answer.mediaId != nil ? 3 : 4
    }
}

extension ImageSong {
    /// This copy with what [other] is in every account; its words and where they stand are its own.
    func like(_ other: ImageSong) -> ImageSong {
        var s = other
        s.key = key
        s.candidateTitle = candidateTitle
        s.candidateArtist = candidateArtist
        s.lines = lines
        s.added = added
        s.words = words
        s.spans = spans
        s.wordsPerLine = wordsPerLine
        s.also = also
        s.addedAt = addedAt
        s.from = from
        s.swappable = swappable
        s.link = link
        return s
    }

    /// A song just read off a picture, as the entry has it on its other pictures ([others]): put right or kept there, it is
    /// that here too, and torn off there it stays away.
    func asOn(_ others: [ImageSong]) -> ImageSong {
        if touched || dismissed { return self }
        let same = others.filter { $0.key == key || $0.found && $0.isReadAs(self) }
        guard !same.isEmpty else { return self }
        if same.allSatisfy(\.dismissed) {
            var gone = self
            gone.dismissed = true
            return gone
        }
        return same.first { !$0.dismissed && $0.key == key && $0.touched }.map(like) ?? self
    }
}

extension InboxImage {
    /// A new row of a picture that was read before, in another entry ([read]): what it says, and the songs found there.
    func readAs(_ read: InboxImage?) -> InboxImage {
        guard let read, readAt == nil else { return self }
        var row = self
        row.textState = read.textState
        row.text = read.text
        row.lines = read.lines
        row.readAt = read.readAt
        row.songsState = read.songsState
        row.songs = read.songs.filter { !$0.byHand && !$0.dismissed }
        row.checkedAt = read.checkedAt
        row.namesBy = read.namesBy
        row.names = read.names
        row.textSentToCloud = read.textSentToCloud
        return row
    }
}

// MARK: - What is done to the list

/// The songs of the pictures that change, by picture. A song on several pictures changes on all of them.
typealias SongEdits = [String: [ImageSong]]

/// A song torn off, as it was: what brings it back.
struct TornOff: Hashable, Sendable {
    fileprivate var copies: [SongCopy]
    init(_ row: ItemSong) { copies = row.copies }
}

extension InboxPictures {
    func edited(_ on: some Collection<String>, _ change: (InboxImage) -> [ImageSong]) -> SongEdits {
        Dictionary(rows.filter { on.contains($0.id) }.map { ($0.id, change($0)) }, uniquingKeysWith: { a, _ in a })
    }

    /// [row] as [now]: every copy of it, its own words and places kept.
    func changed(_ row: ItemSong, _ now: ImageSong) -> SongEdits {
        let keys = Dictionary(row.copies.map { ($0.picture, $0.song.key) }, uniquingKeysWith: { a, _ in a })
        return edited(keys.keys) { picture in picture.songs.map { $0.key == keys[picture.id] ? $0.like(now) : $0 } }
    }

    /// [song] on top of the list, from the words on each picture of [on] (typed ones stand on none: any picture will do).
    /// The same words thrown out before are wanted after all.
    func put(_ song: ImageSong, on: [String: [ImageSpan]]) -> SongEdits {
        edited(on.keys) { picture in
            var own = song
            own.spans = on[picture.id] ?? []
            own.lines = own.spans.lines
            return [own] + picture.songs.filter { $0.key != song.key }
        }
    }

    /// [torn] brought back. A picture may have been read again since, or its reading cleared, and what was torn off isn't
    /// kept then: a song the listener had a hand in comes back all the same, in the lines as they are now.
    func putBack(_ torn: TornOff) -> SongEdits {
        let was = Dictionary(torn.copies.map { ($0.picture, $0.song) }, uniquingKeysWith: { a, _ in a })
        return edited(was.keys) { picture in
            guard var song = was[picture.id] else { return picture.songs }
            var songs = picture.songs
            if let at = songs.firstIndex(where: { $0.key == song.key }) {
                songs[at].dismissed = false
            } else if song.added {
                songs.insert(song.readAgain(picture.lines), at: 0)
            } else if song.byHand || song.touched {
                song.also = []
                songs.append(song)
            }
            return songs.takenIn()
        }
    }

    /// [row], put on the list just now, is [there], which is on it: that one is left alone, named also where [row]'s words
    /// stand.
    func joined(_ row: ItemSong, _ there: ItemSong) -> SongEdits {
        edited(row.copies.map(\.picture)) { picture in
            guard let own = row.copies.first(where: { $0.picture == picture.id })?.song else { return picture.songs }
            var rest = picture.songs.filter { $0.key != own.key }
            if let twin = there.copies.first(where: { $0.picture == picture.id })?.song.key {
                rest = rest.map { $0.key == twin ? $0.alsoAt(own) : $0 }
            } else if !own.lines.isEmpty {
                var song = there.copies[0].song
                song.lines = own.lines
                song.spans = own.spans
                song.also = []
                rest.append(song)
            }
            return rest
        }
    }

    /// The listener's own songs of [gone], a picture that goes for good, on one that stays: they stand on no words any more.
    /// One torn off there is no longer.
    func handedOn(_ gone: InboxImage) -> SongEdits {
        guard let heir = shown.first(where: { $0.id != gone.id }) else { return [:] }
        let staying = Set(rows.filter { $0.id != gone.id }.flatMap(\.songs).filter { !$0.dismissed }.map(\.key))
        let own = gone.songs.filter { $0.byHand && !$0.dismissed && !staying.contains($0.key) }.map { song in
            var s = song
            s.lines = []
            s.spans = []
            s.also = []
            return s
        }
        guard !own.isEmpty else { return [:] }
        let keys = Set(own.map(\.key))
        return [heir.id: own.filter(\.added) + heir.songs.filter { !keys.contains($0.key) } + own.filter { !$0.added }]
    }
}

// MARK: - The Inbox's file

/// Where an entry's pictures are in the Inbox's file, so that a build from before there were several (TestFlight 55 and
/// older: one picture an entry, looked up by the entry's id) reads the first of them there, and keeps the others with their
/// entry, though it shows only that one. What such a build doesn't know of a picture (its place, that it was taken out,
/// what other accounts have for its songs) is gone from a file it wrote again.
enum InboxPictureFile {
    static func written(_ images: [String: InboxImage]) -> [String: InboxImage] {
        var file: [String: InboxImage] = [:]
        for (entryId, rows) in Dictionary(grouping: images.values, by: \.entryId) {
            let pictures = InboxPictures.ordered(rows)
            for (i, image) in (pictures.filter { $0.takenOutAt == nil } + pictures.filter { $0.takenOutAt != nil }).enumerated() {
                file[i == 0 ? entryId : entryId + String(format: "+%03d", i)] = image
            }
        }
        return file
    }

    static func read(_ file: [String: InboxImage]) -> [String: InboxImage] {
        var images: [String: InboxImage] = [:]
        for (i, key) in file.keys.sorted().enumerated() {
            guard var image = file[key] else { continue }
            if image.id.isEmpty { image.id = key }
            if image.position < 0 { image.position = i }
            images[image.id] = image
        }
        return images
    }
}

extension InboxPictures {
    static func ordered(_ rows: [InboxImage]) -> [InboxImage] { rows.sorted { ($0.position, $0.id) < ($1.position, $1.id) } }
}
