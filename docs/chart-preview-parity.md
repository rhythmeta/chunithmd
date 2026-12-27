# Android 谱面预览对照测试

参考版本为 [LXNS chunithm-chart-engine c51d089](https://github.com/Lxns-Network/maimai-prober-frontend/tree/c51d089593d211e877a6deaa283f2fc13ae2f739/packages/chunithm-chart-engine)。测试谱位于 `android/app/src/test/resources/chart/projection.c2s`，由本项目构造。Android 使用 Kotlin 实现渲染，资源从用户提供的 CHUNPACK 包离线转换。

## 运行时数据源

应用内预览不请求 LXNS。共享层的 `ChartPreviewRepository` 从 `https://chusandump.rhythmeta.org/mapping.json` 读取曲目索引，按映射中的 `charts/...c2s` 下载谱面，并按 `audio/...ogg` 下载音乐。

加载流程与 maimaid 对齐：
- WORLD'S END（含旧版 type 4 槽位）的 mapping 谱面 `level` 为空时，预览等级读取歌曲的 `we_kanji`，在右侧 LEVEL 框中按参考 HUD 的四角顶点色绘制渐变字；标准谱面读取 mapping 的 `level`（缺省回退 catalog）绘制数字。
- 长按舞台 1.5× 加速时，在右上角 HUD 下方右对齐显示金色 `1.5X`（`#FFD700`，与 maimaid 相同颜色与投影）。舞台右下角的全屏按钮会进入无系统栏的传感器横屏全屏播放，退出/返回后恢复原方向与系统栏。

- 横向拖动舞台会从当前位置快进或快退，滑动一整个舞台宽度对应全曲时长。松手后恢复拖动前的播放或暂停状态。全屏点按或拖动会显示带渐变遮罩的密度进度条，可以直接点按或拖动它定位。进度条在操作结束 2.5 秒后淡出。非全屏沿用舞台下方的进度条。
- 「杂项」中的「禁用全屏模式手势操作」默认关闭。开启后，全屏下隐藏密度进度条，并禁用双击播放或暂停、拖动进度和长按加速。非全屏操作保持不变。
- 显示选项里的「打击特效显示」默认开启。关闭后隐藏打击粒子、EX 舞台光效和 SLIDE 持续特效，判定文字由「判定显示」控制。右侧扬声器按钮只切换打击音效，保留音乐音量。
- 节奏解析的实线表示持续输入，末端虚线提示可提前松手的区间。地面 HOLD 和 SLIDE 从最后一个实际判定点前 50 ms 开始画虚线，尾挂 AIR 时按被覆盖后的判定点计算。空中长条普通尾部取 200 ms，尾部有紫箱时实线延伸至紫箱。顶部独立虚线表示 AIR 动作的延后窗口，上箭头 200 ms、下箭头 150 ms，挂在 TAP 时各缩短 50 ms，紫箱 100 ms，AIR-CRUSH 约 267 ms。数值来自[社区判定研究](https://chatgpt.com/s/t_6b2dd9f8d63c8191acf6ec6a1d0f0f73)，仅作提示，不影响判定和音效。
- 密度条、节奏解析与详情页统计统一使用 TAP 红、HOLD 橙、SLIDE 蓝、AIR 绿、FLICK 青的分类颜色。

- 进入预览先用普通进度环检查 mapping 并下载、解析选中难度的谱面；没有谱面或谱面加载失败时显示对应的提示页和重试按钮。
- 只有谱面解析完成后才显示难度切换器、主舞台、播放控制、节奏时间线和全部设置（不再先用 skeleton 占位）；音乐仍可在谱面就绪后继续流式加载，舞台左下角显示下载进度。
- 音乐按 `audio/...ogg` 边下载边解码为 PCM，并与打击音效在同一个 `AudioTrack` 中按采样帧混音；`AudioTrack.getTimestamp()` 外推的时钟同时驱动谱面与判定，所以暂停、拖动进度条和长按加速不会让音画或打击音效脱节。mapping 的谱面与音乐都从同一站点获取，不依赖 LXNS。
- Android 与 iOS 共用 `PreviewChart.sounds`。共享层按 120 Hz 判定步处理同帧顺序、父子 cue、声部上限、循环通道归属和延迟变体，输出每个样本在 48 kHz 谱面时间轴上的起止帧。两端以 48 kHz 混音，倍速只改变音乐读取步长和事件间距。打击音效保持原采样速度和释放时长，分数采样起点使用线性插值。各声部满增益相加，最终输出硬削波。
- TAP 脚本在 6 步后释放 Hit 和 Echo，Echo 按 64 点二次曲线淡出。地面长条和 AIR 各有 6 个播放器，循环声部使用原始循环区和 0/10/20/30 ms 延迟变体。暂停、定位和变速时，尚未释放的旧声部以 10 ms 淡出。定位恢复仍有效的循环和最近 50 ms 内未停止的短音，播放中变速只恢复循环。
- 打击音效不预转换为 PCM 打包：APK 只携带 CHUNPACK 原始 `assets/chart/sfx/<index>.flac`。第一次打开谱面预览时，音效转换与歌曲下载/解码同时开始，用纯 JVM 的 JFLAC 解码为 48 kHz 立体声 16 位小端 PCM，写入应用持久目录 `filesDir/chart-sfx/<index>.pcm` 和 `manifest.txt`。全部音效解码完成后才发布清单；取消、退出预览或失败会清理临时目录，下次重新转换。清单与文件长度校验通过后，后续预览（包括首次之后重启应用）直接读取持久化 PCM 缓存，不再打开或解码 FLAC。若更换包内 FLAC 资源，需要递增 `ChartSfxCache.CACHE_VERSION` 使旧缓存失效。
- 音乐缓存对齐 maimaid 的 chart-audio 策略：保存在应用持久文件目录 `filesDir/chart-audio/<音频编号>.ogg`（例如 `filesDir/chart-audio/2999.ogg`），最多保留 5 首。按歌曲编号成组管理 `.ogg`、`.ogg.part` 以及旧格式残留；复用缓存或下载完成都会更新最近使用时间并清理旧 `.pcm/.meta`，正在准备的那一首不会被淘汰，旧版 `cacheDir/chart-audio` 会在升级后清除。完整写入后才原子替换为缓存文件，同一首音乐在重启应用或切换难度后直接以本地文件解码。下载中的字节会立即送入 Vorbis 解码器，前 400 ms 解码完成后即可开始播放。
- 地雷 note 的模型 145–130 保留参考模型的全部 5 个 material pass：静态本体之外，蓝色电流边框和火花 pass 使用 `uvc/ntt_dmg` 的 UV 动画，并按参考 mine 时钟（49 帧循环）在谱面步进中逐帧采样；电光/火花 pass 整体下移 4 个模型单位，压进 note 本体上半部。
- AIR HOLD/SLIDE 元素命中的灰色 beam（参考特效资源 48）使用与 EX 长条相同的 32 倍量化精度打包，避免它的 `-235..165` 世界深度在 int16 中溢出被截断；最后一个 AIR SLIDE 元素按参考 PLAYER_ORDER 先画 burst 45、再画 section 与 beam 48，使灰色条能覆盖爆炸并飞到轨道尽头。
- 舞台左下角显示音乐下载百分比和实时速度。音乐下载失败、超时或无法解码时保留谱面、打击音效和静音预览；缓存文件损坏会删除后重新流式下载。

下文 LXNS 引擎仅用于对照测试，不参与应用运行时。

## AIR HOLD 连续帧检查

《End Time》MASTER 第 8 小节 288 tick 的两条 AIR HOLD 在 6.5 流速、12667 ms（111 combo）时应穿过判定线并延伸至画面底部。每条 AIR HOLD 只绘制一个完整条带，中间判定点单独显示。条纹和中心线在同一水平面做透视投影。单测 `airHoldCrossesTheLineWithoutMovingItsStripes` 用带中间判定点的合成谱比较底部像素，检查判定前后条纹是否跳动。

## AIR SLIDE 透视与 AIR HOLD 材质

按 LXNS `c51d089` 的 `airBand.ts`、`airSlideParts.ts`、`airHoldParts.ts` 和 306–323 号模型材质逐项对齐：

- AIR SLIDE 顶点保留深度 `W`。Android 在 `ChartMeshes.band` 中把顶点改为平面坐标 `(worldX, 分段)` 并用含第三行的透视矩阵 `concat`，使 Skia 的 `drawVertices` 以透视正确的方式插值贴图坐标；iOS 在 `makeVertex` 中传入 `clipW = camera.w`。两端不再用屏幕坐标做仿射插值。
- AIR SLIDE 经过判定线时按当前时刻在线性时间比例处切分条带，近远两段分别裁剪到深度窗口；主体、地面圈和中心线与参考 `ORDER_FORWARD` / `ORDER_REVERSE` 的三角形排列一致，参考中心线（band 7–9）提交正反两组顶点并剔除背面。Canvas 和 Metal 预览未启用背面剔除，因此每个三角形只画一次，避免重复混合。Android 关闭了这些 band 的系统 mipmap，避免缺少原始 mip 的 AIR SLIDE 被系统模糊。
- `play.cha` 升级为 CHA5：每张贴图在宽高后记录 `levels`、`lodBias` 和 `alphaRef`，随后按级存放原始 RGBA。只有 AIR HOLD 的 `roof`（64×8→32×4→16×2，`uLodBias=-1.5`）和 `line`（64×64→32×32→16×16，`uLodBias=0`）保留 3 层原始 mip；两者的材质 alpha test 均为 `GREATER 25/255`。
- iOS 用 `MTLTexture` 上传全部原始 mip 级，片元着色器以三线性采样并通过 `bias(uniforms.lodBias)` 指定偏置，在混合前按最终 alpha 执行 `discard_fragment()`。
- Android API 33+ 的硬件 Canvas 使用 AGSL `RuntimeShader` 分别采样三层，按相机投影解析计算屏幕足迹得到 `log2(ρ)+uLodBias` 后混合；条带纹理 alpha 在着色器内执行 alpha test，屋顶带的顶点 alpha 测试通过按阈值裁剪三角形完成。软件 Canvas、API 29–32 或 AGSL 不可用时退回 `BitmapShader` 路径：顶点 alpha 仍按阈值裁剪，但只采样第 0 层并对副本做纹理 alpha 阈值近似。模型 306 的顶部帽沿用第 0 层阈值副本，未取得其原始 `uLodBias=0` 的三线性权重。
- `airSlideCenterLineBlendsOnceInEitherDirection` 在透明画布上以 128/255 的透明度绘制三种中心线，检查正向和反向绘制的最大透明度均为 128/255。
- 首版验证（修正中心线重复混合与 Metal 偏置前）：`ChartRasterTest` 新增 `airHoldBeltsKeepAuthoredMipsAndMaterialState`；Android `compileDebugKotlin`、`ChartRasterTest`、`ChartAirHoldShaderDeviceTest`、`ChartAirHoldFrameDeviceTest` 通过（Pixel 10a / Android 17 模拟器，后者通过 Compose 硬件 Canvas 捕获真实 `RuntimeShader` 帧）；iOS 模拟器构建与 `ChartPreviewUITests.testOpenChartPreviewFromSongDetail` 通过。另用同一合成谱在 960×540 下渲染 900/1100 ms 的 AIR SLIDE 与 800/1100 ms 的 AIR HOLD，将 Android 输出（AIR HOLD 为模拟器硬件 Canvas，AIR SLIDE 为主机 Skia 栅格）与 iOS Metal 离屏输出比较，去掉顶部 HUD 区域后平均通道绝对差约 0.5–0.6/255；AIR HOLD 约 2% 像素的通道差超过 24，集中在条带边缘的顶点 alpha 裁剪，尚不构成逐像素一致。两端也尚未与参考引擎对同一帧做逐像素比较，Android 旧版回退路径不具备原始 LOD bias 精度。

## 打击音效对照

`ChartMixEventsTest` 逐行对比 `timing.sounds` 与 `cue-limits.sounds`。每行依次为起始帧、PCM 编号和停止帧，-1 表示自然结束。参考脚本使用自动播放、难度 3、流速第 28 档和非镜像设置，排除引导音与开始前已取消的声部。单测可离线运行。

如需重新生成基准，将 `LXNS_ENGINE` 指向上述提交的引擎目录，将 `PACK` 指向含有 `judge-timing.bin` 和 `chunithm-sfx.bin` 的本地资源目录。在仓库根目录运行以下命令。

```sh
fixtures=android/app/src/test/resources/chart
for name in timing cue-limits
do
  node --import tsx scripts/chart-timing-reference.mjs "$PACK" "$fixtures/$name.c2s" 3 --sounds > "$fixtures/$name.sounds"
done
cd android
./gradlew :app:testDebugUnitTest --tests '*.ui.chart.audio.*'
```

`ChartMixerTest` 使用合成采样检查循环边界、分数采样起点、释放、变速、暂停和定位。参考事件表不包含音频波形和设备输出延迟。

## 坐标测试

日常测试直接读取 `projection.txt` 中的参考测量值，无需网络。需要重新采样时，将参考仓库检出到上述提交，设置 `LXNS_ENGINE` 为其中 `packages/chunithm-chart-engine` 的绝对路径。在 chunithmd 根目录运行以下命令。

```sh
node --import tsx scripts/chart-projection-reference.mjs "$LXNS_ENGINE"
cd android
./gradlew :app:testDebugUnitTest --tests '*ProjectionTest' :shared:testAndroidHostTest --tests '*C2sTest'
```

脚本调用参考解析器、速度表、音符位置和深度函数、小节线计算以及相机矩阵。测试比较 1920×1080 下的音符中心和小节线深度。屏幕坐标由脚本用参考矩阵做透视除法得到，测试按单精度值精确比较。此处没有执行 GPU 光栅化，结果不代表整帧像素一致。

## Android 整帧测试

`ChartFrameDeviceTest` 通过 Compose 捕获实际应用中的谱面画布。测试以固定时间直接绘制，排除播放器、网络和手势造成的时序差异。它需要已经安装的 Debug 应用和 Android 测试包，缺少显式测试参数时会跳过。请使用与应用签名匹配的测试包。

在应用私有缓存的 `chart-parity` 子目录中准备有权使用的 `input.c2s` 和 `reference.png`。PNG 应为对应版本在同一时刻、相同难度、流速和镜像设置下输出的完整 16∶9 画布，去除网页控件，保留所有渲染内容。像素尺寸需能完整放入测试设备的应用窗口。测试不会缩放、裁剪或遮盖差异。

以下示例将测试时刻设为 2384 ms，难度为 MASTER，流速为第 28 档（8.0）。

```sh
adb shell am instrument -w -r \
  -e class org.rhythmeta.chunithmd.ui.chart.ChartFrameDeviceTest \
  -e chartFrame true -e ms 2384 -e difficulty 3 -e speedRow 28 -e mirror false \
  org.rhythmeta.chunithmd.test/androidx.test.runner.AndroidJUnitRunner
```

结果保存在同一目录的 `actual.png` 和 `diff.png`。差异图中黑色代表相同，品红色代表任一通道不同。仅当所有像素完全一致时测试才会通过。记录测试时请同时保留设备、系统、参考版本、分辨率及渲染设置。

## 本机整帧对照

`ChartRasterTest` 使用 Robolectric 的原生图形后端执行 Android 画布绘制。默认测试检查镜像、移动和往返定位。可用环境变量指定本地 c2s 文件、曲绘文件、难度、画布宽度、流速档位和时刻列表。`CHART_TEST_SPEED_ROW` 默认值为 28（8.0），设为 22 可复测 6.5 流速。应用从曲目详情使用的本地缓存读取曲绘，找不到或解码失败时保留默认图。提供自定义输入时需要重新执行测试任务，避免 Gradle 复用上一次的结果。

```sh
cd android
CHART_TEST_FILE=/absolute/path/to/input.c2s CHART_TEST_LEVEL=3 CHART_TEST_WIDTH=768 CHART_TEST_TIMES=8000,8500 \
  ./gradlew :app:testDebugUnitTest --rerun --tests '*ChartRasterTest'
cd ..
```

将 Playwright CLI 的独立浏览器会话停在相同曲目、难度和时间。此脚本使用 MASTER、默认流速 8、非镜像模式。浏览器缩放和设备像素比均设为 1，画布显示尺寸应等于绘制尺寸。可用 `PWCLI` 指定 Playwright CLI 可执行文件。下面使用曲目 100 和第 8 秒作为示例。

```sh
playwright-cli --session chart open 'https://maimai.lxns.net/chart?game=chunithm&chart_id=100&difficulty=3&t=8&speedRow=28' --browser=chrome
playwright-cli --session chart resize 1496 1000
node scripts/compare-chart-frame.mjs chart 100 8000 android/app/build/reports/chart-raster/8000.png
playwright-cli --session chart close
```

浏览器内存中对比整张画布的 RGBA 像素，不保存网页截图。输出包括总像素数、差异像素数、最大通道差及 RGB 平均绝对误差。只要一个像素不同，脚本就返回非零退出码。线上页面可能随时更新，其版本与固定的坐标测试版本需分开记录。本机测试仅代表 Android 软件栅格化结果，最终验收仍要覆盖设备硬件绘制。

### 本地资源与当前覆盖范围

资源包已随 Android 源码提供，日常构建不需要重新生成。转换时在仓库根目录设置 `LXNS_ENGINE` 指向上文的参考引擎，并准备 tsx、Playwright 和 Chrome。若 Playwright 位于其他目录，设置 `PLAYWRIGHT_MODULE` 为其 index.mjs 的绝对路径。

```sh
export LXNS_ENGINE=/path/to/packages/chunithm-chart-engine
PACK=/path/to/chunithm-20261121-tap-miss
node --import tsx scripts/pack-chart-art.mjs "$PACK"
node --import tsx scripts/pack-chart-effects.mjs "$PACK"
node scripts/pack-chart-stage.mjs "$PACK"
```

输入目录需包含 chunithm.bin、chunithm-hud.bin、textures 下的 RGBA8 纹理、stages.json、remote/chunithm/engine/stage-objects 下的 1001 号舞台 core 与 rgba8 文件，以及 effects/resources.json 所列的本地特效包。输出位于 `android/app/src/main/assets/chart`。play.cha 保存音符网格、贴图、动画曲线采样和 HUD，1001.jpg 保存舞台背景和轨道，hit.cha 保存打击特效的世界坐标顶点、颜色和贴图，sfx/*.flac 直接保留 CHUNPACK 的原始 FLAC 打击音效，运行时再由 Android 首次预览时解码并持久化 PCM（离线转换不需要 ffmpeg）。离线转换用参考引擎读取素材并在空白页中采样粒子顶点，Android 运行时由 Kotlin 负责调度、投影、Vorbis 流式解码、FLAC 音效首次转换与持久化缓存、PCM 混音和绘制。

切换到固定舞台前的历史对照使用资源版本 `20261121-tap-miss`，曲目 100，MASTER，流速 8.0，画布 768×432，时间 8500 ms。将本机原生 Canvas 输出与已捕获的 LXNS 画布 PNG 对比，331776 个像素中有 226665 个 RGB 值不同，平均 RGB 通道绝对误差为 20.44（加入舞台动画前为 23.86）。未通过逐像素测试。

数字布局测试对照参考引擎给出的等级 7、12、连击 53、分数 46,146 和 1,010,000 的每个字形左上角。连击和分数使用预览判定时间表。粒子使用固定随机种子离线采样，两个 4096 像素图集在解码时缩小一半。HUD 左上角的名字改为当前档案用户名，按参考姓名槽位左对齐；下方 Rating 使用当前档案的 player rating，并复用档案 Rating 的 brush 渐变颜色。顶部判定区只显示 JUSTICE CRITICAL（数字与标签共用 #F0CA22）；JUSTICE、ATTACK、MISS 的预览计数为 0，按参考行为用黑色遮罩隐藏。舞台粒子、后处理、材质、特效的随机序列与遮挡、封面和部分特殊谱面判定仍需对齐。


### 判定时序对照

以每秒 120 步记录判定类型和触发步数。同一步内按类型排序，保留重复事件。固定测试谱包含 39 次判定，覆盖上下 AIR、长条、滑条、AIR SLIDE 和 CRUSH 等类型。CRUSH 只在 `every` 指定的采样点产生判定。重新生成参考结果时，在仓库根目录执行以下命令。

```sh
node --import tsx scripts/chart-timing-reference.mjs "$PACK"
```

本地另测曲目 3 和 100 的 MASTER、ULTIMA，以及曲目 200、386、500 的 MASTER，共七张谱。12,166 次判定的类型与触发步数均一致。该对照不校验粒子位置和颜色。外部用例以 `曲目ID-难度索引.c2s` 和同名 `.steps` 文件配对，存放在同一目录。例如以下命令对照曲目 100 的 ULTIMA。

```sh
node --import tsx scripts/chart-timing-reference.mjs "$PACK" "$CASES/100-4.c2s" 4 > "$CASES/100-4.steps"
(cd android && CHART_TIMING_DIR="$CASES" ./gradlew :app:testDebugUnitTest --tests '*JudgmentTest' --rerun)
```

### 音符与打击特效对照

同一时刻完全被 EX 覆盖的 TAP、HOLD 或 SLIDE 头继承首轨方向。重叠的同宽 EX 使用备用模型，常规模型保留动态高光。NCL 使用橙色条带和头尾，SLIDE 最后一个 SLC/SXC 也显示末端。AIR SLIDE 按高度和节点类型续接，地雷可连接 AIR。地雷在默认判定阈值上加 0.00001 帧延迟，恰好落在判定步上的地雷不会提前消失。

`ChartEffectPlanTest` 按 120 Hz 的触发步和资源编号逐条比较，保留重复项。默认短谱有 82 条记录。使用参考版本 c51d089、流速 8.0、非镜像，另测 619、2873、3073 的 MASTER 和 100、2999 的 ULTIMA，共 35,825 条触发记录一致。持续跟随 SLIDE 的资源 44 单独绘制，不参与比较。此测试不校验遮挡、粒子坐标、随机序列或最终像素。

将本地测试谱命名为 `曲目ID-难度索引.c2s`，用下列命令生成同名的 `.effects` 文件并对照。

```sh
node --import tsx scripts/chart-timing-reference.mjs "$PACK" "$CASES/2999-4.c2s" 4 --effects > "$CASES/2999-4.effects"
(cd android && CHART_EFFECT_DIR="$CASES" ./gradlew :app:testDebugUnitTest --tests '*ChartEffectPlanTest' --rerun)
```

### 固定使用 1001 号舞台

Android 预览忽略谱面指定的舞台编号。转换脚本通过 tsx 的 esbuild 加载完整 LXNS 前端仓库中的 `src/pages/public/Chart/chunithm/rendering/stage.ts`，从本地资源生成一张 1920×1080 静态底图，包含博丽神社背景和石板轨道的光照。舞台不播放动画。Kotlin 在底图上实时绘制白色分隔线、小节线、判定线、音符、特效和 HUD。

主机测试 `StageSceneTest` 使用同一段短谱，对比舞台字段缺失、54、1001 和未知编号时的整帧像素。

### Galaxy Collapse MASTER 回归点

以曲目 2873、MASTER、流速 8.0、非镜像模式检查以下位置。测试时使用本地曲绘，未将曲谱或封面打入应用。

```sh
cd android
CHART_TEST_FILE=/absolute/path/to/2873_03.c2s CHART_TEST_JACKET=/absolute/path/to/jacket.png \
CHART_TEST_LEVEL=3 CHART_TEST_WIDTH=768 CHART_TEST_TIMES=31900,32000,32200,77000,77292,77500,140700,140758,140760,140775,140792,140850 \
  ./gradlew :app:testDebugUnitTest --rerun --tests '*ChartRasterTest'
```

- 32000 ms 检查两条 AIR SLIDE 的锯齿是否延伸到画面底部。
- 77292 ms 对应 1077 连击，检查两条变宽 SLIDE 的叠加亮度、边缘和中央线。
- 140760 ms 对应 2167 连击，检查斜向 AIR、EX 光束和 CRUSH 紫色拖尾。140758 ms 还在上一判定步。
- 默认测试使用合成短谱验证穿线、亮度叠加、无色 CRUSH 与有色 CRUSH 的差别，以及 HUD 曲绘槽。

## iOS 移植

iOS 端已按 maimaid iOS 的页面设计移植同一套谱面预览能力，业务规则继续复用 `shared/chart`，平台层使用 Metal 渲染和 `AVAudioEngine` 混音；详细架构、与 Android 的差异和验证记录见 [ios-chart-preview-port.md](ios-chart-preview-port.md)。iOS 目前没有与 Android 相同的逐像素参考测试，只有离屏 Metal 夹具和模拟器端到端 UI 测试（`ChartPreviewUITests`）。
