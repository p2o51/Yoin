import SwiftUI
import WidgetKit
import XCTest
import YoinShared
@testable import Yoin

/// A playlist with no artwork wears its letter cover (Android ui/component/LetterCover.kt): the letter and the tone
/// every platform reads from a name, which playlists get one, and how it looks. `TEST_RUNNER_LETTER_RENDERS=<dir>`
/// keeps the PNGs (light and dark).
@MainActor
final class LetterCoverTests: XCTestCase {
    /// The names of :shared's LetterCoverTest, Android's NewNameCoverTest and the desktop's LetterCoverUiTest.
    private let vectors: [(name: String, letter: String, tone: Int)] = [
        ("late drives", "L", 1), ("Mornings", "M", 2), ("night", "N", 3), ("陈的歌单", "陈", 1), ("  「夜」", "夜", 1),
        ("こもれび", "こ", 3), ("노래", "노", 1), ("#7 server", "7", 2), ("...And Justice", "A", 2), ("\u{00E9}lodie", "\u{00C9}", 3),
        // A decomposed é: the letter alone, as a code point is read, not a grapheme.
        ("e\u{0301}lodie", "E", 3),
        // One code point to one: never "SS", and a digraph's own title case.
        ("ßeta", "ß", 2), ("\u{01C6}ungla", "\u{01C5}", 2), ("ი", "ი", 2), ("🎧 Chen", "C", 1), ("👨‍👩‍👧 3am", "3", 1),
        // Number forms that are not decimal digits are passed over.
        ("½ price", "P", 2), ("② two", "T", 3), ("٣ nights", "٣", 1),
        // Past the BMP: a rare Han character, styled letters, a script with cases.
        ("𠮷野家", "𠮷", 1), ("𝓁𝑜𝓋𝑒", "𝓁", 3), ("𐐨x", "𐐀", 2),
        ("", "", 0), ("  ", "", 0), ("🎧🎶", "", 0), ("❤️", "", 0), (" · ", "", 0),
    ]

    private let names = ["late drives", "Mornings", "night", "陈的歌单", "🎧🎶"]

    func test_should_readTheSameLetterAndTone_asTheOtherPlatforms() {
        for v in vectors {
            let letter = LetterCover.letter(v.name)
            // By code points: Swift's == would take a composed and a decomposed letter for the same.
            XCTAssertEqual(Array(letter.unicodeScalars), Array(v.letter.unicodeScalars), "letter of \"\(v.name)\"")
            XCTAssertEqual(LetterCover.tone(letter), v.tone, "tone of \"\(v.name)\"")
        }
    }

    func test_should_wearTheTonesContainers() {
        for dark in [false, true] {
            let s = CoverScheme.brand(dark: dark)
            func argbs(_ c: LetterCover.Colors) -> [Int] { [c.face, c.ink, c.backdrop].map(CoverScheme.argb(of:)) }
            func roles(_ c: Color...) -> [Int] { c.map(CoverScheme.argb(of:)) }
            XCTAssertEqual(argbs(LetterCover.colors("", scheme: s)), roles(s.secondaryContainer, s.onSecondaryContainer, s.secondaryContainer))
            XCTAssertEqual(argbs(LetterCover.colors("L", scheme: s)), roles(s.primaryContainer, s.onPrimaryContainer, s.tertiaryContainer))
            XCTAssertEqual(argbs(LetterCover.colors("M", scheme: s)), roles(s.tertiaryContainer, s.onTertiaryContainer, s.secondaryContainer))
            XCTAssertEqual(argbs(LetterCover.colors("N", scheme: s)), roles(s.secondaryContainer, s.onSecondaryContainer, s.primaryContainer))
        }
    }

    // MARK: Which playlists

    private let mapping = SubsonicMapping(client: SubsonicClient(baseUrl: "http://127.0.0.1:1", username: "u", password: "p"))

