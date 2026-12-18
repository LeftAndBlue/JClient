# 00 - JellyLite TV 框架搭建总览与开发留痕索引

- **完成时间**：2026-12-18（v1.1 扩展完成）
- **阶段结论**：已完成 [DESIGN.md](file:///c:/Job/Code/JClient/DESIGN.md) v1.1 修订及全量 `core` / `player` / `ui` 骨架扩展（含海报墙、剧集详情与演员、Trickplay 预览、杜比视界双内核与杜比音效直通），`clean :app:assembleDebug :app:assembleRelease`（含 R8 与 `lintVitalRelease`）构建通过。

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

## 全量模块状态与 TODO 分布

| 模块 | 当前状态 | M1 | M1/M2 | M1/M3 | M2 | M3 | 小计 |
| :--- | :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| `core/`（`auth` / `settings` / `network` / `cache` / `image`） | 框架完成，待填实现 | 38 | 1 | 0 | 9 | 8 | 56 |
| `player/`（`engine` / `mpv` / `exo` / `capability` / `audio` / `trickplay` / `video` / `music` / `livetv` / `PlaybackCoordinator`） | 框架完成，待填实现 | 49 | 0 | 3 | 0 | 15 | 67 |
| `ui/`（`common` 与 10 个页面 ViewModel） | 框架完成，待填实现 | 15 | 1 | 1 | 6 | 4 | 27 |
| **合计（`TODO("...")` 调用）** | **只搭框架阶段** | **102** | **2** | **4** | **15** | **27** | **150** |

> 另：`PosterAdapter`、`PeopleAdapter`、`EpisodeAdapter` 的 `bind()` 中各有 1 处 Coil 图片加载行内注释 `// TODO M1: ...`（未用 `TODO()` 函数调用，以免渲染时抛异常）。

## 全量构建验证与产物

- 验证命令：`. .\scripts\env.ps1; .\gradlew.bat clean :app:assembleDebug :app:assembleRelease --no-daemon --console=plain`
- 验证结果：`BUILD SUCCESSFUL in 1m 16s`（Exit code: `0`，92 actionable tasks），Release `minifyReleaseWithR8` 与 `lintVitalRelease` 零报错。
- 产物大小（含与上一轮单 `libmpv` 框架的对比）：
  - `app/build/outputs/apk/release/app-armeabi-v7a-release.apk`：**12.26 MB**（`12,859,907` 字节；上一轮 `12.24 MB`，纯骨架 R8 裁剪后增量约 `+0.02 MB`）
  - `app/build/outputs/apk/release/app-arm64-v8a-release.apk`：**12.71 MB**（`13,324,685` 字节；上一轮 `12.68 MB`，纯骨架 R8 裁剪后增量约 `+0.03 MB`）
  - `app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk`：**21.18 MB**（`22,211,257` 字节；上一轮 `18.18 MB`，未裁剪下 Media3 增量 `+3.00 MB`）
  - `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`：**21.56 MB**（`22,610,355` 字节；上一轮 `18.56 MB`，未裁剪下 Media3 增量 `+3.00 MB`）

## 与 DESIGN.md 的已知偏差、限制与待定项

1. **设备杜比视界（DV）能力未知**：坚果 N1S Pro 至臻版公开资料未明确是否向第三方开放 `video/dolby-vision` 硬解；需在 M1 上机运行 `DeviceMediaCapabilities` 实测确认。
2. **DV（ExoPlayer）路径无 ASS 特效**：`Media3 SubtitleView` 仅支持内封 PGS/SRT 与外挂 SRT，ASS 字幕仅渲染纯文本；需要特效字幕的动漫等片源由 `EngineSelector` 保留走 `libmpv`。
3. **杜比音效直通行为待实测**：MT9669 Audio HAL 对 AC3/E-AC3/E-AC3-JOC/TrueHD 直通及 HDMI ARC/eARC 透传的具体表现需上机验证。
4. **Trickplay 预览依赖服务端配置**：进度条预览图要求 Jellyfin 10.10 服务端开启 Trickplay 生成；未生成或未开启时需静默回退为仅显示时间轴进度条。
5. **Token 本地加密与 Release 正式签名待定**：`AuthStore` 暂用 `datastore-preferences` 占位；`release` 暂用 debug 签名；`libmpv:1.1.0` 为 **GPL-3.0** 许可。

## 下一步建议（按 DESIGN §6）

进入 **M1** 内容填充阶段，建议优先顺序：
1. **优先实现 `DeviceMediaCapabilities`**：首次上机测试即可直观确认投影仪是否支持 `video/dolby-vision` 解码器及各杜比音频格式的直通能力。
2. 实现 `core/auth`、`core/settings`、`core/network` 与 `core/image`。
3. 实现登录、首页海报行、媒体库海报墙、详情页（剧集/演员/角标）与设置页。
4. 落地 `EngineSelector` + `MpvEngine` + `ExoEngine` + `AudioOutputPolicy` + `TrickplayRepository`，并无线推送上机实测。
