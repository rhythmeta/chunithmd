import SwiftUI

/// Difficulty tabs for the previewed song, covering every previewable difficulty of every chart
/// type present in the song. Only slots actually published in the mapping appear here.
struct ChartPreviewDifficultySelector: View {
    let options: [ChartPreviewSheet]
    let selectedID: String?
    let onSelect: (ChartPreviewSheet) -> Void

    var body: some View {
        let multipleTypes = Set(options.map(\.typeLabel)).count > 1
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(Array(options.enumerated()), id: \.element.id) { index, option in
                    let selected = option.id == selectedID
                    Button {
                        onSelect(option)
                    } label: {
                        Text(label(for: option, multipleTypes: multipleTypes))
                            .font(.footnote.weight(.semibold))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 7)
                            .background(
                                selected ? Color.accentColor.opacity(0.18) : Color(.secondarySystemBackground),
                                in: .capsule
                            )
                            .foregroundStyle(selected ? Color.accentColor : Color.primary)
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(selected ? [.isSelected] : [])
                    .accessibilityIdentifier("chart-preview-option-\(index)")
                }
            }
            .padding(.vertical, 2)
        }
        .scrollIndicators(.hidden)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("chart-preview-difficulty")
    }

    /// When the song mixes chart types, prefix each label with `STD` / `WE`; within one type the
    /// short difficulty label alone is unambiguous.
    private func label(for option: ChartPreviewSheet, multipleTypes: Bool) -> String {
        multipleTypes ? "\(option.typeLabel) \(option.shortLabel)" : option.shortLabel
    }
}
