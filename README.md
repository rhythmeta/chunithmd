<p align="center">
  <img src="docs/app-icon.png" width="104" alt="chunithmd">
</p>

<h1 align="center">chunithmd</h1>

<p align="center">
  <strong>你的 CHUNITHM 随身成绩本。</strong><br>
  拍下结算画面，看看 Best 50，再挑一张值得挑战的谱面。
</p>

<p align="center">
  <a href="README_en.md">English</a> · <b>简体中文</b>
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/LICENSE-GPLNC--1.0-blue?style=flat-square" alt="License: GPLNC-1.0"></a>
  <a href="https://github.com/rhythmeta/chunithmd/actions/workflows/build-ipa.yml"><img src="https://github.com/rhythmeta/chunithmd/actions/workflows/build-ipa.yml/badge.svg?branch=main" alt="iOS build status"></a>
  <a href="https://github.com/rhythmeta/chunithmd/actions/workflows/build-apk.yml"><img src="https://github.com/rhythmeta/chunithmd/actions/workflows/build-apk.yml/badge.svg?branch=main" alt="Android build status"></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/iOS-26.0%2B-000000?style=flat-square&logo=apple&logoColor=white" alt="iOS 26.0+">
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+">
  <img src="https://img.shields.io/badge/SwiftUI-000000?style=flat-square&logo=swift&logoColor=white" alt="SwiftUI">
  <img src="https://img.shields.io/badge/Kotlin%20Multiplatform-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin Multiplatform">
  <img src="https://img.shields.io/badge/Jetpack%20Compose-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
</p>

---

chunithmd 是 Rhythmeta 为 **CHUNITHM（中二节奏）** 玩家开发的 iOS 和 Android 助手。你可以在排队时查定数、选歌，打完后拍照记分，回家再按游玩记录复盘。档案和成绩保存在本机，登录 Rhythmeta 后还可以手动备份到云端。

## ✨ 功能亮点

### 📊 Best 50 与推分推荐

- 在 Best 50 中分别查看 **旧曲 B30** 和 **新曲 N20**，了解每张谱面对 Rating 的贡献，也可以导出图片留作记录。
- 按新曲、旧曲查看推分推荐，对照当前成绩和目标分数，选出下次要练的谱面。
- 打开定数表比较同一等级的谱面，或查看牌子进度，找出还没完成的曲目。定数表也能导出为图片。

### 📷 拍照查歌与记分

- **竖持手机**对准选曲画面，识别歌曲后查看各难度的定数和个人最佳成绩。
- **横持手机**对准结算画面，或从相册选择截图。核对歌曲、难度、分数和 FC / AJ / AJC 状态，点保存后才会写入游玩记录。
- 也可以手动记分。想看某张谱面最近打得怎么样，打开歌曲详情就能对照历次成绩。

### 🎵 曲库与收藏夹

- 用曲名、社区别名或 ID 搜索歌曲，按条件筛选，在列表和网格之间切换。没想好打什么时，可以试试随机选曲。
- 收藏整首歌，或把具体难度的谱面整理成练习清单。通过链接或 `CHMD1` 分享码发给朋友，对方可以直接导入收藏夹。
- 日服、国际服和国服可分别建立档案。界面支持简体中文、繁體中文、English 和日本語。

## 📥 获取与安装

