import CryptoKit
import Foundation
import os

/// Consolidated cover color cache persisted across cold launches (YOI-74; mirrors Android
/// `BackdropPaletteDiskStore`).
///
/// One compact file in `Caches/YoinCovers/backdrop_palettes.txt` maps the SHA-256 hash of each
/// normalised `CoverRef.key` (never raw URLs or auth tokens) to its extracted `(seedArgb,
/// lightArgb, darkArgb)` palette. Preloaded on a background queue at process start (`YoinApp.init`)
/// so `CoverArtwork.slot(_:)` can populate every Home and Library cover's true colors on Frame 1
/// without per-cover main-thread disk reads.
final class CoverColorDiskStore: @unchecked Sendable {
    static let shared = CoverColorDiskStore(file: CoverColorDiskStore.defaultFile)

    static let header = "yoin-backdrop-palettes 1"
    static let hashLength = 64
    static let defaultMaxEntries = 4096
    static let firstReadWaitSeconds: TimeInterval = 0.06
    static let flushDelaySeconds: TimeInterval = 2.0

    struct Record: Equatable, Sendable {
        var seedArgb: Int
        var lightArgb: Int?
        var darkArgb: Int?

        init(seedArgb: Int, lightArgb: Int?, darkArgb: Int?) {
            self.seedArgb = seedArgb
            self.lightArgb = lightArgb
            self.darkArgb = darkArgb
        }

        init(_ colors: CoverArtwork.Colors) {
            self.seedArgb = colors.seedArgb
            self.lightArgb = colors.lightArgb
            self.darkArgb = colors.darkArgb
        }

        var colors: CoverArtwork.Colors {
            CoverArtwork.Colors(seedArgb: seedArgb, lightArgb: lightArgb, darkArgb: darkArgb)
        }
    }

    private struct State {
        var records: [String: Record] = [:]
        /// Oldest first, most recently used last.
        var order: [String] = []
        var loadStarted = false
        var loadFinished = false
        var flushGeneration = 0
    }

    private let file: URL
    private let maxEntries: Int
    private let state = OSAllocatedUnfairLock<State>(initialState: State())
    private let hashCache = OSAllocatedUnfairLock<[String: String]>(initialState: [:])
    private let loaded = DispatchSemaphore(value: 0)
    private let ioQueue = DispatchQueue(label: "com.gpo.yoin.palette-disk-store", qos: .userInitiated)

    init(file: URL, maxEntries: Int = defaultMaxEntries) {
        self.file = file
        self.maxEntries = max(1, maxEntries)
    }

    /// Starts reading the persisted file on the background queue. Safe to call more than once.
    func startLoading() {
        let shouldStart: Bool = state.withLock { s in
            guard !s.loadStarted else { return false }
            s.loadStarted = true
            return true
        }
        guard shouldStart else { return }
        ioQueue.async { [weak self] in
            guard let self else { return }
            self.readFromDisk()
            self.state.withLock { $0.loadFinished = true }
            self.loaded.signal()
        }
    }

    /// Returns the persisted colors for a normalised cover key (`CoverRef.key`), or nil.
    /// Waits briefly (up to `firstReadWaitSeconds`) on the first read if startup loading is still in flight.
    func get(key: String) -> CoverArtwork.Colors? {
        ensureLoaded()
        let digest = hash(for: key)
        return state.withLock { s -> CoverArtwork.Colors? in
            guard let record = s.records[digest] else { return nil }
            Self.touchOrder(&s.order, hash: digest)
            return record.colors
        }
    }

    /// Stores extracted colors for `key` and schedules a debounced atomic write to disk.
    func put(key: String, colors: CoverArtwork.Colors) {
        let record = Record(colors)
        let digest = hash(for: key)
        let pendingGen: Int? = state.withLock { s in
            let same = s.records[digest] == record
            s.records[digest] = record
            Self.touchOrder(&s.order, hash: digest)
            while s.order.count > maxEntries {
                let evicted = s.order.removeFirst()
                s.records.removeValue(forKey: evicted)
            }
            guard !same else { return nil }
            s.flushGeneration += 1
            return s.flushGeneration
        }
        if let pendingGen {
            scheduleFlush(generation: pendingGen)
        }
    }

    /// Writes immediately on the caller's thread (unit tests).
    func flushNowForTesting() {
        state.withLock { $0.flushGeneration += 1 }
        writeToDisk()
    }

    /// Waits for `startLoading()` to finish (unit tests).
    func waitForLoadForTesting() {
        startLoading()
        let alreadyDone = state.withLock { $0.loadFinished }
        if !alreadyDone {
            loaded.wait()
            loaded.signal()
        }
    }

