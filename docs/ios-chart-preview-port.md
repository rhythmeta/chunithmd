# iOS 谱面预览移植

目标：参考 maimaid iOS 端谱面预览的页面与交互设计，把 chunithmd Android 端现有谱面预览功能移植到
SwiftUI。共享业务逻辑继续使用 `android/shared` 的 KMP `chart` 包；iOS 只新增渲染、音频与界面。

参考实现：

- Android：`android/app/src/main/java/org/rhythmeta/chunithmd/ui/chart/**`（渲染、音频、页面）
  以及 `android/shared/src/commonMain/kotlin/org/rhythmeta/chunithmd/shared/chart/**`（解析、分析、repository、settings）。
- maimaid iOS：`../maimaid/ios/maimaid/Chart/{Core,Render,Audio}`、
  `../maimaid/ios/maimaid/Views/Song/ChartPreview/**`（页面结构、播放控制、设置面板、全屏、手势）。
- 资产已从 `android/app/src/main/assets/chart/` 复制到 `ios/chunithmd/Resources/chart/`。
  Xcode 同步文件夹会把它们**扁平**复制进 app bundle 根目录：`play.cha`、`hit.cha`、`1001.jpg`、
  `2.flac` … `17.flac`。使用 `Bundle.main.url(forResource: "play", withExtension: "cha")` 这类查找。

## 共享层 Swift 名称

- `PreviewChart`（`chart: PreviewChart`，KMP `PreviewChart`）：`notes`、`judgments`、`durationMs`、
  `title`、`artist`、`level`、`difficulty`、`bars`、`comboAt(ms:)`、`scoreAt(combo:)`、`analysis(duration:)`、
  `motion()`。
- `ChartNote.kind` 是单例 `NoteKind`：`NoteKind.tap` 等；用 `===` 比较。
- `ChartAnalysis`：`density`、`steps`、`lines`、`measureTicks`、`bpmAt(timeMs:)`、`jump(position:previous:)`。
- `PreviewOption`：`id`、`level`、`label`、`chartPath`、`audioPath`、`title`、`artist`、`rating`。
- `ChartPreviewRepository.shared.options(song:type:)`、`load(option:)` 均 import 为 `async throws`。
  这些共享暂停函数已标注 `@Throws(Exception::class)`（没有标注时 Kotlin/Native 只转换
  `CancellationException`，其余异常会在 Swift 侧变成致命错误）。`optionsOrNull(song:type:)`
  在「该曲没有此类谱面」时返回 `nil`，网络等其它错误仍会抛出；Swift 用它区分
  「没有可预览的谱面」与加载失败。音频缓存目录由调用方给出（Application Support 下自建
  `chart-audio`）。
- `PreviewSettings` 的 Swift 值类型包装为 `ChartPreviewSettings`（本目录 `ChartPreviewSettings.swift`），
  持久化使用 `ChartPreviewSettingsStore.shared`（UserDefaults key `chart.preview.settings`）。

## 新文件布局

```
ios/chunithmd/Chart/Core/
  ChartPreviewSettings.swift   (lead，已有)
  ChartCamera.swift            (lead，已有)
  ChartEffectPlan.swift        (lead，已有)
  ChartArt.swift               (renderer)
  ChartHitArt.swift            (renderer)
ios/chunithmd/Chart/Render/
  ChartMetalRenderer.swift     (renderer)
  ChartMeshes.swift            (renderer)
  ChartEffectsRenderer.swift   (renderer)
  ChartHudRenderer.swift       (renderer)
  ChartStageView.swift         (renderer，公开给 UI)
ios/chunithmd/Chart/Audio/
  ChartSfxSampleBank.swift, ChartMixEvent.swift, ChartMixer.swift,
  ChartVoicePool.swift, ChartAudioClock.swift, ChartAudioEngine.swift, ChartPlaybackController.swift,
  ChartTrackCache.swift, ChartPcmTrack.swift            (audio)
ios/chunithmd/Views/ChartPreview/
  ChartPreviewView.swift, ChartPreviewViewModel.swift, ChartPreviewDifficultySelector.swift,
  ChartPreviewTransport.swift, ChartPreviewStageOverlays.swift, ChartStageGestures.swift,
  ChartFullscreenView.swift                             (ui)
  ChartDensityTimeline.swift, ChartRhythmTimeline.swift, ChartDensityLegend.swift,
  ChartSettingsPanels.swift, ChartSettingsComponents.swift, ChartBpmFlash.swift,
  ChartTimelineColors.swift                             (timelines)
```

## 跨模块接口（固定）

### renderer 提供

