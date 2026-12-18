# 09 - UI 层扩展：海报墙、详情演员/剧集、Trickplay 预览与设置页

- **完成时间**：2026-12-18
- **范围**：新增 `PosterAdapter`（2:3 海报墙）、扩展 `fragment_detail.xml` 详情页与 `PeopleAdapter`/`EpisodeAdapter`/`MediaBadgeResolver`、新增 `TrickplayPreviewView` 与播放页 `SubtitleView`/`SeekBar` 占位，以及新增 `ui/settings` 播放设置页骨架。

## 新增 / 修改文件清单

- `app/src/main/res/values/strings.xml`（补充设置、详情区块等中文文案）
- `app/src/main/res/layout/item_poster.xml`、`fragment_library.xml`
- `app/src/main/java/com/jmgo/jellylite/ui/common/PosterItemUi.kt`、`PosterAdapter.kt`
- `app/src/main/res/layout/item_person.xml`、`item_episode.xml`、`fragment_detail.xml`
- `app/src/main/java/com/jmgo/jellylite/ui/detail/PeopleAdapter.kt`（含 `PersonUi`）
- `app/src/main/java/com/jmgo/jellylite/ui/detail/EpisodeAdapter.kt`（含 `EpisodeUi`）
- `app/src/main/java/com/jmgo/jellylite/ui/detail/MediaBadge.kt`、`MediaBadgeResolver.kt`
- `app/src/main/java/com/jmgo/jellylite/ui/detail/DetailViewModel.kt`（新增 `loadPeople`）
- `app/src/main/res/layout/fragment_player.xml`
- `app/src/main/java/com/jmgo/jellylite/ui/player/TrickplayPreviewView.kt`、`PlayerViewModel.kt`（新增 `onSeekPreview`）
- `app/src/main/res/layout/fragment_settings.xml`
- `app/src/main/java/com/jmgo/jellylite/ui/settings/SettingsViewModel.kt`、`SettingsFragment.kt`

## 与 DESIGN.md 章节对照

| DESIGN.md 章节 | 对应组件 | TODO 里程碑归属 |
| :--- | :--- | :--- |
| §2 海报墙 | `PosterItemUi`、`PosterAdapter`、`item_poster.xml`、`fragment_library.xml` | Coil 加载在 `PosterAdapter.Holder.bind` 中仅标为注释 TODO |
| §2 详情与演员 & §3.2-B | `fragment_detail.xml`、`PeopleAdapter`、`EpisodeAdapter`、`MediaBadge`、`MediaBadgeResolver`、`DetailViewModel.loadPeople` | `MediaBadgeResolver` 与 `DetailViewModel.loadPeople` 归 M1；Adapter 图片加载标注释 TODO |
| §3.2-H & §5 进度条预览 | `TrickplayPreviewView`、`fragment_player.xml`（含 `SubtitleView` / `SeekBar`）、`PlayerViewModel.onSeekPreview` | M1 |
| §4.3/§4.4 & §5 设置页 | `SettingsFragment`、`SettingsViewModel`、`fragment_settings.xml` | M1 |

## 关键决策与偏差

1. **Adapter 与 View 构造严格零执行期 `TODO()`**：`PosterAdapter`、`PeopleAdapter`、`EpisodeAdapter` 的 `bind()` 正常绑定文本与角标可见性，Coil 图片加载仅保留行内注释 `// TODO M1: ...`；`TrickplayPreviewView` 构造函数空载，保证布局 inflate 安全。
2. **Exo 字幕层并存**：在 `fragment_player.xml` 中为 Media3 DV 路径预置 `androidx.media3.ui.SubtitleView`（默认 `gone`），仅当切入 Exo 内核时启用显示。
3. **海报比例固定**：`item_poster.xml` 采用 `150dp × 225dp` 固定 2:3 比例与 `@drawable/bg_focusable` 纯色描边焦点框，兼顾网格整齐与低渲染开销。

## 验证命令及结果摘要

- `. .\scripts\env.ps1; .\gradlew.bat :app:assembleDebug --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL in 41s`（Exit code: `0`），所有新增 XML 布局、ViewBinding 与 Media3 `SubtitleView` 引用均编译打包通过。

## 遗留 / 待定项

- M1 阶段需在 `LibraryFragment` / `HomeFragment` 接入 `PosterAdapter`，在 `DetailFragment` 接入 `PeopleAdapter` / `EpisodeAdapter` 与 `MediaBadgeResolver`，并在 `PlayerFragment` 实现 `TrickplayPreviewView` 绘制与 800ms 延迟隐藏逻辑。
