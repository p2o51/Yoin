import CryptoKit
import Foundation
import ImageIO
import UniformTypeIdentifiers

/// Screenshots and photos in the Inbox (YOI-97, the Inbox as a scrapbook; Android data/inbox/image/InboxImages.kt).
/// Each one shared in, picked or pasted is copied into the app's own Inbox image folder ([directory]: private, never
/// backed up), made no larger than it needs to be (turned the right way up) and kept as an image entry on top of the
/// list at once. Then, in the background and one at a time: its text is read on the device ([reader]), the names in
/// it picked out ([names]: Apple's on-device model, else the AI service set up in Settings, else the rules) and looked
/// for in the listener's accounts ([finder]). Both answers are kept in the Inbox's book, so neither is worked out
/// twice. The picture never leaves the device; its text does only when the AI service in Settings is asked.
///
/// The copy lives as long as the entry is listed, as a shared audio file's does ([sweep]).
@MainActor
final class InboxImages {
    static let shared = InboxImages(store: .shared)

    enum Imported: Equatable, Sendable {
        case kept(entryId: String, wasListed: Bool)
        /// Not a picture iOS can open.
        case notImage
        /// Larger than [maxInputBytes].
        case tooLarge
        /// It couldn't be read (the app took it back, the disk is full).
        case failed
    }

