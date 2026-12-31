import Foundation

/*
 * A screenshot or photo kept in the Inbox (YOI-97; Android data/local/InboxImageRow.kt + data/inbox/image/ImageSongs.kt):
 * one or more per image entry (`InboxKind.image`; YOI-226). The picture itself is a copy in the app's own Inbox image folder
 * (`InboxImages.directory`); the text read off it on the device and the songs that text named and Yoin found are kept
 * beside the entry in the same book, so neither is worked out twice. Local to this device, like the rest of the
 * Inbox: nothing in cloud sync or the backup export reads it.
 */

/// One line read off a picture: where it sits in the kept copy's pixels, top-left origin.
struct InboxImageLine: Codable, Hashable, Sendable {
    var text: String
    var left: Int
    var top: Int
    var right: Int
    var bottom: Int
    /// How far the line leans, in degrees clockwise (a photo taken at an angle); nil: not known.
    var angle: Float? = nil
}

/// How far reading a picture got (Android InboxImageRow.TEXT_*).
enum InboxImageTextState: String, Codable, Sendable {
    /// Not read yet: the worker reads it.
    case pending
    case read
    /// Read, and there are no words in it.
    case none
    /// Couldn't read it (the copy is gone, Vision failed): tried again when its page opens or on 重新识别.
    case failed
    /// 清除识别结果: the listener took what was read away; read again only when asked.
    case cleared

    init(from decoder: any Decoder) throws {
        let raw = try decoder.singleValueContainer().decode(String.self)
        self = InboxImageTextState(rawValue: raw) ?? .pending
    }
}

/// Who picked the names out of a picture's text (Android NamesBy).
enum InboxNamesBy: String, Codable, Sendable {
    /// Apple Intelligence's on-device model.
    case device
    /// The AI service set up in Settings: the text read (never the picture) was sent to it.
    case cloud
    /// Yoin's own rules, on this device.
    case rules
}

/// A name read off a picture and what Yoin's search made of it (Android ImageSong). Every candidate keeps a state the
/// listener can see: found (a sticker on the wall), review (a likely song, not sure enough) and not found. The song
/// is the one in [profileId]'s account ([provider], [mediaId]); [artworkUrl] a public cover, [coverKey] a Subsonic cover
/// id only that account draws. [saved]: put in that library from here; [dismissed]: torn off; [fixed]: picked by
/// hand (换一首, 就是这首). What the other accounts have is in [matches].
///
/// [added]: put on the list by the listener out of the picture's [words] ([spans]: where they stand; [wordsPerLine]: how
/// many of them each of its lines gave), not a name the app read by itself: it outlives a new reading. [addedAt]: when,
/// the newest on top. [also]: where else on the picture it is named.
///
/// [from]: the text it came in with, copied in another app (`InboxCopied`); [swappable]: that text didn't say which of the
/// two names is the title. [link]: the link it came by.
struct ImageSong: Codable, Hashable, Sendable, Identifiable {
    enum State: String, Codable, Sendable {
        case found, review
        case notFound = "not_found"
        /// Picked out but not looked for yet: no account could be asked (Android ImageSong.UNLOOKED).
        case unlooked

        init(from decoder: any Decoder) throws {
            let raw = try decoder.singleValueContainer().decode(String.self)
            self = State(rawValue: raw) ?? .notFound
        }
    }

    var key: String
    var candidateTitle: String
    var candidateArtist: String? = nil
    var state: State
    var lines: [Int] = []
    var profileId: String? = nil
    var provider: String? = nil
    var mediaId: String? = nil
    var title: String? = nil
    var artist: String? = nil
    var album: String? = nil
    var artworkUrl: String? = nil
    var coverKey: String? = nil
    var durationSec: Int? = nil
    var saved = false
    var dismissed = false
    var fixed = false
    var matches: [String: ImageMatch] = [:]
    var added = false
    var words: String? = nil
    var spans: [ImageSpan] = []
    var wordsPerLine: [Int] = []
    var also: [ImagePlace] = []
    var addedAt: Int64? = nil
    var from: String? = nil
    var swappable = false
    var link: SongLink? = nil

