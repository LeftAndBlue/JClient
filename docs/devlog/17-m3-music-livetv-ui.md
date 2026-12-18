# 17 - M3 UI 层实现（音乐库 / 歌词播放页 / 迷你音乐栏 / Live TV 节目单与全屏切台）

- **完成时间**：2026-12-18
- **范围**：完成 M3 全部 UI 界面与导航联调，清零全仓库 `TODO(...)` 占位符。

## 新增 / 修改文件清单

### 新增布局与适配器
- `app/src/main/res/layout/item_track.xml`、`app/src/main/java/com/jmgo/jellylite/ui/music/TrackAdapter.kt`
- `app/src/main/res/layout/item_lyric.xml`、`app/src/main/java/com/jmgo/jellylite/ui/music/LyricAdapter.kt`
- `app/src/main/res/layout/item_channel.xml`、`app/src/main/java/com/jmgo/jellylite/ui/livetv/ChannelAdapter.kt`

### 新增单元测试
- `app/src/test/java/com/jmgo/jellylite/ui/music/LyricMatcherTest.kt`（覆盖空歌词、首句前、精准匹配、句间切换、末句之后与无时间戳行跳过）

### 修改文件
- `app/src/main/res/values/strings.xml`（补充音乐、歌词、Live TV 与迷你音乐栏文案）
- `app/src/main/java/com/jmgo/jellylite/player/music/MusicPlayer.kt`（透传 `seekAbsolute` / `seekRelative`）
- `app/src/main/java/com/jmgo/jellylite/ui/common/ViewModelFactories.kt`（注册 `music`、`musicPlayer`、`liveTv` 工厂）
- `app/src/main/res/layout/view_mini_player.xml`、`app/src/main/java/com/jmgo/jellylite/ui/MainActivity.kt`（底部非抢焦迷你音乐栏，视频/音乐播放页与 Live TV 页自动隐藏）
- `app/src/main/res/layout/fragment_music.xml`、`MusicViewModel.kt`、`MusicFragment.kt`（专辑网格 / 全部曲目 / 专辑曲目浏览，支持返回键回退专辑墙）
- `app/src/main/res/layout/fragment_music_player.xml`、`MusicPlayerViewModel.kt`、`MusicPlayerFragment.kt`（封面、进度条、上/下曲、循环/随机、歌词实时高亮居中；退出页面保持后台播放）
- `app/src/main/res/layout/fragment_livetv.xml`、`LiveTvViewModel.kt`、`LiveTvFragment.kt`（6 小时 EPG 窗口、自动起播首台、全屏上下键切台 + 3 秒右上角 OSD、返回/销毁通过 `appScope` 释放 `LiveStreamId`）
- `app/src/main/res/layout/fragment_home.xml`、`HomeFragment.kt`（打通 `music` / `livetv` 媒体库入口及左侧 `正在播放` 快捷入口）
- `app/src/main/java/com/jmgo/jellylite/ui/search/SearchFragment.kt`（打通 `MusicAlbum` 与 `Audio` 搜索直达）

## 验证命令及结果摘要

- `TODO(` 扫描：`app/src/main/java` 剩余 `0` 处。
- `. .\scripts\env.ps1; .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL in 34s`，Debug APK 构建与全部 JVM 单元测试通过。
