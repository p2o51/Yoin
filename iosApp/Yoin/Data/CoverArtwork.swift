import CoreImage
import CryptoKit
import ImageIO
import SwiftUI
import UIKit
import os

/// A server cover image. `key` names the image without the auth query
/// (`t`, `s`), so the disk cache survives a new sign-in's fresh salt.
struct CoverRef: Hashable, Sendable {
    var url: URL
    var key: String

    init(url: URL) {
        self.url = url
        if let plex = PlexUrls.coverCacheKey(url) {
            key = plex
            return
        }
        let c = URLComponents(url: url, resolvingAgainstBaseURL: false)
        let keep = Set(["id", "size"])
        let query = (c?.queryItems ?? []).filter { keep.contains($0.name) }
            .sorted { $0.name < $1.name }.map { "\($0.name)=\($0.value ?? "")" }.joined(separator: "&")
        key = "\(c?.host ?? ""):\(c?.port.map(String.init) ?? "")\(c?.path ?? "")?\(query)"
    }
}

/// Real cover images: memory (per-cover observable slots) and disk
/// (Caches/YoinCovers), and the colors read off each one with the same
/// Palette pass Android runs (`CoverSeed`). A view that draws a cover asks
/// for it (`load`); everything that reads the cover's colors redraws, on the
/// effects spring, when the image lands.
final class CoverArtwork: @unchecked Sendable {
    static let shared = CoverArtwork()

    /// The three palette colors of a loaded cover, and its Palette seed.
    struct Colors: Hashable, Sendable {
        var a: Color
        var b: Color
        var c: Color
        var seedArgb: Int
        var lightArgb: Int?
        var darkArgb: Int?
        var bArgb: Int

        init(seedArgb: Int, lightArgb: Int?, darkArgb: Int?) {
            let seed = CoverScheme.color(seedArgb)
            let bColor = lightArgb.map(CoverScheme.color) ?? seed.mix(with: .white, by: 0.55, in: .perceptual)
            let cColor = darkArgb.map(CoverScheme.color) ?? seed.mix(with: .black, by: 0.55, in: .perceptual)
            self.a = seed
            self.b = bColor
            self.c = cColor
            self.seedArgb = seedArgb
            self.lightArgb = lightArgb
            self.darkArgb = darkArgb
            self.bArgb = lightArgb ?? CoverScheme.argb(of: bColor)
        }
    }

    @Observable
    final class Slot: @unchecked Sendable {
        @ObservationIgnored private let _$observationRegistrar = StoreFirst()
        var image: UIImage?
        var cardImage: UIImage?
        var colors: Colors?
        /// The last try to load it got no image; false again once one lands.
        var failed = false
        @ObservationIgnored var imageMaxPixel = 0
        @ObservationIgnored var lastUse = Date.distantPast
    }

    private struct FetchResult: @unchecked Sendable {
        let image: UIImage
        let cardImage: UIImage?
        let colors: Colors?
        let maxPixel: Int
        let fromDisk: Bool
    }

    @MainActor
    private final class InFlightLoad {
        let task: Task<Void, Never>
        var waiters = 0
        let maxPixel: Int
        let needCardImage: Bool

        init(task: Task<Void, Never>, maxPixel: Int, needCardImage: Bool) {
            self.task = task
            self.maxPixel = maxPixel
            self.needCardImage = needCardImage
        }
    }

    static let gridMaxPixel = 320
    static let defaultMaxPixel = 640

    private let slots = OSAllocatedUnfairLock<[String: Slot]>(initialState: [:])
    @MainActor private var tasks: [String: InFlightLoad] = [:]
    @MainActor private var loadedImageCount = 0
    /// Decoded images kept in memory; older ones drop their image (the colors stay).
    /// Grid thumbnails decode at 320px (~400 KB RGBA each), so 600 on iPhone prevents scroll-back
    /// eviction/re-decode thrashing while `didReceiveMemoryWarningNotification` trims immediately under pressure.
    @MainActor private static let memoryLimit: Int = UIDevice.current.userInterfaceIdiom == .pad ? 700 : 600
    private static let trimHysteresis = 48
    private static let cardImageSize = 48
    private static let cardBlurSigma: Double = 8
    private static let ciContext = CIContext(options: [.cacheIntermediates: false])
    /// Keep background ImageIO concurrency bounded to 2 so P-cores stay free for 120 Hz scroll.
    private static let decodeLimiter = DecodeLimiter(limit: 2)
    private static let log = Logger(subsystem: "com.gpo.yoin", category: "covers")

