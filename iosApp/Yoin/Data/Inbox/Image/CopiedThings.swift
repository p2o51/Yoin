import Foundation
import YoinShared

/*
 * What was copied in another app and came back to an entry's pictures (YOI-243; Android CopiedThings.kt), as it is kept: a
 * text with how its lines were read, a link to something that is no song, and the link a song came by. How a text is read
 * is `:shared`'s `YoinCopiedTextReader` (docs/copied-text.md).
 */

/// A text as it was copied, and its lines as they are read now: by [rule], or put right by hand.
struct CopiedText: Codable, Hashable, Sendable {
    /// The shared `YoinTextSongRule`, kept by its name.
    enum Rule: String, Codable, CaseIterable, Sendable {
        case auto = "Auto", titleFirst = "TitleFirst", artistFirst = "ArtistFirst", wholeLine = "WholeLine"

        var shared: YoinTextSongRule {
            switch self {
            case .auto: .auto_
            case .titleFirst: .titlefirst
            case .artistFirst: .artistfirst
            case .wholeLine: .wholeline
            }
        }

        init(from decoder: any Decoder) throws {
            self = Rule(rawValue: try decoder.singleValueContainer().decode(String.self)) ?? .auto
        }
    }

    var text: String
    var rule = Rule.auto
    var lines: [CopiedLine] = []

    init(text: String, rule: Rule = .auto, lines: [CopiedLine]) {
        self.text = text
        self.rule = rule
        self.lines = lines
    }

    init(_ text: String, _ list: YoinTextSongList, rule: Rule = .auto) {
        self.init(text: text, rule: rule, lines: list.lines.map { CopiedLine($0.text, $0.song) })
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        text = try c.decode(String.self, forKey: .text)
        rule = (try? c.decodeIfPresent(Rule.self, forKey: .rule)) ?? .auto
        lines = (try? c.decodeIfPresent([CopiedLine].self, forKey: .lines)) ?? []
    }

    private static var reader: YoinCopiedTextReader { .shared }

    /// How many songs it gives.
    var picked: Int { lines.count(where: \.isSong) }

    /// The whole text read again by [rule]: what was put right by hand goes.
    func by(_ rule: Rule) -> CopiedText { CopiedText(text, Self.reader.split(text: text, rule: rule.shared), rule: rule) }

    /// Line [at] left out, or taken: one Yoin found no song in is its title then.
    func toggled(_ at: Int) -> CopiedText {
        changed(at) { line in
            if line.title != nil {
                var line = line
                line.picked.toggle()
                return line
            }
            return CopiedLine(line.text, Self.reader.line(line: line.text, rule: rule.shared)
                ?? Self.reader.line(line: line.text, rule: .wholeline)
                ?? YoinTextSong(title: line.text.trimmingCharacters(in: .whitespacesAndNewlines), artist: nil, line: line.text, ambiguous: false))
        }
    }

    /// Title and artist of line [at] turned round.
    func swapped(_ at: Int) -> CopiedText { changed(at) { $0.swapped() } }

    /// The same for every line that has both.
    func swapped() -> CopiedText { CopiedText(text: text, rule: rule, lines: lines.map { $0.swapped() }) }

    /// Line [at] and the one after it are one song.
    func joined(_ at: Int) -> CopiedText {
        guard lines.indices.contains(at), lines.indices.contains(at + 1) else { return self }
        let (first, second) = (lines[at].text, lines[at + 1].text)
        var all = lines
        all.replaceSubrange(at...(at + 1), with: [CopiedLine("\(first)\n\(second)", Self.reader.join(first: first, second: second, rule: rule.shared))])
        return CopiedText(text: text, rule: rule, lines: all)
    }

    /// Line [at] is two, the second from [from] on (UTF-16 units, as `:shared` counts).
    func cut(_ at: Int, from: Int) -> CopiedText {
        guard lines.indices.contains(at) else { return self }
        let line = lines[at].text
        let place = String.Index(utf16Offset: min(max(from, 0), line.utf16.count), in: line)
        // What stood between the two belongs to neither.
        let parts = [Self.trimmedEnd(line[..<place]), Self.trimmedStart(line[place...])].map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        guard !parts.contains(where: \.isEmpty) else { return self }
        var all = lines
        all.replaceSubrange(at...at, with: parts.map { CopiedLine($0, Self.reader.line(line: $0, rule: rule.shared)) })
        return CopiedText(text: text, rule: rule, lines: all)
    }

