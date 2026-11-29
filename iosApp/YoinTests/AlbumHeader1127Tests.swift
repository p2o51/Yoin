import XCTest
import YoinShared
@testable import Yoin

/// Android #380 (owner 2026-11-27) on iOS: the album header's artist link (AlbumArtistLinks, Android
/// AlbumArtistLinksTest), the length as one group (LengthMeta, Android DurationMetaGroupTest) and the
/// Compact cover's gap under the header.
final class AlbumHeader1127Tests: XCTestCase {
    private func album(artist: String = "Kanye West", artistId: String? = nil, credits: [ArtistCredit] = [],
                       tracks: [Track] = []) -> Album {
        Album(id: MediaId(provider: "spotify", rawId: "al1"), title: "Watch the Throne", artist: artist, year: 2011,
              palette: CoverPalette(a: .gray, b: .gray, c: .gray), tracks: tracks, artistId: artistId, artistCredits: credits)
    }

    private func track(_ n: Int, artist: String? = nil, artistId: String? = nil, credits: [ArtistCredit] = []) -> Track {
        Track(id: MediaId(provider: "spotify", rawId: "t\(n)"), number: n, title: "Song \(n)", durationSec: 200,
              artist: artist, credits: credits, artistId: artistId)
    }

    // MARK: Links

    func test_should_openTheLoneArtist_when_theAlbumNamesItsId() {
        let links = AlbumArtistLinks.links(album(artistId: "ye"))
        XCTAssertEqual(links, [.init(name: "Kanye West", id: "ye")])
    }

    func test_should_offerEachArtist_when_theAlbumCreditsSeveral() {
        let a = album(artist: "JAY-Z", artistId: "jay",
                      credits: [ArtistCredit(name: "JAY-Z", id: "jay"), ArtistCredit(name: "Kanye West", id: "ye")])
        XCTAssertEqual(AlbumArtistLinks.links(a).map(\.id), ["jay", "ye"])
        XCTAssertEqual(AlbumArtistLinks.links(a).map(\.name), ["JAY-Z", "Kanye West"])
    }

    func test_should_putTheAlbumArtistFirst_when_theCreditsLeaveItOut() {
        let a = album(artist: "Various", artistId: "va",
                      credits: [ArtistCredit(name: "A", id: "a"), ArtistCredit(name: "B", id: "b")])
        XCTAssertEqual(AlbumArtistLinks.links(a).map(\.id), ["va", "a", "b"])
    }

    func test_should_notRepeatTheAlbumArtist_when_aCreditHasItsNameUnderAnotherId() {
        let a = album(artist: "JAY-Z", artistId: "server-jay",
                      credits: [ArtistCredit(name: "jay-z", id: "jay"), ArtistCredit(name: "Kanye West", id: "ye")])
        XCTAssertEqual(AlbumArtistLinks.links(a).map(\.id), ["jay", "ye"])
    }

    func test_should_useTheSongsAgreedArtist_when_theAlbumNamesNoId() {
        // Apple Music library album without its artists relationship: the songs by the album artist agree.
        let a = album(artist: "Kanye West", tracks: [track(1, artistId: "ye"), track(2, artistId: "ye"),
                                                      track(3, artist: "Jamie Foxx", artistId: "jf")])
        XCTAssertEqual(AlbumArtistLinks.links(a), [.init(name: "Kanye West", id: "ye")])
    }

    func test_should_findTheAlbumArtistInTheSongsCredits_when_songsHaveSeveralArtists() {
        let both = [ArtistCredit(name: "Kanye West", id: "ye"), ArtistCredit(name: "Syleena Johnson", id: "sj")]
        let a = album(tracks: [track(1, artist: "Kanye West, Syleena Johnson", artistId: "ye", credits: both),
                               track(2, artistId: "ye")])
        XCTAssertEqual(AlbumArtistLinks.links(a).map(\.id), ["ye"])
    }