    func hash(for key: String) -> String {
        if let hit = hashCache.withLock({ $0[key] }) { return hit }
        let digest = Self.sha256Hex(key)
        hashCache.withLock { cache in
            if cache.count > maxEntries * 2 { cache.removeAll(keepingCapacity: true) }
            cache[key] = digest
        }
        return digest
    }

    private func ensureLoaded() {
        let (started, finished) = state.withLock { ($0.loadStarted, $0.loadFinished) }
        if finished { return }
        if !started { startLoading() }
        if loaded.wait(timeout: .now() + Self.firstReadWaitSeconds) == .success {
            // Re-signal so subsequent waiters don't block.
            loaded.signal()
        }
    }

    private func scheduleFlush(generation: Int) {
        ioQueue.asyncAfter(deadline: .now() + Self.flushDelaySeconds) { [weak self] in
            guard let self else { return }
            let stillCurrent = self.state.withLock { $0.flushGeneration == generation }
            if stillCurrent {
                self.writeToDisk()
            }
        }
    }

    private func readFromDisk() {
        guard let text = try? String(contentsOf: file, encoding: .utf8) else { return }
        let lines = text.split(whereSeparator: \.isNewline)
        guard let first = lines.first, first == Self.header else { return }
        var loadedRecords: [(String, Record)] = []
        loadedRecords.reserveCapacity(min(lines.count, maxEntries))
        // File is written MRU first; read in reverse so oldest enters first and MRU ends up last.
        for rawLine in lines.dropFirst().reversed() {
            let parts = rawLine.split(separator: " ", omittingEmptySubsequences: true)
            guard parts.count == 4, parts[0].count == Self.hashLength else { continue }
            let h = String(parts[0])
            guard let seed = UInt32(parts[1], radix: 16) else { continue }
            let light: Int? = parts[2] == "-" ? nil : UInt32(parts[2], radix: 16).map(Int.init)
            let dark: Int? = parts[3] == "-" ? nil : UInt32(parts[3], radix: 16).map(Int.init)
            if parts[2] != "-" && light == nil { continue }
            if parts[3] != "-" && dark == nil { continue }
            loadedRecords.append((h, Record(seedArgb: Int(seed), lightArgb: light, darkArgb: dark)))
        }
        let immutableRecords = loadedRecords
        state.withLock { s in
            for (h, rec) in immutableRecords {
                // Keep any newer value written in memory before disk load finished.
                if s.records[h] == nil {
                    s.records[h] = rec
                    s.order.insert(h, at: 0)
                }
            }
            while s.order.count > maxEntries {
                let evicted = s.order.removeFirst()
                s.records.removeValue(forKey: evicted)
            }
        }
    }

    private func writeToDisk() {
        let snapshot: [(String, Record)] = state.withLock { s in
            return s.order.reversed().compactMap { h in
                s.records[h].map { (h, $0) }
            }
        }
        var out = Self.header + "\n"
        out.reserveCapacity(snapshot.count * 96 + 32)
        for (h, rec) in snapshot {
            out += h
            out += " "
            out += String(UInt32(truncatingIfNeeded: rec.seedArgb), radix: 16)
            out += " "
            out += rec.lightArgb.map { String(UInt32(truncatingIfNeeded: $0), radix: 16) } ?? "-"
            out += " "
            out += rec.darkArgb.map { String(UInt32(truncatingIfNeeded: $0), radix: 16) } ?? "-"
            out += "\n"
        }
        let dir = file.deletingLastPathComponent()
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        try? Data(out.utf8).write(to: file, options: .atomic)
    }

    private static func touchOrder(_ order: inout [String], hash: String) {
        if order.last == hash { return }
        if let idx = order.firstIndex(of: hash) {
            order.remove(at: idx)
        }
        order.append(hash)
    }

    private static let hexDigits: [UInt8] = Array("0123456789abcdef".utf8)

    static func sha256Hex(_ key: String) -> String {
        let digest = SHA256.hash(data: Data(key.utf8))
        var bytes = [UInt8]()
        bytes.reserveCapacity(hashLength)
        for b in digest {
            bytes.append(hexDigits[Int(b >> 4)])
            bytes.append(hexDigits[Int(b & 0x0f)])
        }
        return String(decoding: bytes, as: UTF8.self)
    }

    private static let defaultFile: URL = {
        let dir = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("YoinCovers", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("backdrop_palettes.txt")
    }()
}
