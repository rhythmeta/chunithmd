import SwiftUI

/// Play/pause, measure stepping and the SFX mute toggle below the stage.
struct ChartPreviewTransport: View {
    let isPlaying: Bool
    /// False while the selected track is still being prepared; the transport waits for the music
    /// (or for the silent fallback) rather than starting on a stale clock.
    let enabled: Bool
    let sfxMuted: Bool
    let onTogglePlay: () -> Void
    let onToggleSfx: () -> Void
    let onPreviousMeasure: () -> Void
    let onNextMeasure: () -> Void

    var body: some View {
        HStack(spacing: 16) {
            Button(action: onPreviousMeasure) {
                Image(systemName: "chevron.left")
                    .font(.title3)
                    .frame(width: 44, height: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .disabled(!enabled)
            .opacity(enabled ? 1 : 0.4)
            .accessibilityLabel(tr("上一小节"))
            .accessibilityIdentifier("chart-preview-previous-measure")

            Button(action: onTogglePlay) {
                Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                    .font(.title2)
                    .frame(width: 44, height: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .disabled(!enabled)
            .opacity(enabled ? 1 : 0.4)
            .accessibilityLabel(Text(isPlaying ? tr("暂停") : tr("播放")))
            .accessibilityIdentifier("chart-preview-play")

            Button(action: onNextMeasure) {
                Image(systemName: "chevron.right")
                    .font(.title3)
                    .frame(width: 44, height: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .disabled(!enabled)
            .opacity(enabled ? 1 : 0.4)
            .accessibilityLabel(tr("下一小节"))
            .accessibilityIdentifier("chart-preview-next-measure")

            Spacer(minLength: 8)

            Button(action: onToggleSfx) {
                Image(systemName: sfxMuted ? "speaker.slash.fill" : "speaker.wave.2.fill")
                    .font(.body)
                    .frame(width: 44, height: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(sfxMuted ? tr("开启打击音效") : tr("关闭打击音效")))
            .accessibilityIdentifier("chart-preview-sfx")
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 4)
    }
}
