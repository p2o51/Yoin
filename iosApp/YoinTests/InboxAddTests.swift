import AVFoundation
import SwiftUI
import XCTest
import YoinShared
@testable import Yoin

/// The Inbox's add panel (Inbox v3): the panel's own geometry and springs, what each way in comes to, the camera's
/// sightings, and the entry flying to its place.
@MainActor
final class InboxAddTests: XCTestCase {
    // MARK: The panel

    private let phone = AddSpace(width: 402, height: 874, top: 62, start: 0, floor: 874)
    private let fab = AddRect(322, 700, 64, 64, 20)

    func test_should_growFromTheButton_itsLowerTrailingCornerHolding() {
        let places = AddPlaces(button: fab, space: phone, layout: AddLayout(stage: .menu))
        var shut = AddMoment()
        shut.height = places.panel.h
        let start = places.frame(resting: fab, shut)
        XCTAssertEqual(start.ground.cgRect, fab.cgRect, "closed, the panel is its button")
        shut.open = 1
        let open = places.frame(resting: fab, shut)
        XCTAssertEqual(open.ground.right, fab.right + 8, accuracy: 0.01)
        XCTAssertEqual(open.ground.bottom, fab.bottom + 8, accuracy: 0.01)
        XCTAssertLessThanOrEqual(open.ground.w, AddPanelMetrics.maxWidth)
    }

    func test_should_putPhotosOverTheCamera_andARoundAudioOverATallListen() throws {
        let k = AddPlaces(button: fab, space: phone, layout: AddLayout(stage: .menu)).keys
        let camera = try XCTUnwrap(k[AddKey.camera.rawValue]), photos = try XCTUnwrap(k[AddKey.photos.rawValue])
        let listen = try XCTUnwrap(k[AddKey.listen.rawValue]), audio = try XCTUnwrap(k[AddKey.audio.rawValue])
        XCTAssertEqual(photos.bottom + AddPanelMetrics.meetGap, camera.y, accuracy: 0.01)
        XCTAssertEqual(photos.x, camera.x)
        XCTAssertEqual(audio.w, audio.h, accuracy: 0.01)
        XCTAssertGreaterThan(listen.h, audio.h)
        XCTAssertGreaterThan(audio.x, photos.right)
        XCTAssertGreaterThan(listen.y, audio.bottom)
    }

    func test_should_staySmallEnough_whateverTheWindow() {
        for space in [phone, AddSpace(width: 874, height: 402, top: 0, start: 62, floor: 402),
                      AddSpace(width: 874, height: 402, top: 0, start: 62, floor: 180),
                      AddSpace(width: 320, height: 1133, top: 24, start: 0, floor: 1133)] {
            let button = AddRect(space.width - 80, space.height - 140, 64, 64, 20)
            for stage in [AddStage.menu, .camera, .listen, .rows, .page, .new, .shot] {
                let p = AddPlaces(button: button, space: space, layout: AddLayout(stage: stage, rows: 192))
                XCTAssertGreaterThanOrEqual(p.panel.y, space.top - 0.5, "\(space) \(stage)")
                XCTAssertGreaterThanOrEqual(p.panel.x, space.start - 0.5, "\(space) \(stage)")
                XCTAssertLessThanOrEqual(p.panel.bottom, space.floor + 0.5, "\(space) \(stage)")
            }
        }
    }

    private func panel(_ stage: AddStage = .menu) -> AddPanelState {
        let state = AddPanelState()
        state.setButton(fab, mirrored: false)
        state.setSpace(width: phone.width, height: phone.height, top: phone.top, start: 0)
        state.apply(AddPanelSpec(open: true, layout: AddLayout(stage: stage)))
        return state
    }

    private func run(_ state: AddPanelState, _ seconds: Double) { for _ in 0..<Int(seconds * 120) { state.advance(1.0 / 120) } }

    func test_should_turnBackMidWay_withoutAJump() throws {
        let state = panel()
        run(state, 0.12)
        let before = try XCTUnwrap(state.frame).ground
        XCTAssertGreaterThan(state.now.moment.open, 0.05)
        XCTAssertLessThan(state.now.moment.open, 1)
        var closed = false
        state.onClosed = { closed = true }
        state.apply(AddPanelSpec(open: false, layout: AddLayout(stage: .menu)))
        let after = try XCTUnwrap(state.frame).ground
        XCTAssertEqual(before.w, after.w, accuracy: 0.5, "it turns round where it is")
        run(state, 0.05)
        // …and round once more.
        state.apply(AddPanelSpec(open: true, layout: AddLayout(stage: .menu)))
        run(state, 2)
        XCTAssertEqual(state.now.moment.open, 1, accuracy: 0.01)
        XCTAssertFalse(closed, "opened again before it was its button")
        state.apply(AddPanelSpec(open: false, layout: AddLayout(stage: .menu)))
        run(state, 3)
        XCTAssertTrue(closed)
        XCTAssertEqual(try XCTUnwrap(state.frame).ground.cgRect, fab.cgRect)
    }

    func test_should_waitForTheFlight_beforeItIsItsButtonAgain() {
        let state = panel()
        run(state, 1)
        var closed = 0
        state.onClosed = { closed += 1 }
        state.apply(AddPanelSpec(open: false, layout: AddLayout(stage: .menu), busy: true))
        run(state, 3)
        XCTAssertEqual(closed, 0, "something is still flying from it")
        state.apply(AddPanelSpec(open: false, layout: AddLayout(stage: .menu)))
        run(state, 0.1)
        XCTAssertEqual(closed, 1)
    }

    func test_should_followTheBackGesture_andSpringOutAgain() {
        let state = panel()
        run(state, 1)
        state.back(1, stepsBack: false)
        XCTAssertEqual(state.now.moment.open, 0.55, accuracy: 0.001)
        state.backCancelled()
        run(state, 2)
        XCTAssertEqual(state.now.moment.open, 1, accuracy: 0.01)
        state.back(1, stepsBack: true)
        XCTAssertEqual(state.now.moment.open, 1, accuracy: 0.01, "over the results page only that steps back")
        XCTAssertEqual(state.now.peek, 1)
    }

