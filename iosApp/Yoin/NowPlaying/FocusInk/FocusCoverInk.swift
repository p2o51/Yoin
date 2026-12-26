import Foundation

/*
 * The paper and two washes of ink taken from one cover (Android FocusCoverInk.kt), the same for both themes: the
 * cover decides whether Focus is light or dark. A colour spread along several sides wins over a large object that
 * touches just one side; almost solid covers keep their own paper, by a continuous confidence (`solid`).
 */
func focusCoverInk(_ source: FocusInkSource) -> FocusInkPalette {
    typealias C = FocusInkColor
    let size = FocusInkSource.sampleSize
    let pixels = source.sample40.map(C.argbToRgb)
    var rim = [[FocusRgb]](repeating: [], count: 4)
    for i in 0..<size {
        for j in [0, 2, 4] {
            rim[0].append(pixels[j * size + i])
            rim[1].append(pixels[i * size + size - 1 - j])
            rim[2].append(pixels[(size - 1 - j) * size + i])
            rim[3].append(pixels[i * size + j])
        }
    }
    let border = rim.flatMap { $0 }
    let weights = [1.18, 1.12, 0.85, 0.85]
    let seed = focusFirstMax(Array(stride(from: 0, to: border.count, by: 7))) { i in
        (0..<4).reduce(0.0) { sum, side in
            let support = rim[side].reduce(0.0) { $0 + smooth(1 - distance2($1, border[i]) / 5800) }
            return sum + weights[side] * support.squareRoot()
        }
    }!
    func center(_ key: FocusRgb, _ radius: Double) -> FocusRgb {
        var sum = [0.0, 0.0, 0.0]
        var total = 0.0
        for p in border {
            let weight = smooth(1 - distance2(p, key) / (radius * radius))
            total += weight
            for c in 0..<3 { sum[c] += p[c] * weight }
        }
        return total == 0 ? key : sum.map { $0 / total }
    }
    let key = center(center(border[seed], 76), 67)
    let matte = center(key, 28)
    let edgeFit = Double(border.count { distance2($0, matte) < 900 }) / Double(border.count)
    let areaFit = Double(pixels.count { distance2($0, matte) < 1024 }) / Double(pixels.count)
    let solid = smooth((edgeFit - 0.61) / 0.27) * smooth((areaFit - 0.20) / 0.24)
    let coloured = Double(pixels.count { distance2($0, matte) > 4900 && saturation($0) > 50 }) / Double(pixels.count)
    // A wordmark on green is not black pigment. Flowers on black, however, supply the ink.
    let simple = solid * max(smooth((areaFit - 0.68) / 0.18), 1 - smooth((coloured - 0.012) / 0.09))

    let groups = focusKmeans(pixels.map(C.toLab), 7).map { C.labToRgb($0.lab) }
    let subject = focusFirstMax(groups) { saturation($0) * distance2($0, key) }!
    // Extend the quieter colour of the open upper-right edge, even if the foreground shares its luminance.
    let open = focusStableSorted((rim[1] + rim[1] + rim[0]).filter { distance2($0, key) < 69 * 69 }, descending: true) {
        saturation($0) + 0.93 * chromatic($0, subject) - 0.22 * distance2($0, key).squareRoot()
    }
    let related = open.prefix(max(1, open.count * 16 / 100))
    let sky: FocusRgb = related.isEmpty ? key
        : (0..<3).map { c in related.reduce(0.0) { $0 + $1[c] } / Double(related.count) }
    let paper = mix(boost(mix(key, sky, 0.82), 1.18), matte, solid)
    let first = focusFirstMax(groups) { distance2($0, paper).squareRoot() * (0.085 + saturation($0) / 190) }!
    let second = focusFirstMax(groups) { saturation($0) * chromatic($0, first) }!
    func family(_ dir: Double) -> FocusRgb {
        (0..<3).map { c in
            let shift = paper[(c + 1) % 3] - paper[(c + 2) % 3]
            return min(max(paper[c] + dir * 0.135 * shift, 0), 1)
        }
    }
    let richness = smooth((saturation(paper) - 14) / 64)
    let lighter = mix(mix(paper, white, 0.25), family(1), 0.72 * richness)
    let deeper = mix(mix(paper, black, 0.19), family(-1), 0.69 * richness)
    let accent = mix(boost(first, 1.23 + 0.15 * solid), lighter, simple)
    let sibling = mix(mix(mix(paper, second, 0.32), boost(second, 1.9), solid), deeper, simple)
    let wash = 0.22 + 0.28 * simple
    let colours = [paper, mix(paper, sibling, wash), mix(paper, accent, 0.09), mix(paper, accent, wash)]
    let dark = C.relativeLuminance(paper) < 0.18
    let text = dark ? mix(white, paper, 0.045) : mix(black, paper, 0.085)
    let primary = C.labToLch(C.toLab(paper))
    return FocusInkPalette(
        dark: dark, mono: groups.allSatisfy { saturation($0) < 14 },
        primaryHue: primary[2], primaryChroma: primary[1],
        area: colours.map(C.toLab), cum: [0.28, 0.53, 0.76], accent: C.toLab(accent),
        base: paper, paper: paper, lyricActive: text, lyricRest: mix(text, paper, 0.12),
        title: text, dim: mix(text, paper, 0.16), pigment: accent, pigmentRim: sibling,
        small: source.small32, band: focusGaussianBlur(source.small32, 32, 32, 3), solid: Float(solid)
    )
}

private let white: FocusRgb = [1, 0.99, 0.965]
private let black: FocusRgb = [0.025, 0.035, 0.055]

private func smooth(_ t: Double) -> Double {
    let k = min(max(t, 0), 1)
    return k * k * (3 - 2 * k)
}
private func mix(_ a: FocusRgb, _ b: FocusRgb, _ t: Double) -> FocusRgb { (0..<3).map { a[$0] + (b[$0] - a[$0]) * t } }
private func saturation(_ a: FocusRgb) -> Double { (max(a[0], a[1], a[2]) - min(a[0], a[1], a[2])) * 255 }
private func luma(_ a: FocusRgb) -> Double { 0.28 * a[0] + 0.61 * a[1] + 0.11 * a[2] }

private func boost(_ a: FocusRgb, _ scale: Double) -> FocusRgb {
    let l = luma(a)
    return a.map { min(max(l + ($0 - l) * scale, 0), 1) }
}

private func distance2(_ a: FocusRgb, _ b: FocusRgb, _ bias: Double = 0) -> Double {
    let r = a[0] - b[0] - bias, g = a[1] - b[1] - bias, blue = a[2] - b[2] - bias
    return (r * r + g * g + blue * blue) * 255 * 255
}

private func chromatic(_ a: FocusRgb, _ b: FocusRgb) -> Double { distance2(a, b, luma(a) - luma(b)).squareRoot() }
