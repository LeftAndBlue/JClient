# 坚果 N1S Pro 至臻版轻量化 Jellyfin 客户端（JellyLite TV）模块与接口设计文档

- **目标设备**：坚果 N1S Pro 至臻版（MT9669 / 4GB RAM + 64GB ROM / Bonfire OS 基于 Android 11）
- **服务端版本**：Jellyfin 10.10.x
- **文档日期**：2026-12-18
- **修订**：2026-12-18 v1.2（v1.1 新增进度条预览图、海报墙、剧集信息与演员照片、杜比视界双内核、杜比音效直通；v1.2 新增 Gitee Go 自动发布与内置更新）

---

## 1. 总体架构与工程约束

### 1.1 技术基线
- **开发栈**：Kotlin + 原生 Android View（ViewBinding + RecyclerView）+ Coroutines/Flow + OkHttp + kotlinx.serialization + Coil
- **播放内核（双内核分工）**：**主内核 `dev.jdtech.mpv:libmpv`**（影剧 / 音乐 / Live TV，保住 ASS 特效字幕）+ **DV 专用 Media3 ExoPlayer 1.11.1**（仅引入 `media3-exoplayer`、`media3-datasource-okhttp`、`media3-ui`；`ui` 只用 `SubtitleView`，不用 `PlayerView`），包体增量约 2–3 MB。原因：`libmpv` 走 FFmpeg MediaCodec 时按普通 HEVC 解码，无法输出真杜比视界（P8 仅出 HDR10 基础层、P5 会偏绿紫）。
- **网络策略**：局域网直连（Direct Play），不实现服务端转码协商；请求头统一走 Jellyfin 10.10 标准 `Authorization: MediaBrowser ...`。
- **打包策略**：启用 R8 裁剪 + Gradle ABI Split，分别输出 `armeabi-v7a` 与 `arm64-v8a` 独立 APK（单包目标约 **18–25 MB**，兼容 MT9669 32 位用户态固件）。

### 1.2 工程分层（轻三层，单 Activity）

```text
app/src/main/java/com/jmgo/jellylite/
├── core/
│   ├── auth/        # 服务器配置、Token 持久化（Keystore AES-GCM 加密 + DataStore）
│   ├── settings/    # 播放设置（音频直通模式、DV 引擎模式，DataStore）
│   ├── update/      # Gitee 发行版内置更新（检查、ABI 匹配、下载、SHA-256 校验、FileProvider 安装）
│   ├── network/     # OkHttp 单例、AuthInterceptor、JellyfinApiClient、DTO 模型
│   ├── cache/       # 目录/筛选结果内存缓存（LruCache + TTL，SWR 秒出图）
│   └── image/       # Coil 全局配置（强制 WebP + 限宽 + 禁用大图硬件抖动）
├── player/
│   ├── engine/      # PlaybackEngine 统一接口、EngineSelector 内核选择
│   ├── mpv/         # MpvEngine 单例封装（Surface 绑定、属性观察、指令封装）
│   ├── exo/         # Media3 ExoEngine，仅用于杜比视界片源
│   ├── capability/  # 运行时设备能力检测（DV 解码器、HDR 类型、杜比音频直通）
│   ├── audio/       # AudioOutputPolicy（决定直通或软解成 PCM）
│   ├── trickplay/   # 进度条预览图的拼图定位与预取
│   ├── video/       # 影剧播放控制（断点续播、进度上报、音轨/字幕切换、自动连播）
│   ├── music/       # 音乐播放队列管理（复用 MpvEngine vid=no、后台常驻迷你栏）
│   └── livetv/      # 直播流打开/关闭（LiveStreamId 生命周期管理、切台复用）
└── ui/
    ├── MainActivity.kt      # 单 Activity 容器 + 全局遥控器按键/迷你音乐栏协调
    ├── common/              # 公共基类、Navigator、遥控器节流/焦点记忆、PosterAdapter 复用海报卡片
    ├── login/               # 服务器输入 + 账密 / Quick Connect 登录
    ├── home/                # 左侧极简导航 rail + 右侧「继续观看」与媒体库海报行
    ├── library/             # 影视海报墙网格 + 顶部极简筛选条（类型/年份/评分/收藏/已看/排序）
    ├── detail/              # 电影/剧集详情 + 演员照片行 + 季/集横向快选 + 媒体角标 + 收藏/已看按钮
    ├── search/              # 遥控器友好搜索页
    ├── music/               # 专辑/歌手/歌曲列表 + 歌词/封面极简播放页
    ├── livetv/              # 左侧频道列表 + 当前/下一档 EPG 节目单 + 全屏切台
    ├── settings/            # 播放设置页（杜比音效直通 / 杜比视界内核切换）
    ├── update/              # 更新弹窗、下载进度框与未知来源授权引导
    └── player/              # 全屏视频/直播播放页 + 进度条预览图 + 轻浮层（选集/音轨/字幕/频道）
```

