import Accelerate
import CoreImage
import CoreText
import Metal
import UIKit

/*
 * The glyphs the line pass reads (Android FocusInkAtlas.kt), drawn with Core Text off the main thread whenever the
 * lines on screen move past what an atlas holds. One RGBA texture per style: R the glyphs, G blurred by 1.6 pt,
 * B blurred by 5 pt (the prototype's atlas + blurS + blurL), so one read gives all three. `regular` holds the lines
 * at the rest style, `bold` the current line's neighbours at the current style. Each slot is the line's block
 * padded by FocusInkParams.pad on every side, at the screen's scale.
 *
 * The two renders of a line are cross-faded while it becomes (or stops being) the current line, so they are drawn
 * to match (Android round 4): the same rows and baselines (the current style's metrics), and every grapheme at the
 * mean of the two styles' caret offsets — a change of weight in place. Ligatures and contextual alternates are off
 * (Android round 5: a ligature's advance on its first char put the next glyph on top of a letter); joined scripts
 * (Arabic, Indic, Thai …) keep their shaping and are drawn whole.
 */

/// One built atlas: its two textures, each line's normalised slot, and the ranges it really holds.
final class FocusInkAtlas: @unchecked Sendable {
    let regular: MTLTexture
    let bold: MTLTexture?
    private let regularSlots: [Int: SIMD4<Float>]
    private let boldSlots: [Int: SIMD4<Float>]
    let regularRange: ClosedRange<Int>?
    let boldRange: ClosedRange<Int>?

    init(regular: MTLTexture, bold: MTLTexture?, regularSlots: [Int: SIMD4<Float>], boldSlots: [Int: SIMD4<Float>],
         regularRange: ClosedRange<Int>?, boldRange: ClosedRange<Int>?) {
        self.regular = regular
        self.bold = bold
        self.regularSlots = regularSlots
        self.boldSlots = boldSlots
        self.regularRange = regularRange
        self.boldRange = boldRange
    }

    func slot(_ index: Int) -> FocusAtlasSlot? {
        guard let r = regularSlots[index] else { return nil }
        return FocusAtlasSlot(regular: r, bold: boldSlots[index])
    }

    func holds(regular: ClosedRange<Int>?, bold: ClosedRange<Int>?) -> Bool {
        func inside(_ a: ClosedRange<Int>?, _ b: ClosedRange<Int>?) -> Bool {
            guard let a else { return true }
            guard let b else { return false }
            return a.lowerBound >= b.lowerBound && a.upperBound <= b.upperBound
        }
        return inside(regular, regularRange) && inside(bold, boldRange)
    }
}

/// Builds atlases for one song's lines in the original Focus lyric type (Android FocusInkAtlasBuilder): the current
/// line in Google Sans Flex Rounded SemiBold, the rest in Google Sans Flex Regular, both with the app's CJK cascade.
final class FocusInkAtlasBuilder: @unchecked Sendable {
    let currentFont: CTFont
    let restFont: CTFont
    /// Screen pixels per point.
    let density: CGFloat
    /// The current line's size (points), font scale included.
    let activeSize: CGFloat
    private let measureFont: CTFont

    /// A tall song window never asks for a texture past this (Android MaxAtlasHeight, × 3 for @3x screens).
    static let maxAtlasHeight = 8192

    init(currentFont: UIFont, restFont: UIFont, density: CGFloat, activeSize: CGFloat) {
        self.currentFont = currentFont as CTFont
        self.restFont = restFont as CTFont
        self.density = density
        self.activeSize = activeSize
        measureFont = CTFontCreateCopyWithAttributes(currentFont as CTFont, activeSize, nil, nil)
    }

    /// The faces at `size` (`focusActiveSize`; Android FsActive / FsRest × the font scale, ≤ 1.3×).
    @MainActor
    static func make(density: CGFloat, script: YoinCJKScript, size: Double) -> FocusInkAtlasBuilder {
        let scale = min(1.3, max(1, UIFontMetrics(forTextStyle: .body).scaledValue(for: 100) / 100))
        let active = CGFloat(size) * scale
        let t = Tokens.type.roundedSemiBold
        let current = YoinFont.uiFont(size: active, .init(weight: CGFloat(t.weight), width: t.width.cg, round: t.round.cg),
                                      script: script)
        let rest = YoinFont.uiFont(size: active, .init(weight: 400), script: script)
        return FocusInkAtlasBuilder(currentFont: current, restFont: rest, density: density, activeSize: active)
    }

