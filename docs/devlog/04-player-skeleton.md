# 04 - Player 层骨架与媒体内核封装

- **完成时间**：2026-12-18
- **范围**：搭建 `player/mpv`（`libmpv` 1.1.0 实例封装与 MT9669 调优参数常量）、`player/video`、`player/music`、`player/livetv`、`PlaybackCoordinator`，并完成 `AppContainer` 中的懒加载服务注册。

## 新增 / 修改文件清单

- `app/src/main/java/com/jmgo/jellylite/player/mpv/PlaybackMode.kt`
- `app/src/main/java/com/jmgo/jellylite/player/mpv/MpvOptions.kt`
- `app/src/main/java/com/jmgo/jellylite/player/mpv/MpvState.kt`
- `app/src/main/java/com/jmgo/jellylite/player/mpv/MpvEngineEvent.kt`
- `app/src/main/java/com/jmgo/jellylite/player/mpv/MpvEventBridge.kt`
- `app/src/main/java/com/jmgo/jellylite/player/mpv/MpvEngine.kt`
- `app/src/main/java/com/jmgo/jellylite/player/video/PlaybackReporter.kt`
- `app/src/main/java/com/jmgo/jellylite/player/video/VideoPlaybackController.kt`
- `app/src/main/java/com/jmgo/jellylite/player/music/MusicQueue.kt`（含 `RepeatMode`）
- `app/src/main/java/com/jmgo/jellylite/player/music/MusicPlayer.kt`
- `app/src/main/java/com/jmgo/jellylite/player/livetv/LiveTvSession.kt`
- `app/src/main/java/com/jmgo/jellylite/player/PlaybackCoordinator.kt`
- `app/src/main/java/com/jmgo/jellylite/AppContainer.kt`（补全 player 层懒加载实例注册）

## 与 DESIGN.md 章节对照

| DESIGN.md 章节 | 对应包 / 类 | TODO 里程碑归属 |
| :--- | :--- | :--- |
| §1.1 & §4.1 | `MpvOptions`、`MpvEngine`（`dev.jdtech.mpv.MPVLib`） | `MpvOptions` 已直接填入全量默认值；`MpvEngine` 视频部分归 M1，模式切换含 M3 |
| §4.2 三种场景复用 | `PlaybackMode`、`MpvState`、`MpvEngineEvent`、`MpvEventBridge` | 框架结构完备（无 TODO，仅回调转发） |
| §2 Video & §3.2-D | `VideoPlaybackController`、`PlaybackReporter` | M1 |
| §2 Music & §3.2-E | `RepeatMode`、`MusicQueue`、`MusicPlayer` | M3 |
| §2 Live TV & §3.2-F | `LiveTvSession` | M3（KDoc 明确标注切台/退出必须释放 `LiveStreamId`） |
| §4.2 坑点 3 | `PlaybackCoordinator` | 视频与通用停播归 M1，音乐/直播互斥逻辑归 M3 |

## 关键决策与偏差

1. **新增 `PlaybackCoordinator.kt`**：DESIGN §1.2 目录树未单独列出该文件，依据 DESIGN §4.2 坑点 3（视频/直播前停音乐、音乐前关直播）抽离独立协调器，避免 `VideoPlaybackController`、`MusicPlayer`、`LiveTvSession` 三者循环引用。
2. **`MpvOptions` 直接落地**：DESIGN §4.1 给出的 `hwdec`、`vo`、`gpu-context`、`opengl-es`、`sub-*`、`cache*`、`demuxer-*`、`ao` 属于既定默认参数，已在 `MpvOptions.defaults` 中按配置表写全。
3. **适配 `libmpv:1.1.0` 实例 API**：`MpvEngine` 通过 `dev.jdtech.mpv.MPVLib` 实例方法调用，而非旧版静态 JNI 封装；在 KDoc 中强制约束切集/切台/切歌期间不 `destroy()` 重建实例。

## 验证命令及结果摘要

- `. .\scripts\env.ps1; .\gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL in 15s`（Exit code: `0`），`dev.jdtech.mpv.MPVLib` 与全部 `player` 层类、View/Coroutine 签名编译通过。

## 遗留 / 待定项

- `MpvEngine` 在 M1 实现时，需确认系统是否内置可用中文字体（`NotoSansCJK`）或补充打包轻量兜底字体以防 ASS 特效字幕方块乱码（DESIGN §4.2 坑点 2）。
- MT9669 实机硬解（`mediacodec,mediacodec-copy`）与 4K HEVC/ASS 渲染表现待 M1 阶段上机实测微调。
