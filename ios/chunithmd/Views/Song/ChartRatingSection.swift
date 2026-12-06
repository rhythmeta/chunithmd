import Shared
import SwiftUI

struct ChartRatingSection: View {
    let constant: Double
    let rating: Double?
    let bestScore: Int32?
    let tint: AnyShapeStyle
    @State private var showAll = false
    @State private var expanded = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(PersonalStore.self) private var personal

    var body: some View {
        let all = personal.bridge.ratingTable(constant: constant)
        let current = bestScore.flatMap { BestTableCalculatorKt.ratingTableCurrentRow(rows: all, score: $0) }
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                Button(action: toggleExpanded) {
                    Text(tr("分数 → Rating")).font(.caption.bold())
                        .lineLimit(1).minimumScaleFactor(0.75)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentShape(.rect)
                }
                .accessibilityValue(expanded ? tr("已展开") : tr("已收起"))
                if current != nil {
                    HStack(spacing: 0) {
                        rangeButton(tr("附近"), all: false)
                        rangeButton(tr("全部"), all: true)
                    }
                }
                Button(action: toggleExpanded) {
                    HStack(spacing: 8) {
                        if let rating {
                            Text(rating, format: .number.precision(.fractionLength(2)))
                                .font(.caption2.monospacedDigit().weight(.semibold))
                        }
                        Label(tr("分数 → Rating"), systemImage: "chevron.right")
                            .labelStyle(.iconOnly)
                            .font(.caption2.bold())
                            .rotationEffect(.degrees(expanded ? 90 : 0))
                    }.foregroundStyle(.secondary)
                }
            }
            .buttonStyle(.plain)
            .padding(.horizontal, 20)
            .padding(.vertical, 4)
            if expanded {
                let rows = if let bestScore, !showAll {
                    BestTableCalculatorKt.ratingTableRowsNear(rows: all, score: bestScore)
                } else {
                    all
                }
                VStack(spacing: 0) {
                    HStack(spacing: 6) {
                        Text(tr("等级")).frame(width: 36, alignment: .leading)
                        Text(tr("分数")).frame(maxWidth: .infinity, alignment: .leading)
                        Text("Rating").frame(width: 50, alignment: .trailing)
                        Text(tr("差值")).frame(width: 44, alignment: .trailing)
                    }.font(.system(size: 9, weight: .bold)).foregroundStyle(.secondary)
                        .padding(.horizontal, 20).padding(.vertical, 4)
                    ForEach(Array(rows.enumerated()), id: \.element.rank) { index, row in
                        HStack(spacing: 6) {
                            ScoreTintBadge(text: row.rank, tint: AnyShapeStyle(scoreRankColor(row.rank)), font: .caption2.bold())
                                .frame(width: 36, alignment: .leading)
                            Text(Int(row.score).formatted()).font(.system(size: 11, design: .monospaced)).frame(maxWidth: .infinity, alignment: .leading)
                            Text(row.rating, format: .number.precision(.fractionLength(2)))
                                .font(.system(size: 12, weight: .bold, design: .monospaced)).frame(width: 50, alignment: .trailing)
                            Text(row.delta > 0 ? "↑\(row.delta.formatted(.number.precision(.fractionLength(2))))" : "")
                                .font(.system(size: 9, weight: .medium, design: .monospaced)).foregroundStyle(.secondary)
                                .frame(width: 44, alignment: .trailing)
                        }.padding(.horizontal, 20).padding(.vertical, 5)
                            .background {
                                if row == current { Rectangle().fill(tint.opacity(0.16)) }
                                else if index.isMultiple(of: 2) { Color.primary.opacity(0.02) }
                            }
                            .accessibilityElement(children: .combine)
                            .accessibilityAddTraits(row == current ? [.isSelected] : [])
                    }
                }
                .padding(.top, 4)
            }
        }
    }

    private func rangeButton(_ title: String, all: Bool) -> some View {
        let selected = showAll == all
        return Button {
            withAnimation(reduceMotion ? nil : .spring(duration: 0.35, bounce: 0.2)) {
                showAll = all
                expanded = true
            }
        } label: {
            Text(title).font(.caption2)
                .foregroundStyle(selected ? tint : AnyShapeStyle(.secondary))
                .padding(.horizontal, 7)
                .padding(.vertical, 5)
                .background(selected ? AnyShapeStyle(tint.opacity(0.12)) : AnyShapeStyle(Color.clear), in: .rect(cornerRadius: 8))
        }
        .accessibilityAddTraits(selected ? [.isSelected] : [])
    }

    private func toggleExpanded() {
        withAnimation(reduceMotion ? nil : .spring(duration: 0.35, bounce: 0.2)) { expanded.toggle() }
    }
}
