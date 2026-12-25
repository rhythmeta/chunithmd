import Foundation
import SwiftUI

// Reusable pieces of the chart-preview settings cards. The layout and interaction follow
// maimaid's iOS `ChartSettingsComponents.swift` (material card, commit-on-release sliders,
// snap points and the snap haptic); the controls themselves match Android
// `PreviewSettingsPanels.kt` (ranges, labels and rounding live with each panel).

/// Layout tokens shared by the settings panels.
///
/// The Android panel is built from Miuix cards with 16dp card padding, a 14dp header block and a
/// 6dp gap between a group title and its controls. Keeping the same numbers preserves that rhythm
/// now that the Miuix card is a native material card.
nonisolated enum ChartSettingsLayout {
    static let cardCornerRadius: CGFloat = 16
    /// Horizontal padding of a card's header and expanded body.
    static let cardPadding: CGFloat = 16
    /// Vertical padding of a card's header row.
    static let cardHeaderPadding: CGFloat = 14
    /// Gap between two controls inside an expanded card.
    static let contentSpacing: CGFloat = 16
    /// Gap between a group title and the controls it introduces (reference: 6dp).
    static let groupSpacing: CGFloat = 6
    /// Gap between chips in the flow layout (reference: 8dp).
    static let chipSpacing: CGFloat = 8
    /// Horizontal padding inside a chip (reference: 14dp).
    static let chipHorizontalPadding: CGFloat = 14
    /// Vertical padding inside a chip (reference: 8dp, trimmed for the compact iOS capsule).
    static let chipVerticalPadding: CGFloat = 7
}

/// Applies the panels' "mutate a copy, hand the copy back" contract to `ChartPreviewSettings`.
///
/// The panels never mutate the settings they are given; every control builds a modified copy and
/// passes it to `onChange`, like the reference panel's `settings.copy(...)` calls. Redundant copies
/// are dropped so a control cannot spam the owner, mirroring the settings store's equality guard.
struct ChartSettingsBinder {
    let settings: ChartPreviewSettings
    let onChange: (ChartPreviewSettings) -> Void

    func mutate(_ transform: (inout ChartPreviewSettings) -> Void) {
        var next = settings
        transform(&next)
        guard next != settings else { return }
        onChange(next)
    }

    /// Two-way binding for a single settings field, routed through `mutate`.
    func binding<Value>(_ keyPath: WritableKeyPath<ChartPreviewSettings, Value>) -> Binding<Value> {
        Binding(
            get: { settings[keyPath: keyPath] },
            set: { newValue in mutate { $0[keyPath: keyPath] = newValue } }
        )
    }
}

/// Numeric presentation and commit-time rounding for the settings sliders, ported from the private
/// `playbackRate`, `rhythmSpeed`, `volume` and `percent` helpers in Android's panel.
nonisolated enum ChartSettingsNumberFormat {
    /// `%.2f×` — a plain decimal with two fraction digits and the multiplication sign.
    static func multiplier(_ value: Double) -> String {
        String(format: "%.2f×", locale: Locale(identifier: "en_US_POSIX"), value)
    }

    /// Integer percentage of a `0…1` fraction, e.g. `80%` (reference: `(value * 100).roundToInt()`).
    static func percent(_ value: Double) -> String {
        "\(Int((value * 100).rounded()))%"
    }

    /// Rounds `value` to `digits` fraction digits when the drag ends.
    static func rounded(_ value: Double, digits: Int) -> Double {
        let scale = pow(10, Double(digits))
        return (value * scale).rounded() / scale
    }

    /// Playback speed sticks to 0.05 increments (reference: `(value * 20).roundToInt() / 20f`).
    static func playbackRate(_ value: Double) -> Double {
        (value * 20).rounded() / 20
    }
}

/// Collapsible settings card mirroring the reference `SettingsCard`: an icon + title header that
/// toggles the body, collapsed by default like the reference panel. The chevron rotates while the
/// body is expanded and a hairline divider separates the header from the controls.
struct ChartSettingsCard<Content: View>: View {
    let title: String
    let systemImage: String
    @Binding var isExpanded: Bool
    private let content: Content

