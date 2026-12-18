# 16 - M3 Core & Player 层实现（音乐队列 + Live TV 会话 + 互斥协调）

- **完成时间**：2026-12-18
- **范围**：实现 M3 所需的全部 `core/network` 与 `player` 层能力，包含音乐专辑/流/歌词接口、Live TV 频道/EPG/PlaybackInfo/关闭直播流接口、`MusicQueue`、`MusicPlayer`、`LiveTvSession` 与 `PlaybackCoordinator` 全场景互斥。

## 新增 / 修改文件清单

### 新增单元测试
- `app/src/test/java/com/jmgo/jellylite/player/music/MusicQueueTest.kt`
- `app/src/test/java/com/jmgo/jellylite/player/livetv/LiveTvStreamUrlTest.kt`

### 修改文件
- `app/src/main/java/com/jmgo/jellylite/core/network/JellyfinUrls.kt`（新增 8 个 M3 路由构造）
- `app/src/main/java/com/jmgo/jellylite/core/network/JellyfinApiClient.kt`（实现 8 个 M3 接口）
- `app/src/main/java/com/jmgo/jellylite/player/PlaybackCoordinator.kt`（通过回调钩子实现视频 / 音乐 / 直播互斥）
- `app/src/main/java/com/jmgo/jellylite/player/music/MusicQueue.kt`
- `app/src/main/java/com/jmgo/jellylite/player/music/MusicPlayer.kt`（`vid=no` 后台队列与 EOF 自动连播）
- `app/src/main/java/com/jmgo/jellylite/player/livetv/LiveTvSession.kt`（直放/代理选流、`cache-secs=5`、异步释放旧 `LiveStreamId`）
- `app/src/main/java/com/jmgo/jellylite/AppContainer.kt`（注入 `appContext` 与 `appScope`）
- `app/src/test/java/com/jmgo/jellylite/core/network/JellyfinUrlsTest.kt`

## 关键设计与坑点落实

1. **无循环依赖互斥协调**：`PlaybackCoordinator` 通过 `onStopMusic` / `onCloseLiveTv` 回调解耦，视频、音乐、Live TV 任意切换时均能清理前态、解绑 Surface 并停掉 `ExoEngine` 或释放活跃 Tuner。
2. **切台与退出必释放 `LiveStreamId`**：`LiveTvSession.openChannel()` 先即时更新频道 UI 状态再异步 `closeLiveStream` 释放旧流，退出时 `closeCurrent()` 同步停播并释放连接数。
3. **音乐后台持续播放**：`MusicPlayer` 监听 `mpvEngine.events`，在 `PlaybackMode.MUSIC` 且自然播完（`reason == 0`）时自动按 `MusicQueue` 切换下一首。

## 验证命令及结果摘要

- `. .\scripts\env.ps1; .\gradlew.bat :app:testDebugUnitTest :app:compileDebugKotlin --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL`，`MusicQueueTest`、`LiveTvStreamUrlTest` 与 M3 `JellyfinUrlsTest` 全部通过；`core/` 与 `player/` 的 M3 `TODO` 已全部清零。
