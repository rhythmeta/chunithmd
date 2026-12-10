import Shared
import SwiftUI

func plateColor(_ type: PlateType) -> Color {
    switch type {
    case .tribute: argbColor(0xFFD49A2B)
    case .legend: argbColor(0xFFE45D7B)
    case .forever: argbColor(0xFFAA78CC)
    default: argbColor(0xFF39A66B)
    }
}

func plateAchievementColor(_ label: String) -> Color {
    if FullChainType.companion.fromStatus(value: label) != nil {
        return scoreQueryChainColor(label)
    }
    switch label {
    case "SSS", "SSS+", "AJ", "AJC": return argbColor(0xFFE2B93B)
    default: return argbColor(0xFFFF8F00)
    }
}