    func test_should_closeOnlyWhenPulledFarOrFast() {
        let state = panel()
        state.pull(60)
        XCTAssertFalse(state.letGo(speed: 0))
        state.pull(90)
        XCTAssertTrue(state.letGo(speed: 0))
        state.pull(30)
        XCTAssertTrue(state.letGo(speed: 900))
        state.pull(-200)
        XCTAssertFalse(state.letGo(speed: -900), "up is damped, and never closes")
    }

    func test_should_notTapWhatAPullStartedOn() async {
        let state = panel()
        var taps = 0
        state.tap { taps += 1 }
        state.pull(90)
        state.tap { taps += 1 }
        _ = state.letGo(speed: 0)
        state.tap { taps += 1 }
        XCTAssertEqual(taps, 1, "the lift that ends a pull is no tap")
        try? await Task.sleep(for: .milliseconds(20))
        state.tap { taps += 1 }
        XCTAssertEqual(taps, 2)
    }

    /// The page puts its button over the keyboard as well; the panel, which goes over it itself, must not go up twice.
    func test_should_holdTheButtonsPlace_whileThePageMovesItOverTheKeyboard() throws {
        let state = panel(.new)
        AddPanelHost.shared.show(state)
        run(state, 0.1)
        let before = try XCTUnwrap(state.frame).ground
        let raised = fab.moved(-290)
        state.setButton(raised, mirrored: false)
        XCTAssertEqual(try XCTUnwrap(state.frame).ground, before)
        state.setButton(fab, mirrored: false)
        state.setButton(raised, mirrored: false)
        AddPanelHost.shared.hide(state)
        XCTAssertNotEqual(try XCTUnwrap(state.frame).ground, before, "back in the page, the button is where the page has it")
    }

    func test_should_fadeInsteadOfGrow_underReduceMotion() {
        let state = AddPanelState()
        state.reduced = true
        state.setButton(fab, mirrored: false)
        state.setSpace(width: phone.width, height: phone.height, top: phone.top, start: 0)
        state.apply(AddPanelSpec(open: true, layout: AddLayout(stage: .menu)))
        XCTAssertEqual(state.now.moment.open, 1)
        XCTAssertLessThan(state.now.veil, 0.1)
        run(state, 1)
        XCTAssertEqual(state.now.veil, 1, accuracy: 0.01)
    }

    /// Library opened on another view: the button isn't there, and comes with the Inbox, before any panel was ever open.
    func test_should_bringTheButton_beforeItWasEverOpened() {
        let state = AddPanelState(away: true)
        state.setButton(fab, mirrored: false)
        XCTAssertEqual(state.now.away, 1)
        state.setAway(false)
        run(state, 1)
        XCTAssertEqual(state.now.away, 0, accuracy: 0.01)
        state.pressButton(true)
        run(state, 0.3)
        XCTAssertGreaterThan(state.now.moment.buttonPressed, 0.5)
    }

    func test_should_mirrorTheWholePanel_rightToLeft() {
        let state = AddPanelState()
        state.setButton(fab, mirrored: true)
        state.setSpace(width: phone.width, height: phone.height, top: phone.top, start: 0)
        XCTAssertEqual(state.facing(fab).x, phone.width - fab.right)
    }

    // MARK: Codes

    func test_should_takeAnAlbumsBarcode_beforeAMusicLink_andNothingElse() {
        let link = "https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa"
        XCTAssertEqual(InboxPictureCode.of([(link, true), ("0724385522925", false)]), .barcode("0724385522925"))
        XCTAssertEqual(InboxPictureCode.of([(" \(link) ", true)]), .link(link))
        XCTAssertNil(InboxPictureCode.of([("https://example.com/menu", true)]), "a QR code that says anything else is no code")
        XCTAssertNil(InboxPictureCode.of([("0724385522925", true)]))
        XCTAssertNil(InboxPictureCode.of([("12345", false)]))
    }

    func test_should_readABarcode_offAPicture() async throws {
        let image = InboxAddDemo.scene("album", size: CGSize(width: 1200, height: 1200))
        let read = await InboxPictureReader.code(in: try XCTUnwrap(image.jpegData(compressionQuality: 0.9)))
        XCTAssertEqual(read, .barcode("0724385522925"))
        let page = InboxAddDemo.scene("page", size: CGSize(width: 1200, height: 1200))
        let none = await InboxPictureReader.code(in: try XCTUnwrap(page.jpegData(compressionQuality: 0.9)))
        XCTAssertNil(none)
    }

    func test_should_holdACode_withALittleAir_neverMoreThanAnEighthTurned() throws {
        let size = CGSize(width: 300, height: 400)
        let flat = try XCTUnwrap(InboxBracketPose.around([.init(x: 0.25, y: 0.25), .init(x: 0.75, y: 0.25),
                                                          .init(x: 0.75, y: 0.5), .init(x: 0.25, y: 0.5)], size))
        XCTAssertEqual(flat, InboxBracketPose(x: 0, y: -50, w: 182, h: 132))
        // The same code seen a quarter turned.
        let turned = try XCTUnwrap(InboxBracketPose.around([.init(x: 0.75, y: 0.25), .init(x: 0.75, y: 0.5),
                                                            .init(x: 0.25, y: 0.5), .init(x: 0.25, y: 0.25)], size))
        XCTAssertEqual(turned.tilt, 0, accuracy: 0.01)
        XCTAssertEqual(turned.w, 182, accuracy: 0.01)
        XCTAssertNil(InboxBracketPose.around([.zero], size))
    }

    // MARK: The camera's frames

    /// A camera frame with a tide code [wide] across its middle, [row] bytes a line.
    private func frame(_ width: Int, _ height: Int, code id: Int64, wide: CGFloat, row: Int) throws -> [UInt8] {
        var bytes = [UInt8](repeating: 0, count: row * height)
        let context = try XCTUnwrap(CGContext(data: &bytes, width: width, height: height, bitsPerComponent: 8, bytesPerRow: row,
                                              space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue))
        context.setFillColor(gray: 0.85, alpha: 1)
        context.fill(CGRect(x: 0, y: 0, width: width, height: height))
        context.translateBy(x: 0, y: CGFloat(height))
        context.scaleBy(x: 1, y: -1)
        let w = CGFloat(width) * wide, h = w / TideCodeShape.aspect(id)
        context.addPath(TideCodeShape(id: id).path(in: CGRect(x: (CGFloat(width) - w) / 2, y: (CGFloat(height) - h) / 2, width: w, height: h)).cgPath)
        context.setFillColor(gray: 0.15, alpha: 1)
        context.fillPath(using: .evenOdd)
        return bytes
    }