    var id: String { key }
    var found: Bool { state == .found && mediaId != nil }
    /// What to search for it again (换一首): the words read.
    var query: String { words ?? [candidateTitle, candidateArtist].compactMap { $0 }.joined(separator: " ") }
    /// Not a name the app read off the picture: the listener put it there.
    var byHand: Bool { added || key.hasPrefix("hand:") }

    /// What 换一首 opens searching for: the song a search turned up for it, not the misread name that finds nothing.
    var fixQuery: String {
        guard mediaId != nil, let title else { return query }
        return [title, artist].compactMap { $0 }.joined(separator: " ")
    }

    /// What it is called before an account has it: its title and artist where they are known apart, else its words.
    var calledTitle: String { added && words == nil ? (candidateTitle.isEmpty ? link?.host ?? "" : candidateTitle) : query }
    var calledArtist: String? { added && words == nil ? candidateArtist : nil }

    private static let addedKey = "add:"
    private static let linkedKey = "link:"

    /// A song put together from [words]: all of them are its key, so one title by two artists is two songs.
    static func added(_ words: String, wordsPerLine: [Int] = [], spans: [ImageSpan] = []) -> ImageSong {
        let said = words.split(whereSeparator: \.isWhitespace).joined(separator: " ")
        var song = ImageSong(key: addedKey + ImageNames.fold(said), candidateTitle: said, state: .unlooked, lines: spans.lines)
        song.added = true
        song.words = said
        song.spans = spans
        song.wordsPerLine = wordsPerLine
        return song
    }

    /// A song of a copied text: its title and artist are known apart, unless the text gave the title alone.
    static func copied(_ title: String, _ artist: String?, swappable: Bool = false, from: String? = nil) -> ImageSong {
        var song = added([title, artist].compactMap { $0 }.joined(separator: " "))
        song.from = from
        guard let artist else { return song }
        song.candidateTitle = title
        song.candidateArtist = artist
        song.words = nil
        song.swappable = swappable
        return song
    }

    /// A song that came as a link: its service is asked what it is.
    static func linked(_ key: String, url: String) -> ImageSong {
        var song = ImageSong(key: linkedKey + key, candidateTitle: "", state: .unlooked)
        song.added = true
        song.link = SongLink(url: url)
        return song
    }

    init(key: String, candidateTitle: String, candidateArtist: String? = nil, state: State, lines: [Int] = [],
         profileId: String? = nil, provider: String? = nil, mediaId: String? = nil, title: String? = nil,
         artist: String? = nil, album: String? = nil, artworkUrl: String? = nil, coverKey: String? = nil,
         durationSec: Int? = nil, saved: Bool = false, dismissed: Bool = false, fixed: Bool = false) {
        self.key = key
        self.candidateTitle = candidateTitle
        self.candidateArtist = candidateArtist
        self.state = state
        self.lines = lines
        self.profileId = profileId
        self.provider = provider
        self.mediaId = mediaId
        self.title = title
        self.artist = artist
        self.album = album
        self.artworkUrl = artworkUrl
        self.coverKey = coverKey
        self.durationSec = durationSec
        self.saved = saved
        self.dismissed = dismissed
        self.fixed = fixed
    }

