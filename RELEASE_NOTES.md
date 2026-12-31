# JellyLite TV v1.2.22

本次版本围绕 **P95 首帧时间（TTFF）< 300ms** 与 **页面交互 P99 掉帧率（JankStats）< 1%** 完成两阶段全链路性能重构，全程严格保留 MT9669 稳定性护栏：

## 更新内容

### 一、页面操作零等待管线（UI Smoothness）
- **顶层主页面视图树保活与共享 ViewHolder 池化**：
  - 将 `Navigator.push` 从全量销毁的 `replace` 升级为顶层主浏览页（首页 / 海报墙 / 媒体库 / 音乐）`hide + setMaxLifecycle(CREATED) + add` 视图树保活，二级页使用 `detach + add` 避免误杀底层保活视图，返回主界面零膨胀瞬时恢复；
  - 为首页全部横向 `TvDpadShelfView` 注入共享 `RecycledViewPool`（区分横卡 / 竖卡 `viewType`）与 `setInitialPrefetchItemCount(6)`，大幅降低上下切行卡顿。
- **GPU 硬件位图零纹理上传毛刺**：
  - 在 `JellyImageLoader` 全局开启 `allowHardware(true)`，消除列表高速滚动期的 CPU→GPU 纹理上传抖动；仅对音乐播放页封面取色请求局部保留 `allowHardware(false)`。
- **液态玻璃脏区裁剪与静止 Uniform 冻结**：
  - 在 Android 13+ `LiquidGlassShaderEffect` 着色器入口新增透镜脏区包围盒（`u_damageBox`）短路判断，透镜外 95%+ 背景像素零 SDF 计算直接返回；
  - 滑移动画结束且目标控件及滚动容器未发生位移时冻结 Uniform 刷新与 `RenderEffect` 重建，同时在 Android 8–12 Canvas 降级路径缓存渐变对象减少 GC（MT9669 零实时模糊护栏保持不变）。
- **细粒度 SWR 缓存与 250ms 焦点投机预取**：
  - 将 `SwrCache` 扩展至详情页（单条 JSON + 聚合详情双层缓存）与海报墙首屏，并在首页 / 海报墙 / 媒体库接入 `DetailPrefetcher`（焦点停留 250ms 静默预取详情 JSON）；
  - 用按 `itemId` / `seriesId` 的精确局部失效与首页/列表标脏（`SwrCacheKeys.invalidateForItemPlayback`）替换 `VideoPlaybackController` 及收藏/已看操作中的全局 `swrCache.clear()`。

### 二、播放页秒开与零拷贝流畅管线（Player TTFF & Smoothness）
- **元数据零请求直传与直放流投机预热**：
  - 从详情页 / 首页 / 搜索页进入 `PlayerFragment` 时经 `PlaybackItemHandoff` 直接传递已缓存 `BaseItemDto`（首页续播/下一集同步携带 `MediaSources`），彻底消除重复 `getItemDetail` 瀑布请求；
  - 新增 `DirectPlayPreloader` + `PreloadedHeadDataSource`：在详情页播放按钮获焦及剧集片尾倒计时 / Outro 阶段，仅对确认直放（`DirectPlay`）的静态流预热首 1 MiB 头部字节与连接池（严格拦截任何 HLS 转码流与 `.m3u8`，杜绝服务端转码惊群）。
- **双水位缓冲与关键帧吸附快进**：
  - 针对局域网直放将 ExoPlayer `DefaultLoadControl` 起播水位调优至 `250ms`（重缓冲恢复维持 `1500ms` 高水位），同时在 `MpvOptions` 保持全部 MT9669 护栏的前提下收紧 `demuxer-lavf-probesize` 与 `analyzeduration`；
  - 在遥控器连续快进、进度条拖拽及触屏滑移预览期间自动启用 `SeekParameters.CLOSEST_SYNC`（libmpv 对应 `absolute+keyframes`）关键帧吸附跳转。
- **零拷贝硬解优先、帧率匹配与 Baseline Profile / 遥测**：
  - 进一步扩大 ExoPlayer `SurfaceView` 零拷贝硬解覆盖（补齐 `flv`/`avi`/`vp8`/`mpeg2` 及移动端 DV Profile 8 兼容基础层），并在 Surface 就绪时按视频源帧率调用 `Surface.setFrameRate`（API 30+ / API 31+ 无缝策略）实现无抖动节拍匹配；
  - 新增 `:baselineprofile` 模块、`app/src/main/baseline-prof.txt` 与 `androidx.profileinstaller` 预编译全站热点路径，并接入 `PlaybackTtffTracker`（分段 TTFF / P95）与 `UiJankMonitor`（AndroidX `JankStats` / P99）实时遥测。