---

## 2. 核心模块设计

| 模块 | 职责边界 | 防卡顿 / 轻量化关键设计 |
| :--- | :--- | :--- |
| **Auth 模块** | 单服务器单账号管理（地址、UserId、AccessToken、DeviceId），支持账密与 Quick Connect | 不做多账号池；本地持久化后冷启动直进首页（< 1s） |
| **Network & Cache** | 封装 Jellyfin 10.10 REST API；提供内存级 SWR 缓存 | 列表接口严格限制 `Fields` 与 `Limit=40` 分页加载；切库先出缓存再静默刷新 |
| **Image 模块** | 统一拼接 Jellyfin 图片 URL 与 Coil 加载策略 | **禁止焦点移动切换全屏背景大图**；封面固定 `fillWidth=300&quality=75&format=WebP`；快速连按方向键时暂停离屏解码 |
| **Library & Filter** | 影视网格浏览、搜索、收藏、已看/未看、类型/年份/评分筛选与排序 | 筛选条件保存在内存状态；类型/年份字典首次拉取后整会话缓存 |
| **MpvEngine（核心）** | 单例持有 `libmpv` 上下文与回调桥接 | **切集/切台/切歌不销毁实例**，直接 `loadfile <url> replace`；切换视频/音乐模式仅切 `vid=auto` / `vid=no` |
| **Video 模块** | 影剧直放、断点续播、定时上报进度、音轨/字幕热切换 | 内嵌轨道优先用 `mpv` 本地探测（支持 ASS/PGS/SRT/SUP），外挂字幕按 Jellyfin 返回列表通过 `sub-add` 挂载 |
| **Music 模块** | 专辑/歌曲浏览、播放列表、顺序/单曲/随机、跨页持续播放 | 复用 `MpvEngine` 无损直放 FLAC/MP3/AAC/OGG；退回首页后仅保留底部极简迷你条，不占前台焦点 |
| **Live TV 模块** | 频道列表、EPG 节目单（正在播放 + 后续节目）、全屏上下键换台 | 切台前务必关闭上一个 `LiveStreamId` 释放服务端 Tuner；优先直连源流减少中转延迟 |
| **海报墙** | 媒体库默认竖版 2:3 海报网格（卡片带年份、评分角标），首页各行复用同一海报卡片 | 封面仍固定 `fillWidth=300` WebP；仍然严禁焦点移动切换全屏背景大图 |
| **详情与演员** | 展示剧集信息（简介/分级/发行年份/标签/媒体规格角标）、季/集缩略图与演员照片行 | 仅进入详情页时拉取 `People`；演员头像用 `fillWidth=160`；最多展示前 20 位 `Actor`；详情背景图仅进页加载一次 |
| **进度条预览图** | 快进/快退时按 Jellyfin Trickplay 拼图显示对应时间点缩略图 | 按 `Interval` 计算帧位置；起播后预取当前位置附近 ±1 张拼图；LruCache 缓存拼图，仅快进/快退时渲染 |
| **杜比视界双内核** | 运行时判定片源 DV（P5/P8）与设备解码能力，满足条件走 ExoPlayer，否则走 `libmpv` | 非 DV 与 P7 双层均走 `libmpv` 保住 ASS 特效；切换内核前先停另一内核并解绑 Surface |
| **杜比音效** | 运行时检测 AC3 / E-AC3 / E-AC3-JOC / TrueHD 直通能力，支持直通或软解成 PCM | 自动检测并支持设置页三态切换（自动 / 强制直通 / 强制解码） |

---

## 3. Jellyfin 10.10.x 接口设计

