# Changelog

## 0.6

### 中文

#### 谱面预览

- Android 和 iOS 均可从歌曲详情打开谱面预览，切换难度，调整流速、播放速度、镜像、判定位置和音量。
- 支持横屏全屏播放。单击舞台显示或隐藏密度进度条，双击播放或暂停，长按以 1.5 倍速播放。左右拖动舞台可快进或快退，点击进度条可直接跳转。「杂项」中可禁用全屏手势。
- 节奏时间线显示 BPM、松手和 AIR 判定区间。密度与节奏统计会排除装饰性的 AIR-CRUSH 轨迹。

#### 成绩与进度

- 新增 OVER POWER 统计，可查看已获得 OP、理论 OP、OP 率和距离下一档还差多少 OP，并按剩余 OP 等条件排序。
- 首页可直接切换档案。成绩查询支持按 CLEAR 类型筛选，并可按评级、CLEAR、Full Combo 或 Full Chain 查看成绩分布。
- 新增彩 FC 和 Forever 版本牌子。牌子进度的版本选项按完成度排序，筛选设置可保存并随备份跨端恢复。
- 更新 Best 表和定数表的图片导出模板，修正吃分推荐的候选谱面显示逻辑。
- Android 国服档案新增「从 NET 导入」。在微信中打开链接并授权后，应用会自动导入个人最佳成绩。导入期间的临时本地 VPN 仅作用于微信。

#### 其他改进

- 曲库与成绩查询支持简体、繁体和异体字混合搜索。收藏夹歌曲卡片显示所有难度的进度点，进度点可反映 975,000 至 1,000,000 分之间的进度。
- 有审核权限的用户可直接通过或拒绝社区别名。Android 新增已通过别名列表。
- Android 手动录分时会预填历史最佳成绩和状态。优化顶部栏模糊、底部导航反馈和曲绘转场，缩小谱面预览资源的安装体积。
- iOS 统一了 WORLD'S END 曲名和星级的显示方式，牌子进度与 OVER POWER 记录筛选改用下拉菜单。

### English

#### Chart preview

- Open a chart from song details on Android or iOS. Switch difficulties and adjust scroll speed, playback speed, mirroring, judgment position, and volume.
- In landscape fullscreen, tap the stage to show or hide the density timeline, double-tap to play or pause, and hold for 1.5× playback. Drag horizontally to seek or tap the timeline to jump to a specific point. Fullscreen gestures can be disabled under Miscellaneous.
- The rhythm timeline shows BPM, release windows, and AIR timing windows. Rhythm and density calculations now exclude decorative AIR-CRUSH paths.

#### Scores and progress

- The new OVER POWER page shows earned and maximum OP, your OP percentage, and the points needed for the next tier. Sort charts by remaining OP and other criteria.
- Switch profiles directly from Home. Filter scores by CLEAR type and explore score distributions by rank, CLEAR, Full Combo, or Full Chain.
- Added Rainbow FC and Forever plates. Plate Progress now sorts versions by completion and saves filter preferences for cross-platform backup and restore.
- Updated the Best Table and Constant Table image export templates and fixed which charts appear in rating recommendations.
- Android users with a CN profile can import personal bests from NET by opening a link in WeChat and authorizing the import. The temporary local VPN applies only to WeChat.

#### Other improvements

- Catalog and score searches now match simplified, traditional, and variant Chinese characters. Collection cards show progress dots for every difficulty, with finer progress between 975,000 and 1,000,000 points.
- Moderators can approve or reject community aliases directly. Android also lists approved aliases.
- Android now prefills manual score entries with your personal best and status. Improved top bar blur, tab feedback, and jacket transitions, and reduced the size of bundled chart preview assets.
- iOS now matches Android's WORLD'S END titles and star ratings. Plate Progress and OVER POWER record filters now use drop-down menus.

## 0.5

### 中文

#### 变更与修复

