import Foundation

/// An sRGB colour (0…1 each) as a 3-vector; the prototype's `[r, g, b]`.
typealias FocusRgb = [Double]

/// OKLab / OKLCH, as the Focus v15 prototype does it (Android FocusInkColor.kt): the same matrices as its shaders,
/// so a colour picked here lands in the Metal pool unchanged. Namespaced (the app has other colour helpers).
enum FocusInkColor {
    static func srgbToLinear(_ c: Double) -> Double { c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4) }

    static func linearToSrgb(_ c: Double) -> Double {
        let v = min(max(c, 0), 1)
        return v <= 0.0031308 ? 12.92 * v : 1.055 * pow(v, 1 / 2.4) - 0.055
    }

    /// sRGB 0…1 → OKLab (L, a, b).
    static func rgbToLab(_ r: Double, _ g: Double, _ b: Double) -> [Double] {
        let lr = srgbToLinear(r), lg = srgbToLinear(g), lb = srgbToLinear(b)
        let l = cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb)
        let m = cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb)
        let s = cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb)
        return [
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        ]
    }

    static func toLab(_ c: FocusRgb) -> [Double] { rgbToLab(c[0], c[1], c[2]) }

    /// OKLab → linear sRGB (may fall outside 0…1).
    static func labToLinear(_ L: Double, _ a: Double, _ b: Double) -> [Double] {
        let l = pow(L + 0.3963377774 * a + 0.2158037573 * b, 3)
        let m = pow(L - 0.1055613458 * a - 0.0638541728 * b, 3)
        let s = pow(L - 0.0894841775 * a - 1.2914855480 * b, 3)
        return [
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
        ]
    }

    /// OKLab → OKLCH (L, C, h in degrees 0…360).
    static func labToLch(_ lab: [Double]) -> [Double] {
        [lab[0], hypot(lab[1], lab[2]), (atan2(lab[2], lab[1]) * 180 / .pi + 360).truncatingRemainder(dividingBy: 360)]
    }

    /// The prototype's `lch(L, C, h)`: chroma bisected down until it fits sRGB, then gamma-encoded.
    static func lch(_ L: Double, _ C: Double, _ h: Double) -> FocusRgb {
        let hr = h * .pi / 180
        func inGamut(_ c: Double) -> Bool {
            labToLinear(L, c * cos(hr), c * sin(hr)).allSatisfy { $0 >= -0.0005 && $0 <= 1.0005 }
        }
        var chroma = C
        if !inGamut(chroma) {
            var lo = 0.0
            var hi = chroma
            for _ in 0..<18 {
                let mid = (lo + hi) / 2
                if inGamut(mid) { lo = mid } else { hi = mid }
            }
            chroma = lo
        }
        let lin = labToLinear(L, chroma * cos(hr), chroma * sin(hr))
        return [linearToSrgb(lin[0]), linearToSrgb(lin[1]), linearToSrgb(lin[2])]
    }

    /// OKLab → sRGB keeping L and giving up chroma until it fits (the shader's lab2srgb).
    static func labToRgb(_ lab: [Double]) -> FocusRgb {
        var a = lab[1]
        var b = lab[2]
        var c = labToLinear(lab[0], a, b)
        for _ in 0..<7 {
            if c.allSatisfy({ $0 >= -0.003 && $0 <= 1.003 }) { break }
            a *= 0.8
            b *= 0.8
            c = labToLinear(lab[0], a, b)
        }
        return [linearToSrgb(c[0]), linearToSrgb(c[1]), linearToSrgb(c[2])]
    }

    static func hueDistance(_ a: Double, _ b: Double) -> Double {
        let d = abs(a - b).truncatingRemainder(dividingBy: 360)
        return d > 180 ? 360 - d : d
    }

    static func relativeLuminance(_ c: FocusRgb) -> Double {
        0.2126 * srgbToLinear(c[0]) + 0.7152 * srgbToLinear(c[1]) + 0.0722 * srgbToLinear(c[2])
    }

    /// WCAG contrast between two sRGB colours.
    static func contrastRatio(_ a: FocusRgb, _ b: FocusRgb) -> Double {
        let x = relativeLuminance(a), y = relativeLuminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    /// 0xAARRGGBB, opaque.
    static func toArgb(_ c: FocusRgb) -> UInt32 {
        func ch(_ v: Double) -> UInt32 { UInt32(Int(min(max(v, 0), 1) * 255 + 0.5)) }
        return 0xFF00_0000 | (ch(c[0]) << 16) | (ch(c[1]) << 8) | ch(c[2])
    }

    static func argbToRgb(_ c: UInt32) -> FocusRgb {
        [Double((c >> 16) & 0xFF) / 255, Double((c >> 8) & 0xFF) / 255, Double(c & 0xFF) / 255]
    }
}
