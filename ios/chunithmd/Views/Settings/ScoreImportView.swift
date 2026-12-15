import Shared
import SwiftUI
import UIKit

struct ScoreImportView: View {
    let provider: String
    @Environment(CatalogStore.self) private var catalog
    @Environment(PersonalStore.self) private var personal
    @Environment(\.openURL) private var openURL
    @State private var store = ScoreImportStore()
    @State private var code = ""
    @State private var showOtogame = false
    @State private var awaitingBrowser = false
    @State private var capture = WahlapCaptureStore()
    @State private var captureBackgroundTask: UIBackgroundTaskIdentifier = .invalid

    private var state: ScoreImportStore.Provider { store.states[provider] ?? .init() }
    private var title: String {
        switch provider {
        case "fish": tr("从水鱼查分器导入")
        case "lxns": tr("从落雪咖啡屋导入")
        case "wahlap": tr("从华立导入")
        default: tr("从 Otogame 导入")
        }
    }
    private struct SessionID: Hashable {
        let profile: String?
        let server: String?
        let bundle: ObjectIdentifier?
    }
    private var sessionID: SessionID {
        SessionID(profile: personal.snapshot.activeProfile?.id,
                  server: personal.snapshot.activeProfile?.server,
                  bundle: catalog.bundle.map(ObjectIdentifier.init))
    }

    var body: some View {
        List {
            Section {
                ScoreImportHeader(provider: provider)
                    .listRowInsets(EdgeInsets())
            }
            .listSectionSeparator(.hidden)

            Section {
                if let profile = personal.snapshot.activeProfile {
                    HomeProfileCard(profile: profile, rating: personal.rating, accessory: .none)
                        .listRowInsets(EdgeInsets())
                        .listRowBackground(Color.clear)
                } else {
                    Text(tr("无档案"))
                }
            } header: {
                Text(tr("你正在操作：")).textCase(nil)
            }
            .listSectionSeparator(.hidden)

            Group {
                switch provider {
                case "fish":
                    DivingFishImportSections(state: state, authorize: authorize, sync: synchronize) {
                        store.bridge?.disconnect(provider: provider)
                    }
                case "lxns":
                    LxnsImportSections(state: state, code: $code, authorize: authorize, sync: synchronize,
                                       disconnect: { store.bridge?.disconnect(provider: provider) }) {
                        store.bridge?.exchange(code: code)
                        code = ""
                    }
                case "wahlap":
                    wahlapSections
                default:
                    otogameSections
                }
            }
            .disabled(store.bridge == nil)
            ScoreImportStatusSection(state: state, error: store.error) {
                awaitingBrowser = false
                store.bridge?.cancel()
            }
            if catalog.bundle == nil {
                Section { Text(tr("请先在静态数据中下载歌曲目录。")).foregroundStyle(.secondary) }
            }
        }
        .listStyle(.insetGrouped)
        .scrollDismissesKeyboard(.interactively)
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(isPresented: $showOtogame) {
            if let profileID = personal.snapshot.activeProfile?.id {
                OtogameLoginView(connected: state.connected) { header in
                    store.bridge?.captureOtogame(profileId: profileID, header: header)
                }
            }
        }
        .task(id: sessionID) {
            guard let bundle = catalog.bundle, let profile = personal.snapshot.activeProfile else {
                store.close()
                return
            }
            if store.start(bundle: bundle, profile: profile) {
                code = ""
                awaitingBrowser = false
                showOtogame = false
            }
        }
        .onChange(of: state.url) { _, value in
            guard awaitingBrowser, let value, let url = URL(string: value) else { return }
            awaitingBrowser = false
            openURL(url)
        }
        .onChange(of: state.error) { _, error in
            if error != nil { awaitingBrowser = false }
        }
        .onChange(of: state.busy) { _, busy in
            guard provider == "wahlap", !busy else { return }
            capture.clearHooking()
            if state.result != nil { stopCapture() }
        }
        .onDisappear {
            if provider == "wahlap" { stopCapture() }
            if !showOtogame { store.close() }
            personal.reload(catalog: catalog)
        }
    }

    private var otogameSections: some View {
        Group {
            Section {
                Label(state.connected ? tr("Otogame 会话已就绪") : tr("请先登录 Otogame"),
                      systemImage: state.connected ? "checkmark.circle.fill" : "person.crop.circle.badge.exclamationmark")
                    .foregroundStyle(state.connected ? .green : .secondary)
            } footer: {
                if !state.eligible { Text(tr("需要启用一个日服档案。")) }
            }
            Section {
                Button { showOtogame = true } label: {
                    HStack {
                        Label(tr("登录 Otogame"), systemImage: "person.crop.circle.badge.checkmark")
                        Spacer()
                        Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                    }
                }
                .tint(.primary)
                .disabled(!state.eligible || state.busy)
                .accessibilityIdentifier("import-otogame-login")
                Button(tr("同步游玩记录"), systemImage: "arrow.triangle.2.circlepath", action: synchronize)
                    .disabled(!state.eligible || !state.connected || state.busy)
                    .accessibilityIdentifier("import-sync")
            }
        }
    }

    private var wahlapSections: some View {
        Group {
            if !state.eligible {
                Section {
                    Label(tr("需要启用一个国服档案。"), systemImage: "person.crop.circle.badge.exclamationmark")
                        .foregroundStyle(.secondary)
                }
            }
            WahlapImportSections(
                isRunning: capture.isRunning,
                hasCapturedAuth: state.connected || capture.capturedAuthUrl != nil,
                isStarting: capture.isStarting,
                busy: state.busy,
                error: capture.lastError,
                start: startCapture,
                stop: stopCapture,
                sync: synchronize
            )
            .disabled(!state.eligible)
        }
    }

    private func startCapture() {
        guard let profileID = personal.snapshot.activeProfile?.id, let bridge = store.bridge else { return }
        // Keep the local listeners alive while the user switches to Settings/WeChat.
        if captureBackgroundTask == .invalid {
            captureBackgroundTask = UIApplication.shared.beginBackgroundTask(withName: "wahlap-capture") {
                stopCapture()
            }
        }
        capture.start(
            authUrlProvider: {
                await withCheckedContinuation { continuation in
                    bridge.wahlapAuthUrl { url in
                        continuation.resume(returning: url)
                    }
                }
            },
            onCaptured: { url in
                bridge.captureWahlap(profileId: profileID, url: url)
            }
        )
    }

    private func stopCapture() {
        capture.stop()
        if captureBackgroundTask != .invalid {
            UIApplication.shared.endBackgroundTask(captureBackgroundTask)
            captureBackgroundTask = .invalid
        }
    }

    private func authorize() {
        awaitingBrowser = true
        store.bridge?.authorize(provider: provider)
    }

    private func synchronize() {
        // Auth URL is already captured; stop the local proxy so score
        // fetching uses the real network (and the user can remove the
        // manual Wi-Fi proxy) instead of looping through the capturer.
        if provider == "wahlap" { stopCapture() }
        store.bridge?.importScores(provider: provider)
    }
}
