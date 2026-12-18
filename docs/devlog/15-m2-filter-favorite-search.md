# 15 - M2 业务实现：筛选排序、收藏/已看、搜索与按键节流

- **完成时间**：2026-12-18
- **范围**：完成 M2 里程碑全部核心功能，包含会话级筛选字典缓存、媒体库多维度筛选与排序栏、长按及详情页收藏/已看乐观更新、400ms 防抖遥控器搜索与 60ms 方向键长按节流。

## 新增 / 修改文件清单

### 新增文件
- `app/src/main/java/com/jmgo/jellylite/ui/library/LibraryFilterState.kt`
- `app/src/main/res/layout/fragment_search.xml`
- `app/src/test/java/com/jmgo/jellylite/ui/common/KeyThrottleTest.kt`
- `app/src/test/java/com/jmgo/jellylite/ui/library/LibraryFilterStateTest.kt`

### 修改文件
- `app/src/main/java/com/jmgo/jellylite/core/cache/FilterDictionaryCache.kt`
- `app/src/main/java/com/jmgo/jellylite/core/network/JellyfinUrls.kt`（新增 `filters`、`search`、`favoriteItem`、`playedItem`）
- `app/src/main/java/com/jmgo/jellylite/core/network/JellyfinApiClient.kt`（新增 `deleteJson` 及 6 个 M2 接口）
- `app/src/main/java/com/jmgo/jellylite/ui/common/KeyThrottle.kt`
- `app/src/main/res/layout/item_poster.xml`、`ui/common/PosterAdapter.kt`（收藏 `♥` / 已看 `✓` 角标与长按回调）
- `app/src/main/res/layout/fragment_library.xml`、`ui/library/LibraryViewModel.kt`、`LibraryFragment.kt`
- `app/src/main/res/layout/fragment_detail.xml`、`ui/detail/DetailViewModel.kt`、`DetailFragment.kt`
- `app/src/main/res/layout/fragment_home.xml`、`ui/home/HomeFragment.kt`（左侧 rail 新增「搜索」入口）
- `app/src/main/java/com/jmgo/jellylite/ui/search/SearchViewModel.kt`、`SearchFragment.kt`
- `app/src/main/java/com/jmgo/jellylite/ui/common/ViewModelFactories.kt`、`res/values/strings.xml`
- `app/src/test/java/com/jmgo/jellylite/core/network/JellyfinUrlsTest.kt`

## 关键设计与交互落实

1. **筛选字典与 SWR 隔离**：`LibraryViewModel` 仅在 `filterState.isDefault()` 时走 `SwrCache`，避免筛选条件不同导致的首页缓存污染；`FilterDictionaryCache` 在会话周期内复用 `Genres` 与 `Years`。
2. **乐观更新与回滚**：详情页与海报墙长按收藏/已看均先立即更新 UI，成功后清理 `SwrCache` 同步首页「继续观看」与列表状态；接口失败立即回滚并 Toast 提示。
3. **60ms 按键节流与菜单快捷键**：`LibraryFragment` 对方向键长按（`repeatCount > 0`）按 60ms 节流并在松手时重置；按遥控器菜单键在网格与筛选栏之间快捷切换焦点。
4. **M3 边界**：搜索结果中 `Audio` / `MusicAlbum` 暂弹出「该功能将在后续版本提供」，将在 M3 UI 阶段接通。

## 验证命令及结果摘要

- `. .\scripts\env.ps1; .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL in 32s`（零编译警告），新增 `KeyThrottleTest`、`LibraryFilterStateTest` 与 M2 路由单测全部通过；`M2 TODO` 已清零（剩余 `M3 TODO` 共 27 处）。