### 3.1 公共请求头（所有受保护接口必带）
```http
Authorization: MediaBrowser Client="JellyLiteTV", Device="JMGO-N1S-Pro", DeviceId="<uuid>", Version="1.0.0", Token="<accessToken>"
Accept: application/json
```
*(登录前省略 `Token` 字段；`libmpv` 通过 `http-header-fields` 只传 `X-Emby-Token`，因为 `MediaBrowser` 头里的逗号会被 `mpv` 当作列表分隔符拆开；ExoPlayer、Coil、OkHttp 均走 `AuthInterceptor` 注入的标准 `MediaBrowser` 头。)*

### 3.2 接口清单与裁剪策略

#### A. 认证与基础信息
| 功能 | 方法与路径 | 关键参数 / 请求体 | 说明 |
| :--- | :--- | :--- | :--- |
| 服务连通检查 | `GET /System/Info/Public` | 无 | 校验地址与服务端版本 |
| 账密登录 | `POST /Users/AuthenticateByName` | `{"Username":"...","Pw":"..."}` | 返回 `AccessToken` 与 `User.Id` |
| Quick Connect 发起 | `POST /QuickConnect/Initiate` | 无 | 获取短码 `Code` 与 `Secret`，电视输入最友好 |
| Quick Connect 轮询 | `GET /QuickConnect/Connect?secret={s}` | `secret` | `Authenticated=true` 后换 Token |
| Quick Connect 换证 | `POST /Users/AuthenticateWithQuickConnect` | `{"Secret":"..."}` | 返回 `AccessToken` 与 `User.Id` |
| 顶层媒体库列表 | `GET /Users/{userId}/Views` | 无 | 区分 `CollectionType`（`movies`/`tvshows`/`music`/`livetv`） |

#### B. 影视浏览、继续观看、搜索、筛选与排序
| 功能 | 方法与路径 | 关键查询参数 | 性能优化点 |
| :--- | :--- | :--- | :--- |
| 继续观看 | `GET /Users/{userId}/Items/Resume` | `Limit=12&MediaTypes=Video&Fields=PrimaryImageAspectRatio` | 只拉少量条目，首页首屏直出 |
| 剧集下一集 | `GET /Shows/NextUp` | `UserId={u}&Limit=12&Fields=PrimaryImageAspectRatio` | 追剧直达下一集 |
| 媒体库列表 + 筛选排序 | `GET /Users/{userId}/Items` | `ParentId={libId}&Recursive=true&IncludeItemTypes=Movie,Series`<br>**筛选**：`Filters=IsFavorite` / `IsPlayed` / `IsUnplayed`，`Genres={g}`，`Years={y}`，`MinCommunityRating={r}`<br>**排序**：`SortBy=DateCreated,CommunityRating,PremiereDate,SortName` + `SortOrder=Ascending/Descending`<br>**分页**：`StartIndex=0&Limit=40` | **严禁传 `Overview`/`People`/`MediaStreams`**；只取 `BasicSyncInfo` 等最小必要字段 |
| 筛选字典（类型/年份） | `GET /Items/Filters` | `UserId={u}&ParentId={libId}` | 一次拉取该库所有可用 `Genres` 与 `Years`，本地缓存 |
| 关键字搜索 | `GET /Users/{userId}/Items` | `SearchTerm={q}&Recursive=true&IncludeItemTypes=Movie,Series,Audio,MusicAlbum&Limit=30` | 遥控器输入防抖 400ms |
| 单项详情 | `GET /Users/{userId}/Items/{itemId}` | `Fields=Overview,Genres,People,Studios,Taglines,Trickplay,MediaSources,MediaStreams,ChildCount` | 进入详情页才拉简介、演员、Trickplay 与音轨/字幕信息（列表仍严禁带 `People`/`Overview`/`MediaStreams`）；`OfficialRating`/`CommunityRating`/`ProductionYear`/`PremiereDate`/`Status` 默认返回，无需写进 `Fields` |
| 剧集季/集列表 | `GET /Shows/{seriesId}/Seasons`<br>`GET /Shows/{seriesId}/Episodes` | `UserId={u}&SeasonId={sid}&Fields=Overview,MediaSources,PrimaryImageAspectRatio` | 预拉当前季剧集，带 `PrimaryImageAspectRatio` 用于展示单集缩略图，切集零等待 |

#### C. 收藏与已看状态（Jellyfin 10.10 规范路由）
| 功能 | 方法与路径 | 说明 |
| :--- | :--- | :--- |
| 收藏 / 取消收藏 | `POST /UserFavoriteItems/{itemId}`<br>`DELETE /UserFavoriteItems/{itemId}` | 本地立即乐观更新 UI 图标，失败回滚 |
| 标记已看 / 未看 | `POST /UserPlayedItems/{itemId}`<br>`DELETE /UserPlayedItems/{itemId}` | 同步刷新「继续观看」与列表筛选结果 |

