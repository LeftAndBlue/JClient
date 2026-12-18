# 12 - M1 Core 层业务实现

- **完成时间**：2026-12-18
- **范围**：实现 M1 所需的全部 `core` 层模块，包括 Keystore AES-256-GCM Token 加密存储、Jellyfin URL 构造与 REST 客户端、OkHttp 认证拦截器、纯 JVM SWR 缓存、Coil 3 全局加载器、DataStore 播放设置及配套 JVM 单元测试。

## 新增 / 修改文件清单

### 新增文件
- `app/src/main/java/com/jmgo/jellylite/core/auth/TokenCipher.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/JellyfinApiException.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/JellyfinUrls.kt`
- `app/src/test/java/com/jmgo/jellylite/core/network/JellyfinUrlsTest.kt`
- `app/src/test/java/com/jmgo/jellylite/core/cache/SwrCacheTest.kt`
- `app/src/test/java/com/jmgo/jellylite/core/network/PlaybackReportJsonTest.kt`

### 修改文件
- `gradle/libs.versions.toml`、`app/build.gradle.kts`（新增 `kotlinx-coroutines-test:1.11.0`）
- `app/src/main/java/com/jmgo/jellylite/core/network/JsonProvider.kt`（启用 `encodeDefaults = true`）
- `app/src/main/java/com/jmgo/jellylite/core/auth/AuthStore.kt`（DataStore + Keystore 加密 + 内存会话缓存）
- `app/src/main/java/com/jmgo/jellylite/core/auth/AuthRepository.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/AuthInterceptor.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/JellyfinApiClient.kt`（实现 A / B-M1 / D / H 接口；M2/M3 接口保留 `TODO`）
- `app/src/main/java/com/jmgo/jellylite/core/cache/SwrCache.kt`（改用 `LinkedHashMap` + `synchronized` + `CoroutineScope` 后台刷新）
- `app/src/main/java/com/jmgo/jellylite/core/image/JellyImageLoader.kt`
- `app/src/main/java/com/jmgo/jellylite/JellyLiteApp.kt`（实现 `SingletonImageLoader.Factory`）
- `app/src/main/java/com/jmgo/jellylite/core/settings/PlaybackSettings.kt`
- `app/src/main/java/com/jmgo/jellylite/AppContainer.kt`（新增 `appScope` 与 `swrCache`）

## 关键设计与坑点落实

1. **`JsonProvider` 开启 `encodeDefaults = true`**：保证 `PlaybackReport.playMethod = "DirectPlay"` 默认值被序列化输出，同时因 `explicitNulls = false` 仍省略所有 `null` 字段。
2. **`SwrCache` 去 Android 化**：由 `android.util.LruCache` 改为标准 JVM `LinkedHashMap(accessOrder = true)` + `synchronized` 锁，并可注入 `nowMs`，使 JVM 单元测试免 Robolectric 运行。
3. **`AuthStore` 保留 `DeviceId`**：`clear()` 仅清除服务器地址、用户与加密 Token，保留 `device_id` 以维持投影仪在服务端的设备身份稳定。
4. **`Genres` 分隔符**：`JellyfinUrls.items` 按 Jellyfin 10.10 规范对 `Genres` 使用 `|` 分隔。
5. **M2/M3 边界**：`JellyfinApiClient` 中 `getFilters`、`searchItems`、收藏/已看、音乐与 Live TV 接口保持 `TODO("M2/M3: ...")` 未触碰。

## 验证命令及结果摘要

- `. .\scripts\env.ps1; .\gradlew.bat :app:testDebugUnitTest :app:compileDebugKotlin --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL`，`JellyfinUrlsTest`、`SwrCacheTest`、`PlaybackReportJsonTest`、`AbiSelectorTest`、`UpdateManifestParseTest` 全部通过。
