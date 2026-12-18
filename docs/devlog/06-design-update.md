# 06 - 设计文档修订（v1.1 新需求接入）

- **完成时间**：2026-12-18
- **范围**：在 [DESIGN.md](file:///c:/Job/Code/JClient/DESIGN.md) 中增补「进度条预览图（Trickplay）」、「海报墙」、「剧集信息与演员照片」、「杜比视界双内核」、「杜比音效自动直通」及设置页的架构与接口设计。

## 修改文件清单

- `DESIGN.md`（升级至 v1.1，增补 §1.1、§1.2、§2、§3.2-B/G/H、§4.3、§4.4、§5、§6）

## 逐节改动摘要

| DESIGN.md 章节 | 改动内容 |
| :--- | :--- |
| 文档头 | 补充 v1.1 修订记录 |
| §1.1 技术基线 | 播放内核由单 `libmpv` 修订为「主内核 `libmpv` + DV 专用 `Media3 ExoPlayer 1.11.1`（仅引入 `exoplayer`/`datasource-okhttp`/`ui`，`ui` 仅用 `SubtitleView`）」 |
| §1.2 工程分层 | 新增 `core/settings/`、`player/engine/`、`player/exo/`、`player/capability/`、`player/audio/`、`player/trickplay/`、`ui/settings/`，补充 `ui/common/PosterAdapter` |
| §2 核心模块 | 新增海报墙、详情与演员、进度条预览图、杜比视界双内核、杜比音效 5 行职责与防卡顿设计 |
| §3.2-B | 单项详情 `Fields` 扩为 `Overview,Genres,People,Studios,Taglines,Trickplay,MediaSources,MediaStreams,ChildCount`；剧集 `Episodes` 增加 `PrimaryImageAspectRatio` |
| §3.2-G | 新增演员头像（`fillWidth=160`）与详情背景图（`Backdrop/0?fillWidth=1280`）模板 |
| §3.2-H（新增） | 定义 Jellyfin 10.10 Trickplay 接口、字段及拼图坐标定位公式 |
| §4.3（新增） | 定义杜比视界双内核选择规则、P5 回退 OSD 提示及 Surface 切换互斥约束 |
| §4.4（新增） | 定义基于 `AudioTrack.isDirectPlaybackSupported` 的杜比音效直通能力检测与三态策略 |
| §5 遥控器交互 | 补充详情页演员横向行、播放页快进退 Trickplay 预览（松手 800ms 隐藏）与设置页按键映射 |
| §6 里程碑 | 将海报墙、剧集信息/演员、Trickplay、DV 双内核、杜比音效与设置页全部并入 M1 |

## 决策来源与已知限制

1. **决策来源（用户确认）**：
   - 本轮范围：先更新设计文档，再扩展编译通过的骨架与留痕，暂不填业务逻辑。
   - 杜比视界采用双内核（Exo 负责 DV P5/P8，其余与 ASS 特效字幕保留 `libmpv`）。
   - 杜比音效走自动直通检测，并允许设置页手动覆写（自动 / 强制直通 / 强制解码）。
   - 海报墙以 2:3 竖版海报网格 + 年份/评分角标落地，坚持焦点移动不切换全屏背景大图。
2. **已知限制**：
   - **Exo 路径 ASS 无特效**：Media3 `SubtitleView` 仅支持内封 PGS/SRT 与外挂 SRT，ASS 字幕将丧失原生特效排版。
   - **设备 DV 能力未知**：坚果 N1S Pro 至臻版公开参数未明确硬件 `video/dolby-vision` 解码支持情况，需上机运行 `MediaCodecList` 实测。
   - **音频直通待实测**：MT9669 Audio HAL 对 AC3/E-AC3/TrueHD 的实际直通与透传行为需上机验证。

## 验证命令及结果摘要

- 文档修订完成，下一阶段（步骤 2–5）将依据修订版依次扩展 `core`、`player`、`ui` 骨架并验证全量编译。

## 遗留 / 待定项

- 所有新增能力均已归入 M1 迭代实现，优先上机实测设备能力。