#### D. 影剧直放与播放进度同步
| 功能 | 方法与路径 | 关键参数 / 说明 |
| :--- | :--- | :--- |
| 视频直放流 | `GET /Videos/{itemId}/stream?static=true&mediaSourceId={msId}` | 直接交由 `libmpv` 打开；多版本影片通过 `mediaSourceId` 指定 |
| 外挂字幕拉取 | `GET /Videos/{itemId}/{msId}/Subtitles/{index}/Stream.{ext}` | 仅针对 `IsExternal=true` 的外挂字幕，通过 `mpv sub-add` 加载 |
| 上报开始播放 | `POST /Sessions/Playing` | `ItemId`, `MediaSourceId`, `PlayMethod="DirectPlay"`, `PositionTicks` |
| 上报播放进度 | `POST /Sessions/Playing/Progress` | 每 15 秒及暂停/快进时上报 `PositionTicks`、`IsPaused` |
| 上报停止播放 | `POST /Sessions/Playing/Stopped` | 退出或切集前上报最终 `PositionTicks`，保证断点精准 |

#### E. 音乐库播放
| 功能 | 方法与路径 | 关键参数 / 说明 |
| :--- | :--- | :--- |
| 专辑/歌手/歌曲列表 | `GET /Users/{userId}/Items` | `ParentId={musicLibId}&Recursive=true&IncludeItemTypes=MusicAlbum` 或 `Audio`，支持 `Filters=IsFavorite` 与排序 |
| 专辑下曲目 | `GET /Users/{userId}/Items` | `ParentId={albumId}&SortBy=ParentIndexNumber,IndexNumber` |
| 音频无损直放流 | `GET /Audio/{itemId}/stream?static=true` | 交给 `libmpv`（`vid=no`）直接解码原文件（FLAC/APE/MP3 等） |
| 歌词（可选增强） | `GET /Audio/{itemId}/Lyrics` | Jellyfin 10.10 原生支持结构化歌词接口，音乐播放页可直接渲染 |

#### F. 直播电视（IPTV / 电视指南）
| 功能 | 方法与路径 | 关键参数 / 说明 |
| :--- | :--- | :--- |
| 频道列表 | `GET /LiveTv/Channels` | `UserId={u}&EnableImages=true&EnableUserData=true&AddCurrentProgram=true`（直接附带当前节目，省一次请求） |
| 节目指南（EPG） | `GET /LiveTv/Programs` | `UserId={u}&ChannelIds={ids}&MinStartDate={now}&MaxEndDate={+6h}`（按需拉未来 6 小时窗口，不拉全周防卡顿） |
| 打开直播流 | `POST /Items/{channelId}/PlaybackInfo` | Body：`{"UserId":"...","AutoOpenLiveStream":true}`；返回 `MediaSources[0].LiveStreamId` 与流地址 |
| 拉取直播流 | 优先直放 `MediaSource.Path`（若局域网可达的 M3U8/TS）；否则 `GET /Videos/{channelId}/stream?static=true&LiveStreamId={lsId}&MediaSourceId={msId}` | 直接交由 `libmpv` 播放，支持 TS/HLS/MPEG-2/H.264/HEVC |
| **关闭直播流（关键）** | `POST /LiveTv/LiveStreams/Close?liveStreamId={lsId}` | **切台或退出播放页必须调用**，否则会占满服务端 Tuner 连接数导致后续黑屏 |

#### G. 封面、演员与详情背景图片接口
- **封面海报**：`{server}/Items/{itemId}/Images/Primary?fillWidth=300&quality=75&format=WebP&tag={imageTag}`
- **演员头像**：`{server}/Items/{personId}/Images/Primary?fillWidth=160&quality=75&format=WebP&tag={PrimaryImageTag}`
- **详情背景**：`{server}/Items/{itemId}/Images/Backdrop/0?fillWidth=1280&quality=60&format=WebP&tag={BackdropImageTags[0]}`（仅在进入详情页时加载一次）
- 带上 `tag` 参数后，Coil 的磁盘缓存可长期命中，二次进库零网络请求。

