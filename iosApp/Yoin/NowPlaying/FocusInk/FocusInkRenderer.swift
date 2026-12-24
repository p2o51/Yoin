import Metal
import MetalKit
import QuartzCore
import UIKit

/*
 * Focus v15's GPU objects on iOS (Android FocusInkGpu + FocusInkPoolRenderer). Three passes compose the frame —
 * the base (full screen: the pool's two newest textures cross-faded, the paper's grain and granulation, the entry's
 * reveal), the cover (its rect grown past its dissolving edges) and one draw per lyric line (its own quad) — over
 * the pool, which renders into a small offscreen texture (0.35 px per point on the normal rung) at its own low
 * rate, only when its inputs change. On iOS the pool is encoded into the same command buffer as the frame that
 * asks for it (Metal encoding is cheap and never waits for the GPU); the history it advects is the previous pool
 * texture of a ring of three.
 */

/// A rendered pool texture and when its uniforms were sampled (CACurrentMediaTime, s).
struct FocusInkPoolFrame {
    let texture: MTLTexture
    let stamp: Double
}

/// Loads the shared Focus Metal renderer (4 render pipelines + 2 procedural noise textures)
/// off the main thread so opening Now Playing never freezes frame 1 waiting on Metal compilation.
@MainActor
@Observable
final class FocusInkRendererStore {
    static let shared = FocusInkRendererStore()
    private(set) var renderer: FocusInkRenderer?
    @ObservationIgnored private var started = false

    func ensureLoaded() {
        guard !started else { return }
        started = true
        Task.detached(priority: .userInitiated) {
            let prepared = FocusInkRenderer.prepareBackground()
            await MainActor.run {
                if let prepared {
                    self.renderer = FocusInkRenderer(prepared)
                }
            }
        }
    }
}

@MainActor
final class FocusInkRenderer {
    struct Prepared: @unchecked Sendable {
        let device: MTLDevice
        let queue: MTLCommandQueue
        let pool: MTLRenderPipelineState
        let base: MTLRenderPipelineState
        let cover: MTLRenderPipelineState
        let line: MTLRenderPipelineState
        let grain: MTLTexture
        let gran: MTLTexture
        let blank: MTLTexture
        let loader: MTKTextureLoader
    }

    let device: MTLDevice
    let queue: MTLCommandQueue
    private let pool: MTLRenderPipelineState
    private let base: MTLRenderPipelineState
    private let cover: MTLRenderPipelineState
    private let line: MTLRenderPipelineState
    let grain: MTLTexture
    let gran: MTLTexture
    let blank: MTLTexture
    private let loader: MTKTextureLoader

    /// The pool ring and its two newest frames (A older, B newer).
    private var ring: [MTLTexture] = []
    private(set) var poolA: FocusInkPoolFrame?
    private(set) var poolB: FocusInkPoolFrame?
    private var ringSize = (0, 0)

    /// The drawable's pixel format (the MTKView's).
    nonisolated static let colorFormat: MTLPixelFormat = .bgra8Unorm

    static func make() -> FocusInkRenderer? {
        prepareBackground().map(FocusInkRenderer.init)
    }

    init(_ p: Prepared) {
        device = p.device
        queue = p.queue
        pool = p.pool
        base = p.base
        cover = p.cover
        line = p.line
        grain = p.grain
        gran = p.gran
        blank = p.blank
        loader = p.loader
    }