    private func summary(_ name: String, cover: String?) -> PlaylistSummary {
        PlaylistSummary(ref: MediaRef(provider: MediaRef.companion.PROVIDER_SUBSONIC, rawId: "pl"), id: "pl", name: name,
                        owner: "u", isPublic: nil, comment: nil, coverArtId: cover, songCount: KotlinInt(int: 0), durationSec: nil,
                        created: nil, changed: nil, canWrite: true, ownedByMe: nil)
    }

    func test_should_wearItsLetter_when_aSubsonicPlaylistHasNoCover() {
        let item = mapping.playlistItem(summary("night", cover: nil))
        XCTAssertNil(item.palette.cover)
        XCTAssertEqual(item.palette.letterName, "night")
        XCTAssertTrue(item.palette.showsLetter)
        let info = mapping.playlist(PlaylistDetail(summary: summary("night", cover: nil), entries: []))
        XCTAssertTrue(info.asAlbum.palette.showsLetter)
        // The page's scheme is the app's own, not a hashed placeholder's.
        XCTAssertEqual(CoverSeed.seedArgb(for: info.asAlbum), LetterTheme.shared.colors.seedArgb)
        // One with a cover asks for it first.
        XCTAssertFalse(mapping.playlistItem(summary("night", cover: "pl-1")).palette.showsLetter)
        // Anything else has no letter cover.
        XCTAssertFalse(mapping.palette(coverId: nil).showsLetter)
    }

    func test_should_wearItsLetter_when_theArtworkFailsToLoad() async {
        var item = mapping.playlistItem(summary("late drives", cover: "gone-\(UUID().uuidString)"))
        guard let ref = item.palette.cover else { return XCTFail("no cover ref") }
        XCTAssertFalse(item.palette.showsLetter, "not while it loads")
        await CoverArtwork.shared.load(ref)
        XCTAssertTrue(CoverArtwork.shared.failed(ref))
        XCTAssertTrue(item.palette.showsLetter)
        item.palette.letterName = nil
        XCTAssertFalse(item.palette.showsLetter, "an album keeps its placeholder")
    }

    func test_should_followTheName_when_renamed() {
        var item = mapping.playlistItem(summary("night", cover: nil))
        item.title = "Mornings"
        XCTAssertEqual(item.palette.letterName, "Mornings")
        var info = mapping.playlist(PlaylistDetail(summary: summary("Mornings", cover: nil), entries: []))
        info.palette = mapping.playlistItem(summary("night", cover: nil)).palette
        XCTAssertEqual(info.palette.letterName, "Mornings", "a row's palette put on the page keeps the page's name")
        // The demo's mesh covers stay.
        var demo = AppLibraryItem(id: MediaId(provider: "mock", rawId: "m"), kind: .playlist, title: "A", subtitle: "",
                               palette: CoverPalette(a: .red, b: .green, c: .blue))
        demo.title = "B"
        XCTAssertNil(demo.palette.letterName)
    }

    func test_should_wearItsLetter_when_restoredFromTheCache() {
        let codec = DetailCacheCodec.subsonic(mapping)
        let item = codec.item(codec.dto(mapping.playlistItem(summary("night", cover: nil))))
        XCTAssertTrue(item.palette.showsLetter)
        let info = codec.playlist(codec.dto(mapping.playlist(PlaylistDetail(summary: summary("night", cover: nil), entries: []))))
        XCTAssertTrue(info.palette.showsLetter)
    }

