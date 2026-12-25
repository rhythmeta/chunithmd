import QuartzCore
import Shared
import SwiftUI
import UIKit

/// The CHUNITHM play stage.
///
/// Fills whatever frame the caller gives it (callers apply the 16:9 aspect ratio). The Metal
/// layer draws the stage image, field, dividers, notes, ribbons and hit effects; a SwiftUI Canvas
/// overlay draws the HUD from the decoded HUD art. `controller.currentPositionMs()` is the
/// displayed time while playing, and `TimelineView(.animation(paused:))` requests one redraw per
/// display frame while playback runs.
struct ChartStageView: View {
    let chart: PreviewChart
    let art: ChartArt
    let settings: ChartPreviewSettings
    let controller: ChartPlaybackController
    let playerName: String
    let playerRating: Double

    var body: some View {
        GeometryReader { _ in
            // Touch the observable position so paused seeks and scrub previews redraw even when
            // the timeline is paused.
            let _ = controller.positionMs
            let _ = controller.isPlaying
            TimelineView(.animation(paused: !controller.isPlaying)) { _ in
                let positionMs = displayedPositionMs()
                let now = Float(max(positionMs, 0))
                let boost: Float = controller.speedBoost > 1 ? Float(controller.speedBoost) : 1
                let effectiveRate = settings.rate * boost
                let scale = settings.speedScale(actualRate: effectiveRate)
                let combo = Int(chart.comboAt(ms: now))
                let score = Int(chart.scoreAt(combo: Int32(combo)))
                let hudState = ChartHudState(
                    title: chart.title,
                    artist: chart.artist,
                    level: chart.level,
                    difficulty: Int(chart.difficulty),
                    speedRow: settings.speedRow,
                    mirror: settings.mirror,
                    combo: combo,
                    score: score,
                    playerName: playerName,
                    playerRating: playerRating
                )
                ZStack {
                    ChartMetalStageView(
                        chart: chart,
                        art: art,
                        settings: settings,
                        positionMs: positionMs,
                        scale: scale
                    )
                    ChartHudOverlay(hud: art.hud, jacket: art.jacket, state: hudState)
                }
            }
        }
        .background(Color.black)
    }

    private func displayedPositionMs() -> Double {
        controller.isPlaying ? controller.currentPositionMs() : controller.positionMs
    }
}

// MARK: - Metal stage

private struct ChartMetalStageView: UIViewRepresentable {
    let chart: PreviewChart
    let art: ChartArt
    let settings: ChartPreviewSettings
    let positionMs: Double
    let scale: Float

    final class Coordinator {
        struct RenderRequest {
            let chart: PreviewChart
            let settings: ChartPreviewSettings
            let positionMs: Double
            let scale: Float
        }

        var renderer: ChartMetalRenderer?
        var artRef: ChartArt?
        private var request: RenderRequest?
        private var deferredRedrawScheduled = false

        func store(_ request: RenderRequest) {
            self.request = request
        }

        /// Draws the last requested frame when the layer has a non-zero drawable size. Returns
        /// false when nothing could be drawn yet (no request, or the view is still unlaid-out).
        @discardableResult
        func renderLastFrame(in view: ChartMetalView) -> Bool {
            let drawableSize = view.metalLayer.drawableSize
            guard let renderer, let request,
                  drawableSize.width >= 1, drawableSize.height >= 1 else { return false }
            renderer.render(
                in: view.metalLayer,
                chart: request.chart,
                now: Float(max(request.positionMs, 0)),
                settings: request.settings,
                scale: request.scale
            )
            return true
        }

        /// Re-renders the last requested frame, e.g. after layout or window attachment. When the
        /// view still has no drawable size (a paused `TimelineView` will not call `updateUIView`
        /// again), one main-queue retry is scheduled.
        func redraw(in view: ChartMetalView) {
            view.syncDrawableSize()
            if renderLastFrame(in: view) { return }
            scheduleDeferredRedraw(in: view)
        }

        private func scheduleDeferredRedraw(in view: ChartMetalView) {
            guard !deferredRedrawScheduled else { return }
            deferredRedrawScheduled = true
            Task { @MainActor [weak self, weak view] in
                guard let self, let view else { return }
                self.deferredRedrawScheduled = false
                view.syncDrawableSize()
                _ = self.renderLastFrame(in: view)
            }
        }
    }

