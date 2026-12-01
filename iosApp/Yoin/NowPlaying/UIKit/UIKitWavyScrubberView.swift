import UIKit

/// 120 Hz `CADisplayLink`-driven wavy progress scrubber backed directly by `CAShapeLayer`.
/// Zero SwiftUI body ticks: updates the GPU path directly at ProMotion refresh rates, collapses smoothly
/// to a calm flat line when paused, and tracks finger scrubbing 1:1 via `UIPanGestureRecognizer`.
final class UIKitWavyScrubberView: UIView, UIGestureRecognizerDelegate {
    var onSeek: ((Double) -> Void)?
    var onScrubStateChange: ((Bool) -> Void)?

    private let playedLayer = CAShapeLayer()
    private let remainingLayer = CAShapeLayer()
    private let thumbLayer = CALayer()
    private let elapsedLabel = UILabel()
    private let remainingLabel = UILabel()

    nonisolated(unsafe) private var displayLink: CADisplayLink?
    private var phase: CGFloat = 0
    private var currentAmplitude: CGFloat = 3.2
    private var targetAmplitude: CGFloat = 3.2
    private var lastTimestamp: CFTimeInterval = 0

    private var positionSec: Double = 0
    private var durationSec: Double = 1
    private var isPlaying = false
    private(set) var isScrubbing = false
    private var scrubFraction: CGFloat = 0