    let store: InboxStore
    let directory: URL
    /// The pictures coming in now, by stem: no entry holds them yet.
    private var incoming: Set<String> = []
    var reader: InboxTextReading = VisionTextReader()
    var names: InboxNameReader = .app
    var finder = InboxImageFinder()
    var clock: () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) }
    var newStem: () -> String = { UUID().uuidString.lowercased() }

    init(store: InboxStore, directory: URL = InboxImages.directory) {
        self.store = store
        self.directory = directory
    }

    /// How long a copy outlives its entry leaving the list: the archive's Undo has had its time.
    nonisolated static let graceMs: Int64 = 30_000
    /// The largest picture taken in.
    nonisolated static let maxInputBytes: Int64 = 40 * 1024 * 1024
    /// Kept no wider than this: a phone screenshot's width, text still sharp.
    nonisolated static let maxWidth = 1600
    /// Kept no larger than this many pixels (a long scrolling screenshot fits).
    nonisolated static let maxPixels = 16 * 1024 * 1024
    /// A copy kept as it came is no larger than this.
    nonisolated static let maxKeptBytes: Int64 = 12 * 1024 * 1024
    /// Most pictures taken in at a time (a share or a pick of many): the free Inbox holds ten things.
    nonisolated static let maxPerShare = 10

    /// The app's Inbox image folder: Application Support/Inbox/images.
    nonisolated static var directory: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        return base.appendingPathComponent("Inbox", isDirectory: true).appendingPathComponent("images", isDirectory: true)
    }

    /// Where [image]'s copy is now.
    func url(_ image: InboxImage) -> URL { directory.appendingPathComponent(image.fileName) }

    // MARK: Taking pictures in

    /// Keeps the picture in [data]; [name] is its file name as the app gave it, [appName] the app it came from.
    func importData(_ data: Data, name: String?, origin: InboxOrigin, appName: String? = nil) async -> Imported {
        guard !data.isEmpty else { return .failed }
        guard Int64(data.count) <= Self.maxInputBytes else { return .tooLarge }
        let hash = SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
        let stem = newStem()
        incoming.insert(stem)
        defer { incoming.remove(stem) }
        let dir = directory
        let made: Kept?
        do {
            try prepareDirectory()
            made = await Task.detached(priority: .userInitiated) { Self.normalize(data, into: dir, stem: stem) }.value
        } catch {
            return .failed
        }
        guard let kept = made else { return .notImage }
        let screenshot = Self.looksLikeScreenshot(name: name, mime: kept.mime, width: kept.width, height: kept.height)
        let result = store.keepImage(hash: hash, origin: origin, appName: appName, image: { id in
            InboxImage(entryId: id, fileName: kept.fileName, mimeType: kept.mime, width: kept.width, height: kept.height,
                       sizeBytes: kept.bytes, contentHash: hash, screenshot: screenshot, appName: appName)
        }, copyExists: { [directory] in FileManager.default.fileExists(atPath: directory.appendingPathComponent($0.fileName).path) })
        if result.reusedCopy { try? FileManager.default.removeItem(at: directory.appendingPathComponent(kept.fileName)) }
        poke()
        return .kept(entryId: result.result.entryId, wasListed: result.result.wasListed)
    }

    /// Keeps the picture at [url] (a file the share extension copied, when [move]: removed once read).
    func importFile(_ url: URL, name: String? = nil, origin: InboxOrigin, appName: String? = nil, move: Bool = false) async -> Imported {
        let scoped = url.startAccessingSecurityScopedResource()
        defer {
            if scoped { url.stopAccessingSecurityScopedResource() }
            if move { try? FileManager.default.removeItem(at: url) }
        }
        let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize).map(Int64.init)
        if let size, size > Self.maxInputBytes { return .tooLarge }
        guard let data = try? Data(contentsOf: url) else { return .failed }
        return await importData(data, name: name ?? url.lastPathComponent, origin: origin, appName: appName)
    }

    // MARK: The worker

    private var working = false
    private var again = false

    /// Wakes the worker: something may be waiting to be read or looked for. One picture at a time, in the order
    /// they were listed.
    func poke() {
        if working {
            again = true
            return
        }
        working = true
        Task { [weak self] in
            guard let self else { return }
            repeat {
                again = false
                await workAll()
            } while again
            working = false
        }
    }

    /// Waits until the worker is idle (tests).
    func idle() async {
        while working { try? await Task.sleep(for: .milliseconds(20)) }
    }

    private func workAll() async {
        for image in store.imagesToWork {
            if image.textState == .pending { await read(image) }
            if let now = store.image(image.entryId), now.textState == .read, now.songsState == .pending,
               store.entry(now.entryId)?.state == .inbox {
                await check(now)
            }
        }
    }

    /// Reads [image]'s words now.
    private func read(_ image: InboxImage) async {
        let file = url(image)
        guard FileManager.default.fileExists(atPath: file.path) else {
            store.setImageText(image.entryId, state: .failed, text: nil, lines: [])
            return
        }
        do {
            let readings = try await reader.read(file, width: image.width, height: image.height)
            // Cleared or read again meanwhile: this reading is for nothing.
            guard store.image(image.entryId)?.textState == .pending else { return }
            let lines = InboxImageText.merge(readings)
            let text = lines.map(\.text).joined(separator: "\n")
            let empty = lines.allSatisfy { $0.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            store.setImageText(image.entryId, state: empty ? .none : .read, text: empty ? nil : text, lines: empty ? [] : lines)
        } catch {
            store.setImageText(image.entryId, state: .failed, text: nil, lines: [])
        }
    }

    /// What earlier look-ups of a picture's names settled, by its entry, while some are still to be asked about; good
    /// for the accounts asked.
    private var rounds: [String: (accounts: [String], settled: [InboxImageCandidate: ImageSong?])] = [:]

    /// Picks the names out of [image]'s text (once: they are kept) and looks for them; those no account answered for
    /// are kept as not looked for and tried again later, they alone ([retryUnreached]; by itself once an account that
    /// asked to be left alone has been).
    private func check(_ image: InboxImage) async {
        let id = image.entryId
        let candidates: [InboxImageCandidate]
        if let kept = image.names {
            candidates = kept
        } else {
            let read = await names.read(image.lines) { [store] in store.markImageTextSent(id) }
            guard store.image(id)?.textState == .read else { return }
            store.setImageNames(id, read.candidates, by: read.by, textSent: read.textSent)
            candidates = read.candidates
        }
        if candidates.isEmpty {
            store.setImageSongs(id, [], namesBy: nil)
            return
        }
        let text = image.text ?? image.lines.map(\.text).joined(separator: "\n")
        let accounts = finder.accounts().map(\.id)
        let earlier = rounds[id].flatMap { $0.accounts == accounts ? $0.settled : nil } ?? [:]
        let looked = await finder.look(candidates.filter { earlier[$0] == nil }, readText: text)
        // Cleared or read again meanwhile: these names are another reading's.
        guard let now = store.image(id), now.textState == .read, now.names == candidates else { return }
        // Hand-made changes since (a song saved, torn off or picked) stand.
        let settled = earlier.merging(looked.settled) { _, new in new }
        let songs = candidates.compactMap { name -> ImageSong? in
            if let song = settled[name] { return song }
            return name.weak ? nil : ImageSong(key: name.key, candidateTitle: name.title, candidateArtist: name.artist,
                                               state: .unlooked, lines: name.lines)
        }
        if candidates.allSatisfy({ settled[$0] != nil }) {
            rounds[id] = nil
            store.setImageSongs(id, merged(songs, before: now.songs), namesBy: nil)
        } else {
            rounds[id] = (accounts, settled)
            store.setImageUnreached(id, merged(songs, before: now.songs))
            if let rest = looked.rest { goOn(in: rest) }
        }
    }

    /// The names left because an account wants to be left alone are looked for once it has been.
    private func goOn(in rest: TimeInterval) {
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(rest))
            self?.retryUnreached()
        }
    }

    /// [songs], each one the listener worked on by hand kept as they left it, and hand-found ones not in [songs] kept.
    private func merged(_ songs: [ImageSong], before: [ImageSong]) -> [ImageSong] {
        let touched = Dictionary(before.filter(\.touched).map { ($0.key, $0) }, uniquingKeysWith: { a, _ in a })
        let keys = Set(songs.map(\.key))
        return songs.map { touched[$0.key] ?? $0 } + before.filter { $0.touched && !keys.contains($0.key) }
    }

    // MARK: What the page asks

    /// 重新识别: read again from the start.
    func reread(_ entryId: String) {
        rounds[entryId] = nil
        store.clearImageReading(entryId, state: .pending)
        poke()
    }

    /// 清除识别结果: the words read and the songs found go; the picture stays.
    func clear(_ entryId: String) {
        rounds[entryId] = nil
        store.clearImageReading(entryId, state: .cleared)
    }

    /// 再找一次: the names looked up again (an account added since, a search that failed).
    func recheck(_ entryId: String) {
        store.recheckImage(entryId)
        poke()
    }

    /// Its page opened: a read that failed, or a look-up no account answered, is tried again now.
    func opened(_ entryId: String) {
        let read = store.retryImage(entryId)
        let looked = store.retryUnreached(entryId)
        if read || looked { poke() }
    }

    /// The network back, Yoin in front, an account added: the names no account could be asked about, again.
    func retryUnreached() {
        if store.retryUnreached() { poke() }
    }

    func updateSong(_ entryId: String, key: String, _ change: (ImageSong?) -> ImageSong?) {
        store.updateImageSong(entryId, key: key, change)
    }

    /// The songs a search for [query] turns up in each account: the 改 picker and the search field.
    func choices(_ query: String) async throws -> [ImageSearchHit] { try await finder.choices(query) }

    // MARK: Files

    /// Deletes the copies of entries no longer listed once [graceMs] has passed since they left, and anything else in
    /// the folder that old no entry holds. What goes is settled at once, the files off the main thread
    /// ([InboxFileSweep]): the task is done when they are gone.
    @discardableResult
    func sweep(graceMs: Int64 = InboxImages.graceMs) -> Task<Void, Never> {
        let now = clock()
        var keep = Set<String>()
        var drop = Set<String>()
        var left: [String] = []
        for (image, entry) in store.imagesWithEntries {
            let kept = entry?.state == .inbox || (store.unlimited && entry?.state == .archived)
            let leftLately = entry.map { now - $0.updatedAt < graceMs } ?? false
            if kept || leftLately {
                keep.insert(image.fileName)
            } else {
                left.append(image.entryId)
                drop.insert(image.fileName)
            }
        }
        if !left.isEmpty { store.mutate { book in left.forEach { book.deleteImage($0) } } }
        return Task { [directory, store, keep, drop] in
            await InboxFileSweep.run(in: directory, keep: keep, drop: drop, now: now, graceMs: graceMs,
                                     ready: { await store.written() }, held: { self.holds($0) })
        }
    }

    /// Whether an entry has [file] now, or it is coming in.
    private func holds(_ file: String) -> Bool {
        incoming.contains((file as NSString).deletingPathExtension)
            || store.book.images.values.contains { $0.fileName == file }
    }

    /// Sweeps once [delay] has passed (an archive's Undo).
    func sweep(after delay: Duration) {
        Task { @MainActor [weak self] in
            try? await Task.sleep(for: delay)
            self?.sweep()
        }
    }

    private func prepareDirectory() throws {
        var dir = directory
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? dir.setResourceValues(values)
    }

    // MARK: Pictures as they are kept

    struct Kept: Sendable {
        var fileName: String
        var mime: String
        var width: Int
        var height: Int
        var bytes: Int64
    }

    /// [data] written into [dir] as it will be kept: as it came when it is a JPEG or PNG of a sensible size the right
    /// way up; else decoded, turned upright, scaled to fit [maxWidth] and [maxPixels], and written as a JPEG. Nil when
    /// it isn't a picture iOS can open.
    nonisolated static func normalize(_ data: Data, into dir: URL, stem: String) -> Kept? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil), CGImageSourceGetCount(source) > 0,
              let props = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let w = props[kCGImagePropertyPixelWidth] as? Int, let h = props[kCGImagePropertyPixelHeight] as? Int,
              w > 0, h > 0 else { return nil }
        let orientation = (props[kCGImagePropertyOrientation] as? UInt32) ?? 1
        let type = CGImageSourceGetType(source).map { $0 as String }
        let asIs: (ext: String, mime: String)? = switch type {
        case UTType.jpeg.identifier: ("jpg", "image/jpeg")
        case UTType.png.identifier: ("png", "image/png")
        default: nil
        }
        // Rotated a quarter turn: the upright copy is the other way round.
        let quarter = orientation >= 5 && orientation <= 8
        let (uw, uh) = quarter ? (h, w) : (w, h)
        if let asIs, orientation == 1, w <= maxWidth, w * h <= maxPixels, Int64(data.count) <= maxKeptBytes {
            let name = "\(stem).\(asIs.ext)"
            guard (try? data.write(to: dir.appendingPathComponent(name), options: .atomic)) != nil else { return nil }
            return Kept(fileName: name, mime: asIs.mime, width: w, height: h, bytes: Int64(data.count))
        }
        let scale = min(1.0, Double(maxWidth) / Double(uw), (Double(maxPixels) / Double(uw * uh)).squareRoot())
        let longest = Int((Double(max(uw, uh)) * scale).rounded())
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: max(longest, 1),
            kCGImageSourceShouldCacheImmediately: true,
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        let name = "\(stem).jpg"
        let out = dir.appendingPathComponent(name)
        guard let dest = CGImageDestinationCreateWithURL(out as CFURL, UTType.jpeg.identifier as CFString, 1, nil) else { return nil }
        CGImageDestinationAddImage(dest, image, [kCGImageDestinationLossyCompressionQuality: 0.9] as CFDictionary)
        guard CGImageDestinationFinalize(dest) else { return nil }
        let bytes = (try? out.resourceValues(forKeys: [.fileSizeKey]).fileSize).map(Int64.init) ?? 0
        return Kept(fileName: name, mime: "image/jpeg", width: image.width, height: image.height, bytes: bytes)
    }

    nonisolated static let screenshotNames = ["screenshot", "screen_shot", "screen shot", "截屏", "截图", "スクリーンショット",
                                              "スクショ", "capture"]

    /// By its name ("Screenshot 2026…"), else by its kind and shape (a tall PNG) (Android looksLikeScreenshot).
    nonisolated static func looksLikeScreenshot(name: String?, mime: String?, width: Int, height: Int) -> Bool {
        let n = (name ?? "").lowercased()
        if screenshotNames.contains(where: { n.contains($0) }) { return true }
        return (mime == "image/png" || mime == "image/webp") && Double(height) >= Double(width) * 1.6
    }
}
