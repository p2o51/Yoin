import SwiftUI
import XCTest
import YoinShared
@testable import Yoin

/// Tide codes on iOS (YOI-246): the golden IDs (shared/src/commonTest/resources/golden/tide-code-content.json) as iOS
/// draws them, every share image read back by the shared reader, and where a song's code and a code's link come from.
@MainActor
final class TideCodeTests: XCTestCase {
    private struct Golden: Decodable {
        struct Code: Decodable { var kind: String?; var number: String?; var id: String; var slots: String }
        var known: [Code]
        var unknown: [Code]
    }

    private static let golden: Golden = {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("shared/src/commonTest/resources/golden/tide-code-content.json")
        return try! JSONDecoder().decode(Golden.self, from: Data(contentsOf: url))
    }()

    private func read(_ image: UIImage?) -> Int64? { image?.cgImage.flatMap { InboxPictureReader.tide(in: $0) } }

    private func code(_ id: Int64, ink: Color = .black, paper: Color = .white) -> UIImage? {
        let renderer = ImageRenderer(content: ShareTideCode(id: id, ink: ink).padding(40).background(paper))
        renderer.scale = 4
        renderer.isOpaque = true
        return renderer.uiImage
    }

    // MARK: The format

    func test_should_drawTheGoldenCodes_andReadThemBack() throws {
        XCTAssertGreaterThanOrEqual(Self.golden.known.count, 7)
        for v in Self.golden.known {
            let id = try XCTUnwrap(Int64(v.id)), number = try XCTUnwrap(v.number)
            let kind = try XCTUnwrap(TideCodeKind.entries.first { $0.name.lowercased() == v.kind?.lowercased() })
            XCTAssertEqual(TideCodeContent.companion.of(kind: kind, number: number)?.id, id, number)
            XCTAssertEqual(TideCodeContent.companion.read(id: id)?.number, Int64(number))
            XCTAssertEqual(slots(id), v.slots, number)
            let layout = TideCode.shared.encode(id: id, format: .v2)
            XCTAssertEqual(layout.dots.count, v.slots.filter { $0 == "1" }.count, number)
            // Every dot is inked where the layout has it, on a code drawn at the layout's own size.
            let path = TideCodeShape(id: id).path(in: CGRect(x: 0, y: 0, width: TideCode.shared.V2_WIDTH, height: TideCode.shared.HEIGHT))
            for dot in layout.dots { XCTAssertTrue(path.contains(CGPoint(x: dot.x, y: dot.y), eoFill: true), "\(number) \(dot.x) \(dot.y)") }
            XCTAssertEqual(read(code(id)), id, number)
        }
    }

    /// A code of a kind this Yoin doesn't know reads as none.
    func test_should_passOverCodesItDoesntKnow() throws {
        for v in Self.golden.unknown {
            let id = try XCTUnwrap(Int64(v.id))
            XCTAssertNil(TideCodeContent.companion.read(id: id), v.id)
            guard id >= 0, id <= TideCode.shared.MAX_ID else { continue }
            XCTAssertEqual(slots(id), v.slots, v.id)
            XCTAssertNil(read(code(id)), v.id)
        }
        XCTAssertNil(TideCodeContent.companion.of(kind: .song, number: "i.abc"))
    }

    private func slots(_ id: Int64) -> String {
        let bits = TideCode.shared.slotBits(id: id, format: .v2)
        return (0..<bits.size).map { bits.get(index: $0) ? "1" : "0" }.joined()
    }

    /// The mark a card wears is the reader's own drawing, and in the same place with a code as without.
    func test_should_drawTheReadersMark() {
        let square = CGRect(x: 0, y: 0, width: 1024, height: 1024)
        let want = YoinMarkPaths.parse(TideMark.shared.PATH).applying(CGAffineTransform(translationX: 0, y: -44))
        let got = YoinMonochromeMark().path(in: square)
        XCTAssertEqual(got.boundingRect.minX, want.boundingRect.minX, accuracy: 0.01)
        XCTAssertEqual(got.boundingRect.maxY, want.boundingRect.maxY, accuracy: 0.01)
        XCTAssertEqual(got.description, want.description)
        let box = CGRect(x: 0, y: 0, width: 100, height: 44)
        let mark = TideCodeShape(id: nil).path(in: box).description
        XCTAssertTrue(TideCodeShape(id: 34_359_738_369).path(in: box).description.hasPrefix(mark))
    }

    // MARK: The images

    private static let songs = ["1440316771", "6817316271", "1", "34359738367", "905414520", "1799612347", "281920491"]