| 平台 | 最低系统要求 | 下载入口 |
| --- | --- | --- |
| Android | Android 10（API 29） | [Build chunithmd APK](https://github.com/rhythmeta/chunithmd/actions/workflows/build-apk.yml) |
| iOS | iOS 26.0 | [Build chunithmd IPA](https://github.com/rhythmeta/chunithmd/actions/workflows/build-ipa.yml) |

打开对应工作流，选择最近一次成功的构建，在页面底部的 **Artifacts** 下载并解压。版本变化见[更新日志](CHANGELOG.md)。

- **Android** 大多数新手机选择 `chunithmd-apk-arm64-v8a-…`，解压后安装 APK。另有 `armeabi-v7a`、`x86_64` 和 `x86` 版本。
- **iOS** 下载 `chunithmd-ipa-unsigned-…`。IPA 需要自行签名后安装，也可以用 Xcode 从源码运行。

## 🚀 第一次使用

1. 跟随引导下载曲库和封面。下载完成后，离线也能搜索歌曲、查看成绩。
2. 在设置中确认当前档案和服务器。不同服务器的收录曲目和定数可能不同。
3. 导入已有成绩，或拍照、手动记录第一局。导入前先核对目标档案。
4. 打开 Best 50 查看 Rating 构成，再从推分推荐里挑选目标谱面，加入收藏夹。

## 🔄 成绩导入与云备份

| 来源 | 导入方式与数据范围 |
| --- | --- |
| 水鱼查分器（Diving Fish） | 在浏览器授权后导入最佳成绩，保留本地更好的成绩和已有记录。 |
| 落雪咖啡屋（LXNS） | 登录落雪并授权，将授权码粘贴回应用，导入到当前档案。 |
| Otogame | 切换至日服档案，登录后导入最近四页游玩记录。 |
| 从 NET 导入（Android 国服） | 启动临时本地 VPN，复制链接并在微信文件传输助手中打开。授权后自动导入各难度最佳成绩。若微信未自动跳回，请手动返回 chunithmd。 |

登录 Rhythmeta 后可以手动创建云备份，云端保留最近三份。持有下载链接的人可以读取备份内容，请勿公开分享。

> **恢复前请确认备份时间。** 恢复会替换本机 chunithmd 的全部档案、成绩、收藏和设置，即使你只想恢复其中一个档案，其他档案也会受到影响。

## ❓ 常见问题

<details>
<summary><b>已经下载曲库，为什么第一次扫描还要下载模型？</b></summary>

曲库用来查歌，模型用来识别画面。为了减小安装包，首次使用扫描时才会下载并校验模型。之后识别在设备上完成，可以离线使用，扫描图片不会上传。

</details>

<details>
<summary><b>为什么从水鱼导入的记录时间是今天，部分状态也没显示？</b></summary>

水鱼没有提供原始游玩时间、Clear 灯和 Full Chain 信息。应用会用导入时间记录这批成绩。

</details>

## 🛠 技术栈与开发

<details>
<summary><b>展开查看本地构建、项目结构、测试与资源生成</b></summary>

Android 使用 Jetpack Compose 和 Miuix，iOS 使用 SwiftUI。两端通过 Kotlin Multiplatform 共享曲库、成绩与 Rating 计算逻辑。

### 从源码构建

```sh
git clone https://github.com/rhythmeta/chunithmd.git
cd chunithmd
```

两端构建号默认取 Git 提交总数，建议保留完整 Git 历史。需要指定构建号时，可设置正整数环境变量 `CHUNITHMD_BUILD_NUMBER`。

#### Android

准备 JDK 21、Android SDK，以及能够支持仓库所用 Android Gradle Plugin 的 Android Studio。项目当前使用 Kotlin 2.5.0、AGP 9.5.0-alpha07 和 Gradle 9.8.0。通过仓库自带的 Gradle Wrapper 构建。

安装 SDK 组件，并通过 `ANDROID_HOME` 或 `android/local.properties` 中的 `sdk.dir` 配置 SDK 路径。

```sh
sdkmanager "platforms;android-37.0" "build-tools;37.0.0" "platform-tools"
cd android
./gradlew :app:assembleDebug
```

Debug 和 Release 共用包名 `org.rhythmeta.chunithmd` 和应用名 `chunithmd`，无法并排安装。签名不一致时无法覆盖安装。产物位于 `android/app/build/outputs/apk/debug/app-debug.apk`。也可在 Android Studio 中打开 `android/`，选择 `app` 运行。

Release 构建使用 `:app:assembleRelease`。签名读取 `ANDROID_KEYSTORE_PATH`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS` 和 `ANDROID_KEY_PASSWORD`，密钥库格式为 PKCS12。添加 `-PCHUNITHMD_SPLIT_RELEASE_APKS=true` 可按 CPU 架构拆分 APK。

#### iOS

准备 macOS、支持本项目和 iOS 26 及以上目标设备的 Xcode，以及上述 JDK 21 和 Android SDK。iOS 构建也会配置共享模块的 Android 目标，因此需要 Android 构建环境。

1. 打开 `ios/chunithmd.xcodeproj`。
2. 选择 `chunithmd` scheme 和模拟器或真机。共享层支持 Apple Silicon 模拟器与 ARM64 真机。
3. 真机运行时配置自己的签名团队，然后构建运行。

Xcode 构建阶段会自动生成并嵌入 KMP `Shared` framework。更多平台说明见 [iOS README](ios/README.md)。

### 项目结构

```text
android/
  app/                 Android 应用、Miuix 界面及平台适配
  shared/              KMP 领域模型、计算、数据访问和共享状态
ios/                   SwiftUI 应用、系统集成及 UI 测试
shared/                跨端备份与收藏分享的 Protobuf 协议
localization/          四种语言的统一翻译源
src/static-bundle/     曲库数据合并、标准化与静态资源构建
static-worker/         曲库和封面的 Cloudflare 发布配置
model-assets/          扫描模型源文件与平台导出资源
models-worker/         扫描模型的独立发布配置
scripts/               数据、模型、本地化和打包工具
test/                  静态资源与 iOS 辅助脚本测试
```

平台无关的计算、校验、网络请求和业务状态放在 `android/shared/src/commonMain`。原生层负责界面、导航、相机、系统权限及存储适配。Android 使用 Room / DataStore，iOS 使用受保护的快照文件。账号凭据分别由 Keystore / Keychain 适配层管理。

### 开发与验证

以下命令从仓库根目录执行。静态资源工具使用 Node.js 22 和 pnpm 10.28.2，本地化工具使用 Python 3。

```sh
pnpm install --frozen-lockfile
pnpm typecheck
pnpm test
python3 scripts/generate-localization.py --check
```

进入 Android 工程目录，运行共享逻辑测试并编译 Android 应用。

```sh
cd android
./gradlew :shared:testAndroidHostTest :app:compileDebugKotlin
```

iOS UI 测试可在 Xcode 中通过 Product → Test 运行。修改翻译时，编辑 `localization/strings.json`，运行 `python3 scripts/generate-localization.py --check`。Gradle 在构建时自动生成 `Translations.kt`，只需提交词库。

#### 曲库与扫描模型

客户端默认使用已发布的资源，日常构建应用无需重新生成曲库或模型。曲库构建会联网获取上游数据与封面，合并落雪国服曲库及别名，并用 OTOGE DB 日版和国际版数据为已有曲目补齐三服共用的曲目资料、定数、物量和谱师。国际服收录标记补充普通谱面和对应 WORLD’S END 的可玩性，ULTIMA 以国际版列出的谱面为准。国服使用落雪提供的区域定数。构建命令会校验产物。

```sh
pnpm build:static-bundle
```

段位认定直接维护 [dan.json](src/static-bundle/dan.json)。按展示顺序编辑 `versions → classes → courses`。固定曲目用 `title`、`difficulty` 和历史 `level`，随机曲位用 `poolId` 引用 `pools` 的筛选规则。等级池按谱面等级动态筛选，专题池用指定曲目 ID 和难度保留原表范围。未归档的新版本直接使用日版可玩标准谱面。构建时校验三曲配置、血量和曲池引用，写入 bundle 的 `dan` 字段。推送段位定义或历史等级到 `main` 会触发静态资源发布。已支持段位的客户端更新静态数据即可。

[dan-history.json](src/static-bundle/dan-history.json) 按曲目和难度记录历史等级变化。空字符串表示该谱面退出当期等级池。构建时将等级变化写入对应谱面的 `danLevels`，缺失的旧谱面写入 `catalog.danArchive`。历史数据可用下方导入命令追加 `--history` 生成。

如需从原始表格批量导入，可将 `python3 scripts/import-dan.py CHUNITHM-段位认定.md` 的输出保存到临时文件并比对后合并。日常构建不读取 Markdown。

默认构建读取 OTOGE DB 的 `main` 提交，提交 SHA 和文件 SHA-256 记入发布清单。可通过 `CHUNITHMD_OTOGE_REVISION` 指定完整提交 SHA 来复现该来源。构建报告的 `otoge` 部分列出补全数量、匹配歧义、字段冲突和物量校验结果。[OTOGE DB 数据及来源](https://github.com/zvuc/otoge-db#data-sources)

产物写入 `static-worker/public/`，构建报告写入 `artifacts/static-bundle-report.json`。`pnpm verify:static-bundle` 校验已发布的远端资源。发布目标可通过 `CHUNITHMD_STATIC_BASE_URL` 配置。数据源和其他环境变量见 [构建入口](scripts/build-static-bundle.ts) 与 [默认数据源](src/static-bundle/build.ts)。

Android 扫描使用 ONNX 检测模型与 PaddleOCR。iOS 使用 Core ML 检测模型与系统 Vision。模型独立发布，下载时校验文件大小及 SHA-256。导出、校验和资源构建步骤见 [模型说明](model-assets/README.md)。

</details>

## 🙏 致谢

感谢落雪咖啡屋提供国服曲库和别名，[OTOGE DB](https://github.com/zvuc/otoge-db) 提供谱面资料，水鱼查分器、落雪咖啡屋和 Otogame 提供成绩与游玩记录服务，以及 [chusearchsong](https://github.com/k4641321/chusearchsong_flutter) 的 wahlap_proxy（源自 MaiproberPlus）提供华立授权捕获实现。

## 📄 许可证

本项目以 **GPLNC-1.0** 发布：GNU GPL v3.0（仅第三版）附加 [No-Claude Clause](https://github.com/CodeOfMe/GPLNC)。该附加条款排除 Anthropic, PBC 及其关联方，因此 GPLNC-1.0 不属于 OSI 认可的开源许可证。英文正本见 [LICENSE](LICENSE)，中文译本见 [LICENSE.zh-CN](LICENSE.zh-CN)，GPL-3.0 完整文本见 [docs/GPL-3.0.en.txt](docs/GPL-3.0.en.txt) 与 [docs/GPL-3.0.zh-CN.txt](docs/GPL-3.0.zh-CN.txt)。

第三方模型及相关资源的许可说明随对应资源提供，例如 [PaddleOCR 许可](android/app/src/main/assets/scanner/PaddleOCR-LICENSE.txt) 和 [来源说明](android/app/src/main/assets/scanner/PaddleOCR-NOTICE.txt)。

chunithmd 是独立社区项目，与 SEGA 无官方关联。CHUNITHM 相关商标和游戏素材归各自权利人所有。
