# 11 - 内置更新（Gitee Releases）与 Gitee Go 自动发布流水线

- **完成时间**：2026-12-18
- **范围**：生成正式 PKCS12 签名密钥库并配置 Gradle 签名/版本管理；完整实现基于 Gitee 发行版与 `update.json` 的内置更新模块（`core/update`、`ui/update`、单元测试与页面接线）；编写 `.workflow/release.yml` 与 `ci/gitee-release.sh` 并完成本地干跑验证。

## 新增 / 修改文件清单

### 构建与发布基础设施
- `version.properties`（`versionName=1.0.0`、`versionCode=10000`）
- `RELEASE_NOTES.md`
- `gradle/libs.versions.toml`、`app/build.gradle.kts`（读 `version.properties`、`UPDATE_OWNER`/`UPDATE_REPO`、`signingConfigs`、`junit:4.13.2`）
- `.workflow/release.yml`
- `ci/gitee-release.sh`
- `keystore.properties`（本地构建专用，已被 `.gitignore` 忽略，**未入库**）

### 内置更新业务与 UI（完整实现）
- `app/src/main/java/com/jmgo/jellylite/core/update/UpdateConfig.kt`
- `app/src/main/java/com/jmgo/jellylite/core/update/GiteeReleaseDto.kt`
- `app/src/main/java/com/jmgo/jellylite/core/update/UpdateManifest.kt`
- `app/src/main/java/com/jmgo/jellylite/core/update/UpdateHttp.kt`
- `app/src/main/java/com/jmgo/jellylite/core/update/AbiSelector.kt`
- `app/src/main/java/com/jmgo/jellylite/core/update/UpdatePreferences.kt`
- `app/src/main/java/com/jmgo/jellylite/core/update/UpdateCheckResult.kt`
- `app/src/main/java/com/jmgo/jellylite/core/update/UpdateChecker.kt`
- `app/src/main/java/com/jmgo/jellylite/core/update/ApkDownloader.kt`
- `app/src/main/java/com/jmgo/jellylite/core/update/ApkInstaller.kt`
- `app/src/main/java/com/jmgo/jellylite/ui/update/UpdateUiController.kt`
- `app/src/main/res/layout/dialog_update_progress.xml`
- `app/src/main/res/xml/update_file_paths.xml`
- `app/src/main/AndroidManifest.xml`、`res/values/strings.xml`
- `app/src/main/java/com/jmgo/jellylite/AppContainer.kt`、`ui/MainActivity.kt`
- `app/src/main/res/layout/fragment_settings.xml`、`ui/settings/SettingsFragment.kt`
- `app/src/main/res/layout/fragment_login.xml`、`ui/login/LoginFragment.kt`（增设临时占位按钮跳转设置页）
- `app/src/test/java/com/jmgo/jellylite/core/update/AbiSelectorTest.kt`、`UpdateManifestParseTest.kt`

## 正式签名方案说明

- 密钥库类型：PKCS12，RSA 4096-bit，有效期 36500 天，主体 `CN=JellyLite TV, O=chenzhiming, C=CN`。
- 密钥与凭据存放位置（**均不入库**）：
  - 密钥库文件：`C:\SoftWare\tools\keystore\jclient-release.jks`
  - 密码/别名记录：`C:\SoftWare\tools\keystore\jclient-release.secrets.txt`
  - Base64 编码文本（供 CI 环境变量导入）：`C:\SoftWare\tools\keystore\jclient-release.jks.b64.txt`
- Gradle 签名优先级：环境变量（`JCLIENT_KEYSTORE_*`，CI 使用） → 本地 `keystore.properties` → 回退 debug 签名并警告（`ci/gitee-release.sh` 强制要求密钥环境变量非空，绝不用 debug 签名发布）。

## Gitee Go 流水线说明

- 触发器：`v*` 标签推送触发 `.workflow/release.yml`（`build@gradle` + `jdkVersion: '17'`，通过 `./gradlew` 使用项目 Gradle 9.9.4）。
- 流程：校对 Git Tag 与 `version.properties` → 按需安装/复用 `~/android-sdk`（`android-37.0` / `build-tools;37.0.0`）→ 解码密钥库 → `assembleRelease` → 产出 `JellyLiteTV-${TAG}-armeabi-v7a.apk`、`JellyLiteTV-${TAG}-arm64-v8a.apk` 与 `update.json` → 调 Gitee v5 API 建版并上传 3 个附件。

## 验证命令及结果摘要

- `:app:assembleRelease` + `apksigner verify --print-certs`：通过，`V2 Signer: certificate DN: CN=JellyLite TV, O=chenzhiming, C=CN`。
- `:app:testDebugUnitTest :app:compileDebugKotlin`：通过（42s，`AbiSelectorTest` 与 `UpdateManifestParseTest` 全部通过）。
- `bash -n ci/gitee-release.sh` & `DRY_RUN=1 SKIP_SDK_SETUP=1 SKIP_BUILD=1 SKIP_KEYSTORE=1 bash ci/gitee-release.sh`：语法检查与干跑均通过，生成的 `dist/update.json` 中两个 APK 的 SHA-256 与 PowerShell `Get-FileHash` 完全一致。

## 用户待办清单（启用自动发布前必做）

1. 在 Gitee 仓库设置中将 `zhi-ming-chenZzz/jclient` 设为 **公开仓库**（App 端方可匿名检查更新）。
2. 进入仓库「服务 → Gitee Go」开通流水线，并从 `.workflow/release.yml` 导入配置。
3. 在 Gitee 个人设置生成具备 `projects` 权限的私人令牌。
4. 在 Gitee Go 流水线保密参数中配置以下 5 项（严禁以 `GITEE_` / `GO_` 开头）：
   - `RELEASE_TOKEN`
   - `JCLIENT_KEYSTORE_B64`（内容来自 `C:\SoftWare\tools\keystore\jclient-release.jks.b64.txt`）
   - `JCLIENT_KEYSTORE_PASSWORD`、`JCLIENT_KEY_ALIAS`、`JCLIENT_KEY_PASSWORD`（值见 `C:\SoftWare\tools\keystore\jclient-release.secrets.txt`）
5. 完成上述配置后，在本地执行 `git tag v1.0.0 && git push origin v1.0.0` 触发首次发布。
6. 妥善备份 `C:\SoftWare\tools\keystore\`；首次在投影仪安装 CI 产出的 `v1.0.0` 后，后续版本方可覆盖自动更新。
