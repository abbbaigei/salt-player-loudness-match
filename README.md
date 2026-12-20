# 响度匹配 Loudness Match — Salt Player for Windows 插件

> 让每一首歌，听起来一样响。

*An unofficial loudness matching / ReplayGain plugin for Salt Player for Windows.*

版本 1.0.5 · 插件 ID `com.bluefish.spw.loudness` · 作者 [BlueFish](https://github.com/abbbaigei)

适用：Salt Player for Windows 1.20.0（Steam，Windows x64，Workshop API 0.1.0-dev25 实测通过）。

[GitHub 仓库](https://github.com/abbbaigei/salt-player-loudness-match) · [下载最新版](https://github.com/abbbaigei/salt-player-loudness-match/releases/latest) · [宣传文案](PROMO.md) · [Steam 简介](STEAM_WORKSHOP.md) · [MIT License](LICENSE)

![响度匹配 Loudness Match 宣传图](docs/promo-banner.png)

## 功能

- 把本次会话播放的第一首歌作为“基准”，用 **EBU R128 / BS.1770-4** 测量整首歌的综合响度（LUFS）和采样峰值：
  400 ms 分块、100 ms 步进（75% 重叠）、−70 LUFS 绝对门限、−10 LU 相对门限，带 K 加权与 5.1 声道权重。
- 后续每首歌自动测量响度，计算 `基准 LUFS − 当前 LUFS` 的差值，并作为该曲的**回放增益（dB）**应用到播放器；比基准响的歌会衰减，比基准轻的歌会提升。
- 峰值保护（默认开）：限制增益，使歌曲峰值不超过 0 dBFS（保留 0.1 dB 余量），避免削波。
- 最大提升 / 最大衰减限制（默认都是 12 dB），可在模组配置中调整。
- 测量结果会缓存在插件的 `analysis-cache.json`（按路径、文件大小、修改时间匹配），再次播放同一首歌时立即完成。
- 无法用 BASS 解码的文件会回退读取 ReplayGain / R128 标签；标签来源只与同为标签来源的曲目比较。
- 首次启动默认清空基准（“启动时重置基准”默认开启）；可以在面板或配置里手动“设为基准 / 清除基准 / 重新分析”。
- 当前歌曲就是基准曲目时不施加额外增益（0 dB）。
- 无法分析的曲目保持 0 dB 并提示；瞬时失败 3 秒后自动重试，3 次后进入 10 分钟退避。
- 模组配置页按钮：把当前歌曲设为基准、清除基准、重新分析当前歌曲、显示当前状态、打开响度面板。

## SaltUI 界面

- 播放栏中的“响度 +X.X”徽章（SaltUI `Text`，蓝色小字），点击打开面板；配置页的“打开响度面板”动作也会打开它。
- 顶部状态栏/标题栏图标区新增一个蓝色扬声器图标（使用宿主原生 caption 控件），点击打开同一个响度面板；它与播放栏徽章并存。鼠标悬停或读屏描述为“响度匹配”，面板仍由播放栏徽章承载并弹出在播放栏上方。
- 面板使用 SaltUI 3.1.0 的 **BlurryGlass** 材质（Haze 2.2.0）：圆角 20 dp、背景模糊、暗色/亮色自适应底色调和细描边。面板里的标题、状态文字、开关和按钮仍使用 SaltUI `Text` / `Switcher` / `Button`。
- 模糊所用的 HazeState 来自宿主主内容（插件通过 UI Hook 在主内容中捕获）；即使宿主自己的多层模糊开关处于关闭状态，面板也能得到真实的背景模糊。如果宿主内部接口不可用，面板会退回半透明纯色圆角卡片。
- 面板固定使用 BlurryGlass 材质，不跟随宿主主题里的 Acrylic / Mica / Premium 材质设置；明暗色调仍取自宿主 `SaltTheme`。
- SaltUI 由宿主提供（编译时 `compileOnly`），插件不重复打包，颜色、字体和控件风格跟随宿主主题。
- 模组管理中的配置页同样由宿主用 SaltUI 渲染（`preference_config.json`）。

## 兼容性与实现

通过 Workshop Hook API 注册（`class-transform` 权限）：

| 目标 | 用途 |
| --- | --- |
| `PlaybackService.updateProgress(long, long)` | 捕获 PlaybackService / PiscesPlayer，每秒触发一次刷新 |
| `PlaybackService.onPlayerSet(PiscesPlayer)` | 捕获播放器实例 |
| `PlaybackService.applyReplayGain()` | 宿主重新应用自身回放增益时刷新并重新断言本插件增益 |
| 小播放器 Composable：`com.xuncorp.voxzen.ui.player.mini.\u0784.\u037f`，调用点类 `...mini.\u052b` | 追加“响度”徽章（SaltUI） |
| `com.xuncorp.voxzen.ui.navigation.AppNavigationKt.AppNavigation`，调用点类 `androidx/compose/ui.\u01bc` | 追加 `BackdropCapture`，在宿主主内容中捕获 HazeState 供面板背景模糊使用（1.0.3 新增） |
| 标题栏 caption 锚点：`androidx.compose.ui.\u0920.\u037f`，调用点类 `androidx/compose/ui.\u0285` | 追加 `LoudnessTitlebarButton`，在宿主状态栏图标行渲染“响度匹配”入口（1.0.4 新增） |

播放器内部通过反射访问（Windows 版 1.20.0 的混淆名称）：

- `com.xuncorp.pisces.PiscesPlayer.\u052a(float)`：每曲回放增益 setter（dB）
- `com.xuncorp.voxzen.service.PlaybackService#getPlayer()`：取得 PiscesPlayer
- `com.xuncorp.voxzen.service.PlaybackMonitor` 的 `mediaItem` StateFlow：读取当前歌曲（通过公开的 `StateFlow` 接口取值，规避模块访问限制）
- `com.xuncorp.pisces.PiscesMediaItem` 的混淆 getter：id / title / artist / path
- 用 JNA 调用宿主自带的 `bass.dll` 及 `bassflac`、`bassopus`、`bassalac`、`bassape`、`bassdsd`、`basscd`、`bass_dts` 插件解码
- 毛玻璃背景额外通过反射读取 `com.xuncorp.voxzen.ui.component.\u052c` 的 `ProvidableCompositionLocal<HazeState>`（宿主自己的 HazeState，1.20.0 混淆名）；并保留 SaltUI `MaterialKt.LocalHazeState`、`PopupMenuBackdropKt.LocalPopupBackdrop` 作为后备模糊输入。
- 状态栏图标通过反射调用宿主标题栏 caption 控件：`com.xuncorp.voxzen.ui.component.\u0529.\u037f`，参数签名为 `(Function0, String, Modifier, Boolean, String, Float, Function3, Composer, Int, Int)`（1.20.0 混淆名）；图标本身由插件用 Compose Canvas 绘制。
- 调用宿主 caption 控件时使用 Compose 内部 API `androidx.compose.runtime.currentComposer`（需要 `InternalComposeApi` opt-in），与宿主标题栏调用方式一致。

**为什么不直接 Hook 增益 setter**：对实现类 `com.xuncorp.pisces.\u0529` 做方法 Hook 会让宿主的 ByteBuddy 重转换因
`Duplicate method signature for ...\u0528(kotlin.coroutines.Continuation)` 失败，导致插件无法启动；因此插件改为通过反射设置增益，并在每次刷新时重新断言。

与宿主“音量平衡（ReplayGain）”的关系：插件启用时由本插件接管每曲增益；禁用或停用插件时，插件把增益归零并调用宿主的 `PlaybackService.applyReplayGain()` 让宿主恢复自己的回放增益行为。

## 安装

1. 从 [Releases](https://github.com/abbbaigei/salt-player-loudness-match/releases/latest) 下载最新的 `.spmod`，打开 **创意工坊 → 模组管理 → 导入模组**，选择该文件并确认导入。
2. 启用插件并授予权限：
   - **修改应用行为**（`class-transform`）：必需，用于 Hook 与反射。
   - **读取曲库**（`library-read`）：建议授予，作为当前歌曲元数据读取的兜底；未授予时仍然可以通过 PlaybackMonitor 工作。
3. 播放歌曲：第一首歌会成为基准，第二首开始自动对齐。
4. 若手动复制安装：把 `.spmod` 解压到
   `%APPDATA%\Salt Player for Windows\workshop\plugins\com.bluefish.spw.loudness\`（保留 `classes/`、`lib/` 结构），把插件 ID 追加到 `workshop\plugins\enabled.txt`，并在 `permissions.json` 中写入已授权的权限后重启 Salt Player。

## 隐私

插件本身不发起网络请求、不包含遥测，也不会上传曲库信息。它只在本机读取当前播放文件的音频/标签，并写入本地缓存、基准和日志；这些文件位于宿主分配的数据目录 `%APPDATA%\Salt Player for Windows\workshop\data\com.bluefish.spw.loudness\`。`library-read` 权限用于标签兜底读取，可以拒绝授予。

## 构建

- JDK 25（Eclipse Adoptium 25 测试）、Kotlin 2.4.20、Compose Multiplatform 1.13.0（compileOnly）。
- SaltUI `io.github.moriafly:salt-ui-desktop:3.1.0`、`salt-core-desktop:3.1.0`、`salt-adaptive-window-desktop:3.1.0` 与 Haze 2.2.0（`haze-jvm`、`haze-blur-jvm`、`haze-blur-materials-jvm`）为 compileOnly，运行时使用宿主自带版本。
- Workshop API / Gradle 插件：`0.1.0-dev22`（首次构建需要联网解析 JitPack）。
- 命令：在项目根目录运行 `.\gradlew.bat plugin`。
- 产物：`build/libs/plugin-com.bluefish.spw.loudness-1.0.5.spmod`。
- 独立分析探针：`.\gradlew.bat probe -PprobeArgs="<音频文件>|<音频文件>"`（验证响度算法用）。

## 测试记录

### 1.0.5 开源链接元数据

- `spmod` 构建配置新增 `PluginOpenSourceUrl`，生成的清单包含 `Plugin-Open-Source-Url: https://github.com/abbbaigei/salt-player-loudness-match`。
- 功能与 1.0.4 相同；该版本主要用于更新 Steam 创意工坊包中的元数据。已发布的 1.0.4 条目需要重新上传/更新为 1.0.5，插件菜单中的“开源链接”才会读取到该地址。

### 1.0.4 状态栏入口

- 宿主 1.20.0，Steam。
- 6 个 Hook（含新增 `titlebarEntry`）全部安装成功；日志 `hook ok: titlebarEntry`，随后 `haze source: host=true salt=false popup=false input=true`。
- 顶部状态栏图标区出现新的蓝色扬声器图标，位于原有图标组左侧；鼠标悬停/读屏描述为“响度匹配”。
- 通过程序点击图标位置后，日志依次出现 `titlebar clicked`、`panel request received`、`panel material: haze=true dark=true`，面板打开并保持毛玻璃。
- 1.0.4 安装包与安装目录中的类文件哈希一致。

### 1.0.3 毛玻璃面板

- 宿主 1.20.0，Steam；测试时宿主自身的 `multilayer_blur_effect` 设置为 `false`。
- 5 个 Hook（含新增 `backdropCapture`）全部安装成功；日志 `haze source: host=true salt=false popup=false input=true`。
- 点击徽章打开面板：日志 `panel material: haze=true dark=true`，面板成功合成。
- 打开前后的同位置截图对比：面板区域原先可读到列表文字，打开后同一区域只剩被模糊并叠加暗色底色的玻璃，列表文字不再清晰透出；面板文字、开关、按钮、圆角和描边正常。
- 面板使用 SaltUI BlurryGlass（`MaterialLayer.SubBackground`）+ Haze 2.2.0，暗色主题下的呈现为深色玻璃。

### 1.0.2 响度算法与增益（核心逻辑在 1.0.3 未改动）

脱机响度校验（48 kHz WAV，标准要求 1 kHz 立体声测试误差 ≤ ±0.1 LU）：

| 信号 | 实测 |
| --- | --- |
| 1 kHz 立体声 −20 dBFS | −20.04 LUFS |
| 1 kHz 立体声 −23 dBFS | −23.04 LUFS |
| 1 kHz 立体声 −6 dBFS | −6.04 LUFS |
| 1 kHz 单声道 −20 dBFS | −23.05 LUFS（单声道按单通道计权） |
| 静音 | 判定为无有效响度（不分析） |

宿主内（Salt Player for Windows 1.20.0，Steam）：

- 1.0.2 加载：Hooks 全部安装成功，插件持续运行，无 "Unable to start"/"fatal UI failure"。
- 基准：启动重置后当前歌曲（M4A/ALAC）成为基准，增益 0.00 dB。
- 切歌实测：基准 −15.1 LUFS，切到 −5.2 LUFS 的 FLAC 后自动施加 **−9.95 dB**（日志 `applied gain -9.95 dB`）。
- 峰值保护实测：基准 −8.3 LUFS、当前 −15.1 LUFS，理论提升 +6.8 dB，因当前曲峰值 0.72 被限制为 **+2.75 dB**。
- 格式：FLAC、MP3、M4A（ALAC）均已实测分析成功；整首 4 分钟文件分析约 0.5 秒。
- 界面：播放栏徽章显示“响度 ±X.X”；点击后宿主日志记录 `badge clicked`，SaltUI 面板成功合成；面板的“设为基准”操作成功更新了基准。

## 已知限制

- 深度适配 Salt Player for Windows **1.20.0**，依赖该版本的混淆类名/方法名；宿主升级后 Hook 目标或 setter 名称可能改变，需要更新兼容层。
- 毛玻璃面板依赖宿主 1.20.0 的主内容 Composable 调用点（`AppNavigation`）与宿主自己的 HazeState CompositionLocal；这些内部接口失效时，面板会退回半透明纯色卡片，需要更新兼容层。
- 状态栏图标依赖宿主 1.20.0 的标题栏 caption 锚点与 caption 控件；宿主更新后如果这些目标改变，图标需要更新兼容层，否则不会显示。
- 分析依赖 BASS 解码；无法解码且没有 ReplayGain/R128 标签的格式会保持 0 dB。MP4/AAC（非 ALAC）未验证。
- 标签回退只能标签↔标签比较，不能与 BASS 测量值混用。
- 测量针对歌曲文件信号，不包含宿主均衡器、音效、DAC 硬件音量等后续处理对响度的影响。
- 峰值保护开启时，为避免削波会限制提升量；关闭后可以更严格对齐，但可能产生削波。
- 同时打开多个宿主窗口（例如创作中心也是独立进程）时，共用数据文件，极端情况下会出现缓存写入竞态。
- 仅在 Steam 渠道的 Windows x64 版本上验证过。

## 参与贡献

欢迎提交 [Issue](https://github.com/abbbaigei/salt-player-loudness-match/issues) 或 Pull Request。反馈问题时请注明 Salt Player 版本、Windows 版本和日志中的相关片段（注意隐去个人信息）。

## 许可证与声明

- 本项目以 [MIT License](LICENSE) 开源。
- 本项目是非官方插件，与 Salt Player / SaltUI 的开发者无关联；相关名称与商标归其权利人所有。
- 标题栏 caption 控件的调用方式参考了 [Sakana Prism](https://github.com/abbbaigei/sakana-prism) 的实现，相关第三方许可见 [THIRD-PARTY.md](THIRD-PARTY.md)。
- 插件通过 Salt Player for Windows 1.20.0 的 Workshop Hook API 与内部接口工作；宿主升级后可能需要更新兼容层。请在遵守宿主软件用户协议的前提下使用。
