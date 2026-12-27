import SwiftUI
import XCTest
@testable import Yoin

/// About's 「Genius ↗ Wikipedia ↗ WhoSampled ↗」 (YOI-154, YOI-169, Android AboutLinksTest): search links at the end of Gemini's review on the
/// expanded page, and nowhere else.
@MainActor
final class GeniusLinkTests: XCTestCase {
    private func entry(_ kind: String, _ key: String, title: String? = nil, answer: String) -> SongAboutStore.Entry {
        SongAboutStore.Entry(titleKey: "harbour lights", artistKey: "night qa band", albumKey: "tide",
                             titleDisplay: "Harbour Lights", artistDisplay: "Night QA Band", albumDisplay: "Tide",
                             kind: kind, entryKey: key, promptText: nil, titleText: title, answerText: answer,
                             createdAt: 0, updatedAt: 0, language: "en")
    }

    private var review: SongAboutStore.Entry {
        entry(SongAboutStore.Kind.canonical, SongAboutStore.Canon.review,
              answer: "Written on the last train home; the piano was recorded **in one take** at night.")
    }
    private var composer: SongAboutStore.Entry {
        entry(SongAboutStore.Kind.canonical, SongAboutStore.Canon.composer, answer: "Mina Asahi")
    }
    private var ask: SongAboutStore.Entry {
        entry(SongAboutStore.Kind.ask, "who sampled it", title: "Samples", answer: "Nobody sampled it yet.")
    }
    private var own: SongAboutStore.Entry {
        entry(SongAboutStore.Kind.own, "own-1", title: "Where I heard it", answer: "In a taxi.")
    }

    private let song = AboutSong(title: "Harbour Lights", artist: "Night QA Band", album: "Tide")

    private func url(_ title: String, _ artist: String) -> String? {
        AboutSong(title: title, artist: artist, album: "").links(language: "en").first?.url
    }

    private func track(_ id: String) -> PlayableTrack {
        PlayableTrack(id: id, provider: SpotifyMapping.provider, title: "Harbour Lights", artist: "Night QA Band",
                      album: "Tide", albumId: nil, durationSec: 200, streamURL: URL(string: "https://x.example/s")!,
                      coverURL: nil, sourceKbps: nil)
    }

    // MARK: The address (the same cases as `:shared` YoinGeniusLinkTest)

    func test_should_searchTitleAndFirstArtist_when_buildingTheUrl() {
        XCTAssertEqual(url("Harbour Lights", "Night QA Band"), "https://genius.com/search?q=Harbour%20Lights%20Night%20QA%20Band")
        XCTAssertEqual(url("Karma Police (Remastered)", "Radiohead feat. Someone"),
                       "https://genius.com/search?q=Karma%20Police%20Radiohead")
        XCTAssertEqual(url("晴天", "周杰伦"), "https://genius.com/search?q=%E6%99%B4%E5%A4%A9%20%E5%91%A8%E6%9D%B0%E4%BC%A6")
        XCTAssertEqual(url("A&B+C", ""), "https://genius.com/search?q=A%26B%2BC")
        XCTAssertEqual(url("(Intro)", " "), "https://genius.com/search?q=%28Intro%29")
        XCTAssertNil(url("  ", "Radiohead"))
    }

    func test_should_openThreeSites_when_theSongHasATitle() {
        let chinese = AboutSong(title: "晴天", artist: "周杰伦", album: "").links(language: "zh")
        XCTAssertEqual(chinese.map(\.name), ["Genius", "维基百科", "WhoSampled"])
        XCTAssertEqual(chinese.map(\.url), [
            "https://genius.com/search?q=%E6%99%B4%E5%A4%A9%20%E5%91%A8%E6%9D%B0%E4%BC%A6",
            "https://zh.wikipedia.org/w/index.php?search=%E6%99%B4%E5%A4%A9%20%E5%91%A8%E6%9D%B0%E4%BC%A6",
            "https://www.whosampled.com/search/?q=%E6%99%B4%E5%A4%A9",
        ])
        XCTAssertTrue(chinese.allSatisfy { URL(string: $0.url) != nil })
    }

