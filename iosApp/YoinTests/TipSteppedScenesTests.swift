import XCTest
import SwiftUI
@testable import Yoin

/// The two stepped tips (Android #448, 2026-12-03: the Library redo and Magic sharing): their place and day, Android's
/// final copy for the tips and every step's caption (Android TipRegistryTest, read from Android's own strings), the
/// caption system's step, and what each demo's page shows along the way (Android TipSteppedScenesTest).
@MainActor
final class TipSteppedScenesTests: XCTestCase {
    // MARK: The tips

    func test_should_comeFirstWithTheirDay_when_theTipIsTheLibraryRedoOrMagicSharing() throws {
        XCTAssertEqual(Array(Tips.catalog.prefix(2).map(\.id)), ["MagicSharing", "LibraryCollection"])
        for id in ["MagicSharing", "LibraryCollection"] {
            let tip = try XCTUnwrap(Tips.catalog.first { $0.id == id })
            XCTAssertEqual(tip.updated, "2026-12-03")
            XCTAssertTrue(TipIllustration.has(id), "\(id) acts its steps out")
            XCTAssertTrue(Tips.available(Tips.catalog, keyboard: false, twoColumn: false).contains { $0.id == id })
        }
        XCTAssertEqual(LibraryCollectionDemo.steps.count, 5)
        XCTAssertEqual(MagicSharingDemo.steps.count, 6)
        for line in LibraryCollectionDemo.steps + MagicSharingDemo.steps {
            XCTAssertFalse(line.text.isEmpty)
            XCTAssertFalse(line.textZhHans.isEmpty)
        }
    }

    /// The copy is Android's, word for word (strings_home.xml, values and values-zh-rCN, as finalized in bd3287c0b).
    func test_should_sayAndroidsFinalCopy_when_theTipOrAStepShows() throws {
        let en = try androidStrings("values")
        let zh = try androidStrings("values-zh-rCN")
        let tips: [(id: String, key: String, steps: [DemoStepLine])] = [
            ("MagicSharing", "magic_sharing", MagicSharingDemo.steps),
            ("LibraryCollection", "library_collection", LibraryCollectionDemo.steps),
        ]
        for (id, key, steps) in tips {
            let tip = try XCTUnwrap(Tips.catalog.first { $0.id == id })
            XCTAssertEqual(tip.title, en["home_tip_\(key)_title"])
            XCTAssertEqual(tip.text, en["home_tip_\(key)"])
            XCTAssertEqual(tip.titleZhHans, zh["home_tip_\(key)_title"])
            XCTAssertEqual(tip.textZhHans, zh["home_tip_\(key)"])
            for (i, line) in steps.enumerated() {
                XCTAssertEqual(line.text, en["tip_\(key)_step_\(i + 1)"], "\(id) step \(i + 1)")
                XCTAssertEqual(line.textZhHans, zh["tip_\(key)_step_\(i + 1)"], "\(id) step \(i + 1) (zh)")
            }
            XCTAssertNil(en["tip_\(key)_step_\(steps.count + 1)"], "\(id) has no step Android lacks, nor lacks one")
        }
    }

    func test_should_keepToTheStepsThereAre_when_theScriptMovesOn() {
        XCTAssertEqual(DemoSteps<EmptyView>.shown(-1, count: 5), 0)
        XCTAssertEqual(DemoSteps<EmptyView>.shown(3, count: 5), 3)
        XCTAssertEqual(DemoSteps<EmptyView>.shown(9, count: 5), 4)
        XCTAssertEqual(DemoSteps<EmptyView>.shown(2, count: 0), 0)
    }

    // MARK: One Library

    private func titles(_ model: LibraryCollectionModel) -> [String] {
        model.cells.compactMap { cell in
            switch cell {
            case .artist(let i), .album(let i), .playlist(let i): i.title
            default: nil
            }
        }
    }

    func test_should_mixPlaylistsArtistsAndAlbums_when_allShows() {
        let shelf = DemoLibraryShelf.collection
        let all = shelf.model(filter: nil, kind: .all)
        XCTAssertEqual(all.cells.first, .head, "the head row (order, grid / list) leads every view")
        XCTAssertEqual(titles(all).first, "Late Night Drive")
        XCTAssertEqual(Set(shelf.all.map(\.kind)), [.playlist, .artist, .album])
        XCTAssertEqual(shelf.all.filter { $0.kind == .playlist }.map(\.title), ["Late Night Drive", "Sunday Slow", "Rain on the Window"])
        // Android demoAllItems: each playlist with three after it, the last with the rest (8 albums, 4 artists).
        XCTAssertEqual(shelf.all.count, 3 + 8 + 4)
        XCTAssertEqual(shelf.kinds, [.playlists, .artists, .albums, .songs], "no Favorites: the demo service's library is its favourites")
    }