    private static func render(code: Int64?, translations: Bool = true, long: Bool = false) -> ShareRender {
        let labels = ShareStrings.aboutLabels()
        let title = long ? "Every Lantern We Left Burning on the Harbour Wall (Live at the Paper Theatre)" : "他夏了夏天"
        let song = ShareSong(songId: "s", title: title, artist: long ? "The Paper Lamps & Kite Season" : "苏打绿",
                             coverArtUrl: nil, albumName: "夏/狂热", durationMs: 305_000)
        let lyrics = ShareLyrics(lines: [
            ShareContentBuilder.line(text: "占位的第一行歌詞在這裡", startMs: 226_800, translation: translations ? "A first line, made up" : nil),
            ShareContentBuilder.line(text: "占位的第二行歌詞也在", startMs: 230_700, translation: translations ? "And a second one" : nil),
        ], passageStarts: [], showTranslation: translations)
        let about = ShareAbout(credits: [
            ShareCredit(label: labels.lyricist, value: "Kiri Ono", ai: false, fact: false),
            ShareCredit(label: labels.producer, value: "Marlow Vane", ai: true, fact: false),
            ShareCredit(label: labels.year, value: "2009", ai: false, fact: true),
        ], heading: labels.review, paragraph: "一段占位的背景介绍：收录在哪张专辑、写的是什么、和谁有关。两三句话，由 AI 整理。")
        let note = ShareNote(noteId: "n1", content: "最后一段鼓整个打开，**一口气走上了星空**。\n- 每次下班走出地铁\n- [x] 刚好听到这里",
                             positionMs: KotlinLong(value: 226_000), createdAt: 1_784_390_400_000)
        // A cover full of dots and lines: nothing on it may read as a code.
        let cover = ImageRenderer(content: ZStack {
            LinearGradient(colors: [.purple, .orange], startPoint: .top, endPoint: .bottom)
            Path { p in for i in 0..<40 { p.addEllipse(in: CGRect(x: (i % 8) * 12 + 3, y: (i / 8) * 18 + 6, width: 5, height: 5)) } }.fill(.white)
        }.frame(width: 96, height: 96)).uiImage
        return ShareRender(content: ShareCardContent(song: song, lyrics: lyrics, about: about, note: note), aiName: "Gemini",
                           cover: cover, tideCode: code)
    }

    private struct Shot { var name: String; var image: ShareImage; var id: Int64? }

    /// Every layout, Card and Story; [all]: in light and dark, each of the tab's tones.
    private func shots(all: Bool, code: Bool) throws -> [Shot] {
        var out: [Shot] = [], n = 0
        for layout in ShareLayout.entries {
            for format in [ShareFormat.card, .story] {
                let tones = YoinShareCards.shared.tones(tab: layout.tab)
                let looks = [false, true].flatMap { dark in tones.map { (dark, $0) } }
                for (dark, tone) in all ? looks : [looks[n * 3 % looks.count]] {
                    let number = Self.songs[n % Self.songs.count]
                    let id = code ? try XCTUnwrap(TideCodeContent.companion.of(kind: .song, number: number)).id : nil
                    let seed = [Color(red: 0.36, green: 0.42, blue: 0.75), Color(red: 0.72, green: 0.3, blue: 0.2), Color(red: 0.2, green: 0.5, blue: 0.3)][n % 3]
                    let render = Self.render(code: id, translations: n % 2 == 0, long: n % 5 == 4)
                    out.append(Shot(name: "\(layout.name)-\(format.name)-\(tone.name)-\(dark ? "dark" : "light")--\(id.map { "h\(format == .card || layout.storyIsPoster ? 22 : 28)--\($0)" } ?? "none")",
                                    image: ShareImage(render: render, layout: layout, format: format, tone: tone,
                                                      scheme: CoverScheme(seed: seed, dark: dark)), id: id))
                    n += 1
                }
            }
        }
        return out
    }