    func test_should_readTheFramesPart_thatTheViewfinderShows() throws {
        // An upright frame in the upright viewfinder loses a little above and below, a flat one its sides.
        let upright = try XCTUnwrap(InboxFrame.shown(width: 1200, height: 1600, view: 1 / 1.2))
        XCTAssertTrue(upright == (0, 80, 1200, 1440), "\(upright)")
        let flat = try XCTUnwrap(InboxFrame.shown(width: 1600, height: 1200, view: 1 / 1.2))
        XCTAssertTrue(flat == (300, 0, 1000, 1200), "\(flat)")
        XCTAssertTrue(try XCTUnwrap(InboxFrame.shown(width: 1600, height: 1200, view: 0)) == (0, 0, 1600, 1200), "not laid out yet: all of it")
        XCTAssertNil(InboxFrame.shown(width: 0, height: 0, view: 1))
    }

    func test_should_countEveryPixelIn_whenAFrameIsMadeSmaller() throws {
        // Lines a pixel wide: every second pixel alone would be all black or all white.
        let w = 2560, h = 64
        let lines = (0..<w * h).map { UInt8($0 % w % 2 == 0 ? 0 : 200) }
        let small = try XCTUnwrap(InboxFrame(lines, width: w, height: h, row: w, view: 0, widest: 1280))
        XCTAssertEqual(small.width, 1280)
        XCTAssertEqual(small.height, 32)
        let middle = small.luma[small.width * 16 + 100..<small.width * 16 + 1100]
        XCTAssertEqual(Double(middle.reduce(0) { $0 + Int($1) }) / 1000, 100, accuracy: 6)
        XCTAssertLessThan(Int(middle.max()!) - Int(middle.min()!), 40)
        // One that is small enough stays as it is.
        let same = try XCTUnwrap(InboxFrame(Array(lines[0..<w]), width: 320, height: 8, row: 320, view: 0))
        XCTAssertEqual(same.width, 320)
        XCTAssertEqual(same.luma, Array(lines[0..<w]))
    }

    /// As the live camera reads it: twice the same, and placed where the viewfinder shows it.
    func test_should_readATideCode_offACameraFrame() throws {
        let id = TideCodeContent(kind: .song, number: 4242).id
        for (w, h) in [(1512, 2016), (2016, 1512)] {
            let row = w + 64
            let bytes = try frame(w, h, code: id, wide: 0.2, row: row)
            let scanner = TideScanner(reticle: 1, middleToo: false)
            let seen = try XCTUnwrap(InboxFrame(bytes, width: w, height: h, row: row, view: 1 / 1.2))
            XCTAssertNil(scanner.offer(frame: InboxPictureReader.gray(seen.luma, width: seen.width, height: seen.height)), "once is not enough")
            let read = try XCTUnwrap(scanner.offer(frame: InboxPictureReader.gray(seen.luma, width: seen.width, height: seen.height)))
            XCTAssertEqual(read.id, id)
            let corners = seen.across(read.corners.map(\.doubleValue))
            let shown = CGFloat(try XCTUnwrap(InboxFrame.shown(width: w, height: h, view: 1 / 1.2)).width)
            XCTAssertEqual(corners[1].x - corners[0].x, 0.2 * CGFloat(w) / shown, accuracy: 0.02)
            XCTAssertEqual(corners.map(\.x).reduce(0, +) / 4, 0.5, accuracy: 0.01)
            XCTAssertEqual(corners.map(\.y).reduce(0, +) / 4, 0.5, accuracy: 0.01)
        }
    }

    func test_should_zoomOnlyAsFar_asTheNearestSharpDistanceAsks() {
        func zoom(_ nearest: Int, fov: Float = 70, wide: CGFloat = 1, most: CGFloat = 16) -> CGFloat {
            InboxLiveCamera.zoom(nearest: nearest, fieldOfView: fov, wide: wide, most: most)
        }
        XCTAssertEqual(zoom(-1), 1, "unknown")
        XCTAssertEqual(zoom(100), 1, "near enough as it is")
        XCTAssertEqual(zoom(150), 1.35, accuracy: 0.01)
        XCTAssertEqual(zoom(200), 1.8, accuracy: 0.01)
        XCTAssertEqual(zoom(200, most: 1.5), 1.5)
        // One with an ultra wide lens starts where the wide one shows all it sees; the other lens focuses nearer.
        XCTAssertEqual(zoom(20, fov: 106, wide: 2), 2)
        XCTAssertEqual(zoom(-1, fov: 106, wide: 2), 2)
        XCTAssertEqual(zoom(150, fov: 106, wide: 2), 2.56, accuracy: 0.02)
    }

    func test_should_cutThePhoto_toWhatTheViewfinderShowed() throws {
        let image = InboxAddDemo.scene("page", size: CGSize(width: 800, height: 600))
        let cut = try XCTUnwrap(InboxLiveCamera.cut(try XCTUnwrap(image.jpegData(compressionQuality: 0.9)),
                                                    to: CGRect(x: 0.125, y: 0, width: 0.75, height: 1)))
        XCTAssertEqual(cut.image.size, CGSize(width: 600, height: 600))
    }

    // MARK: The ways in

    @MainActor private final class Kept {
        var drafts: [InboxDraft] = []
        var pictures: [(InboxOrigin, InboxLook?)] = []
        var together: [Int] = []
        var notices: [String] = []
        var barcodes: [String] = []
        func asked(_ code: String) { barcodes.append(code) }
    }

    private let album = BarcodeRelease(title: "OK Computer", artist: "Radiohead", year: 1997, trackCount: 12, coverUrl: nil)

