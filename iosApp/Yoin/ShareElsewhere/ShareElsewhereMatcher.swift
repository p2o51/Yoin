import Foundation
import YoinShared

/// Rates and orders one service's candidates against the [ShareSubject] (docs/share-elsewhere.md; Android
/// `ShareElsewhereMatcher`, pinned by the golden share-elsewhere.json). Pure. It never picks: the best candidate leads
/// its tile and the listener taps what they mean.
///
/// Songs: the same ISRC is `.sameRecording`; otherwise the shared TrackMatcher's title / artist / length score, with a
/// version word that differs ("Live", "Instrumental", "Remix") or a length off by more than [durationNoteSec] making it
/// a `.variant`. A name written in another script ("YOASOBI" / "ヨアソビ") still counts when the title and length agree.
/// Albums: title and artist. Artists: the name.
enum ShareElsewhereMatcher {
    /// A length further than this from the subject's is called out next to the candidate's length.
    static let durationNoteSec = 5

    static func rank(_ subject: ShareSubject, _ candidates: [ShareCandidate]) -> [ShareCandidate] {
        let rated = candidates.map { rate(subject, $0) }.enumerated().sorted { l, r in
            let a = l.element, b = r.element
            // The same recording first; then anything of the subject's own version that resembles it at all, so
            // another version never leads a service while a same-version candidate is there.
            let sa = a.match == .sameRecording, sb = b.match == .sameRecording
            if sa != sb { return sa }
            let va = !a.otherVersion && a.score > 0, vb = !b.otherVersion && b.score > 0
            if va != vb { return va }
            if a.match != b.match { return a.match.rawValue < b.match.rawValue }
            if a.score != b.score { return a.score > b.score }
            return l.offset < r.offset
        }.map(\.element)
        var seen = Set<String>()
        return rated.filter { seen.insert($0.url).inserted }
    }

    static func rate(_ subject: ShareSubject, _ candidate: ShareCandidate) -> ShareCandidate {
        let (match, score): (ShareMatch, Double) = switch subject.kind {
        case .track: rateTrack(subject, candidate)
        case .album: rateAlbum(subject, candidate)
        case .artist: rateArtist(subject, candidate)
        }
        var rated = candidate
        rated.match = match
        rated.score = score
        rated.otherVersion = subject.kind != .artist && match != .sameRecording
            && versionTags(subject.title) != versionTags(candidate.title)
        return rated
    }

    /// The candidate's length is further from the subject's than [durationNoteSec] (both known).
    static func durationOff(_ subject: ShareSubject, _ candidate: ShareCandidate) -> Bool {
        guard subject.kind == .track, let g = gap(subject.durationSec, candidate.durationSec) else { return false }
        return g > durationNoteSec
    }

    private static var matcher: TrackMatcher { TrackMatcher.shared }

    private static func rateTrack(_ subject: ShareSubject, _ candidate: ShareCandidate) -> (ShareMatch, Double) {
        if let isrc = subject.isrc?.trimmingCharacters(in: .whitespacesAndNewlines), !isrc.isEmpty,
           let theirs = candidate.isrc?.trimmingCharacters(in: .whitespacesAndNewlines), !theirs.isEmpty,
           isrc.caseInsensitiveCompare(theirs) == .orderedSame {
            return (.sameRecording, isrcScore)
        }
        let source = track(coreTitle(subject.title), subject.artist, subject.album, subject.durationSec)
        let other = track(coreTitle(candidate.title), candidate.artist, candidate.album, candidate.durationSec)
        let sameVersion = versionTags(subject.title) == versionTags(candidate.title)
        let direct = matcher.score(source: source, candidate: other)
        let score = direct > 0 ? direct : crossScriptScore(subject, candidate)
        let g = gap(subject.durationSec, candidate.durationSec)
        if candidate.viaAggregate {
            // song.link paired it with the subject's own link: the same release, even without an ISRC to show.
            return (.likely, aggregateScore)
        }
        if score <= 0 { return (.other, 0) }
        if sameVersion && score >= matcher.MATCH_SCORE && (g == nil || g! <= durationNoteSec) { return (.likely, score) }
        if score >= matcher.AMBIGUOUS_SCORE || !sameVersion { return (.variant, score) }
        return (.other, score)
    }

    private static func rateAlbum(_ subject: ShareSubject, _ candidate: ShareCandidate) -> (ShareMatch, Double) {
        if candidate.viaAggregate { return (.likely, aggregateScore) }
        let title = matcher.titleSimilarity(a: coreTitle(subject.title), b: coreTitle(candidate.title))
        let blankArtist = subject.artist?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true
        let artist = blankArtist ? 0.6 : matcher.artistSimilarity(a: subject.artist, b: candidate.artist)
        let sameVersion = versionTags(subject.title) == versionTags(candidate.title)
        let cross = artist < artistFloor && crossScript(subject.artist, candidate.artist)
        let artistScore = cross ? crossScriptArtist : artist
        let score = title * 0.65 + artistScore * 0.35
        if title >= albumTitleFloor && artistScore >= artistFloor && sameVersion { return (.likely, score) }
        if title >= albumTitleFloor - 0.15 && artistScore >= artistFloor { return (.variant, score) }
        return (.other, score * 0.5)
    }

    private static func rateArtist(_ subject: ShareSubject, _ candidate: ShareCandidate) -> (ShareMatch, Double) {
        let score = matcher.artistSimilarity(a: subject.title, b: candidate.title)
        return score >= artistNameFloor ? (.likely, score) : (.other, score)
    }

