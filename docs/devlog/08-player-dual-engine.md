# 08 - Player 层扩展：双内核抽象、杜比视界/音效与 Trickplay

- **完成时间**：2026-12-18
- **范围**：抽象统一 `PlaybackEngine` 接口并迁移共享状态类型，接入 Media3 `ExoEngine`（仅 DV），新增 `DeviceMediaCapabilities`、`AudioOutputPolicy`、`EngineSelector`、`TrickplayRepository`/`TrickplayFrameLocator`，并同步调整 `PlaybackCoordinator`、`VideoPlaybackController` 与 `AppContainer`。

## 新增 / 修改 / 删除文件清单

### 迁移与改名
| 原路径与类名 | 新路径与类名 | 变更原因 |
| :--- | :--- | :--- |
| `player/mpv/MpvState.kt` (`MpvState`, `MpvTrack`) | `player/engine/EngineState.kt` (`EngineState`, `EngineTrack`) | 双内核共用统一状态模型 |
| `player/mpv/MpvEngineEvent.kt` (`MpvEngineEvent`) | `player/engine/EngineEvent.kt` (`EngineEvent`) | 双内核共用统一事件流 |
| `player/mpv/PlaybackMode.kt` (`PlaybackMode`) | `player/engine/PlaybackMode.kt` (`PlaybackMode`) | 上移至通用抽象包 |

### 新增文件
- `app/src/main/java/com/jmgo/jellylite/player/engine/EngineKind.kt`
- `app/src/main/java/com/jmgo/jellylite/player/engine/PlaybackRequest.kt`（含 `ExternalSubtitle`）
- `app/src/main/java/com/jmgo/jellylite/player/engine/PlaybackEngine.kt`
- `app/src/main/java/com/jmgo/jellylite/player/engine/EngineSelector.kt`（含 `EngineChoice`）
- `app/src/main/java/com/jmgo/jellylite/player/exo/ExoEngine.kt`
- `app/src/main/java/com/jmgo/jellylite/player/capability/DolbyAudioFormat.kt`
- `app/src/main/java/com/jmgo/jellylite/player/capability/DolbyVisionInfo.kt`
- `app/src/main/java/com/jmgo/jellylite/player/capability/DeviceMediaCapabilities.kt`
- `app/src/main/java/com/jmgo/jellylite/player/audio/AudioOutputPolicy.kt`（含 `AudioOutputDecision`）
- `app/src/main/java/com/jmgo/jellylite/player/trickplay/TrickplayFrame.kt`
- `app/src/main/java/com/jmgo/jellylite/player/trickplay/TrickplayFrameLocator.kt`
- `app/src/main/java/com/jmgo/jellylite/player/trickplay/TrickplayRepository.kt`

### 修改文件
- `app/src/main/java/com/jmgo/jellylite/player/mpv/MpvOptions.kt`（新增 `AUDIO_SPDIF = "audio-spdif"`）
- `app/src/main/java/com/jmgo/jellylite/player/mpv/MpvEngine.kt`（实现 `PlaybackEngine` 接口，新增 `load(PlaybackRequest)`，保留 `setMode`/`loadFile`/`addSubtitle` 专用方法）
- `app/src/main/java/com/jmgo/jellylite/player/PlaybackCoordinator.kt`（注入 `MpvEngine` 与 `ExoEngine` 管理互斥）
- `app/src/main/java/com/jmgo/jellylite/player/video/VideoPlaybackController.kt`（改经 `EngineSelector` 与 `AudioOutputPolicy` 选核与起播）
- `app/src/main/java/com/jmgo/jellylite/AppContainer.kt`（注册新增能力检测、音频策略、ExoEngine、EngineSelector 与 TrickplayRepository）

## 与 DESIGN.md 章节对照

| DESIGN.md 章节 | 对应组件 | TODO 里程碑归属 |
| :--- | :--- | :--- |
| §1.1 & §4.3 统一内核抽象 | `PlaybackEngine`、`EngineKind`、`EngineState`、`EngineEvent`、`PlaybackRequest` | 无 TODO（纯接口与状态定义） |
| §4.3 杜比视界双内核 | `ExoEngine`、`DolbyVisionInfo`、`EngineSelector`、`DeviceMediaCapabilities` | M1 |
| §4.4 杜比音效直通 | `DolbyAudioFormat`、`AudioOutputPolicy`、`MpvOptions.AUDIO_SPDIF` | M1 |
| §3.2-H Trickplay | `TrickplayFrame`、`TrickplayFrameLocator`、`TrickplayRepository` | M1 |
| §4.2-3 & §4.3 互斥 | `PlaybackCoordinator`、`VideoPlaybackController` | M1（视频）+ M3（音乐/直播互斥） |

## 关键决策与偏差

1. **`ExoEngine` 标注类级 `@OptIn(UnstableApi::class)`**：使用 `androidx.annotation.OptIn` 覆盖 Media3 标记为 `@UnstableApi` 的 `OkHttpDataSource` 与 `SubtitleView`，防止 Release `lintVitalRelease` 报错。
2. **`MusicPlayer` 与 `LiveTvSession` 保持直连 `MpvEngine`**：按 DESIGN §1.1 与 §4.2，音乐无损直放（`vid=no`）与直播流无需 DV 切换，仍保留直接注入 `MpvEngine` 以避免无谓抽象。
3. **验证旧符号清理**：删除 `player/mpv` 下 3 个已迁移文件后，全仓搜索确认旧符号残留数为 0。

## 验证命令及结果摘要

- `Select-String -Pattern 'MpvState|MpvTrack|MpvEngineEvent|player\.mpv\.PlaybackMode'` → `Residual count: 0`
- `. .\scripts\env.ps1; .\gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL in 19s`（Exit code: `0`），`ExoPlayer`、`OkHttpDataSource`、`SubtitleView` 与 `MpvEngine` 接口实现均编译通过。

## 遗留 / 待定项

- `DeviceMediaCapabilities` 应在 M1 最早落地，上机实测 N1S Pro 至臻版的 `video/dolby-vision` 解码器与 `AudioTrack.isDirectPlaybackSupported` 返回值。