    /// Every key but the three it can't do without may be missing (a later build's, an earlier one's).
    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        key = try c.decode(String.self, forKey: .key)
        candidateTitle = try c.decode(String.self, forKey: .candidateTitle)
        candidateArtist = try c.decodeIfPresent(String.self, forKey: .candidateArtist)
        state = (try? c.decode(State.self, forKey: .state)) ?? .notFound
        lines = (try? c.decodeIfPresent([Int].self, forKey: .lines)) ?? []
        profileId = try c.decodeIfPresent(String.self, forKey: .profileId)
        provider = try c.decodeIfPresent(String.self, forKey: .provider)
        mediaId = try c.decodeIfPresent(String.self, forKey: .mediaId)
        title = try c.decodeIfPresent(String.self, forKey: .title)
        artist = try c.decodeIfPresent(String.self, forKey: .artist)
        album = try c.decodeIfPresent(String.self, forKey: .album)
        artworkUrl = try c.decodeIfPresent(String.self, forKey: .artworkUrl)
        coverKey = try c.decodeIfPresent(String.self, forKey: .coverKey)
        durationSec = try c.decodeIfPresent(Int.self, forKey: .durationSec)
        saved = (try? c.decodeIfPresent(Bool.self, forKey: .saved)) ?? false
        dismissed = (try? c.decodeIfPresent(Bool.self, forKey: .dismissed)) ?? false
        fixed = (try? c.decodeIfPresent(Bool.self, forKey: .fixed)) ?? false
        matches = (try? c.decodeIfPresent([String: ImageMatch].self, forKey: .matches)) ?? [:]
        // An older build keeps the key and the words, not that the listener put them there.
        added = (try? c.decodeIfPresent(Bool.self, forKey: .added)) ?? (key.hasPrefix(Self.addedKey) || key.hasPrefix(Self.linkedKey))
        // A copied text's song and a link's have a title and an artist, no words; an older build made some up for them.
        let named = candidateArtist != nil || key.hasPrefix(Self.linkedKey)
        words = added && named ? nil : (try? c.decodeIfPresent(String.self, forKey: .words)) ?? (added ? candidateTitle : nil)
        spans = (try? c.decodeIfPresent([ImageSpan].self, forKey: .spans)) ?? []
        wordsPerLine = (try? c.decodeIfPresent([Int].self, forKey: .wordsPerLine)) ?? []
        also = (try? c.decodeIfPresent([ImagePlace].self, forKey: .also)) ?? []
        addedAt = try? c.decodeIfPresent(Int64.self, forKey: .addedAt)
        from = try? c.decodeIfPresent(String.self, forKey: .from)
        swappable = (try? c.decodeIfPresent(Bool.self, forKey: .swappable)) ?? false
        link = try? c.decodeIfPresent(SongLink.self, forKey: .link)
    }
}

/// A picture kept in the Inbox, what was read off it and the songs found in it (Android InboxImageRow).
struct InboxImage: Codable, Hashable, Sendable, Identifiable {
    enum SongsState: String, Codable, Sendable {
        /// Read, its names not looked for yet.
        case pending
        case checked
        /// No account answered (offline, signed out, none at all): the names wait and are looked for again
        /// (Android InboxImageRow.SONGS_UNREACHED).
        case unreached

        init(from decoder: any Decoder) throws {
            let raw = try decoder.singleValueContainer().decode(String.self)
            self = SongsState(rawValue: raw) ?? .pending
        }
    }

    /// Its own: the entry's first picture goes by the entry's id, as the only one there was before (YOI-226).
    var id: String
    var entryId: String
    /// Its place among the entry's.
    var position = 0
    /// Taken out of its entry then, and kept until its Undo is over.
    var takenOutAt: Int64?
    /// The copy's name in `InboxImages.directory` (a name, not a path: the app's container moves between installs).
    var fileName: String
    var mimeType: String?
    var width: Int
    var height: Int
    var sizeBytes: Int64
    /// SHA-256 of the bytes taken in: the same picture again is one entry.
    var contentHash: String
    /// Looks like a screenshot (its name, its shape) rather than a photo.
    var screenshot: Bool
    /// The app it was shared from, as it names itself; nil when picked, pasted or not known (iOS doesn't say).
    var appName: String?
    var textState: InboxImageTextState = .pending
    /// What was read, line by line in reading order; nil until read.
    var text: String?
    var lines: [InboxImageLine] = []
    var readAt: Int64?
    var songsState: SongsState = .pending
    var songs: [ImageSong] = []
    /// The names picked out of the text, kept so looking again never asks the model again; nil: not picked out yet.
    var names: [InboxImageCandidate]?
    var checkedAt: Int64?
    var namesBy: InboxNamesBy?
    /// True once this picture's text was sent to a configured Cloud AI service (even if the call failed and fell back
    /// to rules), so the privacy line never claims the text stayed on-device.
    var textSentToCloud: Bool = false

