import SwiftUI
import Shared

/// Rhythm lane under the density timeline: the upcoming notes, each carrying the measure divisor
/// it belongs to inside its dot, so the subdivision pattern of the chart can be read at a glance,
/// plus the live BPM readout left of the playhead.
///
/// SwiftUI port of the Android `ChartRhythmTimeline`. The lane is a zoomed look-ahead window
/// rather than a whole-song overview: at full width a dense chart would put several notes on the
/// same pixel and make the divisors unreadable. Judged heads are dropped while the independent
/// duration lines keep running until their own end point, and a BPM change while playing flashes
/// the readout red on a rise or green on a drop before fading back to the theme text colour.
struct ChartRhythmTimeline: View {
    /// Lane height; the Android widget is `42.dp` tall.
    static let height: CGFloat = 42

    let data: ChartAnalysis
    let positionMs: Double
    /// Multiplier on the lane's points-per-millisecond scale; widening the window instead of
    /// crawling keeps the flow speed in sync with the chart's speed settings.
    let speedScale: Double
    let isPlaying: Bool

    /// Owned here so the BPM flash keeps its start instant between frames, like the Android
    /// `remember(data) { BpmChangeFlash() }`. The box re-keys the flash to the analysis instance
    /// before the first frame of a new chart is drawn.
    @State private var flashBox = ChartRhythmFlashBox()
    @Environment(\.colorScheme) private var colorScheme
    @ScaledMetric(relativeTo: .caption2) private var numberFontSize: CGFloat = 8
    @ScaledMetric(relativeTo: .caption2) private var bpmCaptionFontSize: CGFloat = 8
    @ScaledMetric(relativeTo: .footnote) private var bpmValueFontSize: CGFloat = 13

    init(data: ChartAnalysis, positionMs: Double, speedScale: Double = 1, isPlaying: Bool = true) {
        self.data = data
        self.positionMs = positionMs
        self.speedScale = speedScale
        self.isPlaying = isPlaying
    }

    var body: some View {
        if data.steps.isEmpty {
            EmptyView()
        } else {
            let scheme = colorScheme
            let textSizes = ChartRhythmPainter.TextSizes(
                number: numberFontSize,
                bpmCaption: bpmCaptionFontSize,
                bpmValue: bpmValueFontSize
            )
            let currentBpm = data.bpmAt(timeMs: positionMs)
            let flashColor = flashBox.flash(for: data).colorFor(
                currentBpm: currentBpm,
                isPlaying: isPlaying,
                baseColor: ChartTimelineColors.activeRGB(for: scheme)
            )?.color
            Canvas { context, size in
                ChartRhythmPainter.draw(
                    data: data,
                    positionMs: positionMs,
                    speedScale: speedScale,
                    flashColor: flashColor,
                    colorScheme: scheme,
                    textSizes: textSizes,
                    in: context,
                    size: size
                )
            }
            .frame(maxWidth: .infinity)
            .frame(height: Self.height)
            .accessibilityElement()
            .accessibilityLabel(Text(tr("节奏解析")))
            .accessibilityValue(Text(verbatim: "\(ChartRhythmPainter.formatBpm(currentBpm)) BPM"))
        }
    }
}

/// Ties the BPM flash state to the `ChartAnalysis` instance it belongs to, the SwiftUI counterpart
/// of Android's `remember(data) { BpmChangeFlash() }`: switching charts forgets the previous
/// chart's tempo before the new chart's first frame is drawn.
private final class ChartRhythmFlashBox {
    private var chartID: ObjectIdentifier?
    private let state = ChartBpmFlash()

    func flash(for data: ChartAnalysis) -> ChartBpmFlash {
        let id = ObjectIdentifier(data)
        if chartID != id {
            chartID = id
            state.reset()
        }
        return state
    }
}

// MARK: - Rhythm painter