    nonisolated static func prepareBackground() -> Prepared? {
        guard let device = MTLCreateSystemDefaultDevice() else { return nil }
        do {
            guard let queue = device.makeCommandQueue(), let library = device.makeDefaultLibrary() else {
                throw FocusInkError.setup
            }
            func pipe(_ vertex: String, _ fragment: String, format: MTLPixelFormat, blend: Bool) throws -> MTLRenderPipelineState {
                let d = MTLRenderPipelineDescriptor()
                guard let v = library.makeFunction(name: vertex), let f = library.makeFunction(name: fragment) else {
                    throw FocusInkError.setup
                }
                d.vertexFunction = v
                d.fragmentFunction = f
                let c = d.colorAttachments[0]!
                c.pixelFormat = format
                if blend {
                    // the passes return premultiplied colour, laid over what is there
                    c.isBlendingEnabled = true
                    c.rgbBlendOperation = .add
                    c.alphaBlendOperation = .add
                    c.sourceRGBBlendFactor = .one
                    c.sourceAlphaBlendFactor = .one
                    c.destinationRGBBlendFactor = .oneMinusSourceAlpha
                    c.destinationAlphaBlendFactor = .oneMinusSourceAlpha
                }
                return try device.makeRenderPipelineState(descriptor: d)
            }
            let pool = try pipe("focusInkFullVertex", "focusInkPool", format: .rgba8Unorm, blend: false)
            let base = try pipe("focusInkFullVertex", "focusInkBase", format: Self.colorFormat, blend: true)
            let cover = try pipe("focusInkRectVertex", "focusInkCover", format: Self.colorFormat, blend: true)
            let line = try pipe("focusInkRectVertex", "focusInkLine", format: Self.colorFormat, blend: true)
            let loader = MTKTextureLoader(device: device)
            func r8(_ bytes: [UInt8], _ size: Int) throws -> MTLTexture {
                let d = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .r8Unorm, width: size, height: size, mipmapped: false)
                d.usage = .shaderRead
                guard let t = device.makeTexture(descriptor: d) else { throw FocusInkError.setup }
                bytes.withUnsafeBytes { t.replace(region: MTLRegionMake2D(0, 0, size, size), mipmapLevel: 0,
                                                  withBytes: $0.baseAddress!, bytesPerRow: size) }
                return t
            }
            let grain = try r8(focusGrainTile(), focusGrainTileSize)
            let gran = try r8(focusGranTile(), focusGranTileSize)
            guard let blank = Self.rgba(device: device, argb: [UInt32](repeating: 0xFF00_0000, count: 4), size: 2) else {
                throw FocusInkError.setup
            }
            return Prepared(device: device, queue: queue, pool: pool, base: base, cover: cover, line: line,
                            grain: grain, gran: gran, blank: blank, loader: loader)
        } catch {
            FocusInkLog.log.error("Focus v15 shaders did not build: \(String(describing: error), privacy: .public)")
            return nil
        }
    }

    // MARK: Textures

    /// A square RGBA texture from ARGB words (the palette's 32 × 32 small and band images).
    nonisolated static func rgba(device: MTLDevice, argb: [UInt32], size: Int) -> MTLTexture? {
        let d = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .rgba8Unorm, width: size, height: size, mipmapped: false)
        d.usage = .shaderRead
        guard let t = device.makeTexture(descriptor: d), argb.count >= size * size else { return nil }
        var bytes = [UInt8](repeating: 0, count: size * size * 4)
        for i in 0..<(size * size) {
            let c = argb[i]
            bytes[i * 4] = UInt8((c >> 16) & 0xFF)
            bytes[i * 4 + 1] = UInt8((c >> 8) & 0xFF)
            bytes[i * 4 + 2] = UInt8(c & 0xFF)
            bytes[i * 4 + 3] = 255
        }
        bytes.withUnsafeBytes { t.replace(region: MTLRegionMake2D(0, 0, size, size), mipmapLevel: 0,
                                          withBytes: $0.baseAddress!, bytesPerRow: size * 4) }
        return t
    }

    /// The cover with its mip chain (the sink's blur and the dissolve's soft copy read its levels), its raw sRGB
    /// values unconverted (the shaders do their own colour maths).
    nonisolated static func coverTexture(device: MTLDevice, image: CGImage, matte: FocusCoverMatte = .none) -> MTLTexture? {
        // redrawn as 8-bit sRGB RGBA (ImageRenderer's wide-colour images don't load through MTKTextureLoader),
        // at most 1024 px on a side
        let s = min(1, 1024 / CGFloat(max(image.width, image.height)))
        let w = max(1, Int((CGFloat(image.width) * s).rounded())), h = max(1, Int((CGFloat(image.height) * s).rounded()))
        var bytes = [UInt8](repeating: 0, count: w * h * 4)
        let drawn = bytes.withUnsafeMutableBytes { raw -> Bool in
            guard let ctx = CGContext(data: raw.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                                      space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                      bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return false }
            ctx.interpolationQuality = .high
            ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
            return true
        }
        guard drawn else { return nil }
        let d = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .rgba8Unorm, width: w, height: h, mipmapped: true)
        d.usage = .shaderRead
        guard let tex = device.makeTexture(descriptor: d), let queue = device.makeCommandQueue(),
              let cb = queue.makeCommandBuffer(), let blit = cb.makeBlitCommandEncoder() else { return nil }
        func fill(_ b: [UInt8]) {
            b.withUnsafeBytes { tex.replace(region: MTLRegionMake2D(0, 0, w, h), mipmapLevel: 0,
                                            withBytes: $0.baseAddress!, bytesPerRow: w * 4) }
        }
        // the blurred levels are made with the bars painted over: no white in the blur beside them
        fill(matte.isNone ? bytes : painted(bytes, w, h, matte))
        blit.generateMipmaps(for: tex)
        blit.endEncoding()
        cb.commit()
        cb.waitUntilCompleted()
        if !matte.isNone { fill(bytes) }
        return tex
    }

    /// `focusMatteFilled` on RGBA bytes.
    private nonisolated static func painted(_ bytes: [UInt8], _ w: Int, _ h: Int, _ matte: FocusCoverMatte) -> [UInt8] {
        let argb = bytes.withUnsafeBytes { Array($0.bindMemory(to: UInt32.self)) }
        return focusMatteFilled(argb, w, h, matte).withUnsafeBytes { Array($0) }
    }

    // MARK: Pool

    /// Forget the pool (a new song's first texture starts the cross-fade over).
    func resetPool() {
        poolA = nil
        poolB = nil
    }

    /// The newest frame changed: the older one moves to A (Android poolA / poolB).
    private func push(_ frame: FocusInkPoolFrame) {
        poolA = poolB ?? frame
        poolB = frame
    }

    private func ensureRing(_ w: Int, _ h: Int) {
        guard ringSize != (w, h) || ring.isEmpty else { return }
        ring = (0..<3).compactMap { _ in
            let d = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .rgba8Unorm, width: w, height: h, mipmapped: false)
            d.usage = [.shaderRead, .renderTarget]
            d.storageMode = .private
            return device.makeTexture(descriptor: d)
        }
        ringSize = (w, h)
        // (the last two frames stay until new ones take over: they are read by fraction, so another size does not
        // matter; without them the interactions carried an empty, black pool when the stage changed its quality level)
    }

    /// Encodes one pool render (w × h px) into `cb`; the new texture becomes B once encoded (the GPU runs the passes
    /// in order, so this frame's composite already reads it).
    func renderPool(_ cb: MTLCommandBuffer, uniforms: FocusInkPoolU, impulses: FocusInkImpulses,
                    small: MTLTexture, band: MTLTexture, smallB: MTLTexture, w: Int, h: Int, stamp: Double,
                    startOver: Bool = false) {
        ensureRing(w, h)
        guard ring.count == 3 else { return }
        let target = ring.first { $0 !== poolA?.texture && $0 !== poolB?.texture } ?? ring[0]
        let rp = MTLRenderPassDescriptor()
        rp.colorAttachments[0].texture = target
        rp.colorAttachments[0].loadAction = .dontCare
        rp.colorAttachments[0].storeAction = .store
        guard let enc = cb.makeRenderCommandEncoder(descriptor: rp) else { return }
        enc.label = "FocusInk.pool"
        enc.setRenderPipelineState(pool)
        var u = uniforms
        enc.setFragmentBytes(&u, length: MemoryLayout<FocusInkPoolU>.stride, index: FocusInkSlot.uniforms)
        impulses.values.withUnsafeBytes {
            enc.setFragmentBytes($0.baseAddress!, length: $0.count, index: FocusInkSlot.impulses)
        }
        // the interactions carry last frame's pool along their impulses (read by fraction, whatever its size)
        let history = uniforms.uAdv.x > 0.5 ? (poolB?.texture ?? blank) : blank
        enc.setFragmentTexture(small, index: FocusInkSlot.poolSmall)
        enc.setFragmentTexture(band, index: FocusInkSlot.poolBand)
        enc.setFragmentTexture(smallB, index: FocusInkSlot.poolSmallB)
        enc.setFragmentTexture(history, index: FocusInkSlot.poolPrev)
        enc.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: 3)
        enc.endEncoding()
        // a new song's first texture starts the cross-fade over (its history was still the last one: a ripple
        // alive across a track change carries the pool as it was, not black)
        if startOver { resetPool() }
        push(FocusInkPoolFrame(texture: target, stamp: stamp))
    }

    // MARK: Composite

    struct CompositeTextures {
        var coverA: MTLTexture?
        var coverB: MTLTexture?
        var atlasR: MTLTexture?
        var atlasB: MTLTexture?
        /// YOI-47: the leaving song's glyphs (its lines' set 1) through a lyric track change.
        var oldAtlasR: MTLTexture? = nil
        var oldAtlasB: MTLTexture? = nil
    }

    private func bind(_ enc: MTLRenderCommandEncoder, _ set: FocusInkUniformSet, _ textures: CompositeTextures) {
        var comp = set.comp
        let pa = poolA?.texture ?? poolB?.texture ?? blank
        let pb = poolB?.texture ?? blank
        enc.setFragmentTexture(pa, index: FocusInkSlot.poolA)
        enc.setFragmentTexture(pb, index: FocusInkSlot.poolB)
        enc.setFragmentTexture(grain, index: FocusInkSlot.grain)
        enc.setFragmentTexture(gran, index: FocusInkSlot.gran)
        enc.setFragmentTexture(textures.coverA ?? blank, index: FocusInkSlot.coverA)
        enc.setFragmentTexture(textures.coverB ?? textures.coverA ?? blank, index: FocusInkSlot.coverB)
        enc.setFragmentTexture(textures.atlasR ?? blank, index: FocusInkSlot.atlasR)
        enc.setFragmentTexture(textures.atlasB ?? blank, index: FocusInkSlot.atlasB)
        enc.setFragmentBytes(&comp, length: MemoryLayout<FocusInkCompU>.stride, index: FocusInkSlot.uniforms)
        set.impulses.values.withUnsafeBytes {
            enc.setFragmentBytes($0.baseAddress!, length: $0.count, index: FocusInkSlot.impulses)
        }
    }

    /// Sets the quad for `r` (px) cut to the target; false when none of it is on screen.
    private func rectDraw(_ enc: MTLRenderCommandEncoder, _ r: SIMD4<Float>, _ targetPx: SIMD2<Float>) -> Bool {
        let l = max(0, r.x), t = max(0, r.y)
        let rr = min(targetPx.x, r.x + r.z), b = min(targetPx.y, r.y + r.w)
        guard rr > l, b > t else { return false }
        var rect = SIMD4<Float>(l, t, rr - l, b - t)
        var target = targetPx
        enc.setVertexBytes(&rect, length: MemoryLayout<SIMD4<Float>>.stride, index: FocusInkSlot.vRect)
        enc.setVertexBytes(&target, length: MemoryLayout<SIMD2<Float>>.stride, index: FocusInkSlot.vTarget)
        return true
    }

    /// The background: the base everywhere, the cover over its reach.
    func background(_ enc: MTLRenderCommandEncoder, set: FocusInkUniformSet, textures: CompositeTextures,
                    targetPx: SIMD2<Float>) {
        bind(enc, set, textures)
        enc.setRenderPipelineState(base)
        enc.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: 3)
        if set.comp.uCovOn.x > 0.5, rectDraw(enc, set.coverReachPx, targetPx) {
            enc.setRenderPipelineState(cover)
            enc.drawPrimitives(type: .triangleStrip, vertexStart: 0, vertexCount: 4)
        }
    }

    /// The lyrics: each line over its own quad.
    func lines(_ enc: MTLRenderCommandEncoder, set: FocusInkUniformSet, textures: CompositeTextures,
               targetPx: SIMD2<Float>) {
        bind(enc, set, textures)
        if set.comp.uLyrAlpha.x > 0.002, !set.lines.isEmpty {
            enc.setRenderPipelineState(line)
            var bound = -1
            for (k, l) in set.lines.enumerated() {
                // each line reads its own song's glyphs (the leaving song's through a track change)
                let lineSet = k < set.lineSets.count ? set.lineSets[k] : 0
                let r = lineSet == 1 ? textures.oldAtlasR : textures.atlasR
                guard let r else { continue }
                guard rectDraw(enc, l.uQuad, targetPx) else { continue }
                if lineSet != bound {
                    bound = lineSet
                    enc.setFragmentTexture(r, index: FocusInkSlot.atlasR)
                    enc.setFragmentTexture((lineSet == 1 ? textures.oldAtlasB : textures.atlasB) ?? blank,
                                           index: FocusInkSlot.atlasB)
                }
                var lu = l
                enc.setFragmentBytes(&lu, length: MemoryLayout<FocusInkLineU>.stride, index: FocusInkSlot.line)
                enc.drawPrimitives(type: .triangleStrip, vertexStart: 0, vertexCount: 4)
            }
        }
    }
}

enum FocusInkError: Error {
    case setup
}
