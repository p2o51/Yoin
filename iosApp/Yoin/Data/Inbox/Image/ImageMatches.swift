import Foundation
import YoinShared

/*
 * What each account has for a song of a picture (YOI-226; Android ImageMatches.kt): the page plays the songs from the
 * account the listener chooses, and each account has its own answer. An ImageSong's own fields hold one of them, the
 * best (what the wall shows); the others wait in its [matches].
 */

/// One account's answer: [state] as the song's, and the song it has. [saved], [fixed]: as there, for this one.
struct ImageMatch: Codable, Hashable, Sendable {
    var state: ImageSong.State
    var provider: String? = nil
    var mediaId: String? = nil
    var title: String? = nil
    var artist: String? = nil
    var album: String? = nil
    var artworkUrl: String? = nil
    var coverKey: String? = nil
    var durationSec: Int? = nil
    var saved = false
    var fixed = false

    var found: Bool { state == .found && mediaId != nil }

    static let none = ImageMatch(state: .notFound)

    init(state: ImageSong.State) { self.state = state }

    init(_ hit: ImageSearchHit, state: ImageSong.State, saved: Bool = false, fixed: Bool = false) {
        self.state = state
        provider = hit.provider
        mediaId = hit.mediaId
        title = hit.title
        artist = hit.artist
        album = hit.album
        artworkUrl = hit.artworkUrl
        coverKey = hit.coverKey
        durationSec = hit.durationSec
        self.saved = saved
        self.fixed = fixed
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        state = (try? c.decode(ImageSong.State.self, forKey: .state)) ?? .notFound
        provider = try? c.decodeIfPresent(String.self, forKey: .provider)
        mediaId = try? c.decodeIfPresent(String.self, forKey: .mediaId)
        title = try? c.decodeIfPresent(String.self, forKey: .title)
        artist = try? c.decodeIfPresent(String.self, forKey: .artist)
        album = try? c.decodeIfPresent(String.self, forKey: .album)
        artworkUrl = try? c.decodeIfPresent(String.self, forKey: .artworkUrl)
        coverKey = try? c.decodeIfPresent(String.self, forKey: .coverKey)
        durationSec = try? c.decodeIfPresent(Int.self, forKey: .durationSec)
        saved = (try? c.decodeIfPresent(Bool.self, forKey: .saved)) ?? false
        fixed = (try? c.decodeIfPresent(Bool.self, forKey: .fixed)) ?? false
    }

    fileprivate var rank: Int { found ? 0 : mediaId != nil ? 1 : 2 }
}

/// Words of the picture a song was put together from: [start] until [end] in [line], in UTF-16 units as `:shared` counts.
struct ImageSpan: Codable, Hashable, Sendable {
    var line: Int
    var start: Int
    var end: Int
}

extension [ImageSpan] {
    /// The lines they stand in, each once.
    var lines: [Int] { map(\.line).uniqued() }
}

/// Where the picture names a song: [title] by [artist] as read in [lines], or the words chosen there ([spans]).
struct ImagePlace: Codable, Hashable, Sendable {
    var title: String
    var artist: String? = nil
    var lines: [Int] = []
    var spans: [ImageSpan] = []
}

extension Array where Element: Hashable {
    func uniqued() -> [Element] {
        var seen = Set<Element>()
        return filter { seen.insert($0).inserted }
    }
}

/// `:shared`'s comparisons of names, callable from anywhere (pure functions over strings).
enum ImageNames {
    static func fold(_ text: String) -> String { YoinInboxPictures.shared.key(text: text) }
    static func letters(_ text: String) -> String { fold(text).filter { $0.isLetter || $0.isNumber } }
    static func title(_ a: String, _ b: String) -> Double { TrackMatcher.shared.titleSimilarity(a: a, b: b) }
    static func artist(_ a: String, _ b: String) -> Double { TrackMatcher.shared.artistSimilarity(a: a, b: b) }
    /// A title without what only names a release of it.
    static func release(_ title: String) -> String { TrackMatcher.shared.normalizeTitle(title: title) }
    static func versions(_ title: String) -> Set<String> { TrackMatcher.shared.versionTags(title: title) }
}

extension ImageSong {
    /// Every account's answer, by its id; an account that isn't here wasn't asked, or didn't answer.
    var answers: [String: ImageMatch] {
        guard let profileId else { return matches }
        return matches.merging([profileId: match]) { _, own in own }
    }

    private var match: ImageMatch {
        var m = ImageMatch(state: state)
        m.provider = provider
        m.mediaId = mediaId
        m.title = title
        m.artist = artist
        m.album = album
        m.artworkUrl = artworkUrl
        m.coverKey = coverKey
        m.durationSec = durationSec
        m.saved = saved
        m.fixed = fixed
        return m
    }