    private func songs(_ titles: String...) -> InboxLook {
        InboxLook(songs: titles.map { ImageSong(key: $0, candidateTitle: $0, candidateArtist: "Kiri Ono", state: ImageSong.State.review) })
    }

    private func make(_ kept: Kept, look: InboxLook = InboxLook(), camera: InboxCameraAccess? = .granted) -> InboxAddModel {
        var doors = InboxAddModel.Doors()
        doors.add = { kept.drafts.append($0); return "e\(kept.drafts.count)" }
        doors.listed = { [] }
        doors.entry = { _ in nil }
        let album = album
        doors.barcode = { code in await kept.asked(code); return code == "0724385522925" ? album : nil }
        doors.codeIn = { _ in nil }
        doors.tideItem = { _ in nil }
        doors.lookAtPicture = { _ in look }
        doors.lookAtWords = { _ in look }
        doors.keepTogether = { kept.together.append($0.count); return true }
        doors.keepPicture = { _, origin, look in kept.pictures.append((origin, look)); return "p\(kept.pictures.count)" }
        doors.notice = { kept.notices.append($0) }
        doors.songPalette = { AppleMusicMapping.palette(nil, key: $0.key) }
        doors.camera = InboxCameraDoor(access: { camera }, ask: { true }, make: { InboxStillCamera("page") })
        return InboxAddModel(doors: doors)
    }

    private func settle(_ ms: Int = 60) async {
        for _ in 0..<20 { await Task.yield() }
        try? await Task.sleep(for: .milliseconds(ms))
    }

    private var photo: InboxShotPicture {
        let image = InboxAddDemo.scene("page", size: CGSize(width: 300, height: 300))
        return InboxShotPicture(data: image.jpegData(compressionQuality: 0.8)!, image: image)
    }

    func test_should_turnTheShutterIntoTheAlbumsPlus_whenABarcodeIsSeen() async {
        let kept = Kept()
        let model = make(kept)
        model.open(.image)
        XCTAssertEqual(model.mode, .camera)
        model.onSight(.barcode("0724385522925"))
        XCTAssertEqual(model.sight, .looking(.barcode("0724385522925")))
        await settle()
        guard case .found(_, let hit) = model.sight else { return XCTFail("\(model.sight)") }
        XCTAssertEqual(hit.title, "OK Computer")
        XCTAssertTrue(kept.drafts.isEmpty, "seeing it adds nothing")
        // Seen again, it is known.
        model.onSight(nil)
        XCTAssertEqual(model.sight, .none)
        model.onSight(.barcode("0724385522925"))
        XCTAssertEqual(kept.barcodes.count, 1)
        model.takeSight()
        XCTAssertEqual(kept.drafts.map(\.upc), ["0724385522925"])
        XCTAssertEqual(kept.drafts.first?.origin, .scanned)
        XCTAssertTrue(model.leaving)
        XCTAssertTrue(model.awaits("e1"), "it flies to its place")
    }

    func test_should_staySimplyAShutter_whenACodeNamesNothing() async {
        let model = make(Kept())
        model.open(.image)
        model.onSight(.barcode("12345670"))
        await settle()
        XCTAssertEqual(model.sight, .seen(.barcode("12345670")))
        model.onSight(.tide(42))
        await settle()
        XCTAssertEqual(model.sight, .seen(.tide(42)), "no store has it")
        model.takeSight()
        XCTAssertTrue(model.open)
    }

    private let glass = TideCodes.Item(url: "https://music.apple.com/jp/song/4242",
                                       metadata: MusicLinkMetadata(kind: .track, title: "Glass Harbour", artist: "The Paper Lamps"))

    /// A tide code is its song: named without a press, kept on one as its link pasted would be.
    func test_should_nameATideCodesSong_andKeepItOnAPress() async {
        let kept = Kept()
        let model = make(kept)
        var links: [String] = [], asked = 0
        model.doors.keep = { text in
            links.append(text)
            return .init(outcome: .saved(entryId: "e1", again: false), link: OpenInLink.findFirst(text))
        }
        let glass = glass
        model.doors.tideItem = { id in
            asked += 1
            return id == 4242 ? glass : nil
        }
        model.open(.image)
        model.onSight(.tide(4242))
        XCTAssertEqual(model.sight, .looking(.tide(4242)))
        await settle()
        guard case .found(.tide(4242), let hit) = model.sight else { return XCTFail("\(model.sight)") }
        XCTAssertEqual(hit.title, "Glass Harbour")
        XCTAssertEqual(hit.line, "The Paper Lamps")
        XCTAssertEqual(hit.kind, .song)
        XCTAssertTrue(links.isEmpty, "seeing it adds nothing")
        model.onSight(nil)
        model.onSight(.tide(4242))
        XCTAssertEqual(asked, 1, "seen again, it is known")
        model.takeSight()
        XCTAssertEqual(links, [glass.url])
        XCTAssertTrue(model.leaving)
        XCTAssertTrue(model.awaits("e1"), "it flies to its place")
    }

    /// The song is in the Inbox already, kept another way: the link joins that entry while its cover is in the air, which
    /// goes to that one's place; it must not be left over the wall with nowhere to go.
    func test_should_flyToThePieceKeptBefore_whenTheCodesSongTurnsOutToBeIt() async {
        let model = make(Kept())
        let glass = glass
        let read = AsyncStream<String?>.makeStream()
        model.doors.keep = { text in
            .init(outcome: .saved(entryId: "e1", again: false), link: OpenInLink.findFirst(text),
                  reading: Task { for await id in read.stream { return id }; return nil })
        }
        model.doors.tideItem = { _ in glass }
        model.open(.image)
        model.onSight(.tide(4242))
        await settle()
        model.takeSight()
        XCTAssertTrue(model.awaits("e1"))
        read.continuation.yield("before")
        await settle()
        XCTAssertFalse(model.awaits("e1"))
        XCTAssertTrue(model.awaits("before"), "its place is kept free until the cover is there")
        model.landed(met: true)
        XCTAssertFalse(model.awaits("before"))
    }

