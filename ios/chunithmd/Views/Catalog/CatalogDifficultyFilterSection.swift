import SwiftUI

struct CatalogDifficultyFilterSection: View {
    let difficulties: [String]
    @Binding var selection: Set<String>
    @Binding var minLevel: Double
    @Binding var maxLevel: Double

    private var rangeEnabled: Bool {
        selection.contains { $0 != "world's end" }
    }

    var body: some View {
        Section {
            FilterChoices(options: difficulties, selection: $selection, difficulty: true)
            VStack(spacing: 0) {
                LabeledContent(tr("定数范围")) {
                    Text("\(minLevel.formatted(.number.precision(.fractionLength(1)))) – \(maxLevel.formatted(.number.precision(.fractionLength(1))))")
                        .monospacedDigit()
                        .foregroundStyle(rangeEnabled ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
                }
                LevelRangeSlider(lower: $minLevel, upper: $maxLevel, active: rangeEnabled)
                    .disabled(!rangeEnabled)
            }
        } header: {
            Text(tr("难度与定数"))
        } footer: {
            Text(tr("选择难度后，按该难度的定数范围筛选。"))
        }
    }
}
