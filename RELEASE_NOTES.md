# JellyLite TV v1.2.8

优化视频字幕渲染样式，移除纯黑色长条背景，提升观影观感：

## 更新内容
- **移除 ExoPlayer 字幕纯黑背景**：为 `SubtitleView` 显式配置透明背景与透明窗口样式，并改为白字黑色描边，在浅色画面下依然清晰可读；同步剥离字幕流自带的 `windowColor` 与 `BackgroundColorSpan`，避免片源内嵌样式产生黑色背景框。
- **libmpv 字幕背景显式透明**：在 libmpv 默认参数中补充 `sub-back-color=#00000000`，确保文本字幕路径无黑色背景底条，同时不影响 ASS 特效字幕排版。
