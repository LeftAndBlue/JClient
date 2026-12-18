# 10 - Git 仓库初始化与 Gitee 远端推送

- **完成时间**：2026-12-18
- **范围**：初始化本地 Git 仓库（`master` 分支），规范 `.gitignore` 与 `.gitattributes` 换行符/二进制属性，授予 `gradlew` 可执行权限并完成首次推送至 Gitee 远端仓库。

## 新增 / 修改文件清单

- `.gitignore`（补充忽略 `keystore.properties`、`*.jks`、`*.keystore`、`*.p12`、`*.b64.txt`、`dist/`、`ci-out/`）
- `.gitattributes`（统一 `*.sh`/`gradlew` 为 LF，`*.bat` 为 CRLF，`*.jar`/`*.png` 为二进制）

## 远端仓库与提交记录

- **远端地址**：`https://gitee.com/zhi-ming-chenZzz/jclient.git`（`origin`）
- **主分支**：`master`
- **首次提交哈希**：`899ca3f67713d6314030a01d47340ac412b2c445`
- **提交信息**：`chore: 初始化 JellyLite TV 框架工程（v1.1 骨架 + 设计文档 + devlog）`（126 个文件）

## 安全与忽略校验

- 推送前经 `git status --short` 与 `git grep` 确认：`local.properties`、`.gradle/`、`.kotlin/`、`app/build/`、`*.apk`、密钥库文件均未进入暂存区，代码与配置中不含任何硬编码口令或令牌。
- `git ls-remote origin` 校验 `refs/heads/master` 与本地 `HEAD` 一致（`899ca3f67713d6314030a01d47340ac412b2c445`）。
