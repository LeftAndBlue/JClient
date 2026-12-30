# JellyLite TV v1.2.20

本次版本完成了**独立字幕引擎子系统**与**独立电视遥控器模块 (`:tvremote`)** 两项底层重构，并包含 v1.2.19 的全部修复（上个版本因 GitHub Actions 队列故障长时间排队未完成发布）：

## 更新内容
- **独立字幕引擎模块 (`player.subtitle`)，彻底解决视频起播慢**：
  - 将字幕下载、LRU 缓存、解析（WebVTT / SRT / ASS）、双语合并规范化、轨道匹配与渲染全部抽离为独立引擎；
  - 解除 ExoPlayer `MergingMediaSource` 对外挂字幕的起播阻塞，视频流秒开，外挂字幕通过独立网络线程池后台异步加载，支持实时切换字号、样式、位置与延迟。
- **独立电视遥控器模块 (`:tvremote`)，接入开源 `DpadRecyclerView`**：
  - 抽离独立 Android Library 模块 `:tvremote`，采用业界主流开源方案 `rubensousa/DpadRecyclerView 1.4.3` 替代自定义网格/货架焦点逻辑；
  - 统一封装 `RemoteKey` 语义按键模型、`RemoteKeyDispatcher` 全局分发器、`RemoteBackCoordinator` 返回协调器、`PlayerRemoteKeyPolicy` 播放页按键策略，以及 `TvDpadGridView` / `TvDpadShelfView` / `TvScrollView`；
  - 彻底修复海报墙快按漂移、行尾按右跳顶栏、选集首尾越界逃逸与返回逻辑不一致等问题。
- **包含 v1.2.19 全部优化与修复**：
  - 1080P SDR HEVC 原画直放秒开、转码起播加速与冷启动超时保护；
  - 双语字幕防重叠与播放页实时调节生效；
  - 推荐页顶栏随滚动自动收起、海报墙舒展排版与单行元信息、详情页类似推荐 16:9 横卡尺寸修复。
