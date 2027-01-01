import XCTest
import YoinShared
@testable import Yoin

/// A transfer's copies where the accounts are shown together (YOI-248): :shared says which two are one, the iOS
/// ledger, search, Mentioned in and the Memories deck leave one of them out.
@MainActor
final class TransferCopiesTests: XCTestCase {
    private let spotify = LedgerAccount(provider: "spotify", scope: "spotify|mika")
    private let apple = LedgerAccount(provider: "applemusic", scope: nil)

    private func album(_ account: LedgerAccount, _ id: String, _ name: String = "Harbor Lights") -> LedgerAlbum {
        LedgerAlbum(account: account, albumId: id, name: name, artist: "Kiri Ono", coverKey: nil)
    }

    private func note(_ id: String, _ account: LedgerAccount, _ albumId: String, at: Int64 = 1_000, edited: Int64? = nil) -> LedgerEntry {
        LedgerEntry(id: "song-note:\(id)", kind: .songNote, at: at, account: account, album: album(account, albumId), text: "rain",
                    trackTitle: "Undertow", songId: "t", editedAt: edited ?? at)
    }

    private func score(_ account: LedgerAccount, _ albumId: String, at: Int64 = 2_000) -> LedgerEntry {
        LedgerEntry(id: "album-rating:\(account.key)|\(albumId)", kind: .albumRating, at: at, account: account,
                    album: album(account, albumId), score: 8)
    }

    func test_should_leaveTheOriginalsOut_when_theirCopiesAreThere() {
        let entries = [note("n1", spotify, "sp1"), score(spotify, "sp1"), note("n2", spotify, "sp2", at: 5_000),
                       note("mig-1", apple, "am1"), score(apple, "am1")]
        let copies = TransferCopies(entries: entries, albumNotes: [])
        XCTAssertEqual(copies.originals, ["song-note:n1", "album-rating:\(spotify.key)|sp1"])
        // The card with nothing of its own goes, from either side of the switch; one with more to say stays.
        let shown = [album(spotify, "sp1"), album(spotify, "sp2"), album(apple, "am1")]
        XCTAssertEqual(copies.albumsLeftOut(shown: shown, active: apple), [album(spotify, "sp1").key])
        XCTAssertEqual(copies.albumsLeftOut(shown: shown, active: spotify), [album(apple, "am1").key])
        XCTAssertEqual(copies.albumsLeftOut(shown: [album(spotify, "sp1")], active: nil), [], "the copy has no card here")
    }

    func test_should_showBoth_when_theOriginalWasEditedAfterwards() {
        let entries = [note("n1", spotify, "sp1", edited: 90_000), note("mig-1", apple, "am1")]
        XCTAssertEqual(TransferCopies(entries: entries, albumNotes: []).originals, [])
    }

    func test_should_leaveAlbumNotesOut_too() {
        func albumNote(_ id: String, _ account: LedgerAccount, _ albumId: String) -> AlbumNote {
            AlbumNote(id: id, provider: account.provider, albumId: albumId, content: "winter", createdAt: 7, updatedAt: 7,
                      albumName: "Harbor Lights", artist: "Kiri Ono", scope: account.scope)
        }
        let entries = [score(spotify, "sp1"), score(apple, "am1", at: 9_000)]
        let notes = [albumNote("a1", spotify, "sp1"), albumNote("mig-a", apple, "am1")]
        let originals = TransferCopies(entries: entries, albumNotes: notes).originals
        XCTAssertTrue(originals.contains("album-note:a1"))

        let snapshot = SearchLedgerMapping.snapshot(entries: entries, albumNotes: notes, memories: [],
                                                    profileIds: [spotify: "p-sp", apple: "p-am"], covers: [:], originals: originals)
        XCTAssertEqual(Set(snapshot.entries.map(\.id)).count, 4, "an album's own attachments keep them")
        XCTAssertFalse(snapshot.together.contains { $0.id == "album-note:a1" })
        XCTAssertTrue(snapshot.together.contains { $0.id == "album-note:mig-a" })
    }

    func test_should_mentionOnce_when_aNoteAndItsCopyNameTheAlbum() {
        let owner = NoteMentionOwner(profileId: "p-sp", provider: "spotify", key: "sp-key", name: "Mika")
        let link = "[@Charm](yoin:album/applemusic:1450?a=Clairo)"
        func writing(_ id: String, elsewhere: Bool) -> BacklinkWriting {
            BacklinkWriting(source: .songNote(noteId: id, trackId: "t-\(id)", title: "Song", artist: "A", positionMs: nil, albumId: nil,
                                              coverKey: nil),
                            text: link, at: 10, elsewhere: elsewhere ? BacklinkElsewhere(owner: owner, coverKey: nil) : nil, editedAt: 10)
        }
        let charm = BacklinkAlbum(provider: "applemusic", id: "1450", title: "Charm", artist: "Clairo", tracks: [])
        // The account in use holds the copy, then the original: its own side stays.
        var links = NoteBacklinks.find([writing("mig-1", elsewhere: false), writing("n1", elsewhere: true)], album: charm)
        XCTAssertEqual(links.map(\.source.sortKey), ["n:mig-1"])
        links = NoteBacklinks.find([writing("n1", elsewhere: false), writing("mig-1", elsewhere: true)], album: charm)
        XCTAssertEqual(links.map(\.source.sortKey), ["n:n1"])
        links = NoteBacklinks.find([writing("n1", elsewhere: false), writing("n2", elsewhere: true)], album: charm)
        XCTAssertEqual(links.count, 2)
    }
}
