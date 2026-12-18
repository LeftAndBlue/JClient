# JellyLite TV v1.2.1

投影仪播放稳定性专项热修：硬件能力自适应选流与防黑屏/防卡死降级防御：

## 修复与增强
- **修复投影仪（MT9669 / Mali-G52）黑屏无画面与系统卡死**：移除 `libmpv` 高开销多通 GPU 着色器（`tone-mapping` / `dither-depth`），改用轻量单通渲染与 `mediacodec-copy` 硬解，修正 `init(vo=null)` 与 `attachSurface` → `android-surface-size` → `vo=gpu` 绑定时序。
- **硬件能力自动检测与最优推流选择**：运行时自动探测芯片平台（MediaTek / Amlogic / Rockchip / Qualcomm 等）及 H.264 / HEVC(10-bit) / VP9 / AV1 / 杜比视界硬解上限；投影仪/电视默认优先 **ExoPlayer 原生 `SurfaceView` 硬解直放**（零 GPU 着色器负载），超出硬解能力的编码自动切换 Jellyfin 服务端 HLS 转码推流（新增 `media3-exoplayer-hls` 支持）。
- **四层防黑屏与防卡死降级防御**：接入真实首帧渲染监测与实时看门狗（有声无画 3.5 秒 / 起播超时 6 秒 / 解码报错自动触发），按「1080P H.264 转码 → 720P H.264 极稳兼容 → 安全中止退出」逐级降级，并新增 `libmpv` 异常起播持久化断路器，杜绝投影仪卡死或重复黑屏。
- **设置页新增「优先 ExoPlayer（投影仪最稳硬解）」选项**，并在设备能力诊断卡片中展示完整硬件解码画像与自动推流策略。
