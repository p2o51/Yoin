import XCTest
@testable import YoinMacPlayer

/// The Swift tap's mix arithmetic replays :shared's golden vectors (shared/src/commonTest/resources/golden/sing-mix.json,
/// written by SingMixGoldenTest on the JVM): the glide shapes and every live case frame by frame — g, a, the float
/// output and the 16-bit output — so the Mac takes the vocal out exactly as Android does.
final class SingMixGoldenTests: XCTestCase {
    private static var golden: [String: Any] = {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent() // YoinMacPlayer
            .deletingLastPathComponent().deletingLastPathComponent() // repo root
            .appendingPathComponent("shared/src/commonTest/resources/golden/sing-mix.json")
        let data = try! Data(contentsOf: url)
        return try! JSONSerialization.jsonObject(with: data) as! [String: Any]
    }()

    private func floats(_ any: Any?) -> [Float] { (any as! [NSNumber]).map { $0.floatValue } }

    func testConstantsMatchTheJvm() {
        let c = Self.golden["constants"] as! [String: Int]
        XCTAssertEqual(c["availabilityRampMs"], SingLiveMixCore.availabilityRampMs)
        XCTAssertEqual(c["sliderRampMs"], SingLiveMixCore.sliderRampMs)
        XCTAssertEqual(c["cutInGlideMs"], SingLiveMixCore.cutInGlideMs)
        XCTAssertEqual(c["cutOutGlideMs"], SingLiveMixCore.cutOutGlideMs)
    }

    func testGlideShapes() {
        let curves = Self.golden["curves"] as! [String: [[NSNumber]]]
        let byName: [String: SingRampCurve] = ["Linear": .linear, "EaseOutCubic": .easeOutCubic, "EaseInOut": .easeInOut]
        XCTAssertEqual(Set(curves.keys), Set(byName.keys))
        for (name, points) in curves {
            let curve = byName[name]!
            for p in points {
                XCTAssertEqual(curve.evaluate(p[0].floatValue), p[1].floatValue, accuracy: 1e-6, "\(name) at \(p[0])")
            }
        }
    }

    func testLiveCasesFrameByFrame() {
        let rate = Self.golden["liveRate"] as! Int
        let cases = Self.golden["live"] as! [[String: Any]]
        XCTAssertGreaterThanOrEqual(cases.count, 7)
        let curves: [String: SingRampCurve] = ["Linear": .linear, "EaseOutCubic": .easeOutCubic, "EaseInOut": .easeInOut]
        for c in cases {
            let name = c["name"] as! String
            let frames = c["frames"] as! Int
            let events = c["events"] as! [String: [String: Any]]
            let want = Array((c["want"] as! String).utf8)
            let inVocal = Array((c["inVocal"] as! String).utf8)
            let inSong = Array((c["inSong"] as! String).utf8)
            let mix = floats(c["mix"]), vocal = floats(c["vocal"])
            let gain = floats(c["gain"]), avail = floats(c["availability"]), out = floats(c["out"])
            let out16 = (c["out16"] as! [NSNumber]).map { $0.intValue }
            var core = SingLiveMixCore()
            core.configure(rate: rate)
            core.setGain((c["initialGain"] as! NSNumber).floatValue)
            var mismatches = 0
            for n in 0..<frames {
                if let e = events["\(n)"] {
                    switch e["op"] as! String {
                    case "cutIn": core.cutIn(target: (e["target"] as! NSNumber).floatValue)
                    case "ramp":
                        core.startRamp(target: (e["target"] as! NSNumber).floatValue, ms: e["ms"] as! Int, curve: curves[e["curve"] as! String]!)
                    case "set": core.setGain((e["gain"] as! NSNumber).floatValue)
                    default: XCTFail("unknown op in \(name)")
                    }
                }
                let s = core.step(want: want[n] == 49, inVocal: inVocal[n] == 49, inSong: inSong[n] == 49)
                let xl = mix[2 * n], xr = mix[2 * n + 1], vl = vocal[2 * n], vr = vocal[2 * n + 1]
                let (ol, or, l16, r16): (Float, Float, Int16, Int16) = s == SingLiveMixCore.pass
                    ? (xl, xr, SingLiveMixCore.clip16(xl * 32768), SingLiveMixCore.clip16(xr * 32768))
                    : (SingLiveMixCore.mixFloat(xl, s, vl), SingLiveMixCore.mixFloat(xr, s, vr),
                       SingLiveMixCore.mix16(xl, s, vl), SingLiveMixCore.mix16(xr, s, vr))
                let ok = abs(core.gain - gain[n]) <= 1e-6 && abs(core.availability - avail[n]) <= 1e-6 &&
                    abs(ol - out[2 * n]) <= 1e-6 && abs(or - out[2 * n + 1]) <= 1e-6 &&
                    abs(Int(l16) - out16[2 * n]) <= 1 && abs(Int(r16) - out16[2 * n + 1]) <= 1
                if !ok {
                    mismatches += 1
                    if mismatches <= 3 {
                        XCTFail("\(name) frame \(n): g \(core.gain) vs \(gain[n]), a \(core.availability) vs \(avail[n]), out \(ol),\(or) vs \(out[2 * n]),\(out[2 * n + 1]), 16-bit \(l16),\(r16) vs \(out16[2 * n]),\(out16[2 * n + 1])")
                    }
                }
            }
            XCTAssertEqual(mismatches, 0, name)
        }
    }
}
