import Shared
import SwiftUI

struct ChartNotesSection: View {
    let notes: CatalogSongViewData.Sheet.Notes

    var body: some View {
        let counts = CatalogNoteCounts(tap: box(notes.tap), hold: box(notes.hold), slide: box(notes.slide),
                                       air: box(notes.air), flick: box(notes.flick), total: box(notes.total))
        let entries = counts.breakdown()
        if !entries.isEmpty {
            let total = notes.total.flatMap { $0 > 0 ? $0 : nil } ?? entries.reduce(0) { $0 + Int($1.count) }
            DetailDisclosure(title: tr("音符统计"), trailingValue: total.formatted(),
                             trailingPreview: AnyView(noteBar(entries))) {
                ViewThatFits(in: .horizontal) {
                    legend(entries)
                    ScrollView(.horizontal) { legend(entries) }.scrollIndicators(.hidden)
                }
                .padding(.horizontal, 20)
            }
        }
    }

    private func legend(_ entries: [NoteCountBreakdown]) -> some View {
        HStack(alignment: .top, spacing: 10) {
            ForEach(entries, id: \.label) { item in
                VStack(spacing: 2) {
                    HStack(spacing: 4) {
                        Circle().fill(noteColor(item.label)).frame(width: 6, height: 6)
                            .accessibilityHidden(true)
                        Text(item.label).font(.caption2.bold()).foregroundStyle(.secondary)
                    }
                    Text(item.count.formatted()).font(.caption2.monospacedDigit().bold())
                    Text(item.fraction, format: .percent.precision(.fractionLength(0...1)))
                        .font(.caption2.monospacedDigit()).foregroundStyle(.secondary)
                }
                .fixedSize(horizontal: true, vertical: false)
                .frame(maxWidth: .infinity)
                .accessibilityElement(children: .combine)
            }
        }
    }

    private func noteBar(_ entries: [NoteCountBreakdown]) -> some View {
        GeometryReader { geometry in
            HStack(spacing: 0) {
                ForEach(entries, id: \.label) { item in
                    noteColor(item.label).frame(width: geometry.size.width * item.fraction)
                }
            }
        }
        .frame(height: 8)
        .clipShape(Capsule())
        .accessibilityHidden(true)
    }

    private func noteColor(_ label: String) -> Color {
        switch label {
        case "TAP": .pink
        case "HOLD": .orange
        case "SLIDE": .blue
        case "AIR": .green
        default: .cyan
        }
    }

    private func box(_ value: Int?) -> KotlinInt? {
        value.flatMap(Int32.init(exactly:)).map { KotlinInt(int: $0) }
    }
}
