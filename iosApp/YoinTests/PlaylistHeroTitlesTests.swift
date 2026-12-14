import SwiftUI
import XCTest
@testable import Yoin

/// Android #484 (`PlaylistHeroTitlesTest`): a playlist's hero lays out only the head of its titles.
final class PlaylistHeroTitlesTests: XCTestCase {
    func test_should_lay_out_only_the_head_of_the_titles_when_the_playlist_is_long() {
        let songs = Array(1...755)
        let shown = playlistHeroTitles(songs)
        XCTAssertEqual(shown.count, playlistHeroTitleCap)
        XCTAssertEqual(shown, Array(songs.prefix(playlistHeroTitleCap)))
        XCTAssertEqual(playlistHeroTitleCap, 120, "Android's PlaylistHeroTitleCap")
    }

    func test_should_keep_every_title_when_the_playlist_is_short() {
        let songs = Array(1...12)
        XCTAssertEqual(playlistHeroTitles(songs), songs)
        XCTAssertEqual(playlistHeroTitles(Array(1...120)).count, 120)
        XCTAssertEqual(playlistHeroTitles([Int]()), [])
    }

    /// The flowing paragraph builds (and renders) the capped titles of a long playlist at once.
    @MainActor
    func test_should_render_the_capped_paragraph_when_the_playlist_has_hundreds_of_songs() {
        let titles = playlistHeroTitles((1...755).map { "Song \($0)" })
        let view = FlowingTrackTitles(titles: titles, primary: .black, variant: .gray, onPick: { _ in })
            .frame(width: 820)
        let renderer = ImageRenderer(content: view)
        renderer.proposedSize = .init(width: 820, height: nil)
        let image = renderer.uiImage
        XCTAssertNotNil(image)
        XCTAssertGreaterThan(image?.size.height ?? 0, 100)
    }
}
