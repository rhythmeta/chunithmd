import SwiftUI
import Shared

struct CatalogFilterSheet: View {
    @Binding var settings: CatalogFilterState
    let categories: [String]
    let versions: [String]
    let difficulties: [String]
    var showsDifficulty = true

    init(store: CatalogStore) {
        _settings = Binding(get: { store.filters }, set: { store.filters = $0 })
        categories = store.categories
        versions = store.versions
        difficulties = store.difficulties
    }

    init(settings: Binding<CatalogFilterState>, categories: [String], versions: [String],
         difficulties: [String] = [], showsDifficulty: Bool = true) {
        _settings = settings
        self.categories = categories
        self.versions = versions
        self.difficulties = difficulties
        self.showsDifficulty = showsDifficulty
    }
    var body: some View {
        FilterFormSheet(title: tr("筛选歌曲"), canReset: settings.isActive,
                        reset: { settings = CatalogFilterState() }) {
            Section(tr("快速筛选")) {
                Toggle(isOn: $settings.favoritesOnly) { Label(tr("仅显示喜爱歌曲"), systemImage: "star") }
                Toggle(isOn: $settings.hideDeleted) { Label(tr("隐藏删除曲"), systemImage: "eye.slash") }
                Toggle(isOn: $settings.playableOnly) { Label(tr("仅显示可玩歌曲"), systemImage: "play.circle") }
            }
            if showsDifficulty {
                CatalogDifficultyFilterSection(difficulties: difficulties, selection: $settings.difficulties,
                                               minLevel: $settings.minLevel, maxLevel: $settings.maxLevel)
            }
            Section(tr("分类")) { FilterChoices(options: categories, selection: $settings.categories) }
            Section(tr("版本")) {
                FilterChoices(options: Array(versions.reversed()), selection: $settings.versions,
                              displayValue: { CatalogVersionFormatter.shared.badge(version: $0) })
            }
        }
    }
}
