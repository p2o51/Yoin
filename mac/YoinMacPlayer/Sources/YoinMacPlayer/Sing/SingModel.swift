import CoreML
import Foundation

/// Lyra-Sing-Lite on Core ML (the iOS app's `LyraSingLite.mlpackage`, shipped in the Mac app's resources as the zip the
/// JVM checks against its pinned SHA-256 and unpacks): one call is one model chunk, a normalised mix spectrogram in and
/// the vocal spectrogram out, both `[1, 4, 512, 256]` float32 (NCHW: L_re, L_im, R_re, R_im; bins 1…512). The DSP around
/// it (STFT, chunk plan, normalisation, cross-fade, iSTFT, resampling) is :shared's `LiveVocalSeparator` on the JVM,
/// which calls [run] through `yoin_sing_model_run` (desktop `MacSeparationModel`), as Android's runs LiteRT.
///
/// The copy in and out honours the arrays' strides (the Neural Engine may pad rows to 64 bytes) and a float16 output,
/// as iOS's `SingCoreMLSeparator.accumulateOutput` does. Not thread-safe: one caller at a time (the JVM's Sing worker).
final class SingModel {
    static let channels = 4
    static let bins = 512
    static let frames = 256
    static let floats = channels * bins * frames
    static let inputName = "mix_spec"
    static let outputName = "voc_spec"

    let model: MLModel
    private let input: MLMultiArray
    private let provider: MLDictionaryFeatureProvider

    init(model: MLModel) throws {
        self.model = model
        input = try MLMultiArray(
            shape: [1, NSNumber(value: Self.channels), NSNumber(value: Self.bins), NSNumber(value: Self.frames)],
            dataType: .float32
        )
        provider = try MLDictionaryFeatureProvider(dictionary: [Self.inputName: MLFeatureValue(multiArray: input)])
    }

    /// Compiles [packageURL] (an `.mlpackage`) into [compiledDir] once (`LyraSingLite.mlmodelc`, reused after) and
    /// loads it on [computeUnits] (all: the Neural Engine where it can).
    static func open(packageURL: URL, compiledDir: URL, computeUnits: MLComputeUnits = .all) throws -> SingModel {
        let fm = FileManager.default
        let compiled = compiledDir.appendingPathComponent("LyraSingLite.mlmodelc", isDirectory: true)
        if !fm.fileExists(atPath: compiled.appendingPathComponent("coremldata.bin").path) {
            try fm.createDirectory(at: compiledDir, withIntermediateDirectories: true)
            let temp = try compileBlocking(packageURL)
            try? fm.removeItem(at: compiled)
            try fm.moveItem(at: temp, to: compiled)
        }
        let config = MLModelConfiguration()
        config.computeUnits = computeUnits
        return try SingModel(model: MLModel(contentsOf: compiled, configuration: config))
    }

    /// `MLModel.compileModel(at:)` (async) waited for on the calling thread (never the main thread: JNA's caller).
    private static func compileBlocking(_ url: URL) throws -> URL {
        let done = DispatchSemaphore(value: 0)
        let box = Box<Result<URL, Error>>()
        Task.detached {
            do { box.value = .success(try await MLModel.compileModel(at: url)) } catch { box.value = .failure(error) }
            done.signal()
        }
        done.wait()
        return try box.value!.get()
    }

    /// The model's declared input and output shapes, for checks.
    var shapes: (input: [Int], output: [Int]) {
        let d = model.modelDescription
        let i = d.inputDescriptionsByName[Self.inputName]?.multiArrayConstraint?.shape.map(\.intValue) ?? []
        let o = d.outputDescriptionsByName[Self.outputName]?.multiArrayConstraint?.shape.map(\.intValue) ?? []
        return (i, o)
    }

    /// One chunk: [floats] contiguous NCHW floats in, the same out.
    func run(_ inPtr: UnsafePointer<Float>, _ outPtr: UnsafeMutablePointer<Float>) throws {
        let c = Self.channels, h = Self.bins, w = Self.frames
        let dst = input.dataPointer.assumingMemoryBound(to: Float.self)
        let s = input.strides.map(\.intValue)
        if s.count == 4, s[3] == 1, s[2] == w, s[1] == h * w {
            dst.update(from: inPtr, count: Self.floats)
        } else {
            for ch in 0..<c {
                for f in 0..<h {
                    let row = ch * s[1] + f * s[2]
                    let src = (ch * h + f) * w
                    for t in 0..<w { dst[row + t * s[3]] = inPtr[src + t] }
                }
            }
        }
        let result = try model.prediction(from: provider)
        guard let out = result.featureValue(for: Self.outputName)?.multiArrayValue else {
            throw NSError(domain: "SingModel", code: 1, userInfo: [NSLocalizedDescriptionKey: "no \(Self.outputName) output"])
        }
        let os = out.strides.map(\.intValue)
        guard os.count == 4 else {
            throw NSError(domain: "SingModel", code: 2, userInfo: [NSLocalizedDescriptionKey: "output rank \(os.count)"])
        }
        switch out.dataType {
        case .float32:
            let src = out.dataPointer.assumingMemoryBound(to: Float.self)
            if os[3] == 1, os[2] == w, os[1] == h * w {
                outPtr.update(from: src, count: Self.floats)
            } else {
                for ch in 0..<c {
                    for f in 0..<h {
                        let row = ch * os[1] + f * os[2]
                        let dstRow = (ch * h + f) * w
                        for t in 0..<w { outPtr[dstRow + t] = src[row + t * os[3]] }
                    }
                }
            }
        case .float16:
            let src = out.dataPointer.assumingMemoryBound(to: Float16.self)
            for ch in 0..<c {
                for f in 0..<h {
                    let row = ch * os[1] + f * os[2]
                    let dstRow = (ch * h + f) * w
                    for t in 0..<w { outPtr[dstRow + t] = Float(src[row + t * os[3]]) }
                }
            }
        default:
            for ch in 0..<c {
                for f in 0..<h {
                    for t in 0..<w {
                        outPtr[(ch * h + f) * w + t] = out[ch * os[1] + f * os[2] + t * os[3]].floatValue
                    }
                }
            }
        }
    }
}
