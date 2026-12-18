# 00 - JellyLite TV 工程开发与留痕总索引

- **完成时间**：2026-12-18（v1.2 含 Git 初始化、内置更新与 Gitee Go 发布）
- **阶段结论**：已完成 [DESIGN.md](file:///c:/Job/Code/JClient/DESIGN.md) v1.2 修订、全部模块框架、**内置更新完整实现**、正式签名配置与 Gitee Go 自动发布流水线，并完成 `clean :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` 全量构建验证与签名校验。

## Devlog 文档索引

| 序号 | 模块 | 状态 | 文档链接 |
| :--- | :--- | :--- | :--- |
| 01 | 构建工具链安装（SDK / Gradle / JDK） | 已完成并验证 | [01-toolchain.md](file:///c:/Job/Code/JClient/docs/devlog/01-toolchain.md) |
| 02 | Gradle 工程与构建配置 | 已完成并验证 | [02-project-build.md](file:///c:/Job/Code/JClient/docs/devlog/02-project-build.md) |
| 03 | Core 层骨架（Auth / Network / Cache / Image） | 框架完成 / 内容待填 | [03-core-skeleton.md](file:///c:/Job/Code/JClient/docs/devlog/03-core-skeleton.md) |
| 04 | Player 层骨架（libmpv / Video / Music / LiveTV） | 框架完成 / 内容待填 | [04-player-skeleton.md](file:///c:/Job/Code/JClient/docs/devlog/04-player-skeleton.md) |
| 05 | UI 层骨架（Manifest / 资源 / 9 页面占位） | 框架完成 / 内容待填 | [05-ui-skeleton.md](file:///c:/Job/Code/JClient/docs/devlog/05-ui-skeleton.md) |
| 06 | 设计文档修订（v1.1 新需求设计） | 已完成 | [06-design-update.md](file:///c:/Job/Code/JClient/docs/devlog/06-design-update.md) |
| 07 | Core 层扩展（Media3 依赖 / 详情 DTO / 图片 / 设置） | 框架完成 / 内容待填 | [07-core-media-info.md](file:///c:/Job/Code/JClient/docs/devlog/07-core-media-info.md) |
| 08 | Player 层扩展（双内核 / 杜比能力与策略 / Trickplay） | 框架完成 / 内容待填 | [08-player-dual-engine.md](file:///c:/Job/Code/JClient/docs/devlog/08-player-dual-engine.md) |
| 09 | UI 层扩展（海报墙 / 详情演员剧集 / 预览视图 / 设置页） | 框架完成 / 内容待填 | [09-ui-poster-detail.md](file:///c:/Job/Code/JClient/docs/devlog/09-ui-poster-detail.md) |
| 10 | Git 仓库初始化与 Gitee 远端推送 | 已完成并验证 | [10-git-init.md](file:///c:/Job/Code/JClient/docs/devlog/10-git-init.md) |
| 11 | 内置更新（Gitee Releases）与 Gitee Go 发布流水线 | **已完成并验证** | [11-in-app-update-ci.md](file:///c:/Job/Code/JClient/docs/devlog/11-in-app-update-ci.md) |

## 全量模块状态与 TODO 分布

| 模块 | 当前状态 | M1 | M1/M2 | M1/M3 | M2 | M3 | 小计 |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| `core/update` & `ui/update` & `ci/` & `.workflow/` | **完整实现（含单测与 CI）** | 0 | 0 | 0 | 0 | 0 | **0** |
| `core/` 其余模块（`auth` / `settings` / `network` / `cache` / `image`） | 框架完成，待填实现 | 38 | 1 | 0 | 9 | 8 | 56 |
| `player/`（`engine` / `mpv` / `exo` / `capability` / `audio` / `trickplay` / `video` / `music` / `livetv` / `PlaybackCoordinator`） | 框架完成，待填实现 | 49 | 0 | 3 | 0 | 15 | 67 |
| `ui/` 其余模块（`common` 与业务页面 ViewModel） | 框架完成，待填实现 | 15 | 1 | 1 | 6 | 4 | 27 |
| **合计（`TODO("...")` 调用）** | **业务待按里程碑填充** | **102** | **2** | **4** | **15** | **27** | **150** |

> 另：`PosterAdapter`、`PeopleAdapter`、`EpisodeAdapter` 的 `bind()` 中各有 1 处 Coil 图片加载行内注释 `// TODO M1: ...`。

## 全量构建验证与产物

- 验证命令：`. .\scripts\env.ps1; .\gradlew.bat clean :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease --no-daemon --console=plain`
- 验证结果：`BUILD SUCCESSFUL in 1m 38s`（Exit code: `0`，99 actionable tasks），单测、R8、`lintVitalRelease` 均通过；`apksigner verify` 确认证书为 `CN=JellyLite TV, O=chenzhiming, C=CN`。
- 产物大小（`versionName=1.0.0`，`versionCode=10000`）：
  - `app/build/outputs/apk/release/app-armeabi-v7a-release.apk`：**12.46 MB**（`13,062,607` 字节）
  - `app/build/outputs/apk/release/app-arm64-v8a-release.apk`：**12.90 MB**（`13,527,381` 字节）
  - `app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk`：**21.22 MB**（`22,252,575` 字节）
  - `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`：**21.60 MB**（`22,651,677` 字节）

## 已知限制与待定项

1. **首次 Gitee Go 配置待用户完成**：需将仓库设为公开、导入 `.workflow/release.yml` 并配置 5 个保密参数后再打 `v1.0.0` 标签触发首次发版（详见 [11-in-app-update-ci.md](file:///c:/Job/Code/JClient/docs/devlog/11-in-app-update-ci.md)）。
2. **设备杜比视界（DV）能力与直通行为待实测**：坚果 N1S Pro 至臻版硬件 `video/dolby-vision` 解码支持与 Audio HAL 直通表现需 M1 上机实测确认。
3. **DV（ExoPlayer）路径无 ASS 特效**：`Media3 SubtitleView` 仅支持内封 PGS/SRT 与外挂 SRT；ASS 特效字幕片源由 `EngineSelector` 保留走 `libmpv`。
4. **Trickplay 预览依赖服务端开启**：需在 Jellyfin 10.10 后台开启 Trickplay 生成。
5. **Token 本地加密方案待定**：`AuthStore` 暂用 `datastore-preferences` 占位；`libmpv:1.1.0` 为 **GPL-3.0** 许可。

## 下一步建议（按 DESIGN §6）

1. 完成 Gitee 仓库公开与 Gitee Go 流水线参数配置并发布 `v1.0.0`。
2. 进入 **M1** 业务填充：优先实现 `DeviceMediaCapabilities`，上机验证坚果 N1S Pro 的 DV 解码器与杜比音效直通能力，随后依次落地 `core/auth`、`core/network`、首页/海报墙/详情与 `MpvEngine`/`ExoEngine`。
