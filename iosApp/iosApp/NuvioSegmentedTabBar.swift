import SwiftUI
import Combine
import UIKit
import MetalKit
import QuartzCore
import ComposeApp

private let voiceSearchWaveformMaximumSampleCount = 96

/// Derive smoothing time from actual display-link timestamps, not a fixed 30/60 Hz assumption.
/// The bounded delta prevents a long app suspension from causing a large visual jump on resume.
func voiceSearchWaveformFrameDelta(
    previousTimestamp: CFTimeInterval,
    timestamp: CFTimeInterval,
    initialFramesPerSecond: CGFloat
) -> CGFloat {
    guard timestamp.isFinite else { return 0 }
    guard previousTimestamp.isFinite, previousTimestamp > 0 else {
        return 1 / max(1, initialFramesPerSecond)
    }
    let elapsed = CGFloat(timestamp - previousTimestamp)
    guard elapsed.isFinite else { return 0 }
    return min(1.0 / 15.0, max(0, elapsed))
}


/** Keep the native Metal ribbon centred in the tab-bar capsule and cap it at 30 points. */
func voiceSearchWaveformCanvasHeight(surfaceHeight: CGFloat) -> CGFloat {
    let safeHeight = surfaceHeight.isFinite ? max(0, surfaceHeight) : 62
    return min(30, max(22, safeHeight * 0.5))
}

@available(iOS 26.0, *)
struct NuvioSegmentedTabBarItem {
    let title: String
    let baseImage: UIImage
    let accentImage: UIImage
    let tintsBaseImage: Bool
    let tintsAccentImage: Bool
}

@available(iOS 26.0, *)
struct NuvioSegmentedTabBar: UIViewRepresentable {
    static let barHeight: CGFloat = 62
    static let compactBarHeight: CGFloat = 44

    static func height(compact: Bool) -> CGFloat {
        compact ? compactBarHeight : barHeight
    }

    let items: [NuvioSegmentedTabBarItem]
    let contentKey: String
    let selectedIndex: Int
    let isExpanded: Bool
    let isCompact: Bool
    let accentColor: UIColor
    let indicatorColor: UIColor
    let hapticsEnabled: () -> Bool
    let onSelect: (Int) -> Void
    let onReselect: (Int) -> Void
    let onLongPress: (Int) -> Void
    let onCollapsedTap: () -> Void
    let voiceSearchActive: Bool
    let voiceSearchLevelPublisher: AnyPublisher<CGFloat, Never>

    func makeUIView(context: Context) -> NuvioSegmentedTabBarView {
        let view = NuvioSegmentedTabBarView()
        apply(to: view)
        return view
    }

    func updateUIView(_ view: NuvioSegmentedTabBarView, context: Context) {
        apply(to: view)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: NuvioSegmentedTabBarView, context: Context) -> CGSize? {
        CGSize(width: proposal.width ?? 360, height: Self.height(compact: isCompact))
    }

    private func apply(to view: NuvioSegmentedTabBarView) {
        let control = view.segmentedControl
        control.hapticsEnabled = hapticsEnabled
        control.onSelect = onSelect
        control.onReselect = onReselect
        control.onLongPress = onLongPress
        control.activeTintColor = accentColor
        control.indicatorColor = indicatorColor
        view.setCompact(isCompact)
        if view.appliedContentKey != contentKey {
            view.appliedContentKey = contentKey
            control.setItems(items, horizontal: isCompact)
        }
        if !control.isTrackingTouch, control.selectedSegmentIndex != selectedIndex {
            control.selectedSegmentIndex = selectedIndex
        }
        view.onCollapsedTap = onCollapsedTap
        view.onCollapsedLongPress = { onLongPress(selectedIndex) }
        if items.indices.contains(selectedIndex) {
            let item = items[selectedIndex]
            view.setCollapsedIcon(item.accentImage, tinted: item.tintsAccentImage, tint: accentColor)
        }
        view.setExpanded(isExpanded)
        view.bindVoiceSearchAudioLevel(voiceSearchLevelPublisher)
        view.setVoiceSearch(active: voiceSearchActive, tint: accentColor)
    }
}

 
@available(iOS 26.0, *)
final class NuvioVoiceSearchWaveformView: UIView {
    private static let strandCount = 4
    private static let minimumSampleCount = 32
    private static let maximumSampleCount = voiceSearchWaveformMaximumSampleCount
    private static let particleCount = 137
    private static let particleRadii: [CGFloat] = [0.58, 0.74, 0.90, 1.06]
    private static let depthBucketCount = 8

    private static let strandPalette: [UIColor] = [
        UIColor(red: 0.30, green: 0.72, blue: 1.00, alpha: 1),
        UIColor(red: 101.0 / 255.0, green: 223.0 / 255.0, blue: 1.00, alpha: 1),
        UIColor(red: 154.0 / 255.0, green: 137.0 / 255.0, blue: 1.00, alpha: 1),
        UIColor(red: 240.0 / 255.0, green: 160.0 / 255.0, blue: 220.0 / 255.0, alpha: 1)
    ]
    private static let particleXPositions: [CGFloat] = (0..<137).map {
        (CGFloat(($0 * 17) % 137) + 0.5) / 137
    }
    private static let particleStrands: [Int] = (0..<137).map { $0 % Self.strandCount }
    private static let particleRows: [CGFloat] = (0..<137).map {
        CGFloat(($0 % 7) - 3)
    }
    private static let particleEnvelopes: [CGFloat] = (0..<137).map {
        let position = (CGFloat(($0 * 17) % 137) + 0.5) / 137
        let centered = (position - 0.5) / 0.37
        return exp(-(centered * centered)) * max(0, sin(.pi * position))
    }

    private var isVoiceSearchActive = false
    private var isExpanded = true
    private var targetAudioLevel: CGFloat = 0
    private var displayedAudioLevel: CGFloat = 0
    private var animationPhase: CGFloat = 0
    private var lastFrameTimestamp: CFTimeInterval = 0
    private var displayLink: CADisplayLink?
    private var metalSurface: MTKView?
    private var metalRenderer: NuvioVoiceSearchMetalRenderer?
    private let statusLabel = UILabel()

    // Reusable paths are split into eight local depth layers per strand.
    private let depthSurfaces = (0..<(Self.strandCount * Self.depthBucketCount)).map { _ in UIBezierPath() }
    private let depthUpperEdges = (0..<(Self.strandCount * Self.depthBucketCount)).map { _ in UIBezierPath() }
    private let depthLowerEdges = (0..<(Self.strandCount * Self.depthBucketCount)).map { _ in UIBezierPath() }
    private var ribbonCenters = Array(
        repeating: [CGFloat](repeating: 0, count: voiceSearchWaveformMaximumSampleCount + 1),
        count: Self.strandCount
    )
    private var ribbonProjectedCenters = Array(
        repeating: [CGFloat](repeating: 0, count: voiceSearchWaveformMaximumSampleCount + 1),
        count: Self.strandCount
    )
    private var ribbonHalfWidths = Array(
        repeating: [CGFloat](repeating: 0, count: voiceSearchWaveformMaximumSampleCount + 1),
        count: Self.strandCount
    )
    private var ribbonUpperPoints = Array(
        repeating: [CGPoint](repeating: .zero, count: voiceSearchWaveformMaximumSampleCount + 1),
        count: Self.strandCount
    )
    private var ribbonLowerPoints = Array(
        repeating: [CGPoint](repeating: .zero, count: voiceSearchWaveformMaximumSampleCount + 1),
        count: Self.strandCount
    )
    private var ribbonEnvelopeSamples = [CGFloat](repeating: 0, count: voiceSearchWaveformMaximumSampleCount + 1)
    private var ribbonGradients: [CGGradient] = []
    private var glassGlowGradients: [CGGradient] = []
    private var particlePalette: [UIColor] = []

