import Foundation
import os

/// The album's own pages on RYM, AOTY, Discogs, AllMusic and Wikipedia, as far as they were found (Android
/// `ElsewhereLinks.kt`; owner, 2026-12-16: the "What others say" page ends in one Split Button that opens
/// them; nothing of what those places say is shown in Yoin). Nil where no page was found: the button opens a
/// search there instead.
struct ElsewhereLinks: Equatable, Sendable {
    var rym: String?
    var aoty: String?
    var discogs: String?
    var allMusic: String?
    /// Wikipedia articles by language ("en", "zh").
    var wikipedia: [String: String] = [:]

    static let none = ElsewhereLinks()
}

/// The places the page's Split Button opens, in its menu's order (Android `ElsewhereSite`). The raw value
/// is what the device keeps for the button's lead.
enum ElsewhereSite: String, CaseIterable, Sendable {
    case rym, aoty, discogs, allmusic, wikipedia

    /// The lead until the reader picks another: RYM.
    static let lead: ElsewhereSite = .rym

    /// A kept value, or RYM for nothing kept or a value this version doesn't know.
    static func from(_ raw: String?) -> ElsewhereSite { raw.flatMap(ElsewhereSite.init(rawValue:)) ?? lead }

    /// The site's own name, the same in every language.
    var name: String {
        switch self {
        case .rym: "RYM"
        case .aoty: "AOTY"
        case .discogs: "Discogs"
        case .allmusic: "AllMusic"
        case .wikipedia: "Wikipedia"
        }
    }
}

/// What each site opens: the album's page when it is known, else a search for it.
struct ElsewhereTargets: Equatable, Sendable {
    var rym: String
    var aoty: String
    var discogs: String
    var allMusic: String
    var wikipedia: String

    func url(_ site: ElsewhereSite) -> String {
        switch site {
        case .rym: rym
        case .aoty: aoty
        case .discogs: discogs
        case .allmusic: allMusic
        case .wikipedia: wikipedia
        }
    }
}

/// What a MusicBrainz release group links to, from its url-rels.
struct ReleaseGroupRelations: Equatable, Sendable {
    var rym: String? = nil
    var aoty: String? = nil
    var discogs: String?
    var allMusic: String?
    /// `Q202996`.
    var wikidataId: String?
    /// Wikipedia articles MusicBrainz links straight to, by language (older entries have them).
    var wikipedia: [String: String]
}

/// Android `ElsewhereLinksParsing`, line for line.
enum ElsewhereLinksParsing {
    /// The Wikipedias the button may open: the UI's languages.
    static let wikis = ["zh", "en"]
    private static let fallbackWiki = "en"

    /// The Wikipedia the button opens: Chinese for a Chinese UI ("zh-Hans"), English otherwise.
    static func wikiLanguage(_ localization: String?) -> String {
        (localization ?? "").lowercased().hasPrefix("zh") ? "zh" : "en"
    }

    /// Each link: the page found ([links]; for Discogs NeoDB's link next), else the search. A Chinese reader
    /// with only an English article gets the article, not a Chinese search.
    static func targets(_ links: ElsewhereLinks, neoDBDiscogs: String?, albumName: String, artist: String?,
                        wikiLanguage: String) -> ElsewhereTargets {
        ElsewhereTargets(
            rym: links.rym ?? NeoDBVoicesParsing.rymSearchUrl(albumName: albumName, artist: artist),
            aoty: links.aoty ?? NeoDBVoicesParsing.aotySearchUrl(albumName: albumName, artist: artist),
            discogs: links.discogs ?? neoDBDiscogs.flatMap { isDiscogsPage($0) ? $0 : nil }
                ?? discogsSearchUrl(albumName: albumName, artist: artist),
            allMusic: links.allMusic ?? allMusicSearchUrl(albumName: albumName, artist: artist),
            wikipedia: links.wikipedia[wikiLanguage] ?? links.wikipedia[fallbackWiki]
                ?? wikipediaSearchUrl(language: wikiLanguage, albumName: albumName, artist: artist))
    }

    static func discogsSearchUrl(albumName: String, artist: String?) -> String {
        "https://www.discogs.com/search/?q=" + NeoDBAPI.formEncode(query(albumName, artist)) + "&type=master"
    }

    static func allMusicSearchUrl(albumName: String, artist: String?) -> String {
        "https://www.allmusic.com/search/albums/" +
            NeoDBAPI.formEncode(query(albumName, artist)).replacingOccurrences(of: "+", with: "%20")
    }

