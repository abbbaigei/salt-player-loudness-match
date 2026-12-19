# 响度匹配 Loudness Match — 宣传文案

> 让每一首歌，听起来一样响。

![Loudness Match 宣传图](docs/promo-banner.png)

GitHub 仓库：<https://github.com/abbbaigei/salt-player-loudness-match>  
最新版下载：<https://github.com/abbbaigei/salt-player-loudness-match/releases/latest>  
许可证：MIT

## 一句话版

Salt Player for Windows 的「响度匹配」插件：把第一首歌的响度作为基准，自动让后续每首歌听起来一样大声；EBU R128 测量、峰值保护、毛玻璃面板和状态栏快捷入口，MIT 开源。

## 短文案（动态 / 朋友圈 / 群聊）

你也有歌单音量忽大忽小的烦恼吗？

Salt Player for Windows 的「响度匹配」插件开源了。第一首歌自动成为响度基准，后面的歌一首首对齐：EBU R128 综合响度测量、自动回放增益、峰值保护默认开启，避免增益导致削波；再加一个毛玻璃面板和右上角状态栏小喇叭。

适配 Salt Player for Windows 1.20.0（Steam / Windows x64），MIT 许可。

下载与源码：<https://github.com/abbbaigei/salt-player-loudness-match/releases/latest>

#SaltPlayer #SPW #响度匹配 #音乐播放器 #开源

## 长文案（B站专栏 / 论坛 / 公众号）

**标题建议：歌单音量终于统一了——Salt Player 响度匹配插件开源**

同一张歌单里，一首歌安静得要把音量调到 80%，下一首又突然把人吓一跳。自动响度匹配，就是为这个场景做的。

「响度匹配 Loudness Match」是一个为 Salt Player for Windows 打造的开源插件。它把本次播放的第一首歌作为基准，用 EBU R128 / BS.1770-4 测量后续每首歌的综合响度（LUFS），然后自动把差值作为回放增益应用到播放器。比基准响的歌会被压低，比基准轻的歌会被提升。

它主要做这些事：

- **自动对齐**：无需手动调参，第一首歌定基准，后面的歌自动跟随。
- **按整首歌测量**：400 ms 分块、100 ms 步进，带绝对门限、相对门限、K 加权与 5.1 声道权重。
- **峰值保护**：默认开启，把增益限制在不会导致削波的范围内；最大提升/衰减默认都是 12 dB，可调整。
- **测量缓存**：按路径、文件大小、修改时间缓存，再次播放同一首歌时立即完成。
- **标签兜底**：BASS 无法解码的文件会尝试读取 ReplayGain / R128 标签，标签来源只和标签来源比较。
- **好看的界面**：SaltUI BlurryGlass 毛玻璃面板、播放栏响度徽章、右上角状态栏快捷入口，还有模组配置页。

目前已实测的格式包括 FLAC、MP3 和 M4A（ALAC）；首次公开版本仅适配 **Salt Player for Windows 1.20.0（Steam，Windows x64）**。它是一个非官方插件，依赖宿主的 Workshop Hook 与内部接口，宿主升级后可能需要更新兼容层。

安装很简单：

1. 从 Releases 下载最新的 `.spmod`。
2. 打开 Salt Player 的 **创意工坊 → 模组管理 → 导入模组**，选择该文件。
3. 启用插件并授予「修改应用行为」权限（必需）；「读取曲库」权限可选，用于标签兜底。
4. 开始播放，第一首歌就是基准。

项目以 MIT License 开源，欢迎提交 Issue、PR，也欢迎分享你的使用反馈。

GitHub 仓库：<https://github.com/abbbaigei/salt-player-loudness-match>  
下载最新版：<https://github.com/abbbaigei/salt-player-loudness-match/releases/latest>

## English blurb

Loudness Match is an unofficial, MIT-licensed plugin for Salt Player for Windows. It measures EBU R128 integrated loudness per track and applies a replay-gain offset relative to the first track of the session. Peak protection, loudness caching, tag fallback, a frosted-glass settings panel and a title-bar shortcut are included. Tested on Salt Player for Windows 1.20.0 (Steam, Windows x64).

## 配图建议

仓库已附带一张 16:9 宣传图：`docs/promo-banner.png`，可直接作为帖子头图（源文件为 `docs/promo-banner.html`）。如果还要放真实界面截图，建议补充状态栏图标特写和毛玻璃面板截图；截图前注意遮住账号名和个人曲库信息。
