import AVFoundation
import Foundation

/// Decodes a song for Sing with AVAssetReader — the same decoder (and the same encoder-delay trimming) AVPlayer plays
/// it through, so the vocal track lines up with the playing item frame for frame — from any position, as planar
/// stereo float at the song's own rate. The JVM (`DesktopSingEngine`) pulls it in runs through `yoin_sing_decoder_read`
/// and places each run at the frame its presentation time says (:shared `SingProgressivePcm`). A mono song comes out
/// on both channels; more than two channels are mixed down to two by AVFoundation.
///
/// One reader per segment: the JVM opens another at the next place it needs (the listener's first, then the rest).
/// Blocking calls, never on the main thread.
final class SingDecoder {
    let sampleRate: Int
    let sourceChannels: Int
    /// The song's length from the container, in frames; −1 when it doesn't say.
    let estimatedFrames: Int64
    private let reader: AVAssetReader
    private let output: AVAssetReaderTrackOutput
    private let channels: Int
    private var pending: CMSampleBuffer?
    private var pendingBlock: CMBlockBuffer?
    private var pendingFloats: UnsafePointer<Float>?
    private var pendingFrames = 0
    private var pendingOffset = 0
    private var pendingStart: Int64 = 0
    /// The frame after the last one handed out (−1 before the first run).
    private var nextFrame: Int64 = -1
    /// The frame after the last buffer read from the reader (−1 before the first).
    private var lastBufferEnd: Int64 = -1
    private var ended = false