    var waveformTintColor: UIColor = .label {
        didSet {
            if !oldValue.isEqual(waveformTintColor) {
                rebuildRibbonGradients()
                metalRenderer?.setTintColor(waveformTintColor)
                setNeedsDisplay()
            }
        }
    }

    var audioLevel: CGFloat = 0 {
        didSet {
            targetAudioLevel = min(1, max(0, audioLevel))
            metalRenderer?.setAudioLevel(targetAudioLevel)
            if displayLink == nil || UIAccessibility.isReduceMotionEnabled {
                displayedAudioLevel = targetAudioLevel
                metalSurface?.setNeedsDisplay()
                setNeedsDisplay()
            }
        }
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        contentMode = .redraw
        isAccessibilityElement = true
        accessibilityLabel = "Voice search active. Say a movie or TV show title."
        accessibilityHint = "Tap the navigation bar or choose Cancel voice search to stop listening."
        depthSurfaces.forEach { $0.lineJoinStyle = .round }
        depthUpperEdges.forEach { $0.lineCapStyle = .round }
        depthLowerEdges.forEach { $0.lineCapStyle = .round }
        rebuildRibbonGradients()
        statusLabel.font = .systemFont(ofSize: 10, weight: .semibold)
        statusLabel.textAlignment = .center
        statusLabel.textColor = .white
        statusLabel.numberOfLines = 1
        statusLabel.lineBreakMode = .byTruncatingTail
        statusLabel.layer.shadowColor = UIColor.black.cgColor
        statusLabel.layer.shadowOpacity = 0.72
        statusLabel.layer.shadowRadius = 2
        statusLabel.layer.shadowOffset = .zero
        statusLabel.isHidden = true
        addSubview(statusLabel)
        statusLabel.translatesAutoresizingMaskIntoConstraints = false
        NSLayoutConstraint.activate([
            statusLabel.leadingAnchor.constraint(greaterThanOrEqualTo: leadingAnchor, constant: 8),
            statusLabel.trailingAnchor.constraint(lessThanOrEqualTo: trailingAnchor, constant: -8),
            statusLabel.centerXAnchor.constraint(equalTo: centerXAnchor),
            statusLabel.topAnchor.constraint(equalTo: topAnchor, constant: 1),
            statusLabel.heightAnchor.constraint(equalToConstant: 13)
        ])
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(reduceMotionPreferenceDidChange),
            name: UIAccessibility.reduceMotionStatusDidChangeNotification,
            object: nil
        )
        installMetalRendererIfAvailable()
    }

    deinit {
        displayLink?.invalidate()
        metalSurface?.delegate = nil
        NotificationCenter.default.removeObserver(self)
    }

    private func installMetalRendererIfAvailable() {
        guard let device = MTLCreateSystemDefaultDevice(),
              let renderer = NuvioVoiceSearchMetalRenderer(
                device: device,
                pixelFormat: .bgra8Unorm
              ) else {
            return
        }

        let surface = MTKView(frame: .zero, device: device)
        surface.translatesAutoresizingMaskIntoConstraints = false
        surface.isOpaque = false
        surface.backgroundColor = .clear
        surface.layer.isOpaque = false
        surface.clearColor = MTLClearColor(red: 0, green: 0, blue: 0, alpha: 0)
        surface.colorPixelFormat = .bgra8Unorm
        surface.depthStencilPixelFormat = .invalid
        surface.framebufferOnly = true
        surface.enableSetNeedsDisplay = true
        surface.isPaused = true
        surface.preferredFramesPerSecond = 60
        surface.delegate = renderer

        renderer.setTintColor(waveformTintColor)
        renderer.setAudioLevel(targetAudioLevel)
        renderer.setReduceMotionEnabled(UIAccessibility.isReduceMotionEnabled)

        insertSubview(surface, belowSubview: statusLabel)
        NSLayoutConstraint.activate([
            surface.leadingAnchor.constraint(equalTo: leadingAnchor),
            surface.trailingAnchor.constraint(equalTo: trailingAnchor),
            surface.topAnchor.constraint(equalTo: topAnchor),
            surface.bottomAnchor.constraint(equalTo: bottomAnchor)
        ])
        metalRenderer = renderer
        metalSurface = surface
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        updateAnimationState()
    }

    override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
        super.traitCollectionDidChange(previousTraitCollection)
        rebuildRibbonGradients()
        metalRenderer?.setTintColor(waveformTintColor)
        setNeedsDisplay()
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func setFeedback(_ message: String) {
        statusLabel.text = message
        statusLabel.isHidden = message.isEmpty
        if !message.isEmpty {
            UIAccessibility.post(notification: .announcement, argument: message)
        }
    }

    func setExpanded(_ expanded: Bool) {
        guard expanded != isExpanded else { return }
        isExpanded = expanded
        updatePreferredFrameRate()
        setNeedsDisplay()
    }

    func setAnimationActive(_ active: Bool) {
        guard active != isVoiceSearchActive else { return }
        isVoiceSearchActive = active

        if !active {
            targetAudioLevel = 0
            displayedAudioLevel = 0
            animationPhase = 0
            metalRenderer?.setAudioLevel(0)
            metalRenderer?.resetAnimation()
        }
        updateAnimationState()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        updatePreferredFrameRate()
    }

    private func updatePreferredFrameRate() {
        let preferredRate = isExpanded ? 60 : 30
        metalSurface?.preferredFramesPerSecond = preferredRate
        guard let displayLink else { return }
        // Best-effort preference: Core Animation may choose a lower rate for device/power state.
        displayLink.preferredFrameRateRange = CAFrameRateRange(
            minimum: 30,
            maximum: 60,
            preferred: Float(preferredRate)
        )
    }

    private func updateAnimationState() {
        if let metalSurface {
            let shouldAnimate = isVoiceSearchActive && window != nil &&
                !UIAccessibility.isReduceMotionEnabled
            metalRenderer?.setReduceMotionEnabled(UIAccessibility.isReduceMotionEnabled)
            metalSurface.preferredFramesPerSecond = isExpanded ? 60 : 30
            metalSurface.enableSetNeedsDisplay = !shouldAnimate
            metalSurface.isPaused = !shouldAnimate
            if !shouldAnimate {
                metalSurface.setNeedsDisplay()
            }
            displayLink?.invalidate()
            displayLink = nil
            lastFrameTimestamp = 0
            return
        }

        guard isVoiceSearchActive, window != nil, !UIAccessibility.isReduceMotionEnabled else {
            displayLink?.invalidate()
            displayLink = nil
            lastFrameTimestamp = 0
            animationPhase = 0
            displayedAudioLevel = targetAudioLevel
            setNeedsDisplay()
            return
        }

        guard displayLink == nil else { return }
        let link = CADisplayLink(target: self, selector: #selector(advanceWaveform(_:)))
        link.add(to: .main, forMode: .common)
        displayLink = link
        updatePreferredFrameRate()
    }

    @objc private func reduceMotionPreferenceDidChange() {
        updateAnimationState()
    }

    @objc private func advanceWaveform(_ link: CADisplayLink) {
        guard !UIAccessibility.isReduceMotionEnabled else {
            updateAnimationState()
            return
        }

        let delta = voiceSearchWaveformFrameDelta(
            previousTimestamp: lastFrameTimestamp,
            timestamp: link.timestamp,
            initialFramesPerSecond: CGFloat(isExpanded ? 60 : 30)
        )
        lastFrameTimestamp = link.timestamp

        // A responsive rise plus slower decay bridges short pauses between spoken words.
        let timeConstant: CGFloat = targetAudioLevel > displayedAudioLevel ? 0.050 : 0.185
        let blend = 1 - exp(-delta / timeConstant)
        displayedAudioLevel += (targetAudioLevel - displayedAudioLevel) * blend
        animationPhase = (animationPhase + delta * (2 * .pi / 4.8)).truncatingRemainder(dividingBy: 2 * .pi)
        setNeedsDisplay()
    }

    private func rebuildRibbonGradients() {
        let colors = [waveformTintColor] + Array(Self.strandPalette.dropFirst())
        let colorSpace = CGColorSpaceCreateDeviceRGB()
        particlePalette = colors + [UIColor(red: 1.00, green: 198.0 / 255.0, blue: 108.0 / 255.0, alpha: 1)]
        ribbonGradients = colors.compactMap { tint in
            let gradientColors = [
                UIColor.white.withAlphaComponent(0.48).cgColor,
                tint.withAlphaComponent(0.44).cgColor,
                tint.withAlphaComponent(0.22).cgColor,
                UIColor(red: 2.0 / 255.0, green: 9.0 / 255.0, blue: 29.0 / 255.0, alpha: 0.76).cgColor
            ] as CFArray
            return CGGradient(
                colorsSpace: colorSpace,
                colors: gradientColors,
                locations: [0, 0.28, 0.63, 1]
            )
        }
        glassGlowGradients = colors.compactMap { tint in
            let glowColors = [
                UIColor.white.withAlphaComponent(0.18).cgColor,
                tint.withAlphaComponent(0.15).cgColor,
                tint.withAlphaComponent(0.045).cgColor,
                UIColor.clear.cgColor
            ] as CFArray
            return CGGradient(
                colorsSpace: colorSpace,
                colors: glowColors,
                locations: [0, 0.24, 0.62, 1]
            )
        }
    }

    private func packetCenter(_ packet: Int, phase: CGFloat) -> CGFloat {
        let shifted = phase / (2 * .pi) + 1.0 / 6.0 + CGFloat(packet) / 3
        return shifted - CGFloat(floor(Double(shifted)))
    }

    private func ribbonEnvelope(progress: CGFloat, phase: CGFloat) -> CGFloat {
        let position = min(1, max(0, progress))
        let firstCenter = packetCenter(0, phase: phase)
        let secondCenter = packetCenter(1, phase: phase)
        let thirdCenter = packetCenter(2, phase: phase)

        let firstDistance = (position - firstCenter) / 0.15
        let secondDistance = (position - secondCenter) / 0.15
        let thirdDistance = (position - thirdCenter) / 0.15
        let packetEnvelope = max(
            exp(-(firstDistance * firstDistance)),
            max(
                exp(-(secondDistance * secondDistance)),
                exp(-(thirdDistance * thirdDistance))
            )
        )
        return (0.18 + packetEnvelope * 0.82) * max(0, sin(.pi * position))
    }

    private func ribbonPoint(
        inputStrength: CGFloat,
        progress: CGFloat,
        strand: Int,
        phase: CGFloat,
        envelope: CGFloat
    ) -> (centerY: CGFloat, halfWidth: CGFloat, depth: CGFloat) {
        let position = min(1, max(0, progress))
        let index = CGFloat(strand)
        let strength = min(1, max(0, inputStrength))

        let temporalPhase = phase * CGFloat(strand + 1)
        let carrier = sin(
            position * .pi * (2.45 + index * 0.18) +
                temporalPhase + index * 1.12
        )
        let detail = sin(
            position * .pi * (4.8 + index * 0.32) +
                temporalPhase * 2 + index * 0.93
        ) * 0.22
        let fold = 0.62 + 0.38 * sin(
            position * .pi * (2.2 + index * 0.12) +
                temporalPhase + index * 0.72
        )

        let amplitude = 0.058 + strength * 0.245
        let layerOffset = (index - 1.5) * 0.045 * (0.28 + strength * 0.72)
        let centerY = 0.5 +
            (carrier + detail) * amplitude * envelope * fold +
            layerOffset * envelope

        let thicknessPulse = 0.68 + 0.32 * (
            0.5 + 0.5 * sin(phase * CGFloat(strand + 2) + index * 1.7)
        )
        let strandThickness = 0.82 + 0.18 * CGFloat(strand % 2)
        let halfWidth = (0.025 + strength * 0.094) *
            envelope * thicknessPulse * strandThickness

        return (
            centerY: centerY,
            halfWidth: halfWidth,
            depth: sin(position * .pi * 2.4 + temporalPhase + index * 2.1)
        )
    }

    override func draw(_ rect: CGRect) {
        guard metalSurface == nil,
              bounds.width > 0, bounds.height > 0,
              let context = UIGraphicsGetCurrentContext() else { return }

        let rawLevel = UIAccessibility.isReduceMotionEnabled ? targetAudioLevel : displayedAudioLevel
        let strength = 0.16 + pow(min(1, max(0, rawLevel)), 0.58) * 0.84
        let phase = UIAccessibility.isReduceMotionEnabled ? 0 : animationPhase
        let accent = waveformTintColor.resolvedColor(with: traitCollection)
        let size = bounds.size
        let sampleCount = min(
            Self.maximumSampleCount,
            max(Self.minimumSampleCount, Int(size.width.rounded()))
        )
        let geometryScale = min(
            1.0,
            max(1.0 / 3.0, min(size.width / 96.0, size.height / 30.0))
        )
        // Keep the compact pill's 2.5D appearance while halving its depth-layer draw passes.
        let activeDepthBucketCount = isExpanded ? Self.depthBucketCount : 4
        let sampleStep = size.width / CGFloat(sampleCount)

        for sample in 0...sampleCount {
            ribbonEnvelopeSamples[sample] = ribbonEnvelope(
                progress: CGFloat(sample) / CGFloat(sampleCount),
                phase: phase
            )
        }

        for pathIndex in 0..<(activeDepthBucketCount * Self.strandCount) {
            depthSurfaces[pathIndex].removeAllPoints()
            depthUpperEdges[pathIndex].removeAllPoints()
            depthLowerEdges[pathIndex].removeAllPoints()
        }

        for strand in 0..<Self.strandCount {
            for sample in 0...sampleCount {
                let point = ribbonPoint(
                    inputStrength: strength,
                    progress: CGFloat(sample) / CGFloat(sampleCount),
                    strand: strand,
                    phase: phase,
                    envelope: ribbonEnvelopeSamples[sample]
                )
                ribbonCenters[strand][sample] = point.centerY
                ribbonProjectedCenters[strand][sample] = point.centerY + point.depth * 0.012
                ribbonHalfWidths[strand][sample] = point.halfWidth

                let previous = max(0, sample - 1)
                let next = min(sampleCount, sample + 1)
                let span = CGFloat(max(1, next - previous)) * sampleStep
                let slope = (ribbonProjectedCenters[strand][next] - ribbonProjectedCenters[strand][previous]) *
                    size.height / span
                let inverseLength = 1 / sqrt(1 + slope * slope)
                let perspective = 0.88 + (point.depth + 1) * 0.06
                let halfWidth = point.halfWidth * size.height * perspective
                let x = CGFloat(sample) * sampleStep
                let y = ribbonProjectedCenters[strand][sample] * size.height
                ribbonUpperPoints[strand][sample] = CGPoint(
                    x: x + slope * inverseLength * halfWidth,
                    y: y - inverseLength * halfWidth
                )
                ribbonLowerPoints[strand][sample] = CGPoint(
                    x: x - slope * inverseLength * halfWidth,
                    y: y + inverseLength * halfWidth
                )
            }

            for sample in 0..<sampleCount {
                let progress = (CGFloat(sample) + 0.5) / CGFloat(sampleCount)
                let depth = sin(progress * .pi * 2.4 + phase + CGFloat(strand) * 2.1)
                let bucket = min(
                    activeDepthBucketCount - 1,
                    max(0, Int((depth + 1) * 0.5 * CGFloat(activeDepthBucketCount)))
                )
                let pathIndex = bucket * Self.strandCount + strand
                let upperStart = ribbonUpperPoints[strand][sample]
                let upperEnd = ribbonUpperPoints[strand][sample + 1]
                let lowerStart = ribbonLowerPoints[strand][sample]
                let lowerEnd = ribbonLowerPoints[strand][sample + 1]
                depthSurfaces[pathIndex].move(to: upperStart)
                depthSurfaces[pathIndex].addLine(to: upperEnd)
                depthSurfaces[pathIndex].addLine(to: lowerEnd)
                depthSurfaces[pathIndex].addLine(to: lowerStart)
                depthSurfaces[pathIndex].close()

                depthUpperEdges[pathIndex].move(to: upperStart)
                depthUpperEdges[pathIndex].addLine(to: upperEnd)
                depthLowerEdges[pathIndex].move(to: lowerStart)
                depthLowerEdges[pathIndex].addLine(to: lowerEnd)
            }
        }

        let centerY = bounds.midY
        let renderScale = max(1, traitCollection.displayScale)

        // The quiet-state anchor is independent of the travelling packets and stays visible
        // through pauses, while remaining thin enough not to merge the four ribbon contours.
        context.saveGState()
        context.setBlendMode(.screen)
        context.setStrokeColor(
            UIColor(red: 59.0 / 255.0, green: 158.0 / 255.0, blue: 1.0, alpha: 0.54 + strength * 0.10).cgColor
        )
        context.setLineWidth(0.72 * geometryScale)
        context.move(to: CGPoint(x: 0, y: centerY))
        context.addLine(to: CGPoint(x: size.width, y: centerY))
        context.strokePath()
        context.restoreGState()
        // Cached radial gradients let each moving packet illuminate the native glass without
        // allocating a shader on every CADisplayLink frame.
        context.saveGState()
        context.setBlendMode(.screen)
        context.setLineCap(.round)
        let glowRadius = size.height * (0.12 + strength * 0.09)
        for packet in 0..<3 {
            let packetX = packetCenter(packet, phase: phase) * size.width
            let progress = packetX / max(1, size.width)
            let edgeTaper = max(0, sin(.pi * progress))
            let light = min(1, max(0, strength * edgeTaper))
            if light > 0.012, packet < glassGlowGradients.count {
                context.saveGState()
                context.setAlpha(light * 0.58)
                context.drawRadialGradient(
                    glassGlowGradients[packet],
                    startCenter: CGPoint(x: packetX, y: centerY),
                    startRadius: 0,
                    endCenter: CGPoint(x: packetX, y: centerY),
                    endRadius: glowRadius,
                    options: []
                )
                context.restoreGState()
            }

        }
        context.restoreGState()
        // Ordered local buckets allow depth relationships to change at individual crossings.
        for bucket in 0..<activeDepthBucketCount {
            for strand in 0..<Self.strandCount {
                let pathIndex = bucket * Self.strandCount + strand
                let tint = strand == 0 ? accent : Self.strandPalette[strand]
                let surface = depthSurfaces[pathIndex].cgPath
                let upper = depthUpperEdges[pathIndex].cgPath
                let lower = depthLowerEdges[pathIndex].cgPath

                // Keep the soft bloom around the complete closed surface, then fill its face.
                context.saveGState()
                context.setBlendMode(.screen)
                context.setShadow(
                    offset: .zero,
                    blur: (1.0 * geometryScale) / renderScale,
                    color: tint.withAlphaComponent(0.28).cgColor
                )
                context.setStrokeColor(tint.withAlphaComponent(0.075 + strength * 0.085).cgColor)
                context.setLineWidth((5.2 * geometryScale) / renderScale)
                context.addPath(surface)
                context.strokePath()
                context.restoreGState()

                context.saveGState()
                context.addPath(surface)
                context.clip()
                if strand < ribbonGradients.count {
                    context.drawLinearGradient(
                        ribbonGradients[strand],
                        start: CGPoint(x: 0, y: 0),
                        end: CGPoint(x: 0, y: size.height),
                        options: []
                    )
                }
                context.restoreGState()

                context.saveGState()
                context.setStrokeColor(
                    UIColor(red: 2.0 / 255.0, green: 9.0 / 255.0, blue: 29.0 / 255.0, alpha: 0.76 + strength * 0.16).cgColor
                )
                context.setLineWidth((1.05 * geometryScale) / renderScale)
                context.addPath(lower)
                context.strokePath()
                context.setBlendMode(.screen)
                context.setShadow(
                    offset: .zero,
                    blur: (0.8 * geometryScale) / renderScale,
                    color: tint.withAlphaComponent(0.40).cgColor
                )
                context.setStrokeColor(UIColor.white.withAlphaComponent(0.30 + strength * 0.28).cgColor)
                context.setLineWidth((1.08 * geometryScale) / renderScale)
                context.addPath(upper)
                context.strokePath()
                context.setShadow(offset: .zero, blur: 0, color: nil)
                context.restoreGState()
            }
        }

        context.saveGState()
        context.setBlendMode(.screen)
        let activeParticleCount = min(
            Self.particleCount,
            max(36, Int((CGFloat(Self.particleCount) * geometryScale).rounded()))
        )
        for particle in 0..<activeParticleCount {
            let sourceParticle = min(
                Self.particleCount - 1,
                Int(CGFloat(particle) * CGFloat(Self.particleCount) / CGFloat(activeParticleCount))
            )
            let xRatio = Self.particleXPositions[sourceParticle]
            let strand = Self.particleStrands[sourceParticle]
            let sample = min(sampleCount, Int(xRatio * CGFloat(sampleCount)))
            let envelope = Self.particleEnvelopes[sourceParticle]
            let row = Self.particleRows[sourceParticle]
            let ripple = sin(phase * 2 + CGFloat(particle) * 2.31)
            let y = ribbonCenters[strand][sample] * size.height +
                row * (0.006 + strength * 0.017) * size.height * envelope +
                ripple * (0.002 + strength * 0.007) * size.height * envelope
            let shimmer = min(1, max(0, 0.46 + 0.54 * ripple))
            let alpha = (0.025 + strength * 0.31) * envelope * shimmer
            // UIKit coordinates are points (the Compose dp equivalent); the backing scale
            // converts them to physical pixels automatically, so don't divide by displayScale.
            let radius = Self.particleRadii[particle % Self.particleRadii.count] * geometryScale
            let color = particle % 17 == 0
                ? particlePalette[particlePalette.count - 1]
                : particlePalette[particle % (particlePalette.count - 1)]

            context.setFillColor(color.cgColor)
            context.setAlpha(alpha)
            context.fillEllipse(in: CGRect(
                x: xRatio * size.width - radius,
                y: y - radius,
                width: radius * 2,
                height: radius * 2
            ))
            context.setAlpha(1)

        }
        context.restoreGState()
    }
}


