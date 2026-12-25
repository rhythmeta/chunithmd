import SwiftUI
import Shared

/// Stacked note-density strip with a seekable playhead: the SwiftUI port of the Android
/// `ChartDensityTimeline` and the reference iOS density timeline.
///
/// Bars are stacked bottom-up in note-family order (tap, hold, slide, air, flick) on a 30 s grid.
/// Dragging or tapping anywhere on the strip seeks, mirroring the Kotlin pointer handler:
/// touch-down calls `onScrubStart`, every position (including the down position) calls `onScrub`,
/// and releasing or cancelling calls `onScrubEnd` exactly once. A plain tap therefore reports
/// start, scrub and end in order, so the strip seeks even if the caller only moves the playhead
/// on `onScrub`.
struct ChartDensityTimeline: View {
    /// Strip height; the Android widget is `52.dp` tall.
    static let height: CGFloat = 52

    let data: ChartDensityData
    let positionMs: Double
    let onScrubStart: (Double) -> Void
    let onScrub: (Double) -> Void
    let onScrubEnd: () -> Void
    /// Disables seeking, for example while the audio is still loading.
    let enabled: Bool
    /// Fullscreen presentation: labels and grid turn white for the dark stage backdrop.
    let onDarkBackground: Bool

    @Environment(\.colorScheme) private var colorScheme
    /// Strip width, needed to turn a touch position into chart time. `Canvas` has no size outside
    /// its renderer, so the gesture reads it from the layout pass instead of a `GeometryReader`.
    @State private var width: CGFloat = 0
    @State private var isScrubbing = false
    /// Mirrors the in-flight drag so a gesture that is cancelled still ends the scrub;
    /// `DragGesture` has no cancellation callback.
    @GestureState private var isDragging = false
    /// The Android labels are `9.sp` / `10.sp` and follow the system font scale.
    @ScaledMetric(relativeTo: .caption2) private var labelFontSize: CGFloat = 9
    @ScaledMetric(relativeTo: .caption2) private var badgeFontSize: CGFloat = 10

    init(
        data: ChartDensityData,
        positionMs: Double,
        onScrubStart: @escaping (Double) -> Void,
        onScrub: @escaping (Double) -> Void,
        onScrubEnd: @escaping () -> Void,
        enabled: Bool = true,
        onDarkBackground: Bool = false
    ) {
        self.data = data
        self.positionMs = positionMs
        self.onScrubStart = onScrubStart
        self.onScrub = onScrub
        self.onScrubEnd = onScrubEnd
        self.enabled = enabled
        self.onDarkBackground = onDarkBackground
    }

    var body: some View {
        if data.buckets.isEmpty {
            EmptyView()
        } else {
            let labelSize = labelFontSize
            let badgeSize = badgeFontSize
            let scheme = colorScheme
            Canvas { context, size in
                ChartDensityPainter.draw(
                    data: data,
                    positionMs: positionMs,
                    labelFontSize: labelSize,
                    badgeFontSize: badgeSize,
                    colorScheme: scheme,
                    onDarkBackground: onDarkBackground,
                    in: context,
                    size: size
                )
            }
            .frame(maxWidth: .infinity)
            .frame(height: Self.height)
            .contentShape(.rect)
            .onGeometryChange(for: CGFloat.self) { proxy in
                proxy.size.width
            } action: { newWidth in
                width = newWidth
            }
            .gesture(scrubGesture())
            .onChange(of: isDragging) { wasDragging, dragging in
                if wasDragging, !dragging {
                    finishScrub()
                }
            }
            .onChange(of: enabled) { _, isEnabled in
                if !isEnabled {
                    finishScrub()
                }
            }
            .accessibilityElement()
            .accessibilityLabel(Text(tr("谱面预览")))
            .accessibilityValue(Text(verbatim: ChartDensityPainter.timeText(clampedPosition)))
        }
    }

