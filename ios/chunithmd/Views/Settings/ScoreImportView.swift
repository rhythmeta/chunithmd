import Shared
import SwiftUI

struct ScoreImportView: View {
    let provider: String
    @Environment(CatalogStore.self) private var catalog
    @Environment(PersonalStore.self) private var personal
    @Environment(\.openURL) private var openURL
    @State private var store = ScoreImportStore()
    @State private var archive = ArchiveImportStore()
    @State private var code = ""
    @State private var showOtogame = false
    @State private var awaitingBrowser = false

    private var state: ScoreImportStore.Provider {
        provider == "archive" ? archive.state : store.states[provider] ?? .init()
    }
    private var title: String {
        switch provider {
        case "archive": tr("存档导入")
        case "fish": tr("从水鱼查分器导入")
        case "lxns": tr("从落雪咖啡屋导入")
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
                case "archive":
                    ArchiveImportSections(store: archive)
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
                default:
                    otogameSections
                }
            }
            .disabled(provider != "archive" && store.bridge == nil)
            ScoreImportStatusSection(state: state, error: store.error, isArchive: provider == "archive") {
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
            if provider == "archive" {
                archive.cancel()
                return
            }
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
        .onDisappear {
            if provider == "archive" {
                archive.cancel()
                return
            }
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

    private func authorize() {
        awaitingBrowser = true
        store.bridge?.authorize(provider: provider)
    }

    private func synchronize() { store.bridge?.importScores(provider: provider) }
}