    /// Width in points at the current size and style, shaped as the atlas draws it (for focusLayoutLines).
    func widthDp(_ text: String) -> Float {
        let line = Self.line(text, font: measureFont)
        return Float(CTLineGetTypographicBounds(line, nil, nil, nil))
    }

    private static func attributes(_ font: CTFont, joined: Bool) -> [NSAttributedString.Key: Any] {
        var a: [NSAttributedString.Key: Any] = [
            .font: font,
            // draw in the context's fill (white coverage), not the attributed string's default black
            NSAttributedString.Key(kCTForegroundColorFromContextAttributeName as String): true,
        ]
        if !joined {
            // ligatures off (liga / clig / dlig); contextual alternates off
            a[NSAttributedString.Key(kCTLigatureAttributeName as String)] = 0
            let off: [[CFString: Any]] = [
                [kCTFontOpenTypeFeatureTag: "calt", kCTFontOpenTypeFeatureValue: 0],
                [kCTFontOpenTypeFeatureTag: "liga", kCTFontOpenTypeFeatureValue: 0],
                [kCTFontOpenTypeFeatureTag: "clig", kCTFontOpenTypeFeatureValue: 0],
                [kCTFontOpenTypeFeatureTag: "dlig", kCTFontOpenTypeFeatureValue: 0],
            ]
            let desc = CTFontDescriptorCreateWithAttributes([kCTFontFeatureSettingsAttribute: off] as CFDictionary)
            a[.font] = CTFontCreateCopyWithAttributes(font, CTFontGetSize(font), nil, desc)
        }
        return a
    }

    static func line(_ text: String, font: CTFont) -> CTLine {
        let joined = focusJoinsLetters(text)
        return CTLineCreateWithAttributedString(NSAttributedString(string: text, attributes: attributes(font, joined: joined)))
    }

    /// Scripts whose shaping joins letters (Arabic, Hebrew, Indic, Thai …): drawn whole, not per grapheme.
    static func focusJoinsLetters(_ row: String) -> Bool {
        row.utf16.contains { u in
            (0x0590...0x08FF).contains(u) || (0x0900...0x0DFF).contains(u) || (0x0E00...0x0EFF).contains(u)
                || (0x1000...0x109F).contains(u) || (0xFB1D...0xFDFF).contains(u) || (0xFE70...0xFEFF).contains(u)
        }
    }

    /// An atlas holding `regular` at the rest style and `bold` at the current style (Android build()).
    func build(device: MTLDevice, layouts: [FocusLineLayout], lyricWidthDp: Float,
               regular: ClosedRange<Int>?, bold: ClosedRange<Int>?) -> FocusInkAtlas? {
        let sR = CGFloat(FocusInkParams.fsRest / FocusInkParams.fsActive)
        guard let reg = renderColumn(device: device, layouts: layouts, lyricWidthDp: CGFloat(lyricWidthDp),
                                     range: regular, scale: sR, font: restFont) else { return nil }
        let bld = bold.flatMap {
            renderColumn(device: device, layouts: layouts, lyricWidthDp: CGFloat(lyricWidthDp), range: $0, scale: 1,
                         font: currentFont)
        }
        func held(_ slots: [Int: SIMD4<Float>]?, _ asked: ClosedRange<Int>?) -> ClosedRange<Int>? {
            guard let asked else { return nil }
            guard let slots, let hi = slots.keys.max() else { return asked }
            return asked.lowerBound...max(asked.lowerBound, hi)
        }
        return FocusInkAtlas(regular: reg.texture, bold: bld?.texture, regularSlots: reg.slots, boldSlots: bld?.slots ?? [:],
                             regularRange: held(reg.slots, regular), boldRange: held(bld?.slots, bold))
    }

    private struct Column {
        let texture: MTLTexture
        let slots: [Int: SIMD4<Float>]
    }

