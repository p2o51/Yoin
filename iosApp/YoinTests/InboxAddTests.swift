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

    func test_should_placeACode_whereTheFilledViewShowsIt() {
        // A wide frame in a square view: its sides are cut.
        let at = InboxLiveCamera.filled([CGPoint(x: 0.5, y: 0.2), CGPoint(x: 0.75, y: 0.5)], frame: 2, view: 1)
        XCTAssertEqual(at[0], CGPoint(x: 0.5, y: 0.2))
        XCTAssertEqual(at[1], CGPoint(x: 1, y: 0.5))
        let tall = InboxLiveCamera.filled([CGPoint(x: 0.5, y: 0.75)], frame: 0.5, view: 1)
        XCTAssertEqual(tall[0].y, 1)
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
        doors.lookAtPicture = { _ in look }
        doors.lookAtWords = { _ in look }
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
        model.onSight(.tide("42"))
        XCTAssertEqual(model.sight, .seen(.tide("42")))
        model.takeSight()
        XCTAssertTrue(model.open)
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

    func test_should_keepSeveralPictures_andReadOneForACode() async throws {
        let kept = Kept()
        let model = make(kept)
        let data = photo.data
        model.open()
        model.takePictures([data, data])
        await settle()
        XCTAssertEqual(kept.pictures.count, 2)
        XCTAssertFalse(model.open)

        model.closed()
        model.doors.codeIn = { _ in .barcode("0724385522925") }
        model.open()
        model.takePictures([data])
        for _ in 0..<40 where model.mode != .barcode { await settle(20) }
        await settle()
        guard case .found = model.barcode else { return XCTFail("\(model.barcode)") }
        XCTAssertNotNil(model.shot, "the picture stays over what its code names, and can still be kept")
        XCTAssertEqual(kept.pictures.count, 2)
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

    func test_should_keepWhereItCameFrom_acrossLaunches() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("add-\(UUID().uuidString)/inbox.json")
        let first = store(at: url)
        first.add(InboxDraft(kind: .song, title: "Photo Song", artist: "A", origin: .camera))
        first.add(InboxDraft(kind: .song, title: "Typed Song", artist: "B", origin: .typed))
        let raw = try String(contentsOf: url, encoding: .utf8)
        XCTAssertTrue(raw.contains("\"camera\"") && raw.contains("\"typed\""), "Android's own tokens")
        let again = store(at: url)
        XCTAssertEqual(Set(again.items.map(\.entry.origin)), [.camera, .typed])
    }

    /// The released app doesn't know "camera" and "typed": this build stands in for it with a token it doesn't know
    /// either. The entry stays, only where it came from is lost, and saving keeps everything else.
    func test_should_loseOnlyTheOrigin_whenAnAppThatDoesntKnowItSavesTheFile() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("add-\(UUID().uuidString)/inbox.json")
        store(at: url).add(InboxDraft(kind: .song, title: "Photo Song", artist: "A", album: "Low Tide", origin: .camera))
        let later = try String(contentsOf: url, encoding: .utf8).replacingOccurrences(of: "\"camera\"", with: "\"from-a-later-build\"")
        try later.write(to: url, atomically: true, encoding: .utf8)
        let older = store(at: url)
        XCTAssertEqual(older.items.first?.entry.title, "Photo Song")
        XCTAssertEqual(older.items.first?.entry.origin, .searched)
        older.add(InboxDraft(kind: .song, title: "Another", artist: "B", origin: .searched))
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
