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

    func test_should_matchDatesAsTheGoldenSays() {
        for v in vectors("twinDates") {
            XCTAssertEqual(ExplicitTwins.shared.twinDates(a: v["a"] as? String, b: v["b"] as? String),
                           (v["match"] as! NSNumber).boolValue, "\(v)")
        }
    }

    /// SZA's Apple Music releases (US catalogue, 2026-11-30): "girl, get up." explicit on 2025-12-30 and clean on
    /// 2025-12-29; "SOS Deluxe: LANA" explicit with 38 and 42 tracks (2024-12-20) and clean with 42 (2025-02-08):
    /// the 42-track pair is one row, the 38-track edition another.
    static func szaPage() -> ArtistPage {
        let artist = AMArtist(resourceId: "605800394", isLibrary: false, catalogId: "605800394", name: "SZA", artwork: nil)
        func am(_ id: String, _ title: String, _ date: String, _ tracks: Int, single: Bool, _ rating: ExplicitRating?,
                by: String = "SZA") -> Album {
            AppleMusicMapping.album(AMAlbum(resourceId: id, isLibrary: false, catalogId: id, title: title, artist: by,
                                            releaseDate: date, trackCount: tracks, isSingle: single,
                                            isCompilation: false, tracks: [], contentRating: rating))
        }
        return AppleMusicMapping.artistPage(artist, albums: [
            am("girl-e", "girl, get up. - Single", "2025-12-30", 1, single: true, .explicit, by: "Doechii & SZA"),
            am("pt", "PT Cruiser - Single", "2025-10-15", 1, single: true, .explicit, by: "MoRuf & SZA"),
            am("lana-c42", "SOS Deluxe: LANA", "2025-02-08", 42, single: false, .clean),
            am("girl-c", "girl, get up. - Single", "2025-12-29", 1, single: true, .clean, by: "Doechii & SZA"),
            am("lana-e38", "SOS Deluxe: LANA", "2024-12-20", 38, single: false, .explicit),
            am("lana-e42", "SOS Deluxe: LANA", "2024-12-20", 42, single: false, .explicit),
            am("saturn", "Saturn - Single", "2024-02-22", 5, single: true, nil),
            am("sos-e", "SOS", "2022-12-09", 23, single: false, .explicit),
            am("sos-c", "SOS", "2022-12-09", 23, single: false, .clean),
            am("shirt-e", "Shirt - Single", "2022-10-28", 1, single: true, .explicit),
            am("shirt-c", "Shirt - Single", "2022-10-28", 1, single: true, .clean),
            am("ctrl-e", "Ctrl", "2017-06-09", 14, single: false, .explicit),
            am("ctrl-c", "Ctrl", "2017-06-09", 14, single: false, .clean),
        ], topSongs: [])
    }

    func test_should_listEachPairOnceWithoutTheSingleSuffix_when_anAppleMusicArtistListsTwins() {
        let page = Self.szaPage()
        let shown = ReleaseTwins.collapse(page.releases)
        // Newest first by date (AppleMusicMapping.artistPage); 13 releases, 8 rows. The explicit 42-track LANA
        // stays under its own 2024 beside the 38-track one (tablet 11-30), so the years never go back up.
        let ids = shown.map(\.id.rawId)
        XCTAssertEqual(ids[0 ..< 2], ["girl-e", "pt"])
        XCTAssertEqual(Set(ids[2 ..< 4]), ["lana-e38", "lana-e42"])
        XCTAssertEqual(ids[4...], ["saturn", "sos-e", "shirt-e", "ctrl-e"])
        XCTAssertEqual(shown.map(\.year), [2025, 2025, 2024, 2024, 2024, 2022, 2022, 2017])
        XCTAssertEqual(shown[0].title, "girl, get up.")
        XCTAssertEqual(shown[0].releaseType, .single)
        XCTAssertEqual(shown.map(\.isExplicit), [true, true, true, true, false, true, true, true])
        // The clean single the user played is the one listed, without its E.
        let played = ReleaseTwins.collapse(page.releases, engagement: ["girl-c": .init(plays: 2, rated: false)])
        XCTAssertEqual(played[0].id.rawId, "girl-c")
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
