import SwiftUI
import UIKit

/// System share sheet for an exported poster.
///
/// `ShareLink` has no dismissal callback, and the export owns a temporary WebP file that should not
/// outlive the sheet. Hosting `UIActivityViewController` lets `BestTableView` clean the file in the
/// sheet's `onDismiss`, the same way maimaid's B50 export does.
struct BestTablePosterShareSheet: UIViewControllerRepresentable {
    let url: URL

    func makeUIViewController(context: Context) -> UIActivityViewController {
        // The `.webp` extension is enough for UIKit to type the item, so previews and "Save Image"
        // both work without a custom `UIActivityItemSource`.
        UIActivityViewController(activityItems: [url], applicationActivities: nil)
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
