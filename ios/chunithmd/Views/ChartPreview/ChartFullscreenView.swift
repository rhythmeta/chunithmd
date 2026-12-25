import SwiftUI
import UIKit
import Shared

/// Fullscreen chart playback, drawn in place over the page so the chart, transport state and audio
/// session stay alive underneath. The layout is always a landscape rectangle: on a portrait screen
/// it is rotated 90° (like maimaid's rotated player) and on a landscape screen it is upright, so
/// the 16:9 stage fills the limiting dimension without ever being cropped.
///
/// The parent owns the audio/playback controller and the shared `boosted` state; this view only
/// renders the stage, overlays, the revealed density timeline and the fullscreen gesture set.
struct ChartFullscreenView: View {
    let chart: PreviewChart
    let art: ChartArt
    let analysis: ChartAnalysis
    let settings: ChartPreviewSettings
    let controller: ChartPlaybackController
    let playerName: String
    let playerRating: Double
    let audioPending: Bool
    let downloadProgress: ChartDownloadProgress?
    let boosted: Bool
    let toggle: () -> Void
    let boost: (Bool) -> Void
    let exit: () -> Void

    /// Rotation direction while the host is portrait, mirrored to the last landscape orientation
    /// the device reported, so the stage turns with the user rather than against them.
    @State private var reversed = UIDevice.current.orientation == .landscapeRight
    /// Incremented by every reveal; `0` means the fullscreen density timeline is hidden.
    @State private var revealCount = 0

    private var gesturesAllowed: Bool { !settings.disableFullscreenGestures }
    private var canInteract: Bool { gesturesAllowed && !audioPending }
    private var timelineVisible: Bool { gesturesAllowed && (revealCount != 0 || controller.isScrubbing) }

    var body: some View {
        GeometryReader { proxy in
            let safe = proxy.safeAreaInsets
            let size = CGSize(
                width: proxy.size.width + safe.leading + safe.trailing,
                height: proxy.size.height + safe.top + safe.bottom
            )
            let layout = ChartFullscreenLayout(
                size: size,
                top: safe.top,
                bottom: safe.bottom,
                left: safe.leading,
                right: safe.trailing,
                reversed: reversed
            )
            let stageSize = layout.stageSize
            ZStack {
                ZStack {
                    Color.black
                    stage(size: stageSize)
                        .frame(width: stageSize.width, height: stageSize.height)
                }
                .modifier(ChartStageGestures(
                    controller: controller,
                    enabled: canInteract,
                    toggle: toggle,
                    boost: boost,
                    reveal: reveal,
                    onSingleTap: toggleTimeline,
                    seekWidth: stageSize.width
                ))
            }
            .overlay(alignment: .bottom) {
                bottomBar(layout: layout)
            }
            .frame(width: layout.width, height: layout.height)
            .rotationEffect(.degrees(layout.rotation))
            .position(x: size.width / 2 - safe.leading, y: size.height / 2 - safe.top)
        }
        .background(.black, ignoresSafeAreaEdges: .all)
        .environment(\.colorScheme, .dark)
        .task(id: controller.isScrubbing ? 0 : revealCount) {
            guard revealCount != 0, !controller.isScrubbing else { return }
            do {
                try await Task.sleep(for: .milliseconds(ChartPreviewTiming.timelineRevealMs))
            } catch {
                return
            }
            withAnimation(.easeOut(duration: 0.2)) { revealCount = 0 }
        }
        .task {
            let device = UIDevice.current
            device.beginGeneratingDeviceOrientationNotifications()
            defer { device.endGeneratingDeviceOrientationNotifications() }
            for await _ in NotificationCenter.default.notifications(named: UIDevice.orientationDidChangeNotification)
                where device.orientation.isLandscape {
                reversed = device.orientation == .landscapeRight
            }
        }
        .onDisappear { controller.endScrub() }
        .accessibilityAction(.escape, exit)
    }

    // MARK: - Stage

    private func stage(size: CGSize) -> some View {
        ChartStageView(
            chart: chart,
            art: art,
            settings: settings,
            controller: controller,
            playerName: playerName,
            playerRating: playerRating
        )
        .frame(width: size.width, height: size.height)
        .background(Color.black)
        .overlay {
            ChartPreviewStageOverlay(
                waitingForStage: false,
                waitingForAudio: audioPending,
                isPlaying: controller.isPlaying || controller.isScrubbing,
                onTogglePlay: { toggle() }
            )
        }
        .overlay(alignment: .bottomLeading) {
            if audioPending, revealCount == 0, !controller.isScrubbing,
               let progress = downloadProgress {
                ChartMusicDownloadOverlay(progress: progress)
                    .padding(.leading, 12)
                    .padding(.bottom, 34)
            }
        }
        .overlay(alignment: .topTrailing) {
            if boosted {
                ChartSpeedBoostBadge()
            }
        }
    }

    // MARK: - Bottom bar (revealed density timeline + exit button)

    private func bottomBar(layout: ChartFullscreenLayout) -> some View {
        HStack(alignment: .bottom, spacing: 8) {
            if timelineVisible {
                ChartDensityTimeline(
                    data: analysis.density,
                    positionMs: controller.positionMs,
                    onScrubStart: { position in
                        reveal()
                        controller.beginScrub()
                        controller.scrub(to: position)
                    },
                    onScrub: { position in controller.scrub(to: position) },
                    onScrubEnd: { controller.endScrub() },
                    enabled: canInteract,
                    onDarkBackground: true
                )
                .accessibilityIdentifier("chart-preview-fullscreen-density")
                .transition(.opacity)
            } else {
                Spacer(minLength: 0)
            }
            ChartFullscreenButton(expanded: true, action: exit)
        }
        .padding(.leading, layout.leading)
        .padding(.trailing, layout.trailing)
        .padding(.bottom, 10 + layout.bottomInset)
        .background {
            if timelineVisible {
                LinearGradient(
                    colors: [.clear, .black.opacity(0.72), .black.opacity(0.9)],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .allowsHitTesting(false)
            }
        }
    }

    private func toggleTimeline() {
        guard canInteract, !controller.isScrubbing else { return }
        withAnimation(.easeOut(duration: 0.2)) {
            revealCount = revealCount == 0 ? 1 : 0
        }
    }

    private func reveal() {
        guard canInteract else { return }
        revealCount += 1
    }
}

/// Fullscreen geometry: a landscape logical frame (rotated in portrait) with safe-area-aware
/// margins, and the largest 16:9 stage that fits inside it.
nonisolated struct ChartFullscreenLayout {
    static let margin: CGFloat = 12
    let width: CGFloat
    let height: CGFloat
    let leading: CGFloat
    let trailing: CGFloat
    let rotation: Double
    let bottomInset: CGFloat

    init(size: CGSize, top: CGFloat, bottom: CGFloat, left: CGFloat, right: CGFloat, reversed: Bool) {
        let portrait = size.height > size.width
        width = max(size.width, size.height)
        height = min(size.width, size.height)
        rotation = portrait ? (reversed ? -90 : 90) : 0
        leading = Self.margin + (portrait ? (reversed ? bottom : top) : left)
        trailing = Self.margin + (portrait ? (reversed ? top : bottom) : right)
        bottomInset = portrait ? 0 : bottom
    }

    /// Largest 16:9 stage fitted inside the logical frame without cropping.
    var stageSize: CGSize {
        let stageWidth = min(width, height * 16.0 / 9.0)
        return CGSize(width: stageWidth, height: stageWidth * 9.0 / 16.0)
    }
}
