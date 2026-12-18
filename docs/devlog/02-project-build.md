# 02 - Gradle 工程与构建配置

- **完成时间**：2026-12-18
- **范围**：初始化 Gradle 9.9.4 + AGP 9.5.3 + Kotlin 2.5.0 单模块 Android TV 工程（`:app`），配置 Version Catalog、ABI Split、R8 裁剪、`scripts/env.ps1` 与 `scripts/adb-install.ps1`，并完成首次 `:app:assembleDebug` 编译验证。

## 新增 / 修改文件清单

- `settings.gradle.kts`
- `build.gradle.kts`
- `gradle.properties`
- `local.properties`（已加入 `.gitignore`，未纳入版本控制）
- `.gitignore`
- `gradle/libs.versions.toml`
- `gradle/wrapper/gradle-wrapper.jar`、`gradle/wrapper/gradle-wrapper.properties`、`gradlew`、`gradlew.bat`
- `scripts/env.ps1`
- `scripts/adb-install.ps1`
- `app/build.gradle.kts`
- `app/proguard-rules.pro`
- `app/src/main/AndroidManifest.xml`（最小可编译占位，步骤 5 完善）
- `app/src/main/java/com/jmgo/jellylite/ui/MainActivity.kt`（最小可编译占位，步骤 5 完善）
- `app/src/main/res/values/strings.xml`

## 依赖版本清单（`gradle/libs.versions.toml`）

| 依赖 / 插件 | 版本 | 说明 |
| :--- | :--- | :--- |
| Android Gradle Plugin (`com.android.application`) | `9.5.3` | 启用 AGP 9 内置 Kotlin |
| Kotlin / `kotlin-serialization` | `2.5.0` | 根构建脚本显式对齐至 2.5.0 |
| `androidx.core:core-ktx` | `1.20.0` | `minCompileSdk=37` |
| `androidx.appcompat:appcompat` | `1.8.0` | 原生 View + NoActionBar 主题基线 |
| `androidx.activity:activity-ktx` | `1.13.0` | — |
| `androidx.fragment:fragment-ktx` | `1.9.2` | 单 Activity 多 Fragment |
| `androidx.recyclerview:recyclerview` | `1.4.0` | 列表/网格与聚焦容器 |
| `androidx.lifecycle:lifecycle-runtime-ktx` / `viewmodel-ktx` | `2.11.1` | 协程生命周期与 ViewModel |
| `androidx.datastore:datastore-preferences` | `1.3.0` | 替代已弃用的 `security-crypto` |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.11.0` | — |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` | `1.13.0` | 配合 Kotlin serialization 插件 |
| `com.squareup.okhttp3:okhttp` | `5.5.1` | 单例 HTTP 客户端 |
| `io.coil-kt.coil3:coil` / `coil-network-okhttp` | `3.6.3` | 从 3.7.0 回退（见下述偏差） |
| `dev.jdtech.mpv:libmpv` | `1.1.0` | 统一播放内核（GPL-3.0） |

## 与 DESIGN.md 章节对照

| DESIGN.md 章节 | 工程配置对应项 | 说明 |
| :--- | :--- | :--- |
| §1.1 技术基线 | `viewBinding = true`、OkHttp + kotlinx.serialization + Coil + `libmpv` | 未引入 ExoPlayer、Leanback、Compose、Retrofit、Hilt |
| §1.1 打包策略 | `isMinifyEnabled = true`、`isShrinkResources = true`、`splits.abi` (`armeabi-v7a`, `arm64-v8a`)、`useLegacyPackaging = true` | 独立输出单架构 APK 并压缩 `.so` |
| §6 M1 | `scripts/adb-install.ps1` | 支持 `-Ip` / `-Port` / `-Abi` / `-Variant` 无线安装 |

## 关键决策与偏差

1. **Coil 版本回退至 `3.6.3`**：首次构建时 `coil-android:3.7.0` 报错要求 `compileSdk >= 37.1`（其 `aar-metadata.properties` 含 `minCompileMinorSdk=1`）。为严格保持在 `platforms;android-37.0` 稳定平台编译，将 Coil 退回上一稳定版 `3.6.3`（`minCompileSdk=37, minCompileMinorSdk=0`）。
2. **AGP 9 内置 Kotlin**：`:app` 模块未 apply `org.jetbrains.kotlin.android`，仅应用 `com.android.application` 与 `org.jetbrains.kotlin.plugin.serialization`，并在根 `build.gradle.kts` 将 Kotlin 版本对齐到 `2.5.0`，一次编过，无需启用 `android.builtInKotlin=false`。
3. **未配置 `jvmToolchain`**：`app/build.gradle.kts` 仅设置 `compileOptions` 与 `kotlin.compilerOptions.jvmTarget = JvmTarget.JVM_17`，避免 Gradle 自动下载外部 JDK；本地直接使用环境变量指向的 JDK 25。
4. **Release 暂用 debug 签名**：为支持直装上机测试，当前 `release` buildType 暂设 `signingConfig = signingConfigs.getByName("debug")`。
5. **Token 存储选型**：`androidx.security:security-crypto` 已弃用，框架采用 `datastore-preferences` 1.3.0 作为持久化载体，后续加密方案待定。

## 验证命令及结果摘要

- `. .\scripts\env.ps1; .\gradlew.bat :app:assembleDebug --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL in 53s`（Exit code: `0`，40 actionable tasks），成功生成 Debug 分架构 APK。
  - 注：构建期间 AGP 自动按需拉取安装了 `build-tools/36.0.0` 到 `C:\SoftWare\tools\android-sdk\build-tools\36.0.0`。

## 遗留 / 待定项

- Release 正式签名（keystore）配置待定。
- DataStore 存储的 `AccessToken` 加密方案（如 Android Keystore AES-GCM 封装）待定。
- 当前为最小占位 `MainActivity`，将在步骤 3–5 依次补齐 `core`、`player`、`ui` 全量骨架后再统一跑 `clean assembleDebug assembleRelease`。
