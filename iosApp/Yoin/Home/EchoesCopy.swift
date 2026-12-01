import Foundation
import YoinShared

/*
 * 回响 / Echoes as worded on Home (Android ui/echoes/EchoesCopy.kt): on the row, the label over the cover and the
 * two lines under it; on a big card, its eyebrow, title, byline, words and footer. Built from the day's picks;
 * the rules that chose, ordered and split them are :shared's (`YoinEchoes.home`).
 */

/// One of the day's things as Home shows it.
struct EchoCard: Hashable, Identifiable {
    enum Kind: Hashable { case writing, anniversary, listen }

    /// Stable across reloads.
    var key: String
    var kind: Kind
    /// One line for VoiceOver: "1 year ago · Review · 8.6", "Released today · Turns 2".
    var label: String
    /// Over the cover, like a release label: "Turns 2", "3 years ago".
    var band: String
    /// A note's or review's words; nil for the rest.
    var words: String?
    /// The song or the album.
    var title: String
    /// The row's line under the title: "Review · Weyes Blood", "Halsey · 2024", "12 plays that day".
    var subtitle: String
    /// A big card's line over the title: "A year ago today · you wrote".
    var eyebrow: String
    /// A big card's line under the title: the artist, then the album for a song ("Clairo · Charm").
    var byline: String
    /// A big card's footer: "Note · 2025".
    var footer: String
    /// A writing's score (merged into a note or review the same day, or a score on its own), 0–10.
    var score: Double?
    /// About a song (its note or score).
    var song: Bool
    /// `profileId|provider|songId` of a song's note or score: the album page brings that song into view.
    var songKey: String?
    /// `profileId|provider|albumId`, for the cover and the tap.
    var albumKey: String?
    var coverKey: String?
    /// The album's own name and artist (a song's card is titled by the song): a placeholder page before it loads.
    var albumName: String
    var artist: String

    var id: String { key }

    /// A writing (a note, a review, a score): it opens on the album's scrapbook page.
    var written: Bool { kind == .writing }

    /// The album, when it is in the account in use ([activeProfileId]); nil otherwise.
    func openable(_ activeProfileId: String?) -> MediaId? {
        guard let ref = EchoesInputs.ref(albumKey), ref.profileId == activeProfileId else { return nil }
        return MediaId(provider: ref.provider, rawId: ref.rawId)
    }

    /// The song a writing is about, as the album page's song id.
    var songId: MediaId? {
        EchoesInputs.ref(songKey).map { MediaId(provider: $0.provider, rawId: $0.rawId) }
    }
}

/// The whole day as worded for Home's 回响: the big cards and the row of the rest, as :shared split them.
struct EchoesCopy: Equatable {
    var day: EchoesDay
    var cards: [EchoCard]
    var row: [EchoCard]

    var isEmpty: Bool { cards.isEmpty && row.isEmpty }
    var all: [EchoCard] { cards + row }

    /// Today, as the title's date (Android echoes_title_date_pattern: "October 25", 「10 月 25 日」).
    var dateText: String {
        let t = day.today
        var c = DateComponents()
        c.year = Int(t.year); c.month = Int(t.month); c.day = Int(t.day)
        guard let date = Calendar(identifier: .gregorian).date(from: c) else { return "" }
        let f = DateFormatter()
        f.locale = Locale(identifier: Bundle.main.preferredLocalizations.first ?? "en")
        f.dateFormat = String(localized: "echoes.titleDate", defaultValue: "MMMM d")
        return f.string(from: date)
    }

    /// The layout Home takes with [fallbackCount] Rediscover picks to fall back on.
    func mode(fallbackCount: Int) -> EchoesHomeMode {
        YoinEchoes.shared.home(day: day, maxCards: YoinEchoes.shared.HOME_MAX_CARDS, fallbackCount: Int32(fallbackCount)).mode
    }

