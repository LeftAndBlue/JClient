# 13 - M1 Player 层业务实现（双内核 / 杜比 / Trickplay / 上报）

- **完成时间**：2026-12-18
- **范围**：实现 M1 所需的全部 `player` 层模块，包括 `DeviceMediaCapabilities`、`DolbyVisionInfo`、`AudioOutputPolicy`、`EngineSelector`、`MpvEngine`、`ExoEngine`、`TrickplayFrameLocator`、`TrickplayRepository`、`PlaybackReporter`、`VideoPlaybackController` 与 `PlaybackCoordinator`（M1 部分），并新增 4 组单元测试。

## 新增 / 修改文件清单

### 新增单元测试
- `app/src/test/java/com/jmgo/jellylite/player/trickplay/TrickplayFrameLocatorTest.kt`
- `app/src/test/java/com/jmgo/jellylite/player/capability/DolbyVisionInfoTest.kt`
- `app/src/test/java/com/jmgo/jellylite/player/engine/EngineSelectorDecisionTest.kt`
- `app/src/test/java/com/jmgo/jellylite/player/audio/AudioSpdifTest.kt`

### 修改文件
- `app/src/main/java/com/jmgo/jellylite/player/capability/DeviceMediaCapabilities.kt`
- `app/src/main/java/com/jmgo/jellylite/player/capability/DolbyVisionInfo.kt`
- `app/src/main/java/com/jmgo/jellylite/player/audio/AudioOutputPolicy.kt`
- `app/src/main/java/com/jmgo/jellylite/player/engine/EngineSelector.kt`
- `app/src/main/java/com/jmgo/jellylite/player/mpv/MpvEngine.kt`
- `app/src/main/java/com/jmgo/jellylite/player/exo/ExoEngine.kt`
- `app/src/main/java/com/jmgo/jellylite/player/trickplay/TrickplayFrameLocator.kt`
- `app/src/main/java/com/jmgo/jellylite/player/trickplay/TrickplayRepository.kt`
- `app/src/main/java/com/jmgo/jellylite/player/video/PlaybackReporter.kt`
- `app/src/main/java/com/jmgo/jellylite/player/video/VideoPlaybackController.kt`
- `app/src/main/java/com/jmgo/jellylite/player/PlaybackCoordinator.kt`
- `app/src/main/java/com/jmgo/jellylite/AppContainer.kt`

## 关键设计与坑点落实

1. **mpv 头与外挂字幕时机**：`VideoPlaybackController` 仅通过 `http-header-fields` 传递不含逗号的 `X-Emby-Token`；`MpvEngine` 在收到 `MPV_EVENT_FILE_LOADED` 后才挂载 `pendingSubtitles` 并重置 `start=none`。
2. **`MPVLib.create()` 空安全**：`dev.jdtech.mpv:libmpv:1.1.0` 的 `MPVLib.create()` 返回可空 `MPVLib?`，已在 `ensureInitialized` 中判空抛错并保持全局单实例复用。
3. **ExoPlayer 直通控制（Media3 1.11.1）**：通过覆写 `DefaultRenderersFactory.buildAudioSink` 在 `passthroughEnabled=false` 时注入 `AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES` 的 `DefaultAudioSink` 限制仅输出 PCM；`ExoEngine` 全部调用约束于主线程。
4. **M3 边界**：`MusicPlayer`、`LiveTvSession` 与 `PlaybackCoordinator.prepareForMusic/prepareForLiveTv` 保留 M3 `TODO`，`prepareForVideo()` 不触及任何 M3 代码。

## 验证命令及结果摘要

- `. .\scripts\env.ps1; .\gradlew.bat :app:testDebugUnitTest :app:compileDebugKotlin --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL`，`TrickplayFrameLocatorTest`、`DolbyVisionInfoTest`、`EngineSelectorDecisionTest`、`AudioSpdifTest` 及此前全部单测均通过。