    init() {
        NotificationCenter.default.addObserver(forName: UIApplication.didReceiveMemoryWarningNotification,
                                               object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.trimMemory(targetLimit: 64) }
        }
    }

    private actor DecodeLimiter {
        private let limit: Int
        private var active = 0
        private var waiters: [CheckedContinuation<Void, Never>] = []

        init(limit: Int) { self.limit = limit }

        func acquire() async {
            if active < limit {
                active += 1
                return
            }
            await withCheckedContinuation { waiters.append($0) }
        }

        func release() {
            if !waiters.isEmpty {
                let next = waiters.removeFirst()
                next.resume()
            } else {
                active = max(0, active - 1)
            }
        }
    }

    func slot(_ ref: CoverRef) -> Slot {
        if let existing = slots.withLock({ $0[ref.key] }) {
            return existing
        }
        // Check the preloaded single-file palette cache first (zero per-cover disk I/O on Frame 1),
        // falling back once to any legacy per-cover .colors sidecar and backfilling the store.
        let persisted: Colors?
        if let hit = CoverColorDiskStore.shared.get(key: ref.key) {
            persisted = hit
        } else {
            let sidecar = Self.file(for: ref.key).appendingPathExtension("colors")
            if let legacy = (try? Data(contentsOf: sidecar)).flatMap(Self.decodeColors) {
                CoverColorDiskStore.shared.put(key: ref.key, colors: legacy)
                persisted = legacy
            } else {
                persisted = nil
            }
        }
        return slots.withLock { all in
            if let existing = all[ref.key] { return existing }
            let s = Slot()
            s.colors = persisted
            all[ref.key] = s
            return s
        }
    }

    /// The cover's colors once loaded (tracked: readers redraw when they land).
    func colors(_ ref: CoverRef) -> Colors? { slot(ref).colors }

    /// The cover has no image and the last try to load one failed (tracked): a playlist shows its letter cover.
    func failed(_ ref: CoverRef) -> Bool {
        let slot = slot(ref)
        return slot.failed && slot.image == nil
    }

    /// The cover's image once loaded (tracked).
    func image(_ ref: CoverRef) -> UIImage? { slot(ref).image }

    /// Pre-blurred tiny cover for Home cards once loaded (tracked).
    func cardImage(_ ref: CoverRef) -> UIImage? { slot(ref).cardImage }

    /// Loads the image (disk, else network) and its colors; no-op when already in memory at the requested resolution.
    /// Only generates the pre-blurred Home `cardImage` when `needCardImage` is true so Library grid scrolls skip CoreImage blur.
    @MainActor
    func load(_ ref: CoverRef, maxPixel: Int = defaultMaxPixel, needCardImage: Bool = false) async {
        guard !Task.isCancelled else { return }
        let slot = slot(ref)
        slot.lastUse = .now
        if let existing = slot.image, slot.imageMaxPixel >= maxPixel {
            if !needCardImage || slot.cardImage != nil { return }
            let card = await Task.detached(priority: .userInitiated) {
                Self.makeCardImage(from: existing)
            }.value
            if slot.cardImage == nil { slot.cardImage = card }
            return
        }
        if let running = tasks[ref.key] {
            running.waiters += 1
            await withTaskCancellationHandler {
                await running.task.value
            } onCancel: {
                Task { @MainActor in
                    running.waiters -= 1
                    if running.waiters <= 0 { running.task.cancel() }
                }
            }
            running.waiters = max(0, running.waiters - 1)
            // If an earlier lower-res or non-card load finished, upgrade if caller still needs more.
            if !Task.isCancelled, (slot.image == nil || slot.imageMaxPixel < maxPixel || (needCardImage && slot.cardImage == nil)) {
                await load(ref, maxPixel: maxPixel, needCardImage: needCardImage)
            }
            return
        }
        let targetMaxPixel = max(maxPixel, slot.imageMaxPixel)
        let innerTask = Task { @MainActor in
            defer { tasks[ref.key] = nil }
            guard !Task.isCancelled else { return }
            let fetched = await Self.fetch(ref, maxPixel: targetMaxPixel, needCardImage: needCardImage)
            guard !Task.isCancelled else { return }
            guard let result = fetched else {
                if slot.image == nil, !slot.failed { slot.failed = true }
                return
            }
            let hadImage = slot.image != nil
            let hadColors = slot.colors != nil
            let applyImage = {
                if slot.failed { slot.failed = false }
                if slot.image == nil || result.maxPixel >= slot.imageMaxPixel {
                    slot.image = result.image
                    slot.imageMaxPixel = result.maxPixel
                }
                if let card = result.cardImage {
                    slot.cardImage = card
                }
            }
            let applyColors = {
                if slot.colors != result.colors {
                    slot.colors = result.colors
                }
            }
            if result.fromDisk {
                applyImage()
                if hadColors || result.colors == nil {
                    applyColors()
                } else {
                    // Legacy cached image without a .colors sidecar yet: glide
                    // the newly extracted color in rather than snapping abruptly.
                    withAnimation(Yoin.effects) { applyColors() }
                }
            } else {
                withAnimation(Yoin.effects) {
                    applyImage()
                    applyColors()
                }
            }
            if !hadImage && slot.image != nil {
                loadedImageCount += 1
            }
            trimMemory()
        }
        let entry = InFlightLoad(task: innerTask, maxPixel: targetMaxPixel, needCardImage: needCardImage)
        entry.waiters = 1
        tasks[ref.key] = entry
        await withTaskCancellationHandler {
            await innerTask.value
        } onCancel: {
            Task { @MainActor in
                entry.waiters -= 1
                if entry.waiters <= 0 { entry.task.cancel() }
            }
        }
        entry.waiters = max(0, entry.waiters - 1)
    }

    @MainActor
    private func trimMemory(targetLimit: Int? = nil) {
        let limit = targetLimit ?? Self.memoryLimit
        let threshold = targetLimit == nil ? limit + Self.trimHysteresis : limit
        guard loadedImageCount > threshold else { return }
        let loaded = slots.withLock { $0.values.filter { $0.image != nil } }
        loadedImageCount = loaded.count
        guard loaded.count > threshold else { return }
        let dropCount = loaded.count - limit
        for s in loaded.sorted(by: { $0.lastUse < $1.lastUse }).prefix(dropCount) {
            s.image = nil
            s.cardImage = nil
            s.imageMaxPixel = 0
        }
        loadedImageCount = loaded.count - dropCount
    }

    // MARK: Fetch + decode (off the main thread)

    private static let directory: URL = {
        let dir = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("YoinCovers", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }()

    private static let hexDigits: [UInt8] = Array("0123456789abcdef".utf8)

    static func file(for key: String) -> URL {
        let digest = SHA256.hash(data: Data(key.utf8))
        var bytes = [UInt8]()
        bytes.reserveCapacity(64)
        for b in digest {
            bytes.append(hexDigits[Int(b >> 4)])
            bytes.append(hexDigits[Int(b & 0x0f)])
        }
        let hash = String(decoding: bytes, as: UTF8.self)
        return directory.appendingPathComponent(hash)
    }

    private static func fetch(_ ref: CoverRef, maxPixel: Int, needCardImage: Bool) async -> FetchResult? {
        guard !Task.isCancelled else { return nil }
        let file = file(for: ref.key)
        let sidecar = file.appendingPathExtension("colors")
        await decodeLimiter.acquire()
        if Task.isCancelled {
            await decodeLimiter.release()
            return nil
        }
        let disk = await Task.detached(priority: .userInitiated, operation: { () -> FetchResult? in
            guard let data = try? Data(contentsOf: file),
                  let image = decode(data, maxPixel: maxPixel) else { return nil }
            let card = needCardImage ? makeCardImage(from: image) : nil
            var loadedColors = CoverColorDiskStore.shared.get(key: ref.key)
                ?? (try? Data(contentsOf: sidecar)).flatMap(decodeColors)
            if loadedColors == nil, let computed = colors(of: image) {
                loadedColors = computed
                try? encodeColors(computed).write(to: sidecar, options: .atomic)
            }
            if let loadedColors {
                CoverColorDiskStore.shared.put(key: ref.key, colors: loadedColors)
            }
            return FetchResult(image: image, cardImage: card, colors: loadedColors, maxPixel: maxPixel, fromDisk: true)
        }).value
        await decodeLimiter.release()
        if let disk {
            return disk
        }

        guard !Task.isCancelled else { return nil }
        let body: Data
        do {
            let (data, response) = try await URLSession.shared.data(from: ref.url)
            guard (response as? HTTPURLResponse)?.statusCode ?? 200 == 200 else { return nil }
            body = data
        } catch {
            log.info("cover fetch failed: \(error.localizedDescription, privacy: .public)")
            return nil
        }

        guard !Task.isCancelled else { return nil }
        await decodeLimiter.acquire()
        if Task.isCancelled {
            await decodeLimiter.release()
            return nil
        }
        let decoded = await Task.detached(priority: .userInitiated) { () -> FetchResult? in
            guard let image = decode(body, maxPixel: maxPixel) else { return nil }
            let card = needCardImage ? makeCardImage(from: image) : nil
            let computed = colors(of: image)
            try? body.write(to: file, options: .atomic)
            if let computed {
                CoverColorDiskStore.shared.put(key: ref.key, colors: computed)
                try? encodeColors(computed).write(to: sidecar, options: .atomic)
            }
            return FetchResult(image: image, cardImage: card, colors: computed, maxPixel: maxPixel, fromDisk: false)
        }.value
        await decodeLimiter.release()
        return decoded
    }

    /// Downsampled decode (ImageIO thumbnail, orientation applied, prepared off-main for GPU display).
    static func decode(_ data: Data, maxPixel: Int) -> UIImage? {
        let sourceOpts: [CFString: Any] = [kCGImageSourceShouldCache: false]
        guard let source = CGImageSourceCreateWithData(data as CFData, sourceOpts as CFDictionary) else { return nil }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPixel,
        ]
        guard let cg = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        let img = UIImage(cgImage: cg)
        return img.preparingForDisplay() ?? img
    }

    /// Pre-blurred 48x48 cover texture for Home cards, clamped so edges stay solid.
    private static func makeCardImage(from image: UIImage) -> UIImage? {
        guard let cg = image.cgImage else { return nil }
        let side = cardImageSize
        guard let space = CGColorSpace(name: CGColorSpace.sRGB),
              let ctx = CGContext(
                  data: nil, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                  space: space,
                  bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue
              ) else { return nil }
        ctx.interpolationQuality = .medium
        let w = CGFloat(cg.width), h = CGFloat(cg.height), s = CGFloat(side)
        let scale = max(s / w, s / h)
        ctx.draw(cg, in: CGRect(x: (s - w * scale) / 2, y: (s - h * scale) / 2, width: w * scale, height: h * scale))
        guard let small = ctx.makeImage() else { return nil }
        let extent = CGRect(x: 0, y: 0, width: side, height: side)
        let blurred = CIImage(cgImage: small)
            .clampedToExtent()
            .applyingGaussianBlur(sigma: cardBlurSigma)
            .cropped(to: extent)
        if let out = ciContext.createCGImage(blurred, from: extent, format: .RGBA8, colorSpace: space) {
            return UIImage(cgImage: out)
        }
        return UIImage(cgImage: small)
    }

    static func encodeColors(_ colors: Colors) -> Data {
        var data = Data(capacity: 14)
        data.append(0x59)
        var flags: UInt8 = 0
        if colors.lightArgb != nil { flags |= 0x01 }
        if colors.darkArgb != nil { flags |= 0x02 }
        data.append(flags)
        func appendU32(_ v: Int) {
            var le = UInt32(truncatingIfNeeded: v).littleEndian
            withUnsafeBytes(of: &le) { data.append(contentsOf: $0) }
        }
        appendU32(colors.seedArgb)
        appendU32(colors.lightArgb ?? 0)
        appendU32(colors.darkArgb ?? 0)
        return data
    }

    static func decodeColors(_ data: Data) -> Colors? {
        guard data.count == 14, data[0] == 0x59 else { return nil }
        let flags = data[1]
        func readU32(at offset: Int) -> Int {
            let b0 = UInt32(data[offset])
            let b1 = UInt32(data[offset + 1]) << 8
            let b2 = UInt32(data[offset + 2]) << 16
            let b3 = UInt32(data[offset + 3]) << 24
            return Int(b0 | b1 | b2 | b3)
        }
        let seed = readU32(at: 2)
        let light: Int? = (flags & 0x01) != 0 ? readU32(at: 6) : nil
        let dark: Int? = (flags & 0x02) != 0 ? readU32(at: 10) : nil
        return Colors(seedArgb: seed, lightArgb: light, darkArgb: dark)
    }

    /// The image drawn once at Android's 200 px directly into an RGBA buffer, through `CoverSeed.swatches`.
    static func colors(of image: UIImage) -> Colors? {
        guard let cg = image.cgImage else { return nil }
        let side = CoverSeed.bitmapSizePx
        guard let space = CGColorSpace(name: CGColorSpace.sRGB) else { return nil }
        var rgba = [UInt8](repeating: 0, count: side * side * 4)
        let drawn: Bool = rgba.withUnsafeMutableBytes { buffer in
            guard let ctx = CGContext(
                data: buffer.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                space: space,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue
            ) else { return false }
            ctx.interpolationQuality = .medium
            // Aspect fill, like the square cover views.
            let w = CGFloat(cg.width), h = CGFloat(cg.height), s = CGFloat(side)
            let scale = max(s / w, s / h)
            ctx.draw(cg, in: CGRect(x: (s - w * scale) / 2, y: (s - h * scale) / 2, width: w * scale, height: h * scale))
            return true
        }
        guard drawn else { return nil }
        var pixels = [UInt32](repeating: 0, count: side * side)
        for i in 0..<(side * side) {
            var r = UInt32(rgba[i * 4]), g = UInt32(rgba[i * 4 + 1]), b = UInt32(rgba[i * 4 + 2])
            let a = UInt32(rgba[i * 4 + 3])
            if a > 0 && a < 255 {
                r = min(255, (r * 255 + a / 2) / a)
                g = min(255, (g * 255 + a / 2) / a)
                b = min(255, (b * 255 + a / 2) / a)
            }
            pixels[i] = (a << 24) | (r << 16) | (g << 8) | b
        }
        guard let sw = CoverSeed.swatches(pixels: pixels, width: side, height: side) else { return nil }
        return Colors(seedArgb: sw.seed, lightArgb: sw.light, darkArgb: sw.dark)
    }
}

