import SwiftUI

/// Fullscreen-stage gestures on the chart stage:
/// - tap: reveal the fullscreen density timeline for 2.5 seconds (via `onSingleTap` / `reveal`),
/// - double-tap: play/pause,
/// - long-press (0.35 s): hold a 1.5× speed boost while the chart is playing,
/// - horizontal drag: seek proportional to the stage width, restoring the prior play state on
///   release (`beginScrub` / `scrub` / `endScrub` on the playback controller).
///
/// The inline page leaves `enabled` true regardless of the "disable fullscreen gestures" setting;
/// only the fullscreen player turns gestures off. Whether a track is pending is decided by the
/// caller through `enabled`.
struct ChartStageGestures: ViewModifier {
    let controller: ChartPlaybackController
    let enabled: Bool
    let toggle: () -> Void
    let boost: (Bool) -> Void
    /// Called when a horizontal drag starts, to reveal the fullscreen timeline.
    var reveal: () -> Void = {}
    /// Called on a single tap. The inline page leaves this empty; fullscreen reveals the timeline.
    var onSingleTap: () -> Void = {}
    /// Fullscreen drags are measured against the 16:9 stage width, not the full letterboxed frame.
    var seekWidth: CGFloat? = nil

    @State private var measuredWidth: CGFloat = 0
    @State private var origin: Double?
    @State private var vertical = false
    @GestureState private var dragging = false
    @GestureState private var holding = false

    private var width: CGFloat { seekWidth ?? measuredWidth }

    func body(content: Content) -> some View {
        let taps = TapGesture(count: 2).exclusively(before: TapGesture())
            .onEnded { result in
                switch result {
                case .first:
                    reveal()
                    toggle()
                case .second:
                    onSingleTap()
                }
            }
        let hold = LongPressGesture(minimumDuration: 0.35)
            .sequenced(before: DragGesture(minimumDistance: 0))
            .updating($holding) { value, active, _ in
                if case .second(true, _) = value { active = true }
            }
        let drag = DragGesture(minimumDistance: 12)
            .updating($dragging) { _, active, _ in active = true }
            .onChanged(scrub)
            .onEnded { _ in finish() }

        content
            .contentShape(.rect)
            .onGeometryChange(for: CGFloat.self, of: { $0.size.width }, action: { measuredWidth = $0 })
            .simultaneousGesture(taps, isEnabled: enabled)
            .simultaneousGesture(hold, isEnabled: enabled)
            .simultaneousGesture(drag, isEnabled: enabled)
            .onChange(of: holding) { _, active in
                boost(active && controller.isPlaying && !controller.isScrubbing)
            }
            .onChange(of: dragging) { _, active in
                if !active { finish() }
            }
            .onChange(of: controller.isPlaying) { _, playing in
                if !playing { boost(false) }
            }
            .onChange(of: controller.isScrubbing) { _, scrubbing in
                if scrubbing { boost(false) }
            }
            .onChange(of: enabled) { _, active in
                if !active {
                    boost(false)
                    finish()
                }
            }
            .onDisappear {
                finish()
                boost(false)
            }
    }

    private func scrub(_ value: DragGesture.Value) {
        guard enabled, !vertical, !holding, width > 0 else { return }
        if origin == nil {
            guard abs(value.translation.width) > abs(value.translation.height) else {
                vertical = true
                return
            }
            guard !controller.isScrubbing else { return }
            origin = controller.currentPositionMs()
            controller.beginScrub()
            reveal()
        }
        if let origin {
            controller.scrub(to: origin + Double(value.translation.width / width) * controller.durationMs)
        }
    }

    private func finish() {
        vertical = false
        guard origin != nil else { return }
        origin = nil
        controller.endScrub()
    }
}