    /// Joined only once the cover had landed: nothing flies a second time.
    func test_should_stayLanded_whenTheLinkIsReadAfterTheFlight() async {
        let model = make(Kept())
        let glass = glass
        let read = AsyncStream<String?>.makeStream()
        model.doors.keep = { text in
            .init(outcome: .saved(entryId: "e1", again: false), link: OpenInLink.findFirst(text),
                  reading: Task { for await id in read.stream { return id }; return nil })
        }
        model.doors.tideItem = { _ in glass }
        model.open(.image)
        model.onSight(.tide(4242))
        await settle()
        model.takeSight()
        model.landed(met: true)
        read.continuation.yield("before")
        await settle()
        XCTAssertEqual(model.landing?.entryId, "e1")
        XCTAssertFalse(model.awaits("before"))
    }

    func test_should_tryATideCodeAgain_onAPress_whenItWasntLookedUp() async {
        let model = make(Kept())
        let glass = glass
        model.doors.tideItem = { _ in throw TideCodes.Unreached() }
        model.open(.image)
        model.onSight(.tide(4242))
        await settle()
        XCTAssertEqual(model.sight, .failed(.tide(4242)))
        model.doors.tideItem = { _ in glass }
        model.takeSight()
        XCTAssertTrue(model.open, "重试 keeps nothing by itself")
        await settle()
        guard case .found = model.sight else { return XCTFail("\(model.sight)") }
    }

    /// A share card photographed: its song alone; the words beside the code are its lyrics or notes.
    func test_should_takeTheTideCodesWord_overTheTextBesideIt() async {
        let kept = Kept()
        let model = make(kept, look: songs("A line of the lyrics"))
        let glass = glass
        var looks = 0
        let look = model.doors.lookAtPicture
        model.doors.lookAtPicture = { looks += 1; return await look($0) }
        model.doors.codeIn = { _ in .tide(4242) }
        model.doors.tideItem = { _ in glass }
        model.open(.image)
        model.onPhoto(photo)
        await settle()
        XCTAssertEqual(model.shot?.hits.map(\.title), ["Glass Harbour"])
        XCTAssertEqual(model.shot?.looking, false)
        XCTAssertEqual(looks, 0, "the lyrics are not looked for")

        // One that opens nothing, or couldn't be looked up: the words are read as on any photo.
        for answer in [{ _ in nil }, { _ in throw TideCodes.Unreached() }] as [@MainActor (Int64) async throws -> TideCodes.Item?] {
            model.doors.tideItem = answer
            model.open(.image)
            model.onPhoto(photo)
            await settle()
            XCTAssertEqual(model.shot?.hits.map(\.title), ["A line of the lyrics"])
        }
    }

    func test_should_offerSaveAndResults_withoutWaiting() async {
        let kept = Kept()
        let model = make(kept, look: songs("Low Tide Static", "Paper Lanterns"))
        model.open(.image)
        model.onPhoto(photo)
        XCTAssertEqual(model.mode, .shot)
        XCTAssertEqual(model.shot?.looking, true)
        model.openShotPage()
        XCTAssertEqual(model.shot?.page, true)
        XCTAssertTrue(kept.pictures.isEmpty, "opening the results keeps nothing")
        await settle()
        XCTAssertEqual(model.shot?.looking, false)
        XCTAssertEqual(model.shot?.hits.map(\.title), ["Low Tide Static", "Paper Lanterns"])
        model.closeShotPage()
        XCTAssertEqual(model.mode, .shot, "back from the results: the photo is still there")
        model.saveShot()
        await settle()
        XCTAssertEqual(kept.pictures.count, 1)
        XCTAssertEqual(kept.pictures.first?.0, .camera)
        XCTAssertEqual(kept.pictures.first?.1?.songs.count, 2, "what was read isn't read again")
        XCTAssertTrue(model.awaits("p1"))
    }

    func test_should_addFoundSongsOneByOne_andCloseOnceAllAreIn() async throws {
        let kept = Kept()
        let model = make(kept, look: songs("Low Tide Static", "Paper Lanterns"))
        model.open(.image)
        model.onPhoto(photo)
        await settle()
        let hits = try XCTUnwrap(model.shot?.hits)
        model.add(hits[0])
        XCTAssertTrue(model.isIn(hits[0]))
        await settle(600)
        XCTAssertTrue(model.open, "one of two")
        XCTAssertFalse(model.awaits("e1"))
        model.add(hits[1])
        XCTAssertTrue(model.awaits("e2"), "the last one flies there")
        await settle(600)
        XCTAssertFalse(model.open)
        XCTAssertEqual(kept.drafts.map(\.origin), [.camera, .camera])
        XCTAssertTrue(kept.pictures.isEmpty, "the photo itself wasn't kept")
    }

    func test_should_sayAPictureCouldntBeKept() async {
        let kept = Kept()
        let model = make(kept)
        model.doors.keepPicture = { _, _, _ in nil }
        model.open(.image)
        model.onPhoto(photo)
        model.saveShot()
        await settle()
        XCTAssertTrue(model.lost)
        XCTAssertEqual(kept.notices, [InboxImageCopy.dropKeptFailed])
    }

    func test_should_askForTheCameraOnTheFirstTap_andSayWhenItIsRefused() async {
        let model = make(Kept(), camera: nil)
        model.doors.camera.ask = { false }
        model.open()
        model.openCamera()
        XCTAssertEqual(model.mode, .pick, "the system is asking")
        await settle()
        XCTAssertEqual(model.mode, .camera)
        XCTAssertEqual(model.camera, .denied)
        // Turned on in Settings.
        model.doors.camera.access = { .granted }
        model.doors.camera.access = { .granted }
        model.cameBack()
        XCTAssertEqual(model.camera, .granted)
    }

    func test_should_openTheFilesPiece_onceThePanelIsItsButtonAgain() async {
        let kept = Kept()
        let model = make(kept)
        model.doors.keepAudio = { _ in .kept(entryId: "f1", wasListed: false, title: "Tide", artist: "", format: "flac") }
        model.open()
        model.keepAudioFile(URL(fileURLWithPath: "/tide.flac"))
        await settle()
        XCTAssertTrue(model.awaits("f1"))
        XCTAssertNil(model.reveal, "not under the panel")
        model.landed(met: true)
        model.closed()
        XCTAssertEqual(model.reveal, "f1")
        model.revealed()
        XCTAssertNil(model.reveal)
        // Another opening doesn't bring it up again.
        model.open()
        model.close()
        model.closed()
        XCTAssertNil(model.reveal)
    }