@available(iOS 26.0, *)
final class NuvioSegmentedTabBarView: UIView {
    private var collapsedSize: CGSize {
        isCompact ? CGSize(width: 56, height: 40) : CGSize(width: 56, height: 48)
    }
    private static let expandedInset: CGFloat = 4

    let segmentedControl = NuvioTabSegmentedControl(items: nil)
    var appliedContentKey: String?
    var onCollapsedTap: () -> Void = {}
    var onCollapsedLongPress: () -> Void = {}
    private var voiceSearchLevelCancellable: AnyCancellable?

    private let glassView: UIVisualEffectView
    private let collapsedIcon = UIImageView()
    private let voiceWaveform = NuvioVoiceSearchWaveformView()
    private var isVoiceSearchActive = false
    private var voiceSearchFeedbackMessage: String?
    private var isExpanded = true
    private var isCompact = false
    private var hasLaidOut = false
    private var leadingConstraint: NSLayoutConstraint!
    private var widthConstraint: NSLayoutConstraint!
    private var heightConstraint: NSLayoutConstraint!
    private var controlWidthConstraint: NSLayoutConstraint!
    private var controlHeightConstraint: NSLayoutConstraint!
    private var voiceWaveformWidthConstraint: NSLayoutConstraint!
    private var voiceWaveformHeightConstraint: NSLayoutConstraint!
    private lazy var collapsedTap = UITapGestureRecognizer(target: self, action: #selector(handleCollapsedTap))
    private lazy var voiceSearchTap = UITapGestureRecognizer(target: self, action: #selector(handleVoiceSearchTap))
    private lazy var collapsedLongPress: UILongPressGestureRecognizer = {
        let recognizer = UILongPressGestureRecognizer(target: self, action: #selector(handleCollapsedLongPress(_:)))
        recognizer.minimumPressDuration = 0.45
        return recognizer
    }()

    override init(frame: CGRect) {
        let glass = UIGlassEffect()
        glass.isInteractive = true
        glassView = UIVisualEffectView(effect: glass)
        super.init(frame: frame)
        backgroundColor = .clear

        addSubview(glassView)
        glassView.translatesAutoresizingMaskIntoConstraints = false
        glassView.contentView.clipsToBounds = true
        glassView.contentView.addSubview(segmentedControl)
        segmentedControl.translatesAutoresizingMaskIntoConstraints = false
        glassView.contentView.addSubview(collapsedIcon)
        collapsedIcon.translatesAutoresizingMaskIntoConstraints = false
        collapsedIcon.contentMode = .scaleAspectFit
        collapsedIcon.alpha = 0
        glassView.contentView.addSubview(voiceWaveform)
        voiceWaveform.translatesAutoresizingMaskIntoConstraints = false
        voiceWaveform.alpha = 0
        voiceWaveform.isHidden = true

        leadingConstraint = glassView.leadingAnchor.constraint(equalTo: leadingAnchor, constant: Self.expandedInset)
        widthConstraint = glassView.widthAnchor.constraint(equalToConstant: 300)
        heightConstraint = glassView.heightAnchor.constraint(equalToConstant: NuvioSegmentedTabBar.barHeight)
        controlWidthConstraint = segmentedControl.widthAnchor.constraint(equalToConstant: 296)
        controlHeightConstraint = segmentedControl.heightAnchor.constraint(equalToConstant: NuvioSegmentedTabBar.barHeight - 5)
        voiceWaveformWidthConstraint = voiceWaveform.widthAnchor.constraint(equalToConstant: 96)
        voiceWaveformHeightConstraint = voiceWaveform.heightAnchor.constraint(equalToConstant: 30)

        let padding: CGFloat = 2
        NSLayoutConstraint.activate([
            leadingConstraint,
            widthConstraint,
            heightConstraint,
            glassView.bottomAnchor.constraint(equalTo: bottomAnchor),
            segmentedControl.leadingAnchor.constraint(equalTo: glassView.contentView.leadingAnchor, constant: padding),
            controlWidthConstraint,
            segmentedControl.topAnchor.constraint(equalTo: glassView.contentView.topAnchor, constant: padding),
            controlHeightConstraint,
            collapsedIcon.centerXAnchor.constraint(equalTo: glassView.contentView.centerXAnchor),
            collapsedIcon.centerYAnchor.constraint(equalTo: glassView.contentView.centerYAnchor),
            collapsedIcon.widthAnchor.constraint(equalToConstant: 24),
            collapsedIcon.heightAnchor.constraint(equalToConstant: 24),
            voiceWaveform.centerXAnchor.constraint(equalTo: glassView.contentView.centerXAnchor),
            voiceWaveform.centerYAnchor.constraint(equalTo: glassView.contentView.centerYAnchor),
            voiceWaveformWidthConstraint,
            voiceWaveformHeightConstraint,
        ])

        glassView.addGestureRecognizer(collapsedTap)
        glassView.addGestureRecognizer(collapsedLongPress)
        glassView.addGestureRecognizer(voiceSearchTap)
        collapsedTap.isEnabled = false
        collapsedLongPress.isEnabled = false
        voiceSearchTap.isEnabled = false
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(handleVoiceSearchFeedback(_:)),
            name: NSNotification.Name("NuvioVoiceSearchFeedback"),
            object: nil
        )
    }

    deinit {
        NotificationCenter.default.removeObserver(self)
    }

    @objc private func handleVoiceSearchFeedback(_ notification: Notification) {
        guard let message = notification.userInfo?["message"] as? String else { return }
        voiceSearchFeedbackMessage = message.isEmpty ? nil : message
        voiceWaveform.setFeedback(message)
        setVoiceSearch(active: isVoiceSearchActive, tint: voiceWaveform.waveformTintColor)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func setCollapsedIcon(_ image: UIImage, tinted: Bool, tint: UIColor) {
        collapsedIcon.image = tinted ? image.withRenderingMode(.alwaysTemplate) : image.withRenderingMode(.alwaysOriginal)
        collapsedIcon.tintColor = tint
    }

    func setCompact(_ compact: Bool) {
        guard compact != isCompact else { return }
        isCompact = compact
        applyState()
    }

    private var expandedFrame: (leading: CGFloat, width: CGFloat) {
        let available = max(bounds.width - Self.expandedInset * 2, collapsedSize.width)
        guard isCompact else { return (Self.expandedInset, available) }
        let width = min(available, max(segmentedControl.preferredCompactWidth, collapsedSize.width))
        return ((bounds.width - width) / 2, width)
    }

    func bindVoiceSearchAudioLevel(_ publisher: AnyPublisher<CGFloat, Never>) {
        guard voiceSearchLevelCancellable == nil else { return }
        voiceSearchLevelCancellable = publisher
            .removeDuplicates()
            .sink { [weak self] level in
                self?.voiceWaveform.audioLevel = level
            }
    }

    private var isVoiceSearchVisible: Bool {
        isVoiceSearchActive || voiceSearchFeedbackMessage != nil
    }

    func setVoiceSearch(active: Bool, tint: UIColor) {
        voiceWaveform.waveformTintColor = tint
        let wasVisible = isVoiceSearchVisible
        isVoiceSearchActive = active
        let isVisible = isVoiceSearchVisible
        voiceWaveform.setAnimationActive(isVisible)
        if isVisible {
            voiceWaveform.accessibilityLabel = voiceSearchFeedbackMessage ??
                "Voice search active. Say a movie or TV show title."
        }
        guard isVisible != wasVisible else {
            applyState()
            return
        }
        if isVisible {
            if active {
                triggerUpwardJellyBounce()
                UIAccessibility.post(notification: .announcement, argument: "Voice search active.")
            }
            voiceWaveform.accessibilityLabel = voiceSearchFeedbackMessage ??
                "Voice search active. Say a movie or TV show title."
            if active {
                voiceWaveform.accessibilityCustomActions = [
                    UIAccessibilityCustomAction(
                        name: "Cancel voice search",
                        target: self,
                        selector: #selector(cancelVoiceSearchFromAccessibility)
                    )
                ]
            } else {
                voiceWaveform.accessibilityCustomActions = nil
            }
        } else {
            voiceWaveform.accessibilityCustomActions = nil
        }
        guard hasLaidOut, window != nil else {
            applyState()
            if !isVisible {
                UIAccessibility.post(notification: .layoutChanged, argument: segmentedControl)
            }
            return
        }
        if UIAccessibility.isReduceMotionEnabled {
            UIView.performWithoutAnimation {
                self.applyState()
                self.layoutIfNeeded()
            }
            if !isVisible {
                UIAccessibility.post(notification: .layoutChanged, argument: segmentedControl)
            }
            return
        }
        UIView.animate(
            withDuration: 0.22,
            delay: 0,
            options: [.beginFromCurrentState, .allowUserInteraction, .curveEaseInOut],
            animations: {
                self.applyState()
                self.layoutIfNeeded()
            },
            completion: { _ in
                if !isVisible {
                    UIAccessibility.post(notification: .layoutChanged, argument: self.segmentedControl)
                }
            }
        )
    }

    /// Mirrors JellyMotion.bounce(-1f) without changing the tab bar's model geometry.
    /// The spring impulses are removed when settled, leaving the original resting transform intact.
    private func triggerUpwardJellyBounce() {
        guard !UIAccessibility.isReduceMotionEnabled, glassView.bounds.height > 0 else { return }

        let stiffness: CGFloat = 240.0 / 0.9
        // JellySpring's damping ratio maps to this Core Animation damping coefficient.
        let damping: CGFloat = 20.0
        let layer = glassView.layer

        func impulse(
            keyPath: String,
            restingValue: CGFloat,
            initialVelocity: CGFloat
        ) -> CASpringAnimation {
            let animation = CASpringAnimation(keyPath: keyPath)
            animation.mass = 1
            animation.stiffness = stiffness
            animation.damping = damping
            animation.initialVelocity = initialVelocity
            animation.fromValue = restingValue
            animation.toValue = restingValue
            animation.duration = animation.settlingDuration
            animation.isRemovedOnCompletion = true
            return animation
        }

        // Negative Y velocity is upward in UIKit coordinates. These are the same
        // trackY, trackX and trackPress impulses used by JellyMotion.bounce(-1f).
        layer.removeAnimation(forKey: "voice-search-jelly-track-y")
        layer.removeAnimation(forKey: "voice-search-jelly-track-x")
        layer.removeAnimation(forKey: "voice-search-jelly-track-press")
        layer.add(
            impulse(
                keyPath: "transform.translation.y",
                restingValue: 0,
                initialVelocity: -glassView.bounds.height * 2
            ),
            forKey: "voice-search-jelly-track-y"
        )
        layer.add(
            impulse(
                keyPath: "transform.scale.x",
                restingValue: 1,
                initialVelocity: -2.4
            ),
            forKey: "voice-search-jelly-track-x"
        )
        layer.add(
            impulse(
                keyPath: "transform.scale.y",
                restingValue: 1,
                initialVelocity: 1.0
            ),
            forKey: "voice-search-jelly-track-press"
        )
    }

    func setExpanded(_ expanded: Bool) {
        guard expanded != isExpanded else { return }
        isExpanded = expanded
        voiceWaveform.setExpanded(expanded)
        guard hasLaidOut, window != nil else {
            applyState()
            return
        }
        layoutIfNeeded()
        UIView.animate(
            withDuration: 0.5,
            delay: 0,
            usingSpringWithDamping: 0.82,
            initialSpringVelocity: 0,
            options: [.beginFromCurrentState, .allowUserInteraction]
        ) {
            self.applyState()
            self.layoutIfNeeded()
        }
    }

    private func applyState() {
        let expanded = expandedFrame
        let barHeight = NuvioSegmentedTabBar.height(compact: isCompact)
        // Voice Search changes only the content inside the existing glass surface. Preserve
        // the user's exact expanded/collapsed geometry, placement and material while listening.
        leadingConstraint.constant = isExpanded ? expanded.leading : 0
        widthConstraint.constant = isExpanded ? expanded.width : collapsedSize.width
        heightConstraint.constant = isExpanded ? barHeight : collapsedSize.height
        controlWidthConstraint.constant = expanded.width - 4
        controlHeightConstraint.constant = barHeight - 5
        let currentSurfaceWidth = isExpanded ? expanded.width : collapsedSize.width
        let currentSurfaceHeight = isExpanded ? barHeight : collapsedSize.height
        // Fill the usable inner bounds of the active glass surface without changing its geometry.
        voiceWaveformWidthConstraint.constant = max(36, currentSurfaceWidth - 12)
        voiceWaveformHeightConstraint.constant = voiceSearchWaveformCanvasHeight(
            surfaceHeight: currentSurfaceHeight
        )
        voiceSearchTap.isEnabled = isVoiceSearchActive
        segmentedControl.alpha = isVoiceSearchVisible ? 0 : (isExpanded ? 1 : 0)
        collapsedIcon.alpha = isVoiceSearchVisible ? 0 : (isExpanded ? 0 : 1)
        voiceWaveform.alpha = isVoiceSearchVisible ? 1 : 0
        voiceWaveform.isHidden = !isVoiceSearchVisible
        segmentedControl.isUserInteractionEnabled = isExpanded && !isVoiceSearchVisible
        collapsedTap.isEnabled = !isExpanded && !isVoiceSearchVisible
        collapsedLongPress.isEnabled = !isExpanded && !isVoiceSearchVisible
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        glassView.cornerConfiguration = .capsule()
        let expanded = expandedFrame
        if !hasLaidOut
            || (isExpanded && (widthConstraint.constant != expanded.width || leadingConstraint.constant != expanded.leading))
            || controlWidthConstraint.constant != expanded.width - 4 {
            hasLaidOut = bounds.width > 0
            applyState()
        }
    }

    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        glassView.frame.contains(point)
    }

    @objc private func cancelVoiceSearchFromAccessibility() -> Bool {
        VoiceSearchCoordinator.shared.cancel()
        return true
    }

    @objc private func handleVoiceSearchTap() {
        guard isVoiceSearchActive else { return }
        VoiceSearchCoordinator.shared.cancel()
    }

    @objc private func handleCollapsedTap() {
        onCollapsedTap()
    }

    @objc private func handleCollapsedLongPress(_ recognizer: UILongPressGestureRecognizer) {
        guard recognizer.state == .began else { return }
        onCollapsedLongPress()
    }
}

@available(iOS 26.0, *)
final class NuvioTabSegmentedControl: UISegmentedControl {
    var hapticsEnabled: () -> Bool = { true }
    var onSelect: (Int) -> Void = { _ in }
    var onReselect: (Int) -> Void = { _ in }
    var onLongPress: (Int) -> Void = { _ in }

    var activeTintColor: UIColor = .tintColor {
        didSet {
            guard activeTintColor != oldValue else { return }
            accentViews.forEach { $0.tintColor = activeTintColor }
        }
    }

    var indicatorColor: UIColor = .tintColor {
        didSet {
            guard indicatorColor != oldValue else { return }
            applySelectionTint()
        }
    }

    private func applySelectionTint() {
        selectedSegmentTintColor = UIColor.black.withAlphaComponent(0.34)
    }

    private let selectionBorder: CAShapeLayer = {
        let border = CAShapeLayer()
        border.fillColor = UIColor.clear.cgColor
        border.strokeColor = UIColor.white.withAlphaComponent(0.28).cgColor
        border.lineWidth = 1
        border.zPosition = 10
        return border
    }()

    private(set) var isTrackingTouch = false

    private static let baseViewTag = 8_801
    private static let accentViewTag = 8_802
    private var baseViews: [NuvioTabItemContentView] = []
    private var accentViews: [NuvioTabItemContentView] = []
    private var originalIndex: Int?
    private weak var cachedLensView: UIView?
    private var displayLink: CADisplayLink?
    private var displayLinkProxy: NuvioDisplayLinkProxy?
    private var lastLensRect: CGRect = .zero
    private var stableFrames = 0

    private let feedback: UIImpactFeedbackGenerator = {
        let generator = UIImpactFeedbackGenerator(style: .light)
        generator.prepare()
        return generator
    }()

    override init(items: [Any]?) {
        super.init(items: items)
        accessibilityTraits = .tabBar
        applySelectionTint()
        layer.addSublayer(selectionBorder)
        let longPress = UILongPressGestureRecognizer(target: self, action: #selector(handleLongPress(_:)))
        longPress.minimumPressDuration = 0.45
        addGestureRecognizer(longPress)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    var preferredCompactWidth: CGFloat {
        let widest = baseViews.map(\.intrinsicContentSize.width).max() ?? 60
        return CGFloat(numberOfSegments) * (widest + 24) + 4
    }

    func setItems(_ items: [NuvioSegmentedTabBarItem], horizontal: Bool) {
        let keepIndex = selectedSegmentIndex
        if numberOfSegments != items.count {
            removeAllSegments()
            for (index, item) in items.enumerated() {
                insertSegment(withTitle: item.title, at: index, animated: false)
            }
        } else {
            for (index, item) in items.enumerated() {
                setTitle(item.title, forSegmentAt: index)
            }
        }
        if keepIndex >= 0, keepIndex < numberOfSegments {
            selectedSegmentIndex = keepIndex
        }

        for segment in segmentViews() {
            segment.viewWithTag(Self.baseViewTag)?.removeFromSuperview()
            segment.viewWithTag(Self.accentViewTag)?.removeFromSuperview()
        }
        cachedLensView = nil
        baseViews = items.map {
            let view = NuvioTabItemContentView(title: $0.title, image: $0.baseImage, tintsImage: $0.tintsBaseImage, horizontal: horizontal)
            view.tintColor = .white
            view.drawsLegibilityShadow = true
            return view
        }
        accentViews = items.map {
            let view = NuvioTabItemContentView(title: $0.title, image: $0.accentImage, tintsImage: $0.tintsAccentImage, horizontal: horizontal)
            view.tintColor = activeTintColor
            return view
        }
        setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        for subview in subviews where subview is UIImageView {
            subview.alpha = 0
        }
        hideLabels(in: self)
        injectItemViews()
        wakeDisplayLink()
    }

    override func didAddSubview(_ subview: UIView) {
        super.didAddSubview(subview)
        hideLabels(in: subview)
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window != nil {
            startDisplayLink()
        } else {
            displayLink?.invalidate()
            displayLink = nil
            displayLinkProxy = nil
        }
    }

    // MARK: Segment content

    private func segmentViews() -> [UIView] {
        var found: [UIView] = []
        func search(_ view: UIView) {
            for subview in view.subviews {
                if String(describing: type(of: subview)) == "UISegment" {
                    found.append(subview)
                } else {
                    search(subview)
                }
            }
        }
        search(self)
        return found.sorted { $0.frame.minX < $1.frame.minX }
    }

    private func hideLabels(in view: UIView) {
        if let label = view as? UILabel,
           label.superview?.tag != Self.baseViewTag,
           label.superview?.tag != Self.accentViewTag {
            label.isHidden = true
        }
        view.subviews.forEach(hideLabels(in:))
    }

    private func injectItemViews() {
        let segments = segmentViews()
        guard segments.count == baseViews.count, segments.count == accentViews.count else { return }
        for (index, segment) in segments.enumerated() {
            if segment.viewWithTag(Self.baseViewTag) == nil {
                attach(baseViews[index], tag: Self.baseViewTag, to: segment)
            }
            if segment.viewWithTag(Self.accentViewTag) == nil {
                let accent = accentViews[index]
                attach(accent, tag: Self.accentViewTag, to: segment)
                let mask = CAShapeLayer()
                mask.path = UIBezierPath(rect: .zero).cgPath
                accent.layer.mask = mask
            }
        }
    }

    private func attach(_ view: NuvioTabItemContentView, tag: Int, to segment: UIView) {
        view.tag = tag
        view.translatesAutoresizingMaskIntoConstraints = false
        segment.addSubview(view)
        let size = view.intrinsicContentSize
        NSLayoutConstraint.activate([
            view.centerXAnchor.constraint(equalTo: segment.centerXAnchor),
            view.centerYAnchor.constraint(equalTo: segment.centerYAnchor),
            view.widthAnchor.constraint(equalToConstant: size.width),
            view.heightAnchor.constraint(equalToConstant: size.height),
        ])
    }

    // MARK: Accent masking to the lens

    private func startDisplayLink() {
        guard displayLink == nil else { return }
        let proxy = NuvioDisplayLinkProxy(control: self)
        displayLinkProxy = proxy
        let link = CADisplayLink(target: proxy, selector: #selector(NuvioDisplayLinkProxy.tick))
        link.add(to: .main, forMode: .common)
        displayLink = link
    }

    private func wakeDisplayLink() {
        displayLink?.isPaused = false
        stableFrames = 0
    }

    private func lensRect() -> CGRect {
        if cachedLensView == nil {
            cachedLensView = findLensView()
        }
        let selfLayer = layer.presentation() ?? layer
        if let lens = cachedLensView {
            let lensLayer = lens.layer.presentation() ?? lens.layer
            return selfLayer.convert(lensLayer.bounds, from: lensLayer)
        }
        let segments = segmentViews()
        guard selectedSegmentIndex >= 0, selectedSegmentIndex < segments.count else { return .zero }
        return segments[selectedSegmentIndex].frame
    }

    private func findLensView() -> UIView? {
        func search(_ view: UIView) -> UIView? {
            for subview in view.subviews {
                if String(describing: type(of: subview)) == "_UILiquidLensView" { return subview }
                if let found = search(subview) { return found }
            }
            return nil
        }
        if let lens = search(self) { return lens }
        guard let container = segmentViews().first?.superview, let wrapper = container.superview else { return nil }
        return wrapper.subviews.first { $0 !== container && !$0.subviews.isEmpty }
    }

    fileprivate func updateAccentMasks() {
        let rect = lensRect()
        if rect == lastLensRect {
            stableFrames += 1
            if stableFrames >= 3 {
                displayLink?.isPaused = true
                return
            }
        } else {
            stableFrames = 0
            lastLensRect = rect
        }

        CATransaction.begin()
        CATransaction.setDisableActions(true)
        if rect.isEmpty {
            selectionBorder.path = nil
        } else {
            let edge = rect.insetBy(dx: 0.5, dy: 0.5)
            selectionBorder.path = UIBezierPath(roundedRect: edge, cornerRadius: edge.height / 2).cgPath
        }
        let selfLayer = layer.presentation() ?? layer
        for (base, accent) in zip(baseViews, accentViews) {
            let accentLayer = accent.layer.presentation() ?? accent.layer
            let frameInControl = selfLayer.convert(accentLayer.bounds, from: accentLayer)
            let local = rect.offsetBy(dx: -frameInControl.minX, dy: -frameInControl.minY)
            let capsule = UIBezierPath(roundedRect: local, cornerRadius: rect.height / 2)

            let accentMask = (accent.layer.mask as? CAShapeLayer) ?? CAShapeLayer()
            accentMask.path = capsule.cgPath
            accent.layer.mask = accentMask

            if rect.intersects(frameInControl) {
                let baseMask = (base.layer.mask as? CAShapeLayer) ?? CAShapeLayer()
                let path = UIBezierPath(rect: base.bounds)
                path.append(capsule)
                baseMask.fillRule = .evenOdd
                baseMask.path = path.cgPath
                base.layer.mask = baseMask
            } else {
                base.layer.mask = nil
            }
        }
        CATransaction.commit()
    }

    // MARK: Touch handling

    private func segmentIndex(at point: CGPoint) -> Int {
        guard numberOfSegments > 0 else { return 0 }
        let width = bounds.width / CGFloat(numberOfSegments)
        return min(max(Int(point.x / width), 0), numberOfSegments - 1)
    }

    private var movesLensOnTouchDown: Bool {
        !traitCollection.preferredContentSizeCategory.isAccessibilityCategory
    }

    private func tick() {
        guard hapticsEnabled() else { return }
        feedback.impactOccurred()
        feedback.prepare()
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        isTrackingTouch = true
        wakeDisplayLink()
        if let touch = touches.first, movesLensOnTouchDown {
            originalIndex = selectedSegmentIndex
            selectedSegmentIndex = segmentIndex(at: touch.location(in: self))
            tick()
        }
        super.touchesBegan(touches, with: event)
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        wakeDisplayLink()
        if let touch = touches.first, movesLensOnTouchDown {
            let index = segmentIndex(at: touch.location(in: self))
            if index != selectedSegmentIndex {
                selectedSegmentIndex = index
                tick()
            }
        }
        super.touchesMoved(touches, with: event)
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        wakeDisplayLink()
        if movesLensOnTouchDown, let originalIndex {
            if selectedSegmentIndex != originalIndex {
                onSelect(selectedSegmentIndex)
            } else {
                onReselect(selectedSegmentIndex)
            }
        }
        originalIndex = nil
        isTrackingTouch = false
        super.touchesEnded(touches, with: event)
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        wakeDisplayLink()
        if movesLensOnTouchDown, let originalIndex {
            selectedSegmentIndex = originalIndex
        }
        originalIndex = nil
        isTrackingTouch = false
        super.touchesCancelled(touches, with: event)
    }

    @objc private func handleLongPress(_ recognizer: UILongPressGestureRecognizer) {
        guard recognizer.state == .began else { return }
        onLongPress(segmentIndex(at: recognizer.location(in: self)))
    }
}

@available(iOS 26.0, *)
@MainActor
private final class NuvioDisplayLinkProxy: NSObject {
    weak var control: NuvioTabSegmentedControl?

    init(control: NuvioTabSegmentedControl) {
        self.control = control
    }

    @objc func tick(_ link: CADisplayLink) {
        guard let control else {
            link.invalidate()
            return
        }
        control.updateAccentMasks()
    }
}

@available(iOS 26.0, *)
final class NuvioTabItemContentView: UIView {
    private let title: String
    private let image: UIImage
    private let tintsImage: Bool
    private let horizontal: Bool
    var drawsLegibilityShadow = false

    private static let iconSize: CGFloat = 24
    private static let iconArea: CGFloat = 28
    private let font = UIFont.systemFont(ofSize: 11, weight: .medium)

    init(title: String, image: UIImage, tintsImage: Bool, horizontal: Bool = false) {
        self.title = title
        self.image = image
        self.tintsImage = tintsImage
        self.horizontal = horizontal
        super.init(frame: .zero)
        isOpaque = false
        isUserInteractionEnabled = false
        contentMode = .redraw
    }

    required init?(coder: NSCoder) {
        title = ""
        image = UIImage()
        tintsImage = true
        horizontal = false
        super.init(coder: coder)
        isHidden = true
    }

    override func tintColorDidChange() {
        super.tintColorDidChange()
        setNeedsDisplay()
    }

    private static let horizontalGap: CGFloat = 6

    override var intrinsicContentSize: CGSize {
        let text = (title as NSString).size(withAttributes: [.font: font])
        if horizontal {
            return CGSize(
                width: Self.iconSize + Self.horizontalGap + ceil(text.width) + 4,
                height: max(Self.iconSize, ceil(text.height)) + 4
            )
        }
        return CGSize(width: ceil(max(Self.iconSize, text.width)) + 4, height: Self.iconArea + ceil(text.height))
    }

    override func draw(_ rect: CGRect) {
        guard let context = UIGraphicsGetCurrentContext() else { return }
        let color = tintColor ?? .white
        if drawsLegibilityShadow {
            context.setShadow(offset: .zero, blur: 3, color: UIColor.black.withAlphaComponent(0.35).cgColor)
        }

        let aspect = image.size.height > 0 ? image.size.width / image.size.height : 1
        let iconSize = aspect >= 1
            ? CGSize(width: Self.iconSize, height: Self.iconSize / aspect)
            : CGSize(width: Self.iconSize * aspect, height: Self.iconSize)
        let attributes: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: color]
        let textSize = (title as NSString).size(withAttributes: attributes)

        let iconRect: CGRect
        let textOrigin: CGPoint
        if horizontal {
            let contentWidth = Self.iconSize + Self.horizontalGap + textSize.width
            let startX = (bounds.width - contentWidth) / 2
            iconRect = CGRect(
                x: startX + (Self.iconSize - iconSize.width) / 2,
                y: (bounds.height - iconSize.height) / 2,
                width: iconSize.width,
                height: iconSize.height
            )
            textOrigin = CGPoint(
                x: startX + Self.iconSize + Self.horizontalGap,
                y: (bounds.height - textSize.height) / 2
            )
        } else {
            iconRect = CGRect(
                x: (bounds.width - iconSize.width) / 2,
                y: (Self.iconArea - iconSize.height) / 2 - 1,
                width: iconSize.width,
                height: iconSize.height
            )
            textOrigin = CGPoint(x: (bounds.width - textSize.width) / 2, y: Self.iconArea - 1)
        }

        if tintsImage {
            color.setFill()
            image.withRenderingMode(.alwaysTemplate).withTintColor(color).draw(in: iconRect)
        } else {
            image.draw(in: iconRect)
        }
        (title as NSString).draw(at: textOrigin, withAttributes: attributes)
    }
}