    /// Playhead position clamped to the chart, as the painter clamps it.
    private var clampedPosition: Double {
        guard data.durationMs > 0 else { return 0 }
        return min(max(positionMs, 0), data.durationMs)
    }

    /// Port of `Modifier.pointerInput { awaitEachGesture { ... } }`. `minimumDistance: 0` starts
    /// the gesture on touch-down like `awaitFirstDown`.
    private func scrubGesture() -> some Gesture {
        DragGesture(minimumDistance: 0)
            .updating($isDragging) { _, dragging, _ in
                dragging = true
            }
            .onChanged { value in
                guard enabled, data.durationMs > 0, width > 0 else { return }
                if isScrubbing {
                    onScrub(seekTime(forX: value.location.x))
                } else {
                    isScrubbing = true
                    // Report the down position first, then the current position, so a tap that
                    // never moves still delivers a seek value through `onScrub`.
                    onScrubStart(seekTime(forX: value.startLocation.x))
                    onScrub(seekTime(forX: value.location.x))
                }
            }
            .onEnded { value in
                if !isScrubbing, enabled, data.durationMs > 0, width > 0 {
                    // A tap that never delivered a drag update still seeks: start -> scrub -> end.
                    isScrubbing = true
                    onScrubStart(seekTime(forX: value.startLocation.x))
                    onScrub(seekTime(forX: value.location.x))
                }
                finishScrub()
            }
    }

    /// Kotlin `seek(x) = (x / size.width).coerceIn(0, 1) * durationMs`.
    private func seekTime(forX positionX: CGFloat) -> Double {
        let fraction = min(max(positionX / width, 0), 1)
        return Double(fraction) * data.durationMs
    }

    /// Ends an in-flight scrub exactly once, whether the drag finished or was cancelled.
    private func finishScrub() {
        guard isScrubbing else { return }
        isScrubbing = false
        onScrubEnd()
    }
}

// MARK: - Density painter