/// Canvas drawing of the rhythm lane, a 1:1 port of the Android widget's `Canvas` block.
nonisolated enum ChartRhythmPainter {
    /// Text sizes derived from the `sp` values of the Android widget, scaled by Dynamic Type.
    struct TextSizes: Equatable, Sendable {
        var number: CGFloat
        var bpmCaption: CGFloat
        var bpmValue: CGFloat
    }

    /// Fraction of the lane width that sits at the playhead; the rest of the left side is BPM.
    static let anchorFraction: CGFloat = 0.15
    /// How much of the chart the lane shows ahead of the playhead.
    static let windowMs: Double = 2_000
    static let minSpeedScale: Double = 0.1
    static let maxSpeedScale: Double = 5.0

    static let dotCenterY: CGFloat = 21
    static let dotRadius: CGFloat = 9
    static let chordRingRadius: CGFloat = 11
    static let ringWidth: CGFloat = 1.5
    static let chordRingWidth: CGFloat = 2
    static let currentRingWidth: CGFloat = 2.8
    static let ringAlpha: CGFloat = 0.85
    static let durationLineWidth: CGFloat = 2.5
    static let solidLineAlpha: CGFloat = 0.65
    static let dashedLineAlpha: CGFloat = 0.85
    /// Nominal pitch the release dashes are fitted to (`5.dp` on Android).
    static let dashUnit: CGFloat = 5

    static let bpmCaptionBaseline: CGFloat = 16
    static let bpmValueBaseline: CGFloat = 36
    static let bpmGap: CGFloat = 16

    /// Keep the divisors from touching once the dots get close; follows the font scale.
    static let minimumNumberGap: CGFloat = 12
    static let numberGapFactor: CGFloat = 1.4

    /// Latin acronym, matching the stage HUD; not localized on purpose.
    static let bpmCaption = "BPM"

    /// Vertical position of the duration line for a lane (pt).
    static func laneY(_ lane: RhythmLane) -> CGFloat {
        if lane === RhythmLane.action { return 1.5 }
        if lane === RhythmLane.hold { return 5 }
        if lane === RhythmLane.airHold { return 8.5 }
        if lane === RhythmLane.slide { return 35 }
        if lane === RhythmLane.airSlide { return 39 }
        return 1.5
    }

    static func draw(
        data: ChartAnalysis,
        positionMs: Double,
        speedScale: Double,
        flashColor: Color?,
        colorScheme: ColorScheme,
        textSizes: TextSizes,
        in context: GraphicsContext,
        size: CGSize
    ) {
        let width = size.width
        let height = size.height
        guard width > 0, height > 0 else { return }

        let anchorX = width * anchorFraction
        let position = positionMs
        let clampedScale = min(max(speedScale, minSpeedScale), maxSpeedScale)
        let pxPerMs = width / CGFloat(windowMs) * CGFloat(clampedScale)
        // Chart time -> x, the Kotlin `xAt`.
        func xAt(_ timeMs: Double) -> CGFloat {
            anchorX + CGFloat(timeMs - position) * pxPerMs
        }

        drawMeasureTicks(data: data, width: width, height: height, xAt: xAt, color: ChartTimelineColors.measureTick(for: colorScheme), in: context)
        drawPlayhead(anchorX: anchorX, height: height, color: ChartTimelineColors.primary(for: colorScheme), in: context)
        drawLines(
            data: data,
            position: position,
            width: width,
            anchorX: anchorX,
            pxPerMs: pxPerMs,
            xAt: xAt,
            in: context
        )
        drawBpmReadout(
            data: data,
            position: position,
            anchorX: anchorX,
            flashColor: flashColor,
            colorScheme: colorScheme,
            textSizes: textSizes,
            in: context
        )
        drawSteps(
            data: data,
            position: position,
            width: width,
            xAt: xAt,
            textSizes: textSizes,
            in: context
        )
    }

    /// Beat / measure grid: one 10% line per measure tick that is on screen.
    private static func drawMeasureTicks(
        data: ChartAnalysis,
        width: CGFloat,
        height: CGFloat,
        xAt: (Double) -> CGFloat,
        color: Color,
        in context: GraphicsContext
    ) {
        var path = Path()
        for tick in data.measureTicks {
            let tickX = xAt(tick.doubleValue)
            guard tickX >= 0, tickX <= width else { continue }
            path.move(to: CGPoint(x: tickX, y: 0))
            path.addLine(to: CGPoint(x: tickX, y: height))
        }
        guard !path.isEmpty else { return }
        context.stroke(path, with: .color(color), style: StrokeStyle(lineWidth: 1, lineCap: .butt))
    }

    /// The playhead, fixed at the anchor column.
    private static func drawPlayhead(
        anchorX: CGFloat,
        height: CGFloat,
        color: Color,
        in context: GraphicsContext
    ) {
        var path = Path()
        path.move(to: CGPoint(x: anchorX, y: 0))
        path.addLine(to: CGPoint(x: anchorX, y: height))
        context.stroke(path, with: .color(color), style: StrokeStyle(lineWidth: 2, lineCap: .butt))
    }

    /// Duration lines right of the playhead. They are computed in unclipped lane coordinates and
    /// then clipped horizontally to `anchorX...width`, so crossing the playhead never resets the
    /// dash phase. Separate rows keep simultaneous inputs readable.
    private static func drawLines(
        data: ChartAnalysis,
        position: Double,
        width: CGFloat,
        anchorX: CGFloat,
        pxPerMs: CGFloat,
        xAt: (Double) -> CGFloat,
        in context: GraphicsContext
    ) {
        for line in data.lines {
            if line.endMs <= position { continue }
            let start = xAt(line.startMs)
            if start >= width { break }
            let y = laneY(line.lane)
            let color = ChartTimelineColors.color(for: line.lane)
            let split = xAt(line.dashMs)
            let end = xAt(line.endMs)

            // Solid lead-in, from the note head up to the release point.
            if split > start {
                let solidStart = max(start, anchorX)
                let solidEnd = min(split, width)
                if solidEnd > solidStart {
                    var solid = Path()
                    solid.move(to: CGPoint(x: solidStart, y: y))
                    solid.addLine(to: CGPoint(x: solidEnd, y: y))
                    context.stroke(
                        solid,
                        with: .color(color.opacity(solidLineAlpha)),
                        style: StrokeStyle(lineWidth: durationLineWidth, lineCap: .butt)
                    )
                }
            }
            if end <= split { continue }

            let length = CGFloat(line.endMs - line.dashMs) * pxPerMs
            let intervals = releaseDashIntervals(length: length, split: split, anchorX: anchorX, width: width)
            var dashed = Path()
            for interval in intervals {
                dashed.move(to: CGPoint(x: interval.lowerBound, y: y))
                dashed.addLine(to: CGPoint(x: interval.upperBound, y: y))
            }
            if !dashed.isEmpty {
                context.stroke(
                    dashed,
                    with: .color(color.opacity(dashedLineAlpha)),
                    style: StrokeStyle(lineWidth: durationLineWidth, lineCap: .butt)
                )
            }
        }
    }

    /// Dashed release segment of a duration line, as horizontal intervals clipped to
    /// `anchorX...width`.
    ///
    /// The release is split into `count = max(2, round(length / 5pt))` marks whose phase is
    /// anchored to the unclipped segment start `split`, so the last mark ends exactly at the note's
    /// real endpoint. Dashes left of the playhead are skipped only for drawing; they still occupy
    /// their place in the pattern, so a line crossing the playhead keeps a stable dash phase.
    static func releaseDashIntervals(
        length: CGFloat,
        split: CGFloat,
        anchorX: CGFloat,
        width: CGFloat
    ) -> [ClosedRange<CGFloat>] {
        guard length > 0, length.isFinite, width > anchorX else { return [] }
        // Fit at least two marks into a short release.
        let count = max(2, Int((length / dashUnit).rounded()))
        let unit = length / CGFloat(count * 2 - 1)
        guard unit > 0, unit.isFinite else { return [] }
        // First mark that is not entirely left of the playhead (Kotlin `(anchorX - split) / (2 * unit)`
        // truncated toward zero, at least 0).
        let rawFirst = (anchorX - split) / (2 * unit)
        let first: Int
        if rawFirst.isNaN || rawFirst >= Double(count) {
            first = count
        } else if rawFirst <= -1 {
            first = 0
        } else {
            first = Int(rawFirst.rounded(.towardZero))
        }
        guard first < count else { return [] }

        var intervals: [ClosedRange<CGFloat>] = []
        intervals.reserveCapacity(count - first)
        for index in first..<count {
            let x = split + CGFloat(index) * 2 * unit
            if x >= width { break }
            let dashStart = max(x, anchorX)
            let dashEnd = min(x + unit, width)
            guard dashEnd > dashStart else { continue }
            intervals.append(dashStart...dashEnd)
        }
        return intervals
    }

    /// Left of the playhead: live BPM instead of notes that were already judged.
    private static func drawBpmReadout(
        data: ChartAnalysis,
        position: Double,
        anchorX: CGFloat,
        flashColor: Color?,
        colorScheme: ColorScheme,
        textSizes: TextSizes,
        in context: GraphicsContext
    ) {
        let textRight = anchorX - bpmGap
        guard textRight > 0 else { return }

        let captionWidth = ChartTimelineText.width(bpmCaption, size: textSizes.bpmCaption, in: context)
        ChartTimelineText.draw(
            bpmCaption,
            left: textRight - captionWidth,
            baseline: bpmCaptionBaseline,
            size: textSizes.bpmCaption,
            color: ChartTimelineColors.muted(for: colorScheme),
            in: context
        )

        let bpm = data.bpmAt(timeMs: position)
        let value = formatBpm(bpm)
        let valueWidth = ChartTimelineText.width(value, size: textSizes.bpmValue, in: context)
        ChartTimelineText.draw(
            value,
            left: textRight - valueWidth,
            baseline: bpmValueBaseline,
            size: textSizes.bpmValue,
            color: flashColor ?? ChartTimelineColors.active(for: colorScheme),
            in: context
        )
    }

    /// Note dots, chord rings and divisors for every step that is still ahead of the playhead.
    private static func drawSteps(
        data: ChartAnalysis,
        position: Double,
        width: CGFloat,
        xAt: (Double) -> CGFloat,
        textSizes: TextSizes,
        in context: GraphicsContext
    ) {
        let numberGap = max(minimumNumberGap, textSizes.number * numberGapFactor)
        var lastNumberX = -CGFloat.infinity
        var currentTaken = false

        for step in data.steps {
            if step.timeMs < position { continue }
            let x = xAt(step.timeMs)
            if x > width + chordRingRadius { break }
            let kind = step.kind
            let color = ChartTimelineColors.color(for: kind)
            let isCurrent = !currentTaken
            if isCurrent { currentTaken = true }

            context.fill(
                circlePath(x: x, y: dotCenterY, radius: dotRadius),
                with: .color(color)
            )
            if step.noteCount > 1 {
                // Chord: the ring sits outside the fill so the yellow stays readable even on a
                // yellow tap dot.
                context.stroke(
                    circlePath(x: x, y: dotCenterY, radius: chordRingRadius),
                    with: .color(ChartTimelineColors.chordRing),
                    style: StrokeStyle(lineWidth: isCurrent ? currentRingWidth : chordRingWidth)
                )
            } else {
                context.stroke(
                    circlePath(x: x, y: dotCenterY, radius: dotRadius),
                    with: .color(Color.white.opacity(ringAlpha)),
                    style: StrokeStyle(lineWidth: isCurrent ? currentRingWidth : ringWidth)
                )
            }

            if isCurrent || x >= lastNumberX + numberGap {
                ChartTimelineText.drawCentered(
                    formatDivisor(step.divisor),
                    center: CGPoint(x: x, y: dotCenterY),
                    size: textSizes.number,
                    color: ChartTimelineColors.divisorColor(for: kind),
                    in: context
                )
                lastNumberX = x
            }
        }
    }

    private static func circlePath(x: CGFloat, y: CGFloat, radius: CGFloat) -> Path {
        Path(ellipseIn: CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2))
    }

    /// Divisors are whole numbers in practice; keep a decimal only when the chart really uses one.
    static func formatDivisor(_ divisor: Double) -> String {
        let rounded = divisor.rounded()
        return abs(divisor - rounded) < 0.01 ? String(Int(rounded)) : String(divisor)
    }

    /// BPM readout: whole values stay integral, fractional charts keep one decimal.
    static func formatBpm(_ bpm: Double) -> String {
        let rounded = bpm.rounded()
        if abs(bpm - rounded) < 0.05 { return String(Int(rounded)) }
        return String((bpm * 10).rounded() / 10)
    }
}
