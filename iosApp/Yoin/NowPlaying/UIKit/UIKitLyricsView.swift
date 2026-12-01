import UIKit

/// Pure UIKit left-aligned editorial lyrics view with smooth interruptible active-line following,
/// tap-to-seek, and a dynamic top/bottom `CAGradientLayer` fade mask that automatically opens
/// downward when floating Focus controls fade out after 4s idle.
final class UIKitLyricsView: UIView, UIScrollViewDelegate {
    var onSelectLine: ((Int) -> Void)?
    var onUserInteraction: (() -> Void)?

    let scrollView = UIScrollView()
    private let stackContainer = UIView()
    private let emptyLabel = UILabel()
    private let maskLayer = CAGradientLayer()

    private var lineLabels: [UILabel] = []
    private var lines: [String] = []
    private var activeIndex: Int = -1
    private var fontSize: CGFloat = 18
    private var cjkScript: YoinCJKScript = .appDefault

    private var activeColor: UIColor = .white
    private var dimColor: UIColor = UIColor.white.withAlphaComponent(0.45)

    /// Extra bottom clearance inside the fade mask when floating Focus controls sit over the lower strip.
    private var bottomControlClearance: CGFloat = 0
    private var userScrolledUntil: CFTimeInterval = 0
    private var scrollAnimator: UIViewPropertyAnimator?

