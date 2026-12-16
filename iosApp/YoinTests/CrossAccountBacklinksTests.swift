import XCTest
import YoinShared
@testable import Yoin

/// YOI-100 (Android NoteBacklinksTest / MentionArtworkTest): another account's writings count on this account's
/// album only when their mention clearly names its item, and another account's mention draws that account's cover.
@MainActor
final class CrossAccountBacklinksTests: XCTestCase {
    private let navidrome = NoteMentionOwner(profileId: "p-navidrome", provider: "subsonic", key: "nd-key", name: "Home")
    private let charm = BacklinkAlbum(provider: "spotify", id: "sp-charm", title: "Charm", artist: "Clairo",
                                      tracks: [.init(id: "sp-juna", title: "Juna", artist: "Clairo")])

    private func link(_ kind: String, _ provider: String, _ id: String, _ title: String, acc: String?) -> String {
        "[@\(title)](yoin:\(kind)/\(provider):\(id)?a=Clairo\(acc.map { "&acc=\($0)" } ?? ""))"
    }

    private func elsewhere(_ id: String, _ text: String, at: Int64, owner: NoteMentionOwner? = nil) -> BacklinkWriting {
        BacklinkWriting(source: .songNote(noteId: id, trackId: "t-\(id)", title: "Song", artist: "A", positionMs: nil,
                                          albumId: nil, coverKey: nil),
                        text: text, at: at, elsewhere: BacklinkElsewhere(owner: owner ?? navidrome, coverKey: "c-\(id)"))
    }

    private func mention(_ text: String) throws -> YoinNoteMention {
        try XCTUnwrap(YoinNoteReader.shared.mentions(text: text).first)
    }

    func test_should_countAnotherAccountsNote_thatNamesThisAccountsAlbumOrItsSong() {
        let writings = [
            elsewhere("album", link("album", "spotify", "sp-charm", "Charm", acc: "sp-key"), at: 1),
            elsewhere("song", link("track", "spotify", "sp-juna", "Juna", acc: "sp-key"), at: 2),
            // A Spotify id is the same album on every Spotify account, `acc` or not.
            elsewhere("other-spotify", link("album", "spotify", "sp-charm", "Charm", acc: "sp-other"), at: 3),
            elsewhere("no-acc", link("album", "spotify", "sp-charm", "Charm", acc: nil), at: 4),
        ]

        let links = NoteBacklinks.find(writings, album: charm, accountKey: "sp-key")

        XCTAssertEqual(links.map(\.source.sortKey), ["n:no-acc", "n:other-spotify", "n:song", "n:album"])
        XCTAssertTrue(links.allSatisfy { $0.elsewhere?.owner == navidrome }, "each keeps the account it was written in")
        XCTAssertEqual(links.last?.marks, [0..<5])
    }

    func test_should_notCountAnotherAccountsMention_ofItsOwnThings_byName() {
        let writings = [
            elsewhere("own", link("album", "subsonic", "al-charm", "Charm", acc: "nd-key"), at: 1),
            elsewhere("old", link("album", "subsonic", "al-charm", "Charm", acc: nil), at: 2),
            elsewhere("apple", link("album", "applemusic", "1450", "Charm", acc: nil), at: 3),
        ]
        XCTAssertTrue(NoteBacklinks.find(writings, album: charm, accountKey: "sp-key").isEmpty)
    }

    func test_should_countAnotherAccountsMention_ofThisServersAlbum_onlyWhenItsAccNamesThisServer() {
        let home = BacklinkAlbum(provider: "subsonic", id: "al-weyes", title: "Titanic Rising", artist: "Weyes Blood", tracks: [])
        let spotify = NoteMentionOwner(profileId: "p-spotify", provider: "spotify", key: nil, name: "Spotify")
        let writings = [
            elsewhere("named", link("album", "subsonic", "al-weyes", "Titanic Rising", acc: "s-home"), at: 1, owner: spotify),
            elsewhere("studio", link("album", "subsonic", "al-weyes", "Titanic Rising", acc: "s-studio"), at: 2, owner: spotify),
            elsewhere("unnamed", link("album", "subsonic", "al-weyes", "Titanic Rising", acc: nil), at: 3, owner: spotify),
        ]

        XCTAssertEqual(NoteBacklinks.find(writings, album: home, accountKey: "s-home").map(\.source.sortKey), ["n:named"])
        XCTAssertTrue(NoteBacklinks.find(writings, album: home, accountKey: nil).isEmpty,
                      "without this account's key nothing from another account is taken for a server's id")
    }

    func test_should_countAnotherAccountsSongNote_onThisAccountsTrack() {
        let juna = BacklinkTrack(provider: "spotify", id: "sp-juna", title: "Juna", artist: "Clairo")
        let writings = [elsewhere("n", link("track", "spotify", "sp-juna", "Juna", acc: "sp-key"), at: 1),
                        elsewhere("own", link("track", "subsonic", "t-juna", "Juna", acc: "nd-key"), at: 2)]
        XCTAssertEqual(NoteBacklinks.find(writings, track: juna, accountKey: "sp-key").map(\.source.sortKey), ["n:n"])
    }