/// Canvas drawing of the density strip, a 1:1 port of the Android widget's `Canvas` block.
nonisolated enum ChartDensityPainter {
    /// Grid line and time-label interval, `markerIntervalMs` in Kotlin.
    static let markerIntervalMs: Double = 30_000
    static let barsTop: CGFloat = 14
    static let barsHeight: CGFloat = 32
    /// Bars grow upwards from this line (`barsTop + barsHeight`).
    static var barsBottom: CGFloat { barsTop + barsHeight }
    static let markerTop: CGFloat = 12
    static let labelBaseline: CGFloat = 10
    static let minBarHeight: CGFloat = 2
    static let minBarWidth: CGFloat = 1
    static let gridLineWidth: CGFloat = 1
    static let gridDash: [CGFloat] = [2, 2]
    static let playheadWidth: CGFloat = 2
    static let badgeHeight: CGFloat = 16
    static let badgeTextPadding: CGFloat = 8
    static let badgeCornerRadius: CGFloat = 4

    /// Stack order, bottom-up: tap, hold, slide, air, flick.
    static let barColors: [ChartRGBAColor] = ChartTimelineColors.densityStack

    static func draw(
        data: ChartDensityData,
        positionMs: Double,
        labelFontSize: CGFloat,
        badgeFontSize: CGFloat,
        colorScheme: ColorScheme,
        onDarkBackground: Bool,
        in context: GraphicsContext,
        size: CGSize
    ) {
        let width = size.width
        let height = size.height
        let duration = data.durationMs
        guard width > 0, height > 0, duration > 0, duration.isFinite else { return }

        let primary = ChartTimelineColors.primary(for: colorScheme)
        let muted = ChartTimelineColors.muted(for: colorScheme, onDarkBackground: onDarkBackground)
        let grid = ChartTimelineColors.densityGrid(for: colorScheme, onDarkBackground: onDarkBackground)

        drawTimeGrid(durationMs: duration, width: width, height: height, color: grid, in: context)
        drawBars(data, width: width, in: context)
        drawTimeLabels(durationMs: duration, width: width, fontSize: labelFontSize, color: muted, in: context)
        drawPlayhead(
            data: data,
            positionMs: positionMs,
            width: width,
            height: height,
            fontSize: badgeFontSize,
            primary: primary,
            in: context
        )
    }

    /// `m:ss` chart time, the Kotlin `formatDensityTime`.
    static func timeText(_ timeMs: Double) -> String {
        let totalSeconds = max(Int(timeMs / 1000), 0)
        let minutes = totalSeconds / 60
        let seconds = totalSeconds % 60
        // Zero-padded by hand so the label keeps ASCII digits in every locale, like `padStart`.
        return "\(minutes):\(seconds < 10 ? "0" : "")\(seconds)"
    }

    /// 30 s grid lines behind the bars.
    private static func drawTimeGrid(
        durationMs: Double,
        width: CGFloat,
        height: CGFloat,
        color: Color,
        in context: GraphicsContext
    ) {
        var path = Path()
        var markerMs = markerIntervalMs
        while markerMs < durationMs {
            let lineX = CGFloat(markerMs / durationMs) * width
            path.move(to: CGPoint(x: lineX, y: markerTop))
            path.addLine(to: CGPoint(x: lineX, y: height))
            markerMs += markerIntervalMs
        }
        guard !path.isEmpty else { return }
        context.stroke(
            path,
            with: .color(color),
            style: StrokeStyle(lineWidth: gridLineWidth, dash: gridDash)
        )
    }

    /// Stacked bars, bottom-up: tap, hold, slide, air, flick.
    ///
    /// The geometry is accumulated into one path per note type, the same idea as the Android
    /// widget's `DensityBarPaths`: hundreds of per-bar draws were the frame-time hotspot there,
    /// and five fills keep the per-frame cost flat.
    private static func drawBars(_ data: ChartDensityData, width: CGFloat, in context: GraphicsContext) {
        let duration = data.durationMs
        let maxCount = Double(data.maxCount)
        guard duration > 0, maxCount > 0 else { return }
        let bucketMs = ChartDensityData.companion.BUCKET_MS
        let bucketWidth = max(minBarWidth, CGFloat(bucketMs / duration) * width)
        var paths = [Path](repeating: Path(), count: barColors.count)
        for bucket in data.buckets {
            let total = bucket.total
            guard total > 0 else { continue }
            let left = CGFloat(bucket.startMs / duration) * width
            let barHeight = max(minBarHeight, CGFloat(Double(total) / maxCount) * barsHeight)
            let segments = [bucket.tap, bucket.hold, bucket.slide, bucket.air, bucket.flick]
            var stackBottom = barsBottom
            for index in segments.indices {
                let count = segments[index]
                guard count > 0 else { continue }
                let segmentHeight = barHeight * CGFloat(count) / CGFloat(total)
                paths[index].addRect(
                    CGRect(x: left, y: stackBottom - segmentHeight, width: bucketWidth, height: segmentHeight)
                )
                stackBottom -= segmentHeight
            }
        }
        for index in barColors.indices where !paths[index].isEmpty {
            context.fill(paths[index], with: .color(barColors[index].color))
        }
    }

    /// Time labels, edge-clamped like the reference: the first label is left-aligned, the last one
    /// right-aligned, everything in between is centred on its grid line.
    private static func drawTimeLabels(
        durationMs: Double,
        width: CGFloat,
        fontSize: CGFloat,
        color: Color,
        in context: GraphicsContext
    ) {
        var labelMs = 0.0
        while labelMs <= durationMs {
            let text = timeText(labelMs)
            let textWidth = ChartTimelineText.width(text, size: fontSize, in: context)
            let labelX: CGFloat
            if labelMs == 0 {
                labelX = 0
            } else if labelMs >= durationMs {
                labelX = width - textWidth
            } else {
                labelX = CGFloat(labelMs / durationMs) * width - textWidth / 2
            }
            ChartTimelineText.draw(
                text,
                left: labelX,
                baseline: labelBaseline,
                size: fontSize,
                color: color,
                in: context
            )
            labelMs += markerIntervalMs
        }
    }

    /// Playhead line plus its current-time badge, clamped to the strip.
    private static func drawPlayhead(
        data: ChartDensityData,
        positionMs: Double,
        width: CGFloat,
        height: CGFloat,
        fontSize: CGFloat,
        primary: Color,
        in context: GraphicsContext
    ) {
        let duration = data.durationMs
        guard duration > 0 else { return }
        let playhead = min(max(positionMs, 0), duration)
        let playheadX = CGFloat(playhead / duration) * width

        var line = Path()
        line.move(to: CGPoint(x: playheadX, y: markerTop))
        line.addLine(to: CGPoint(x: playheadX, y: height))
        context.stroke(
            line,
            with: .color(primary),
            style: StrokeStyle(lineWidth: playheadWidth, lineCap: .butt)
        )

        let text = timeText(playhead)
        let textWidth = ChartTimelineText.width(text, size: fontSize, in: context)
        let badgeWidth = textWidth + badgeTextPadding
        let badgeLeft = min(max(playheadX - badgeWidth / 2, 0), max(width - badgeWidth, 0))
        let badge = Path(
            roundedRect: CGRect(x: badgeLeft, y: 0, width: badgeWidth, height: badgeHeight),
            cornerRadius: badgeCornerRadius
        )
        context.fill(badge, with: .color(primary))
        ChartTimelineText.drawCentered(
            text,
            center: CGPoint(x: badgeLeft + badgeWidth / 2, y: badgeHeight / 2),
            size: fontSize,
            color: ChartTimelineColors.onPrimary,
            in: context
        )
    }
}