    func test_should_useTheSharedId_when_noSongCarriesTheAlbumArtistsName() {
        let a = album(artist: "カネ", tracks: [track(1, artist: "Kanye", artistId: "ye"), track(2, artist: "Kanye", artistId: "ye")])
        XCTAssertEqual(AlbumArtistLinks.links(a).map(\.id), ["ye"])
    }

    func test_should_linkNothing_when_noPageIsKnown() {
        XCTAssertEqual(AlbumArtistLinks.links(album()), [])
        let split = album(artist: "X", tracks: [track(1, artist: "A", artistId: "a"), track(2, artist: "B", artistId: "b")])
        XCTAssertEqual(AlbumArtistLinks.links(split), [])
    }

    func test_should_carryTheServersAlbumArtists_when_mappingAnOpenSubsonicAlbum() {
        let provider = MediaRef.companion.PROVIDER_SUBSONIC
        let mapping = SubsonicMapping { id in URL(string: "http://h/rest/getCoverArt?id=\(id)") }
        let info = AlbumInfo(ref: MediaRef(provider: provider, rawId: "al-wtt"), id: "al-wtt", name: "Watch the Throne",
                             artist: "JAY-Z & Kanye West", artistId: nil, year: nil, songCount: nil, durationSec: nil,
                             coverArtId: "al-wtt", starred: false, starredAt: nil, userRating: nil, playCount: nil,
                             created: nil, genre: nil, releaseType: nil, songs: [], played: nil, version: nil,
                             recordLabels: [], releaseDate: nil, originalReleaseDate: nil, contentRating: nil,
                             artists: [SongArtist(name: "JAY-Z", id: "ar-jay"), SongArtist(name: "Kanye West", id: "ar-ye")])
        let album = mapping.album(info)
        XCTAssertEqual(album.artistCredits, [ArtistCredit(name: "JAY-Z", id: "ar-jay"), ArtistCredit(name: "Kanye West", id: "ar-ye")])
        XCTAssertEqual(AlbumArtistLinks.links(album).map(\.id), ["ar-jay", "ar-ye"])
    }

    // MARK: Length

    func test_should_readOneGroup_when_theLengthPassesAnHour() {
        let parts = LengthMeta.parts(seconds: 76 * 60 + 30, hourUnit: "h", minuteUnit: "min")
        XCTAssertEqual(parts, [.init(value: "1", unit: "h"), .init(value: "16", unit: "min")])
        XCTAssertTrue(LengthMeta.flush(hourUnit: "h", minuteUnit: "min"))
    }

    func test_should_dropTheMinutes_when_onTheHour() {
        XCTAssertEqual(LengthMeta.parts(seconds: 7200, hourUnit: "h", minuteUnit: "min"), [.init(value: "2", unit: "h")])
    }

    func test_should_readMinutesAlone_when_underAnHour() {
        XCTAssertEqual(LengthMeta.parts(seconds: 44 * 60 + 59, hourUnit: "h", minuteUnit: "min"), [.init(value: "44", unit: "min")])
        XCTAssertEqual(LengthMeta.parts(seconds: 30, hourUnit: "h", minuteUnit: "min"), [.init(value: "0", unit: "min")])
    }

    func test_should_keepTheGap_when_theUnitsAreWords() {
        XCTAssertFalse(LengthMeta.flush(hourUnit: "小时", minuteUnit: "分钟"))
        XCTAssertFalse(LengthMeta.setsFlush(""))
        XCTAssertTrue(LengthMeta.setsFlush("min"))
    }

    // MARK: Spacing

    func test_should_sitTheCompactCover4UnderTheHeader_when_theAlbumHasPageDots() {
        XCTAssertEqual(AlbumDetailView.coverTopGap(isPlaylist: false), 4)
        XCTAssertEqual(AlbumDetailView.coverTopGap(isPlaylist: true), 28)
    }
}
