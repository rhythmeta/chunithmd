import CoreGraphics
import Shared

/// Poster-only colours for the constant table: the shared muted surfaces plus the difficulty,
/// combo and chain tones used by the distribution bars and card badges.
enum ConstantTablePosterStyle {
    static let comboColors: [String: CGColor] = [
        "AJC": BestTablePosterPalette.color("c2682f"),
        "AJ": BestTablePosterPalette.color("b89b3c"),
        "FC": BestTablePosterPalette.color("6fa578"),
    ]

    /// Flat difficulty tints for the distribution bar; the cover badge uses the brighter ink.
    static let difficultyColors: [String: CGColor] = [
        "BASIC": BestTablePosterPalette.color("4eae79"),
        "ADVANCED": BestTablePosterPalette.color("e2a142"),
        "EXPERT": BestTablePosterPalette.color("e27782"),
        "MASTER": BestTablePosterPalette.color("9d7bcc"),
        "ULTIMA": BestTablePosterPalette.color("bd4b62"),
    ]

    static let difficultyInk: [String: CGColor] = [
        "BASIC": BestTablePosterPalette.color("9fdcb1"),
        "ADVANCED": BestTablePosterPalette.color("f2c879"),
        "EXPERT": BestTablePosterPalette.color("f4a3ab"),
        "MASTER": BestTablePosterPalette.color("c9adea"),
        "ULTIMA": BestTablePosterPalette.color("f08c9d"),
    ]

    static let starColors: [String: CGColor] = [
        "★1": BestTablePosterPalette.color("7fa1a3"),
        "★2": BestTablePosterPalette.color("9aa87e"),
        "★3": BestTablePosterPalette.color("c2a469"),
        "★4": BestTablePosterPalette.color("c08d7a"),
        "★5": BestTablePosterPalette.color("b06a8f"),
    ]

    /// WORLD'S END spectrum used by the header dot and section accent bars.
    static let weAccentColors: [CGColor] = [
        BestTablePosterPalette.color("65b94a"),
        BestTablePosterPalette.color("e6bd31"),
        BestTablePosterPalette.color("e34a47"),
        BestTablePosterPalette.color("9a50c9"),
        BestTablePosterPalette.color("5d5d66"),
        BestTablePosterPalette.color("4aa8c2"),
    ]

    static let weMarkerInk = BestTablePosterPalette.color("e6a3c2")

    static func starColor(_ label: String) -> CGColor? {
        starColors[label]
    }

    static let difficultyShort: [String: String] = [
        "BASIC": "BSC",
        "ADVANCED": "ADV",
        "EXPERT": "EXP",
        "MASTER": "MAS",
        "ULTIMA": "ULT",
    ]

    /// Rank ramp shared with the Best 50 poster (SSS+ → D).
    static func rankColor(_ label: String) -> CGColor? {
        guard let index = BestTablePosterPalette.rankOrder.firstIndex(of: label) else { return nil }
        return BestTablePosterPalette.rankColors[index]
    }

    static func comboColor(_ label: String) -> CGColor {
        comboColors[label] ?? BestTablePosterPalette.color("6fa578")
    }

    /// Muted distribution tone (the card badge uses the brighter gold below).
    static func chainBucketColor(_ label: String) -> CGColor {
        switch label {
        case FullChainType.fullchain3.displayName: BestTablePosterPalette.color("aa78cc")
        case FullChainType.fullchain2.displayName: BestTablePosterPalette.color("b09155")
        default: BestTablePosterPalette.color("93a3b6")
        }
    }

    /// `entry.fullChain` stores the canonical display name; compare it against the enum instead
    /// of hard-coding the localized label so the Swift source stays language-free.
    static func chainColor(_ label: String, dark: Bool) -> CGColor {
        switch label {
        case FullChainType.fullchain3.displayName: BestTablePosterPalette.color(dark ? "c99cf2" : "ad78d4")
        case FullChainType.fullchain2.displayName: BestTablePosterPalette.color(dark ? "e8a957" : "c6802e")
        default: BestTablePosterPalette.color("879fbd")
        }
    }

    static func difficultyColor(_ label: String) -> CGColor? {
        difficultyColors[label]
    }

    static func difficultyInk(_ label: String) -> CGColor? {
        difficultyInk[label]
    }

    static func shortDifficulty(_ label: String) -> String {
        difficultyShort[label] ?? String(label.prefix(3))
    }
}
