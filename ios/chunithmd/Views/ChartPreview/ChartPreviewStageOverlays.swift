import SwiftUI

/// Stage overlay shared by the inline page and the fullscreen player: a spinner while the chart
/// art or the music track is still loading, and a play badge while the chart is paused.
struct ChartPreviewStageOverlay: View {
    let waitingForStage: Bool
    let waitingForAudio: Bool
    let isPlaying: Bool
    let onTogglePlay: () -> Void

    var body: some View {
        if waitingForStage {
            loading(chart: true)
        } else if waitingForAudio {
            loading(chart: false)
        } else if !isPlaying {
            Button(action: onTogglePlay) {
                Image(systemName: "play.fill")
                    .font(.title)
                    .foregroundStyle(.white)
                    .frame(width: 64, height: 64)
                    .background(.black.opacity(0.45), in: .circle)
                    .contentShape(.circle)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(tr("播放"))
            .accessibilityIdentifier("chart-preview-stage-play")
        }
    }

    private func loading(chart: Bool) -> some View {
        VStack(spacing: 10) {
            ProgressView()
                .progressViewStyle(.circular)
                .tint(.white)
                .frame(width: 64, height: 64)
                .background(.black.opacity(0.45), in: .circle)
            Text(chart ? tr("正在加载谱面…") : tr("正在加载音乐…"))
                .font(.footnote)
                .foregroundStyle(.white)
        }
        .allowsHitTesting(false)
        .accessibilityElement(children: .combine)
    }
}

/// Streaming music download percentage and transfer rate, shown at the stage's bottom-left like
/// maimaid and Android. Plain white text so the stage stays readable through it.
struct ChartMusicDownloadOverlay: View {
    let progress: ChartDownloadProgress

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(tr("{0}%", progress.percent))
            Text(tr("{0}/s", formattedRate))
        }
        .font(.caption2.weight(.bold))
        .foregroundStyle(.white)
        .shadow(color: .black.opacity(0.6), radius: 1, y: 1)
        .allowsHitTesting(false)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("chart-preview-download-progress")
    }

    private var formattedRate: String {
        Int64(max(progress.bytesPerSecond, 0)).formatted(.byteCount(style: .file))
    }
}

/// Gold `1.5X` badge shown while the hold-to-boost speed is active. Anchored to the same
/// proportional spot as Android: right-aligned under the right-hand HUD block.
struct ChartSpeedBoostBadge: View {
    var body: some View {
        GeometryReader { proxy in
            let width = proxy.size.width
            let height = proxy.size.height
            Text(verbatim: ChartPreviewTiming.boostLabel)
                .font(.system(size: max(8, width * 0.03), weight: .bold))
                .foregroundStyle(Color(red: 1, green: 215.0 / 255.0, blue: 0))
                .shadow(
                    color: Color.black.opacity(0.75),
                    radius: 0,
                    x: width * 0.0033,
                    y: width * 0.0033
                )
                .padding(.top, height * (182.0 / 1080.0) + 6)
                .padding(.trailing, width * (69.0 / 1920.0))
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// Stage fullscreen toggle: expands from the inline page, exits from the fullscreen player.
struct ChartFullscreenButton: View {
    let expanded: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: expanded ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right")
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(.white)
                .frame(width: 36, height: 36)
                .background(.black.opacity(0.38), in: .circle)
                .contentShape(.circle)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(expanded ? tr("退出全屏") : tr("全屏播放")))
        .accessibilityIdentifier(expanded ? "chart-preview-fullscreen-exit" : "chart-preview-fullscreen")
    }
}