    func test_should_readOnlyThatAccountsRows_withItsPlaysCovers() {
        let account = LedgerAccount(provider: "subsonic", scope: "https://home|ann")
        let mention = link("album", "spotify", "sp-charm", "Charm", acc: "sp-key")
        let notes = [
            SongNote(id: "mine", provider: "subsonic", trackId: "t1", content: "like \(mention)", createdAt: 5, updatedAt: 5,
                     title: "Low Tide", artist: "A", scope: "https://home|ann"),
            SongNote(id: "studio", provider: "subsonic", trackId: "t1", content: mention, createdAt: 6, updatedAt: 6,
                     title: "Low Tide", artist: "A", scope: "https://studio|alice"),
            SongNote(id: "plain", provider: "subsonic", trackId: "t1", content: "no link", createdAt: 7, updatedAt: 7,
                     title: "Low Tide", artist: "A", scope: "https://home|ann"),
        ]
        let albumNotes = [AlbumNote(id: "an", provider: "subsonic", albumId: "al-1", content: mention, createdAt: 8,
                                    updatedAt: 8, albumName: "Bloom", artist: "Beach House", scope: "https://home|ann")]
        let reviews = [AlbumMemoryStore.AlbumRecord(provider: "subsonic", albumId: "al-1", rating: 8, review: "see \(mention)",
                                                    reviewUpdatedAt: 9, updatedAt: 9, scope: "https://home|ann")]
        let plays = [PlayEvent(id: "p", scope: "https://home|ann", provider: "subsonic", songId: "t1", albumId: "al-1",
                               artistId: nil, title: "Low Tide", album: "Bloom", artist: "Beach House", coverKey: "c-1",
                               startedAt: 1, durationSec: 200)]

        let writings = NoteBacklinks.writings(owner: navidrome, account: account, notes: notes, albumNotes: albumNotes,
                                              reviews: reviews, plays: plays)

        XCTAssertEqual(writings.map(\.source.sortKey), ["n:mine", "a:an", "r:al-1"])
        XCTAssertTrue(writings.allSatisfy { $0.elsewhere == BacklinkElsewhere(owner: navidrome, coverKey: "c-1") })
        XCTAssertEqual(writings[0].source.albumId, "al-1")
        XCTAssertEqual(writings[2].source, .review(albumId: "al-1", albumName: "Bloom", artist: "Beach House"))
        XCTAssertEqual(NoteBacklinks.find(writings, album: charm, accountKey: "sp-key").count, 3)
    }

    func test_should_findAnotherAccountsPlayedCover_forItsSongOrAlbum() throws {
        let plays = [
            PlayEvent(id: "1", scope: "s", provider: "spotify", songId: "sp-juna", albumId: "sp-charm", artistId: nil,
                      title: "Juna", album: "Charm", artist: "Clairo", coverKey: "https://i.scdn.co/old", startedAt: 1, durationSec: 1),
            PlayEvent(id: "2", scope: "s", provider: "spotify", songId: "sp-juna", albumId: "sp-charm", artistId: nil,
                      title: "Juna", album: "Charm", artist: "Clairo", coverKey: "https://i.scdn.co/charm", startedAt: 2, durationSec: 1),
        ]
        let song = try mention(link("track", "spotify", "sp-juna", "Juna", acc: "sp-key"))
        let album = try mention(link("album", "spotify", "sp-charm", "Charm", acc: "sp-key"))
        let artist = try mention("[@Clairo](yoin:artist/spotify:ar1)")

        XCTAssertEqual(OtherAccountCovers.playedKey(song, plays: plays), "https://i.scdn.co/charm", "the latest play's")
        XCTAssertEqual(OtherAccountCovers.playedKey(album, plays: plays), "https://i.scdn.co/charm")
        XCTAssertNil(OtherAccountCovers.playedKey(artist, plays: plays))
        let owner = NoteMentionOwner(profileId: "p-spotify", provider: "spotify", key: nil, name: "Spotify")
        XCTAssertNotNil(OtherAccountCovers.palette(coverKey: "https://i.scdn.co/charm", owner: owner)?.cover,
                        "a URL is the cover itself: nothing to sign in to")
        XCTAssertNil(OtherAccountCovers.palette(coverKey: nil, owner: owner))
    }

    func test_should_keepAnotherAccountsReview_when_activeAccountReviewedSameAlbumId() {
        let mention = link("album", "spotify", "sp-charm", "Charm", acc: "sp-key")
        let hereReview = BacklinkWriting(source: .review(albumId: "shared-alb", albumName: "Bloom", artist: "Beach House"),
                                         text: "my review \(mention)", at: 10)
        let otherReview = BacklinkWriting(source: .review(albumId: "shared-alb", albumName: "Bloom", artist: "Beach House"),
                                          text: "other account review \(mention)", at: 20,
                                          elsewhere: BacklinkElsewhere(owner: navidrome, coverKey: "c-1"))
        let kept = NoteBacklinks.dedupElsewhere([otherReview], excluding: [hereReview], activeProfileId: "p-active")
        XCTAssertEqual(kept, [otherReview])
        let found = NoteBacklinks.find([hereReview] + kept, album: charm, accountKey: "sp-key")
        XCTAssertEqual(found.count, 2)
        XCTAssertEqual(Set(found.map(\.id)), ["r:shared-alb", "\(navidrome.profileId)|r:shared-alb"])
    }
}
