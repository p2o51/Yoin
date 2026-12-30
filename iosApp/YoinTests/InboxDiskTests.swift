import UIKit
import XCTest
import os
@testable import Yoin

/// The Inbox's file and folders (YOI-232): written, listed and cleaned up off the main thread.
@MainActor
final class InboxDiskTests: XCTestCase {
    private var dir: URL!

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("inbox-disk-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    }

    override func tearDown() async throws { try? FileManager.default.removeItem(at: dir) }

    // MARK: Writing

    /// Stands in for the disk: what was written, in order, and on which thread; the first write can be held up or fail.
    private final class Disk: Sendable {
        struct Seen: Sendable { var books: [InboxBook] = [], onMain = 0, failures = 0 }
        let seen: OSAllocatedUnfairLock<Seen>
        let began = DispatchSemaphore(value: 0)
        let go = DispatchSemaphore(value: 0)
        let holdsFirst: Bool

        init(holdsFirst: Bool = false, failures: Int = 0) {
            self.holdsFirst = holdsFirst
            seen = OSAllocatedUnfairLock(initialState: Seen(failures: failures))
        }

        var books: [InboxBook] { seen.withLock { $0.books } }

        /// Returns once the first write is under way.
        func beginning() async {
            await withCheckedContinuation { done in
                DispatchQueue.global().async { [began] in
                    began.wait()
                    done.resume()
                }
            }
        }

        func write(_ data: Data, _ url: URL) throws {
            if holdsFirst, books.isEmpty {
                began.signal()
                go.wait()
            }
            let book = try JSONDecoder().decode(InboxBook.self, from: data)
            let onMain = Thread.isMainThread
            let fails = seen.withLock { s in
                if s.failures > 0 {
                    s.failures -= 1
                    return true
                }
                s.books.append(book)
                if onMain { s.onMain += 1 }
                return false
            }
            if fails { throw CocoaError(.fileWriteOutOfSpace) }
        }
    }

    private var file: URL { dir.appendingPathComponent("Inbox/inbox.json") }

    private func store(_ write: @escaping InboxBookWriter.Write = InboxBookWriter.toDisk,
                       center: NotificationCenter = NotificationCenter()) -> InboxStore {
        let defaults = UserDefaults(suiteName: "inbox-disk-\(UUID().uuidString)")!
        return InboxStore(fileURL: file, entitlement: InboxEntitlement(defaults: defaults, mode: .unlimited),
                          write: write, center: center)
    }

    private func song(_ i: Int) -> InboxDraft { InboxDraft(kind: .song, title: "Song \(i)", artist: "A", origin: .searched) }

    private func onDisk() -> Set<String> {
        guard let data = try? Data(contentsOf: file), let book = try? JSONDecoder().decode(InboxBook.self, from: data) else { return [] }
        return Set(book.entries.values.map(\.title))
    }

    func test_should_writeCloseChangesOnce_offTheMainThread() async throws {
        let disk = Disk()
        let store = store(disk.write)
        for i in 0..<50 { store.add(song(i)) }
        XCTAssertEqual(disk.books.count, 0, "nothing on the way")
        // By itself, once the window is over.
        for _ in 0..<500 where disk.books.isEmpty { try await Task.sleep(for: .milliseconds(10)) }
        XCTAssertEqual(disk.books, [store.book])
        XCTAssertEqual(disk.seen.withLock { $0.onMain }, 0)
        await store.written()
        XCTAssertEqual(disk.books.count, 1, "nothing changed since: not written again")
        store.add(song(50))
        await store.written()
        XCTAssertEqual(disk.books.last, store.book)
        XCTAssertEqual(disk.books.count, 2)
    }

    func test_should_neverPutAnOlderBookOverANewerOne_whenAWriteIsSlow() async {
        let disk = Disk(holdsFirst: true)
        let store = store(disk.write)
        store.add(song(1))
        let first = store.book
        let slow = Task { await store.written() }
        await disk.beginning()
        store.add(song(2))
        store.add(song(3))
        disk.go.signal()
        await store.written()
        await slow.value
        XCTAssertEqual(disk.books, [first, store.book])
    }

    func test_should_writeAgain_whenAWriteFailed() async {
        let disk = Disk(failures: 1)
        let store = store(disk.write)
        store.add(song(1))
        await store.written()
        XCTAssertEqual(disk.books, [])
        await store.written()
        XCTAssertEqual(disk.books, [store.book])
    }

    func test_should_haveTheLastStateOnDisk_whenYoinLeavesTheScreen() {
        for name in [UIApplication.didEnterBackgroundNotification, UIApplication.willTerminateNotification] {
            let center = NotificationCenter()
            let store = store(center: center)
            store.replace(with: InboxBook())
            store.add(song(1))
            store.add(song(2))
            center.post(name: name, object: nil)
            XCTAssertEqual(onDisk(), ["Song 1", "Song 2"], name.rawValue)
        }
    }

    func test_should_stayAwakeUntilItIsWritten_whenSomethingChangesInTheBackground() async throws {
        let store = store()
        var given = 0, back = 0, writtenWhenBack: Set<String> = []
        store.isAway = { true }
        store.stayAwake = { [unowned self] in
            InboxAwake(ask: { _ in
                given += 1
                return UIBackgroundTaskIdentifier(rawValue: given)
            }, giveBack: { _ in
                back += 1
                writtenWhenBack = self.onDisk()
            })
        }
        store.add(song(1))
        store.add(song(2))
        XCTAssertEqual(given, 1, "one for both")
        for _ in 0..<500 where back == 0 { try await Task.sleep(for: .milliseconds(10)) }
        XCTAssertEqual(back, 1)
        XCTAssertEqual(writtenWhenBack, ["Song 1", "Song 2"])
    }

    // MARK: Cleaning up

    private func old(_ url: URL) throws {
        try FileManager.default.setAttributes([.modificationDate: Date(timeIntervalSince1970: 0)], ofItemAtPath: url.path)
    }

    private func put(_ name: String, in folder: URL) throws {
        let url = folder.appendingPathComponent(name)
        try Data([1]).write(to: url)
        try old(url)
    }

    private func names(_ folder: URL) throws -> Set<String> { Set(try FileManager.default.contentsOfDirectory(atPath: folder.path)) }

    func test_should_keepAFileAnEntryTook_afterTheSweepHadPickedItToGo() async throws {
        for name in ["gone.jpg", "taken.jpg", "kept.jpg"] { try put(name, in: dir) }
        try Data([1]).write(to: dir.appendingPathComponent("young.jpg"))
        var holds: Set<String> = []
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        await InboxFileSweep.run(in: dir, keep: ["kept.jpg"], drop: ["gone.jpg"], now: now, graceMs: 30_000,
                                 ready: { holds = ["taken.jpg"] }, held: { holds.contains($0) })
        XCTAssertEqual(try names(dir), ["taken.jpg", "kept.jpg", "young.jpg"])
    }

    /// A copy keeps the shared file's own date: it is years old the moment it is there, before any entry has it.
    func test_should_keepASharedFile_whenASweepRunsWhileItComesIn() async throws {
        let store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: UserDefaults(suiteName: "inbox-disk-\(UUID().uuidString)")!))
        let audio = dir.appendingPathComponent("audio")
        let files = InboxAudioFiles(store: store, directory: audio)
        let source = dir.appendingPathComponent("old.mp3")
        try Data(repeating: 7, count: 2_048).write(to: source)
        try old(source)
        files.tags = { _ in
            await files.sweep().value
            return InboxAudioTags(title: "A")
        }
        guard case .kept(let id, _, _, _, _) = await files.importFile(source) else { return XCTFail("not kept") }
        let copy = try XCTUnwrap(store.original(id)?.filePath)
        XCTAssertEqual(try names(audio), [copy])
        await files.sweep().value
        XCTAssertEqual(try names(audio), [copy])
    }

    /// The same song shared again without a cover of its own still shows the one it came with first.
    func test_should_keepACoverAListedEntryStillShows() async throws {
        let store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: UserDefaults(suiteName: "inbox-disk-\(UUID().uuidString)")!))
        let audio = dir.appendingPathComponent("audio")
        try FileManager.default.createDirectory(at: audio, withIntermediateDirectories: true)
        try put("first.cover", in: audio)
        store.add(InboxDraft(kind: .song, title: "A", artist: "B", artworkUrl: InboxAudioFiles.ref("first.cover"), origin: .file))
        try put("stray.cover", in: audio)
        await InboxAudioFiles(store: store, directory: audio).sweep().value
        XCTAssertEqual(try names(audio), ["first.cover"])
    }

    func test_should_letGoOfAFileOnDisk_beforeDeletingIt() async throws {
        let store = store()
        let pictures = dir.appendingPathComponent("pictures")
        try FileManager.default.createDirectory(at: pictures, withIntermediateDirectories: true)
        try put("p.jpg", in: pictures)
        let id = store.add(song(1)).entryId
        store.mutate {
            $0.images[id] = InboxImage(entryId: id, fileName: "p.jpg", mimeType: "image/jpeg", width: 1, height: 1, sizeBytes: 1,
                                       contentHash: "h", screenshot: false, appName: nil)
        }
        await store.written()
        store.mutate { $0.entries[id] = nil }
        await InboxImages(store: store, directory: pictures).sweep().value
        XCTAssertEqual(try names(pictures), [])
        let kept = try JSONDecoder().decode(InboxBook.self, from: Data(contentsOf: file))
        XCTAssertTrue(kept.images.isEmpty)
    }
}
