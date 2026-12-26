import Shared
import SwiftUI

struct DanListView: View {
    private struct Selection: Hashable {
        let version: String
        let name: String
    }

    @Environment(CatalogStore.self) private var catalog
    @State private var selected: Selection?
    @State private var showsResources = false

    var body: some View {
        Group {
            if let data = catalog.bundle?.dan, !data.versions.isEmpty {
                List {
                    ForEach(data.versions, id: \.name) { version in
                        Section {
                            ForEach(version.classes, id: \.name) { group in
                                Button {
                                    selected = Selection(version: version.name, name: group.name)
                                } label: {
                                    HStack {
                                        VStack(alignment: .leading, spacing: 4) {
                                            Text(group.name).font(.headline).fontDesign(.rounded)
                                            Text(tr("{0} 个课程", group.courses.count))
                                                .font(.caption).foregroundStyle(.secondary)
                                        }
                                        Spacer()
                                        Image(systemName: "chevron.right")
                                            .font(.caption.bold()).foregroundStyle(.tertiary)
                                    }
                                    .padding(.vertical, 4).contentShape(.rect)
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("dan-\(version.name)-\(group.name)")
                            }
                        } header: {
                            Text(version.name).font(.subheadline.bold()).textCase(nil)
                        }
                        .listRowBackground(AppTheme.surface)
                    }
                }
                .scrollContentBackground(.hidden)
            } else {
                ContentUnavailableView {
                    Label(tr("段位数据不可用"), systemImage: "medal")
                } description: {
                    Text(tr("请更新静态数据以查看段位。"))
                } actions: {
                    Button(tr("静态数据")) { showsResources = true }.buttonStyle(.borderedProminent)
                }
            }
        }
        .background(AppTheme.page)
        .navigationTitle(HomeDestination.dan.title)
        .navigationDestination(item: $selected) { selection in
            DanDetailView(version: selection.version, className: selection.name)
        }
        .navigationDestination(isPresented: $showsResources) { StaticResourcesView(store: catalog) }
    }
}
