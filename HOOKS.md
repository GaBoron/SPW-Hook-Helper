# API 与能力参考

所有公开接口均位于 `io.github.gaboron.spwhooks` 包下。本库仅负责解析宿主类、字段、方法、调用方与结构描述符，不持有业务回调、UI、权限判断或插件状态。

## 核心入口

### `SpwHooks`

按宿主 `ClassLoader` 创建一个实例，用于解析并按引用标识在内存中缓存成功的 `SpwHooks.Point<T>`。

- `SpwHooks(loader: ClassLoader)`：仅启用内存缓存，不写入磁盘。
- `SpwHooks(loader: ClassLoader, cache: HookPointCache)`：为需要扫描字节码的点位（如 `DesktopHooks.NAVIGATION`、`DesktopHooks.PLAYER_MENU`、`AudioHooks.FILE_DECODER`）启用持久化缓存；简单反射点位不写磁盘。
- `resolve(point: Point<T>): T`：解析指定点位；失败时抛出 `ReflectiveOperationException` 且不缓存失败结果。
- `SpwHooks.VERSION` / `SpwHooks.HOST_VERSION`：当前库版本与目标宿主版本。
- `SpwHooks.Point<T>`：可供调用方自定义扩展点位。

### `HostEvent` 与 `Members`

- `HostEvent`：枚举常用宿主控制与变更事件的完整 JVM 签名，调用 `HostEvent.<name>.resolve(loader)` 返回已开启可访问性的 `Method`。
- `Members`：按内部类名、方法/字段名与 JVM 描述符解析 `Method` 或 `Field`（不初始化目标类）。

## 统一持久化点位缓存（`HookPointCache`）

`HookPointCache` 用于缓存耗时的宿主字节码扫描与点位解析结果（仅保存描述符与条目路径，不缓存 `ClassLoader`、宿主对象或 `HookHandle`）。

### 创建方式

- `HookPointCache.at(file: Path)`：在调用方指定路径维护单个缓存文件（适合复用插件自己的缓存目录）。
- `HookPointCache.forPlugin(pluginId: String)`：在系统用户缓存目录下的 `spw-hook-helper/<pluginId>/hook-points.properties` 中为每个插件独立存储。
- `HookPointCache.disabled()`：禁用持久化缓存（默认行为）。

### 绑定与失效恢复规则

- **绑定条件**：每份缓存文件绑定宿主归档真实文件的 SHA-256、文件大小、修改时间、`SpwHooks.VERSION` 与点位标识（`pointId`）；目录形式的未打包类路径不会写入磁盘。
- **原子写入与单文件隔离**：写入时先创建同目录临时文件再原子替换目标文件，并附带完整内容校验和；宿主或 Helper 升级后覆盖同一文件，不会无限积累旧缓存，各插件之间无运行时共享依赖。
- **自动恢复**：文件损坏、校验失败、版本不匹配或字段非法时自动回退为缓存未命中。若已缓存的点位在实际反射解析或 Hook 注册阶段失败，调用 `cache.invalidate(pointId)` 后重新扫描即可恢复：

```kotlin
val host = WorkshopApi.instance.javaClass
val identity = cache.identityOf(host)
val cached = identity?.let { cache.read(it, HostUiDiscovery.POINT_ID, HostUiDiscovery.CACHE_CODEC) }
val targets = cached ?: HostUiDiscovery.discover(HostBytecodeIndex.read(host)).also { fresh ->
    if (identity != null) cache.write(identity, HostUiDiscovery.POINT_ID, HostUiDiscovery.CACHE_CODEC, fresh)
}
```

## 宿主能力清单

