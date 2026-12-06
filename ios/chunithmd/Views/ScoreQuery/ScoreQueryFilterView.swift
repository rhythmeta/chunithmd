import Shared
import SwiftUI

struct ScoreQueryFilterView: View {
    @Binding var filters: ScoreQueryFilters
    let categories: [String]
    let versions: [String]
    let types: [String]

    var body: some View {
        FilterFormSheet(title: tr("筛选"), resetLabel: tr("重置筛选"), canReset: filters != ScoreQueryFilters(),
                        reset: { filters = ScoreQueryFilters() }) {
            CatalogDifficultyFilterSection(difficulties: difficultyNames, selection: $filters.difficulties,
                                           minLevel: $filters.minLevel, maxLevel: $filters.maxLevel)
            Section(tr("评级")) {
                FilterChoices(options: ChunithmScoreRules.shared.rankThresholds.reversed().map(\.rank),
                              selection: $filters.ranks, tint: { AnyShapeStyle(scoreRankColor($0)) })
            }
            Section(tr("CLEAR")) {
                FilterChoices(options: ClearType.entries.map(\.displayName), selection: $filters.clears,
                              displayValue: { tr($0) }, tint: { AnyShapeStyle(scoreQueryClearColor($0)) })
            }
            Section(tr("Full Combo")) {
                FilterChoices(options: FullComboType.entries.map(\.displayName), selection: $filters.fullCombos,
                              displayValue: { tr($0) }, tint: { AnyShapeStyle(scoreQueryComboColor($0)) })
            }
            Section(tr("Full Chain")) {
                FilterChoices(options: FullChainType.entries.map(\.displayName), selection: $filters.fullChains,
                              displayValue: { tr($0) }, tint: { AnyShapeStyle(scoreQueryChainColor($0)) })
            }
            Section(tr("分类")) {
                FilterChoices(options: categories, selection: $filters.categories)
            }
            Section(tr("版本")) {
                FilterChoices(options: Array(versions.reversed()), selection: $filters.versions,
                              displayValue: { CatalogVersionFormatter.shared.badge(version: $0) })
            }
            if types.count > 1 {
                Section(tr("谱面类型")) {
                    FilterChoices(options: types, selection: $filters.types,
                                  displayValue: { $0 == "we" ? tr("WORLD'S END") : $0.uppercased() })
                }
            }
        }
    }
}
