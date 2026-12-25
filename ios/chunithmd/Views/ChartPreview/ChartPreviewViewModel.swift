import Foundation
import Observation
import Shared

/// One previewable chart sheet: the shared repository option plus the catalog chart type it was
/// resolved from. `PreviewOption.id` is the mapping track id (the same for every difficulty of a
/// song), so the chart path is the stable identity used for selection and de-duplication.
struct ChartPreviewSheet: Identifiable {
    let type: String
    let option: PreviewOption

    var id: String { option.chartPath }
    var label: String { option.label }
    var level: Int { Int(option.level) }

    /// WORLD'S END is represented by level 5 in the mapping; its label is the raw catalog tag.
    var isWorldsEnd: Bool { level == 5 || type.caseInsensitiveCompare("we") == .orderedSame }

    /// Label shown in the difficulty selector: the first three letters for standard difficulties,
    /// the raw catalog label for WORLD'S END (matching the Android `TabRow` labels).
    var shortLabel: String {
        isWorldsEnd ? option.label : String(option.label.prefix(3)).uppercased()
    }

    /// `STD` / `WE`, or another mapping type upper-cased. Used to disambiguate the selector when a
    /// song has previews of more than one type.
    var typeLabel: String {
        switch type.lowercased() {
        case "std", "standard": return "STD"
        default: return type.uppercased()
        }
    }
}

/// Timing constants shared by the preview page and the streamed fullscreen view.
nonisolated enum ChartPreviewTiming {
    /// Hold-to-boost speed multiplier on the stage (Android `BOOST_SPEED`).
    static let boostSpeed = 1.5
    /// How long the revealed fullscreen density timeline stays visible after the last interaction.
    static let timelineRevealMs = 2500
    /// Invariant HUD badge shown while the hold-to-boost speed is active; a game term, not copy.
    static let boostLabel = "1.5X"
}

/// Owns availability checking, the per-difficulty chart download, the decoded art and the audio
/// engine for one preview page.
///
/// The page stays on a plain progress ring until the selected chart has been fetched, parsed and
/// its shared art decoded; only then is `.ready` published so every control can render real data
/// together. Music may still be downloading/decoding behind the stage's loading overlay.
@MainActor
@Observable
final class ChartPreviewViewModel {
    enum Failure: Equatable, Sendable {
        case noChart
        case loadFailed
    }

    enum State: Equatable, Sendable {
        case checking
        case ready
        case failure(Failure)
    }

    let song: CatalogSongViewData
    let playerName: String
    let playerRating: Double
    let audioEngine = ChartAudioEngine()
    let settingsStore: ChartPreviewSettingsStore

    private(set) var state: State = .checking
    private(set) var options: [ChartPreviewSheet] = []
    private(set) var selected: ChartPreviewSheet?
    private(set) var chart: PreviewChart?
    private(set) var art: ChartArt?
    private(set) var analysis: ChartAnalysis?
    private(set) var controller: ChartPlaybackController?

    /// Incremented whenever a different chart is fully ready, so the page can reset playback.
    private(set) var chartRevision = 0

    /// True from the moment a chart is published until its `prepare` call settles. This bridges the
    /// gap between publishing `.ready` and the engine moving to `.preparing`, so the page never
    /// starts playback against a stale track while the new one is being set up.
    private(set) var isPreparingAudio = false

    var settings: ChartPreviewSettings { settingsStore.settings }

    /// True while the selected track is still downloading/decoding. A missing or failed track is
    /// not pending, so the chart can still play silently on the controller's wall clock.
    var audioPending: Bool {
        if isPreparingAudio { return true }
        guard chart != nil else { return false }
        switch audioEngine.state {
        case .idle, .preparing: return true
        case .ready, .failed: return false
        }
    }

    /// True once the music track failed to load/decode; the page then notes the silent fallback.
    var audioFailed: Bool {
        if case .failed = audioEngine.state { return true }
        return false
    }

    var downloadProgress: ChartDownloadProgress? { audioEngine.downloadProgress }

    private let sharedSong: CatalogSong?
    private let jacketURL: URL?