    private let impact = UIImpactFeedbackGenerator(style: .light)
    private lazy var panGesture: UIPanGestureRecognizer = {
        let g = UIPanGestureRecognizer(target: self, action: #selector(handlePan(_:)))
        g.delegate = self
        g.maximumNumberOfTouches = 1
        return g
    }()
    private lazy var tapGesture: UITapGestureRecognizer = {
        let g = UITapGestureRecognizer(target: self, action: #selector(handleTap(_:)))
        return g
    }()

    var showsTimeLabels = true {
        didSet {
            elapsedLabel.isHidden = !showsTimeLabels
            remainingLabel.isHidden = !showsTimeLabels
            setNeedsLayout()
        }
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear

        playedLayer.fillColor = UIColor.clear.cgColor
        playedLayer.lineWidth = 4.0
        playedLayer.lineCap = .round
        playedLayer.lineJoin = .round
        layer.addSublayer(playedLayer)

        remainingLayer.fillColor = UIColor.clear.cgColor
        remainingLayer.lineWidth = 4.0
        remainingLayer.lineCap = .round
        layer.addSublayer(remainingLayer)

        thumbLayer.cornerRadius = 2.0
        layer.addSublayer(thumbLayer)

        let monoFont = UIFont.monospacedDigitSystemFont(ofSize: 12, weight: .medium)
        elapsedLabel.font = monoFont
        elapsedLabel.textAlignment = .left
        elapsedLabel.text = "0:00"
        addSubview(elapsedLabel)

        remainingLabel.font = monoFont
        remainingLabel.textAlignment = .right
        remainingLabel.text = "-0:00"
        addSubview(remainingLabel)

        addGestureRecognizer(panGesture)
        addGestureRecognizer(tapGesture)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    deinit {
        displayLink?.invalidate()
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window != nil {
            startDisplayLinkIfNeeded()
        } else {
            stopDisplayLink()
        }
    }

    func applyColors(played: UIColor, track: UIColor, label: UIColor) {
        playedLayer.strokeColor = played.cgColor
        thumbLayer.backgroundColor = played.cgColor
        remainingLayer.strokeColor = track.cgColor
        elapsedLabel.textColor = label.withAlphaComponent(0.75)
        remainingLabel.textColor = label.withAlphaComponent(0.75)
    }

    func update(positionSec: Double, durationSec: Double, isPlaying: Bool) {
        let safeDur = durationSec.isFinite ? max(durationSec, 1) : 1
        let safePos = positionSec.isFinite ? min(max(positionSec, 0), safeDur) : 0
        self.durationSec = safeDur
        if !isScrubbing {
            self.positionSec = safePos
            updateLabels(for: self.positionSec)
        }
        self.isPlaying = isPlaying
        targetAmplitude = isPlaying ? 3.2 : 0.0
        if window != nil {
            startDisplayLinkIfNeeded()
            redrawWave()
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let labelTop = trackCenterY + 11
        elapsedLabel.frame = CGRect(x: 0, y: labelTop, width: 64, height: 16)
        remainingLabel.frame = CGRect(x: max(0, bounds.width - 64), y: labelTop, width: 64, height: 16)
        redrawWave()
    }

    private var trackCenterY: CGFloat {
        showsTimeLabels ? 14 : bounds.midY
    }

    private var displayedFraction: CGFloat {
        if isScrubbing { return scrubFraction }
        return CGFloat(min(max(positionSec / max(durationSec, 1), 0), 1))
    }

    private func startDisplayLinkIfNeeded() {
        guard displayLink == nil else { return }
        let link = CADisplayLink(target: self, selector: #selector(tick(_:)))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        link.add(to: .main, forMode: .common)
        lastTimestamp = 0
        displayLink = link
    }

    private func stopDisplayLink() {
        displayLink?.invalidate()
        displayLink = nil
    }

    @objc private func tick(_ link: CADisplayLink) {
        let dt: CGFloat
        if lastTimestamp == 0 {
            dt = 1.0 / 120.0
        } else {
            dt = CGFloat(min(link.timestamp - lastTimestamp, 1.0 / 30.0))
        }
        lastTimestamp = link.timestamp

        let ampDelta = targetAmplitude - currentAmplitude
        if abs(ampDelta) > 0.02 {
            currentAmplitude += ampDelta * min(1, dt * 10)
        } else {
            currentAmplitude = targetAmplitude
        }

        if currentAmplitude > 0.02 {
            phase += dt * 4.6
            if phase > .pi * 200 { phase -= .pi * 200 }
            redrawWave()
        } else if !isPlaying && !isScrubbing {
            redrawWave()
            stopDisplayLink()
        }
    }

    private func redrawWave() {
        let w = bounds.width
        guard w > 12 else { return }
        let cy = trackCenterY
        let frac = displayedFraction
        let xStart: CGFloat = 2
        let xEnd = w - 2
        let playedX = xStart + (xEnd - xStart) * frac
        let thumbGap: CGFloat = 7
        let waveEnd = max(xStart, playedX - thumbGap)
        let remStart = min(xEnd, playedX + thumbGap)

        let playedPath = UIBezierPath()
        let wavelength: CGFloat = 26
        if waveEnd > xStart + 1 {
            let step: CGFloat = 2
            var x = xStart
            let y0 = cy + currentAmplitude * sin((x / wavelength) * .pi * 2 - phase)
            playedPath.move(to: CGPoint(x: x, y: y0))
            while x < waveEnd {
                x = min(x + step, waveEnd)
                let y = cy + currentAmplitude * sin((x / wavelength) * .pi * 2 - phase)
                playedPath.addLine(to: CGPoint(x: x, y: y))
            }
        }

        let remPath = UIBezierPath()
        if xEnd > remStart + 1 {
            remPath.move(to: CGPoint(x: remStart, y: cy))
            remPath.addLine(to: CGPoint(x: xEnd, y: cy))
        }

        CATransaction.begin()
        CATransaction.setDisableActions(true)
        playedLayer.path = playedPath.cgPath
        remainingLayer.path = remPath.cgPath
        let thumbH: CGFloat = isScrubbing ? 20 : 14
        thumbLayer.frame = CGRect(x: playedX - 2, y: cy - thumbH * 0.5, width: 4, height: thumbH)
        CATransaction.commit()
    }

    private func updateLabels(for sec: Double) {
        elapsedLabel.text = Self.formatTime(sec)
        let rem = max(0, durationSec - sec)
        remainingLabel.text = "-" + Self.formatTime(rem)
    }

    nonisolated static func formatTime(_ sec: Double) -> String {
        guard sec.isFinite, sec > 0 else { return "0:00" }
        let total = Int(sec.rounded(.down))
        let m = total / 60
        let s = total % 60
        return String(format: "%d:%02d", m, s)
    }

    // MARK: - Gestures

    @objc private func handlePan(_ g: UIPanGestureRecognizer) {
        let x = g.location(in: self).x
        let frac = min(max(x / max(bounds.width, 1), 0), 1)
        switch g.state {
        case .began:
            isScrubbing = true
            scrubFraction = frac
            impact.impactOccurred(intensity: 0.6)
            onScrubStateChange?(true)
            updateLabels(for: Double(frac) * durationSec)
            redrawWave()
        case .changed:
            scrubFraction = frac
            updateLabels(for: Double(frac) * durationSec)
            redrawWave()
        case .ended:
            isScrubbing = false
            let target = Double(frac) * durationSec
            positionSec = target
            updateLabels(for: target)
            redrawWave()
            onScrubStateChange?(false)
            onSeek?(target)
        case .cancelled, .failed:
            isScrubbing = false
            updateLabels(for: positionSec)
            redrawWave()
            onScrubStateChange?(false)
        default:
            break
        }
    }

    @objc private func handleTap(_ g: UITapGestureRecognizer) {
        let x = g.location(in: self).x
        let frac = min(max(x / max(bounds.width, 1), 0), 1)
        let target = Double(frac) * durationSec
        positionSec = target
        impact.impactOccurred(intensity: 0.5)
        updateLabels(for: target)
        redrawWave()
        onSeek?(target)
    }

    // Prioritize horizontal scrubbing over parent vertical dismiss pan.
    override func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        if gestureRecognizer === panGesture {
            let v = panGesture.velocity(in: self)
            return abs(v.x) >= abs(v.y) * 0.75
        }
        return true
    }
}
