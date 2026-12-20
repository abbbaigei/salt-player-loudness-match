# Salt Player 插件 Steam 创意工坊文案

这份文件用于在 Steam 创意工坊发布「响度匹配 Loudness Match」。标题、简短描述和详细描述已分开整理，详细描述使用 Steam 创意工坊支持的 BBCode，可以直接粘贴到对应的 Description 文本框里。

## 标题建议

- 主标题：`响度匹配 Loudness Match | Salt Player for Windows 插件`
- 如果想短一点：`响度匹配 Loudness Match`

## 简短描述（Short Description）

```text
为 Salt Player for Windows 打造的自动响度匹配插件。第一首歌定基准，后续曲目按 EBU R128 测量并自动应用回放增益，默认带峰值保护；含毛玻璃面板和状态栏快捷入口。适配 1.20.0（Windows x64），MIT 开源。
```

## 详细描述（BBCode）

```bbcode
[img]https://raw.githubusercontent.com/abbbaigei/salt-player-loudness-match/main/docs/promo-banner.png[/img]

[h1]让每一首歌，听起来一样响。[/h1]

同一张歌单里，一首歌安静得要调大音量，下一首又突然很响——「响度匹配 Loudness Match」就是为这个场景做的。

它会把本次播放的第一首歌作为响度基准，使用 EBU R128 / BS.1770-4 风格测量后续每首歌的综合响度，并自动应用回放增益。默认还会开启峰值保护，避免增益把歌曲推过削波点。

[b]当前版本：[/b]v1.0.5
[b]适用：[/b]Salt Player for Windows 1.20.0（Steam / Windows x64）
[b]开源：[/b]MIT License · 非官方插件

[h2]功能特性[/h2]
[list]
[*][b]自动对齐：[/b]第一首歌成为基准，后续歌曲自动计算并应用增益，不需要手动调音量。
[*][b]EBU R128 综合响度：[/b]按整首歌测量，而不是只看峰值或瞬时响度；包含 400 ms 分块、100 ms 步进、绝对/相对门限与 K 加权。
[*][b]峰值保护：[/b]默认开启，限制增益，避免它把歌曲峰值推过 0 dBFS（保留 0.1 dB 余量）；最大提升/衰减默认上限为 ±12 dB，可在配置里调整。
[*][b]分析缓存：[/b]按路径、文件大小、修改时间缓存结果，再次播放同一首歌时无需重新分析。
[*][b]标签兜底：[/b]无法直接解码的文件会尝试读取 ReplayGain / R128 标签；标签只和标签来源的曲目比较。
[*][b]失败退避：[/b]瞬时分析失败会稍后重试；连续失败后进入退避，不会反复卡住播放。
[/list]

[h2]界面与操作[/h2]
[list]
[*]播放栏的“响度 +X.X”徽章会显示当前应用的增益。
[*]点击播放栏徽章，或右上角状态栏里的蓝色小喇叭图标，打开毛玻璃面板。
[*]在面板中可以开关插件、开关峰值保护、调整最大提升、设为基准、清除基准或重新分析当前歌曲。
[*]宿主模组配置页也提供设为基准、清除基准、重新分析、显示状态、打开面板等按钮。
[/list]

[h2]安装与使用[/h2]
[list]
[*]在 Steam 创意工坊订阅本插件；也可以在 [url=https://github.com/abbbaigei/salt-player-loudness-match/releases/latest]GitHub Releases[/url] 下载 [code].spmod[/code] 后手动导入。
[*]打开 Salt Player → 创意工坊 → 模组管理，启用「响度匹配」。
[*]授权：需要「修改应用行为」权限；「读取曲库」权限是可选的标签兜底。
[*]播放歌曲：本次会话第一首歌默认成为响度基准（可在配置中关闭启动时重置）；之后的歌曲会自动对齐。
[/list]

[h2]兼容性与限制[/h2]
[list]
[*]目前只在 Salt Player for Windows 1.20.0（Steam / Windows x64）上实测。
[*]依赖宿主 Workshop Hook API 与内部接口，宿主升级后可能需要更新兼容层。
[*]已实测音频格式：FLAC、MP3、M4A（ALAC）；MP4/AAC（非 ALAC）尚未验证。
[*]插件不会修改音频文件；启用时接管播放器的每曲增益，停用后恢复宿主自身的增益行为。
[*]峰值保护开启时，提升幅度可能受到限制；关闭保护可以更严格地对齐，但可能出现削波。
[*]插件本身不联网、不包含遥测，也不会上传曲库信息。
[*]本插件是非官方作品，与 Salt Player 开发者无关联；相关名称与商标归其权利人所有。
[/list]

[h2]常见问题[/h2]
[b]为什么第一首歌是 0 dB？[/b]
它正在作为本次会话的基准。后续歌曲会相对它对齐。想换基准时，播放新歌后点击面板里的“设为基准”。

[b]会修改我的音乐文件吗？[/b]
不会，只改变播放时的增益；分析缓存、基准和日志保存在本机。

[b]和宿主自带的音量平衡（ReplayGain）是什么关系？[/b]
插件启用时会接管每曲增益；停用时会先把增益归零，并恢复宿主自己的回放增益行为。

[b]为什么有的歌提升幅度变小了？[/b]
峰值保护或最大提升上限正在起作用。可以在面板或配置里调整。

[h2]开源与反馈[/h2]
源码与完整文档：
[url=https://github.com/abbbaigei/salt-player-loudness-match]github.com/abbbaigei/salt-player-loudness-match[/url]

更新下载：
[url=https://github.com/abbbaigei/salt-player-loudness-match/releases/latest]GitHub Releases[/url]

在 Salt Player 的插件管理器里，也可以通过「开源链接」直接打开仓库。

[hr]
[i]Loudness Match 1.0.5 · 让每一首歌，听起来一样响。[/i]
```

## 更新说明（Change Notes，可选）

```text
v1.0.5
- 插件清单加入开源链接元数据
- 自动响度匹配、峰值保护、分析缓存与标签兜底
- 毛玻璃面板与顶部状态栏入口
```

## 标签建议

如果创意工坊支持标签，可以考虑：

`Audio`、`Utility`、`Music`、`Quality of Life`、`Loudness`

## 图片与媒体

- 建议使用 `docs/promo-banner.png` 作为创意工坊头图或预览图。
- 详细描述顶部已经用 GitHub 的 raw 图片地址引用了这张宣传图。如果 Steam 不允许外链图片，可以先把图片上传到创意工坊图片区，再把 `[img]` 里的地址换成 Steam 提供的地址。
- 如果想再加真实界面截图，建议补充状态栏图标特写和毛玻璃面板截图；发布前注意遮住账号名和个人曲库信息。

## 发布前注意

- 这份文案假设插件会发布到 Salt Player 的 Steam 创意工坊。如果暂时只在 GitHub Releases 分发，把“在 Steam 创意工坊订阅本插件”改成下载 `.spmod` 后导入即可。
- `[h1]` / `[h2]` 在 Steam 的 BBCode 中通常可用；如果某个页面不显示这些标题标签，把标题行改成 `[b]...[/b]`。
- 当前文案对应 v1.0.5。以后升级版本时，请同步修改版本号、更新说明和截图。