    // MARK: The camera taken away

    private func note(_ name: Notification.Name, _ why: AVCaptureSession.InterruptionReason? = nil) -> Notification {
        Notification(name: name, userInfo: why.map { [AVCaptureSessionInterruptionReasonKey: NSNumber(value: $0.rawValue)] })
    }

    func test_should_readWhatTheSystemSaysOfTheCamera() {
        typealias Event = InboxCameraWatch.Event
        let taken = AVCaptureSession.wasInterruptedNotification
        XCTAssertEqual(Event(note(taken, .videoDeviceNotAvailableInBackground)), .interrupted(background: true))
        for why in [AVCaptureSession.InterruptionReason.videoDeviceInUseByAnotherClient, .audioDeviceInUseByAnotherClient,
                    .videoDeviceNotAvailableWithMultipleForegroundApps, .videoDeviceNotAvailableDueToSystemPressure] {
            XCTAssertEqual(Event(note(taken, why)), .interrupted(background: false))
        }
        XCTAssertEqual(Event(note(taken)), .interrupted(background: false), "no reason given")
        XCTAssertEqual(Event(note(AVCaptureSession.interruptionEndedNotification)), .ended)
        XCTAssertEqual(Event(note(AVCaptureSession.runtimeErrorNotification)), .broke)
        XCTAssertNil(Event(note(AVCaptureSession.didStartRunningNotification)))
    }

    func test_should_sayTheCameraIsGone_andBackOnceTheInterruptionEnds() {
        var watch = InboxCameraWatch()
        XCTAssertEqual(watch.on(.interrupted(background: false)), .init(dropsPhoto: true, away: true))
        XCTAssertEqual(watch.on(.interrupted(background: false)), .init(dropsPhoto: true), "said once")
        XCTAssertEqual(watch.on(.interrupted(background: true)), .init(dropsPhoto: true))
        XCTAssertTrue(watch.away)
        XCTAssertEqual(watch.on(.ended), .init(starts: true, away: false))
        XCTAssertFalse(watch.away)
    }

    func test_should_sayNothing_whenOnlyYoinWentToTheBackground() {
        var watch = InboxCameraWatch()
        XCTAssertEqual(watch.on(.interrupted(background: true)), .init(dropsPhoto: true), "the shutter isn't left waiting")
        XCTAssertFalse(watch.away)
        XCTAssertEqual(watch.on(.ended), .init(starts: true))
    }

    func test_should_startABrokenCameraAgainOnce_beforeSayingItIsGone() {
        var watch = InboxCameraWatch()
        XCTAssertEqual(watch.on(.broke), .init(dropsPhoto: true, starts: true))
        XCTAssertFalse(watch.away)
        XCTAssertEqual(watch.on(.broke), .init(dropsPhoto: true, away: true), "once")
        XCTAssertEqual(watch.on(.notStarted), .init(dropsPhoto: true), "and said once")
        // An interruption come and gone is a new chance.
        XCTAssertEqual(watch.on(.ended), .init(starts: true, away: false))
        XCTAssertEqual(watch.on(.broke), .init(dropsPhoto: true, starts: true))
        XCTAssertEqual(watch.on(.notStarted), .init(dropsPhoto: true, away: true), "started again, it doesn't run")
    }

    func test_should_waitForTheEnd_whenItBreaksWhileInterrupted() {
        var watch = InboxCameraWatch()
        _ = watch.on(.interrupted(background: false))
        XCTAssertEqual(watch.on(.broke), .init(dropsPhoto: true))
        XCTAssertEqual(watch.on(.ended), .init(starts: true, away: false))
    }

    func test_should_answerAPhotoOnce_whateverComesLate() async {
        let wait = InboxPhotoWait()
        let first = await wait.photo(1) { wait.drop() }
        XCTAssertNil(first, "interrupted in the middle")
        let second = await wait.photo(2) {
            wait.answer(1, Data([1]))
            XCTAssertTrue(wait.waits(for: 2), "the one given up on answers nobody")
            wait.answer(2, Data([2]))
        }
        XCTAssertEqual(second, Data([2]))
        wait.answer(2, nil)
        wait.drop()
        XCTAssertFalse(wait.waits(for: 2))
    }

    /// A camera whose interruptions are said by hand, decided on as the live one's are.
    @MainActor private final class HandCamera: InboxCameraSource {
        var onSighting: (InboxSighting?) -> Void = { _ in }
        var onLit: () -> Void = {}
        var onAway: (Bool) -> Void = { _ in }
        var watch = InboxCameraWatch()
        let wait = InboxPhotoWait()
        var stopped = false, resumed = 0
        var view: AnyView { AnyView(Color.black) }
        func start() { onLit() }
        func stop() { stopped = true; wait.drop() }
        func resume() { resumed += 1 }
        func take() async -> InboxShotPicture? {
            _ = await wait.photo(1) {}
            return nil
        }
        func on(_ event: InboxCameraWatch.Event) {
            let answer = watch.on(event)
            if answer.dropsPhoto { wait.drop() }
            if let away = answer.away { onAway(away) }
        }
    }

