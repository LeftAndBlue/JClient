# 00 - JellyLite TV 工程开发与留痕总索引

- **完成时间**：2026-12-18（M1 / M2 / M3 全量功能开发与构建验证完成）
- **阶段结论**：已完成 **M1 + M2 + M3** 全部规划功能，全仓库 `app/src/main/java` 下 `TODO(...)` 已清零（0 处），通过全量 14 类 40 项 JVM 单元测试与 `clean` Debug / Release R8 分包正式签名验证。

## Devlog 文档索引

| 序号 | 模块 | 状态 | 文档链接 |
| :--- | :--- | :--- | :--- |
| 01 | 构建工具链安装（SDK / Gradle / JDK） | 已完成并验证 | [01-toolchain.md](file:///c:/Job/Code/JClient/docs/devlog/01-toolchain.md) |
| 02 | Gradle 工程与构建配置 | 已完成并验证 | [02-project-build.md](file:///c:/Job/Code/JClient/docs/devlog/02-project-build.md) |
| 03 | Core 层骨架（Auth / Network / Cache / Image） | 已升级至 M1 | [03-core-skeleton.md](file:///c:/Job/Code/JClient/docs/devlog/03-core-skeleton.md) |
| 04 | Player 层骨架（libmpv / Video / Music / LiveTV） | 已升级至 M1 | [04-player-skeleton.md](file:///c:/Job/Code/JClient/docs/devlog/04-player-skeleton.md) |
| 05 | UI 层骨架（Manifest / 资源 / 9 页面占位） | 已升级至 M1 | [05-ui-skeleton.md](file:///c:/Job/Code/JClient/docs/devlog/05-ui-skeleton.md) |
| 06 | 设计文档修订（v1.1 新需求设计） | 已完成 | [06-design-update.md](file:///c:/Job/Code/JClient/docs/devlog/06-design-update.md) |
| 07 | Core 层扩展（Media3 依赖 / 详情 DTO / 图片 / 设置） | 已升级至 M1 | [07-core-media-info.md](file:///c:/Job/Code/JClient/docs/devlog/07-core-media-info.md) |
| 08 | Player 层扩展（双内核 / 杜比能力与策略 / Trickplay） | 已升级至 M1 | [08-player-dual-engine.md](file:///c:/Job/Code/JClient/docs/devlog/08-player-dual-engine.md) |
| 09 | UI 层扩展（海报墙 / 详情演员剧集 / 预览视图 / 设置页） | 已升级至 M1 | [09-ui-poster-detail.md](file:///c:/Job/Code/JClient/docs/devlog/09-ui-poster-detail.md) |
| 10 | Git 仓库初始化与 Gitee 远端推送 | 已完成并验证 | [10-git-init.md](file:///c:/Job/Code/JClient/docs/devlog/10-git-init.md) |
| 11 | 内置更新（Gitee Releases）与 Gitee Go 发布流水线 | **已完成并验证** | [11-in-app-update-ci.md](file:///c:/Job/Code/JClient/docs/devlog/11-in-app-update-ci.md) |
| 12 | M1 Core 层业务实现（加密会话 / API / SWR / Coil / 设置） | **已完成并验证** | [12-m1-core.md](file:///c:/Job/Code/JClient/docs/devlog/12-m1-core.md) |
| 13 | M1 Player 层业务实现（双内核 / 杜比 / Trickplay / 上报） | **已完成并验证** | [13-m1-player.md](file:///c:/Job/Code/JClient/docs/devlog/13-m1-player.md) |
| 14 | M1 UI 层业务实现（登录 / 首页 / 海报墙 / 详情 / 播放 / 设置） | **已完成并验证** | [14-m1-ui.md](file:///c:/Job/Code/JClient/docs/devlog/14-m1-ui.md) |
| 15 | M2 业务实现（筛选排序 / 收藏已看 / 搜索 / 按键节流） | **已完成并验证** | [15-m2-filter-favorite-search.md](file:///c:/Job/Code/JClient/docs/devlog/15-m2-filter-favorite-search.md) |
| 16 | M3 Core & Player 层实现（音乐队列 / Live TV 会话 / 互斥协调） | **已完成并验证** | [16-m3-music-livetv-player.md](file:///c:/Job/Code/JClient/docs/devlog/16-m3-music-livetv-player.md) |
| 17 | M3 UI 层实现（音乐库 / 歌词播放页 / 迷你栏 / Live TV EPG 与切台） | **已完成并验证** | [17-m3-music-livetv-ui.md](file:///c:/Job/Code/JClient/docs/devlog/17-m3-music-livetv-ui.md) |
| 18 | UI 改版：B 站风格（浅色/深色跟随系统、首页分类 Tab、去左侧栏） | **已完成并验证** | [18-ui-redesign-bilibili.md](file:///c:/Job/Code/JClient/docs/devlog/18-ui-redesign-bilibili.md) |

## 全量模块状态与剩余 TODO 分布

| 模块 | 当前状态 | M1 | M2 | M3 | 小计 |
| :--- | :--- | :---: | :---: | :---: | :---: |
| `core/`（`auth` / `settings` / `update` / `network` / `cache` / `image`） | **M1–M3 已完成** | 0 | 0 | 0 | 0 |
| `player/`（`engine` / `mpv` / `exo` / `capability` / `audio` / `trickplay` / `video` / `music` / `livetv`） | **M1–M3 已完成** | 0 | 0 | 0 | 0 |
| `ui/`（`login` / `home` / `library` / `detail` / `search` / `player` / `music` / `livetv` / `settings` / `update`） | **M1–M3 已完成** | 0 | 0 | 0 | 0 |
| **合计（`TODO("...")` 调用）** | **M1–M3 全量交付清零** | **0** | **0** | **0** | **0** |

## 全量构建验证与产物

- 验证命令：`. .\scripts\env.ps1; .\gradlew.bat clean :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease --no-daemon --console=plain`
- 验证结果：`BUILD SUCCESSFUL in 1m 50s`（99 actionable tasks）。
- 单元测试：**40 / 40 通过**（14 个测试类，0 失败、0 错误、0 跳过）：
  - `SwrCacheTest` (3)、`JellyfinUrlsTest` (5)、`PlaybackReportJsonTest` (1)、`AbiSelectorTest` (3)、`UpdateManifestParseTest` (2)、`AudioSpdifTest` (1)、`DolbyVisionInfoTest` (2)、`EngineSelectorDecisionTest` (3)、`LiveTvStreamUrlTest` (2)、`MusicQueueTest` (3)、`TrickplayFrameLocatorTest` (4)、`KeyThrottleTest` (2)、`LibraryFilterStateTest` (3)、`LyricMatcherTest` (6)。
- 签名校验：`apksigner.bat verify --print-certs` 两个 Release APK 均通过 → `Signer #1 certificate DN: CN=JellyLite TV, O=chenzhiming, C=CN`。
- 产物大小（`versionName=1.0.0`，`versionCode=10000`）：
  - `app/build/outputs/apk/release/app-armeabi-v7a-release.apk`：**13.39 MB**（`14,040,318` 字节）
  - `app/build/outputs/apk/release/app-arm64-v8a-release.apk`：**13.83 MB**（`14,505,096` 字节）
  - `app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk`：**21.55 MB**（`22,592,938` 字节）
  - `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`：**21.93 MB**（`22,992,040` 字节）

## 已知限制与待定项（待真机实测验证）

1. **mpv 字体需上机微调**：`/system/fonts` + `Noto Sans CJK SC` 依赖坚果 Bonfire OS 系统字体命名，若 ASS 字幕出现方块需实机调整或打包轻量兜底字体。
2. **Exo `DECODE` 模式与硬件直通行为待实测**：Media3 `DefaultAudioSink` 禁用直通在部分固件上的实际输出及 MT9669 Audio HAL 透传表现需上机验证。
3. **设备杜比视界（DV）与直通能力未知**：需上机进入设置页查看 `DeviceMediaCapabilities.summary()` 诊断结果并实测 DV 片源选核与 P5 提示。
4. **Trickplay / Lyrics / Live TV 服务端联调**：依赖 Jellyfin 10.10 后台开启 Trickplay、歌词插件与 Live TV Tuner。
5. **Gitee Go 参数待配置**：自动发版前需完成 [11-in-app-update-ci.md](file:///c:/Job/Code/JClient/docs/devlog/11-in-app-update-ci.md) 所列 5 项保密参数配置与仓库公开设置。