```swift
nonisolated final class ChartArt {
    static func load(jacketData: Data?) throws -> ChartArt
}

struct ChartStageView: View {
    let chart: PreviewChart
    let art: ChartArt
    let settings: ChartPreviewSettings
    let controller: ChartPlaybackController
    let playerName: String
    let playerRating: Double
}
```

- `ChartStageView` 自身铺满 16:9 容器（`aspectRatio(16/9)` 由调用方设置），内部用 Metal 绘制舞台、
  轨道、音符、判定特效与 HUD；`controller.currentPositionMs()` 提供显示时间，`controller.isPlaying`
  决定 `TimelineView` 暂停。
- 用 `ChartPreviewSettings.speedScale(actualRate:)`（或 `ChartPreviewSettingsStore`）算流速缩放：
  `scale = settings.speedScale(actualRate: settings.rate * (boost ? 1.5 : 1))`。
- 播放长按加速为 1.5×（`ChartPreviewTiming.boostSpeed` 可在 UI 文件中定义或直接用 1.5）。

### audio 提供

```swift
@MainActor @Observable final class ChartAudioEngine {
    private(set) var state: ChartAudioStateKind   // idle / preparing / ready / failed
    var isReady: Bool { get }
    var chartPositionMs: Double { get }            // 音频时钟外推
    var downloadProgress: ChartDownloadProgress? { get }
    func prepare(audioPath: String, chart: PreviewChart, durationMs: Double) async -> Bool
    func configure(chart: PreviewChart)
    func play(); func pause(); func seek(toChartTimeMs: Double, playAfterSeek: Bool)
    func setPlaybackSpeed(_ speed: Float)
    func setMusicVolume(_ value: Float); func setSfxVolume(_ value: Float)
    func setSfxEnabled(_ enabled: Bool); func stopSfx(); func release()
}

@MainActor @Observable final class ChartPlaybackController {
    let durationMs: Double
    private(set) var positionMs: Double
    private(set) var isPlaying: Bool
    private(set) var isScrubbing: Bool
    var playbackSpeed: Double
    var speedBoost: Double
    init(durationMs: Double, engine: ChartAudioEngine)
    func currentPositionMs() -> Double
    func stop(); func play(); func pause(); func toggle(); func rewind()
    func beginScrub(); func scrub(to: Double); func endScrub(); func seek(to: Double)
    func applyPlaybackSpeed(settingsSpeed: Double, boost: Double)
    func handleBackground()
}
```

音频源：宿主 macOS 27.4 的 AVFoundation 可以读取 Ogg Vorbis（`AVAudioFile` 直接打开 `.ogg`）；iOS 27 模拟器运行时没有 Vorbis 解码器，因此内置 `stb_vorbis` 回退（真机路径未验证）。
第一次准备时可以下载完整 `.ogg` 到 Application Support/`chart-audio/<id>.ogg`（最多 5 首 LRU），
再解码；下载中通过 `ChartPreviewRepository.shared.streamAudio`（或 `audioFile`）写缓存，并发布
`downloadProgress`。SFX 使用 bundle 中的 FLAC（`AVAudioFile` 解码为 48 kHz 立体声 PCM）。
两端使用共享的 `ChartSound` 和 `ChartSoundKind`。Swift 在渲染回调外将事件复制为 `ChartMixEvent`。

### timelines 提供

```swift
struct ChartDensityTimeline: View { let data: ChartDensityData; let positionMs: Double
    let onScrubStart: (Double) -> Void; let onScrub: (Double) -> Void; let onScrubEnd: () -> Void
    let enabled: Bool; let onDarkBackground: Bool }
struct ChartRhythmTimeline: View { let data: ChartAnalysis; let positionMs: Double
    let speedScale: Double; let isPlaying: Bool }
struct ChartDensityLegend: View {}
struct ChartSettingsPanels: View { let settings: ChartPreviewSettings
    let onChange: (ChartPreviewSettings) -> Void }   // 速度/显示/音频/杂项四张卡
```

## 界面行为（对齐 Android 现有功能 + maimaid iOS 布局）

- 入口：歌曲详情右上角「谱面预览」按钮（toolbar，`eye` 图标），全屏 cover 打开 `ChartPreviewView`。
- 加载期间只显示进度环；无谱面/加载失败显示失败页 + 重试；只有谱面解析完成才显示难度切换器、
  舞台、播放控制、密度时间线、节奏解析和设置。
- 难度切换器：横向标签（`PreviewOption.label`；标准难度取前三个大写字母，WE 显示原标签）。
  切换难度重新下载/解析该谱面，重置播放；同一音乐复用缓存。