    func test_should_goBackToTheViewfinder_byItself() async throws {
        let model = make(Kept())
        var made: [HandCamera] = []
        model.doors.camera.make = { made.append(HandCamera()); return made.last! }
        let finder = InboxFinderState()
        func follow() { finder.follow(model.mode == .camera && model.open ? model.camera : nil, model.doors.camera) { model.cameraAway($0) } }
        model.open(.image)
        follow()
        let camera = try XCTUnwrap(made.first)
        XCTAssertTrue(finder.lit)
        model.onSight(.tide(42))

        // Taken away with the shutter pressed.
        finder.take { _ in XCTFail("no photo came") }
        await settle()
        XCTAssertTrue(finder.taking)
        camera.on(.interrupted(background: false))
        follow()
        await settle()
        XCTAssertEqual(model.camera, .unavailable)
        XCTAssertEqual(model.sight, .none, "what it rested on is gone with it")
        XCTAssertFalse(finder.taking, "the shutter isn't stuck")
        XCTAssertEqual(camera.resumed, 1)
        XCTAssertFalse(camera.stopped, "it waits for the end")
        XCTAssertFalse(finder.lit)

        camera.on(.ended)
        follow()
        XCTAssertEqual(model.camera, .granted)
        XCTAssertEqual(made.count, 1, "the same camera goes on")
        XCTAssertFalse(camera.stopped)
        XCTAssertFalse(finder.lit, "until its first real picture")
        camera.onLit()
        XCTAssertTrue(finder.lit)

        // 重试 while it is away: a new one.
        camera.on(.interrupted(background: false))
        follow()
        model.openCamera()
        follow()
        XCTAssertEqual(made.count, 2)
        XCTAssertTrue(camera.stopped)
        XCTAssertEqual(model.camera, .granted)

        // Closed while away: it stops, and coming back opens nothing.
        made[1].on(.interrupted(background: false))
        model.close()
        follow()
        XCTAssertTrue(made[1].stopped)
        made[1].on(.ended)
        XCTAssertEqual(model.camera, .unavailable)
    }

    /// Closing, the camera is off at once and its last picture stays for the way back into the key.
    func test_should_keepTheLastPicture_whileThePanelCloses() async throws {
        var made: [HandCamera] = []
        var door = InboxCameraDoor.app
        door.make = { made.append(HandCamera()); return made.last! }
        let finder = InboxFinderState()
        func follow(_ access: InboxCameraAccess?) { finder.follow(access, door) { _ in XCTFail("nobody is told any more") } }
        follow(.granted)
        let seen = InboxSighting(code: .tide(42), corners: [])
        made[0].onSighting(seen)
        finder.take { _ in XCTFail("no photo came") }
        await settle()
        follow(nil)
        await settle()
        XCTAssertTrue(made[0].stopped)
        XCTAssertTrue(finder.source === made[0] && finder.lit && finder.still, "its picture is still there")
        XCTAssertEqual(made[0].resumed, 0, "and holds still")
        // What the camera still says is nobody's.
        made[0].onSighting(nil)
        made[0].onAway(true)
        XCTAssertEqual(finder.sighting, seen)
        XCTAssertTrue(finder.lit)

        // Opened again on its way back: a new one.
        follow(.granted)
        XCTAssertEqual(made.count, 2)
        XCTAssertTrue(finder.source === made[1] && !finder.still && !finder.taking)
        XCTAssertFalse(made[1].stopped)
        follow(nil)
        finder.stop()
        XCTAssertNil(finder.source, "the panel is its button again")

        // Refused, there is nothing to keep.
        follow(.granted)
        follow(.denied)
        XCTAssertTrue(made[2].stopped)
        XCTAssertNil(finder.source)
    }

    func test_should_keepSeveralPicturesAsOneEntry_andReadOneForACode() async throws {
        let kept = Kept()
        let model = make(kept)
        let data = photo.data
        model.open()
        model.takePictures([data, data])
        await settle()
        XCTAssertEqual(kept.together, [2])
        XCTAssertFalse(model.open)

        model.closed()
        model.doors.codeIn = { _ in .barcode("0724385522925") }
        model.open()
        model.takePictures([data])
        for _ in 0..<40 where model.mode != .barcode { await settle(20) }
        await settle()
        guard case .found = model.barcode else { return XCTFail("\(model.barcode)") }
        XCTAssertNotNil(model.shot, "the picture stays over what its code names, and can still be kept")
        XCTAssertEqual(kept.together, [2])
        XCTAssertTrue(kept.pictures.isEmpty)
    }

    /// One picture with a tide code is its song's link, picked or pasted; without a link (offline) it stays a picture.
    func test_should_keepWhatATideCodeNames_insteadOfThePicture() async throws {
        let link = "https://music.apple.com/jp/song/4242"
        let data = photo.data
        for pasted in [false, true] {
            let kept = Kept()
            let model = make(kept)
            var links: [String] = []
            model.doors.keep = { text in
                links.append(text)
                return .init(outcome: .saved(entryId: "e1", again: false), link: OpenInLink.findFirst(text))
            }
            model.doors.codeIn = { _ in .tide(4242) }
            let item = TideCodes.Item(url: link, metadata: MusicLinkMetadata(kind: .track, title: "Song", artist: nil))
            model.doors.tideItem = { $0 == 4242 ? item : nil }
            func add() async {
                model.open()
                if pasted { model.pastePicture(data) } else { model.takePictures([data]) }
                for _ in 0..<40 where links.isEmpty && kept.pictures.isEmpty { await settle(20) }
            }
            await add()
            XCTAssertEqual(links, [link])
            XCTAssertEqual(model.mode, .link)
            XCTAssertTrue(kept.pictures.isEmpty && kept.together.isEmpty)
            XCTAssertEqual(model.landing?.entryId, "e1")

            links = []
            model.doors.tideItem = { _ in throw TideCodes.Unreached() }
            await add()
            XCTAssertTrue(links.isEmpty)
            XCTAssertEqual(kept.pictures.map(\.0), [pasted ? .pasted : .picked])
        }
    }

    /// A picture copied is meant as one: only a tide code makes it something else.
    func test_should_keepAPastedPicture_whateverElseIsOnIt() async {
        let data = photo.data
        for code in [InboxPictureCode.barcode("0724385522925"), .link("https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa"), nil] {
            let kept = Kept()
            let model = make(kept)
            model.doors.codeIn = { _ in code }
            model.open()
            model.pastePicture(data)
            for _ in 0..<40 where kept.pictures.isEmpty { await settle(20) }
            XCTAssertEqual(kept.pictures.map(\.0), [.pasted])
            XCTAssertTrue(kept.barcodes.isEmpty)
        }
    }