    private static func isBetween(_ c: Character) -> Bool { c.isWhitespace || "/／|｜-–—~·・,，、:：".contains(c) }

    private static func trimmedEnd(_ s: Substring) -> String {
        var s = s
        while let last = s.last, isBetween(last) { s.removeLast() }
        return String(s)
    }

    private static func trimmedStart(_ s: Substring) -> String { String(s.drop(while: isBetween)) }

    private func changed(_ at: Int, _ change: (CopiedLine) -> CopiedLine) -> CopiedText {
        guard lines.indices.contains(at) else { return self }
        var now = self
        now.lines[at] = change(lines[at])
        return now
    }

    /// Whether [other] is this text as it was copied; blanks around its lines don't tell two apart.
    func says(_ other: String) -> Bool { Self.plain(text) == Self.plain(other) }

    private static func plain(_ text: String) -> [String] {
        text.components(separatedBy: .newlines).map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
    }
}

/// One line of the text. [title] nil: Yoin found no song in it. [picked]: its song is on the list. [ambiguous]: nothing
/// said which of the two is the title, so both ways are looked for.
struct CopiedLine: Codable, Hashable, Sendable {
    var text: String
    var title: String?
    var artist: String?
    var picked: Bool
    var ambiguous: Bool

    init(text: String, title: String? = nil, artist: String? = nil, picked: Bool? = nil, ambiguous: Bool = false) {
        self.text = text
        self.title = title
        self.artist = artist
        self.picked = picked ?? (title != nil)
        self.ambiguous = ambiguous
    }

    init(_ text: String, _ song: YoinTextSong?) {
        self.init(text: text, title: song?.title, artist: song?.artist, ambiguous: song?.ambiguous == true)
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let title = try? c.decodeIfPresent(String.self, forKey: .title)
        self.init(text: try c.decode(String.self, forKey: .text), title: title,
                  artist: try? c.decodeIfPresent(String.self, forKey: .artist),
                  picked: try? c.decodeIfPresent(Bool.self, forKey: .picked),
                  ambiguous: (try? c.decodeIfPresent(Bool.self, forKey: .ambiguous)) ?? false)
    }

    var isSong: Bool { picked && title != nil }

    func swapped() -> CopiedLine {
        guard let title, let artist else { return self }
        return CopiedLine(text: text, title: artist, artist: title, picked: picked)
    }

    /// The key its song has on the list (`ImageSong.key`); nil: none.
    var songKey: String? { title.map { ImageSong.copied($0, artist).key } }
}

/// A link to an album, an artist, a playlist, or a page Yoin doesn't know. What it names is [read] from its service; until
/// then, or when it can't be, it goes by its [host].
struct CopiedLink: Codable, Hashable, Sendable {
    var url: String
    var host: String
    var title: String?
    var artist: String?
    var coverUrl: String?
    var read = false

    init(_ link: YoinCopiedLink) {
        url = link.url
        host = link.host
        read = link.music == nil
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        url = try c.decode(String.self, forKey: .url)
        host = (try? c.decodeIfPresent(String.self, forKey: .host)) ?? SongLink.host(of: url)
        title = try? c.decodeIfPresent(String.self, forKey: .title)
        artist = try? c.decodeIfPresent(String.self, forKey: .artist)
        coverUrl = try? c.decodeIfPresent(String.self, forKey: .coverUrl)
        read = (try? c.decodeIfPresent(Bool.self, forKey: .read)) ?? false
    }

    /// Nil: no link of a music service.
    var music: OpenInLink? { OpenInLink.parse(url) }
    var key: String { music?.key ?? url }
}

/// The link a song came by, and what its service says it is once that was [read].
struct SongLink: Codable, Hashable, Sendable {
    var url: String
    var read = false
    var title: String?
    var artist: String?
    var album: String?
    var coverUrl: String?
    var durationSec: Int?
    var isrc: String?