- 舞台：16:9、圆角、黑色背景；底部右侧全屏按钮；左下角下载百分比与速度；右上角金色 `1.5X`；
  加载时转圈 + 「正在加载谱面…/正在加载音乐…」；暂停时中央播放按钮。
- 播放控制：上一小节 / 播放暂停 / 下一小节 / 打击音效静音。
- 舞台手势：点按（全屏时显示进度条 2.5 秒后淡出）、双击播放暂停、长按 1.5× 加速、
  横向拖动按舞台宽度快进/快退（松手恢复之前播放状态）。设置「禁用全屏模式手势操作」只影响全屏。
- 密度时间线可拖动/点按定位（非全屏也可），显示 30s 网格、时间标签、堆叠颜色条和当前时间徽标。
- 节奏解析：2 秒前瞻窗口、播放头左侧 BPM、当前小节/音符、虚线松手区、BPM 变化闪烁。
- 设置四张卡：速度（流速、播放速度、节奏解析速度、保持谱面流速）、显示（镜像、判定显示、
  打击特效显示、判定位置、轨道分割线、挡板位置）、音频（音乐/音效音量）、杂项（禁用全屏手势）。
- 全屏：隐藏系统栏/导航栏，传感器横屏；16:9 舞台按限制边居中（左右或上下留黑），退出恢复方向与系统栏。
  maimaid iOS 的旋转布局也可参考；需保证竖持/横持都可用，全屏手势可禁用。
- 本地化：所有文案使用现有 `tr("...")` key（Android chart 的 key 已在 catalog 中）。
- 颜色：TAP `#FF3030`、HOLD `#FF8800`、SLIDE `#2563EB`、AIR `#31D62B`、FLICK `#00C8E8`。
- 页面打开时禁用系统自动锁屏（`UIApplication.shared.isIdleTimerDisabled`），离开时恢复；后台/离开时暂停。

## 构建 / 类型检查

```sh
cd /Users/shiko/Projects/chunithmd
xcodebuild -project ios/chunithmd.xcodeproj -scheme chunithmd -configuration Debug \
  -destination 'platform=iOS Simulator,name=iPhone 17 Pro Max' \
  -derivedDataPath /tmp/chunithmd-<agent> build CODE_SIGNING_ALLOWED=NO
```

Swift 6 + `SWIFT_DEFAULT_ACTOR_ISOLATION = MainActor`。后台/音频线程类型要显式 `nonisolated`
（`Sendable` / `@unchecked Sendable`），参考 maimaid iOS 的写法。禁止新增第三方依赖。


## 实现说明与取舍

