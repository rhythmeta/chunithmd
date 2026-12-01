import Shared
import SwiftUI

struct ConstantTableView: View {
    @Environment(CatalogStore.self) private var catalog
    @Environment(PersonalStore.self) private var personal
    @Environment(\.colorScheme) private var colorScheme
    @State private var sharing = false
    @State private var showingFilters = false
    @State private var response: ConstantTableResponse?
    @State private var filters = CatalogFilterState()
    @State private var minConstant = 15.0
    @State private var maxConstant = 16.0
    @State private var includesScores = false
    @State private var worldsEnd = false
    @State private var previousMin = 15.0
    @State private var previousMax = 16.0
    @State private var editingRange = false
    @State private var sections: [ConstantTableSection] = []
    @State private var songs: [String: CatalogSongViewData] = [:]
    @State private var rebuildTask: Task<Void, Never>?
    @State private var isRebuildPending = false

    private var entries: [ConstantTableEntry] { sections.flatMap(\.entries) }

    private var isFiltered: Bool {
        response.map { entries.count != $0.entries.count } ?? false
    }

    private var rangeLabel: String {
        worldsEnd ? "★1–5" : ConstantTableRangeKt.constantTableRangeLabel(minConstant: minConstant, maxConstant: maxConstant)
    }

    var body: some View {
        List {
            if response == nil {
                CatalogLoadingView()
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            } else {
                settingsSection
                Section {
                    exportButton
                        .listRowInsets(EdgeInsets())
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                }
                if sections.isEmpty {
                    ContentUnavailableView(
                        worldsEnd ? tr("此筛选组合下暂无谱面") : tr("当前定数范围没有谱面"),
                        systemImage: "music.note.list",
                        description: Text(worldsEnd
                            ? tr("请先更新歌曲目录，或调整 WE 类型与筛选条件。")
                            : tr("请先更新歌曲目录，或调整定数范围与筛选条件。"))
                    )
                    .padding(.vertical, 24)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                } else {
                    ForEach(Array(sections.enumerated()), id: \.element.constantLabel) { index, section in
                        ConstantTableSectionView(
                            section: section,
                            index: index,
                            includesScores: includesScores,
                            songs: songs
                        )
                        .listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                    }
                }
            }
        }
        .listStyle(.grouped)
        .contentMargins(.horizontal, 16, for: .scrollContent)
        .scrollContentBackground(.hidden)
        .background(Color(.systemGroupedBackground))
        .navigationTitle(tr("定数表"))
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button(tr("筛选"), systemImage: filters.isActive ? "line.3.horizontal.decrease.circle.fill" : "line.3.horizontal.decrease.circle") { showingFilters = true }
                    .labelStyle(.iconOnly).tint(.primary).accessibilityIdentifier("constant-table-filter")
            }
        }
        .sheet(isPresented: $showingFilters) {
            ConstantTableFilterView(settings: $filters, categories: catalog.categories, versions: catalog.versions)
        }
        .task(id: personal.revision) { reload() }
        .onChange(of: filters) {
            rebuildSections()
            persistFilters()
        }
        .onChange(of: minConstant) { scheduleRebuild() }
        .onChange(of: maxConstant) { scheduleRebuild() }
        .onDisappear { rebuildTask?.cancel() }
    }

    private var settingsSection: some View {
        Section {
            ConstantTableLevelSlider(
                label: tr("最低定数"),
                value: Binding(get: { minConstant }, set: { setMinimum($0) }),
                isEnabled: !worldsEnd,
                onEditingChanged: { editing in
                    editingRange = editing
                    if !editing {
                        finishRangeChange()
                        persistSettings()
                    }
                }
            )
            .padding(.vertical, 4)
            .opacity(worldsEnd ? 0.4 : 1)
            .listRowBackground(settingsTopBackground)
            .listRowSeparator(.hidden, edges: .top)
            ConstantTableLevelSlider(
                label: tr("最高定数"),
                value: Binding(get: { maxConstant }, set: { setMaximum($0) }),
                isEnabled: !worldsEnd,
                onEditingChanged: { editing in
                    editingRange = editing
                    if !editing {
                        finishRangeChange()
                        persistSettings()
                    }
                }
            )
            .padding(.vertical, 4)
            .opacity(worldsEnd ? 0.4 : 1)
            .listRowBackground(settingsRowBackground)
            Toggle(isOn: Binding(
                get: { includesScores },
                set: { value in
                    includesScores = value
                    persistSettings()
                }
            )) {
                Label(tr("显示成绩徽标"), systemImage: includesScores ? "person.text.rectangle.fill" : "person.text.rectangle")
            }
            .frame(minHeight: 44)
            .listRowBackground(settingsRowBackground)
            .accessibilityIdentifier("constant-table-scores")
            summaryRow
                .frame(minHeight: 44)
                .listRowBackground(settingsBottomBackground)
                .listRowSeparator(.hidden, edges: .bottom)
        } header: {
            Text(tr("定数范围"))
        }
    }

    private var summaryRow: some View {
        Toggle(isOn: Binding(
            get: { worldsEnd },
            set: { switchWorldsEnd($0) }
        )) {
            VStack(alignment: .leading, spacing: 3) {
                Text(worldsEnd ? tr("WE 定数表") : tr("普通谱面定数表"))
                Text(worldsEnd
                    ? tr("{0} 张 WE 谱面 · {1} 个星级组{2}", entries.count, sections.count, isFiltered ? tr(" · 已筛选") : "")
                    : tr("{0} 张谱面 · {1} 个定数{2}", entries.count, sections.count, isFiltered ? tr(" · 已筛选") : ""))
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
            }
        }
        .frame(minHeight: 44)
        .accessibilityLabel(tr("WE 定数表"))
        .accessibilityIdentifier("constant-table-worlds-end")
    }

    private var settingsTopBackground: some View {
        UnevenRoundedRectangle(topLeadingRadius: 24, topTrailingRadius: 24)
            .fill(Color(.secondarySystemGroupedBackground))
    }

    private var settingsRowBackground: some View {
        Rectangle().fill(Color(.secondarySystemGroupedBackground))
    }

    private var settingsBottomBackground: some View {
        UnevenRoundedRectangle(bottomLeadingRadius: 24, bottomTrailingRadius: 24)
            .fill(Color(.secondarySystemGroupedBackground))
    }

    private var exportButton: some View {
        Button { share() } label: {
            ZStack {
                HStack(spacing: 8) {
                    Image(systemName: "square.and.arrow.up")
                    Text(tr("分享图片"))
                }
                .foregroundStyle(.white)
                .opacity(sharing ? 0 : 1)
                if sharing { ProgressView().tint(.white) }
            }
            .frame(maxWidth: .infinity)
        }
        .buttonStyle(.borderedProminent)
        .controlSize(.large)
        // Keep full contrast while rendering; re-entry is guarded inside share().
        .disabled(sections.isEmpty || isRebuildPending)
        .allowsHitTesting(!sharing)
        .accessibilityValue(sharing ? tr("正在生成图片") : "")
        .accessibilityIdentifier("constant-table-export")
    }

    /// Same 180 ms debounce as maimaid: keep the slider immediate, compute sections after idle.
    private func scheduleRebuild() {
        rebuildTask?.cancel()
        isRebuildPending = true
        rebuildTask = Task { @MainActor in
            do {
                try await Task.sleep(for: .milliseconds(180))
            } catch {
                return
            }
            guard !Task.isCancelled else { return }
            rebuildSections()
        }
    }

    /// Releasing the slider applies the final value without waiting for the debounce.
    private func finishRangeChange() {
        rebuildTask?.cancel()
        rebuildSections()
    }

    private func setMinimum(_ value: Double) {
        let requested = min(max(value, 1), 16)
        // maimaid lets either thumb cross the other: the opposite endpoint follows.
        let nextMax = max(requested, maxConstant)
        let adjusted = ChunithmConstantTableRange.shared.adjust(
            current: ConstantTableRangeValue(minimum: minConstant, maximum: maxConstant),
            minLevel: requested,
            maxLevel: nextMax,
            previous: ConstantTableRangeValue(minimum: previousMin, maximum: previousMax)
        )
        previousMin = requested
        previousMax = nextMax
        minConstant = adjusted.minimum
        maxConstant = adjusted.maximum
    }

    private func setMaximum(_ value: Double) {
        let requested = min(max(value, 1), 16)
        let nextMin = min(requested, minConstant)
        let adjusted = ChunithmConstantTableRange.shared.adjust(
            current: ConstantTableRangeValue(minimum: minConstant, maximum: maxConstant),
            minLevel: nextMin,
            maxLevel: requested,
            previous: ConstantTableRangeValue(minimum: previousMin, maximum: previousMax)
        )
        previousMin = nextMin
        previousMax = requested
        minConstant = adjusted.minimum
        maxConstant = adjusted.maximum
    }

    private func persistSettings() {
        do {
            try personal.bridge.setConstantTableSettings(
                minConstant: minConstant,
                maxConstant: maxConstant,
                includeScores: includesScores
            )
        } catch {
            personal.error = error.localizedDescription
        }
    }

    private func persistFilters() {
        do {
            try personal.bridge.setConstantTableFilters(
                categories: filters.categories.sorted(),
                versions: filters.versions.sorted(),
                playableOnly: filters.playableOnly,
                hideDeleted: filters.hideDeleted,
                favoritesOnly: filters.favoritesOnly
            )
        } catch {
            personal.error = error.localizedDescription
        }
    }

    private func persistWorldsEnd() {
        do {
            try personal.bridge.setConstantTableWorldsEnd(worldsEnd: worldsEnd)
        } catch {
            personal.error = error.localizedDescription
        }
    }

    private func switchWorldsEnd(_ value: Bool) {
        worldsEnd = value
        persistWorldsEnd()
        loadResponse()
    }

    /// Renders the whole table into one tall image and opens the system share sheet directly.
    private func share() {
        guard !sharing, !sections.isEmpty else { return }
        let label = rangeLabel
        let version = worldsEnd ? "" : (catalog.bundle?.catalog.versions.last?.version ?? "")
        let server = AppTheme.serverName(personal.snapshot.activeProfile?.server ?? "jp")
        let settings = CatalogFilters(categories: worldsEnd ? [] : filters.categories, versions: filters.versions,
            difficulties: [], types: [], minLevel: 1, maxLevel: 16,
            playableOnly: filters.playableOnly,
            hideDeleted: filters.hideDeleted,
            favoritesOnly: filters.favoritesOnly)
        let rendered = sections
        sharing = true
        Task {
            do {
                let file = try await ConstantTableImageExporter.render(
                    catalog: catalog,
                    rangeLabel: label,
                    version: version,
                    serverLabel: server,
                    sections: rendered,
                    includesScores: includesScores,
                    filterSettings: settings,
                    colorScheme: colorScheme,
                    worldsEnd: worldsEnd
                )
                if !ActivityShare.present(items: [file]) { personal.error = tr("无法打开分享面板") }
            } catch {
                personal.error = tr("无法生成图片")
            }
            sharing = false
        }
    }

    private func reload() {
        guard catalog.bundle != nil else { return }
        loadSettings()
        songs = Dictionary(catalog.allSongs.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        loadResponse()
    }

    private func loadResponse() {
        guard let bundle = catalog.bundle else { return }
        rebuildTask?.cancel()
        do {
            response = worldsEnd
                ? try personal.bridge.weConstants(bundle: bundle)
                : try personal.bridge.constants(bundle: bundle)
            rebuildSections()
        } catch {
            personal.error = error.localizedDescription
        }
    }

    private func loadSettings() {
        guard !editingRange else { return }
        do {
            let settings = try personal.bridge.constantTableSettings()
            minConstant = settings.minConstant
            maxConstant = settings.maxConstant
            includesScores = settings.includeScores
            worldsEnd = settings.worldsEnd
            var loadedFilters = CatalogFilterState()
            loadedFilters.categories = Set(settings.filterCategories)
            loadedFilters.versions = Set(settings.filterVersions)
            loadedFilters.playableOnly = settings.filterPlayableOnly
            loadedFilters.hideDeleted = settings.filterHideDeleted
            loadedFilters.favoritesOnly = settings.filterFavoritesOnly
            filters = loadedFilters
            previousMin = settings.minConstant
            previousMax = settings.maxConstant
        } catch {
            personal.error = error.localizedDescription
        }
    }

    private func rebuildSections() {
        isRebuildPending = false
        let settings = CatalogFilters(categories: worldsEnd ? [] : filters.categories, versions: filters.versions, difficulties: [], types: [],
            minLevel: 1, maxLevel: 16,
            playableOnly: filters.playableOnly,
            hideDeleted: filters.hideDeleted,
            favoritesOnly: filters.favoritesOnly)
        let filtered = ConstantTableResponse(entries: ConstantTableCalculatorKt.filterConstantTableEntries(entries: response?.entries ?? [], filters: settings))
        sections = worldsEnd
            ? ConstantTableCalculatorKt.weTableSections(entries: filtered.entries)
            : ConstantTableRangeKt.constantTableRangeSections(
                entries: filtered.entries,
                minConstant: minConstant,
                maxConstant: maxConstant
            )
    }
}

private struct ConstantTableLevelSlider: View {
    let label: String
    @Binding var value: Double
    let isEnabled: Bool
    let onEditingChanged: (Bool) -> Void

    var body: some View {
        VStack(spacing: 8) {
            HStack {
                Text(label).font(.body)
                Spacer(minLength: 8)
                Text(value.formatted(.number.precision(.fractionLength(1))))
                    .font(.body)
                    .monospacedDigit()
                    .foregroundStyle(.secondary)
            }
            Slider(value: $value, in: 1...16, step: 0.1, onEditingChanged: onEditingChanged)
                .disabled(!isEnabled)
                .accessibilityLabel(label)
                .accessibilityValue(value.formatted(.number.precision(.fractionLength(1))))
        }
    }
}
