import Shared
import SwiftUI
import UIKit

struct BestTableView: View {
    @Environment(CatalogStore.self) private var catalog
    @Environment(PersonalStore.self) private var personal
    @Environment(\.colorScheme) private var colorScheme

    @State private var response: BestTableResponse?
    @State private var entries: [BestTableEntry] = []
    @State private var selectedVersion: String?
    @State private var theoretical = false
    @State private var filters = BestTableFilterState()
    @State private var bestCount = 30
    @State private var newCount = 20
    @State private var showSettings = false
    @State private var sharing = false
    @State private var shareURL: URL?
    @State private var showsShareSheet = false

    private var filteredEntries: [BestTableEntry] {
        BestTableCalculatorKt.filterBestTableEntries(
            entries: entries,
            difficultyFilter: filters.difficulties.sorted(),
            categoryFilter: filters.categories.sorted(),
            rankFilter: filters.ranks.sorted(),
            clearFilter: filters.clears.sorted(),
            comboFilter: filters.combos.sorted(),
            chainFilter: filters.chains.sorted()
        )
    }

    private var summary: PlayerRatingSummary? {
        guard response != nil else { return nil }
        let chartEntries = filteredEntries.map { entry in
            RatingChartEntry(chartId: entry.chartId, songId: entry.songId, rating: entry.rating, isNew: entry.isNew)
        }
        return RatingCalculatorKt.calculatePlayerRating(
            entries: chartEntries,
            bestSlotCount: Int32(bestCount),
            newSlotCount: Int32(newCount)
        )
    }

    private var selectedBestEntries: [BestTableEntry] {
        guard let summary else { return [] }
        let byID = Dictionary(uniqueKeysWithValues: filteredEntries.map { ($0.chartId, $0) })
        return summary.best30.compactMap { byID[$0.chartId] }
    }

    private var selectedNewEntries: [BestTableEntry] {
        guard let summary else { return [] }
        let byID = Dictionary(uniqueKeysWithValues: filteredEntries.map { ($0.chartId, $0) })
        return summary.new20.compactMap { byID[$0.chartId] }
    }

    private var settingsActive: Bool {
        theoretical || selectedVersion != nil || !filters.isEmpty || bestCount != 30 || newCount != 20
    }

    private var difficultyOptions: [String] {
        let present = Set(entries.map { $0.difficulty.lowercased() })
        let order = ["basic", "advanced", "expert", "master", "ultima"]
        return order + present.subtracting(order).sorted()
    }

    private var rankOptions: [String] {
        let order = ["SSS+", "SSS", "SS+", "SS", "S+", "S", "AAA", "AA", "A", "BBB", "BB", "B", "C", "D"]
        let present = Set(entries.map { $0.rank.uppercased() })
        return order.filter(present.contains) + present.subtracting(order).sorted()
    }

    private var categoryOptions: [String] {
        Array(Set(entries.map(\.category).filter { !$0.isEmpty })).sorted()
    }

