# 07 - Core 层扩展：Media3 依赖、媒体详情 DTO、图片与设置

- **完成时间**：2026-12-18
- **范围**：引入 Media3 `1.11.1` 依赖，扩展 `MediaDtos`（剧集详情、演员、Trickplay、DV/HDR/音频流属性），补充 `JellyfinApiClient.trickplayTileUrl` 与 `ImageUrlBuilder.person/backdrop`，新增 `core/settings` 持久化骨架并注册至 `AppContainer`。

## 新增 / 修改文件清单

- `gradle/libs.versions.toml`（新增 `media3 = "1.11.1"` 及 `androidx-media3-exoplayer`、`androidx-media3-ui`、`androidx-media3-datasource-okhttp`）
- `app/build.gradle.kts`（接入上述 3 个 Media3 依赖）
- `app/src/main/java/com/jmgo/jellylite/core/network/dto/MediaDtos.kt`（扩展 `BaseItemDto`、`MediaStream`，新增 `BaseItemPerson`、`NameGuidPair`、`TrickplayInfoDto`）
- `app/src/main/java/com/jmgo/jellylite/core/network/JellyfinApiClient.kt`（更新 `getItemDetail` Fields TODO，新增 `trickplayTileUrl`）
- `app/src/main/java/com/jmgo/jellylite/core/image/ImageUrlBuilder.kt`（新增 `person` 与 `backdrop` URL 拼接实现）
- `app/src/main/java/com/jmgo/jellylite/core/settings/AudioPassthroughMode.kt`
- `app/src/main/java/com/jmgo/jellylite/core/settings/DolbyVisionEngineMode.kt`
- `app/src/main/java/com/jmgo/jellylite/core/settings/PlaybackSettings.kt`
- `app/src/main/java/com/jmgo/jellylite/AppContainer.kt`（注册 `playbackSettings`）

## 与 DESIGN.md 章节对照

| DESIGN.md 章节 | 对应包 / 类 / 字段 | TODO 里程碑归属 |
| :--- | :--- | :--- |
| §1.1 播放内核 | `libs.versions.toml`、`app/build.gradle.kts`（Media3 1.11.1） | 无 TODO |
| §3.2-B 详情/演员 | `BaseItemDto`、`BaseItemPerson`、`NameGuidPair`、`JellyfinApiClient.getItemDetail` | M1 |
| §3.2-G 图片 | `ImageUrlBuilder.person`、`ImageUrlBuilder.backdrop` | 无 TODO（纯字符串模板工具直接实现） |
| §3.2-H Trickplay | `TrickplayInfoDto`、`BaseItemDto.trickplay`、`JellyfinApiClient.trickplayTileUrl` | M1 |
| §4.3 / §4.4 | `MediaStream` DV/HDR/音频字段、`AudioPassthroughMode`、`DolbyVisionEngineMode`、`PlaybackSettings` | M1 |

## 关键决策与偏差

1. **`PlaybackSettings` Flow 使用 getter**：`audioPassthroughMode` 与 `dolbyVisionEngineMode` 采用自定义 `get() = TODO(...)`，保证即使被 `AppContainer` 懒初始化也不触发未实现异常。
2. **仅引入三个最小 Media3 组件**：不引入 `media3-session`、`media3-transformer` 等无关模块，严格控制双内核包体增量。
3. **`MediaStream.audioSpatialFormat` 注记**：作为 Jellyfin 10.10 新增字段设为可空默认 `null`，老服务端或未扫描空间音频信息时兼容。

## 验证命令及结果摘要

- `. .\scripts\env.ps1; .\gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL in 1m 16s`（Exit code: `0`），Media3 `1.11.1` 解析与全部新 DTO/配置编译通过。

## 遗留 / 待定项

- `PlaybackSettings` 的 DataStore keys 与读写实现待 M1 阶段填充。