    func makeCoordinator() -> Coordinator {
        Coordinator()
    }

    func makeUIView(context: Context) -> ChartMetalView {
        let view = ChartMetalView()
        let coordinator = context.coordinator
        coordinator.artRef = art
        if let renderer = ChartMetalRenderer(art: art) {
            coordinator.renderer = renderer
            view.metalLayer.device = renderer.device
        }
        // The paused TimelineView will not call updateUIView again, so layout changes and window
        // attachment must be able to redraw the last requested frame themselves.
        view.onNeedsRedraw = { [weak view, weak coordinator] in
            guard let view, let coordinator else { return }
            coordinator.redraw(in: view)
        }
        return view
    }

    func updateUIView(_ uiView: ChartMetalView, context: Context) {
        let coordinator = context.coordinator
        if coordinator.artRef !== art {
            coordinator.artRef = art
            coordinator.renderer = ChartMetalRenderer(art: art)
            uiView.metalLayer.device = coordinator.renderer?.device
        }
        coordinator.store(
            Coordinator.RenderRequest(
                chart: chart, settings: settings, positionMs: positionMs, scale: scale
            )
        )
        // First calls can arrive before the backing layer has a drawable size; keep the request
        // and retry on the next main-queue turn / from layoutSubviews / didMoveToWindow.
        coordinator.redraw(in: uiView)
    }
}

/// Hosts a `CAMetalLayer` directly so frames are rendered synchronously from `updateUIView`,
/// driven by the enclosing `TimelineView` (no display link or delegate isolation needed).
private final class ChartMetalView: UIView {
    override static var layerClass: AnyClass { CAMetalLayer.self }

    /// Set by the representable to redraw the last requested frame after layout or attachment.
    var onNeedsRedraw: (() -> Void)?

    var metalLayer: CAMetalLayer {
        // swiftlint:disable:next force_cast
        layer as! CAMetalLayer
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        configure()
    }

    required init?(coder: NSCoder) {
        super.init(coder: coder)
        configure()
    }

    private func configure() {
        backgroundColor = .black
        isOpaque = true
        isUserInteractionEnabled = false
        metalLayer.isOpaque = true
        metalLayer.pixelFormat = .bgra8Unorm
        metalLayer.framebufferOnly = true
        metalLayer.contentsGravity = .resize
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        if syncDrawableSize() { onNeedsRedraw?() }
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        // Once attached, the window's screen scale is available for a correct drawable size.
        if window != nil, syncDrawableSize() { onNeedsRedraw?() }
    }

    private var displayScale: CGFloat {
        if let window { return max(window.screen.scale, 1) }
        if traitCollection.displayScale > 0 { return traitCollection.displayScale }
        return max(contentScaleFactor, 1)
    }

    /// Returns true when the layer's drawable size or content scale changed.
    @discardableResult
    func syncDrawableSize() -> Bool {
        let scale = displayScale
        let width = bounds.width * scale
        let height = bounds.height * scale
        guard width >= 1, height >= 1 else { return false }
        let target = CGSize(width: width.rounded(), height: height.rounded())
        var changed = false
        if metalLayer.drawableSize != target {
            metalLayer.drawableSize = target
            changed = true
        }
        if metalLayer.contentsScale != scale {
            metalLayer.contentsScale = scale
            changed = true
        }
        return changed
    }
}

// MARK: - HUD overlay

private struct ChartHudOverlay: View {
    let hud: HudArt
    let jacket: CGImage?
    let state: ChartHudState

    @State private var renderer: ChartHudRenderer?
    @State private var boundHud: ObjectIdentifier?

    var body: some View {
        Canvas(opaque: false, rendersAsynchronously: false) { context, size in
            let active: ChartHudRenderer
            if let renderer, boundHud == ObjectIdentifier(hud) {
                active = renderer
            } else {
                active = ChartHudRenderer(hud: hud, jacket: jacket)
            }
            active.draw(in: context, size: size, state: state)
        }
        .allowsHitTesting(false)
        .onAppear { syncRenderer() }
        .onChange(of: ObjectIdentifier(hud)) { _, _ in syncRenderer() }
        .onChange(of: jacket.map { ObjectIdentifier($0) }) { _, _ in syncRenderer() }
    }

    private func syncRenderer() {
        renderer = ChartHudRenderer(hud: hud, jacket: jacket)
        boundHud = ObjectIdentifier(hud)
    }
}