    /// Each exported image gives back exactly its code, and none when it has none. `TIDE_CARDS_DIR`: every tone, light and
    /// dark, written there too (they are read in a Release build and through the chat pipelines: docs/tidecode-prototype.md).
    func test_should_readBackEveryExportedImage() throws {
        let dir = ProcessInfo.processInfo.environment["TIDE_CARDS_DIR"].map { URL(fileURLWithPath: $0) }
        if let dir { try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true) }
        for code in [true, false] {
            // Without codes, every fifth is enough here: a Debug build takes seconds over each.
            for (n, shot) in try shots(all: dir != nil, code: code).enumerated() where code || dir != nil || n % 5 == 0 {
                try autoreleasepool {
                    let png = try XCTUnwrap(ShareExport.png(shot.image), shot.name)
                    if let dir { return try png.write(to: dir.appendingPathComponent("\(shot.name).png")) }
                    let image = try XCTUnwrap(InboxPictureReader.upright(png, side: InboxPictureReader.maxSide))
                    XCTAssertEqual(InboxPictureReader.tide(in: image), shot.id, shot.name)
                }
            }
        }
    }

    /// A code found late changes the brand alone: the image keeps its size, but for the poster whose song needs the row.
    func test_should_keepItsSize_whenACodeComesIn() throws {
        let id = try XCTUnwrap(TideCodeContent.companion.of(kind: .song, number: "1440316771")).id
        for layout in ShareLayout.entries {
            func height(_ code: Int64?) -> CGFloat {
                ShareExport.logicalHeight(ShareImage(render: Self.render(code: code), layout: layout, format: .card, tone: .soft,
                                                     scheme: CoverScheme(seed: .blue, dark: false)))
            }
            XCTAssertEqual(height(id), height(nil), accuracy: 0.5, layout.name)
        }
    }

    // MARK: Where a code comes from

    private actor Catalogue {
        var asked: [String] = []
        var status = 200
        func answer(_ path: [String]) -> (status: Int, body: String?) {
            asked.append(path.joined(separator: "/"))
            let song = #"{"id":"4242","attributes":{"name":"Glass Harbour","artistName":"The Paper Lamps","durationInMillis":200500,"isrc":"JPAB02100001","artwork":{"url":"https://art.example/{w}x{h}.jpg"}}}"#
            guard status == 200 else { return (status, nil) }
            return (200, path.contains("search") ? #"{"results":{"songs":{"data":[\#(song)]}}}"# : #"{"data":[\#(song)]}"#)
        }
        func set(_ status: Int) { self.status = status }
    }

    private let song = ShareSong(songId: TideCodes.songId(provider: "subsonic", id: "7"), title: "Glass Harbour",
                                 artist: "The Paper Lamps", coverArtUrl: nil, albumName: "", durationMs: 200_000)
    private let id42 = (Int64(1) << 35) | 4242

    private func codes(_ catalogue: Catalogue, enabled: Bool = true, isrc: String? = nil) -> TideCodes {
        TideCodes(catalog: { path, _ in await catalogue.answer(path) }, storefront: { "jp" }, enabled: { enabled },
                  track: { _ in TideCodes.Known(isrc: isrc, explicit: nil) })
    }

    func test_should_findASongsCode_onceAndForAll() async {
        let catalogue = Catalogue()
        let codes = codes(catalogue)
        XCTAssertNil(codes.known(song))
        let found = await codes.code(for: song)
        XCTAssertEqual(found, id42)
        XCTAssertEqual(codes.known(song), id42)
        let again = await codes.code(for: song), asked = await catalogue.asked
        XCTAssertEqual(again, id42)
        XCTAssertEqual(asked, ["jp/search"])
        let byIsrc = Catalogue()
        _ = await self.codes(byIsrc, isrc: "JPAB02100001").code(for: song)
        let isrcAsked = await byIsrc.asked
        XCTAssertEqual(isrcAsked, ["jp/songs"])
    }

    func test_should_knowAnAppleMusicSong_withoutAsking() async {
        let catalogue = Catalogue()
        let own = ShareSong(songId: TideCodes.songId(provider: AppleMusicMapping.provider, id: "4242"), title: "T", artist: "A",
                            coverArtUrl: nil, albumName: "", durationMs: 0)
        XCTAssertEqual(codes(catalogue).known(own), id42)
        let asked = await catalogue.asked
        XCTAssertTrue(asked.isEmpty)
    }

    func test_should_beNoCode_offline_andAskAgainLater() async {
        let catalogue = Catalogue()
        await catalogue.set(0)
        let codes = codes(catalogue)
        let offline = await codes.code(for: song), link = await codes.link(id42)
        XCTAssertNil(offline)
        XCTAssertNil(link)
        await catalogue.set(200)
        let later = await codes.code(for: song)
        XCTAssertEqual(later, id42)
    }

    func test_should_openACodesSong_asItsAppleMusicLink() async throws {
        let link = await codes(Catalogue()).link(id42)
        XCTAssertEqual(link, "https://music.apple.com/jp/song/4242")
        XCTAssertEqual(OpenInLink.findFirst(try XCTUnwrap(link))?.kind, .track)
        let off = Catalogue()
        let none = await codes(off, enabled: false).link(id42), code = await codes(off, enabled: false).code(for: song)
        XCTAssertNil(none)
        XCTAssertNil(code)
        let asked = await off.asked
        XCTAssertTrue(asked.isEmpty, "Apple Music's links turned off: nothing is looked up")
    }

    func test_should_sayWhatACodeNames_withItsArtistAndCover() async throws {
        let found = try await codes(Catalogue()).find(id42)
        let item = try XCTUnwrap(found)
        XCTAssertEqual(item.url, "https://music.apple.com/jp/song/4242")
        XCTAssertEqual(item.metadata.kind, .track)
        XCTAssertEqual(item.metadata.title, "Glass Harbour")
        XCTAssertEqual(item.metadata.artist, "The Paper Lamps")
        XCTAssertEqual(item.metadata.artworkUrl?.absoluteString, "https://art.example/600x600.jpg")
    }

    /// No store has the number: nothing. Not reached: an error, so that it can be asked again.
    func test_should_tellANumberNoStoreHas_fromOneNotLookedUp() async throws {
        let catalogue = Catalogue()
        let codes = codes(catalogue)
        await catalogue.set(404)
        let none = try await codes.find(id42)
        XCTAssertNil(none)
        for status in [0, 429, 503] {
            await catalogue.set(status)
            do {
                let found = try await codes.find(id42)
                XCTFail("\(status): \(String(describing: found))")
            } catch { XCTAssertTrue(error is TideCodes.Unreached, "\(status): \(error)") }
        }
        await catalogue.set(200)
        let later = try await codes.find(id42), off = try await self.codes(catalogue, enabled: false).find(id42)
        XCTAssertNotNil(later)
        XCTAssertNil(off)
    }
}