#### H. 进度条预览图（Trickplay，Jellyfin 10.10）
- **元数据位置**：详情接口 `Fields=Trickplay` 返回 `BaseItemDto.Trickplay`（结构为 `Map<mediaSourceId, Map<widthStr, TrickplayInfo>>`），`TrickplayInfo` 包含 `Width`、`Height`、`TileWidth`、`TileHeight`、`ThumbnailCount`、`Interval`（毫秒）、`Bandwidth`；依赖服务端已开启 Trickplay 预览图生成。
- **拼图接口**：`GET /Videos/{itemId}/Trickplay/{width}/{index}.jpg?mediaSourceId={msId}`，每张返回包含 `TileWidth × TileHeight` 个缩略图的拼图大图。
- **帧定位算法**：
  - 第 `n` 帧：`n = positionMs / Interval`
  - 每张拼图帧数：`perTile = TileWidth * TileHeight`
  - 拼图序号：`tileIndex = n / perTile`
  - 拼图内坐标：`col = (n % perTile) % TileWidth`，`row = (n % perTile) / TileWidth`（裁剪区域 `cropX = col * Width`，`cropY = row * Height`）

---

## 4. `libmpv` 引擎与 MT9669 专项调优设计

### 4.1 `MpvEngine` 初始化参数（默认假设，上机后可微调）

```text
# 硬件解码优先（MT9669 MediaCodec 4K HEVC/H.264/VP9，失败自动回退软解）
hwdec=mediacodec,mediacodec-copy
vo=gpu
gpu-context=android
opengl-es=yes

# 字幕渲染（完美支持 ASS/SSA 特效与 PGS 图形字幕）
sub-auto=no                 # 由客户端精准管理外挂字幕，避免重复探测
sub-ass-override=no         # 保留动漫 ASS 原生特效排版
blend-subtitles=no

# 局域网秒开 + 防抖缓冲策略
cache=yes
cache-secs=20               # 局域网 20 秒前瞻缓冲（约占 40-120MB RAM，4GB 内存绰绰有余）
demuxer-max-bytes=64MiB
demuxer-max-back-bytes=16MiB
demuxer-readahead-secs=15
network-timeout=10

# 音频输出
ao=audiotrack,opensles
```

### 4.2 三种场景复用状态机

| 场景 | `mpv` 模式切换 | 切源行为 |
| :--- | :--- | :--- |
| **影剧播放** | `vid=auto`，绑定 `SurfaceView` | 切集调用 `loadfile <nextUrl> replace` + `start=<resumeSec>`；同步挂载外挂字幕 |
| **音乐播放** | `vid=no`，解绑视频 `Surface` | 切歌 `loadfile <audioUrl> replace`；退回首页列表时引擎保持运行，底部浮条显示曲名/进度 |
| **Live TV** | `vid=auto`，`cache-secs=5`（降低切台延迟） | 切台先异步 `Close` 上一 `LiveStreamId`，再请求新 `PlaybackInfo` 并 `loadfile replace` |

> **关键坑点预案**：
> 1. **切集卡顿/黑屏**：不要在切集时 `destroy` + `create` `MPVLib`；保持整个播放会话共用单一 `MpvEngine` 实例。
> 2. **ASS 字体缺失**：部分动漫 ASS 字幕引用中文字体若未内封进 MKV，需打包一个轻量兜底中文字体（或指定系统 `NotoSansCJK`）并通过 `sub-font` / `osd-font` 配置，避免方块乱码。
> 3. **视频/音乐互斥**：点播视频或直播前，自动停止音乐队列并清空迷你栏；进入音乐播放时自动关闭活跃的 `LiveStreamId`。

### 4.3 杜比视界内核选择规则

- **片源 DV 判定**：视频 `MediaStream` 的 `VideoRangeType` 以 `DOVI` 开头（如 `DOVI`、`DOVIWithHDR10`、`DOVIWithHLG`、`DOVIWithSDR`），或 `DvProfile != null`。
- **设备能力判定**：通过 `MediaCodecList(REGULAR_CODECS)` 检测是否存在支持 `video/dolby-vision` 的解码器。`Display.HdrCapabilities` 是否包含 `HDR_TYPE_DOLBY_VISION` 仅记录日志供排查，不作为拦截门槛（投影固件可能内部完成 DV 映射）。
- **内核选择**：
  - 片源为 **Profile 5 或 Profile 8** + 设备存在 `video/dolby-vision` 解码器 + 设置为自动（非强制 `mpv`）→ 走 **Media3 ExoPlayer**。
  - **Profile 7（双层）**与其余所有片源 → 走 **`libmpv`**（播基础层并保住 ASS 特效字幕）。
  - 设备不支持 DV 解码器时 → 回退 **`libmpv`** 播 HDR10 基础层；若片源为 **Profile 5**，弹 OSD 提示「设备不支持杜比视界，画面可能偏色」。
