import CoreGraphics

/// Colours of the exported poster, copied verbatim from `web-preview/b50/DESIGN.md` §5.
///
/// The poster is an export variant of the app palette: muted surfaces plus the softer difficulty
/// and status tones, so it may not reuse the on-screen colours (notably `playerRatingColors`).
struct BestTablePosterPalette {
    static let colorSpace = CGColorSpace(name: CGColorSpace.sRGB) ?? CGColorSpaceCreateDeviceRGB()

    let background: CGColor
    let header: CGColor
    /// Start of the radial header wash.
    let headerGlow: CGColor
    let card: CGColor
    let primary: CGColor
    let secondary: CGColor
    let subtle: CGColor
    let line: CGColor
    let accent: CGColor
    let wash: CGColor
    /// Shared section accent (green) used by the constant-table poster.
    let green: CGColor
    let jacketOverlay: CGColor
    let rankOnJacket: CGColor
    let rankOnJacketSoft: CGColor

    /// Rose = the current version ("new"), green = everything older.
    static let newAccent = color("cb907d")
    static let oldAccent = color("75a18e")

    /// Rank ramp ordered SSS+ → D, used by the jacket ribbon and the RANK distribution.
    static let rankOrder = ["SSS+", "SSS", "SS+", "SS", "S+", "S", "AAA", "AA", "A", "BBB", "BB", "B", "C", "D"]
    static let rankColors = [
        "c28a9e", "c3a164", "a08abb", "829fc0", "74a79d", "94a57b", "b39c83",
        "9d99ad", "879aa8", "a3978f", "99929e", "878592", "7d8087", "686c74",
    ].map { color($0) }

    /// Constant bands warm → cool, in the order of the 定数 distribution.
    static let constantBandColors = ["c08d7a", "c2a469", "9aa87e", "7fa1a3", "8a9bc0", "9d98ad"].map { color($0) }

    /// ULTIMA's signature: a black plate cut by crimson stripes (`DESIGN.md` §5.6).
    static let ultimaStops: [(location: CGFloat, color: CGColor)] = [
        (0, color("09090c")),
        (0.2, color("09090c")),
        (0.43, color("e32655")),
        (0.55, color("e32655")),
        (0.64, color("09090c")),
        (0.83, color("09090c")),
        (1, color("e32655")),
    ]

    init(dark: Bool) {
        background = Self.color(dark ? "111316" : "f6f6f6")
        header = Self.color(dark ? "181b20" : "f1f1f1")
        headerGlow = Self.color(dark ? "252b33" : "e8e8e8")
        card = Self.color(dark ? "1d2026" : "ffffff")
        primary = Self.color(dark ? "eef0f2" : "292929")
        secondary = Self.color(dark ? "9a9fa9" : "898989")
        subtle = Self.color(dark ? "5d646f" : "b6b6b6")
        line = Self.color(dark ? "2c3139" : "e0e0e0")
        accent = Self.color(dark ? "b0bbc6" : "777777")
        wash = Self.color(dark ? "242931" : "e9e9e9")
        green = Self.color(dark ? "91b39f" : "75a18e")
        jacketOverlay = dark ? Self.color("121214", alpha: 0.86) : Self.color("222222", alpha: 0.83)
        rankOnJacket = Self.color("f3ddb0")
        rankOnJacketSoft = Self.color("f3e8cf")
    }

    static func color(_ hex: String, alpha: CGFloat = 1) -> CGColor {
        let value = UInt32(hex, radix: 16) ?? 0
        let red = CGFloat((value >> 16) & 0xFF) / 255
        let green = CGFloat((value >> 8) & 0xFF) / 255
        let blue = CGFloat(value & 0xFF) / 255
        return CGColor(colorSpace: colorSpace, components: [red, green, blue, alpha])
            ?? CGColor(red: red, green: green, blue: blue, alpha: alpha)
    }

    static func rankColor(_ rank: String) -> CGColor? {
        rankOrder.firstIndex(of: rank).map { rankColors[$0] }
    }

    /// Muted difficulty tints; ULTIMA has no flat colour because it is always painted with stripes.
    static func difficultyColor(_ difficulty: BestTablePosterDifficulty) -> CGColor? {
        switch difficulty {
        case .basic: color("4eae79")
        case .advanced: color("e2a142")
        case .expert: color("e27782")
        case .master: color("9d7bcc")
        case .ultima: nil
        }
    }

    /// Player Rating material in the poster's muted palette (`DESIGN.md` §5.5).
    ///
    /// The tier breaks follow `PlayerRatingStyle.swift`: rainbow ≥16, platinum ≥15.25, gold ≥14.5,
    /// then one flat tone per 13.25 / 12 / 10 / 7 / 4 band.
    static func ratingGradient(_ rating: Double) -> [CGColor] {
        switch rating {
        case 16...:
            return ["d4808d", "c5a76b", "91af70", "71aaa0", "7f9db9", "ab8eae"].map { color($0) }
        case 15.25..<16:
            return ["9dafbb", "dfe7ec", "8e9daa"].map { color($0) }
        case 14.5..<15.25:
            return ["b7944c", "d2b478", "ae8b41"].map { color($0) }
        default:
            let tone = ratingTierColor(rating)
            return [tone, tone]
        }
    }

    private static func ratingTierColor(_ rating: Double) -> CGColor {
        switch rating {
        case 13.25...: color("a8adb2")
        case 12..<13.25: color("b08356")
        case 10..<12: color("a98ac4")
        case 7..<10: color("c2837f")
        case 4..<7: color("c69552")
        default: color("85a878")
        }
    }
}
