import Foundation

/// Deletes the files in one of the Inbox's folders that nothing holds any more (its audio's, its pictures'), off the
/// main thread. Which go is worked out from what the Inbox held as the sweep began, and asked again for each one right
/// before it goes: what an entry took meanwhile stays.
enum InboxFileSweep {
    /// The names in [directory] to delete: not in [keep], and in [drop] or untouched for [graceMs].
    static func candidates(in directory: URL, keep: Set<String>, drop: Set<String>, now: Int64, graceMs: Int64) -> [URL] {
        let files = (try? FileManager.default.contentsOfDirectory(
            at: directory, includingPropertiesForKeys: [.contentModificationDateKey])) ?? []
        return files.filter { file in
            let name = file.lastPathComponent
            guard !keep.contains(name) else { return false }
            if drop.contains(name) { return true }
            let modified = (try? file.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate)
                .map { Int64($0.timeIntervalSince1970 * 1000) } ?? 0
            return now - modified >= graceMs
        }
    }

    /// [ready] is awaited before the first deletion (the book that let go of the files is on disk by then); [held]
    /// says whether an entry has a file by now.
    @concurrent
    static func run(in directory: URL, keep: Set<String>, drop: Set<String>, now: Int64, graceMs: Int64,
                    ready: @MainActor @Sendable () async -> Void, held: @MainActor @Sendable (String) -> Bool) async {
        let files = candidates(in: directory, keep: keep, drop: drop, now: now, graceMs: graceMs)
        guard !files.isEmpty else { return }
        await ready()
        for file in files where await !held(file.lastPathComponent) {
            try? FileManager.default.removeItem(at: file)
        }
    }
}