- **Exo 路径已知限制**：Media3 路径支持内封 PGS/SRT 与外挂 SRT（通过 `SubtitleView` 渲染），但 **ASS 字幕仅能渲染纯文本而无特效排版**。
- **双内核切换约束**：`Surface` 同一时刻只能绑定一个内核；切换内核前务必先停止另一个内核并调用 `detachSurface()`。

### 4.4 杜比音效输出策略

- **能力检测**：Android API 29+ 通过 `AudioTrack.isDirectPlaybackSupported(AudioFormat, AudioAttributes)` 逐项检测 `ENCODING_AC3`、`ENCODING_E_AC3`、`ENCODING_E_AC3_JOC`（Atmos）、`ENCODING_DOLBY_TRUEHD`；API 29 以下视为不支持直通（回退软解）。
- **三态模式**（设置页可选）：`AUTO`（自动，按检测结果直通） / `PASSTHROUGH`（强制直通） / `DECODE`（强制软解成 PCM）。
- **`mpv` 路径**：依据决策结果动态拼接 `audio-spdif` 参数（例如 `ac3,eac3,truehd`，仅包含允许直通的格式）；`DECODE` 模式下置空。
- **Exo 路径**：`DefaultAudioSink` 使用基于 `Context` 的 `AudioCapabilities` 处理直通；`DECODE` 模式下禁用直通输出。
- **上机验证注记**：MT9669 Audio HAL 对直通与 HDMI ARC/eARC 透传的具体行为**需上机实测确认**。

---

## 5. 遥控器交互与防丢焦设计

针对坚果 N1S Pro 蓝牙遥控器（方向键、OK、返回、菜单、音量）：

| 页面 | 按键映射 | 交互细节 |
| :--- | :--- | :--- |
| **全局导航** | 左键切到侧边栏、右键回内容区、返回键逐级回退 | 侧边栏与内容区各自记录**最后焦点位置（Focus Memory）**，左右切回不跳回第一项 |
| **列表/网格页** | 上下左右选片、**菜单键**快速呼出筛选/排序栏、长按 OK 快捷收藏/标记已看 | 方向键长按做 **60ms 节流（Throttle）**，防止快速连按积压布局计算造成卡顿 |
| **详情页** | 上下切换：简介/按钮区 → 季列表 → 剧集横向行 → 演员横向行（左右聚焦选人） | 演员行可独立聚焦浏览；背景图仅进入页面时加载一次 |
| **视频播放页** | **OK**：暂停/继续<br>**左/右**：短按 ±10s，长按加速快进退（同时在进度条上方显示 Trickplay 预览图，松手 **800ms** 后隐藏）<br>**上键**：极简选集条<br>**下键 / 菜单键**：音轨 / 字幕 / 播放倍速浮层 | 浮层用纯色半透明圆角背景，**不做高斯模糊**（MT9669 实时 Blur 极易掉帧） |
| **设置页** | 上下选择设置项，**OK / 左 / 右** 切换枚举选项，返回键保存并退出 | 切换「杜比音效输出」与「杜比视界内核」模式 |
| **直播播放页** | **上/下键**：直接切换上/下一个频道<br>**OK / 左键**：左侧滑出极简频道+当前节目单 | 换台先在右上角立即显示频道名与节目名，后台异步起流，体感更跟手 |
| **音乐播放** | 浏览页时按**菜单键**或切到底部迷你栏可快捷暂停/下一首 | 不抢占正常浏览的上下左右焦点 |

---

## 6. 建议的迭代实施顺序（M1 → M3）

为了最快在你的投影仪上验证“流畅度 + ASS 特效字幕”核心诉求，建议分 3 个可安装验证的里程碑推进：