    private func renderColumn(device: MTLDevice, layouts: [FocusLineLayout], lyricWidthDp: CGFloat,
                              range: ClosedRange<Int>?, scale: CGFloat, font: CTFont) -> Column? {
        let pad = CGFloat(FocusInkParams.pad)
        let k = density * scale
        let slotW = Int(((lyricWidthDp + 2 * pad) * k).rounded(.up)) + 1
        var heights: [(Int, Int)] = []
        if let range {
            for i in range where i >= 0 && i < layouts.count {
                heights.append((i, Int(((CGFloat(layouts[i].metric.heightDp) + 2 * pad) * k).rounded(.up)) + 2))
            }
        }
        let total = min(max(1, heights.reduce(0) { $0 + $1.1 }), Self.maxAtlasHeight)
        let w = max(1, slotW), h = total
        // the sharp mask and the whole-row mask (for the two blurs), 8-bit coverage, y down
        guard let sharp = Self.maskContext(w, h), let soft = Self.maskContext(w, h) else { return nil }
        let fs = activeSize * k
        let drawFont = CTFontCreateCopyWithAttributes(font, fs, nil, nil)
        let refCurrent = CTFontCreateCopyWithAttributes(currentFont, fs, nil, nil)
        let refRest = CTFontCreateCopyWithAttributes(restFont, fs, nil, nil)
        // the current style's metrics: baselines match between the two renders of a line
        let toMiddle = (CTFontGetAscent(refCurrent) - CTFontGetDescent(refCurrent)) / 2
        let lh = activeSize * CGFloat(FocusInkParams.lineHeight)
        var slots: [Int: SIMD4<Float>] = [:]
        var y = 0
        for (i, hi) in heights {
            if y + hi > total { break }
            for (r, row) in layouts[i].rows.enumerated() where !row.isEmpty {
                let x0 = pad * k
                let baseline = CGFloat(y) + (pad + (CGFloat(r) + 0.5) * lh + activeSize * 0.02) * k + toMiddle
                let drawLine = Self.line(row, font: drawFont)
                // the soft masks don't need grapheme-exact origins (σ 1.6 / 5 pt); the sharp one does
                Self.drawWhole(drawLine, in: soft, x: x0, baseline: baseline)
                if Self.focusJoinsLetters(row) {
                    Self.drawWhole(drawLine, in: sharp, x: x0, baseline: baseline)
                } else {
                    let a = Self.line(row, font: refCurrent)
                    let b = Self.line(row, font: refRest)
                    Self.drawOnMeanOrigins(row, drawLine, a, b, font: drawFont, in: sharp, x: x0, baseline: baseline)
                }
            }
            let rect = focusAtlasContentRect(top: Float(y), pxPerDp: Float(k), lyricWidthDp: Float(lyricWidthDp),
                                             blockHeightDp: layouts[i].metric.heightDp)
            slots[i] = SIMD4(rect.x / Float(w), rect.y / Float(h), rect.z / Float(w), rect.w / Float(h))
            y += hi
        }
        guard let sharpPx = sharp.data, let softImage = soft.makeImage() else { return nil }
        let blurS = Self.blur(softImage, sigma: 1.6 * density, w: w, h: h)
        let blurL = Self.blur(softImage, sigma: 5 * density, w: w, h: h)
        let rowBytes = sharp.bytesPerRow
        let src = sharpPx.assumingMemoryBound(to: UInt8.self)
        // (a drag along the song asks for one atlas after another: packed by Accelerate, not byte by byte)
        var rgba = [UInt8](repeating: 255, count: w * h * 4)
        let opaque = [UInt8](repeating: 255, count: w * h)
        blurS.withUnsafeBufferPointer { s in
            blurL.withUnsafeBufferPointer { l in
                opaque.withUnsafeBufferPointer { o in
                rgba.withUnsafeMutableBytes { out in
                    func plane(_ p: UnsafePointer<UInt8>, _ row: Int) -> vImage_Buffer {
                        vImage_Buffer(data: UnsafeMutableRawPointer(mutating: p), height: UInt(h), width: UInt(w), rowBytes: row)
                    }
                    var r = plane(src, rowBytes), g = plane(s.baseAddress!, w), b = plane(l.baseAddress!, w)
                    var x = plane(o.baseAddress!, w)
                    var to = vImage_Buffer(data: out.baseAddress!, height: UInt(h), width: UInt(w), rowBytes: w * 4)
                    // (named for ARGB; it lays the four planes down in the order given)
                    vImageConvert_Planar8toARGB8888(&r, &g, &b, &x, &to, vImage_Flags(kvImageNoFlags))
                }
                }
            }
        }
        #if DEBUG
        // -focusInkDumpAtlas YES: the last atlas as a picture (encoding it takes longer than drawing it)
        if UserDefaults.standard.bool(forKey: "focusInkDumpAtlas"),
           let ctx = CGContext(data: &rgba, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                               space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue),
           let img = ctx.makeImage(), let data = UIImage(cgImage: img).pngData() {
            try? data.write(to: FileManager.default.temporaryDirectory.appendingPathComponent("focusink-atlas-\(Int(scale * 100)).png"))
        }
        #endif
        let desc = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .rgba8Unorm, width: w, height: h, mipmapped: false)
        desc.usage = .shaderRead
        desc.storageMode = .shared
        guard let tex = device.makeTexture(descriptor: desc) else { return nil }
        rgba.withUnsafeBytes { raw in
            tex.replace(region: MTLRegionMake2D(0, 0, w, h), mipmapLevel: 0, withBytes: raw.baseAddress!, bytesPerRow: w * 4)
        }
        return Column(texture: tex, slots: slots)
    }

    /// An 8-bit coverage context, y down, white ink on black.
    private static func maskContext(_ w: Int, _ h: Int) -> CGContext? {
        guard let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0,
                                  space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue)
        else { return nil }
        ctx.setFillColor(gray: 0, alpha: 1)
        ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))
        ctx.translateBy(x: 0, y: CGFloat(h))
        ctx.scaleBy(x: 1, y: -1)
        ctx.textMatrix = CGAffineTransform(scaleX: 1, y: -1)
        ctx.setFillColor(gray: 1, alpha: 1)
        ctx.setShouldAntialias(true)
        ctx.setShouldSmoothFonts(false)
        ctx.setAllowsFontSubpixelPositioning(true)
        ctx.setShouldSubpixelPositionFonts(true)
        return ctx
    }

    private static func drawWhole(_ line: CTLine, in ctx: CGContext, x: CGFloat, baseline: CGFloat) {
        ctx.textPosition = CGPoint(x: x, y: baseline)
        CTLineDraw(line, ctx)
    }

    /// Every grapheme of `line` at the mean of the current (`a`) and rest (`b`) styles' caret offsets.
    private static func drawOnMeanOrigins(_ row: String, _ line: CTLine, _ a: CTLine, _ b: CTLine, font base: CTFont,
                                          in ctx: CGContext,
                                          x: CGFloat, baseline: CGFloat) {
        let ns = row as NSString
        // grapheme starts (UTF-16) and their mean / own offsets
        var starts: [Int] = []
        var i = 0
        while i < ns.length {
            starts.append(i)
            i = NSMaxRange(ns.rangeOfComposedCharacterSequence(at: i))
        }
        var mean: [Int: CGFloat] = [:]
        var own: [Int: CGFloat] = [:]
        for s in starts {
            let oa = CTLineGetOffsetForStringIndex(a, s, nil)
            let ob = CTLineGetOffsetForStringIndex(b, s, nil)
            mean[s] = (oa + ob) / 2
            own[s] = CTLineGetOffsetForStringIndex(line, s, nil)
        }
        // each grapheme drawn on its own (Android drawText(row, start, end, …)) at the mean origin
        for (k, st) in starts.enumerated() {
            let end = k + 1 < starts.count ? starts[k + 1] : ns.length
            let piece = ns.substring(with: NSRange(location: st, length: end - st))
            if piece.trimmingCharacters(in: .whitespaces).isEmpty { continue }
            let g = Self.line(piece, font: base)
            ctx.textPosition = CGPoint(x: x + (mean[st] ?? own[st] ?? 0), y: baseline)
            CTLineDraw(g, ctx)
        }
    }

    private static let ciContext = CIContext(options: [.useSoftwareRenderer: false, .workingColorSpace: NSNull()])

    /// A Gaussian blur of an 8-bit mask (edges clamped), back as bytes.
    private static func blur(_ image: CGImage, sigma: CGFloat, w: Int, h: Int) -> [UInt8] {
        let input = CIImage(cgImage: image).clampedToExtent()
        let out = input.applyingGaussianBlur(sigma: Double(sigma)).cropped(to: CGRect(x: 0, y: 0, width: w, height: h))
        var bytes = [UInt8](repeating: 0, count: w * h)
        bytes.withUnsafeMutableBytes { raw in
            ciContext.render(out, toBitmap: raw.baseAddress!, rowBytes: w, bounds: CGRect(x: 0, y: 0, width: w, height: h),
                             format: .L8, colorSpace: nil)
        }
        return bytes
    }
}

/// A line's padded block in an atlas drawn at `pxPerDp`: its texture rect (px), exactly the content box —
/// (lyric width + 2 pad) × (block height + 2 pad) at that scale — starting at `top` (Android focusAtlasContentRect).
func focusAtlasContentRect(top: Float, pxPerDp: Float, lyricWidthDp: Float, blockHeightDp: Float) -> SIMD4<Float> {
    let pad = Float(FocusInkParams.pad)
    return SIMD4(0, top, (lyricWidthDp + 2 * pad) * pxPerDp, (blockHeightDp + 2 * pad) * pxPerDp)
}
