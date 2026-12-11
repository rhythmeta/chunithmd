import SwiftUI
import Shared

struct PlateProgressView: View {
    @Environment(CatalogStore.self) private var catalog
    @Environment(PersonalStore.self) private var personal
    @State private var response: PlateProgressResponse?
    @State private var preferences: PlateProgressPreferences?

    private var difficulty: String { preferences?.difficulty ?? "" }
    private var remaining: Bool { preferences?.remainingOnly ?? false }

    var body: some View {
        ScrollView {
            VStack(spacing: 20) {
                if let response {
                    let scoped = response.forDifficulty(difficulty: difficulty.isEmpty ? nil : difficulty)
                    VStack(spacing: 16) {
                        if response.plateType == .forever {
                            PlateSummaryCard(response: response, difficulty: "")
                        } else {
                            PlateSummaryCard(response: scoped, difficulty: difficulty)
                        }
                        menus(response)
                    }
                    sections(scoped)
                } else {
                    ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 240)
                }
            }
            .padding(.horizontal, 16).padding(.top, 16).padding(.bottom, 40)
        }
        .background(AppTheme.page)
        .navigationTitle(tr("牌子进度"))
        .navigationBarTitleDisplayMode(.large)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Toggle(tr("只看未完成"), isOn: Binding(
                        get: { remaining },
                        set: { savePreferences(remainingOnly: $0) }
                    ))
                    .disabled(preferences == nil)
                } label: {
                    Label(tr("筛选"),
                          systemImage: remaining ? "line.3.horizontal.decrease.circle.fill" : "line.3.horizontal.decrease.circle")
                        .labelStyle(.iconOnly)
                }
                .tint(.primary)
                .accessibilityIdentifier("plate-filter")
            }
        }
        .task(id: personal.revision) {
            do { preferences = try personal.bridge.plateProgressPreferences() }
            catch { personal.error = error.localizedDescription }
        }
        .task(id: "\(personal.revision):\(catalog.allSongs.count):\(preferences?.selectedVersion ?? ""):\(preferences?.plateType.name ?? "")") {
            guard let bundle = catalog.bundle, let preferences else { return }
            do {
                response = try personal.bridge.plate(
                    bundle: bundle, version: preferences.selectedVersion, kind: preferences.plateType.name
                )
            } catch { personal.error = error.localizedDescription }
        }
    }

    private func savePreferences(
        version: String? = nil, plateType: PlateType? = nil, difficulty: String? = nil, remainingOnly: Bool? = nil
    ) {
        guard let preferences else { return }
        let selectedDifficulty = difficulty ?? preferences.difficulty
        let updated = PlateProgressPreferences(
            selectedVersion: version ?? preferences.selectedVersion,
            plateType: plateType ?? preferences.plateType,
            difficulty: selectedDifficulty.flatMap { $0.isEmpty ? nil : $0 },
            remainingOnly: remainingOnly ?? preferences.remainingOnly
        )
        do {
            try personal.bridge.setPlateProgressPreferences(preferences: updated)
            self.preferences = updated
        } catch { personal.error = error.localizedDescription }
    }

    private func menus(_ response: PlateProgressResponse) -> some View {
        let rankedGroups = response.rankedGroups(difficulty: difficulty.isEmpty ? nil : difficulty)
        return HStack(spacing: 10) {
            Menu {
                Picker(tr("版本"), selection: Binding(
                    get: { response.selectedGroup?.version ?? "" },
                    set: { savePreferences(version: $0) }
                )) {
                    ForEach(rankedGroups, id: \.version) { Text($0.name).tag($0.version) }
                }
            } label: {
                PlateMenuLabel(title: tr("版本"), selection: response.selectedGroup?.name ?? "—", systemImage: "square.stack.3d.up.fill")
            }
            .menuOrder(.fixed)
            .accessibilityIdentifier("plate-version")
            Menu {
                Picker(tr("展示难度"), selection: Binding(
                    get: { difficulty },
                    set: { savePreferences(difficulty: $0) }
                )) {
                    Text(tr("全部难度")).tag("")
                    ForEach(PlateProgressCalculator.shared.difficulties, id: \.self) { Text($0.uppercased()).tag($0) }
                }
            } label: {
                PlateMenuLabel(title: tr("难度"), selection: difficulty.isEmpty ? tr("全部难度") : difficulty.uppercased(), systemImage: "dial.medium.fill")
            }
            .accessibilityIdentifier("plate-difficulty")
            Menu {
                Picker(tr("牌子类型"), selection: Binding(
                    get: { preferences?.plateType ?? .spirit },
                    set: { savePreferences(plateType: $0) }
                )) {
                    ForEach(PlateType.entries, id: \.name) { plate in
                        Text("\(plate.title) · \(tr(plate.requirement))").tag(plate)
                    }
                }
            } label: {
                PlateMenuLabel(title: tr("牌子类型"), selection: response.plateType.title, systemImage: "sparkles.rectangle.stack.fill")
            }
            .accessibilityIdentifier("plate-kind")
        }
        .buttonStyle(.plain).tint(.primary)
    }

    @ViewBuilder
    private func sections(_ response: PlateProgressResponse) -> some View {
        let sections = response.sections(difficulty: nil, remainingOnly: false)
        let visible = sections.filter { !$0.visibleCharts(remainingOnly: remaining).isEmpty }
        let songs = Dictionary(catalog.allSongs.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        if response.selectedGroup == nil {
            ContentUnavailableView(tr("暂无牌子进度"), systemImage: "music.note.list",
                                   description: Text(tr("当前服务器没有可用的 BASIC～MASTER 谱面。")))
        } else if visible.isEmpty {
            ContentUnavailableView(tr("没有符合条件的谱面"), systemImage: "music.note.list",
                                   description: Text(remaining ? tr("当前展示范围内没有未完成谱面。") : tr("试试切换展示难度。")))
        } else {
            LazyVStack(spacing: 24) {
                ForEach(visible, id: \.level) { section in
                    PlateLevelSectionView(section: section, tint: plateColor(response.plateType), remainingOnly: remaining, songs: songs)
                }
            }
        }
    }
}