    /// This song as [profileId]'s account has it; `.unlooked` when that account hasn't answered.
    func inAccount(_ profileId: String) -> ImageSong {
        if self.profileId == profileId { return self }
        var song = with(profileId, matches[profileId] ?? ImageMatch(state: .unlooked))
        song.matches = answers.filter { $0.key != profileId }
        return song
    }

    private func with(_ profileId: String?, _ m: ImageMatch) -> ImageSong {
        var s = self
        s.state = m.state
        s.profileId = profileId
        s.provider = m.provider
        s.mediaId = m.mediaId
        s.title = m.title
        s.artist = m.artist
        s.album = m.album
        s.artworkUrl = m.artworkUrl
        s.coverKey = m.coverKey
        s.durationSec = m.durationSec
        s.saved = m.saved
        s.fixed = m.fixed
        return s
    }

    /// With [new] taken in: the song's own fields are the best of all there are (the one they were, among equals).
    func withAnswers(_ new: [String: ImageMatch]) -> ImageSong {
        let all = answers.merging(new) { _, n in n }
        guard let best = all.min(by: {
            ($0.value.rank, $0.key == profileId ? 0 : 1, $0.key) < ($1.value.rank, $1.key == profileId ? 0 : 1, $1.key)
        }) else { return self }
        // Nowhere: no account's in particular.
        if best.value.mediaId == nil {
            var none = with(nil, ImageMatch(state: best.value.state))
            none.matches = all
            return none
        }
        var song = with(best.key, best.value)
        song.matches = all.filter { $0.key != best.key }
        return song
    }

    func withAnswer(_ profileId: String, _ match: ImageMatch) -> ImageSong { withAnswers([profileId: match]) }

    /// Without the accounts that hadn't it for sure: they are asked again, by what it is called now.
    func foundOnly() -> ImageSong {
        let all = answers, found = all.filter(\.value.found)
        guard found.count != all.count || all.isEmpty && mediaId == nil && state != .unlooked else { return self }
        var bare = with(nil, ImageMatch(state: .unlooked))
        bare.matches = [:]
        return bare.withAnswers(found)
    }

    /// [hit] is the song, in its account (the listener picked it). What the other accounts found by themselves was for
    /// the name as it was read, so they are asked again, for this song; what was picked or kept there stays. Another
    /// song than before isn't in the library because the old one was.
    func corrected(_ hit: ImageSearchHit) -> ImageSong {
        let before = answers[hit.profileId]
        let same = before?.mediaId == hit.mediaId && before?.provider == hit.provider
        let others = same ? answers : answers.filter { $0.key == hit.profileId || $0.value.fixed || $0.value.saved }
        var bare = with(nil, ImageMatch(state: .unlooked))
        bare.matches = others
        bare.dismissed = false
        return bare.withAnswer(hit.profileId, ImageMatch(hit, state: .found, saved: same && before?.saved == true, fixed: true))
    }

    /// The account's answer changed; as it was when that account has none.
    func changed(_ profileId: String, _ change: (inout ImageMatch) -> Void) -> ImageSong {
        guard var answer = answers[profileId] else { return self }
        change(&answer)
        return withAnswer(profileId, answer)
    }

    /// The listener had a hand in it: kept, picked or put right in some account.
    var touched: Bool { saved || fixed || matches.values.contains { $0.saved || $0.fixed } }

    /// Whether [words] name this song: the same ones it was added with or read by, or what was found for them.
    func reads(_ words: String) -> Bool {
        let asked = ImageNames.letters(words)
        guard !asked.isEmpty else { return false }
        let names: [(String?, String?)] = [(self.words, nil), (candidateTitle, candidateArtist)] + also.map { ($0.title, $0.artist) }
            + answers.values.map { ($0.title, $0.artist) }
        return names.contains { title, artist in
            let t = ImageNames.letters(title ?? ""), a = ImageNames.letters(artist ?? "")
            return !t.isEmpty && (asked == t || asked == t + a || asked == a + t)
        }
    }

    /// Added by hand, its words looked for again in [lines]: the picture was read anew, and its lines are others now.
    func readAgain(_ lines: [InboxImageLine]) -> ImageSong {
        let names = [words ?? candidateTitle, title, artist].compactMap { $0 }.map(ImageNames.letters).filter { $0.count > 1 }
        var song = self
        song.lines = lines.indices.filter { i in
            let line = ImageNames.letters(lines[i].text)
            return line.count > 1 && names.contains { $0.contains(line) || line.contains($0) }
        }
        song.spans = []
        song.also = []
        return song
    }

    /// What an account is asked for it: the words, or the song the listener said it is.
    var asked: [String] {
        [query] + answers.values.filter(\.fixed).map { "\($0.title ?? "")\n\($0.artist ?? "")" }.uniqued().sorted()
    }

    // MARK: One song, one row

