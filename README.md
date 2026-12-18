# JellyLite TV

面向坚果 N1S Pro（MT9669 / Android TV）与 Jellyfin 10.10.x 的轻量级原生 Android TV 客户端。

- **应用包名**：`com.jmgo.jellylite`
- **当前版本**：`1.0.0`（`versionCode = 10000`，配置于 [version.properties](version.properties)）
- **SDK 规格**：`minSdk = 26` / `targetSdk = 36` / `compileSdk = 37`
- **Release 产物（分 ABI + R8）**：`armeabi-v7a`（约 `13.39 MB`）、`arm64-v8a`（约 `13.83 MB`）

---

## 核心功能（M1–M3 已全量实现）

- **认证与加密会话**：支持服务器地址校验、用户名密码登录、Quick Connect 扫码/授权码登录，本地通过 Android Keystore AES-GCM 加密持久化 Token。
- **浏览、筛选与遥控器搜索**：
  - 首页左侧极简导航栏 + 右侧「继续观看」「下一集」「媒体库」横向海报行（支持 `SWR` 缓存与焦点位置记忆）。
  - 5 列 `2:3` 海报墙支持多维度筛选（未播/已播/收藏/全部、类型、年份）、排序（名称/发行日期/添加时间/评分）、长按快捷收藏/标记已看，以及 `60ms` 遥控器方向键防连击节流。
  - `400ms` 防抖遥控搜索，支持直达电影、剧集详情、单集播放以及音乐专辑/曲目。
  - 详情页支持电影/剧集信息、视频/音频/杜比角标、分季分集切换、演员头像栏，以及乐观更新收藏/已看状态。
- **双内核视频播放与杜比支持**：
  - **主内核 `libmpv`** + **杜比视界专用内核 Media3 `ExoPlayer`**，支持 `AUTO`（P5/P8 硬解可用时自动走 ExoPlayer） / `FORCE_MPV` 策略切换，并在无官方 P5 解码环境时进行安全降级与提示。
  - 支持杜比音频直通策略（`AUTO` / `PASSTHROUGH` / `DECODE`），覆盖 AC-3 / E-AC-3 / E-AC-3-JOC（Atmos）/ TrueHD 直通能力实时探测。
  - 支持 Trickplay 进度条缩略图实时预览、音轨/字幕/倍速选择菜单，以及启播/暂停/定时/停止进度上报。
- **音乐库与后台迷你栏**：
  - 基于 `libmpv`（`vid=no`）无损直放，支持专辑网格、全部曲目、专辑曲目浏览、队列连播、循环模式（列表/单曲/不循环）与随机播放。
  - 封面与结构化歌词同步高亮滚动；退出播放页保持后台播放，由非抢焦底部迷你栏及首页左侧「正在播放」入口随时唤回。
- **Live TV 与 6 小时 EPG**：
  - 左侧频道导视抽屉（含当前/下档 6 小时 EPG 节目单）与全屏上下键切台 + 3 秒右上角 OSD 提示。
  - 切台与退出页面时通过全局协程异步调用 `CloseLiveStream` 释放服务端 Tuner 连接，避免黑屏占线。
- **设备诊断与内置更新**：
  - 设置页展示解码与音频透传设备诊断摘要，并集成基于 GitHub Releases + `update.json` 的静默/手动检查更新、SHA-256 校验与流式下载安装流程。

---

## 项目结构

```text
├── app/src/main/java/com/jmgo/jellylite/
│   ├── AppContainer.kt          # 轻量级手动依赖注入容器
│   ├── core/                    # 认证加密、网络客户端、SWR/筛选缓存、图片加载、设置、内置更新
│   ├── player/                  # 双内核抽象、libmpv/Exo 实现、杜比能力检测、Trickplay、音乐队列、LiveTV 会话
│   └── ui/                      # 登录、首页、海报墙、详情、搜索、全屏播放、音乐/歌词、LiveTV、设置、更新弹窗
├── app/src/test/                # JVM 单元测试（20 个测试类，62 项用例）
├── .github/workflows/
│   ├── ci.yml                   # GitHub Actions CI（push/PR main 单测与 Debug 构建）
│   └── release.yml              # GitHub Actions 自动签名构建与 Release 发布流水线
├── ci/package-release.sh        # 收集分 ABI Release APK 并生成 update.json
├── scripts/
│   ├── env.ps1                  # Windows 本地 JDK / Android SDK / Gradle 环境变量初始化脚本
│   └── adb-install.ps1          # 局域网 ADB 安装脚本
├── DESIGN.md                    # 系统架构与模块设计文档
├── RELEASE_NOTES.md             # 版本发布说明模板
└── docs/devlog/                 # 里程碑开发与验证留痕文档（00~17）
```

---

## 本地构建与安装（Windows PowerShell）

构建前需先加载工具链环境变量（`scripts/env.ps1`）：

```powershell
# 1. 运行全部 JVM 单元测试
. .\scripts\env.ps1; .\gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain

# 2. 构建 Debug APK（输出至 app/build/outputs/apk/debug/）
. .\scripts\env.ps1; .\gradlew.bat :app:assembleDebug --no-daemon --console=plain

# 3. 洁净构建 Release APK（R8 混淆压缩 + 分 ABI 打包，输出至 app/build/outputs/apk/release/）
. .\scripts\env.ps1; .\gradlew.bat clean :app:testDebugUnitTest :app:assembleRelease --no-daemon --console=plain
```

### 正式签名配置说明

`app/build.gradle.kts` 按以下优先级加载 Release 签名配置（**严禁将任何密钥、密码或 `.jks` 文件提交到仓库**）：

1. 环境变量：`JCLIENT_KEYSTORE_FILE`、`JCLIENT_KEYSTORE_PASSWORD`、`JCLIENT_KEY_ALIAS`、`JCLIENT_KEY_PASSWORD`
2. 仓库根目录未入库的本地配置文件 `keystore.properties`（包含 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`）
3. 以上均未配置时，本地构建将回退至未正式签名/Debug 签名（GitHub Release 流水线会强制校验 4 项签名 Secret 非空及正式证书，绝不用 Debug 签名发布）

### 局域网 ADB 安装到投影仪 / Android TV

```powershell
# 默认安装 armeabi-v7a release 包，端口 5555
. .\scripts\adb-install.ps1 -Ip 192.168.1.100

# 如需指定 ABI 或 Debug 包
. .\scripts\adb-install.ps1 -Ip 192.168.1.100 -Abi arm64-v8a -Variant debug
```

---

## 自动发布（GitHub Actions）

推送符合 `v*` 格式的 Git Tag（或在 GitHub Actions 手动运行 `Release` 工作流）将自动触发 [.github/workflows/release.yml](.github/workflows/release.yml) 与 [ci/package-release.sh](ci/package-release.sh)，完成单测、正式签名 Release 构建、签名校验、生成双 ABI APK 与 `update.json` 并发布至 GitHub Releases（使用工作流内置 `GITHUB_TOKEN`）。

启用前需在 GitHub 仓库 **Settings → Secrets and variables → Actions → Repository secrets** 中配置以下 4 项（无需额外配置发布 Token）：

- `JCLIENT_KEYSTORE_B64`
- `JCLIENT_KEYSTORE_PASSWORD`
- `JCLIENT_KEY_ALIAS`
- `JCLIENT_KEY_PASSWORD`

---

## 相关文档

- 架构与模块设计：[DESIGN.md](DESIGN.md)
- 发布说明：[RELEASE_NOTES.md](RELEASE_NOTES.md)
- 开发与验证总索引：[docs/devlog/00-index.md](docs/devlog/00-index.md)