// MARK: - Timeline text

/// Small text drawing shared by both timeline canvases.
///
/// `GraphicsContext` only places text by anchor, while the Android widgets place it by baseline
/// (`drawText(text, x, baselineY, paint)`), so these helpers resolve the text first, measure it,
/// and offset the draw by its first baseline to land the glyphs on the same rows as the reference.
nonisolated enum ChartTimelineText {
    /// Generous single-line proposal for measurement; both widgets only draw short labels.
    private static let measurementBox = CGSize(width: 4096, height: 4096)

    /// Width of `text`, the equivalent of Android `Paint.measureText`.
    static func width(_ text: String, size: CGFloat, in context: GraphicsContext) -> CGFloat {
        context.resolve(makeText(text, size: size)).measure(in: measurementBox).width
    }

    /// Draws `text` with its baseline on `baseline` and its left edge on `left`.
    static func draw(
        _ text: String,
        left: CGFloat,
        baseline: CGFloat,
        size: CGFloat,
        color: Color,
        in context: GraphicsContext
    ) {
        var resolved = context.resolve(makeText(text, size: size))
        resolved.shading = .color(color)
        let firstBaseline = resolved.firstBaseline(in: measurementBox)
        context.draw(resolved, at: CGPoint(x: left, y: baseline - firstBaseline), anchor: .topLeading)
    }

    /// Draws `text` centred on `center`, for the places where the Android paint is centre-aligned.
    static func drawCentered(
        _ text: String,
        center: CGPoint,
        size: CGFloat,
        color: Color,
        in context: GraphicsContext
    ) {
        var resolved = context.resolve(makeText(text, size: size))
        resolved.shading = .color(color)
        context.draw(resolved, at: center, anchor: .center)
    }

    private static func makeText(_ text: String, size: CGFloat) -> Text {
        // `verbatim:` because these strings are chart data (times, divisors) or invariant labels.
        Text(verbatim: text).font(.system(size: size))
    }
}