    @ObservationIgnored private var jacketData: Data?
    @ObservationIgnored private var jacketLoaded = false
    @ObservationIgnored private var loadTask: Task<Void, Never>?
    @ObservationIgnored private var audioTask: Task<Void, Never>?
    @ObservationIgnored private var loadToken = UUID()

    init(
        song: CatalogSongViewData,
        catalog: CatalogStore,
        personal: PersonalStore,
        settingsStore: ChartPreviewSettingsStore? = nil
    ) {
        self.song = song
        self.settingsStore = settingsStore ?? .shared
        sharedSong = catalog.bundle?.catalog.songs.first { $0.songId == song.songId }
        jacketURL = catalog.jacketURL(for: song.imageName)
        playerName = personal.snapshot.activeProfile?.name ?? ""
        playerRating = personal.rating
    }

    // MARK: - Loading

    /// Re-checks availability and loads the preview again. Used on first appearance and by the
    /// failure notice's retry button. The initial selection is the hardest option (the last one).
    func load() {
        startLoad(selecting: nil)
    }

    /// Switches to another difficulty of the currently loaded song.
    func select(_ sheet: ChartPreviewSheet) {
        guard state == .ready, selected?.id != sheet.id, options.contains(where: { $0.id == sheet.id }) else {
            return
        }
        startLoad(selecting: sheet)
    }

    private func startLoad(selecting sheet: ChartPreviewSheet?) {
        loadTask?.cancel()
        let token = UUID()
        loadToken = token
        let reuseOptions = sheet != nil && !options.isEmpty
        state = .checking
        // The previous chart's sound must stop as soon as the page leaves `.ready`, matching the
        // Android content disposal; the new chart's audio is prepared once it has been parsed.
        controller?.stop()
        audioEngine.pause()
        audioEngine.stopSfx()
        loadTask = Task { [weak self] in
            await self?.performLoad(selecting: sheet, reuseOptions: reuseOptions, token: token)
        }
    }

    private func performLoad(selecting sheet: ChartPreviewSheet?, reuseOptions: Bool, token: UUID) async {
        do {
            let available: [ChartPreviewSheet]
            if reuseOptions {
                available = options
            } else {
                available = try await fetchOptions()
            }
            try Task.checkCancellation()
            guard token == loadToken else { return }

            let target: ChartPreviewSheet?
            if let sheet {
                target = available.first { $0.id == sheet.id }
            } else {
                target = available.last
            }
            guard let target else {
                state = .failure(sheet == nil ? .noChart : .loadFailed)
                return
            }

            let preview = try await ChartPreviewRepository.shared.load(option: target.option)
            try Task.checkCancellation()
            guard token == loadToken else { return }

            let loadedChart = preview.chart
            let loadedAnalysis = loadedChart.analysis(duration: Float(loadedChart.durationMs))
            let loadedArt = try await loadArt()
            try Task.checkCancellation()
            guard token == loadToken else { return }

            publish(options: available, selected: target, chart: loadedChart, analysis: loadedAnalysis, art: loadedArt)
        } catch is CancellationError {
            return
        } catch {
            guard token == loadToken, !Task.isCancelled else { return }
            state = .failure(.loadFailed)
        }
    }

    /// Queries the mapping for every chart type present in the song so all difficulties of both
    /// STD and WE are previewable. `optionsOrNull` returns nil when a type simply has no
    /// previewable mapping entry; real network/decoding failures still throw and surface as
    /// `.loadFailed`.
    private func fetchOptions() async throws -> [ChartPreviewSheet] {
        guard let sharedSong else { return [] }
        var loaded: [ChartPreviewSheet] = []
        var seenPaths = Set<String>()
        for type in Self.orderedTypes(of: song.sheets) {
            let list = try await ChartPreviewRepository.shared.optionsOrNull(song: sharedSong, type: type)
            try Task.checkCancellation()
            guard let list else { continue }
            for option in list where seenPaths.insert(option.chartPath).inserted {
                loaded.append(ChartPreviewSheet(type: type, option: option))
            }
        }
        return loaded
    }

