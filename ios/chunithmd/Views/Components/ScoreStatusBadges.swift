import Shared
import SwiftUI

struct ScoreStatusBadges: View {
    let clear: String?
    let combo: String?
    let chain: String?
    let tint: AnyShapeStyle
    var rank: String? = nil
    var showClear = true
    var font: Font = .caption.bold()

    var body: some View {
        let comboName = comboLabel(combo)
        let chainName = FullChainType.companion.displayName(value: chain)
        ViewThatFits(in: .horizontal) {
            badges(comboName: comboName, chainName: chainName)
            ScrollView(.horizontal) { badges(comboName: comboName, chainName: chainName) }
                .scrollIndicators(.hidden)
        }
    }

    private func badges(comboName: String?, chainName: String?) -> some View {
        HStack(spacing: 4) {
            if let rank { ScoreTintBadge(text: rank, tint: AnyShapeStyle(scoreRankColor(rank)), font: font) }
            if showClear || (comboName == nil && chainName == nil), let name = ClearType.companion.displayName(value: clear) {
                ScoreTintBadge(text: tr(name), tint: tint, font: font)
            }
            if let comboName { ScoreTintBadge(text: tr(comboName), tint: AnyShapeStyle(argbColor(0xFFFFB300)), font: font) }
            if let chainName { ScoreTintBadge(text: tr(chainName), tint: AnyShapeStyle(scoreQueryChainColor(chain)), font: font) }
        }
    }

    private func comboLabel(_ value: String?) -> String? {
        switch value?.lowercased() {
        case "alljusticecritical": "AJC"
        case "alljustice": "AJ"
        case "fullcombo": "FC"
        default: FullComboType.companion.displayName(value: value)
        }
    }
}