    static func wikipediaSearchUrl(language: String, albumName: String, artist: String?) -> String {
        "https://\(language).wikipedia.org/w/index.php?search=" + NeoDBAPI.formEncode(query(albumName, artist))
    }

    private static func query(_ albumName: String, _ artist: String?) -> String {
        NeoDBVoicesParsing.query(albumName: NeoDBVoicesParsing.withoutTrailingBrackets(albumName), artist: artist)
    }

    /// The release-group search for the album: its title as a phrase (without a trailing "(Remastered)"), and
    /// the first credited artist as a phrase. Nil without an artist: a title alone ("Museum") names too many.
    static func musicBrainzQuery(albumName: String, artist: String?) -> String? {
        let title = NeoDBVoicesParsing.withoutTrailingBrackets(albumName)
        guard !title.trimmingCharacters(in: .whitespaces).isEmpty,
              let first = NeoDBVoicesParsing.artistNames(artist).first else { return nil }
        return "releasegroup:\(phrase(title)) AND artist:\(phrase(first))"
    }

    private static func phrase(_ value: String) -> String {
        "\"" + value.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "\"", with: "\\\"") + "\""
    }

    /// The release group in a search answer that is the album: the same title, or the title plus an edition's
    /// words when the artist agrees outright; and an artist credit (its names and their aliases, so 电台司令
    /// finds Radiohead) that doesn't name someone else. Search order breaks ties. Nil when nothing fits.
    static func pickReleaseGroup(_ data: Data, albumName: String, artist: String?) -> String? {
        guard let root = object(data) else { return nil }
        let key = NeoDBVoicesParsing.normalizeTitle(albumName)
        guard !key.isEmpty else { return nil }
        let keys = NeoDBVoicesParsing.artistKeys(artist)
        var loose: String?
        for group in objects(root["release-groups"]) {
            guard let id = group["id"] as? String, !id.isEmpty else { continue }
            let title = NeoDBVoicesParsing.normalizeTitle(group["title"] as? String ?? "")
            guard !title.isEmpty else { continue }
            let agreement = NeoDBVoicesParsing.artistAgreement(keys, creditNames(group))
            if title == key && agreement != .differs { return id }
            if loose == nil && agreement == .same && NeoDBVoicesParsing.isEdition(title, of: key) { loose = id }
        }
        return loose
    }

    private static func creditNames(_ group: [String: Any]) -> [String] {
        objects(group["artist-credit"]).flatMap { credit -> [String] in
            let artist = credit["artist"] as? [String: Any]
            return [credit["name"] as? String, artist?["name"] as? String].compactMap { $0 } +
                objects(artist?["aliases"]).compactMap { $0["name"] as? String }
        }
    }

    /// A release group's links (`/ws/2/release-group/<mbid>?inc=url-rels`): only those still current.
    static func releaseGroupRelations(_ data: Data) -> ReleaseGroupRelations? {
        guard let root = object(data) else { return nil }
        let urls: [(type: String, url: String)] = objects(root["relations"])
            .filter { ($0["ended"] as? Bool) != true }
            .compactMap { relation in
                guard let url = (relation["url"] as? [String: Any])?["resource"] as? String else { return nil }
                return (relation["type"] as? String ?? "", url)
            }
        var wikipedia: [String: String] = [:]
        for (type, url) in urls where type == "wikipedia" {
            if case let (language, article)? = wikipediaArticle(url), wikipedia[language] == nil {
                wikipedia[language] = article
            }
        }
        // RYM and AOTY come under "other databases" (or none at all): their address says which they are.
        return ReleaseGroupRelations(
            rym: urls.first { matches(rymPage, $0.url) }.map { https($0.url) },
            aoty: urls.first { matches(aotyPage, $0.url) }.map { https($0.url) },
            discogs: urls.first { $0.type == "discogs" && isDiscogsPage($0.url) }.map { https($0.url) },
            allMusic: urls.first { $0.type == "allmusic" && matches(allMusicPage, $0.url) }.map { https($0.url) },
            wikidataId: urls.first { $0.type == "wikidata" }.flatMap { firstMatch(wikidataId, $0.url) },
            wikipedia: wikipedia)
    }

    /// The Wikipedia articles an item links in `wbgetentities` (`props=sitelinks/urls`), by language.
    static func wikipediaSitelinks(_ data: Data, wikidataId: String) -> [String: String] {
        guard let root = object(data),
              let sitelinks = ((root["entities"] as? [String: Any])?[wikidataId] as? [String: Any])?["sitelinks"]
                as? [String: Any] else { return [:] }
        var out: [String: String] = [:]
        for language in wikis {
            guard let url = (sitelinks["\(language)wiki"] as? [String: Any])?["url"] as? String,
                  case let (found, article)? = wikipediaArticle(url), found == language else { continue }
            out[language] = article
        }
        return out
    }

    /// `https://en.wikipedia.org/wiki/OK_Computer` → ("en", that URL over https).
    private static func wikipediaArticle(_ url: String) -> (String, String)? {
        guard let re = wikipediaArticlePattern.firstMatch(in: url, range: NSRange(url.startIndex..., in: url)),
              let r = Range(re.range(at: 1), in: url) else { return nil }
        return (String(url[r]), https(url))
    }

    private static func isDiscogsPage(_ url: String) -> Bool { matches(discogsPage, url) }

    private static func https(_ url: String) -> String {
        url.hasPrefix("http://") ? "https://" + url.dropFirst("http://".count) : url
    }

    private static func object(_ data: Data) -> [String: Any]? {
        (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    private static func objects(_ value: Any?) -> [[String: Any]] {
        (value as? [Any] ?? []).compactMap { $0 as? [String: Any] }
    }

    private static func matches(_ re: NSRegularExpression, _ s: String) -> Bool {
        re.firstMatch(in: s, range: NSRange(s.startIndex..., in: s)) != nil
    }

    private static func firstMatch(_ re: NSRegularExpression, _ s: String) -> String? {
        guard let m = re.firstMatch(in: s, range: NSRange(s.startIndex..., in: s)), let r = Range(m.range, in: s)
        else { return nil }
        return String(s[r])
    }

    // Literals: a bad pattern is a programming error.
    private static let discogsPage = try! NSRegularExpression(
        pattern: #"^https?://(?:www\.)?discogs\.com/(?:[a-z]{2}/)?(?:master|release)/[0-9]+"#)
    private static let rymPage = try! NSRegularExpression(pattern: #"^https?://(?:www\.)?rateyourmusic\.com/release/"#)
    private static let aotyPage = try! NSRegularExpression(pattern: #"^https?://(?:www\.)?albumoftheyear\.org/album/"#)
    private static let allMusicPage = try! NSRegularExpression(pattern: #"^https?://(?:www\.)?allmusic\.com/album/"#)
    private static let wikidataId = try! NSRegularExpression(pattern: #"Q[0-9]+$"#)
    private static let wikipediaArticlePattern = try! NSRegularExpression(pattern: #"^https?://([a-z]{2,3})\.wikipedia\.org/wiki/.+"#)
}

/// MusicBrainz's one request a second, kept across the callers that share it: the page asks for its
/// reference score and for its links elsewhere at the same time (Android `MusicBrainzPace`). Each call takes
/// the next free second before it sleeps, so callers that arrive together queue up.
actor MusicBrainzPace {
    static let shared = MusicBrainzPace()

    private let minGapSeconds: TimeInterval
    private var nextFree: TimeInterval = 0

    init(minGapSeconds: TimeInterval = 1.1) {
        self.minGapSeconds = max(0, minGapSeconds)
    }

    func turn() async throws {
        let now = ProcessInfo.processInfo.systemUptime
        let slot = max(now, nextFree)
        nextFree = slot + minGapSeconds
        if slot > now { try await Task.sleep(for: .seconds(slot - now)) }
    }
}

/// What the page's Split Button asks (a seam for tests).
protocol ElsewhereLinksResolving: Sendable {
    /// The pages found, `.none` when none or when MusicBrainz failed. Never throws.
    func resolve(albumName: String, artist: String?) async -> ElsewhereLinks
}

/// Finds the album's own pages (Android `ElsewhereLinksResolver`): MusicBrainz's release group for the album
/// and artist (a search, then its links: RYM, AOTY, Discogs master, AllMusic, Wikidata), then Wikidata's Wikipedia
/// articles. Three requests at most, MusicBrainz's two at its pace; asked only when the page opens. Answers
/// are kept per album for the app's life, a "MusicBrainz doesn't know it" too; a failed request isn't kept.
actor ElsewhereLinksResolver: ElsewhereLinksResolving {
    static let shared = ElsewhereLinksResolver()

    private let session: URLSession
    private let pace: MusicBrainzPace
    private let musicBrainzBase: URL
    private let wikidataBase: URL
    private var kept: [String: ElsewhereLinks] = [:]
    private var order: [String] = []
    private static let keptMax = 64
    private static let log = Logger(subsystem: "com.gpo.yoin", category: "NeoDBVoices")

    init(session: URLSession = .shared, pace: MusicBrainzPace = .shared,
         musicBrainzBase: URL = URL(string: "https://musicbrainz.org")!,
         wikidataBase: URL = URL(string: "https://www.wikidata.org")!) {
        self.session = session
        self.pace = pace
        self.musicBrainzBase = musicBrainzBase
        self.wikidataBase = wikidataBase
    }

    func cached(albumName: String, artist: String?) -> ElsewhereLinks? { kept[Self.key(albumName, artist)] }

    func resolve(albumName: String, artist: String?) async -> ElsewhereLinks {
        let key = Self.key(albumName, artist)
        if let known = kept[key] { return known }
        do {
            let (links, complete) = try await lookUp(albumName: albumName, artist: artist)
            if complete { keep(key, links) }
            return links
        } catch {
            if !(error is CancellationError) {
                Self.log.warning("links elsewhere not found: \(error.localizedDescription, privacy: .public)")
            }
            return .none
        }
    }

    private func keep(_ key: String, _ links: ElsewhereLinks) {
        if kept[key] == nil { order.append(key) }
        kept[key] = links
        while order.count > Self.keptMax { kept[order.removeFirst()] = nil }
    }

    /// The links, and whether every request answered (only then are they kept).
    private func lookUp(albumName: String, artist: String?) async throws -> (ElsewhereLinks, Bool) {
        guard let query = ElsewhereLinksParsing.musicBrainzQuery(albumName: albumName, artist: artist) else {
            return (.none, true)
        }
        try await pace.turn()
        let search = try await get(musicBrainzBase, "ws/2/release-group",
                                   [("query", query), ("limit", "5"), ("fmt", "json")])
        guard let groupId = ElsewhereLinksParsing.pickReleaseGroup(search, albumName: albumName, artist: artist) else {
            return (.none, true)
        }
        try await pace.turn()
        let lookup = try await get(musicBrainzBase, "ws/2/release-group/\(groupId)", [("inc", "url-rels"), ("fmt", "json")])
        guard let relations = ElsewhereLinksParsing.releaseGroupRelations(lookup) else { return (.none, true) }
        var wikipedia = relations.wikipedia
        var complete = true
        // Wikidata only for a language MusicBrainz didn't link an article in itself.
        if let id = relations.wikidataId, ElsewhereLinksParsing.wikis.contains(where: { relations.wikipedia[$0] == nil }) {
            do {
                let filter = ElsewhereLinksParsing.wikis.map { "\($0)wiki" }.joined(separator: "|")
                let body = try await get(wikidataBase, "w/api.php", [("action", "wbgetentities"), ("ids", id),
                                                                     ("props", "sitelinks/urls"), ("sitefilter", filter),
                                                                     ("format", "json")])
                // MusicBrainz's own article wins over Wikidata's in the same language.
                wikipedia = ElsewhereLinksParsing.wikipediaSitelinks(body, wikidataId: id)
                    .merging(relations.wikipedia) { _, own in own }
            } catch let error as CancellationError {
                throw error
            } catch {
                Self.log.warning("wikipedia articles not found: \(error.localizedDescription, privacy: .public)")
                complete = false
            }
        }
        return (ElsewhereLinks(rym: relations.rym, aoty: relations.aoty, discogs: relations.discogs, allMusic: relations.allMusic, wikipedia: wikipedia), complete)
    }

    private struct HTTPFailure: Error, LocalizedError {
        var status: Int
        var host: String
        var errorDescription: String? { "HTTP \(status) from \(host)" }
    }

    private func get(_ base: URL, _ path: String, _ query: [(String, String)]) async throws -> Data {
        guard var c = URLComponents(url: base.appendingPathComponent(path), resolvingAgainstBaseURL: false) else {
            throw URLError(.badURL)
        }
        c.queryItems = query.map { URLQueryItem(name: $0.0, value: $0.1) }
        // URLComponents leaves "+" as it is, which a server reads as a space.
        c.percentEncodedQuery = c.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        guard let url = c.url else { throw URLError(.badURL) }
        var request = URLRequest(url: url, timeoutInterval: 15)
        // MusicBrainz and Wikimedia both ask callers to name themselves.
        request.setValue(NeoDBVoicesService.userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        let (data, response) = try await session.data(for: request)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else { throw HTTPFailure(status: status, host: url.host ?? "") }
        return data
    }

    private static func key(_ albumName: String, _ artist: String?) -> String {
        NeoDBVoicesParsing.normalizeTitle(albumName) + "\u{0}" + NeoDBVoicesParsing.artistKeys(artist).joined(separator: ",")
    }
}