    init(id: String? = nil, entryId: String, fileName: String, mimeType: String?, width: Int, height: Int, sizeBytes: Int64,
         contentHash: String, screenshot: Bool, appName: String?, textState: InboxImageTextState = .pending,
         text: String? = nil, lines: [InboxImageLine] = [], readAt: Int64? = nil, songsState: SongsState = .pending,
         songs: [ImageSong] = [], checkedAt: Int64? = nil, namesBy: InboxNamesBy? = nil,
         textSentToCloud: Bool = false) {
        self.id = id ?? entryId
        self.entryId = entryId
        self.fileName = fileName
        self.mimeType = mimeType
        self.width = width
        self.height = height
        self.sizeBytes = sizeBytes
        self.contentHash = contentHash
        self.screenshot = screenshot
        self.appName = appName
        self.textState = textState
        self.text = text
        self.lines = lines
        self.readAt = readAt
        self.songsState = songsState
        self.songs = songs
        self.checkedAt = checkedAt
        self.namesBy = namesBy
        self.textSentToCloud = textSentToCloud
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        entryId = try c.decode(String.self, forKey: .entryId)
        // A file an older build wrote says neither: [InboxPictureFile] tells them from the picture's key.
        id = (try? c.decodeIfPresent(String.self, forKey: .id)) ?? ""
        position = (try? c.decodeIfPresent(Int.self, forKey: .position)) ?? -1
        takenOutAt = try? c.decodeIfPresent(Int64.self, forKey: .takenOutAt)
        fileName = try c.decode(String.self, forKey: .fileName)
        mimeType = try c.decodeIfPresent(String.self, forKey: .mimeType)
        width = (try? c.decodeIfPresent(Int.self, forKey: .width)) ?? 0
        height = (try? c.decodeIfPresent(Int.self, forKey: .height)) ?? 0
        sizeBytes = (try? c.decodeIfPresent(Int64.self, forKey: .sizeBytes)) ?? 0
        contentHash = (try? c.decodeIfPresent(String.self, forKey: .contentHash)) ?? ""
        screenshot = (try? c.decodeIfPresent(Bool.self, forKey: .screenshot)) ?? false
        appName = try c.decodeIfPresent(String.self, forKey: .appName)
        textState = (try? c.decodeIfPresent(InboxImageTextState.self, forKey: .textState)) ?? .pending
        text = try c.decodeIfPresent(String.self, forKey: .text)
        lines = (try? c.decodeIfPresent([InboxImageLine].self, forKey: .lines)) ?? []
        readAt = try c.decodeIfPresent(Int64.self, forKey: .readAt)
        songsState = (try? c.decodeIfPresent(SongsState.self, forKey: .songsState)) ?? .pending
        songs = (try? c.decodeIfPresent([ImageSong].self, forKey: .songs)) ?? []
        names = try? c.decodeIfPresent([InboxImageCandidate].self, forKey: .names)
        checkedAt = try c.decodeIfPresent(Int64.self, forKey: .checkedAt)
        namesBy = try? c.decodeIfPresent(InboxNamesBy.self, forKey: .namesBy)
        textSentToCloud = (try? c.decodeIfPresent(Bool.self, forKey: .textSentToCloud)) ?? false
    }

    /// Height over width, as the page lays it out (1 when not known).
    var aspect: CGFloat { width > 0 && height > 0 ? CGFloat(height) / CGFloat(width) : 1 }

    /// The songs not torn off.
    var shownSongs: [ImageSong] { songs.filter { !$0.dismissed } }

    /// Where reading it got, as its piece and page say it.
    var reading: InboxImageReading {
        switch textState {
        case .pending: .working
        case .none: .noText
        case .failed, .cleared: .notRead
        case .read:
            switch songsState {
            case .pending: .working
            case .checked: .done
            case .unreached: .unreached
            }
        }
    }

    /// The text went to the AI service set up in Settings (including an in-flight or failed cloud call).
    var textSent: Bool { namesBy == .cloud || textSentToCloud }
}

/// Where reading a picture got (Android InboxImageReading).
enum InboxImageReading: Sendable, Equatable {
    /// Reading its words, or looking for the names in them.
    case working
    case noText
    case notRead
    /// The names picked out, not looked for yet.
    case unreached
    case done
}
