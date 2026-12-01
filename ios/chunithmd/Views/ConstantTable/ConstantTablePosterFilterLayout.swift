import CoreGraphics
import Shared

/// Wraps the active filters into poster rows.
///
/// The drawing code re-measures each part; this helper only decides where the rows break, so the
/// document height and the canvas always agree on the number of filter lines.
enum ConstantTablePosterFilterLayout {
    static func left(labels: ConstantTablePosterDocument.Labels, typography: inout BestTablePosterTypography) -> CGFloat {
        max(127, 44 + typography.measure(labels.filters, size: 11, weight: 650) + 24)
    }

    static func lines(
        parts: [ConstantTablePosterFilter],
        left: CGFloat,
        typography: inout BestTablePosterTypography
    ) -> [[ConstantTablePosterFilter]] {
        guard !parts.isEmpty else { return [] }
        let separator = ConstantTablePosterKt.constantTablePosterFilterSeparator()
        let right = ConstantTablePosterLayout.rightEdge
        var lines: [[ConstantTablePosterFilter]] = []
        var current: [ConstantTablePosterFilter] = []
        var cursor = left

        for part in parts {
            let label = part.value.isEmpty ? part.label : part.label + separator
            let labelWidth = typography.measure(label, size: 10, weight: 500)
            if !current.isEmpty, cursor + labelWidth > right {
                lines.append(current)
                current = []
                cursor = left
            }
            let maxValueWidth = max(0, right - cursor - labelWidth)
            let firstValueWidth = Self.valueWidth(part, available: maxValueWidth, typography: &typography)
            if !current.isEmpty, cursor + labelWidth + firstValueWidth > right {
                lines.append(current)
                current = []
                cursor = left
            }
            let finalMaxValueWidth = max(0, right - cursor - labelWidth)
            let finalValueWidth = Self.valueWidth(part, available: finalMaxValueWidth, typography: &typography)
            current.append(part)
            cursor += labelWidth + finalValueWidth + ConstantTablePosterLayout.filterGap
        }
        if !current.isEmpty { lines.append(current) }
        return lines
    }

    static func valueWidth(
        _ part: ConstantTablePosterFilter,
        available: CGFloat,
        typography: inout BestTablePosterTypography
    ) -> CGFloat {
        guard !part.value.isEmpty else { return 0 }
        return min(typography.measure(part.value, size: 10, weight: 600), max(0, available))
    }
}