    func test_should_wearItsLetter_when_appleMusicOrSpotifyGivesNoArtwork() throws {
        let apple = try XCTUnwrap(AppleMusicMapping.playlist([
            "id": "p.1", "type": "library-playlists", "attributes": ["name": "陈的歌单"],
        ]))
        XCTAssertEqual(AppleMusicMapping.playlistItem(apple).palette.letterName, "陈的歌单")
        XCTAssertTrue(AppleMusicMapping.playlistItem(apple).palette.showsLetter)
        XCTAssertTrue(AppleMusicMapping.playlist(apple, songs: []).palette.showsLetter)
        let spotify = try JSONDecoder().decode(SpotifyDTO.Playlist.self, from: Data(#"{"id":"1","name":"Road Trip"}"#.utf8))
        XCTAssertTrue(SpotifyMapping.playlistItem(spotify).palette.showsLetter)
        XCTAssertTrue(SpotifyMapping.playlist(spotify, tracks: []).palette.showsLetter)
    }

    func test_should_wearItsLetter_when_anActivityPlaylistHadNoCover() {
        func record(_ entity: ActivityEntity, cover: String?) -> ActivityRecord {
            ActivityRecord(id: UUID().uuidString, scope: "s", provider: "subsonic", entity: entity, action: .visited,
                           entityId: "\(entity.rawValue)-1", title: "night", subtitle: "", coverKey: cover, songId: nil, albumId: nil,
                           artistId: nil, timestamp: 1)
        }
        func pick(_ r: ActivityRecord) -> CoverPalette? {
            HomeHistory.activityPicks([r]) { id, snap in LibraryStore.snapshotAlbum(id, snap, mapping: self.mapping) }.first?.album.palette
        }
        XCTAssertEqual(pick(record(.playlist, cover: nil))?.showsLetter, true, "never its id's cover: an empty one's is a stock picture")
        XCTAssertNotNil(pick(record(.playlist, cover: "pl-1"))?.cover)
        XCTAssertNotNil(pick(record(.album, cover: nil))?.cover)
        XCTAssertNil(pick(record(.album, cover: nil))?.letterName)
    }

    // MARK: The widget

    func test_should_carryTheLetterCover_toContinuePlaying() throws {
        let letter = WidgetPublisher.letterCover("night", file: "a.png", fileDark: "b.png")
        let light = LetterCover.colors("N", scheme: .brand(dark: false)).backdrop
        XCTAssertEqual(Int(letter.backdrop), CoverScheme.argb(of: light))
        let play = WidgetSnapshot.Play(entity: .playlist, provider: "subsonic", id: "pl", title: "night", subtitle: "",
                                       cover: nil, spotify: false, letterCover: letter)
        let s = WidgetSnapshot(account: "p", play: [play], memories: [], neutral: .fallback)
        XCTAssertEqual(WidgetStore.decode(try WidgetStore.encode(s)), s)
        XCTAssertEqual(PlayHero(s)?.letterCover, letter)
        // One letter, one pair of files.
        XCTAssertEqual(WidgetPublisher.letterCoverName("night", dark: false), WidgetPublisher.letterCoverName("Nova", dark: false))
        XCTAssertNotEqual(WidgetPublisher.letterCoverName("night", dark: false), WidgetPublisher.letterCoverName("night", dark: true))
        // A snapshot written before letter covers still reads.
        var old = try XCTUnwrap(JSONSerialization.jsonObject(with: WidgetStore.encode(s)) as? [String: Any])
        old["play"] = (old["play"] as? [[String: Any]])?.map { $0.filter { $0.key != "letterCover" } }
        XCTAssertNil(WidgetStore.decode(try JSONSerialization.data(withJSONObject: old))?.play.first?.letterCover)
    }

    // MARK: Looks

    private func pixel(_ image: UIImage, _ x: Int, _ y: Int) throws -> Int {
        let (pixels, w, _) = try XCTUnwrap(CoverSeed.argbPixels(of: XCTUnwrap(image.cgImage)))
        return Int(pixels[y * w + x])
    }

    private func close(_ a: Int, _ b: Int) -> Bool { [16, 8, 0].allSatisfy { abs(((a >> $0) & 0xFF) - ((b >> $0) & 0xFF)) <= 3 } }

    func test_should_drawTheFaceAndTheLetter() throws {
        for dark in [false, true] {
            for name in names {
                let image = try XCTUnwrap(LetterCover.image(name, dark: dark))
                let colors = LetterCover.colors(LetterCover.letter(name), scheme: LetterTheme.shared.scheme(dark: dark))
                XCTAssertTrue(close(try pixel(image, 8, 8), CoverScheme.argb(of: colors.face)), "\(name)'s face")
                let (pixels, _, _) = try XCTUnwrap(CoverSeed.argbPixels(of: XCTUnwrap(image.cgImage)))
                let ink = CoverScheme.argb(of: colors.ink)
                let inked = pixels.count { close(Int($0), ink) }
                XCTAssertGreaterThan(inked, 300, "\(name)'s letter or glyph")
            }
        }
    }

    private func item(_ name: String) -> AppLibraryItem { mapping.playlistItem(summary(name, cover: nil)) }

    private struct Sheet: View {
        var items: [AppLibraryItem]
        @Environment(\.colorScheme) private var colorScheme

        var body: some View {
            VStack(alignment: .leading, spacing: 24) {
                HStack(spacing: 16) {
                    ForEach(items, id: \.title) { i in
                        VStack(alignment: .leading, spacing: 6) {
                            EntityBackdrop(entity: .playlist, palette: i.palette, seed: 3, size: 120)
                            Text(verbatim: i.title).font(.gsf(13, .medium)).foregroundStyle(Yoin.ink).lineLimit(1)
                        }
                        .frame(width: 120)
                    }
                }
                HStack(spacing: 16) {
                    ForEach(items, id: \.title) { i in
                        LibraryCover(entity: .playlist, palette: i.palette, seed: 3, stroke: .black, settledSide: 72)
                            .frame(width: 72, height: 72)
                    }
                    ForEach(items, id: \.title) { i in
                        CoverArt(palette: i.palette, cornerRadius: 4).frame(width: 36, height: 36)
                    }
                }
            }
            .padding(24)
            .background(Yoin.surface)
        }
    }

    func test_should_renderCovers_when_asked() throws {
        guard let dir = ProcessInfo.processInfo.environment["LETTER_RENDERS"], !dir.isEmpty else {
            throw XCTSkip("Set TEST_RUNNER_LETTER_RENDERS to keep the renders")
        }
        let out = URL(fileURLWithPath: dir)
        try FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
        for dark in [false, true] {
            let mode = dark ? "dark" : "light"
            func write(_ view: some View, _ name: String) throws {
                let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 760, height: 300))
                window.overrideUserInterfaceStyle = dark ? .dark : .light
                let r = ImageRenderer(content: view.environment(\.colorScheme, dark ? .dark : .light))
                r.scale = 2
                try XCTUnwrap(r.uiImage?.pngData()).write(to: out.appendingPathComponent("letter-\(name)-\(mode).png"))
            }
            try write(Sheet(items: names.map(item)), "covers")

            // Continue playing: resuming a playlist with no cover, recents with letter covers.
            func letter(_ name: String) throws -> WidgetSnapshot.LetterCover {
                let files = try [false, true].map { d in
                    let url = FileManager.default.temporaryDirectory.appendingPathComponent(WidgetPublisher.letterCoverName(name, dark: d))
                    try XCTUnwrap(WidgetPublisher.letterCoverImage(name, dark: d)?.pngData()).write(to: url)
                    return url.path
                }
                return WidgetPublisher.letterCover(name, file: files[0], fileDark: files[1])
            }
            let play = try names.map { n in
                WidgetSnapshot.Play(entity: .playlist, provider: "subsonic", id: n, title: n, subtitle: "Playlist", cover: nil,
                                    spotify: false, letterCover: try letter(n))
            }
            let snapshot = WidgetSnapshot(account: "p", play: play, memories: [], neutral: .fallback)
            for (name, family, size) in [("small", WidgetFamily.systemSmall, CGSize(width: 170, height: 170)),
                                         ("medium", .systemMedium, CGSize(width: 364, height: 170)),
                                         ("large", .systemLarge, CGSize(width: 364, height: 382))] {
                let entry = SnapshotEntry(date: .now, snapshot: snapshot)
                try write(ContinuePlayingWidgetView(entry: entry, familyOverride: family)
                    .environment(\.widgetLookOverride, WidgetLook())
                    .padding(16)
                    .frame(width: size.width, height: size.height)
                    .background(dark ? Color(white: 0.11) : .white), "widget-\(name)")
            }
        }
    }
}
