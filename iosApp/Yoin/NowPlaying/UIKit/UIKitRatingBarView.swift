import UIKit

/// Native UIKit vertical rating capsule + Heart button.
/// Owns its vertical pan explicitly via `UIGestureRecognizerDelegate` so dragging a rating
/// tracks 1:1 with zero gesture arbitration delay and never triggers the parent dismiss pan.
final class UIKitRatingBarView: UIView, UIGestureRecognizerDelegate {
    var onDragRating: ((Double) -> Void)?
    var onCommitRating: (() -> Void)?
    var onClearRating: (() -> Void)?
    var onToggleHeart: (() -> Void)?

    private let trackView = UIView()
    private let fillView = UIView()
    private let scoreLabel = UILabel()
    private let heartButton = UIButton(type: .system)

    private var rating: Double?
    private var isDragging = false
    private var lastHapticHalfStep: Int = -1
    private var isFavorite = false
    private var heartKnown = true

    private let selectionFeedback = UISelectionFeedbackGenerator()
    private let impactFeedback = UIImpactFeedbackGenerator(style: .medium)

    private(set) lazy var panGesture: UIPanGestureRecognizer = {
        let g = UIPanGestureRecognizer(target: self, action: #selector(handlePan(_:)))
        g.delegate = self
        g.maximumNumberOfTouches = 1
        return g
    }()

    private lazy var tapGesture: UITapGestureRecognizer = {
        let g = UITapGestureRecognizer(target: self, action: #selector(handleTap(_:)))
        return g
    }()

    private lazy var longPressGesture: UILongPressGestureRecognizer = {
        let g = UILongPressGestureRecognizer(target: self, action: #selector(handleLongPress(_:)))
        g.minimumPressDuration = 0.65
        return g
    }()

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear

        trackView.clipsToBounds = true
        trackView.isUserInteractionEnabled = true
        addSubview(trackView)

        fillView.isUserInteractionEnabled = false
        trackView.addSubview(fillView)

        scoreLabel.textAlignment = .center
        scoreLabel.font = YoinFont.uiFont(size: 13, .init(weight: 700, round: 50))
        scoreLabel.adjustsFontSizeToFitWidth = true
        scoreLabel.minimumScaleFactor = 0.75
        trackView.addSubview(scoreLabel)

        trackView.addGestureRecognizer(panGesture)
        trackView.addGestureRecognizer(tapGesture)
        trackView.addGestureRecognizer(longPressGesture)

        heartButton.addTarget(self, action: #selector(heartTapped), for: .touchUpInside)
        heartButton.accessibilityLabel = String(localized: "Favorite")
        addSubview(heartButton)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    func applyColors(track: UIColor, fill: UIColor, onFill: UIColor, heart: UIColor, heartActive: UIColor) {
        trackView.backgroundColor = track
        fillView.backgroundColor = fill
        scoreLabel.textColor = onFill
        heartButton.tintColor = isFavorite ? heartActive : heart.withAlphaComponent(heartKnown ? 0.85 : 0.35)
    }

    func update(rating: Double?, isFavorite: Bool, heartKnown: Bool, isLibraryAction: Bool = false, animated: Bool) {
        if !isDragging {
            self.rating = rating
        }
        self.isFavorite = isFavorite
        self.heartKnown = heartKnown
        let symbolName: String = if isLibraryAction {
            isFavorite ? "check" : "add"
        } else {
            isFavorite ? "favorite_filled" : "favorite"
        }
        heartButton.setImage(UIImage.yoinSymbol(symbolName, size: 24), for: .normal)
        heartButton.isEnabled = heartKnown
        updateFill(animated: animated && !isDragging)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let w = bounds.width
        let heartSize: CGFloat = 36
        let gap: CGFloat = 10
        let trackH = max(44, bounds.height - heartSize - gap)
        trackView.frame = CGRect(x: 0, y: 0, width: w, height: trackH)
        trackView.layer.cornerRadius = w * 0.5
        trackView.layer.cornerCurve = .continuous

        heartButton.frame = CGRect(x: (w - heartSize) * 0.5, y: trackH + gap, width: heartSize, height: heartSize)
        updateFill(animated: false)
    }

    private func updateFill(animated: Bool) {
        let w = trackView.bounds.width
        let h = trackView.bounds.height
        guard w > 0, h > 0 else { return }

        let applyLayout = { [self] in
            if let value = self.rating {
                let frac = CGFloat(min(max(value / 10.0, 0), 1))
                let fillH = max(w * 0.72, h * frac)
                self.fillView.alpha = 1
                self.fillView.frame = CGRect(x: 0, y: h - fillH, width: w, height: fillH)
                self.fillView.layer.cornerRadius = w * 0.5
                self.fillView.layer.cornerCurve = .continuous
                self.scoreLabel.alpha = 1
                self.scoreLabel.text = String(format: "%.1f", value)
                self.scoreLabel.frame = CGRect(x: 2, y: max(6, h - fillH + 8), width: w - 4, height: 18)
            } else {
                self.fillView.alpha = 0
                self.fillView.frame = CGRect(x: 0, y: h, width: w, height: 0)
                self.scoreLabel.alpha = 0
                self.scoreLabel.text = nil
            }
        }

        if animated {
            let anim = UIViewPropertyAnimator(
                duration: 0.28,
                timingParameters: UISpringTimingParameters(dampingRatio: 0.86, initialVelocity: .zero)
            )
            anim.addAnimations(applyLayout)
            anim.startAnimation()
        } else {
            applyLayout()
        }
    }

    private func ratingForLocationY(_ y: CGFloat) -> Double {
        let h = max(trackView.bounds.height, 1)
        let frac = 1.0 - min(max(Double(y / h), 0.0), 1.0)
        return (frac * 100.0).rounded() / 10.0 // 0.1 precision matching Yoin 0.0...10.0
    }

    @objc private func handlePan(_ g: UIPanGestureRecognizer) {
        let y = g.location(in: trackView).y
        let value = ratingForLocationY(y)
        switch g.state {
        case .began:
            isDragging = true
            selectionFeedback.prepare()
            rating = value
            lastHapticHalfStep = Int((value * 2).rounded())
            updateFill(animated: false)
            onDragRating?(value)
            UIView.animate(withDuration: 0.15) { self.trackView.transform = CGAffineTransform(scaleX: 1.06, y: 1.01) }
        case .changed:
            rating = value
            let halfStep = Int((value * 2).rounded())
            if halfStep != lastHapticHalfStep {
                lastHapticHalfStep = halfStep
                selectionFeedback.selectionChanged()
            }
            updateFill(animated: false)
            onDragRating?(value)
        case .ended:
            isDragging = false
            rating = value
            updateFill(animated: false)
            onDragRating?(value)
            onCommitRating?()
            UIView.animate(withDuration: 0.2) { self.trackView.transform = .identity }
        case .cancelled, .failed:
            isDragging = false
            UIView.animate(withDuration: 0.2) { self.trackView.transform = .identity }
        default:
            break
        }
    }

    @objc private func handleTap(_ g: UITapGestureRecognizer) {
        let value = ratingForLocationY(g.location(in: trackView).y)
        rating = value
        selectionFeedback.selectionChanged()
        updateFill(animated: true)
        onDragRating?(value)
        onCommitRating?()
    }

    @objc private func handleLongPress(_ g: UILongPressGestureRecognizer) {
        guard g.state == .began, rating != nil else { return }
        impactFeedback.impactOccurred()
        rating = nil
        updateFill(animated: true)
        onClearRating?()
    }

    @objc private func heartTapped() {
        impactFeedback.impactOccurred(intensity: 0.65)
        UIView.animate(withDuration: 0.12, animations: {
            self.heartButton.transform = CGAffineTransform(scaleX: 1.22, y: 1.22)
        }) { _ in
            UIView.animate(withDuration: 0.22, delay: 0, usingSpringWithDamping: 0.6, initialSpringVelocity: 0.5, options: []) {
                self.heartButton.transform = .identity
            }
        }
        onToggleHeart?()
    }

    override func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        if gestureRecognizer === panGesture {
            let v = panGesture.velocity(in: trackView)
            return abs(v.y) >= abs(v.x) * 0.7
        }
        return true
    }
}