    static func of(_ day: EchoesDay) -> EchoesCopy {
        let home = YoinEchoes.shared.home(day: day, maxCards: YoinEchoes.shared.HOME_MAX_CARDS, fallbackCount: 0)
        return EchoesCopy(day: day, cards: home.cards.map(EchoesWords.card), row: home.row.map(EchoesWords.card))
    }

    static func == (a: EchoesCopy, b: EchoesCopy) -> Bool { a.cards == b.cards && a.row == b.row && a.day.isEqual(b.day) }
}

/// The words (Android EchoesWords; zh-Hans and en in Localizable).
enum EchoesWords {
    private static let sep = " · "

    static func ago(_ years: Int) -> String { String(localized: "\(years) years ago") }
    static func turns(_ years: Int) -> String { String(localized: "Turns \(years)") }

    static func score(_ v: Double) -> String { String(format: "%.1f", (v * 10).rounded() / 10) }

    static func card(_ pick: EchoPick) -> EchoCard {
        let years = Int(pick.years)
        if let w = pick.writing, pick.kind == .writing {
            let kind: String
            switch w.kind {
            case .review: kind = String(localized: "echoes.kind.review", defaultValue: "Review")
            case .albumnote, .songnote: kind = String(localized: "Note")
            default: kind = String(localized: "echoes.kind.rating", defaultValue: "Rated")
            }
            let song = w.kind == .songnote || w.kind == .trackrating
            let title = (song ? w.trackTitle?.nonBlank : nil) ?? w.albumName ?? ""
            let artist = w.artist?.nonBlank
            let album = song ? w.albumName?.nonBlank.flatMap { $0 == title ? nil : $0 } : nil
            let score = w.score.map { Double($0.floatValue) }
            return EchoCard(
                key: "w:\(w.id)", kind: .writing,
                label: [ago(years), kind, score.map(Self.score)].compactMap { $0 }.joined(separator: sep),
                band: ago(years),
                words: w.text?.trimmingCharacters(in: .whitespacesAndNewlines).nonBlank,
                title: title,
                subtitle: [kind, artist].compactMap { $0 }.joined(separator: sep),
                eyebrow: String(localized: "\(years) years ago today · you wrote"),
                byline: [artist, album].compactMap { $0 }.joined(separator: sep),
                footer: String(format: String(localized: "echoes.footer %@ %lld", defaultValue: "%1$@ · %2$lld"), kind, Int(w.date.year)),
                score: score, song: song, songKey: w.songKey, albumKey: w.albumKey, coverKey: w.coverKey,
                albumName: w.albumName ?? "", artist: w.artist ?? "")
        }
        if let a = pick.anniversary, pick.kind == .anniversary {
            // Kotlin `release` meets NSObject's `release()` in Swift: read through its ObjC getter.
            let r = a.value(forKey: "release_") as! EchoRelease
            let byline = [r.artist, String(Int(r.released.year))].filter { !$0.isEmpty }.joined(separator: sep)
            let released = String(localized: "Released today")
            return EchoCard(
                key: "a:\(r.albumKey)", kind: .anniversary,
                label: released + sep + turns(Int(a.years)), band: turns(Int(a.years)), words: nil,
                title: r.albumName, subtitle: byline, eyebrow: released, byline: byline, footer: turns(Int(a.years)),
                score: nil, song: false, songKey: nil, albumKey: r.albumKey, coverKey: r.coverKey,
                albumName: r.albumName, artist: r.artist)
        }
        let l = pick.listen!
        let plays = String(localized: "\(Int(l.plays)) plays that day")
        let listened = String(localized: "Played that day")
        return EchoCard(
            key: "l:\(l.date.year):\(l.albumKey)", kind: .listen,
            label: ago(years) + sep + listened, band: ago(years), words: nil,
            title: l.albumName, subtitle: plays, eyebrow: listened, byline: l.artist, footer: plays,
            score: nil, song: false, songKey: nil, albumKey: l.albumKey, coverKey: l.coverKey,
            albumName: l.albumName, artist: l.artist)
    }
}