    var body: some View {
        List {
            if let summary {
                Section {
                    BestTableSummaryView(summary: summary, bestEntries: selectedBestEntries, newEntries: selectedNewEntries)
                        .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 8, trailing: 0))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                }

                BestTableSection(title: "N\(newCount)", entries: selectedNewEntries)
                BestTableSection(title: "B\(bestCount)", entries: selectedBestEntries)
            } else {
                Section {
                    ProgressView(tr("正在计算 Best 表"))
                }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(tr("Best 表"))
        .scrollDismissesKeyboard(.interactively)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { showSettings = true } label: {
                    Image(systemName: "slider.horizontal.3")
                }
                .tint(settingsActive ? .orange : .primary)
                .accessibilityLabel(tr("Best 表设置"))
                .accessibilityIdentifier("best-settings")
            }
            ToolbarItem(placement: .topBarTrailing) {
                if sharing {
                    ProgressView().controlSize(.small)
                } else {
                    Button(tr("分享 Best 50"), systemImage: "square.and.arrow.up") { share() }
                        .labelStyle(.iconOnly)
                        .tint(.primary)
                        .disabled(summary == nil || (selectedBestEntries.isEmpty && selectedNewEntries.isEmpty))
                        .accessibilityIdentifier("best-share")
                }
            }
        }
        .onDisappear { selectedVersion = nil }
        .task(id: loadID) {
            reload()
        }
        .onChange(of: response?.preferences.bestCount) { _, value in
            if let value { bestCount = Int(value) }
        }
        .onChange(of: response?.preferences.newCount) { _, value in
            if let value { newCount = Int(value) }
        }
        .sheet(isPresented: $showSettings) {
            BestTableSettingsView(
                filters: $filters,
                theoretical: $theoretical,
                selectedVersion: $selectedVersion,
                bestCount: $bestCount,
                newCount: $newCount,
                serverVersion: response?.serverVersion,
                versions: response?.versions ?? [],
                difficulties: difficultyOptions,
                categories: categoryOptions,
                ranks: rankOptions,
                onCommitCapacity: commitCapacity,
                onReset: resetSettings
            )
        }
        .sheet(isPresented: $showsShareSheet, onDismiss: cleanShareFile) {
            if let shareURL {
                BestTablePosterShareSheet(url: shareURL)
            }
        }
    }

    private func reload() {
        guard let bundle = catalog.bundle else {
            response = nil
            entries = []
            return
        }
        do {
            let current = try personal.bridge.bestTable(bundle: bundle, version: selectedVersion)
            response = current
            bestCount = Int(current.preferences.bestCount)
            newCount = Int(current.preferences.newCount)
            entries = try personal.bridge.allBestTableEntries(
                bundle: bundle,
                version: selectedVersion,
                theoretical: theoretical
            )
        } catch {
            personal.error = error.localizedDescription
            response = nil
            entries = []
        }
    }

    private var loadID: String {
        let version = selectedVersion ?? "auto"
        return "\(personal.revision)-\(version)-\(theoretical)"
    }

    private func commitCapacity() {
        let normalizedBest = bestCount.clamped(to: 1...99)
        let normalizedNew = newCount.clamped(to: 1...99)
        bestCount = normalizedBest
        newCount = normalizedNew
        personal.perform(catalog: catalog) {
            try personal.bridge.setBestTableCapacity(bestCount: Int32(normalizedBest), newCount: Int32(normalizedNew))
        }
    }

    private func resetSettings() {
        filters = BestTableFilterState()
        theoretical = false
        selectedVersion = nil
        bestCount = 30
        newCount = 20
        personal.perform(catalog: catalog) {
            try personal.bridge.setBestTableCapacity(
                bestCount: 30,
                newCount: 20
            )
        }
    }

    private func share() {
        guard let summary, !sharing else { return }
        sharing = true
        Task {
            do {
                let request = BestTablePosterRequest(
                    catalog: catalog,
                    userName: personal.snapshot.activeProfile?.name ?? "",
                    rating: summary.displayedRating,
                    bestEntries: selectedBestEntries,
                    newEntries: selectedNewEntries,
                    bestCount: bestCount,
                    newCount: newCount,
                    version: response?.effectiveVersion.map {
                        CatalogVersionFormatter.shared.badge(version: $0)
                    } ?? tr("自动"),
                    serverLabel: AppTheme.serverName(personal.snapshot.activeProfile?.server ?? "jp"),
                    date: .now,
                    avatar: profileAvatar,
                    filterDifficulties: filters.difficulties.sorted(),
                    colorScheme: colorScheme
                )
                let file = try await BestTableImageExporter.render(request)
                cleanShareFile()
                shareURL = file
                showsShareSheet = true
            } catch {
                personal.error = tr("无法生成图片")
            }
            sharing = false
        }
    }

    /// The active profile's stored picture, decoded for the poster header.
    private var profileAvatar: CGImage? {
        let bytes = personal.snapshot.activeProfile?.avatar ?? []
        guard !bytes.isEmpty,
              let image = UIImage(data: Data(bytes.map { UInt8(bitPattern: $0) })) else { return nil }
        return image.cgImage
    }

    /// A share extension may still read the file while the sheet is up, so it only goes away after.
    private func cleanShareFile() {
        if let shareURL { WebPImageEncoder.cleanupShareFile(shareURL) }
        shareURL = nil
    }
}

private extension Int {
    func clamped(to range: ClosedRange<Int>) -> Int {
        Swift.min(Swift.max(self, range.lowerBound), range.upperBound)
    }
}
