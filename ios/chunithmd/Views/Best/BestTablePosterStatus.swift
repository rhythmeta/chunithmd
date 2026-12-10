import CoreGraphics
import Foundation

/// Badge tones of the exported poster (`DESIGN.md` §3.4 and §5.7).
///
/// CLEAR lamps and FULL COMBO marks are filled pills tinted with 9.4 % of their tone, while FULL
/// CHAIN — the least important mark in the row — stays outlined so the two gold marks never merge.
enum BestTablePosterStatus {
    /// CLEAR lamp: CATASTROPHY → FAILED. Unknown values are not drawn, like the prototype.
    static func clear(_ wire: String?) -> BestTablePosterDocument.Badge? {
        switch normalized(wire) {
        case "catastrophy": filled("CATASTROPHY", foreground: "a97cc4", background: "b48ccb")
        case "absolute": filled("ABSOLUTE", foreground: "7f9bc9", background: "87a3cf")
        case "brave": filled("BRAVE", foreground: "7fa87f", background: "87af87")
        case "hard": filled("HARD", foreground: "bd9455", background: "c39a63")
        case "clear": filled("CLEAR", foreground: "86b2c0", background: "8cb6c3")
        case "failed": filled("FAILED", foreground: "c98a86", background: "c9938f")
        default: nil
        }
    }

    /// FULL COMBO: AJC orange → AJ gold → FC green, the strength order players read.
    static func combo(_ wire: String?) -> BestTablePosterDocument.Badge? {
        switch normalized(wire) {
        case "alljusticecritical": filled("AJC", foreground: "c2682f", background: "ca763c")
        case "alljustice": filled("AJ", foreground: "b89b3c", background: "c0a44e")
        case "fullcombo": filled("FC", foreground: "6fa578", background: "7cab84")
        default: nil
        }
    }

    /// Outline colour of a FULL CHAIN pill; its label comes from the shared `FullChainType`.
    static func chainColor(_ wire: String?) -> CGColor? {
        switch normalized(wire) {
        case "fullchain3": BestTablePosterPalette.color("aa78cc")
        case "fullchain2": BestTablePosterPalette.color("b09155")
        case "fullchain": BestTablePosterPalette.color("93a3b6")
        default: nil
        }
    }

    private static func filled(
        _ label: String, foreground: String, background: String
    ) -> BestTablePosterDocument.Badge {
        BestTablePosterDocument.Badge(
            text: label,
            foreground: BestTablePosterPalette.color(foreground),
            background: BestTablePosterPalette.color(background, alpha: 0.094)
        )
    }

    private static func normalized(_ wire: String?) -> String {
        wire?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
    }
}