    // MARK: Where it shows

    /// The labels of the rows that end in the link.
    private func linked(_ entries: [SongAboutStore.Entry], song: AboutSong?, expanded: Bool = true) -> [String] {
        NowPlayingAboutView.rows(entries: entries, facts: nil, expanded: expanded)
            .filter { !NowPlayingAboutView.links($0, song: song, expanded: expanded).isEmpty }
            .map(\.label)
    }

    func test_should_linkUnderTheReviewOnly_when_aboutIsWritten() {
        XCTAssertEqual(linked([composer, review, ask, own], song: song), [loc("About")])
    }

    func test_should_hideTheLink_when_aboutHasNoReview() {
        XCTAssertEqual(linked([composer, ask, own], song: song), [])
        XCTAssertEqual(linked([], song: song), [])
    }

    func test_should_hideTheLink_when_aboutIsCollapsed() {
        XCTAssertEqual(linked([review], song: song, expanded: false), [])
    }

    func test_should_hideTheLink_when_thereIsNoTitle() {
        XCTAssertEqual(linked([review], song: AboutSong(title: " ", artist: "Radiohead", album: "")), [])
    }

    func test_should_hideTheLink_when_spotifyPlaysAnEpisode() {
        SpotifyEpisodes.note("spotify:episode:geniusLinkEpisode")
        XCTAssertNil(AboutSong.linked(track("geniusLinkEpisode")))
        XCTAssertEqual(linked([review], song: .linked(track("geniusLinkEpisode"))), [])
        XCTAssertEqual(AboutSong.linked(track("geniusLinkSong")), song)
    }

    // MARK: On the page

    /// The expanded page draws the link in the primary under the review. `TEST_RUNNER_GENIUS_RENDERS=<dir>` keeps the PNGs.
    func test_should_renderTheLinkUnderTheReview_when_aboutIsExpanded() throws {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        for dark in [false, true] {
            let scheme = CoverScheme(album: MockLibrary.allAlbums[0], dark: dark)
            func height(_ song: AboutSong?, _ name: String?) throws -> CGFloat {
                var measured: CGFloat = 0
                let page = NowPlayingAboutView(state: .gemini([composer, review, ask], nil), expanded: true, scheme: scheme,
                                               bottomPadding: 0, linkedSong: song)
                    .onScrollGeometryChange(for: CGFloat.self) { $0.contentSize.height } action: { _, now in measured = now }
                    .padding(.horizontal, 20)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(scheme.surface)
                    .environment(\.colorScheme, dark ? .dark : .light)
                let window = UIWindow(windowScene: scene)
                window.frame = CGRect(x: 0, y: 0, width: 393, height: 560)
                window.rootViewController = UIHostingController(rootView: page)
                window.makeKeyAndVisible()
                RunLoop.main.run(until: Date().addingTimeInterval(0.5))
                window.layoutIfNeeded()
                if let name {
                    let image = UIGraphicsImageRenderer(bounds: window.bounds).image { _ in
                        window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
                    }
                    let png = try XCTUnwrap(image.pngData())
                    let attachment = XCTAttachment(data: png, uniformTypeIdentifier: "public.png")
                    attachment.name = name
                    attachment.lifetime = .keepAlways
                    add(attachment)
                    if let out = ProcessInfo.processInfo.environment["GENIUS_RENDERS"] {
                        try png.write(to: URL(fileURLWithPath: out).appendingPathComponent("\(name).png"))
                    }
                }
                window.isHidden = true
                return measured
            }
            let plain = try height(nil, nil)
            let linked = try height(song, "about-genius-\(dark ? "dark" : "light")")
            // One labelLarge line (20) and the 8 over it, nothing else moved.
            XCTAssertEqual(linked - plain, 28, accuracy: 1)
        }
    }
}
