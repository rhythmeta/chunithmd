import SwiftUI
import Shared

/// Straight-alpha sRGB colour components for timeline colours that need channel-level work.
///
/// The BPM-change flash blends per channel exactly like the Android `BpmChangeFlash`, and the
/// rhythm lane picks dark or light divisor numerals from the dot's luminance. Both need the raw
/// components of a colour rather than an opaque SwiftUI value.
nonisolated struct ChartRGBAColor: Equatable, Sendable {
    var red: Double
    var green: Double
    var blue: Double
    var alpha: Double

    init(red: Double, green: Double, blue: Double, alpha: Double = 1) {
        self.red = red
        self.green = green
        self.blue = blue
        self.alpha = alpha
    }

    /// Builds a colour from a packed `0xRRGGBB` literal, the format of the Android `NoteColors`.
    init(rgb: UInt32, alpha: Double = 1) {
        self.init(
            red: Double((rgb >> 16) & 0xFF) / 255.0,
            green: Double((rgb >> 8) & 0xFF) / 255.0,
            blue: Double(rgb & 0xFF) / 255.0,
            alpha: alpha
        )
    }

    /// Resolves a SwiftUI colour in a deterministic environment so dynamic colours can take part
    /// in channel maths. Defaults to the light appearance; callers that know the appearance pass
    /// it explicitly.
    init(_ color: Color, scheme: ColorScheme = .light) {
        var environment = EnvironmentValues()
        environment.colorScheme = scheme
        let resolved = color.resolve(in: environment)
        self.init(
            red: Double(resolved.red),
            green: Double(resolved.green),
            blue: Double(resolved.blue),
            alpha: Double(resolved.opacity)
        )
    }

    /// SwiftUI colour for fills, strokes and text.
    var color: Color {
        Color(.sRGB, red: red, green: green, blue: blue, opacity: alpha)
    }

    /// Perceived brightness, the Android contrast formula `0.299 R + 0.587 G + 0.114 B`.
    var luminance: Double {
        0.299 * red + 0.587 * green + 0.114 * blue
    }

    /// Dark numerals on light fills, white on dark ones, so every note colour stays readable.
    /// Port of the Kotlin `contrastOn`.
    var contrastingTextColor: Color {
        luminance > 0.5 ? Color.black.opacity(0.85) : Color.white
    }

    func withAlpha(_ alpha: Double) -> ChartRGBAColor {
        var copy = self
        copy.alpha = alpha
        return copy
    }
}

/// Colours shared by the density bars, the legend, the rhythm lane and the BPM readout.
///
/// Note colours are the literal values from the Android `NoteColors`: tap `#FF3030`, hold
/// `#FF8800`, slide `#2563EB`, air `#31D62B`, flick `#00C8E8`. They stay fixed in both
/// appearances so the timeline is keyed the same way as the stage; chrome and text adapt instead.
nonisolated enum ChartTimelineColors {
    // MARK: Note fills

    static let tapRGB = ChartRGBAColor(rgb: 0xFF3030)
    static let holdRGB = ChartRGBAColor(rgb: 0xFF8800)
    static let slideRGB = ChartRGBAColor(rgb: 0x2563EB)
    static let airRGB = ChartRGBAColor(rgb: 0x31D62B)
    static let flickRGB = ChartRGBAColor(rgb: 0x00C8E8)
    /// Yellow ring that marks a chord (双押) on the rhythm lane.
    static let chordRingRGB = ChartRGBAColor(rgb: 0xFFD400)

    static var tap: Color { tapRGB.color }
    static var hold: Color { holdRGB.color }
    static var slide: Color { slideRGB.color }
    static var air: Color { airRGB.color }
    static var flick: Color { flickRGB.color }
    static var chordRing: Color { chordRingRGB.color }

    /// Stack order of the density bars, bottom-up: tap, hold, slide, air, flick.
    static let densityStack: [ChartRGBAColor] = [tapRGB, holdRGB, slideRGB, airRGB, flickRGB]

    // MARK: Chrome

    /// Playhead, current-time badge and rhythm anchor: the system accent blue for each appearance
    /// (`#007AFF` light, `#0A84FF` dark), so the white badge text stays legible in both modes.
    static func primary(for scheme: ColorScheme) -> Color {
        scheme == .dark
            ? Color(.sRGB, red: 10.0 / 255.0, green: 132.0 / 255.0, blue: 1.0, opacity: 1)
            : Color(.sRGB, red: 0.0, green: 122.0 / 255.0, blue: 1.0, opacity: 1)
    }

    /// Text drawn on top of `primary` (the current-time badge).
    static var onPrimary: Color { Color.white }

    /// Base colour of the BPM readout and other primary text as concrete components, so the BPM
    /// flash can blend into it (Android `onSurface`: black on light, white on dark).
    static func activeRGB(for scheme: ColorScheme) -> ChartRGBAColor {
        scheme == .dark
            ? ChartRGBAColor(red: 1, green: 1, blue: 1)
            : ChartRGBAColor(red: 0, green: 0, blue: 0)
    }

    static func active(for scheme: ColorScheme) -> Color {
        activeRGB(for: scheme).color
    }

    /// Muted captions and density time labels (Android `onSurfaceVariantSummary`). Fullscreen
    /// timelines sit on the dark stage and always use white.
    static func muted(for scheme: ColorScheme, onDarkBackground: Bool = false) -> Color {
        if onDarkBackground { return Color.white }
        return scheme == .dark
            ? Color(.sRGB, red: 235.0 / 255.0, green: 235.0 / 255.0, blue: 245.0 / 255.0, opacity: 0.6)
            : Color(.sRGB, red: 60.0 / 255.0, green: 60.0 / 255.0, blue: 67.0 / 255.0, opacity: 0.6)
    }

    /// 30 s density grid lines: white 28% over the fullscreen dark backdrop, otherwise the
    /// theme's hairline at 12%.
    static func densityGrid(for scheme: ColorScheme, onDarkBackground: Bool) -> Color {
        if onDarkBackground { return Color.white.opacity(0.28) }
        return scheme == .dark ? Color.white.opacity(0.12) : Color.black.opacity(0.12)
    }

    /// Measure ticks behind the rhythm lane (Android `onSurface` at 10%).
    static func measureTick(for scheme: ColorScheme) -> Color {
        active(for: scheme).opacity(0.10)
    }

    // MARK: Note-kind lookup

    /// Raw RGB of a rhythm step family, coloured like the density legend.
    static func rgba(for kind: RhythmStepKind) -> ChartRGBAColor {
        if kind === RhythmStepKind.tap { return tapRGB }
        if kind === RhythmStepKind.hold { return holdRGB }
        if kind === RhythmStepKind.slide { return slideRGB }
        if kind === RhythmStepKind.air { return airRGB }
        return flickRGB
    }

    /// Fill colour of a rhythm step family.
    static func color(for kind: RhythmStepKind) -> Color {
        rgba(for: kind).color
    }

    /// Rhythm duration lines are coloured by the note family their lane belongs to.
    static func color(for lane: RhythmLane) -> Color {
        color(for: lane.kind)
    }

    /// Numeral colour inside a rhythm step dot.
    static func divisorColor(for kind: RhythmStepKind) -> Color {
        rgba(for: kind).contrastingTextColor
    }
}