    var isAtTop: Bool {
        scrollView.contentOffset.y <= -scrollView.adjustedContentInset.top + 2
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        clipsToBounds = true

        scrollView.delegate = self
        scrollView.showsVerticalScrollIndicator = false
        scrollView.alwaysBounceVertical = true
        scrollView.backgroundColor = .clear
        addSubview(scrollView)

        stackContainer.backgroundColor = .clear
        scrollView.addSubview(stackContainer)

        emptyLabel.numberOfLines = 0
        emptyLabel.textAlignment = .left
        emptyLabel.isHidden = true
        addSubview(emptyLabel)

        maskLayer.startPoint = CGPoint(x: 0.5, y: 0.0)
        maskLayer.endPoint = CGPoint(x: 0.5, y: 1.0)
        maskLayer.colors = [
            UIColor.clear.cgColor,
            UIColor.black.cgColor,
            UIColor.black.cgColor,
            UIColor.clear.cgColor,
        ]
        layer.mask = maskLayer
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    func applyColors(active: UIColor, dim: UIColor) {
        activeColor = active
        dimColor = dim
        emptyLabel.textColor = dim
        restyleLabels(animated: false)
    }

    func setLines(_ newLines: [String], emptyMessage: String?) {
        if lines != newLines {
            lines = newLines
            cjkScript = YoinCJKScript.detect(forLines: newLines)
            rebuildLabels()
            activeIndex = -1
            scrollView.contentOffset = .zero
            setNeedsLayout()
        }
        let showEmpty = newLines.isEmpty
        emptyLabel.isHidden = !showEmpty
        emptyLabel.text = emptyMessage
        emptyLabel.font = YoinFont.uiFont(size: max(15, fontSize * 0.85), .init(weight: 500), script: cjkScript)
        scrollView.isHidden = showEmpty
    }

    func setTypography(fontSize: CGFloat, bottomControlClearance: CGFloat, animated: Bool) {
        let sizeChanged = abs(self.fontSize - fontSize) > 0.5
        let clearanceChanged = abs(self.bottomControlClearance - bottomControlClearance) > 0.5
        self.fontSize = fontSize
        self.bottomControlClearance = bottomControlClearance

        if sizeChanged {
            restyleLabels(animated: false)
            setNeedsLayout()
            layoutIfNeeded()
            scrollToActiveLine(animated: animated)
        }
        if clearanceChanged {
            updateFadeMask(animated: animated)
        }
    }

    func setActiveIndex(_ index: Int, animated: Bool) {
        guard index != activeIndex else { return }
        activeIndex = index
        restyleLabels(animated: animated)
        if CACurrentMediaTime() >= userScrolledUntil {
            scrollToActiveLine(animated: animated)
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        scrollView.frame = bounds
        emptyLabel.frame = CGRect(x: 0, y: 12, width: bounds.width, height: 60)
        layoutLineLabels()
        updateFadeMask(animated: false)
    }

    private func rebuildLabels() {
        lineLabels.forEach { $0.removeFromSuperview() }
        lineLabels = lines.enumerated().map { idx, text in
            let label = UILabel()
            label.numberOfLines = 0
            label.textAlignment = .left
            label.text = text
            label.tag = idx
            label.isUserInteractionEnabled = true
            let tap = UITapGestureRecognizer(target: self, action: #selector(handleLineTap(_:)))
            label.addGestureRecognizer(tap)
            stackContainer.addSubview(label)
            return label
        }
        restyleLabels(animated: false)
    }

    private func restyleLabels(animated: Bool) {
        let activeFont = YoinFont.uiFont(size: fontSize, .init(weight: 680), script: cjkScript)
        let normalFont = YoinFont.uiFont(size: fontSize, .init(weight: 500), script: cjkScript)

        let apply = { [self] in
            for (idx, label) in lineLabels.enumerated() {
                let isActive = idx == activeIndex
                let dist = activeIndex >= 0 ? abs(idx - activeIndex) : 1
                label.font = (isActive || (activeIndex < 0 && idx == 0)) ? activeFont : normalFont
                if activeIndex < 0 {
                    label.textColor = (idx == 0) ? activeColor : dimColor
                    label.alpha = (idx == 0) ? 0.94 : 0.72
                } else if isActive {
                    label.textColor = activeColor
                    label.alpha = 1.0
                } else if dist == 1 {
                    label.textColor = dimColor
                    label.alpha = 0.85
                } else if dist == 2 {
                    label.textColor = dimColor
                    label.alpha = 0.58
                } else {
                    label.textColor = dimColor
                    label.alpha = 0.36
                }
            }
        }
        if animated {
            UIView.animate(withDuration: 0.28, delay: 0, options: [.beginFromCurrentState, .allowUserInteraction], animations: apply)
        } else {
            apply()
        }
    }

    private func layoutLineLabels() {
        let w = bounds.width
        guard w > 10 else { return }
        let topPad = max(24, bounds.height * 0.14)
        let bottomPad = max(64, bounds.height * 0.42)
        let lineSpacing = max(10, fontSize * 0.56)
        var y = topPad
        for label in lineLabels {
            let size = label.sizeThatFits(CGSize(width: w, height: .greatestFiniteMagnitude))
            label.frame = CGRect(x: 0, y: y, width: w, height: ceil(size.height))
            y += ceil(size.height) + lineSpacing
        }
        let totalH = max(bounds.height, y + bottomPad)
        stackContainer.frame = CGRect(x: 0, y: 0, width: w, height: totalH)
        scrollView.contentSize = CGSize(width: w, height: totalH)
    }

    private func scrollToActiveLine(animated: Bool) {
        guard activeIndex >= 0, activeIndex < lineLabels.count else { return }
        let targetLabel = lineLabels[activeIndex]
        let anchorY = bounds.height * 0.36
        let maxOffset = max(0, scrollView.contentSize.height - bounds.height)
        let desired = min(max(0, targetLabel.frame.midY - anchorY), maxOffset)
        scrollAnimator?.stopAnimation(true)
        if animated {
            let anim = UIViewPropertyAnimator(
                duration: 0.48,
                timingParameters: UISpringTimingParameters(dampingRatio: 0.88, initialVelocity: .zero)
            )
            anim.addAnimations {
                self.scrollView.contentOffset = CGPoint(x: 0, y: desired)
            }
            anim.startAnimation()
            scrollAnimator = anim
        } else {
            scrollView.contentOffset = CGPoint(x: 0, y: desired)
        }
    }

    private func updateFadeMask(animated: Bool) {
        let h = max(bounds.height, 1)
        let topFrac = min(0.14, 24 / h)
        // Reserve full clearance above woken Focus controls so lyrics never bleed behind buttons.
        let bottomReserved = min(max(28, h - 44), max(28, bottomControlClearance))
        let fadeEnd = max(topFrac + 0.08, 1.0 - (bottomReserved / h))
        let fadeStart = max(topFrac + 0.04, fadeEnd - min(0.16, 40 / h))

        CATransaction.begin()
        CATransaction.setDisableActions(!animated)
        CATransaction.setAnimationDuration(animated ? 0.32 : 0)
        maskLayer.frame = bounds
        maskLayer.locations = [
            0.0,
            NSNumber(value: Double(topFrac)),
            NSNumber(value: Double(fadeStart)),
            NSNumber(value: Double(fadeEnd)),
        ]
        CATransaction.commit()
    }

    @objc private func handleLineTap(_ g: UITapGestureRecognizer) {
        guard let label = g.view else { return }
        onUserInteraction?()
        onSelectLine?(label.tag)
    }

    // MARK: - UIScrollViewDelegate

    func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
        scrollAnimator?.stopAnimation(true)
        userScrolledUntil = CACurrentMediaTime() + 3.0
        onUserInteraction?()
    }

    func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
        userScrolledUntil = CACurrentMediaTime() + 3.0
    }
}