    /// A title that agrees with a lead artist named in another script, with the length to back it.
    private static func crossScriptScore(_ subject: ShareSubject, _ candidate: ShareCandidate) -> Double {
        guard crossScript(subject.artist, candidate.artist) else { return 0 }
        guard matcher.titleSimilarity(a: coreTitle(subject.title), b: coreTitle(candidate.title)) >= crossScriptTitleFloor
        else { return 0 }
        guard let g = gap(subject.durationSec, candidate.durationSec) else { return crossScriptUnconfirmed }
        return g <= durationNoteSec ? crossScriptConfirmed : 0
    }

    /// The words that name another recording: the shared TrackMatcher's version tags plus the ones Chinese and
    /// Japanese catalogues use (伴奏, 现场, ライブ, カバー, THE FIRST TAKE…), lower case.
    static func versionTags(_ title: String?) -> Set<String> {
        let text = title ?? ""
        var tags = matcher.versionTags(title: text)
        for word in matches(extraVersion, in: text) { tags.insert(canonicalVersion(word)) }
        return tags
    }

    /// [title] without its bracketed asides and " - …" tail, what the title / artist / length score compares: a
    /// catalogue's translated title ("夜に駆ける (向夜晚奔去)") or a version word ("(伴奏)") is read apart, through
    /// [versionTags].
    static func coreTitle(_ title: String) -> String {
        var s = replace(bracketed, in: title, with: " ")
        s = replace(dashSuffix, in: s, with: "")
        s = replace(spaces, in: s, with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        return s.isEmpty ? title : s
    }

    private static func canonicalVersion(_ word: String) -> String {
        let lower = word.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        switch lower {
        case "伴奏", "纯音乐", "純音楽", "off vocal", "inst", "inst.": return "instrumental"
        case "现场", "現場", "ライブ": return "live"
        case "english ver", "english ver.", "english version": return "english version"
        case "翻唱", "カバー": return "cover"
        default: break
        }
        // "2014 Remastered" / "Remastered 2014" → "remaster 2014"; "2022 Mix" → "mix 2022".
        if yearEditionWhole.firstMatch(in: lower, range: NSRange(location: 0, length: (lower as NSString).length)) != nil,
           let year = matches(yearPattern, in: lower).first {
            return "\(lower.contains("remaster") ? "remaster" : "mix") \(year)"
        }
        return replace(spaces, in: lower, with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "remastered", with: "remaster")
    }

    /// One name has letters past Latin Extended-B (CJK, kana, Hangul, Cyrillic…) and the other has none (Kotlin's
    /// `Char.isLetter() && code > 0x24F`, read per UTF-16 unit as Android does).
    private static func crossScript(_ left: String?, _ right: String?) -> Bool {
        let a = left?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let b = right?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !a.isEmpty, !b.isEmpty else { return false }
        return nonLatin(a) != nonLatin(b)
    }

    private static func nonLatin(_ text: String) -> Bool {
        text.unicodeScalars.contains { s in
            guard s.value > maxLatin, s.value <= 0xFFFF else { return false }
            switch s.properties.generalCategory {
            case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter: return true
            default: return false
            }
        }
    }

    private static func gap(_ a: Int?, _ b: Int?) -> Int? {
        guard let l = a, l > 0, let r = b, r > 0 else { return nil }
        return abs(l - r)
    }

    private static func track(_ title: String, _ artist: String?, _ album: String?, _ duration: Int?) -> MatchTrack {
        MatchTrack(id: "share:candidate", title: title, artist: artist, album: album,
                   durationSec: duration.map { KotlinInt(int: Int32($0)) }, isrc: nil)
    }

    // MARK: Patterns (Android's, through ICU)

    private static func regex(_ pattern: String) -> NSRegularExpression {
        // swiftlint:disable:next force_try
        try! NSRegularExpression(pattern: pattern)
    }

    private static func matches(_ re: NSRegularExpression, in text: String) -> [String] {
        let ns = text as NSString
        return re.matches(in: text, range: NSRange(location: 0, length: ns.length)).map { ns.substring(with: $0.range) }
    }

    private static func replace(_ re: NSRegularExpression, in text: String, with template: String) -> String {
        re.stringByReplacingMatches(in: text, range: NSRange(location: 0, length: (text as NSString).length),
                                    withTemplate: template)
    }

    private static let isrcScore = 2.0
    private static let aggregateScore = 1.5
    private static let albumTitleFloor = 0.75
    private static let artistFloor = 0.5
    private static let artistNameFloor = 0.8
    private static let crossScriptArtist = 0.7
    private static let crossScriptTitleFloor = 0.9
    private static let crossScriptConfirmed = 0.86
    private static let crossScriptUnconfirmed = 0.7
    private static let maxLatin: UInt32 = 0x024F
    private static let bracketed = regex("[(\\[（【「『][^)\\]）】」』]*[)\\]）】」』]")
    private static let spaces = regex("\\s+")
    private static let yearPattern = regex("(19|20)\\d{2}")
    /// Kotlin's `matchEntire`: the whole word.
    private static let yearEditionWhole =
        regex("^(?:((19|20)\\d{2})\\s+(remaster(ed)?|mix)|(remaster(ed)?|mix)\\s+((19|20)\\d{2}))$")
    private static let dashSuffix = regex("\\s[-–—]\\s.+$")
    private static let extraVersion = regex(
        "(?i)(伴奏|纯音乐|純音楽|现场|現場|ライブ|翻唱|カバー|\\boff vocal\\b|\\binst\\.?(?=$|[\\s)）\\]])|\\bcover\\b|"
            + "\\b(19|20)\\d{2}\\s+(remaster(ed)?|mix)\\b|\\b(remaster(ed)?|mix)\\s+(19|20)\\d{2}\\b|\\bremaster(ed)?\\b|"
            + "\\btv (size|ver\\.?|version)\\b|\\bthe first take\\b|\\benglish ver(sion|\\.)?|(?<!original )\\bmix\\b)"
    )
}
