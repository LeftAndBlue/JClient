# 05 - UI 层骨架、资源与 TV 导航外壳

- **完成时间**：2026-12-18
- **范围**：完善 `AndroidManifest.xml`（TV Leanback + 横屏 + 软键盘/导航配置）、深色无模糊 TV 主题与矢量资源、`MainActivity` 单 Activity 容器与按键分发、`ui/common` 导航/ViewBinding 基类，以及全部 9 个业务页面的 Fragment + ViewModel + 占位布局。

## 新增 / 修改文件清单

- `app/src/main/AndroidManifest.xml`（挂载 `.JellyLiteApp`、`LEANBACK_LAUNCHER`、横幅与图标、无触摸屏声明、landscape）
- `app/src/main/res/values/colors.xml`、`dimens.xml`、`themes.xml`、`strings.xml`
- `app/src/main/res/drawable/ic_launcher.xml`、`banner.xml`、`bg_focusable.xml`
- `app/src/main/res/layout/activity_main.xml`、`view_mini_player.xml`
- `app/src/main/java/com/jmgo/jellylite/ui/MainActivity.kt`
- `app/src/main/java/com/jmgo/jellylite/ui/common/KeyHandler.kt`
- `app/src/main/java/com/jmgo/jellylite/ui/common/KeyThrottle.kt`
- `app/src/main/java/com/jmgo/jellylite/ui/common/FocusMemory.kt`
- `app/src/main/java/com/jmgo/jellylite/ui/common/Navigator.kt`
- `app/src/main/java/com/jmgo/jellylite/ui/common/BaseBindingFragment.kt`
- 9 个页面（各含 `XxxFragment.kt`、`XxxViewModel.kt`、`res/layout/fragment_xxx.xml`）：
  - `ui/login/LoginFragment`、`LoginViewModel`、`fragment_login.xml`
  - `ui/home/HomeFragment`、`HomeViewModel`、`fragment_home.xml`
  - `ui/library/LibraryFragment`、`LibraryViewModel`、`fragment_library.xml`
  - `ui/detail/DetailFragment`、`DetailViewModel`、`fragment_detail.xml`
  - `ui/search/SearchFragment`、`SearchViewModel`、`fragment_search.xml`
  - `ui/music/MusicFragment`、`MusicViewModel`、`fragment_music.xml`
  - `ui/music/MusicPlayerFragment`、`MusicPlayerViewModel`、`fragment_music_player.xml`
  - `ui/livetv/LiveTvFragment`、`LiveTvViewModel`、`fragment_livetv.xml`
  - `ui/player/PlayerFragment`、`PlayerViewModel`、`fragment_player.xml`

## 与 DESIGN.md 章节对照

| DESIGN.md 章节 | 对应组件 | TODO 里程碑归属 |
| :--- | :--- | :--- |
| §1.2 单 Activity + 迷你音乐栏 | `MainActivity`、`activity_main.xml`、`view_mini_player.xml`、`Navigator`、`BaseBindingFragment` | 无 TODO（启动路径可安全运行） |
| §1.2 登录/首页/详情/播放 | `LoginFragment`、`HomeFragment`、`DetailFragment`、`PlayerFragment` | ViewModel 业务方法归 M1 |
| §1.2 媒体库/搜索 | `LibraryFragment`、`SearchFragment` | `LibraryViewModel` 含 M1/M2，`SearchViewModel` 归 M2 |
| §1.2 音乐/Live TV | `MusicFragment`、`MusicPlayerFragment`、`LiveTvFragment` | M3 |
| §5 遥控器交互与防丢焦 | `KeyHandler`、`KeyThrottle`、`FocusMemory`、`bg_focusable.xml` | `FocusMemory` 归 M1；`KeyThrottle` 归 M2 |

## 关键决策与偏差

1. **启动路径严格零 TODO**：`JellyLiteApp`、`MainActivity`、`Navigator`、`LoginFragment`、`HomeFragment` 在启动和点击「进入首页（占位）」跳转及返回键回退路径上，均不访问 `AppContainer` 中的 TODO 方法或任何 ViewModel TODO 方法，确保框架阶段可安装打开验证。
2. **焦点视觉降耗**：`bg_focusable.xml` 与 `view_mini_player.xml` 均采用纯色与半透明纯色矩形，严格规避实时高斯模糊（DESIGN §5）。
3. **无触摸屏兼容**：Manifest 声明 `android.software.leanback` 与 `android.hardware.touchscreen` 均为 `required="false"`，确保同时兼容坚果 Bonfire OS 桌面与普通 Android 调试环境。

## 验证命令及结果摘要

- `. .\scripts\env.ps1; .\gradlew.bat :app:assembleDebug --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL in 26s`（Exit code: `0`），40 actionable tasks 全部通过。

## 遗留 / 待定项

- `LoginFragment` 占位按钮仅用于导航框架验证，M1 需替换为服务器输入 + 账密 / Quick Connect 表单，并在已登录状态下冷启动直进 `HomeFragment`。
- 全局遥控器方向键 60ms 节流与焦点记忆将在 M1/M2 落地到对应列表/侧边栏容器中。