    init(url: String) { self.url = url }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        url = try c.decode(String.self, forKey: .url)
        read = (try? c.decodeIfPresent(Bool.self, forKey: .read)) ?? false
        title = try? c.decodeIfPresent(String.self, forKey: .title)
        artist = try? c.decodeIfPresent(String.self, forKey: .artist)
        album = try? c.decodeIfPresent(String.self, forKey: .album)
        coverUrl = try? c.decodeIfPresent(String.self, forKey: .coverUrl)
        durationSec = try? c.decodeIfPresent(Int.self, forKey: .durationSec)
        isrc = try? c.decodeIfPresent(String.self, forKey: .isrc)
    }

    var music: OpenInLink? { OpenInLink.parse(url) }
    var host: String { Self.host(of: url) }

    static func host(of url: String) -> String {
        let host = (url.components(separatedBy: "://").last ?? url).prefix { $0 != "/" && $0 != "?" }.lowercased()
        return host.hasPrefix("www.") ? String(host.dropFirst(4)) : host
    }

    /// An account on the link's own service has the very song.
    func answer(on provider: String) -> ImageMatch? {
        guard let music, !music.service.provider.isEmpty, music.service.provider == provider else { return nil }
        var match = ImageMatch(state: .found)
        match.provider = provider
        match.mediaId = music.id
        match.title = title
        match.artist = artist
        match.album = album
        match.artworkUrl = coverUrl
        match.durationSec = durationSec
        return match
    }
}

/// One thing that came back to [entryId]'s pictures: a text whose songs are on the list, or a link beside them.
struct InboxCopied: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var entryId: String
    var at: Int64
    var position = 0
    var text: CopiedText?
    var link: CopiedLink?

    /// The songs of this text on the list.
    var songs: [ImageSong] {
        text?.lines.filter(\.isSong).compactMap { line in
            line.title.map { ImageSong.copied($0, line.artist, swappable: line.ambiguous, from: id) }
        } ?? []
    }
}

// MARK: - The file

/// What came back to the pictures, in a file of its own beside the Inbox's (`copied.json`). A build from before it doesn't
/// know the file and leaves it alone, while it drops from `inbox.json` whatever it doesn't know: the songs' own part is
/// here too ([songs]), so that a newer build finds it again.
struct InboxCopiedFile: Codable, Hashable, Sendable {
    /// What a song of the list has from the text or the link it came by.
    struct Mark: Codable, Hashable, Sendable {
        var from: String?
        var swappable: Bool?
        var link: SongLink?
    }

    var things: [InboxCopied] = []
    /// By entry, then by the song's key.
    var songs: [String: [String: Mark]] = [:]

    var isEmpty: Bool { things.isEmpty && songs.isEmpty }

    static func url(beside inbox: URL) -> URL { inbox.deletingLastPathComponent().appendingPathComponent("copied.json") }

    init() {}

    init(_ book: InboxBook) {
        things = book.copied.values.sorted { $0.id < $1.id }
        for image in book.images.values {
            for song in image.songs where song.from != nil || song.link != nil {
                songs[image.entryId, default: [:]][song.key] = Mark(from: song.from, swappable: song.swappable ? true : nil, link: song.link)
            }
        }
    }

    /// One thing that can't be read loses only itself.
    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        things = c.each(InboxCopied.self, .things, decoder)
        songs = c.byIds(Mark.self, .songs, decoder)
    }

    /// [book] with all of it back in place; what belongs to an entry or a picture that has gone meanwhile stays away.
    func put(into book: inout InboxBook) {
        let withPictures = Set(book.images.values.map(\.entryId))
        for thing in things where withPictures.contains(thing.entryId) { book.copied[thing.id] = thing }
        for (id, image) in book.images {
            guard let marks = songs[image.entryId] else { continue }
            book.images[id]?.songs = image.songs.map { song in
                guard let mark = marks[song.key], song.from == nil, song.link == nil else { return song }
                var song = song
                // An older build may have looked for it by nothing but its key: that says nothing of the song.
                if let link = mark.link, !link.read { song = song.foundOnly() }
                song.from = mark.from
                song.swappable = mark.swappable == true
                song.link = mark.link
                return song
            }
        }
        for thing in things.sorted(by: { $0.at < $1.at }) where book.copied[thing.id] != nil { bringBack(thing, into: &book) }
    }

    /// This file is written before the Inbox's: when that was never written after it (Yoin stopped, a full disk), the text is
    /// there with none of its songs. They come back from its lines, to be looked for. A text whose songs all turned out to be
    /// others of the list has none marked as its own here, and nothing to bring back.
    private func bringBack(_ thing: InboxCopied, into book: inout InboxBook) {
        guard songs[thing.entryId]?.values.contains(where: { $0.from == thing.id }) == true else { return }
        let own = thing.songs, keys = Set(own.map(\.key)), rows = book.imageRows(thing.entryId)
        guard !rows.contains(where: { $0.songs.contains { $0.from == thing.id || keys.contains($0.key) } }) else { return }
        book.editSongs(InboxPictures(rows).arrived(from: thing.id, own, at: thing.at, on: nil).edits)
    }
}