1. **M1（核心骨架 + 极致影剧播放，优先上机实测）**
   - 环境搭建（轻量 Android CLI SDK + ADB 无线推送脚本）
   - 登录（账密 + Quick Connect）、首页（侧边栏 + 继续观看 + 海报卡片行）、媒体库海报墙（2:3 海报 + 年份/评分角标）、详情（剧集信息/单集缩略图/演员照片/媒体角标）、设置页
   - 集成 `libmpv` + `Media3 ExoPlayer` 双内核完成 4K 硬解、杜比视界（P5/P8）/杜比音效直通自动决策、ASS/PGS 字幕、Trickplay 进度条预览图、音轨切换、断点续播与切集复用
2. **M2（筛选、收藏、状态与搜索补齐）**
   - 收藏 / 已看 / 未看标记与乐观更新
   - 顶部极简筛选排序栏（类型 / 年份 / 评分 / 收藏 / 已看 / 排序方式）
   - 遥控器搜索页
3. **M3（音乐库 + Live TV 直播电视）**
   - 音乐库浏览、`libmpv(vid=no)` 后台播放队列、歌词展示、迷你控制栏
   - Live TV 频道列表、EPG 节目单、全屏上下键切台与 `LiveStreamId` 释放

---

## 7. 版本发布与内置更新（Gitee Go + Releases）

### 7.1 版本号与正式签名约定
- **版本号唯一来源**：根目录 `version.properties` 维护 `versionName` 与 `versionCode`（规则：`versionCode = major * 10000 + minor * 100 + patch`，如 `1.0.0` → `10000`）。
- **正式签名一致性**：覆盖安装要求所有发版 APK 使用同一证书签名。本地通过根目录未入库的 `keystore.properties` 签名；CI 通过环境变量（`JCLIENT_KEYSTORE_FILE` / `JCLIENT_KEYSTORE_PASSWORD` / `JCLIENT_KEY_ALIAS` / `JCLIENT_KEY_PASSWORD`）注入签名；CI 脚本严禁回退至 debug 签名发布。

### 7.2 Gitee Go 自动发布流水线
- **触发条件**：`.workflow/release.yml` 监听 `v*` 标签推送（如 `v1.0.0`），并校验 Git Tag 与 `version.properties` 一致。
- **构建与发版脚本**：`ci/gitee-release.sh` 依次完成：按需安装 Android SDK 37（缓存至 `~/android-sdk`）→ 解码 Base64 密钥库 → 执行 `./gradlew :app:assembleRelease` → 重命名产物并生成 `update.json` → 调用 Gitee OpenAPI v5 创建发行版并上传资产。
- **发行版资产清单**：
  - `JellyLiteTV-v<versionName>-armeabi-v7a.apk`
  - `JellyLiteTV-v<versionName>-arm64-v8a.apk`
  - `update.json`（包含 `versionCode`、`versionName`、`tag`、`changelog` 与分架构 `file` / `sha256` / `size`）
- **Gitee Go 保密参数清单**（前缀禁止使用 `GITEE_` / `GO_`）：
  - `RELEASE_TOKEN`（具备 `projects` 权限的 Gitee 私人令牌）
  - `JCLIENT_KEYSTORE_B64`、`JCLIENT_KEYSTORE_PASSWORD`、`JCLIENT_KEY_ALIAS`、`JCLIENT_KEY_PASSWORD`

### 7.3 客户端内置更新流程
- **独立匿名网络栈**：`UpdateHttp` 独立构建纯净 OkHttpClient（不挂业务 `AuthInterceptor`），匿名请求公开仓库 `GET https://gitee.com/api/v5/repos/{owner}/{repo}/releases/latest`；APK 内不打包任何 Token。
- **检查时机与策略**：
  - **启动静默检查**：`MainActivity` 首次创建延迟 3 秒检查一次；若为 `UpToDate`、`Failed` 或命中用户忽略的 `ignoredVersionCode`，均静默不打扰。
  - **设置页手动检查**：设置页提供「检查更新（当前 vX.Y.Z）」，无论成功、已是最新或失败均给明确提示。
- **下载校验与安装**：
  - 通过 `AbiSelector` 按 `Build.SUPPORTED_ABIS` 顺序匹配对应 APK，流式写入 `cacheDir/updates/*.part` 并同步计算大小与 **SHA-256**，校验失败自动删包报错。
  - 校验通过后检查 `PackageManager.canRequestPackageInstalls()`（需声明 `REQUEST_INSTALL_PACKAGES`）；未授权时引导跳转系统「安装未知应用」设置页，已授权则通过 `FileProvider`（`${applicationId}.fileprovider`）拉起系统安装器。
