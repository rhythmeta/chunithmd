import SwiftUI

struct LevelRangeSlider: View {
    @Binding var lower: Double
    @Binding var upper: Double
    let active: Bool

    @GestureState private var dragging = false
    @State private var dragTarget: DragTarget?
    private let range = 1.0...16.0
    private let thumbRadius: CGFloat = 12

    private enum DragTarget {
        case lower
        case upper
        case ignored
    }

    var body: some View {
        GeometryReader { geometry in
            let trackWidth = max(1, geometry.size.width - 2 * thumbRadius)
            let low = position(lower, width: trackWidth)
            let high = position(upper, width: trackWidth)
            ZStack(alignment: .leading) {
                Capsule().fill(.primary.opacity(0.1)).frame(width: trackWidth, height: 4)
                Capsule().fill(active ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary.opacity(0.35)))
                    .frame(width: max(0, high - low), height: 4)
                    .offset(x: low)
                thumb.offset(x: low - thumbRadius)
                thumb.offset(x: high - thumbRadius)
            }
            .padding(.horizontal, thumbRadius)
            .frame(maxWidth: .infinity, minHeight: 44, maxHeight: 44, alignment: .leading)
            .contentShape(.rect)
            .simultaneousGesture(drag(width: trackWidth))
            .simultaneousGesture(SpatialTapGesture().onEnded { event in
                guard active else { return }
                let value = value(at: event.location.x, width: trackWidth)
                update(closestThumb(to: value), to: value)
            })
        }
        .frame(height: 44)
        .onChange(of: dragging) { _, isDragging in
            if !isDragging { dragTarget = nil }
        }
        .accessibilityRepresentation {
            VStack {
                Slider(value: Binding(get: { lower }, set: { update(.lower, to: $0) }), in: range, step: 0.1) {
                    Text(tr("最低定数"))
                }
                Slider(value: Binding(get: { upper }, set: { update(.upper, to: $0) }), in: range, step: 0.1) {
                    Text(tr("最高定数"))
                }
            }
        }
    }

    private var thumb: some View {
        Circle().fill(.white)
            .frame(width: 2 * thumbRadius, height: 2 * thumbRadius)
            .opacity(active ? 1 : 0.6)
            .shadow(radius: 2, y: 1)
    }

    private func drag(width: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 8)
            .updating($dragging) { _, state, _ in state = true }
            .onChanged { event in
                guard active else { return }
                if dragTarget == nil {
                    if abs(event.translation.width) <= abs(event.translation.height) {
                        dragTarget = .ignored
                    } else {
                        let initial = value(at: event.startLocation.x, width: width)
                        dragTarget = closestThumb(to: initial, direction: event.translation.width)
                    }
                }
                if let dragTarget {
                    update(dragTarget, to: value(at: event.location.x, width: width))
                }
            }
    }

    private func position(_ value: Double, width: CGFloat) -> CGFloat {
        (value - range.lowerBound) / (range.upperBound - range.lowerBound) * width
    }

    private func value(at x: CGFloat, width: CGFloat) -> Double {
        let fraction = (x - thumbRadius) / width
        let raw = range.lowerBound + fraction * (range.upperBound - range.lowerBound)
        return min(range.upperBound, max(range.lowerBound, (raw * 10).rounded() / 10))
    }

    private func closestThumb(to value: Double, direction: CGFloat = 0) -> DragTarget {
        let lowerDistance = abs(value - lower)
        let upperDistance = abs(value - upper)
        if lowerDistance == upperDistance { return direction < 0 ? .lower : .upper }
        return lowerDistance < upperDistance ? .lower : .upper
    }

    private func update(_ target: DragTarget, to value: Double) {
        guard active else { return }
        switch target {
        case .lower: lower = min(value, upper)
        case .upper: upper = max(value, lower)
        case .ignored: break
        }
    }
}
