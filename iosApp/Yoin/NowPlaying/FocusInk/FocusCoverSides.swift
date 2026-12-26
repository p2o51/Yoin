import Foundation

/// How far (points) a side that keeps its edge in Focus wanders off into the ink while the cover travels: never further
/// than the window's edge is away, so it is a clean edge at rest and gone once it stands on the window's (the shader's
/// `sideK`).
let focusCoverSideMax: Float = 44

/// The room (points: left, top, right, bottom) the cover pass needs past those sides. A dissolving side has its own reach
/// (`focusCoverReach`).
func focusCoverSideReach(_ cover: [Float], _ edges: [Float], _ width: Float, _ height: Float, melt: Float) -> [Float] {
    if melt <= 0.002 { return [0, 0, 0, 0] }
    let gaps = [cover[0], cover[1], width - cover[0] - cover[2], height - cover[1] - cover[3]]
    return (0..<4).map { edges[$0] > 0.001 ? 0 : min(max(gaps[$0], 0), focusCoverSideMax) * 1.5 }
}