    /// The picture names it where [other] is, too.
    func alsoAt(_ other: ImageSong) -> ImageSong {
        var song = self
        song.also = (also + [ImagePlace(title: other.candidateTitle, artist: other.candidateArtist, lines: other.lines, spans: other.spans)]
            + other.also).uniqued()
        return song
    }

    /// Whether [title] by [artist] is what it is called at another of its places.
    func alsoNamed(_ title: String, _ artist: String?) -> Bool {
        also.contains {
            ImageNames.fold($0.title) == ImageNames.fold(title) && ImageNames.fold($0.artist ?? "") == ImageNames.fold(artist ?? "")
        }
    }

    /// Whether [read], looked up by its name, is still the song the listener settled on.
    func isStill(_ read: ImageSong) -> Bool {
        let picked = answers.filter(\.value.fixed)
        return picked.isEmpty || picked.contains { id, it in
            read.answers[id].map { $0.mediaId == it.mediaId && $0.provider == it.provider } == true
        }
    }

    /// Whether [other], another name of the picture, is this found song.
    func isReadAs(_ other: ImageSong) -> Bool {
        guard oneSongAs(other) else { return false }
        // The same title by two artists, one of whom the account doesn't have: two songs.
        if let by = candidateArtist, let otherBy = other.candidateArtist, ImageNames.artist(by, otherBy) < 0.6 { return false }
        guard candidateTitle.filter(\.isNumber) == other.candidateTitle.filter(\.isNumber) else { return false }
        return other.found || ImageNames.title(candidateTitle, other.candidateTitle) >= 0.85
    }

    /// Both are one song in some account, and two in none. Another version of it (live, remastered) is another song.
    func oneSongAs(_ other: ImageSong) -> Bool {
        let theirs = other.answers
        let pairs = answers.compactMap { id, own in theirs[id].map { (own, $0) } }.filter { $0.0.found && $0.1.mediaId != nil }
        guard pairs.contains(where: { $0.0.mediaId == $0.1.mediaId }),
              !pairs.contains(where: { $0.1.found && $0.0.mediaId != $0.1.mediaId }) else { return false }
        return ImageNames.versions(words ?? candidateTitle) == ImageNames.versions(other.words ?? other.candidateTitle)
    }

    /// Whether [read], read off the picture by itself, was found as the song a copied text names here: another release of it
    /// will do (First Love, First Love (Remastered 2014)), as long as neither was written with a version.
    func isFoundAs(_ read: ImageSong) -> Bool {
        from != nil && candidateArtist != nil
            && read.answers.values.contains { $0.found && isSame(as: read, found: $0, title: candidateTitle, artist: candidateArtist) }
    }

    /// Whether [title] by [artist], what this song of a text is called or was found as, is what [read] was [found] as.
    func isSame(as read: ImageSong, found: ImageMatch, title: String?, artist: String?) -> Bool {
        guard let artist, let by = found.artist, !artist.allSatisfy(\.isWhitespace), !by.allSatisfy(\.isWhitespace) else { return false }
        let name = ImageNames.release(title ?? "")
        return !name.isEmpty && name == ImageNames.release(found.title ?? "") && ImageNames.artist(artist, by) >= Self.oneArtist
            && ImageNames.versions(query) == ImageNames.versions(read.query)
    }

    /// Two releases of a song: an artist as good as written the same.
    private static let oneArtist = 0.9
}

extension [ImageSong] {
    /// The names read, with one row for a song named twice: a found one takes in the others that are it.
    func oneRowEach() -> [ImageSong] {
        var rows: [ImageSong] = []
        // The found ones first, so a likely one finds its row wherever it stands; then the picture's order again.
        for song in filter(\.found) + filter({ !$0.found }) {
            if let at = rows.firstIndex(where: { $0.found && $0.isReadAs(song) }) { rows[at] = rows[at].alsoAt(song) } else { rows.append(song) }
        }
        let place = Dictionary(enumerated().map { ($0.element.key, $0.offset) }, uniquingKeysWith: { a, _ in a })
        return rows.sorted { (place[$0.key] ?? 0) < (place[$1.key] ?? 0) }
    }

    /// What the listener put on the list takes in the same song read off the picture by itself; it is never the one to go.
    func takenIn() -> [ImageSong] {
        var own = filter(\.added)
        guard !own.isEmpty else { return self }
        let rest = filter { !$0.added }.filter { read in
            if read.byHand || read.touched || read.dismissed { return true }
            guard let at = own.firstIndex(where: {
                $0.alsoNamed(read.candidateTitle, read.candidateArtist) || !$0.dismissed && ($0.reads(read.query) || $0.oneSongAs(read) && read.found || $0.isFoundAs(read))
            }) else { return true }
            let mine = own[at].alsoAt(read)
            let known = mine.answers
            own[at] = mine.isStill(read) ? mine.withAnswers(read.answers.filter { known[$0.key] == nil }) : mine
            return false
        }
        return own + rest
    }
}
