import CYoinSing
import Darwin
import Foundation

/// One song's vocal stem V for the live tap: the JVM's :shared `SingVocalTrack` file (header, then per frame three
/// little-endian Int16 — V_L, V_R and the mono mix reference — then the coverage table), mapped read-only here while
/// the JVM writes it through its own mapping of the same file (macOS's unified buffer cache: one set of pages).
///
/// Coverage is this side's own: [BLOCK_FRAMES]-frame blocks flagged ready by the JVM ([markReady],
/// `yoin_sing_mark_ready`) after it has written their samples — a release store the tap's acquire load pairs with, as
/// Android's AtomicIntegerArray does. The file's own table isn't read: the JVM's plain stores to it carry no ordering.
/// The tap reads with no lock and no allocation. The mapping lives as long as the store (`SingTap` keeps retired stores
/// a while so a tap mid-callback never reads an unmapped page).
final class SingVocalStore {
    static let blockFrames = 4096
    static let headerBytes = 32
    static let bytesPerFrame = 6
    static let magic: UInt32 = 0x5456_5359 // "YSVT"
    private static let from16: Float = 1 / 32767

    let sampleRate: Int
    let frames: Int
    let path: String
    private let base: UnsafeMutableRawPointer
    private let length: Int
    private let samples: UnsafePointer<Int16>
    private let flags: UnsafeMutablePointer<UInt8>
    let blocks: Int

    /// Maps [path] (a vocal track file the JVM created for [sampleRate] / [frames]); nil when it isn't one.
    init?(path: String, sampleRate: Int, frames: Int) {
        let fd = open(path, O_RDONLY)
        guard fd >= 0 else { return nil }
        defer { close(fd) }
        var st = stat()
        guard fstat(fd, &st) == 0 else { return nil }
        let size = Int(st.st_size)
        let needed = Self.headerBytes + frames * Self.bytesPerFrame
        guard frames >= 0, sampleRate > 0, size >= needed else { return nil }
        guard let p = mmap(nil, size, PROT_READ, MAP_SHARED, fd, 0), p != MAP_FAILED else { return nil }
        let header = p.assumingMemoryBound(to: UInt32.self)
        guard UInt32(littleEndian: header[0]) == Self.magic,
              Int(Int32(littleEndian: Int32(bitPattern: header[2]))) == sampleRate,
              Int(Int32(littleEndian: Int32(bitPattern: header[3]))) == frames else {
            munmap(p, size)
            return nil
        }
        base = p
        length = size
        samples = UnsafePointer(p.advanced(by: Self.headerBytes).assumingMemoryBound(to: Int16.self))
        self.sampleRate = sampleRate
        self.frames = frames
        self.path = path
        blocks = (frames + Self.blockFrames - 1) / Self.blockFrames
        flags = .allocate(capacity: max(1, blocks))
        flags.initialize(repeating: 0, count: max(1, blocks))
    }

    deinit {
        munmap(base, length)
        flags.deallocate()
    }

    /// Frames [from, to) are written (JVM side): every block wholly inside, or reaching the song's end, is ready.
    func markReady(from: Int, to: Int) {
        let a = max(0, from), b = min(frames, to)
        guard a < b else { return }
        var block = (a + Self.blockFrames - 1) / Self.blockFrames
        while block < blocks {
            let start = block * Self.blockFrames
            let end = min(frames, start + Self.blockFrames)
            if end > b { break }
            yoin_flags_store_release(flags, Int64(block), 1)
            block += 1
        }
    }

    var readyBlocks: Int {
        var n = 0
        for b in 0..<blocks where yoin_flags_load_acquire(flags, Int64(b)) == 1 { n += 1 }
        return n
    }

    /// :shared `SingVocalTrack.readyEnd`: the end of the run of ready frames from [from] (no further than [limit]);
    /// [from] when V there isn't in; Int64.max when the run reaches the song's end. Frames before the song count as ready.
    @inline(__always) func readyEnd(from: Int64, limit: Int64) -> Int64 {
        var at = max(from, 0)
        while at < limit {
            if at >= Int64(frames) { return Int64.max }
            let block = Int(at / Int64(Self.blockFrames))
            if yoin_flags_load_acquire(flags, Int64(block)) != 1 { return max(at, from) }
            at = Int64(block + 1) * Int64(Self.blockFrames)
        }
        return at >= Int64(frames) ? Int64.max : limit
    }

    /// Whether every frame in [from, to) is in (clamped to the song).
    func isCovered(from: Int64, to: Int64) -> Bool {
        let a = min(max(from, 0), Int64(frames)), b = min(max(to, 0), Int64(frames))
        guard a < b else { return true }
        for block in Int(a / Int64(Self.blockFrames))...Int((b - 1) / Int64(Self.blockFrames))
        where yoin_flags_load_acquire(flags, Int64(block)) != 1 {
            return false
        }
        return true
    }

    @inline(__always) func vocalLeft(_ frame: Int) -> Float { Float(Int16(littleEndian: samples[3 * frame])) * Self.from16 }
    @inline(__always) func vocalRight(_ frame: Int) -> Float { Float(Int16(littleEndian: samples[3 * frame + 1])) * Self.from16 }
    @inline(__always) func vocalMono(_ frame: Int) -> Float {
        Float(Int32(Int16(littleEndian: samples[3 * frame])) + Int32(Int16(littleEndian: samples[3 * frame + 1]))) * (Self.from16 * 0.5)
    }
    @inline(__always) func reference(_ frame: Int) -> Float { Float(Int16(littleEndian: samples[3 * frame + 2])) * Self.from16 }

    /// Writes a complete track file (for checks): V and the mix reference from planar float, the header as the JVM's.
    static func writeTrack(to url: URL, sampleRate: Int, vocalL: [Float], vocalR: [Float], mixL: [Float], mixR: [Float]) throws {
        let frames = vocalL.count
        let blocks = (frames + blockFrames - 1) / blockFrames
        var data = Data(count: headerBytes + frames * bytesPerFrame + blocks * 8)
        func to16(_ v: Float) -> Int16 { Int16(max(-32767, min(32767, (Double(v) * 32767 + 0.5).rounded(.down)))) }
        data.withUnsafeMutableBytes { raw in
            let p = raw.baseAddress!
            p.storeBytes(of: magic.littleEndian, toByteOffset: 0, as: UInt32.self)
            p.storeBytes(of: Int32(2).littleEndian, toByteOffset: 4, as: Int32.self)
            p.storeBytes(of: Int32(sampleRate).littleEndian, toByteOffset: 8, as: Int32.self)
            p.storeBytes(of: Int32(frames).littleEndian, toByteOffset: 12, as: Int32.self)
            p.storeBytes(of: Int32(bytesPerFrame).littleEndian, toByteOffset: 16, as: Int32.self)
            p.storeBytes(of: Int32(1).littleEndian, toByteOffset: 20, as: Int32.self)
            let s = p.advanced(by: headerBytes).assumingMemoryBound(to: Int16.self)
            for n in 0..<frames {
                s[3 * n] = to16(vocalL[n]).littleEndian
                s[3 * n + 1] = to16(vocalR[n]).littleEndian
                s[3 * n + 2] = to16(0.5 * (mixL[n] + mixR[n])).littleEndian
            }
        }
        try data.write(to: url)
    }
}