    init(
        title: String,
        systemImage: String,
        isExpanded: Binding<Bool>,
        @ViewBuilder content: () -> Content
    ) {
        self.title = title
        self.systemImage = systemImage
        self._isExpanded = isExpanded
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ChartSettingsCardHeader(title: title, systemImage: systemImage, isExpanded: $isExpanded)
            if isExpanded {
                Divider()
                VStack(alignment: .leading, spacing: ChartSettingsLayout.contentSpacing) {
                    content
                }
                .padding(.horizontal, ChartSettingsLayout.cardPadding)
                .padding(.top, ChartSettingsLayout.contentSpacing)
                .padding(.bottom, ChartSettingsLayout.cardPadding)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.ultraThinMaterial, in: .rect(cornerRadius: ChartSettingsLayout.cardCornerRadius))
        .overlay {
            RoundedRectangle(cornerRadius: ChartSettingsLayout.cardCornerRadius)
                .strokeBorder(Color.primary.opacity(0.06))
        }
    }
}

/// Header button of a settings card; the chevron flips while the body is expanded. The whole header
/// row is the tap target.
struct ChartSettingsCardHeader: View {
    let title: String
    let systemImage: String
    @Binding var isExpanded: Bool

    var body: some View {
        Button {
            withAnimation(.snappy) { isExpanded.toggle() }
        } label: {
            HStack(spacing: 10) {
                Image(systemName: systemImage)
                    .font(.body.weight(.medium))
                    .foregroundStyle(.secondary)
                    .frame(width: 22)
                    .accessibilityHidden(true)
                Text(title)
                    .font(.headline)
                    .foregroundStyle(.primary)
                Spacer(minLength: 0)
                Image(systemName: "chevron.down")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(.secondary)
                    .rotationEffect(.degrees(isExpanded ? 180 : 0))
                    .accessibilityHidden(true)
            }
            .padding(.horizontal, ChartSettingsLayout.cardPadding)
            .padding(.vertical, ChartSettingsLayout.cardHeaderPadding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
    }
}

/// Title + controls block inside a card (the reference panel's chip groups).
struct ChartSettingsGroup<Content: View>: View {
    let title: String
    private let content: Content

    init(title: String, @ViewBuilder content: () -> Content) {
        self.title = title
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: ChartSettingsLayout.groupSpacing) {
            Text(title)
                .font(.footnote)
                .foregroundStyle(.secondary)
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Wraps chips onto as many leading-aligned rows as the proposed width needs, like the Android
/// `FlowRow` used by `SettingChipRow`. Both passes compute the same rows from the same proposal, so
/// placement stays consistent even when the view is narrower than its ideal width.
struct ChartSettingsFlowLayout: Layout {
    var spacing: CGFloat = ChartSettingsLayout.chipSpacing

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        computeLayout(subviews: subviews, maxWidth: proposal.width ?? .infinity).size
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let frames = computeLayout(subviews: subviews, maxWidth: proposal.width ?? .infinity).frames
        for (index, frame) in frames.enumerated() {
            subviews[index].place(
                at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY),
                proposal: ProposedViewSize(frame.size)
            )
        }
    }

    private struct LayoutResult {
        var frames: [CGRect] = []
        var size: CGSize = .zero
    }

    private func computeLayout(subviews: Subviews, maxWidth: CGFloat) -> LayoutResult {
        var result = LayoutResult()
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        var widestRow: CGFloat = 0

        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if x > 0, x + size.width > maxWidth {
                widestRow = max(widestRow, x - spacing)
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            result.frames.append(CGRect(origin: CGPoint(x: x, y: y), size: size))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }

        if !subviews.isEmpty {
            widestRow = max(widestRow, x - spacing)
            y += rowHeight
        }
        result.size = CGSize(width: widestRow, height: y)
        return result
    }
}

/// Pill-shaped choice chip, ported from the reference `SettingChip`: the selected chip uses the
/// accent fill with white text; unselected chips keep a quiet primary-tinted fill and border.
struct ChartSettingsChip: View {
    let label: String
    let isSelected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(label)
                // Same weight in both states so selecting a chip never reflows its row.
                .font(.subheadline.weight(.medium))
                .foregroundStyle(isSelected ? Color.white : Color.primary)
                .padding(.horizontal, ChartSettingsLayout.chipHorizontalPadding)
                .padding(.vertical, ChartSettingsLayout.chipVerticalPadding)
                .background(
                    isSelected ? Color.accentColor : Color.primary.opacity(0.06),
                    in: .capsule
                )
                .overlay {
                    Capsule()
                        .strokeBorder(
                            isSelected ? Color.accentColor.opacity(0.45) : Color.primary.opacity(0.09),
                            lineWidth: 1
                        )
                }
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? [.isSelected] : [])
    }
}

/// Single-choice chip row: a group title above a wrapping row of `ChartSettingsChip`s. The
/// reference draws chips for these choices instead of a segmented control.
struct ChartSettingsChipRow<Value: Hashable>: View {
    let title: String
    @Binding var selection: Value
    let options: [(label: String, value: Value)]