    init(url: URL, startMs: Int64) throws {
        let asset = AVURLAsset(url: url, options: [AVURLAssetPreferPreciseDurationAndTimingKey: true])
        let (track, rate, sourceChannels, duration) = try Self.blocking {
            guard let track = try await asset.loadTracks(withMediaType: .audio).first else {
                throw NSError(domain: "SingDecoder", code: 1, userInfo: [NSLocalizedDescriptionKey: "no audio track"])
            }
            let formats = try await track.load(.formatDescriptions)
            guard let desc = formats.first, let asbd = CMAudioFormatDescriptionGetStreamBasicDescription(desc)?.pointee else {
                throw NSError(domain: "SingDecoder", code: 2, userInfo: [NSLocalizedDescriptionKey: "no audio format"])
            }
            let duration = try await asset.load(.duration)
            return (track, Int(asbd.mSampleRate.rounded()), Int(asbd.mChannelsPerFrame), duration)
        }
        guard rate > 0 else {
            throw NSError(domain: "SingDecoder", code: 3, userInfo: [NSLocalizedDescriptionKey: "sample rate \(rate)"])
        }
        sampleRate = rate
        self.sourceChannels = sourceChannels
        channels = sourceChannels == 1 ? 1 : 2
        estimatedFrames = duration.isNumeric && duration.seconds > 0 ? Int64((duration.seconds * Double(rate)).rounded()) : -1
        reader = try AVAssetReader(asset: asset)
        output = AVAssetReaderTrackOutput(track: track, outputSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM,
            AVLinearPCMBitDepthKey: 32,
            AVLinearPCMIsFloatKey: true,
            AVLinearPCMIsBigEndianKey: false,
            AVLinearPCMIsNonInterleaved: false,
            AVSampleRateKey: rate,
            AVNumberOfChannelsKey: channels,
        ])
        output.alwaysCopiesSampleData = false
        guard reader.canAdd(output) else {
            throw NSError(domain: "SingDecoder", code: 4, userInfo: [NSLocalizedDescriptionKey: "can't read this track"])
        }
        reader.add(output)
        if startMs > 0 {
            reader.timeRange = CMTimeRange(start: CMTime(value: startMs, timescale: 1000), duration: .positiveInfinity)
        }
        guard reader.startReading() else {
            throw reader.error ?? NSError(domain: "SingDecoder", code: 5, userInfo: [NSLocalizedDescriptionKey: "can't start"])
        }
    }

    deinit {
        reader.cancelReading()
    }

    /// Up to [limit] frames into [left] / [right] (planar). Returns the run's first frame and its length; a length of 0
    /// is the end of the stream (the frame then is where the song ends). Throws when the reader failed.
    func read(left: UnsafeMutablePointer<Float>, right: UnsafeMutablePointer<Float>, max limit: Int) throws -> (start: Int64, count: Int) {
        var count = 0
        var start: Int64 = -1
        while count < limit {
            if pendingOffset >= pendingFrames {
                guard try loadNext() else { break }
                // A buffer that doesn't start where the last one ended (a gap in the stream) ends this run.
                if count > 0 && pendingStart != start + Int64(count) { break }
            }
            if start < 0 { start = pendingStart + Int64(pendingOffset) }
            let n = min(limit - count, pendingFrames - pendingOffset)
            guard let src = pendingFloats else { break }
            if channels == 1 {
                for i in 0..<n {
                    let v = src[pendingOffset + i]
                    left[count + i] = v
                    right[count + i] = v
                }
            } else {
                for i in 0..<n {
                    left[count + i] = src[2 * (pendingOffset + i)]
                    right[count + i] = src[2 * (pendingOffset + i) + 1]
                }
            }
            pendingOffset += n
            count += n
        }
        if count == 0 {
            return (max(0, lastBufferEnd), 0)
        }
        nextFrame = start + Int64(count)
        return (start, count)
    }

    /// The next sample buffer as the pending run; false at the end of the stream.
    private func loadNext() throws -> Bool {
        pending = nil
        pendingBlock = nil
        pendingFloats = nil
        pendingFrames = 0
        pendingOffset = 0
        if ended { return false }
        while true {
            guard let buffer = output.copyNextSampleBuffer() else {
                ended = true
                if reader.status == .failed {
                    throw reader.error ?? NSError(domain: "SingDecoder", code: 6, userInfo: [NSLocalizedDescriptionKey: "read failed"])
                }
                return false
            }
            let frames = CMSampleBufferGetNumSamples(buffer)
            if frames <= 0 { continue }
            var list = AudioBufferList()
            var block: CMBlockBuffer?
            let status = CMSampleBufferGetAudioBufferListWithRetainedBlockBuffer(
                buffer, bufferListSizeNeededOut: nil, bufferListOut: &list, bufferListSize: MemoryLayout<AudioBufferList>.size,
                blockBufferAllocator: nil, blockBufferMemoryAllocator: nil,
                flags: kCMSampleBufferFlag_AudioBufferList_Assure16ByteAlignment, blockBufferOut: &block
            )
            guard status == noErr, let data = list.mBuffers.mData else {
                throw NSError(domain: "SingDecoder", code: Int(status), userInfo: [NSLocalizedDescriptionKey: "no PCM in buffer"])
            }
            let pts = CMSampleBufferGetPresentationTimeStamp(buffer)
            let placed = Self.frame(of: pts, rate: sampleRate)
            // Counted on from the last buffer unless the timestamps say otherwise (a gap of more than a couple of frames).
            let counted = lastBufferEnd >= 0 ? lastBufferEnd : placed
            pendingStart = (placed >= 0 && abs(placed - counted) > 2) ? placed : max(0, counted)
            lastBufferEnd = pendingStart + Int64(frames)
            pending = buffer
            pendingBlock = block
            pendingFloats = UnsafePointer(data.assumingMemoryBound(to: Float.self))
            pendingFrames = frames
            return true
        }
    }

    static func frame(of time: CMTime, rate: Int) -> Int64 {
        guard time.isNumeric, time.timescale > 0 else { return -1 }
        if Int(time.timescale) == rate { return time.value }
        return Int64((Double(time.value) * Double(rate) / Double(time.timescale)).rounded())
    }

    private static func blocking<T>(_ op: @escaping () async throws -> T) throws -> T {
        let done = DispatchSemaphore(value: 0)
        let box = Box<Result<T, Error>>()
        Task.detached {
            do { box.value = .success(try await op()) } catch { box.value = .failure(error) }
            done.signal()
        }
        done.wait()
        return try box.value!.get()
    }
}
