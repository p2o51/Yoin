import XCTest
import YoinShared
@testable import Yoin

/// Explicit / clean twins on the artist page (owner 2026-11-27, SZA's "SOS Deluxe: LANA" and "girl, get up." twice
/// on Apple Music): the shared golden vectors (shared/src/commonTest/resources/golden/release-twins.json) run
/// through iOS's own path — Swift `Album`s made into AlbumCopy by `AlbumLinkRules.copy`, `ReleaseTwins.kept` —
/// then an Apple Music artist page mapped from its JSON: one row per pair, the name without " - Single".
@MainActor
final class ReleaseTwinsTests: XCTestCase {

    private static let golden: [String: Any] = {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("shared/src/commonTest/resources/golden/release-twins.json")
        let data = try! Data(contentsOf: url)
        return try! JSONSerialization.jsonObject(with: data) as! [String: Any]
    }()

    private func vectors(_ section: String) -> [[String: Any]] {
        let v = Self.golden[section] as! [[String: Any]]
        XCTAssertFalse(v.isEmpty, section)
        return v
    }

    /// A golden copy as the Swift album a mapping makes: the date as given, unknown fields nil.
    private func album(_ id: String, _ c: [String: Any]) -> Album {
        let date = c["releaseDate"] as? String
        let kind = (c["kind"] as? String).flatMap(ReleaseKind.init(rawValue:))
        return Album(id: MediaId(provider: AppleMusicMapping.provider, rawId: id),
                     title: c["name"] as! String,
                     artist: c["artist"] as? String ?? "",
                     year: AppleMusicMapping.year(date),
                     palette: AppleMusicMapping.palette(nil, key: id),
                     tracks: [],
                     rating: nil,
                     kind: kind ?? .album,
                     kindKnown: kind != nil,
                     songCount: (c["trackCount"] as? NSNumber)?.intValue,
                     durationSec: (c["durationSec"] as? NSNumber)?.intValue,
                     releaseDate: date,
                     contentRating: (c["rating"] as? String).flatMap(ExplicitRating.init(rawValue:)))
    }

    func test_should_nameEditionsAsTheGoldenSays() {
        for v in vectors("twinName") {
            XCTAssertEqual(ExplicitTwins.shared.twinName(name: v["name"] as! String), v["twinName"] as? String, "\(v)")
        }
    }

    func test_should_pairTwinsAsTheGoldenSays_when_albumsComeFromSwift() {
        for v in vectors("areTwins") {
            let a = AlbumLinkRules.copy(album("a", v["a"] as! [String: Any]))
            let b = AlbumLinkRules.copy(album("b", v["b"] as! [String: Any]))
            XCTAssertEqual(YoinReleaseMarks.shared.explicitTwins(a: a, b: b), (v["twins"] as! NSNumber).boolValue, "\(v)")
        }
    }

    func test_should_keepTheGoldenReleases_when_collapsedThroughReleaseTwins() {
        for (i, v) in vectors("collapse").enumerated() {
            let releases = v["releases"] as! [[String: Any]]
            let albums = releases.enumerated().map { n, r in album("al-\(n)", r["copy"] as! [String: Any]) }
            var engagement: [String: ReleaseTwins.Engagement] = [:]
            for (n, r) in releases.enumerated() {
                engagement["al-\(n)"] = .init(plays: (r["plays"] as! NSNumber).intValue,
                                              rated: (r["rated"] as! NSNumber).boolValue)
            }
            let kept = ReleaseTwins.kept(albums, engagement: engagement,
                                         preferClean: (v["preferClean"] as! NSNumber).boolValue)
            XCTAssertEqual(kept, (v["kept"] as! [NSNumber]).map(\.intValue), "collapse[\(i)]")
        }
    }

    func test_should_listEachPairOnceWithoutTheSingleSuffix_when_anAppleMusicArtistListsTwins() {
        let artist = AMArtist(resourceId: "sza", isLibrary: false, catalogId: "sza", name: "SZA", artwork: nil)
        func am(_ id: String, _ title: String, _ date: String, _ tracks: Int, single: Bool, _ rating: ExplicitRating)
            -> Album {
            AppleMusicMapping.album(AMAlbum(resourceId: id, isLibrary: false, catalogId: id, title: title, artist: "SZA",
                                            releaseDate: date, trackCount: tracks, isSingle: single,
                                            isCompilation: false, tracks: [], contentRating: rating))
        }
        let page = AppleMusicMapping.artistPage(artist, albums: [
            am("1", "SOS Deluxe: LANA", "2024-12-20", 15, single: false, .explicit),
            am("2", "SOS Deluxe: LANA", "2024-12-20", 15, single: false, .clean),
            am("3", "girl, get up. - Single", "2024-10-11", 1, single: true, .explicit),
            am("4", "girl, get up. - Single", "2024-10-11", 1, single: true, .clean),
            am("5", "SOS", "2022-12-09", 23, single: false, .explicit),
        ], topSongs: [])
        let shown = ReleaseTwins.collapse(page.releases)
        // Newest first, by title inside a year (AppleMusicMapping.artistPage).
        XCTAssertEqual(shown.map(\.title), ["girl, get up.", "SOS Deluxe: LANA", "SOS"])
        XCTAssertEqual(shown.map(\.isExplicit), [true, true, true])
        XCTAssertEqual(shown[0].releaseType, .single)
        // The clean single the user played is the one listed, without its E.
        let played = ReleaseTwins.collapse(page.releases, engagement: ["4": .init(plays: 2, rated: false)])
        XCTAssertEqual(played.map(\.id.rawId), ["4", "1", "5"])
        XCTAssertFalse(played[0].isExplicit)
    }

    func test_should_countPlaysAndRatedSongsPerAlbum() {
        func play(_ song: String, _ album: String?) -> PlayEvent {
            PlayEvent(id: UUID().uuidString, scope: "s", provider: AppleMusicMapping.provider, songId: song, albumId: album,
                      artistId: nil, title: song, album: "", artist: "SZA", coverKey: nil, startedAt: 0, durationSec: 1)
        }
        let e = ReleaseTwins.engagement([play("a", "1"), play("b", "1"), play("c", "2"), play("d", nil)]) { $0.songId == "c" }
        XCTAssertEqual(e, ["1": .init(plays: 2, rated: false), "2": .init(plays: 1, rated: true)])
    }
}