    func test_should_startAfresh_whenAskedForAnotherWay_whileUp() async {
        let model = make(Kept(), look: songs("Low Tide Static"))
        model.open(.image)
        model.onPhoto(photo)
        await settle()
        model.open(.text)
        XCTAssertEqual(model.mode, .pick)
        XCTAssertNil(model.shot)
        XCTAssertTrue(model.open)
        model.close()
        XCTAssertFalse(model.open)
        model.closed()
        XCTAssertEqual(model.typed, "")
    }

    // MARK: The flight

    func test_should_followItsPlace_andLandOnceThatHoldsStill() {
        let path = InboxFlightPath(InboxPanelFlight(key: "k", kind: .song, palette: AppleMusicMapping.palette(nil, key: "k"),
                                                    start: CGRect(x: 20, y: 600, width: 48, height: 48)))
        var place: InboxLandings.Place? = .init(rect: CGRect(x: 40, y: 200, width: 150, height: 150), lean: 3)
        var landed = false
        path.target = { place }
        path.known = { true }
        path.onLanded = { landed = true }
        for _ in 0..<12 { path.advance(1.0 / 120) }
        XCTAssertFalse(landed)
        // The pieces make room: its place moves.
        place?.rect.origin.y = 320
        for _ in 0..<480 where !landed { path.advance(1.0 / 120) }
        XCTAssertTrue(landed)
        XCTAssertEqual(path.now.rect.minY, 320, accuracy: 2)
        XCTAssertEqual(path.now.turn, 3, accuracy: 0.5)
    }

    /// Its link joined an entry kept before: for a moment neither piece has a place, then the older one has.
    func test_should_holdItsCourse_whileItsPlaceChangesOver() {
        let path = InboxFlightPath(InboxPanelFlight(key: "k", kind: .song, palette: AppleMusicMapping.palette(nil, key: "k"),
                                                    start: CGRect(x: 20, y: 700, width: 48, height: 48)))
        var place: InboxLandings.Place? = .init(rect: CGRect(x: 220, y: 290, width: 136, height: 136), lean: 3)
        var landed = false
        path.target = { place }
        path.known = { true }
        path.onLanded = { landed = true }
        for _ in 0..<18 { path.advance(1.0 / 120) }
        place = nil
        for _ in 0..<12 {
            let was = path.now.rect
            path.advance(1.0 / 120)
            XCTAssertLessThan(path.now.rect.midY, was.midY, "on upwards")
            XCTAssertGreaterThan(path.now.rect.width, was.width)
        }
        XCTAssertFalse(landed)
        place = .init(rect: CGRect(x: 60, y: 310, width: 136, height: 136))
        for _ in 0..<480 where !landed { path.advance(1.0 / 120) }
        XCTAssertTrue(landed && path.met)
        XCTAssertEqual(path.now.rect.minX, 60, accuracy: 2)
    }

    func test_should_goWhereItIs_whenItsPlaceNeverComes() {
        let path = InboxFlightPath(InboxPanelFlight(key: "k", kind: .song, palette: AppleMusicMapping.palette(nil, key: "k"),
                                                    start: CGRect(x: 20, y: 600, width: 48, height: 48)))
        var landed = false
        path.known = { true }
        path.onLanded = { landed = true }
        for _ in 0..<Int(1.2 * 120) { path.advance(1.0 / 120) }
        XCTAssertFalse(landed)
        for _ in 0..<240 { path.advance(1.0 / 120) }
        XCTAssertTrue(landed)
    }

    // MARK: Where a thing came from, on disk

    private func store(at url: URL) -> InboxStore {
        InboxStore(fileURL: url, entitlement: InboxEntitlement(defaults: UserDefaults(suiteName: "add-\(UUID().uuidString)")!, mode: .cap10))
    }

    func test_should_keepWhereItCameFrom_acrossLaunches() async throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("add-\(UUID().uuidString)/inbox.json")
        let first = store(at: url)
        first.add(InboxDraft(kind: .song, title: "Photo Song", artist: "A", origin: .camera))
        first.add(InboxDraft(kind: .song, title: "Typed Song", artist: "B", origin: .typed))
        await first.written()
        let raw = try String(contentsOf: url, encoding: .utf8)
        XCTAssertTrue(raw.contains("\"camera\"") && raw.contains("\"typed\""), "Android's own tokens")
        let again = store(at: url)
        XCTAssertEqual(Set(again.items.map(\.entry.origin)), [.camera, .typed])
    }

    /// The released app doesn't know "camera" and "typed": this build stands in for it with a token it doesn't know
    /// either. The entry stays, only where it came from is lost, and saving keeps everything else.
    func test_should_loseOnlyTheOrigin_whenAnAppThatDoesntKnowItSavesTheFile() async throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("add-\(UUID().uuidString)/inbox.json")
        let first = store(at: url)
        first.add(InboxDraft(kind: .song, title: "Photo Song", artist: "A", album: "Low Tide", origin: .camera))
        await first.written()
        let later = try String(contentsOf: url, encoding: .utf8).replacingOccurrences(of: "\"camera\"", with: "\"from-a-later-build\"")
        try later.write(to: url, atomically: true, encoding: .utf8)
        let older = store(at: url)
        XCTAssertEqual(older.items.first?.entry.title, "Photo Song")
        XCTAssertEqual(older.items.first?.entry.origin, .searched)
        older.add(InboxDraft(kind: .song, title: "Another", artist: "B", origin: .searched))
        await older.written()
        let back = store(at: url)
        XCTAssertEqual(back.items.count, 2, "opened and saved again: nothing is gone")
        let entry = try XCTUnwrap(back.items.map(\.entry).first { $0.title == "Photo Song" })
        XCTAssertEqual(entry.origin, .searched)
        XCTAssertEqual(entry.album, "Low Tide")
    }

    /// A file from before this change reads as it did.
    func test_should_readTheReleasedAppsFile() throws {
        let known: [InboxOrigin] = [.searched, .scanned, .link, .shared, .recognized, .text]
        for origin in known {
            let data = try JSONEncoder().encode([origin])
            XCTAssertEqual(try JSONDecoder().decode([InboxOrigin].self, from: data), [origin])
        }
    }
}