    /// Distinct chart types in the song, standard difficulties first and WORLD'S END after them.
    nonisolated static func orderedTypes(of sheets: [CatalogSongViewData.Sheet]) -> [String] {
        var unique: [String] = []
        for sheet in sheets where !unique.contains(where: { $0.caseInsensitiveCompare(sheet.type) == .orderedSame }) {
            unique.append(sheet.type)
        }
        let standard = unique.filter { isStandardType($0) }
        let worldsEnd = unique.filter { isWorldsEndType($0) }
        let other = unique.filter { !isStandardType($0) && !isWorldsEndType($0) }
        return standard + worldsEnd + other
    }

    nonisolated static func isStandardType(_ type: String) -> Bool {
        type.caseInsensitiveCompare("std") == .orderedSame || type.caseInsensitiveCompare("standard") == .orderedSame
    }

    nonisolated static func isWorldsEndType(_ type: String) -> Bool {
        type.caseInsensitiveCompare("we") == .orderedSame
    }

    private func publish(
        options: [ChartPreviewSheet],
        selected: ChartPreviewSheet,
        chart: PreviewChart,
        analysis: ChartAnalysis,
        art: ChartArt
    ) {
        self.options = options
        self.selected = selected
        self.chart = chart
        self.analysis = analysis
        self.art = art

        controller?.stop()
        let playback = ChartPlaybackController(durationMs: Double(chart.durationMs), engine: audioEngine)
        playback.applyPlaybackSpeed(settingsSpeed: Double(settings.rate), boost: 1)
        controller = playback

        prepareAudio(for: selected, chart: chart)

        chartRevision += 1
        state = .ready
    }

    // MARK: - Art

    private func loadArt() async throws -> ChartArt {
        if !jacketLoaded {
            jacketLoaded = true
            jacketData = await Self.fetchJacketData(from: jacketURL)
        }
        let data = jacketData
        // ChartArt.load is nonisolated and synchronous; decode the bundled assets off the main actor.
        return try await Task.detached(priority: .userInitiated) {
            try ChartArt.load(jacketData: data)
        }.value
    }

    private nonisolated static func fetchJacketData(from url: URL?) async -> Data? {
        guard let url else { return nil }
        if url.isFileURL { return try? Data(contentsOf: url) }
        var request = URLRequest(url: url)
        request.timeoutInterval = 10
        return try? await URLSession.shared.data(for: request).0
    }

    // MARK: - Audio

    /// Starts preparing the track for the newly published chart. `ChartAudioEngine.prepare` is
    /// self-contained (it configures the chart's SFX timing and, for the same audio path, keeps the
    /// already decoded track); it returns false after moving the engine to `.failed`.
    private func prepareAudio(for sheet: ChartPreviewSheet, chart: PreviewChart) {
        audioTask?.cancel()
        audioEngine.pause()
        audioEngine.stopSfx()
        isPreparingAudio = true
        let token = loadToken
        let audioPath = sheet.option.audioPath
        let durationMs = Double(chart.durationMs)
        audioTask = Task { [weak self] in
            guard let self else { return }
            _ = await self.audioEngine.prepare(audioPath: audioPath, chart: chart, durationMs: durationMs)
            guard !Task.isCancelled, token == self.loadToken else { return }
            self.audioTask = nil
            self.isPreparingAudio = false
        }
    }

    // MARK: - Settings

    /// Persists a new settings snapshot. The page observes `settings` and applies the volumes and
    /// playback speed to the engine/controller.
    func updateSettings(_ next: ChartPreviewSettings) {
        settingsStore.update { $0 = next }
    }

    // MARK: - Lifecycle

    /// Stops playback, cancels in-flight work and releases the audio engine. Called when the page
    /// is dismissed for good (never for the in-place fullscreen presentation).
    func release() {
        loadTask?.cancel()
        loadTask = nil
        audioTask?.cancel()
        audioTask = nil
        loadToken = UUID()
        isPreparingAudio = false
        controller?.stop()
        audioEngine.pause()
        audioEngine.stopSfx()
        audioEngine.release()
    }
}