- `d9d0ed4` 修复 Android 启动恢复后未显示应用内更新提示的问题。
- `9441c49` 修复 Android 在设置中手动检查更新时未弹出更新底部面板的问题，并补充对应本地化文案和更新状态处理。
- `912f7f0` 移除 Android 更新流程中的无用日志，调整页面缩放设置中输入框与按钮的间距。
- `a88f941` 稳定 Android 平台桥接和歌曲目录转场，修复扫描器预览、更新检查、账号快照、收藏夹和成绩仓储中的平台实现细节。
- `baae2c6` 清理 Android 代码风格，修正扫描器、歌曲详情和更新页面的实现细节。
- `dc2760a` 修复 iOS 歌曲目录中进度点缺失的问题。
- `8faf200` 调整 iOS 当前最佳成绩卡片的圆角。
- `fa15dc3` 将 iOS 成绩历史日期改为 `yyyy/mm/dd` 格式。
- `112b207` 修复 Android 牌子进度页面边框位置和渐变圆角，并调整相关封面转场。
- `ffeccf5` 修复 Android 定数表、牌子进度和成绩查询中其他带边框曲绘的转场效果。
- `7b816b0` 调整 Android 歌曲列表卡片版本标签的圆角和内边距。
- `b0dcf50` 调整 iOS 当前最佳成绩卡片样式。
- `b1d813d` 修复 Android 液态玻璃导航栏的异常采样问题。
- `41b9b6e` 调整 Android 版本标签的水平内边距。
- `d0f8a36` 修复 Android 歌曲详情中指示标签的形状。
- `0aff03f` 移除 Android 成绩查询中重复的难度表达方式。
- `0346063` 改进 Android 网格模式，调整成绩查询网格布局和封面网格的过度滚动效果。
- `798a8d5` 补全 Android Best 数量的当前总计显示，并调整彩色 Rating 徽章样式和本地化。

### English

#### Changes and Fixes

- `d9d0ed4` Fixed the Android in-app update prompt not appearing after startup recovery.
- `9441c49` Fixed Android manual update checks in Settings failing to show the update bottom sheet, and completed the related localization and update-state handling.
- `912f7f0` Removed unused logging from the Android update flow and adjusted spacing between the page-scale input and button.
- `a88f941` Stabilized Android platform bridges and catalog transitions, including scanner preview, update checks, account snapshots, collections, and score repositories.
- `baae2c6` Cleaned up Android code style and corrected implementation details in scanner, song-detail, and update screens.
- `dc2760a` Fixed missing progress dots in the iOS song catalog.
- `8faf200` Adjusted the corner radius of the iOS personal-best score card.
- `fa15dc3` Formatted iOS score-history dates as `yyyy/mm/dd`.
- `112b207` Fixed Android Plate Progress border placement and gradient corners, and refined the related cover transition.
- `ffeccf5` Fixed transitions for other bordered jackets in Android Constant Table, Plate Progress, and Score Query.
- `7b816b0` Adjusted the Android catalog-list version badge corner radius and padding.
- `b0dcf50` Refined the iOS personal-best score card style.
- `b1d813d` Fixed an incorrect Liquid Glass navigation-bar sampling issue on Android.
- `41b9b6e` Adjusted Android version-badge horizontal padding.
- `d0f8a36` Fixed the Android song-detail indication shape.
- `0aff03f` Removed duplicated difficulty wording from Android Score Query.
- `0346063` Improved Android grid mode, including Score Query grid layout and cover-grid overscroll behavior.
- `798a8d5` Added a current-total display to the Android Best-count settings and refined the multicolor Rating badge style and localization.

## 0.4.1

### 中文

- Android 新增应用内 CI 更新检查，启动后静默检查 main 分支，也可在设置「关于」中手动检查。
- 新版本提示显示当前与新构建的提交数、作者、构建时间和变更记录，并支持查看完整 GitHub 比较及分享 APK 直链。
- 支持后台下载、进度显示、取消、重试和重启后恢复；安装前校验 APK 完整性、包名、版本与签名，并引导授予安装权限。
- CI 将四种 ABI 的裸 APK 发布到 R2，匿名下载并仅保留最新 main 构建；其他分支保留 GitHub Artifacts。

### English

- Added Android in-app CI update checks, with a silent startup check for main and a manual check in Settings → About.
- Update prompts show current and new commit counts, author, build time, and change history, with links to the full GitHub comparison and direct APK sharing.
- Added background downloads with progress, cancel, retry, and restoration after reopening. APK integrity, package, version, and signature are verified before installation, with guidance for installation permission.
- CI publishes raw APKs for all four ABIs to R2 for anonymous downloads and retains only the latest main build. Other branches keep GitHub Artifacts.