    init(title: String, selection: Binding<Value>, options: [(label: String, value: Value)]) {
        self.title = title
        self._selection = selection
        self.options = options
    }

    var body: some View {
        ChartSettingsGroup(title: title) {
            ChartSettingsFlowLayout(spacing: ChartSettingsLayout.chipSpacing) {
                ForEach(options.indices, id: \.self) { index in
                    let option = options[index]
                    ChartSettingsChip(label: option.label, isSelected: selection == option.value) {
                        guard selection != option.value else { return }
                        selection = option.value
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

/// Label + slider row, ported from the reference `SettingSlider`.
///
/// The reference keeps the handle in local state while dragging and commits once when the drag ends
/// (`onValueChangeFinished`); the same happens here so a live chart preview is not rebuilt on every
/// frame. `format` turns the live handle value into the trailing value label and `commit` applies
/// the Android panel's rounding before the value is handed to `onChange`. Snap points and the
/// snap-point haptic follow the Kotlin implementation.
struct ChartSettingsSlider: View {
    let title: String
    /// The committed value owned by `ChartPreviewSettings`.
    let value: Double
    let range: ClosedRange<Double>
    /// Builds the trailing value label for the current handle value.
    let format: (Double) -> String
    /// Values the handle sticks to, e.g. exactly 1x playback speed.
    let snapPoints: [Double]
    /// Applies the reference commit rounding; the identity keeps the raw handle value.
    let commit: (Double) -> Double
    let onChange: (Double) -> Void

    @State private var sliderValue: Double
    @State private var isDragging = false
    @State private var snapFeedbackTrigger = 0

    /// Snap window around a snap point (`snapThreshold` in the reference).
    private static let snapThreshold = 0.04
    /// Tolerance used to decide that the handle sits exactly on a snap point (`SNAP_EPSILON`).
    private static let snapEpsilon = 1e-4

    init(
        title: String,
        value: Double,
        range: ClosedRange<Double>,
        format: @escaping (Double) -> String,
        snapPoints: [Double] = [],
        commit: @escaping (Double) -> Double = { $0 },
        onChange: @escaping (Double) -> Void
    ) {
        self.title = title
        self.value = value
        self.range = range
        self.format = format
        self.snapPoints = snapPoints
        self.commit = commit
        self.onChange = onChange
        _sliderValue = State(initialValue: value)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: ChartSettingsLayout.groupSpacing) {
            HStack(spacing: ChartSettingsLayout.groupSpacing) {
                Text(title)
                    .font(.body)
                Spacer(minLength: ChartSettingsLayout.groupSpacing)
                Text(format(sliderValue))
                    .font(.body.monospacedDigit())
                    .foregroundStyle(.secondary)
            }
            Slider(value: sliderBinding, in: range) { editing in
                isDragging = editing
                if !editing { commitValue() }
            }
            .sensoryFeedback(.selection, trigger: snapFeedbackTrigger)
            .accessibilityLabel(Text(title))
            .accessibilityValue(Text(format(sliderValue)))
        }
        .onChange(of: value) { _, newValue in
            // Re-sync when another control or a settings reset changes this value.
            if !isDragging { sliderValue = newValue }
        }
    }

    /// Drag binding that applies snap points where the reference does, inside `onValueChange`.
    private var sliderBinding: Binding<Double> {
        Binding(
            get: { sliderValue },
            set: { rawValue in
                let snapped = Self.snappedValue(rawValue, snapPoints: snapPoints)
                let entersSnapPoint = Self.isOnSnapPoint(snapped, snapPoints: snapPoints)
                    && !Self.isOnSnapPoint(sliderValue, snapPoints: snapPoints)
                if entersSnapPoint { snapFeedbackTrigger += 1 }
                sliderValue = snapped
            }
        )
    }

    private func commitValue() {
        let committed = commit(sliderValue)
        // Keep the handle on the committed value so the label matches what the owner received.
        sliderValue = committed
        guard committed != value else { return }
        onChange(committed)
    }

    /// Pulls a slider value onto the nearest snap point when it is within `snapThreshold`, ported
    /// from the reference `snapSliderValue` so a speed of exactly 1x stays easy to hit.
    private static func snappedValue(_ value: Double, snapPoints: [Double]) -> Double {
        guard let nearest = snapPoints.min(by: { abs($0 - value) < abs($1 - value) }) else {
            return value
        }
        return abs(nearest - value) <= snapThreshold ? nearest : value
    }

    private static func isOnSnapPoint(_ value: Double, snapPoints: [Double]) -> Bool {
        snapPoints.contains { abs($0 - value) < snapEpsilon }
    }
}
