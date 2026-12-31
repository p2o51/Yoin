import Foundation
import os

/// Writes the Inbox's book to its file (and what came back to its pictures to the one beside it), off the main thread. What changes within [window] of the first change is one
/// write, of the newest book. Every write goes through one serial queue and takes the newest book as it starts, so an
/// older book never lands on a newer one. A write that failed waits for the next one ([save], [flush], [written]).
final class InboxBookWriter: Sendable {
    /// The most a killed app loses: this long, and the write itself.
    static let windowMs = 300

    typealias Write = @Sendable (Data, URL) throws -> Void

    private struct State: Sendable {
        /// The newest book not written yet.
        var waiting: InboxBook?
        /// A write is on its way at the window's end.
        var timed = false
        /// What came back to the pictures, as it was last written; nil: not since Yoin started.
        var copied: InboxCopiedFile?
    }

    private let url: URL
    private let write: Write
    private let queue = DispatchQueue(label: "com.gpo.yoin.inbox", qos: .utility)
    private let state = OSAllocatedUnfairLock(initialState: State())

    init(url: URL, write: @escaping Write = InboxBookWriter.toDisk) {
        self.url = url
        self.write = write
    }

    /// Takes [book], to be written at the window's end.
    func save(_ book: InboxBook) {
        let first = state.withLock { s in
            s.waiting = book
            defer { s.timed = true }
            return !s.timed
        }
        guard first else { return }
        queue.asyncAfter(deadline: .now() + .milliseconds(Self.windowMs)) { [self] in
            state.withLock { $0.timed = false }
            writeWaiting()
        }
    }

    /// Writes what waits now; returns once everything saved before the call is on disk.
    func written() async {
        await withCheckedContinuation { done in
            queue.async { [self] in
                writeWaiting()
                done.resume()
            }
        }
    }

    /// The same, holding the caller up: for when Yoin may be stopped at any moment.
    func flush() { queue.sync { writeWaiting() } }

    private func writeWaiting() {
        guard let book = state.withLock({ s in
            defer { s.waiting = nil }
            return s.waiting
        }) else { return }
        do {
            try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            // First, so that no song of a text is ever on disk without it.
            let copied = InboxCopiedFile(book), file = InboxCopiedFile.url(beside: url)
            let known = state.withLock { $0.copied }
            if copied != known, known != nil || !copied.isEmpty || FileManager.default.fileExists(atPath: file.path) {
                try write(JSONEncoder().encode(copied), file)
                state.withLock { $0.copied = copied }
            }
            try write(JSONEncoder().encode(book), url)
        } catch {
            // Kept for the next write, unless a newer one came meanwhile.
            state.withLock { if $0.waiting == nil { $0.waiting = book } }
        }
    }

    static let toDisk: Write = { data, url in
        try data.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }
}
