import SwiftUI

/// The outlines Android's Inbox stands its covers on (`MaterialShapes`: Circle, Bun, Ghostish, Triangle and the four
/// its search turns through), and any shape between two of them.
///
/// An outline is how far its edge is from the middle of a unit square, every two degrees from three o'clock on,
/// clockwise. The numbers were read off androidx's own polygons (material3 1.13), so both apps draw the same shapes;
/// each of them is seen whole from its middle, so turning one into another is a step along every ray.
struct MaterialOutline: VectorArithmetic, Sendable {
    static let rays = 180

    var radii: [CGFloat]

    static let circle = MaterialOutline(radii: Array(repeating: 0.5, count: rays))
    static let bun = MaterialOutline(radii: Tables.bun)
    static let ghostish = MaterialOutline(radii: Tables.ghostish)
    static let triangle = MaterialOutline(radii: Tables.triangle)
    static let cookie12 = MaterialOutline(radii: Tables.cookie12)
    static let cookie4 = MaterialOutline(radii: Tables.cookie4)
    static let clover4 = MaterialOutline(radii: Tables.clover4)
    static let cookie9 = MaterialOutline(radii: Tables.cookie9)

    /// A rounded rectangle [size] large with [corner], stretched onto the unit square.
    static func roundedRect(_ size: CGSize, corner: CGFloat) -> MaterialOutline {
        let w = max(size.width, 1), h = max(size.height, 1)
        let r = min(corner, min(w, h) / 2)
        return MaterialOutline(radii: (0..<rays).map { i in
            let a = angle(i)
            // The ray in the rectangle's own points: its direction there isn't its angle in the unit square.
            let dx = abs(cos(a)) * w, dy = abs(sin(a)) * h
            let flat = min(dx > 0 ? w / 2 / dx : .infinity, dy > 0 ? h / 2 / dy : .infinity)
            let x = dx * flat, y = dy * flat
            guard x > w / 2 - r, y > h / 2 - r else { return flat }
            // Past where the side is straight: where the ray meets the corner's circle.
            let cx = w / 2 - r, cy = h / 2 - r
            let aa = dx * dx + dy * dy, bb = dx * cx + dy * cy, cc = cx * cx + cy * cy - r * r
            return (bb + max(0, bb * bb - aa * cc).squareRoot()) / aa
        })
    }

    static func angle(_ i: Int) -> CGFloat { 2 * .pi * CGFloat(i) / CGFloat(rays) }

    func to(_ other: MaterialOutline, _ t: CGFloat) -> MaterialOutline {
        guard t != 0 else { return self }
        return MaterialOutline(radii: zip(radii, other.radii).map { $0 + ($1 - $0) * t })
    }

    /// Drawn over [rect], [turned] by an angle: a smooth line through the middles between the rays' ends.
    func path(in rect: CGRect, turned: Angle = .zero) -> Path {
        Path { path in
            let points = radii.enumerated().map { i, r -> CGPoint in
                let a = Self.angle(i) + turned.radians
                return CGPoint(x: rect.minX + rect.width * (0.5 + r * cos(a)), y: rect.minY + rect.height * (0.5 + r * sin(a)))
            }
            guard points.count > 2, let last = points.last else { return }
            func middle(_ a: CGPoint, _ b: CGPoint) -> CGPoint { CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2) }
            path.move(to: middle(last, points[0]))
            for (i, point) in points.enumerated() {
                path.addQuadCurve(to: middle(point, points[(i + 1) % points.count]), control: point)
            }
            path.closeSubpath()
        }
    }

    // MARK: VectorArithmetic

    static let zero = MaterialOutline(radii: Array(repeating: 0, count: rays))

    static func + (a: MaterialOutline, b: MaterialOutline) -> MaterialOutline { MaterialOutline(radii: zip(a.radii, b.radii).map(+)) }
    static func - (a: MaterialOutline, b: MaterialOutline) -> MaterialOutline { MaterialOutline(radii: zip(a.radii, b.radii).map(-)) }
    mutating func scale(by rhs: Double) { for i in radii.indices { radii[i] *= rhs } }
    var magnitudeSquared: Double { radii.reduce(0) { $0 + $1 * $1 } }
}

/// A [MaterialOutline] as a shape: given another one under an animation, it turns into it, also halfway there.
struct MaterialOutlineShape: Shape {
    var outline: MaterialOutline
    var turned: Angle = .zero

    var animatableData: AnimatablePair<MaterialOutline, Double> {
        get { AnimatablePair(outline, turned.degrees) }
        set { outline = newValue.first; turned = .degrees(newValue.second) }
    }

