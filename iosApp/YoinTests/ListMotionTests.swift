import SwiftUI
import XCTest
import YoinShared
@testable import Yoin

/// What changes on screen takes a moment to: drawn in a window, it isn't at its end a frame or two later.
@MainActor
final class ListMotionTests: XCTestCase {
    @Observable
    final class Box<Value> {
        var value: Value
        init(_ value: Value) { self.value = value }
    }

    private struct Host<Value, Content: View>: View {
        var box: Box<Value>
        @ViewBuilder var content: (Value) -> Content
        var body: some View {
            content(box.value).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top).background(.white)
        }
    }

    /// How long (s) the screen still differs from where a change ends: a frame or two for a cut, longer for a fade or a slide.
    private func settling<V, C: View>(from: V, to: V, settle: Double = 0.4, @ViewBuilder _ content: @escaping (V) -> C) async throws -> Double {
        let box = Box(from)
        return try await settling(settle: settle, change: { box.value = to }) { Host(box: box, content: content) }
    }

    private func settling<C: View>(settle: Double = 0.4, change: () -> Void, @ViewBuilder _ content: () -> C) async throws -> Double {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(x: 0, y: 0, width: 360, height: 480)
        window.windowLevel = .alert + 1
        window.rootViewController = UIHostingController(rootView: content())
        window.isHidden = false
        defer { window.isHidden = true }
        try await Task.sleep(for: .seconds(settle))
        var shots = [shot(window)]
        change()
        var times = [0.0]; let t0 = CACurrentMediaTime()
        for _ in 0..<40 {
            try await Task.sleep(for: .milliseconds(8))
            shots.append(shot(window)); times.append(CACurrentMediaTime() - t0)
        }
        try await Task.sleep(for: .milliseconds(600))
        shots.append(shot(window))
        let frames = shots.map(pixels)
        func distance(_ a: [UInt8], _ b: [UInt8]) -> Double {
            zip(a, b).reduce(0) { $0 + Double(abs(Int($1.0) - Int($1.1))) }
        }
        let whole = distance(frames[0], frames[frames.count - 1])
        XCTAssertGreaterThan(whole, 2_000, "nothing changed on screen")
        return Array(zip(times, frames)).last { distance($1, frames[frames.count - 1]) > whole * 0.05 }?.0 ?? 0
    }

    /// A cut is over by here, a spring isn't.
    private static let cut = 0.08

    private func shot(_ window: UIWindow) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(bounds: window.bounds, format: format).image { _ in
            window.drawHierarchy(in: window.bounds, afterScreenUpdates: false)
        }
    }

    private func pixels(_ image: UIImage) -> [UInt8] {
        let w = Int(image.size.width), h = Int(image.size.height)
        var out = [UInt8](repeating: 0, count: w * h)
        out.withUnsafeMutableBytes { raw in
            let ctx = CGContext(data: raw.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w,
                                space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue)!
            ctx.draw(image.cgImage!, in: CGRect(x: 0, y: 0, width: w, height: h))
        }
        return out
    }

    private let scheme = CoverScheme.brand(dark: false)

    func test_should_turnASongRow_overSeveralFrames_when_itStartsPlaying() async throws {
        let album = MockLibrary.allAlbums[0]
        let time = try await settling(from: false, to: true) { [scheme] in
            LibrarySongRow(album: album, track: album.tracks[0], current: $0, scheme: scheme)
        }
        XCTAssertGreaterThan(time, Self.cut)
    }

    // MARK: Sharing elsewhere: a service searched again

    private func panel(_ result: ServiceResult) -> ShareElsewhereState {
        var state = ShareElsewhereState(subject: ShareElsewhereDemo.trackSubject, query: "q",
                                        slots: [ServiceSlot(service: .spotify, result: result)], aggregate: .unavailable)
        state.serviceQueries = [.spotify: "q"]
        return state
    }

    private func repick(_ from: ServiceResult, _ to: ServiceResult) async throws -> Double {
        try await settling(from: panel(from), to: panel(to)) { [scheme] in
            ShareRepickContent(service: .spotify, state: $0, scheme: scheme, onSearch: { _ in }, onPick: { _ in }, onRetry: {})
        }
    }

    func test_should_fadeWhatASearchFinds_when_aServiceIsSearchedAgain() async throws {
        let empty = try await repick(.found([Self.candidate]), .empty)
        XCTAssertGreaterThan(empty, Self.cut)
        let failed = try await repick(.empty, .failed(.network))
        XCTAssertGreaterThan(failed, Self.cut)
    }

    private static let candidate = ShareCandidate(service: .spotify, kind: .track, title: "Paper Lanterns", artist: "Kiri Ono",
                                                  url: "https://open.spotify.com/track/1")

    // MARK: The Inbox: replacing a song

    func test_should_fadeInWhatItSays_when_theInboxFindsNoReplacement() async throws {
        let gate = Box(false)
        let search = InboxReplaceSearch(pause: .zero) { _, _ in
            while !gate.value { try await Task.sleep(for: .milliseconds(5)) }
            return []
        }
        let time = try await settling(settle: 0.6, change: { gate.value = true }) { [scheme] in
            InboxPlaylistReplaceSheet(request: .init(position: 0, title: "Paper", artist: "", profileId: "p", provider: "subsonic"),
                                      scheme: scheme, palette: { _ in CoverPalette(a: .gray, b: .gray, c: .gray) },
                                      onPick: { _ in }, search: search)
        }
        XCTAssertGreaterThan(time, Self.cut)
    }

    // MARK: Reduce Motion: Library's order changes

    /// How far the screen strays from its first and last frames laid over each other while [change] plays out:
    /// little for things that fade where they are, more for anything that travels.
    private func straying<C: View>(change: () -> Void, @ViewBuilder _ content: () -> C) async throws -> Double {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(x: 0, y: 0, width: 390, height: 800)
        window.windowLevel = .alert + 1
        window.rootViewController = UIHostingController(rootView: content())
        window.isHidden = false
        defer { window.isHidden = true }
        try await Task.sleep(for: .seconds(1.5))
        // Under the header's glass, whose light goes its own way.
        func grid() -> [Double] { Array(pixels(shot(window)).dropFirst(390 * 260)).map(Double.init) }
        let first = grid()
        change()
        var frames: [[Double]] = []
        for _ in 0..<40 {
            try await Task.sleep(for: .milliseconds(8))
            frames.append(grid())
        }
        try await Task.sleep(for: .seconds(1))
        let last = grid()
        // Over the page's own colour, the one most of it is.
        let page = Dictionary(grouping: last, by: { $0 }).max { $0.value.count < $1.value.count }?.key ?? 255
        func dot(_ a: [Double], _ b: [Double]) -> Double { zip(a, b).reduce(0) { $0 + $1.0 * $1.1 } }
        let out = first.map { $0 - page }, into = last.map { $0 - page }
        let oo = dot(out, out), ii = dot(into, into), oi = dot(out, into)
        let whole = oo + ii - 2 * oi
        XCTAssertGreaterThan(whole, 100_000, "nothing changed on screen")
        return frames.map { frame in
            let now = frame.map { $0 - page }
            // The two opacities that explain the frame best; what they leave is something elsewhere.
            let no = dot(now, out), ni = dot(now, into), det = oo * ii - oi * oi
            let x = (no * ii - ni * oi) / det, y = (ni * oo - no * oi) / det
            return zip(now, zip(out, into)).reduce(0) { $0 + pow($1.0 - x * $1.1.0 - y * $1.1.1, 2) } / whole
        }.max() ?? 0
    }

    private func reorderedLibrary(reduceMotion: Bool) async throws -> Double {
        // The demo's items: with no account and no demo, Library is an empty shell and there is no grid to reorder.
        let demo = UserDefaults.standard.object(forKey: "demo")
        UserDefaults.standard.set(true, forKey: "demo")
        defer { UserDefaults.standard.set(demo, forKey: "demo") }
        let model = AppModel()
        XCTAssertFalse(model.library.libraryItems().isEmpty, "nothing to reorder")
        let memory = LibraryMemory.shared, before = memory.sorts
        defer { memory.sorts = before }
        // Not from Recents: nothing was opened here, so that is the alphabetical order too.
        memory.sorts[.all] = .alphabetical
        return try await straying(change: { memory.sorts[.all] = .creator }) {
            LibraryView().environment(model).environment(\._accessibilityReduceMotion, reduceMotion)
        }
    }

    func test_should_fadeTheGridToItsNewOrder_when_motionIsReduced() async throws {
        let glide = try await reorderedLibrary(reduceMotion: false)
        let fade = try await reorderedLibrary(reduceMotion: true)
        XCTAssertLessThan(fade, glide / 3)
    }

    func test_should_turnTheGrid_onlyWhenItsCellsChangePlaces() {
        func laid(_ n: [Int]) -> LibraryCollection.Groups {
            LibraryCollection.groups(n.map { i in
                let album = MockLibrary.allAlbums[0]
                return .song(PlaylistEntry(album: album, track: album.tracks[i]), index: i, favorite: false)
            })
        }
        let turns = LibraryCollection.Turns()
        XCTAssertEqual(turns.turn(for: laid([0, 1])), 0)
        XCTAssertEqual(turns.turn(for: laid([0, 1])), 0)
        XCTAssertEqual(turns.turn(for: laid([0, 1, 2])), 0, "the next page follows on")
        XCTAssertEqual(turns.turn(for: laid([2, 0, 1])), 1)
        XCTAssertEqual(turns.turn(for: laid([2, 1])), 2)
        XCTAssertEqual(turns.turn(for: laid([])), 3)
        XCTAssertEqual(turns.turn(for: laid([0])), 4, "the first ones come in together")
    }

    // MARK: Rows that keep their identity

    func test_should_keepMobileDataItsOwnRow_when_wifiOpens() {
        typealias Row = SubsonicAccountSettings.QualityRow
        let closed = Row.rows(open: nil), open = Row.rows(open: .wifi)
        XCTAssertEqual(closed, [.network(.wifi), .network(.mobile)])
        XCTAssertEqual(open.first, closed.first)
        XCTAssertEqual(open.last, closed.last, "it slides under the choices, it isn't one of them")
        XCTAssertEqual(open.count, 2 + StreamQuality.companion.all.count)
        XCTAssertEqual(Set(open).count, open.count)
    }

    func test_should_nameScrapbookBlocks_by_theirSongs() {
        typealias Block = AlbumScrapbookView.Block
        let t = MockLibrary.allAlbums[0].tracks
        XCTAssertEqual(Block.sheet([t[0], t[1]]).id, Block.sheet([t[0]]).id)
        XCTAssertEqual(Set([Block.cluster(t[0]), .sheet([t[0]]), .cluster(t[1])].map(\.id)).count, 3)
    }
}