    func test_should_filterTheOneCollection_when_aChipIsOn() {
        let shelf = DemoLibraryShelf.collection
        let artists = shelf.model(filter: .artists, kind: .all)
        XCTAssertFalse(titles(artists).contains("Late Night Drive"))
        XCTAssertTrue(titles(artists).contains("The Lanterns"))
        // A cell keeps its key from view to view, so the switch glides it.
        let allKeys = Set(shelf.model(filter: nil, kind: .all).cells.map(\.key))
        XCTAssertFalse(Set(artists.cells.map(\.key)).intersection(allKeys).subtracting(["library-sort-row"]).isEmpty)

        let albums = shelf.model(filter: .albums, kind: .all)
        XCTAssertEqual(albums.cells.first, .head, "Albums' release kinds are its split pill's, not a line of the grid")
        XCTAssertEqual(shelf.kindFilters, [.all, .albums, .singlesAndEps, .compilations])
        let singles = shelf.model(filter: .albums, kind: .singlesAndEps)
        let kinds = singles.cells.compactMap { cell -> ReleaseKind? in
            if case .album(let i) = cell { i.album?.kind } else { nil }
        }
        XCTAssertFalse(kinds.isEmpty)
        XCTAssertTrue(kinds.allSatisfy { $0 == .single || $0 == .ep })
    }

    func test_should_sayTheKindInAll_when_theCollectionIsAList() throws {
        let shelf = DemoLibraryShelf.collection
        let playlist = try XCTUnwrap(shelf.playlists.first)
        let artist = try XCTUnwrap(shelf.artists.first)
        XCTAssertEqual(DemoLibraryPage.gridSubtitle(playlist), "Mira")
        XCTAssertEqual(DemoLibraryPage.listSubtitle(playlist, inAll: true), KindLine.make(String(localized: "Playlist"), "Mira"))
        XCTAssertEqual(DemoLibraryPage.listSubtitle(artist, inAll: true), String(localized: "Artist"))
        XCTAssertEqual(DemoLibraryPage.gridSubtitle(artist), String(localized: "\(2) albums"))
    }

    // MARK: Magic sharing

    func test_should_putSongLinkOnTopAndATilePerApp_when_thePanelOpens() {
        let state = MagicSharingSearch.state(friends: [])
        XCTAssertNotNil(state.aggregateCard, "song.link's one link on top")
        XCTAssertEqual(state.phase, .done)
        XCTAssertEqual(state.cards.first?.service, .appleMusic)
        XCTAssertTrue(state.cards.contains { $0.service == .spotify })
        XCTAssertEqual(state.subject.title, "Salt and Glass")
        XCTAssertEqual(state.shown(.appleMusic)?.match, .sameRecording)
    }

    func test_should_showTheOtherMatch_when_theDemoRepicksSpotify() throws {
        let other = try XCTUnwrap(MagicSharingSearch.candidates(.spotify).dropFirst().first)
        XCTAssertEqual(other.album, "Blue Rooms")
        let state = MagicSharingSearch.state(friends: [], picks: [.spotify: other])
        XCTAssertEqual(state.shown(.spotify), other)
        XCTAssertNotEqual(MagicSharingSearch.state(friends: []).shown(.spotify), other)
    }

    func test_should_putTheFriendsAppsFirst_when_theDemoPicksThemInSettings() {
        let state = MagicSharingSearch.state(friends: [.qqMusic, .netEaseMusic])
        XCTAssertEqual(Array(state.cards.prefix(2).map(\.service)), [.qqMusic, .netEaseMusic])
    }

    func test_should_holdShareForThePanel_when_theDemoSheetIsUp() throws {
        var held = 0
        let quick = DemoSongSheetRows.quick(nowPlaying: false, favorite: false, onShareHold: { held += 1 })
        let share = try XCTUnwrap(quick.first { $0.id == "share" })
        share.onHold?()
        XCTAssertEqual(held, 1)
        XCTAssertNil(DemoSongSheetRows.quick(nowPlaying: false, favorite: false).first { $0.id == "share" }?.onHold,
                     "the other tips' sheets keep Share's plain tap")
    }

    // MARK: Android's strings

    /// Android's strings_home.xml under [folder], unescaped as Android reads them.
    private func androidStrings(_ folder: String) throws -> [String: String] {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("app/src/main/res/\(folder)/strings_home.xml")
        guard let xml = try? String(contentsOf: url, encoding: .utf8) else { throw XCTSkip("Android source not found") }
        let regex = try NSRegularExpression(pattern: #"<string name="([^"]+)">(.*?)</string>"#)
        var out: [String: String] = [:]
        let ns = xml as NSString
        for m in regex.matches(in: xml, range: NSRange(location: 0, length: ns.length)) {
            out[ns.substring(with: m.range(at: 1))] = ns.substring(with: m.range(at: 2))
                .replacingOccurrences(of: "\\'", with: "'")
                .replacingOccurrences(of: "\\\"", with: "\"")
                .replacingOccurrences(of: "&amp;", with: "&")
                .replacingOccurrences(of: "&lt;", with: "<")
                .replacingOccurrences(of: "&gt;", with: ">")
        }
        return out
    }
}