    func path(in rect: CGRect) -> Path { outline.path(in: rect, turned: turned) }
}

private enum Tables {
    /// Ten thousandths of the unit square.
    private static func table(_ values: [Int]) -> [CGFloat] { values.map { CGFloat($0) / 10_000 } }

    static let bun: [CGFloat] = table([
        2960, 3290, 3569, 3814, 4034, 4236, 4422, 4594, 4753, 4901, 5037, 5163, 5278, 5384, 5479, 5565, 5641, 5708,
        5764, 5812, 5849, 5877, 5896, 5905, 5905, 5895, 5876, 5847, 5809, 5761, 5703, 5636, 5559, 5473, 5393, 5321,
        5257, 5201, 5153, 5112, 5077, 5049, 5028, 5012, 5003, 5000, 5003, 5012, 5028, 5049, 5077, 5112, 5153, 5201,
        5257, 5321, 5393, 5473, 5559, 5636, 5703, 5761, 5809, 5847, 5876, 5895, 5905, 5905, 5896, 5877, 5849, 5812,
        5765, 5708, 5641, 5565, 5479, 5384, 5278, 5163, 5037, 4901, 4753, 4594, 4422, 4236, 4034, 3814, 3569, 3290,
        2960, 3290, 3569, 3814, 4034, 4236, 4422, 4594, 4753, 4901, 5037, 5163, 5278, 5384, 5479, 5565, 5641, 5708,
        5764, 5812, 5849, 5877, 5896, 5905, 5905, 5895, 5876, 5847, 5809, 5761, 5703, 5636, 5559, 5473, 5393, 5321,
        5257, 5201, 5153, 5112, 5077, 5049, 5028, 5012, 5003, 5000, 5003, 5012, 5028, 5049, 5077, 5112, 5153, 5201,
        5257, 5321, 5393, 5473, 5559, 5636, 5703, 5761, 5809, 5847, 5876, 5895, 5905, 5905, 5896, 5877, 5849, 5812,
        5764, 5708, 5641, 5565, 5479, 5384, 5278, 5163, 5037, 4901, 4753, 4594, 4422, 4236, 4034, 3814, 3569, 3290,
    ])
    static let ghostish: [CGFloat] = table([
        4766, 4769, 4778, 4793, 4813, 4840, 4873, 4912, 4958, 5012, 5072, 5141, 5217, 5303, 5398, 5497, 5582, 5652,
        5706, 5745, 5769, 5779, 5775, 5757, 5725, 5679, 5619, 5544, 5454, 5346, 5220, 5073, 4901, 4703, 4498, 4316,
        4153, 4014, 3906, 3822, 3757, 3708, 3673, 3650, 3639, 3637, 3639, 3650, 3673, 3708, 3757, 3822, 3906, 4014,
        4153, 4316, 4498, 4703, 4901, 5073, 5220, 5346, 5454, 5544, 5619, 5679, 5725, 5757, 5775, 5779, 5769, 5745,
        5706, 5652, 5582, 5497, 5398, 5303, 5217, 5141, 5072, 5012, 4958, 4912, 4873, 4840, 4813, 4793, 4778, 4769,
        4766, 4769, 4777, 4785, 4794, 4802, 4810, 4818, 4826, 4835, 4842, 4850, 4858, 4865, 4873, 4880, 4887, 4894,
        4900, 4907, 4913, 4920, 4926, 4932, 4937, 4943, 4948, 4954, 4959, 4963, 4968, 4972, 4976, 4980, 4983, 4986,
        4989, 4992, 4994, 4996, 4997, 4998, 4999, 5000, 5000, 5000, 5000, 5000, 4999, 4998, 4997, 4996, 4994, 4992,
        4989, 4986, 4983, 4980, 4976, 4972, 4968, 4963, 4959, 4954, 4948, 4943, 4937, 4932, 4926, 4920, 4913, 4907,
        4900, 4894, 4887, 4880, 4873, 4865, 4858, 4850, 4842, 4835, 4826, 4818, 4810, 4802, 4794, 4785, 4777, 4769,
    ])
    static let triangle: [CGFloat] = table([
        3188, 3255, 3330, 3412, 3503, 3604, 3715, 3837, 3974, 4125, 4295, 4484, 4696, 4937, 5187, 5374, 5514, 5617,
        5691, 5738, 5762, 5761, 5736, 5686, 5608, 5499, 5358, 5219, 5093, 4978, 4875, 4782, 4697, 4621, 4553, 4493,
        4439, 4392, 4351, 4316, 4287, 4263, 4245, 4232, 4224, 4222, 4224, 4232, 4245, 4263, 4287, 4316, 4351, 4392,
        4439, 4493, 4553, 4621, 4697, 4782, 4875, 4978, 5093, 5219, 5358, 5499, 5608, 5686, 5736, 5761, 5762, 5738,
        5691, 5617, 5514, 5374, 5187, 4937, 4696, 4484, 4295, 4125, 3974, 3837, 3715, 3604, 3503, 3412, 3330, 3255,
        3188, 3126, 3071, 3022, 2977, 2938, 2903, 2872, 2845, 2822, 2803, 2788, 2776, 2767, 2762, 2760, 2762, 2767,
        2776, 2788, 2803, 2822, 2845, 2872, 2903, 2938, 2977, 3022, 3071, 3126, 3188, 3255, 3330, 3412, 3503, 3604,
        3715, 3829, 3927, 4009, 4076, 4130, 4171, 4199, 4216, 4222, 4216, 4199, 4171, 4130, 4076, 4009, 3927, 3829,
        3715, 3604, 3503, 3412, 3330, 3255, 3187, 3126, 3071, 3022, 2977, 2938, 2903, 2872, 2845, 2822, 2803, 2788,
        2776, 2767, 2762, 2760, 2762, 2767, 2776, 2788, 2803, 2822, 2845, 2872, 2903, 2938, 2977, 3022, 3071, 3126,
    ])
    static let cookie12: [CGFloat] = table([
        4896, 4874, 4826, 4749, 4636, 4532, 4474, 4451, 4459, 4500, 4580, 4695, 4781, 4837, 4866, 4870, 4850, 4804,
        4729, 4620, 4513, 4453, 4428, 4434, 4472, 4548, 4664, 4753, 4812, 4844, 4852, 4835, 4793, 4723, 4621, 4510,
        4445, 4416, 4418, 4452, 4522, 4637, 4732, 4796, 4833, 4845, 4833, 4796, 4732, 4637, 4522, 4452, 4418, 4416,
        4445, 4510, 4621, 4723, 4793, 4835, 4852, 4844, 4812, 4753, 4664, 4548, 4472, 4434, 4428, 4453, 4513, 4620,
        4729, 4804, 4850, 4870, 4866, 4837, 4781, 4695, 4580, 4500, 4459, 4451, 4474, 4532, 4636, 4749, 4826, 4874,
        4896, 4892, 4864, 4809, 4724, 4608, 4527, 4485, 4477, 4501, 4560, 4666, 4777, 4854, 4901, 4922, 4917, 4887,
        4830, 4742, 4625, 4546, 4507, 4501, 4527, 4589, 4700, 4807, 4880, 4924, 4941, 4933, 4900, 4838, 4744, 4627,
        4553, 4518, 4516, 4546, 4614, 4729, 4830, 4897, 4936, 4948, 4936, 4897, 4830, 4729, 4614, 4546, 4516, 4518,
        4553, 4627, 4744, 4838, 4900, 4933, 4941, 4924, 4880, 4807, 4700, 4589, 4527, 4501, 4507, 4546, 4625, 4742,
        4830, 4887, 4917, 4922, 4901, 4854, 4777, 4666, 4560, 4501, 4477, 4485, 4527, 4608, 4724, 4809, 4864, 4892,
    ])
    static let cookie4: [CGFloat] = table([
        3845, 3851, 3872, 3908, 3959, 4030, 4124, 4231, 4350, 4473, 4587, 4692, 4788, 4874, 4951, 5019, 5077, 5127,
        5167, 5199, 5223, 5239, 5247, 5247, 5239, 5222, 5198, 5166, 5125, 5075, 5016, 4948, 4871, 4784, 4688, 4582,
        4467, 4345, 4226, 4119, 4026, 3956, 3905, 3870, 3849, 3843, 3850, 3871, 3906, 3958, 4029, 4123, 4230, 4349,
        4471, 4585, 4690, 4786, 4872, 4949, 5017, 5075, 5124, 5165, 5197, 5221, 5237, 5244, 5244, 5236, 5220, 5196,
        5163, 5122, 5073, 5014, 4946, 4869, 4782, 4686, 4580, 4466, 4344, 4225, 4118, 4025, 3955, 3904, 3868, 3848,
        3841, 3848, 3869, 3904, 3956, 4027, 4120, 4228, 4346, 4469, 4583, 4688, 4784, 4871, 4948, 5015, 5074, 5123,
        5164, 5196, 5221, 5236, 5244, 5244, 5236, 5221, 5197, 5164, 5123, 5074, 5015, 4948, 4871, 4784, 4688, 4583,
        4469, 4346, 4228, 4121, 4028, 3957, 3906, 3870, 3850, 3843, 3850, 3870, 3906, 3957, 4028, 4121, 4229, 4347,
        4470, 4584, 4690, 4786, 4873, 4950, 5017, 5076, 5126, 5166, 5199, 5223, 5239, 5247, 5247, 5239, 5223, 5199,
        5166, 5126, 5076, 5017, 4950, 4872, 4786, 4690, 4584, 4470, 4347, 4229, 4122, 4029, 3958, 3907, 3872, 3851,
    ])
    static let clover4: [CGFloat] = table([
        4019, 4132, 4249, 4362, 4471, 4575, 4674, 4767, 4856, 4939, 5017, 5089, 5156, 5217, 5273, 5322, 5365, 5403,
        5434, 5459, 5477, 5490, 5496, 5496, 5490, 5477, 5459, 5434, 5403, 5365, 5322, 5273, 5217, 5156, 5089, 5017,
        4939, 4856, 4767, 4674, 4575, 4471, 4362, 4249, 4132, 4019, 4132, 4249, 4362, 4471, 4575, 4674, 4767, 4856,
        4939, 5017, 5089, 5156, 5217, 5273, 5322, 5365, 5403, 5434, 5459, 5477, 5490, 5496, 5496, 5490, 5477, 5459,
        5434, 5403, 5365, 5322, 5273, 5217, 5156, 5089, 5017, 4939, 4856, 4767, 4674, 4575, 4471, 4362, 4249, 4132,
        4019, 4132, 4249, 4362, 4471, 4575, 4674, 4767, 4856, 4939, 5017, 5089, 5156, 5217, 5273, 5322, 5365, 5403,
        5434, 5459, 5477, 5490, 5496, 5496, 5490, 5477, 5459, 5434, 5403, 5365, 5322, 5273, 5217, 5156, 5089, 5017,
        4939, 4856, 4767, 4674, 4575, 4471, 4362, 4249, 4132, 4019, 4132, 4249, 4362, 4471, 4575, 4674, 4767, 4856,
        4939, 5017, 5089, 5156, 5217, 5273, 5322, 5365, 5403, 5434, 5459, 5477, 5490, 5496, 5496, 5490, 5477, 5459,
        5434, 5403, 5365, 5322, 5273, 5217, 5156, 5089, 5017, 4939, 4856, 4767, 4674, 4575, 4471, 4362, 4249, 4132,
    ])
    static let cookie9: [CGFloat] = table([
        4705, 4631, 4547, 4488, 4454, 4443, 4452, 4484, 4541, 4624, 4701, 4763, 4811, 4845, 4866, 4873, 4868, 4849,
        4817, 4771, 4711, 4636, 4552, 4494, 4460, 4449, 4459, 4491, 4548, 4631, 4708, 4770, 4817, 4851, 4871, 4878,
        4871, 4852, 4819, 4773, 4712, 4636, 4552, 4495, 4462, 4451, 4462, 4495, 4552, 4636, 4712, 4773, 4819, 4852,
        4871, 4878, 4871, 4851, 4817, 4770, 4708, 4631, 4548, 4491, 4459, 4449, 4460, 4494, 4552, 4636, 4711, 4771,
        4817, 4849, 4868, 4873, 4866, 4845, 4811, 4763, 4701, 4624, 4541, 4484, 4452, 4443, 4454, 4488, 4547, 4631,
        4705, 4765, 4811, 4843, 4861, 4867, 4859, 4838, 4804, 4756, 4694, 4617, 4534, 4478, 4446, 4436, 4448, 4481,
        4540, 4623, 4698, 4758, 4804, 4836, 4855, 4861, 4854, 4833, 4800, 4752, 4691, 4614, 4531, 4474, 4442, 4432,
        4443, 4476, 4534, 4617, 4692, 4753, 4800, 4832, 4852, 4858, 4852, 4832, 4800, 4753, 4692, 4617, 4534, 4476,
        4443, 4432, 4442, 4474, 4531, 4614, 4691, 4752, 4800, 4833, 4854, 4861, 4855, 4836, 4804, 4758, 4698, 4623,
        4540, 4481, 4448, 4436, 4446, 4478, 4534, 4617, 4694, 4756, 4804, 4838, 4859, 4867, 4861, 4843, 4811, 4765,
    ])
}
