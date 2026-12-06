import Shared
import SwiftUI

func plateColor(_ type: PlateType) -> Color {
    switch type {
    case .tribute: argbColor(0xFFD49A2B)
    case .legend: argbColor(0xFFE45D7B)
    default: argbColor(0xFF39A66B)
    }
}

/// The plate marker is a rank for normal plates and AJ/AJC for Legend, so it keeps the two marker tints.
func plateAchievementColor(_ label: String) -> Color {
    switch label {
    case "SSS", "SSS+", "AJ", "AJC": argbColor(0xFFE2B93B)
    default: argbColor(0xFFFF8F00)
    }
}
