import Shared
import SwiftUI

struct DanCourseCard<Tracks: View>: View {
    let course: DanCourse
    @ViewBuilder let tracks: Tracks

    var body: some View {
        let advanced = course.tracks.contains { ["MASTER", "ULTIMA", "WE"].contains($0.difficulty) }
        let accent: Color = advanced ? .purple : .orange
        VStack(alignment: .leading, spacing: 12) {
            Text(course.name)
                .font(.title3.weight(.heavy)).fontDesign(.rounded)
                .padding(.horizontal, 12).padding(.vertical, 8)
                .background(
                    LinearGradient(colors: [accent.opacity(0.14), (advanced ? Color.indigo : .red).opacity(0.06)],
                                   startPoint: .leading, endPoint: .trailing),
                    in: .rect(cornerRadius: 14)
                )
                .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(accent.opacity(0.18)) }
                .accessibilityAddTraits(.isHeader)
            ScrollView(.horizontal) {
                HStack(spacing: 5) {
                    chip(tr("{0}血", course.life), .pink)
                    if let recovery = course.recoveryLabel() { chip(recovery, .green) }
                    chip(tr("{0} 扣血", course.damageLabel()), .orange)
                }
            }
            .scrollIndicators(.hidden)
            .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
            if !course.note.isEmpty {
                Text(course.note).font(.footnote).foregroundStyle(.secondary)
            }
            VStack(spacing: 8) { tracks }
        }
        .padding(14)
        .background(AppTheme.surface, in: .rect(cornerRadius: 18))
        .overlay { RoundedRectangle(cornerRadius: 18).strokeBorder(AppTheme.border) }
    }

    private func chip(_ text: String, _ color: Color) -> some View {
        Text(text).font(.caption2.bold()).lineLimit(1).fixedSize()
            .foregroundStyle(color)
            .padding(.horizontal, 7).padding(.vertical, 4)
            .background(color.opacity(0.1), in: Capsule())
            .overlay { Capsule().strokeBorder(color.opacity(0.16)) }
    }
}
