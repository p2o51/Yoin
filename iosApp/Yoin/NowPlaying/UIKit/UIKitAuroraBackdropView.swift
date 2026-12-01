import SwiftUI
import UIKit

/// GPU-backed multi-stop cover aurora + Focus edge dot-matrix vignette rendered purely with `CALayer`.
/// Avoids SwiftUI live `.blur` re-rasterization churn while matching Yoin's ambient room palette.
final class UIKitAuroraBackdropView: UIView {
    private let baseLayer = CAGradientLayer()
    private let upperBloomLayer = CAGradientLayer()
    private let lowerBloomLayer = CAGradientLayer()
    private let focusDotsLayer = CALayer()
    private let focusDotsMask = CAGradientLayer()

    private var currentDotDark = true

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        clipsToBounds = true

        baseLayer.type = .axial
        baseLayer.startPoint = CGPoint(x: 0.2, y: 0.0)
        baseLayer.endPoint = CGPoint(x: 0.8, y: 1.0)
        layer.addSublayer(baseLayer)

        upperBloomLayer.type = .radial
        upperBloomLayer.startPoint = CGPoint(x: 0.22, y: 0.16)
        upperBloomLayer.endPoint = CGPoint(x: 0.95, y: 0.82)
        layer.addSublayer(upperBloomLayer)

        lowerBloomLayer.type = .radial
        lowerBloomLayer.startPoint = CGPoint(x: 0.82, y: 0.86)
        lowerBloomLayer.endPoint = CGPoint(x: 0.05, y: 0.15)
        layer.addSublayer(lowerBloomLayer)

        // Focus edge dot-matrix vignette (6 pt spacing, transparent center → crisp edge dots).
        focusDotsLayer.opacity = 0
        focusDotsMask.type = .radial
        focusDotsMask.startPoint = CGPoint(x: 0.5, y: 0.5)
        focusDotsMask.endPoint = CGPoint(x: 1.05, y: 1.05)
        focusDotsMask.colors = [
            UIColor.clear.cgColor,
            UIColor.clear.cgColor,
            UIColor.white.withAlphaComponent(0.65).cgColor,
            UIColor.white.cgColor,
        ]
        focusDotsMask.locations = [0.0, 0.52, 0.82, 1.0]
        focusDotsLayer.mask = focusDotsMask
        layer.addSublayer(focusDotsLayer)
        rebuildDotPattern(dark: true)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        baseLayer.frame = bounds
        upperBloomLayer.frame = bounds
        lowerBloomLayer.frame = bounds
        focusDotsLayer.frame = bounds
        focusDotsMask.frame = bounds
        CATransaction.commit()
    }

    func apply(scheme: CoverScheme, dark: Bool, focus: Bool, animated: Bool) {
        if currentDotDark != dark {
            currentDotDark = dark
            rebuildDotPattern(dark: dark)
        }

        let topColor = UIColor(scheme.surfaceContainerHigh)
        let midColor = UIColor(scheme.surfaceContainer)
        let bottomColor = UIColor(scheme.surface)
        let bloom1 = UIColor(scheme.primaryContainer).withAlphaComponent(dark ? (focus ? 0.42 : 0.28) : (focus ? 0.52 : 0.34))
        let bloom2 = UIColor(scheme.tertiaryContainer).withAlphaComponent(dark ? (focus ? 0.36 : 0.22) : (focus ? 0.44 : 0.28))

        CATransaction.begin()
        CATransaction.setAnimationDuration(animated ? 0.38 : 0.0)
        CATransaction.setDisableActions(!animated)
        baseLayer.colors = [topColor.cgColor, midColor.cgColor, bottomColor.cgColor]
        baseLayer.locations = [0.0, 0.46, 1.0]

        upperBloomLayer.colors = [bloom1.cgColor, bloom1.withAlphaComponent(0).cgColor]
        upperBloomLayer.locations = [0.0, 1.0]

        lowerBloomLayer.colors = [bloom2.cgColor, bloom2.withAlphaComponent(0).cgColor]
        lowerBloomLayer.locations = [0.0, 1.0]

        focusDotsLayer.opacity = focus ? 1.0 : 0.0
        CATransaction.commit()
    }

    private func rebuildDotPattern(dark: Bool) {
        let tileSide: CGFloat = 6
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: tileSide, height: tileSide))
        let tile = renderer.image { ctx in
            let color = dark
                ? UIColor.white.withAlphaComponent(0.10)
                : UIColor.black.withAlphaComponent(0.06)
            color.setFill()
            ctx.cgContext.fillEllipse(in: CGRect(x: 2.25, y: 2.25, width: 1.5, height: 1.5))
        }
        focusDotsLayer.backgroundColor = UIColor(patternImage: tile).cgColor
    }
}
