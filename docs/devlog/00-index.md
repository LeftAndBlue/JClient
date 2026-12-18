# 00 - JellyLite TV 工程开发与留痕总索引

- **完成时间**：2026-12-18（M1 完整内容填充与验证完成）
- **阶段结论**：已完成 **M1** 全量业务实现（含登录、首页、5 列海报墙、详情/剧集/演员/角标、设置页诊断、`libmpv` + `Media3 ExoPlayer` 双内核播放、杜比能力检测、Trickplay 预览与播放进度上报），通过全量 22 项 JVM 单元测试与 Release R8 正式签名打包。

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

## 全量模块状态与剩余 TODO 分布

| 模块 | 当前状态 | M1 | M2 | M3 | 小计 |
| :--- | :--- | :---: | :---: | :---: | :---: |
| `core/`（`auth` / `settings` / `update` / `network` / `cache` / `image`） | **M1 已完成**（剩 M2 筛选/收藏、M3 音乐/直播 API） | 0 | 9 | 8 | 17 |
| `player/`（`engine` / `mpv` / `exo` / `capability` / `audio` / `trickplay` / `video`） | **M1 已完成**（剩 M3 音乐/直播队列与会话） | 0 | 0 | 15 | 15 |
| `ui/`（`login` / `home` / `library` / `detail` / `player` / `settings` / `update`） | **M1 已完成**（剩 M2 搜索/筛选/收藏、M3 音乐/直播页） | 0 | 6 | 4 | 10 |
| **合计（`TODO("...")` 调用）** | **M1 闭环交付，M2/M3 待后续迭代** | **0** | **15** | **27** | **42** |

## 全量构建验证与产物

- 验证命令：`. .\scripts\env.ps1; .\gradlew.bat clean :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease --no-daemon --console=plain`
- 验证结果：`BUILD SUCCESSFUL in 1m 46s`（Exit code: `0`，99 actionable tasks）。
- 单元测试：**22 / 22 通过**（9 个测试类：SwrCacheTest 3、JellyfinUrlsTest 3、PlaybackReportJsonTest 1、AbiSelectorTest 3、UpdateManifestParseTest 2、AudioSpdifTest 1、DolbyVisionInfoTest 2、EngineSelectorDecisionTest 3、TrickplayFrameLocatorTest 4；0 失败、0 跳过）。
- 签名校验：`apksigner verify --print-certs` → `V2 Signer: certificate DN: CN=JellyLite TV, O=chenzhiming, C=CN`。
- 产物大小（`versionName=1.0.0`，`versionCode=10000`）：
  - `app/build/outputs/apk/release/app-armeabi-v7a-release.apk`：**13.32 MB**（`13,966,186` 字节；较骨架阶段 `12.46 MB` 增加 `+0.86 MB`）
  - `app/build/outputs/apk/release/app-arm64-v8a-release.apk`：**13.76 MB**（`14,430,960` 字节；较骨架阶段 `12.90 MB` 增加 `+0.86 MB`）
  - `app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk`：**21.41 MB**（`22,451,723` 字节）
  - `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`：**21.79 MB**（`22,850,821` 字节）

## 已知限制与待定项

1. **mpv 字体需上机微调**：`/system/fonts` + `Noto Sans CJK SC` 依赖坚果 Bonfire OS 系统字体命名，若 ASS 字幕出现方块需实机调整或打包轻量兜底字体。
2. **Exo `DECODE` 模式与硬件直通行为待实测**：Media3 `DefaultAudioSink` 禁用直通在部分固件上的实际输出及 MT9669 Audio HAL 透传表现需上机验证。
3. **设备杜比视界（DV）与直通能力未知**：需上机进入设置页查看 `DeviceMediaCapabilities.summary()` 诊断结果并实测 DV 片源选核与 P5 提示。
4. **Trickplay 预览依赖服务端开启**：需在 Jellyfin 10.10 后台开启 Trickplay 生成，否则仅显示进度条时间轴。
5. **Gitee Go 参数待配置**：自动发版前需完成 [11-in-app-update-ci.md](file:///c:/Job/Code/JClient/docs/devlog/11-in-app-update-ci.md) 所列 5 项保密参数配置与仓库公开设置。

## 下一步建议

1. 执行 `. .\scripts\adb-install.ps1 -Ip <投影IP>` 推送 `app-armeabi-v7a-release.apk` 至坚果 N1S Pro 完成 [14-m1-ui.md](file:///c:/Job/Code/JClient/docs/devlog/14-m1-ui.md) 上机验证清单。
2. 配置好 Gitee Go 后打 `v1.0.0` 标签发布首个正式版；实机反馈稳定后，继续推进 **M2**（筛选、排序、收藏/已看、搜索）与 **M3**（音乐库、Live TV）。
