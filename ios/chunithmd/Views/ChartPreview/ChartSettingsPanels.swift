import SwiftUI
import Shared

/// The four collapsible settings cards shown below the chart preview timelines, in the same order
/// as Android's `PreviewSettingsPanels`: speed, display, audio, misc.
///
/// Every control builds a modified copy of `settings` and hands the whole value back through
/// `onChange`; the caller owns persistence (see `ChartPreviewSettingsStore`) and the live preview
/// picks the new value up on the next render. Each card keeps its own expanded state, so toggling
/// one does not disturb the other three.
struct ChartSettingsPanels: View {
    let settings: ChartPreviewSettings
    let onChange: (ChartPreviewSettings) -> Void

    var body: some View {
        VStack(spacing: 12) {
            ChartSpeedPanel(settings: settings, onChange: onChange)
            ChartDisplayPanel(settings: settings, onChange: onChange)
            ChartAudioPanel(settings: settings, onChange: onChange)
            ChartMiscPanel(settings: settings, onChange: onChange)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Speed controls: 流速 (chart speed row), 播放速度 (playback rate), 节奏解析速度 (rhythm-analysis
/// speed) and the 保持谱面流速 switch.
///
/// Matching Android, the sliders are continuous and only commit when the drag ends: the chart-speed
/// row rounds to the nearest row, playback speed to 0.05 (and sticks to exactly 1x within ±0.04),
/// rhythm speed to 0.01.
struct ChartSpeedPanel: View {
    let settings: ChartPreviewSettings
    let onChange: (ChartPreviewSettings) -> Void

    @State private var isExpanded = false

    private var binder: ChartSettingsBinder {
        ChartSettingsBinder(settings: settings, onChange: onChange)
    }

    var body: some View {
        ChartSettingsCard(title: tr("速度"), systemImage: "speedometer", isExpanded: $isExpanded) {
            ChartSettingsSlider(
                title: tr("流速"),
                value: Double(settings.speedRow),
                range: 0...Double(ChartMotion.companion.LAST_ROW),
                format: { ChartPreviewSettings.speedLabel(Int($0.rounded())) },
                commit: { $0.rounded() }
            ) { newValue in
                binder.mutate { $0.speedRow = Int(newValue) }
            }

            ChartSettingsSlider(
                title: tr("播放速度"),
                value: Double(settings.rate),
                range: 0.1...2,
                format: { ChartSettingsNumberFormat.multiplier(ChartSettingsNumberFormat.playbackRate($0)) },
                snapPoints: [1],
                commit: { ChartSettingsNumberFormat.playbackRate($0) }
            ) { newValue in
                binder.mutate { $0.rate = Float(newValue) }
            }

            ChartSettingsSlider(
                title: tr("节奏解析速度"),
                value: Double(settings.rhythmSpeed),
                range: 0.5...2,
                format: { ChartSettingsNumberFormat.multiplier($0) },
                commit: { ChartSettingsNumberFormat.rounded($0, digits: 2) }
            ) { newValue in
                binder.mutate { $0.rhythmSpeed = Float(newValue) }
            }

            Toggle(tr("保持谱面流速"), isOn: binder.binding(\.keepSpeed))
        }
    }
}

/// Display controls: mirror / judgment / hit-effect switches, the two chip rows (judgment position
/// and lane dividers) and the wall-position slider.
///
/// Chip values are the raw `ChartPreviewSettings` indices: 判定显示位置 maps 下=0, 中=1, 上=2, 天=3;
/// 轨道分割线 maps 关闭=0, 2=1, 4=2, 8=3, 16=4, matching the Android panel.
struct ChartDisplayPanel: View {
    let settings: ChartPreviewSettings
    let onChange: (ChartPreviewSettings) -> Void

    @State private var isExpanded = false

    private var binder: ChartSettingsBinder {
        ChartSettingsBinder(settings: settings, onChange: onChange)
    }

    var body: some View {
        ChartSettingsCard(title: tr("显示"), systemImage: "square.grid.2x2", isExpanded: $isExpanded) {
            Toggle(tr("谱面镜像"), isOn: binder.binding(\.mirror))
            Toggle(tr("判定显示"), isOn: binder.binding(\.showJudge))
            Toggle(tr("打击特效显示"), isOn: binder.binding(\.showHitEffects))

            ChartSettingsChipRow(
                title: tr("判定显示位置"),
                selection: binder.binding(\.judgePosition),
                options: [
                    (label: tr("下"), value: 0),
                    (label: tr("中"), value: 1),
                    (label: tr("上"), value: 2),
                    (label: tr("天"), value: 3)
                ]
            )

            ChartSettingsChipRow(
                title: tr("轨道分割线"),
                selection: binder.binding(\.divider),
                options: [
                    (label: tr("关闭"), value: 0),
                    (label: "2", value: 1),
                    (label: "4", value: 2),
                    (label: "8", value: 3),
                    (label: "16", value: 4)
                ]
            )

            ChartSettingsSlider(
                title: tr("挡板位置"),
                value: Double(settings.wall),
                range: 1...17,
                format: { String(Int($0.rounded())) },
                commit: { $0.rounded() }
            ) { newValue in
                binder.mutate { $0.wall = Int(newValue) }
            }
        }
    }
}

/// Audio controls: music and hit-sound volumes, both `0…1` with a whole-percent label and a commit
/// rounding to 0.01.
struct ChartAudioPanel: View {
    let settings: ChartPreviewSettings
    let onChange: (ChartPreviewSettings) -> Void

    @State private var isExpanded = false

    private var binder: ChartSettingsBinder {
        ChartSettingsBinder(settings: settings, onChange: onChange)
    }

    var body: some View {
        ChartSettingsCard(title: tr("音频"), systemImage: "speaker.wave.2", isExpanded: $isExpanded) {
            ChartSettingsSlider(
                title: tr("音乐音量"),
                value: Double(settings.music),
                range: 0...1,
                format: { ChartSettingsNumberFormat.percent($0) },
                commit: { ChartSettingsNumberFormat.rounded($0, digits: 2) }
            ) { newValue in
                binder.mutate { $0.music = Float(newValue) }
            }

            ChartSettingsSlider(
                title: tr("音效音量"),
                value: Double(settings.effects),
                range: 0...1,
                format: { ChartSettingsNumberFormat.percent($0) },
                commit: { ChartSettingsNumberFormat.rounded($0, digits: 2) }
            ) { newValue in
                binder.mutate { $0.effects = Float(newValue) }
            }
        }
    }
}

/// Misc controls: the fullscreen gesture toggle.
struct ChartMiscPanel: View {
    let settings: ChartPreviewSettings
    let onChange: (ChartPreviewSettings) -> Void

    @State private var isExpanded = false

    private var binder: ChartSettingsBinder {
        ChartSettingsBinder(settings: settings, onChange: onChange)
    }

    var body: some View {
        ChartSettingsCard(title: tr("杂项"), systemImage: "slider.horizontal.3", isExpanded: $isExpanded) {
            Toggle(tr("禁用全屏模式手势操作"), isOn: binder.binding(\.disableFullscreenGestures))
        }
    }
}
