import Foundation
import XCTest
@testable import Yoin

final class CoverColorDiskStoreTests: XCTestCase {
    private var tempDir: URL!

    override func setUpWithError() throws {
        tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("yoin-palette-store-tests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        if let tempDir {
            try? FileManager.default.removeItem(at: tempDir)
        }
    }

    func testRoundTripAndPrivacyNoRawKeyOnDisk() throws {
        let file = tempDir.appendingPathComponent("backdrop_palettes.txt")
        let keyA = "music.example.com:4533/rest/getCoverArt?id=al-42&size=600"
        let keyB = "i.scdn.co:/image/ab67616d0000b273secretkey?"
        let colorsA = CoverArtwork.Colors(seedArgb: 0xFF9113FF, lightArgb: 0xFFE9DDFF, darkArgb: 0xFF2B0052)
        let colorsB = CoverArtwork.Colors(seedArgb: 0xFFFF59CD, lightArgb: nil, darkArgb: nil)

        let writer = CoverColorDiskStore(file: file)
        writer.startLoading()
        writer.waitForLoadForTesting()
        writer.put(key: keyA, colors: colorsA)
        writer.put(key: keyB, colors: colorsB)
        writer.flushNowForTesting()

        let raw = try String(contentsOf: file, encoding: .utf8)
        XCTAssertTrue(raw.hasPrefix(CoverColorDiskStore.header + "\n"))
        XCTAssertFalse(raw.contains("music.example.com"))
        XCTAssertFalse(raw.contains("secretkey"))
        XCTAssertTrue(raw.contains(CoverColorDiskStore.sha256Hex(keyA)))
        XCTAssertTrue(raw.contains(CoverColorDiskStore.sha256Hex(keyB)))

        let reader = CoverColorDiskStore(file: file)
        reader.startLoading()
        reader.waitForLoadForTesting()
        let gotA = reader.get(key: keyA)
        let gotB = reader.get(key: keyB)
        XCTAssertEqual(gotA?.seedArgb, 0xFF9113FF)
        XCTAssertEqual(gotA?.lightArgb, 0xFFE9DDFF)
        XCTAssertEqual(gotA?.darkArgb, 0xFF2B0052)
        XCTAssertEqual(gotB?.seedArgb, 0xFFFF59CD)
        XCTAssertNil(gotB?.lightArgb)
        XCTAssertNil(gotB?.darkArgb)
    }

    func testEvictsOldestBeyondMaxEntries() {
        let file = tempDir.appendingPathComponent("evict.txt")
        let store = CoverColorDiskStore(file: file, maxEntries: 2)
        store.startLoading()
        store.waitForLoadForTesting()

        let c1 = CoverArtwork.Colors(seedArgb: 0xFF111111, lightArgb: nil, darkArgb: nil)
        let c2 = CoverArtwork.Colors(seedArgb: 0xFF222222, lightArgb: nil, darkArgb: nil)
        let c3 = CoverArtwork.Colors(seedArgb: 0xFF333333, lightArgb: nil, darkArgb: nil)

        store.put(key: "k1", colors: c1)
        store.put(key: "k2", colors: c2)
        // Touch k1 so k2 becomes least recently used.
        XCTAssertEqual(store.get(key: "k1")?.seedArgb, 0xFF111111)
        store.put(key: "k3", colors: c3)
        store.flushNowForTesting()

        let reloaded = CoverColorDiskStore(file: file, maxEntries: 2)
        reloaded.startLoading()
        reloaded.waitForLoadForTesting()
        XCTAssertEqual(reloaded.get(key: "k1")?.seedArgb, 0xFF111111)
        XCTAssertNil(reloaded.get(key: "k2"))
        XCTAssertEqual(reloaded.get(key: "k3")?.seedArgb, 0xFF333333)
    }

    func testIgnoresBadHeaderGracefully() throws {
        let file = tempDir.appendingPathComponent("corrupt.txt")
        try Data("not-a-valid-header\nfoo bar baz\n".utf8).write(to: file)

        let store = CoverColorDiskStore(file: file)
        store.startLoading()
        store.waitForLoadForTesting()
        XCTAssertNil(store.get(key: "anything"))
    }
}
