import Shared
import SwiftUI

struct ProfilesView: View {
    @Environment(CatalogStore.self) private var catalog
    @Environment(PersonalStore.self) private var personal
    @State private var editing: PersonalSnapshot.Profile?
    @State private var adding = false
    @State private var deletingID: String?
    @State private var serverVersions: [String: String] = [:]

    var body: some View {
        List {
            if personal.snapshot.profiles.isEmpty {
                ContentUnavailableView {
                    Label(tr("还没有用户档案"), systemImage: "person.crop.circle.badge.plus")
                } description: {
                    Text(tr("创建档案以保存你的本地设置"))
                }
            } else {
                ForEach(personal.snapshot.profiles) { profile in
                    Button {
                        activate(profile)
                    } label: {
                        ProfileRow(profile: profile, version: profile.gameVersion.flatMap {
                            $0.isEmpty ? nil : CatalogVersionFormatter.shared.badge(version: $0)
                        } ?? serverVersions[profile.server])
                    }
                    .buttonStyle(.plain)
                    .disabled(personal.isSwitchingProfile)
                    .accessibilityIdentifier("profile-row-" + profile.id)
                    .accessibilityValue(profile.active ? tr("当前档案") : "")
                    .overlay(alignment: .trailing) {
                        // Swipe actions collapse on tap, so keep the dialog anchored to the row.
                        Color.clear
                            .frame(width: 44, height: 44)
                            .allowsHitTesting(false)
                            .confirmationDialog(
                                tr("删除档案及其成绩？"),
                                isPresented: Binding(
                                    get: { deletingID == profile.id },
                                    set: { if !$0 && deletingID == profile.id { deletingID = nil } }
                                ),
                                titleVisibility: .visible
                            ) {
                                Button(tr("删除"), role: .destructive) {
                                    personal.perform(catalog: catalog) { try personal.bridge.deleteProfile(id: profile.id) }
                                }
                                Button(tr("取消"), role: .cancel) {}
                            } message: {
                                Text(tr("删除后本地档案信息将无法恢复。"))
                            }
                    }
                    .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                        if !profile.active {
                            Button(tr("删除"), systemImage: "trash") { deletingID = profile.id }
                                .tint(.red)
                        }
                        Button(tr("编辑"), systemImage: "pencil") { editing = profile }.tint(.blue)
                    }
                    .contextMenu {
                        Button(tr("编辑"), systemImage: "pencil") { editing = profile }
                        if !profile.active {
                            Button(tr("删除"), systemImage: "trash", role: .destructive) { deletingID = profile.id }
                        }
                    }
                }
            }
        }
        .navigationTitle(tr("用户档案"))
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button(tr("新建档案"), systemImage: "plus") { adding = true }
                    .labelStyle(.iconOnly).tint(.primary)
            }
        }
        .sheet(isPresented: $adding) { ProfileEditorView(profile: nil) }
        .sheet(item: $editing) { ProfileEditorView(profile: $0) }
        .task(id: catalog.bundle) {
            guard let bundle = catalog.bundle else { serverVersions = [:]; return }
            var versions: [String: String] = [:]
            for server in ["jp", "intl", "cn"] {
                if let version = bundle.latestPlayableVersion(server: ProfileServer.companion.fromWire(value: server)) {
                    versions[server] = CatalogVersionFormatter.shared.badge(version: version)
                }
            }
            serverVersions = versions
        }
    }

    private func activate(_ profile: PersonalSnapshot.Profile) {
        guard !profile.active, !personal.isSwitchingProfile else { return }
        Task {
            do { try await personal.activateProfile(id: profile.id, catalog: catalog) }
            catch { personal.error = error.localizedDescription }
        }
    }

}
