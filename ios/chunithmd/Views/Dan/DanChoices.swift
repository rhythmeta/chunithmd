import Foundation
import Shared

struct DanChoices: Identifiable {
    let id = UUID()
    let title: String
    let charts: [DanTrack]
}
