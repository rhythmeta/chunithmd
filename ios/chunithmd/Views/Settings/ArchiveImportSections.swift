import SwiftUI
import UniformTypeIdentifiers

struct ArchiveImportSections: View {
    @Environment(CatalogStore.self) private var catalog
    @Environment(PersonalStore.self) private var personal
    let store: ArchiveImportStore
    @State private var choosingFile = false

    var body: some View {
        Section {
            Button(tr("选择 JSON 文件"), systemImage: "folder") { choosingFile = true }
                .disabled(store.state.busy)
                .accessibilityIdentifier("archive-choose-file")
                .fileImporter(isPresented: $choosingFile, allowedContentTypes: [.json],
                              allowsMultipleSelection: false) { outcome in
                    store.select(outcome)
                }
            if let file = store.file {
                Label(file.lastPathComponent, systemImage: "doc.text")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .textSelection(.enabled)
                    .accessibilityIdentifier("archive-file-name")
            }
        } header: {
            Text(tr("步骤 1 · 选择 JSON 文件")).textCase(nil)
        }
        Section {
            Button {
                store.start(personal: personal, catalog: catalog)
            } label: {
                Text(tr("导入成绩")).bold().frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .disabled(store.file == nil || store.state.busy || catalog.bundle == nil || personal.snapshot.activeProfile == nil)
            .accessibilityIdentifier("import-sync")
        } header: {
            Text(tr("步骤 2 · 导入")).textCase(nil)
        }
    }
}