- **共享层边界**：`C2s` 解析、节拍时间线、`ChartMotion`、密度/节奏分析、mapping 索引、谱面与音频下载及 `PreviewSettings` schema 全部留在 KMP `shared/chart`；iOS 只实现平台渲染、音频输出与 SwiftUI 界面。为了让 Swift 能安全接收共享层错误，`ChartPreviewRepository.options/load/audioFile/streamAudio` 标注了 `@Throws(Exception::class)`，并新增 `optionsOrNull(song:type:)` 区分「没有此类谱面」与网络/解析失败。Android 端行为不变。
- **资产**：`play.cha`、`hit.cha`、`1001.jpg` 和 16 个 `sfx/*.flac` 从 Android assets 原样复制到 `ios/chunithmd/Resources/chart/`。Xcode 的同步文件夹把它们扁平放入 app bundle 根目录，iOS 资源加载按根目录查找。`ChartArt` 用 zlib 解 gzip，`ChartHitArt` 用 ImageIO 解码 4096 贴图；`stb_vorbis.c` 为公有领域（public domain）单文件解码器，仅作为 Vorbis 回退。
- **渲染**：`ChartMetalRenderer` + `ChartMeshes` + `ChartEffectsRenderer` 是 Android `ChartRenderer/ChartMeshes/ChartEffects` 的逐公式 Swift/Metal 移植（层排序、`hideAt`、挡板深度、AIR HOLD 条纹、slide 切片、mines 时钟、EX 帘幕分组与冷却等）。`ChartHudRenderer` 用 SwiftUI Canvas 重画 Android HUD（数字布局、WE 渐变标签、姓名与 Rating 渐变、封面/曲名/艺术家）。Metal 使用运行期编译的 MSL、straight-alpha CHA 贴图与 premultiplied HIT 贴图两套混合约定；EX 平面通过 `clip.w` 做透视修正。
- **音频**由 `AVAudioEngine` 的单个 48 kHz `AVAudioSourceNode` 输出。共享层计算分组上限、通道停止和 combo 延迟。原生 `ChartMixer/ChartVoicePool` 处理音乐变速、音效循环、分数采样插值、释放包络和满幅硬削波。谱面时钟由渲染回调时间戳驱动。SFX 首次打开时用 `AVAudioFile` 把 bundle 的 FLAC 解码为 48 kHz 立体声 PCM 缓存（`Application Support/chart-sfx`，清单校验、暂存目录、损坏重建，与 Android 一致）。
- **音频文件差异**：Android 边下载边 Vorbis 解码；iOS 先通过共享 `ChartPreviewRepository.streamAudio` 完整下载 `.ogg` 到 `Application Support/chart-audio/<id>.ogg`（最多 5 首 LRU），再解码。下载期间显示百分比与速度，解码期间显示「正在加载音乐…」。宿主 macOS 27.4 的 AVFoundation 能直接读 Ogg Vorbis；iOS 27 模拟器运行时没有 Vorbis，会自动回退到随包的 `stb_vorbis` 全文件解码（两种解码器输出相差最多 128 个 priming 帧 ≈ 2.7 ms，时钟均按解码后的真实帧数计算）。设备上的原生 Vorbis 路径未在真机验证；模拟器路径已由 UI 测试实测可播放。
- **全屏**：沿用 maimaid iOS 的「页面内旋转播放器」而不是 Android 的 sensor-landscape 对话框：竖持时把 16:9 舞台旋转 90° 铺满，横持时正向铺满；隐藏状态栏、导航栏和 home indicator，退出即恢复，音频与页面状态不中断。
- **难度入口**：iOS 歌曲详情没有 Android 的类型切换 tab，因此预览页一次列出该曲所有类型（STD / WE）的可预览谱面，用带类型前缀的标签区分；初始选中最后一个（最难）选项。Android 从歌曲详情当前选中的类型进入。Android 的「保持谱面流速」「节奏解析速度」「禁用全屏手势」等设置都保留。
- **未做像素级对照**：Android 有整帧/LXNS 参考测试；iOS 目前只有离屏 Metal 夹具和模拟器端到端截图，没有与 Android 或参考引擎逐像素比较。SwiftUI/字体（SF Pro vs Roboto）、Metal 采样等仍可能造成细微差别；AIR HOLD 原始 mip、LOD bias 和 alpha test 已按 CHA5 材质记录接入 Metal。HUD 的 `NEW COMER`、`JUSTICE CRITICAL` 文字沿用参考游戏术语。

## 验证记录

- `xcodebuild -project ios/chunithmd.xcodeproj -scheme chunithmd -destination 'platform=iOS Simulator,name=iPhone 17 Pro Max' build`（模拟器签名）：**BUILD SUCCEEDED**；`CODE_SIGNING_ALLOWED=NO` 也能编译通过（但未签名 app 的 Keychain 读取会失败，运行 UI 测试请用默认签名）。
- `xcodebuild test ... -only-testing:chunithmdUITests/ChartPreviewUITests/testOpenChartPreviewFromSongDetail`：**TEST SUCCEEDED**（约 57 秒）。覆盖歌曲详情入口 → 等待 mapping/谱面/资产/音乐 → 自动播放到 0:06（连击/分数/HUD/打击特效随时间推进）→ 暂停（冻结帧仍正常绘制）→ 继续 → 全屏（舞台、HUD、点按显示密度时间线）→ 退出全屏 → 返回歌曲详情。附件截图包含暂停帧、全屏与退出后的界面。
- `python3 scripts/generate-localization.py --check`、`python3 scripts/ios-localization.py`：通过。
- `cd android && ./gradlew :shared:testAndroidHostTest`：通过（共享层 `@Throws`/`optionsOrNull` 改动未影响 Android）。
- 子代理的独立夹具：CHA4 解析出 151 张贴图 / 329 个模型 / 12 条 band；HIT3 解析出 35 张贴图 / 41 个非空 clip；离屏 Metal 夹具在 960×540 与 1920×1080 下渲染 projection/timing 测试谱（含镜像、挡板、各判定位置、禁特效、各类音符/特效）无 GPU 错误；音频 116 条断言通过（混音、包络、循环、LRU、SFX 缓存、Ogg 解码、时钟/变速/seek）；时间线 149 条数值断言通过。CHA5 的 AIR HOLD mip/LOD bias/alpha test 变更后重新构建模拟器目标并运行 `ChartPreviewUITests.testOpenChartPreviewFromSongDetail` 通过。
- 真机未验证的事项：AVAudioFile 的原生 Ogg Vorbis 路径、真实设备 GPU/Metal 性能、传感器横屏下的全屏布局（当前全屏按截图竖屏旋转验证，横持逻辑与 maimaid 相同）。
