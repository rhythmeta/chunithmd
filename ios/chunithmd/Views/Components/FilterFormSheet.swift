import SwiftUI

struct FilterFormSheet<Content: View>: View {
    let title: String
    var resetLabel: String? = nil
    var canReset = true
    var reset: (() -> Void)? = nil
    @ViewBuilder let content: Content
    @Environment(\.dismiss) private var dismiss
    @State private var detent: PresentationDetent = .medium

    var body: some View {
        NavigationStack {
            Form {
                content
            }
            .formStyle(.grouped)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if let reset {
                    ToolbarItem(placement: .topBarLeading) {
                        Button(resetLabel ?? tr("重置"), systemImage: "arrow.counterclockwise", action: reset)
                            .labelStyle(.iconOnly)
                            .tint(.primary)
                            .disabled(!canReset)
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button(tr("完成"), systemImage: "checkmark") { dismiss() }
                        .labelStyle(.iconOnly)
                        .tint(.primary)
                }
            }
        }
        .presentationDetents([.medium, .large], selection: $detent)
        .presentationDragIndicator(.visible)
        .presentationContentInteraction(.scrolls)
    }
}