/// A server cover: the image once loaded, a flat placeholder in the cover's
/// (placeholder) color until then. Bare: no border.
struct RemoteCover: View {
    var ref: CoverRef
    var placeholder: Color
    var maxPixel: Int = CoverArtwork.defaultMaxPixel
    /// A playlist's name: its letter cover stands in when the image fails to load.
    var letterName: String? = nil

    var body: some View {
        let image = CoverArtwork.shared.image(ref)
        // The image fills the frame it is given (an overlay never grows it).
        Rectangle().fill(placeholder)
            .overlay {
                if let image {
                    Image(uiImage: image)
                        .resizable()
                        .scaledToFill()
                        .transition(.opacity)
                } else if let letterName, CoverArtwork.shared.failed(ref) {
                    LetterCoverFace(name: letterName).transition(.opacity)
                }
            }
            .clipped()
        .task(id: ref.key) { await CoverArtwork.shared.load(ref, maxPixel: maxPixel) }
    }
}

/// Nothing is drawn over Spotify artwork (51's rule, after Spotify's design guidelines): a stamp sits
/// beside or under a Spotify cover, a gap clear of it; other providers' covers keep it on the corner.
enum CoverMarks {
    static func onCover(provider: String) -> Bool { provider != SpotifyMapping.provider }
    /// The clear gap between a Spotify cover and the stamp beside it (past the cover's tilt, too).
    static let gap: CGFloat = 14
}

extension CoverRef {
    /// Served by Spotify's image hosts (i.scdn.co, mosaic.scdn.co, *.spotifycdn.com).
    var isSpotify: Bool {
        guard let host = url.host?.lowercased() else { return false }
        return host.hasSuffix("scdn.co") || host.hasSuffix("spotifycdn.com")
    }
}
