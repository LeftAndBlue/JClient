# 18 - UI 改版：B 站风格（简洁 / 柔和 / 浅色深色跟随系统）

- **完成时间**：2026-12-18
- **范围**：全部页面视觉改版；首页结构改为顶部分类 Tab 并移除左侧栏。
- **已确认的设计决策**：
  - 浅色 + 深色两套，跟随系统切换（`Theme.AppCompat.DayNight`）。
  - 主题色保留金色 `#E5A00D`。
  - 改版范围：首页、海报墙、媒体库、详情、搜索、播放器、音乐、直播、设置、登录。
  - 首页顶部改为分类 Tab（推荐 / 电影 / 剧集 / 音乐），去掉左侧栏。

## 设计规则

| 项 | 规则 |
| :--- | :--- |
| 颜色 | 全部走语义令牌：`values/colors.xml`（浅色）+ `values-night/colors.xml`（深色） |
| 浅色底 | 窗口 `#FFFFFF`，控件浅灰 `#F1F2F3`，按压 `#E3E5E7`，分隔线 `#E3E5E7` |
| 深色底 | 窗口 `#17181A`（柔和深灰，非纯黑），控件 `#2A2B2F`，分隔线 `#2F3034` |
| 文字 | 主 `#18191C` / `#E8EAED`，次 `#61666D` / `#A2A7AE`，弱 `#9499A0` / `#6D7178` |
| 圆角 | 控件、卡片统一 `8dp`（`control_corner_radius` / `card_corner_radius`） |
| 层次 | 扁平：去掉描边与投影，按钮 `stateListAnimator=@null` |
| TV 焦点 | 统一金色 `2dp` 描边 + 按压底色 |
| 视频/图片叠加层 | 固定色，不随主题：`bg_overlay`、`media_text_primary`、`media_text_secondary`、`bg_player_icon_btn`、`bg_media_row` |
| 系统栏 | 状态栏/导航栏同窗口底色；浅色模式深色图标（`bool/light_system_bars`） |

## 首页结构变化

- 顶部栏：头像（点击弹出账户菜单 → 退出登录）、搜索框、正在播放 ♪（有曲目时显示）、海报墙图标、设置图标。
- 分类 Tab：选中为加粗主文字 + 文字下方 18×3dp 金色短指示条。
- 推荐 Tab：媒体库入口胶囊（含 Live TV）+ 继续观看 / 下一集 / 最近添加 / 高分推荐货架。
- 电影 / 剧集 / 音乐 Tab：复用 `PosterWallViewModel` 与 `PosterWallAdapter` 的全宽分页海报网格，长按收藏/已看。
- 移除：左侧栏、侧栏折叠按钮及左右焦点切换逻辑；`selectedTab` 存于 `HomeViewModel`，返回首页保持所选 Tab。
- 遥控器：菜单键回到当前 Tab；返回首页时恢复上次焦点（货架 / 媒体库入口 / 分类网格 / 顶部栏）。

## 新增 / 修改文件清单

### 新增
- `app/src/main/res/values-night/colors.xml`、`values/bools.xml`、`values-night/bools.xml`、`values/styles.xml`
- `app/src/main/res/drawable/`：`bg_card.xml`、`bg_spec_badge.xml`、`bg_player_icon_btn.xml`、`bg_media_row.xml`、`bg_seekbar_themed.xml`、`bg_seekbar_thumb_themed.xml`、`ic_settings.xml`、`ic_grid.xml`

### 修改
- 主题与令牌：`values/colors.xml`、`values/themes.xml`、`values/dimens.xml`、`values/strings.xml`
- 共享背景：`bg_focusable`、`bg_btn_outlined`、`bg_filter_pill`、`bg_tab_pill`、`bg_tab_underline`、`bg_icon_btn`、`bg_search_pill`、`bg_search_esc`、`bg_search_thumb`、`bg_scrollbar_thumb`、`bg_global_search_card`、`bg_global_search_row`、`bg_btn_primary_pill`、`bg_circle_accent`、`bg_canvas_gradient`
- 图标着色：`ic_back`、`ic_more_vert`、`ic_skip_prev`、`ic_skip_next` 改用 `@color/icon_primary`；`ic_search` 改用 `@color/text_tertiary`
- 首页：`fragment_home.xml`、`HomeFragment.kt`、`HomeViewModel.kt`
- 播放器 / 直播（固定深色）：`fragment_player.xml`、`fragment_livetv.xml`、`item_channel.xml`、`PlayerFragment.kt`
- 其他页面：`fragment_detail.xml`、`DetailFragment.kt`（圆角海报、柔和规格角标）、`fragment_library.xml`、`fragment_login.xml`、`fragment_music.xml`、`fragment_music_player.xml`、`fragment_person.xml`、`fragment_poster_wall.xml`、`fragment_search.xml`、`fragment_settings.xml`、`dialog_global_search.xml`、`view_mini_player.xml`、`PosterAdapter.kt`（分辨率角标文字固定白色）

### 删除（侧栏移除后不再引用）
- `ui/home/SidebarLibraryAdapter.kt`、`layout/item_sidebar_library.xml`、`drawable/ic_menu_hamburger.xml`、`drawable/bg_sidebar_item.xml`
- 字符串 `home_toggle_sidebar`、`home_sidebar_libraries`

## 验证命令及结果

- `. .\scripts\env.ps1; .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon --console=plain`
  - 结果：`BUILD SUCCESSFUL`；单元测试 20 个测试类、62 条用例，0 失败、0 错误。
- MuMu（`127.0.0.1:16384`）安装后用 `adb shell cmd uimode night no/yes` 切换主题截图核对：
  - 首页推荐（浅色 / 深色）、电影分类网格、全局搜索弹层、设置页、海报墙、详情页（浅色 / 深色）、播放器（固定深色）显示正常。

## 未覆盖 / 待确认

- 音乐播放页、直播页、登录页未截图核对（均已切换为语义令牌）。
- 详情页背景图在浅色模式下透明度沿用 0.25，若觉得发灰可再单独调低。
