# 03 - Core 层骨架与接口定义

- **完成时间**：2026-12-18
- **范围**：搭建 `JellyLiteApp`、`AppContainer`（core 部分）、`core/auth`、`core/network`（含 DTO 与 `JellyfinApiClient` 全量接口签名）、`core/cache` 与 `core/image` 骨架。业务方法体以 `TODO("M1/M2/M3: ...")` 占位，确保冷启动与框架构造路径不触发任何 TODO。

## 新增 / 修改文件清单

- `app/src/main/java/com/jmgo/jellylite/JellyLiteApp.kt`
- `app/src/main/java/com/jmgo/jellylite/AppContainer.kt`
- `app/src/main/java/com/jmgo/jellylite/core/auth/ServerConfig.kt`
- `app/src/main/java/com/jmgo/jellylite/core/auth/AuthStore.kt`
- `app/src/main/java/com/jmgo/jellylite/core/auth/AuthRepository.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/ClientInfo.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/AuthHeader.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/AuthInterceptor.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/HttpClientProvider.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/JsonProvider.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/JellyfinApiClient.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/dto/AuthDtos.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/dto/MediaDtos.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/dto/PlaybackDtos.kt`
- `app/src/main/java/com/jmgo/jellylite/core/cache/SwrCache.kt`
- `app/src/main/java/com/jmgo/jellylite/core/cache/FilterDictionaryCache.kt`
- `app/src/main/java/com/jmgo/jellylite/core/image/ImageUrlBuilder.kt`
- `app/src/main/java/com/jmgo/jellylite/core/image/JellyImageLoader.kt`

## 与 DESIGN.md 章节对照

| DESIGN.md 章节 | 对应包 / 类 | TODO 里程碑归属 |
| :--- | :--- | :--- |
| §1.2 工程分层 | `JellyLiteApp`、`AppContainer` | 无 TODO（懒加载服务定位器） |
| §2 Auth & §3.2-A | `ServerConfig`、`AuthStore`、`AuthRepository` | M1（连通检查、账密登录、Quick Connect） |
| §3.1 公共请求头 | `ClientInfo`、`AuthHeader`、`AuthInterceptor` | `AuthInterceptor` 归属 M1 |
| §3.2-B 浏览与筛选 | `ItemQuery`、`JellyfinApiClient`（Views/Resume/NextUp/Items/Filters/Search/Detail/Seasons/Episodes） | 基础浏览/详情归 M1；Filters/Search 归 M2 |
| §3.2-C 收藏与已看 | `JellyfinApiClient`（`markFavorite`/`unmarkFavorite`/`markPlayed`/`unmarkPlayed`） | M2 |
| §3.2-D 影剧直放与进度 | `JellyfinApiClient`（stream/subtitle URL + `Sessions/Playing*`）、`PlaybackDtos` | M1 |
| §3.2-E 音乐库 | `JellyfinApiClient`（`getAlbumTracks`/`audioStreamUrl`/`getLyrics`）、`LyricDto` | M3 |
| §3.2-F 直播电视 | `JellyfinApiClient`（Channels/Programs/PlaybackInfo/LiveStreamUrl/Close） | M3 |
| §2 & §3.2-G 图片与缓存 | `SwrCache`、`FilterDictionaryCache`、`ImageUrlBuilder`、`JellyImageLoader` | `SwrCache`/`JellyImageLoader` 归 M1；`FilterDictionaryCache` 归 M2 |

## 关键决策与偏差

1. **DTO 字段空安全收敛**：所有 `@Serializable` DTO 中除 `Id` 外均设为可空并附默认值，配合 `Json { ignoreUnknownKeys = true; explicitNulls = false }`，防止 Jellyfin 不同媒体类型或接口裁剪（如省略 `Overview`/`MediaStreams`）导致反序列化崩溃。
2. **`AuthStore` 采用 DataStore**：因 `androidx.security:security-crypto` 已弃用，暂用 DataStore Preferences 接口占位（Token 加密加固列为待定项）。
3. **新增 `AppContainer.kt` 与 `JellyLiteApp.kt`**：依据 DESIGN §1.2 轻三层单 Activity 架构增设手写懒加载容器，不引入 Hilt，避免启动开销。player 层成员将在步骤 4 补入 `AppContainer`。
4. **Coil3 `SingletonImageLoader` 延迟接入**：框架阶段不让 `JellyLiteApp` 实现 `SingletonImageLoader.Factory`，避免启动即触及 `JellyImageLoader.create()` 内的 `TODO`。

## 验证命令及结果摘要

- `. .\scripts\env.ps1; .\gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL in 17s`（Exit code: `0`），全部 `core` 层类、DTO `@Serializable` 生成代码与依赖引用均编译通过。

## 遗留 / 待定项

- `AccessToken` 本地存储加密策略（Keystore AES-GCM 或明文仅内网使用）待 M1 实现 `AuthStore` 前确认。
- `player` 层成员需在步骤 4 完成后注册进 `AppContainer`。
