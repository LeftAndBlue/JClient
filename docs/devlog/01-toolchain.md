# 01 - 构建工具链安装与验证

- **完成时间**：2026-12-18
- **范围**：在 `C:\SoftWare\tools` 安装 Android SDK 命令行工具链与 Gradle 9.9.4，配合既有 JDK 25 完成本地离线/命令行构建环境搭建（对应 DESIGN §1.1 & §6 M1 环境搭建）。

## 新增 / 安装清单（工作区外工具目录）

| 组件 | 路径 | 版本 | 来源 |
| :--- | :--- | :--- | :--- |
| JDK | `C:\SoftWare\tools\jdk-25.0.5.1+2` | Temurin 25.0.5.1+2 (LTS) | 机内已有 |
| Android Command-line Tools | `C:\SoftWare\tools\android-sdk\cmdline-tools\latest` | 24.0.0 (`commandlinetools-win-17093898_latest.zip`) | Google Android Repository |
| Android Platform-Tools (`adb`) | `C:\SoftWare\tools\android-sdk\platform-tools` | 37.0.3 | `sdkmanager` |
| Android SDK Platform | `C:\SoftWare\tools\android-sdk\platforms\android-37.0` | 37.0 (rev 2.0.0) | `sdkmanager` |
| Android Build-Tools | `C:\SoftWare\tools\android-sdk\build-tools\37.0.0` | 37.0.0 | `sdkmanager` |
| Gradle | `C:\SoftWare\tools\gradle-9.9.4` | 9.9.4 | Gradle Distributions |

> 说明：工作区内部尚未生成构建文件；下一步将在步骤 2 创建 `scripts/env.ps1`、`scripts/adb-install.ps1` 与 `local.properties`。

## 与 DESIGN.md 章节对照

| DESIGN.md 章节 | 本步骤落地项 | 说明 |
| :--- | :--- | :--- |
| §1.1 技术基线 | Android 11+ / `libmpv` 依赖约束 (`minCompileSdk=37`) | 安装 `platforms;android-37.0` 与 `build-tools;37.0.0` |
| §6 M1 环境搭建 | 轻量 Android CLI SDK + ADB | 不安装 Android Studio，命令行全套就绪 |

## 关键决策与偏差

1. **未修改系统环境变量 / 全局 Gradle 配置**：所有会话通过 `scripts/env.ps1`（下一步创建）在当前 PowerShell 会话注入 `JAVA_HOME`、`ANDROID_HOME` 和 `PATH`，不污染系统全局环境。
2. **使用既有 JDK 25**：原终端环境中的 `$env:JAVA_HOME`（`jre-21`）不含 `javac.exe`；采用 `C:\SoftWare\tools\jdk-25.0.5.1+2`，`sdkmanager` 与 `gradle` 在其下运行正常，无需额外下载 JDK 21。
3. **PowerShell 参数分号转义**：在 PowerShell 调用 `sdkmanager.bat` 时，带分号的包名需经 `cmd /c` 外层加引号传入，否则 `;` 会被拆分；后续均由 `scripts/` 或已装完的 SDK 接管，日常构建无需再调用 `sdkmanager`。
4. **开源许可提示（重要）**：`dev.jdtech.mpv:libmpv:1.1.0` POM 声明许可证为 **GNU General Public License v3.0 or later (GPL-3.0)**。个人或内部自用测试无阻碍；若未来对外公开发布/分发 APK，须遵守 GPL-3.0 开源义务。

## 验证命令及结果摘要

- `sdkmanager.bat --sdk_root=C:\SoftWare\tools\android-sdk --list_installed`
  - 结果：列出 `build-tools/37.0.0`、`cmdline-tools/latest`、`platform-tools`（37.0.3）、`platforms/android-37.0`。
- `C:\SoftWare\tools\android-sdk\platform-tools\adb.exe version`
  - 结果：`Android Debug Bridge version 1.0.41 / Version 37.0.3-16887417`。
- `C:\SoftWare\tools\gradle-9.9.4\bin\gradle.bat --version`
  - 结果：`Gradle 9.9.4`，`Launcher JVM: 25.0.5.1 (Eclipse Adoptium 25.0.5.1+2-LTS)`。

## 遗留 / 待定项

- 在步骤 2 创建 `scripts/env.ps1`（供后续命令 dot-source 注入环境变量）和 `scripts/adb-install.ps1`。
- 实际 Android 工程编译与 `libmpv` 依赖解析将在步骤 2 验证。