| 能力 | 入口类 / 对象 | 适配内容 | 持久化缓存支持 |
| --- | --- | --- | --- |
| 播放服务 | `SpwHooks`、`playback.PlayerControls`、`playback.Transport`、`playback.PlaybackWindow` | Controller、Service 单例与字段、播放暂停、切歌、定位、模式、倍速、音量、窗口与桌面歌词 | 简单反射（仅内存） |
| 命令与事件 | `HostEvent`、`Members` | 播放、队列、设备、设置、导航、搜索与曲库变更的完整 JVM 签名 | 简单反射（仅内存） |
| 播放状态 | `playback.PlaybackProgress`、`playback.PlaybackSpeed`、`playback.VolumeBindings`、`playback.PlaybackState`、`playback.PlaybackSettings`、`playback.OutputState`、`playback.AudioSource` | 播放进度与状态流、配置、音源、设备与输出格式、实时会话角色 | 简单反射（仅内存） |
| 媒体与封面 | `SpwHooks`、`playback.ArtworkBindings`、`navigation.StateTargets` | 媒体字段、进度与封面状态流、引用计数位图、封面更新与尺寸变更 | 简单反射（仅内存） |
| 系统媒体 | `playback.MediaSession`、`playback.MediaDisplay`、`playback.SessionBindings` | JMTC 同步任务、元数据、播放状态、时间线、执行器与 SMTC 适配器 | 简单反射（仅内存） |
| 队列 | `QueueLayout`、`queue.QueueCommands`、`queue.HostQueueSelection`、`queue.PlaybackModes`、`playback.QueueInsertion`、`playback.TogetherBindings` | 原始与随机顺序、双索引、槽位与重复曲目、插入、选曲与会话命令 | 简单反射（仅内存） |
| 歌词 | `lyrics.NativeLyricsTarget`、`lyrics.PlayerLyrics`、`lyrics.HostPlaybackClock`、`lyrics.ObjectGraphProbe`、`lyrics.SpwPlaybackLyricsReloader` | 原生歌词调用点（需 ASM）、歌词文档、行起止时间、播放时钟与重新加载 | `NativeLyricsTarget.discover(host, cache)`（`POINT_ID = "lyrics.nativeTarget.index"`） |
| 曲库 | `library.LibraryRefresh`、`library.LibraryIndexTargets`、`library.TrackRows`、`library.PlaylistRows` | 扫描状态、分组索引、列表与网格状态、曲目、回放增益、歌单及成员 | 简单反射 / 局部类解析 |
| 音频 | `AudioHooks`、`audio.DecoderBindings`、`audio.CurrentSource`、`audio.MixTargets`、`audio.AudioImportTargets`、`audio.NebulaAccess`、`audio.PlayerVolume` | BASS 文件流与解码器、混音生命周期（`MixTargets` 需 ASM）、导入与标签、设备及音量 | `AudioHooks.FILE_DECODER` 支持 `SpwHooks(loader, cache)` |
| 导航与菜单 | `DesktopHooks`、`navigation.HostBytecodeIndex`、`navigation.HostUiDiscovery`、`navigation.HostPlayerMenuDiscovery`、`navigation.DesktopDiscovery`、`navigation.EntryBindings`、`navigation.PageTargets`、`navigation.NativeNavigation`、`navigation.PageNavigation`、`navigation.WindowSettings`、`navigation.MenuBindings`、`navigation.TrackFields`、`navigation.ModeTargets` | 页面栈、路由、导航提供器、窗口动作、播放菜单构造、曲目字段与模式控件 | `DesktopHooks.*` 支持 `SpwHooks(loader, cache)`；`HostUiDiscovery.CACHE_CODEC` 与 `HostPlayerMenuDiscovery.CACHE_CODEC` |
| Compose 页面 | `compose.DesktopUi`、`compose.Site`、`compose.NativePlayerTarget`、`compose.HostPlayerTarget`、`compose.SidebarSymbols`、`compose.SidebarRoute`、`compose.SidebarBindings`、`compose.LayoutNodes` | 桌面区域扫描、播放器层（`NativePlayerTarget` 需 ASM）、展开状态、侧栏行与节点 | `DesktopUi(host, section, cache)`、`NativePlayerTarget.discover(host, cache)`、`HostPlayerTarget.discover(host, cache)` |
| Compose 控件 | `compose.PlayerBarTargets`、`compose.QueuePopup`、`compose.ProgressTargets`、`compose.SeekTargets`、`compose.VolumeTargets`、`compose.PopupGlass`、`compose.PlayerPopups` | 播放栏、队列弹窗、进度拖动、歌词预览、音量与设备弹窗、歌词子菜单与底部面板 | 通过 `DesktopUi` 使用 |

## 调用约定与安全边界

- **唯一性校验**：普通方法按完整签名或唯一结构定位，Compose 入口同时校验调用方类，防止误替换其他界面的同名组件。发现缺失、歧义或访问受限时立即报错。
- **权限与生命周期**：调用方应在注册 Hook 前检查宿主权限（如 `PluginPermission.CLASS_TRANSFORM`），在功能边界捕获反射/链接异常，失败时回滚已注册句柄并保留宿主原行为。
- **线程与性能**：字节码扫描应在插件初始化或后台线程执行一次，不要在渲染帧、动画回调或音频回调中触发扫描。
