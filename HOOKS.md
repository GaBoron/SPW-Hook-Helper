# API 参考

[返回 README](README.md) · [接入方式](README.md#接入方式)

本库的根包为 `io.github.gaboron.spwhooks`。下面按使用流程与宿主能力介绍接口，类名均相对于该根包。

## 核心接口

在插件启用时获取宿主类加载器，为该插件创建一份解析器。简单反射点位只在当前 `SpwHooks` 实例中缓存，重新创建实例即可重新解析。

| 接口 | 用途 |
| --- | --- |
| `SpwHooks(loader)` | 创建不使用磁盘缓存的解析器 |
| `SpwHooks(loader, cache)` | 为支持持久化的解析器启用点位缓存 |
| `resolve(point)` | 解析 `SpwHooks.Point<T>`，返回对应类型的结果 |
| `SpwHooks.Point<T>` | 定义自有解析点位；使用对象身份作为内存缓存键 |
| `HostEvent` | 按事件语义定位方法，校验 JVM 签名、声明类型及相关调用关系 |
| `Members.method(...)`、`Members.field(...)` | 按类名、成员名及 JVM 描述符精确解析方法或字段 |
| `SpwHooks.VERSION`、`SpwHooks.HOST_VERSION` | 获取 Helper 版本和目标宿主版本 |

`SpwHooks.resolve` 仅缓存成功的解析结果，失败时抛出 `ReflectiveOperationException`，异常包含版本和点位名称。独立的字节码扫描接口还可能抛出结构校验异常或 I/O 异常。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HostEvent
import io.github.gaboron.spwhooks.SpwHooks

private val hooks = SpwHooks(WorkshopApi::class.java.classLoader)

fun pauseMethod() = HostEvent.pause.resolve(hooks.loader())
```

这段代码仅返回宿主暂停方法的反射对象，不会控制播放，也不会注册 Hook。

## 点位缓存

`HookPointCache` 针对需要扫描宿主字节码的点位。它只保存方法、字段等描述符或扫描索引，不保存宿主实例、类加载器及 Hook 句柄。

### 创建与使用

| 接口 | 用途 |
| --- | --- |
| `HookPointCache.forPlugin(pluginId)` | 按插件 ID 使用独立缓存文件 |
| `HookPointCache.at(file)` | 使用插件自行指定的缓存文件路径 |
| `HookPointCache.disabled()` | 禁用持久化缓存 |
| `identityOf(host)` / `identityOf(archive)` | 从宿主类或归档路径获取缓存身份 |
| `read(identity, pointId, codec)`、`write(...)` | 读取或写入指定点位 |
| `resolve(host, pointId, codec, loader)` | 优先读取缓存，未命中则运行传入的解析函数 |
| `invalidate(pointId)`、`clear()` | 使单个点位或整个缓存失效 |

建议每个插件持有一个缓存实例，并复用于所有支持缓存的扫描入口。同一缓存文件不应由多个独立实例或进程同时写入。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.compose.HostPlayerTarget

private val cache = HookPointCache.forPlugin("your-plugin-id")

fun discoverPlayerTarget(): HostPlayerTarget =
    HostPlayerTarget.discover(WorkshopApi.instance.javaClass, cache)
```

默认文件为：

- Windows：`%LOCALAPPDATA%/spw-hook-helper/<pluginId>/hook-points.properties`
- 其他系统：`$XDG_CACHE_HOME/spw-hook-helper/<pluginId>/hook-points.properties`，未设置时使用 `~/.cache`

插件也可通过 `at(Path)` 将缓存放入自己的数据目录。

### 缓存有效性与恢复

1. 首次解析时扫描宿主，成功后保存点位；以后优先读取缓存。
2. 缓存绑定宿主归档的 SHA-256、文件大小、修改时间、Helper 版本及点位标识。宿主或 Helper 变化、文件校验失败、描述符无法解码时，重新解析。
3. 文件采用临时文件与替换方式保存，在支持原子移动的文件系统上原子替换；缓存使用固定文件，不为每次升级单独保留旧版本。
4. 非归档形式的类路径不使用持久化缓存；要求宿主 JAR 的扫描器仍需要可读取的 JAR。

缓存命中不代表 Hook 已成功安装。若点位在实际绑定或注册阶段失效，应关闭本次已注册的句柄、使对应缓存失效，再重新定位并尝试一次；仍不成功则仅禁用受影响功能。不应将权限不足当作点位失效重复扫描。

```kotlin
cache.invalidate(HostPlayerTarget.POINT_ID)
val fresh = HostPlayerTarget.discover(WorkshopApi.instance.javaClass, cache)
```

若通过 `SpwHooks.resolve` 取得的点位已进入内存缓存，重试前还应创建新的 `SpwHooks` 实例，避免继续使用旧的内存结果。

### 支持持久化缓存的入口

| 入口 | 接入方式 |
| --- | --- |
| `DesktopHooks.NAVIGATION`、`DesktopHooks.PLAYER_MENU` | 使用 `SpwHooks(loader, cache)` |
| `AudioHooks.FILE_DECODER` | 使用 `SpwHooks(loader, cache)` |
| `lyrics.NativeLyricsTarget` | `discover(cache = cache)`，或传入宿主 `File`；支持通过 `scanTarget()` 参与 `HostArchiveScan` |
| `compose.NativePlayerTarget` | `discover(hostFile, cache)`；支持通过 `scanTarget()` 参与 `HostArchiveScan` |
| `audio.MixTargets` | `resolve(hostFile, loader, cache)`；支持通过 `scanTarget(loader)` 参与 `HostArchiveScan` |
| `HostArchiveScan` | 对同一宿主归档合并多个未命中缓存的扫描点位，单次遍历 JAR 并隔离各点位失败 |
| `compose.HostPlayerTarget` | `discover(hostClass, cache)` 或 `discover(archivePath, cache)` |
| `compose.DesktopUi` | `DesktopUi(hostClass, section, cache)` |
| `navigation.HostUiDiscovery`、`navigation.HostPlayerMenuDiscovery` | 使用各自的 `POINT_ID` 与 `CACHE_CODEC` |

其他辅助接口未必提供持久化缓存。不要在每个渲染帧或音频回调中重新创建扫描器。

## 能力索引

### 播放与媒体状态

| 入口（`playback` 包） | 主要用途 |
| --- | --- |
| `PlayerControls`、`Transport`、`PlaybackWindow`、`LyricsPanel` | 播放控制、窗口和桌面歌词 |
| `PlaybackProgress`、`PlaybackSpeed`、`VolumeBindings` | 播放进度、倍速与音量 |
| `PlaybackState`、`PlaybackSettings`、`OutputState`、`AudioSource` | 播放状态、配置、音源与输出设备 |
| `ArtworkBindings` | 封面状态、引用计数位图和尺寸更新 |
| `MediaSession`、`MediaDisplay`、`SessionBindings` | 系统媒体会话、元数据及时间线 |
| `QueueInsertion`、`TogetherBindings` | 队列插入与一起听会话 |

根包的 `SpwHooks` 还提供播放控制器、服务字段、媒体 ID、路径、标题、歌手及歌词时钟等常用反射点位。命令及事件方法统一见 [HostEvent.java](src/main/java/io/github/gaboron/spwhooks/HostEvent.java)。

### 队列与曲库

| 入口 | 主要用途 |
| --- | --- |
| `QueueLayout` | 原始与随机队列、索引及槽位结构 |
| `queue.QueueCommands`、`queue.HostQueueSelection`、`queue.PlaybackModes` | 队列命令、选曲与播放模式 |
| `library.LibraryRefresh`、`library.LibraryIndexTargets` | 曲库刷新、分类索引、列表及网格状态 |
| `library.TrackRows`、`library.PlaylistRows` | 曲目、回放增益、歌单及成员 |

### 歌词与音频

| 入口 | 主要用途 |
| --- | --- |
| `lyrics.NativeLyricsTarget` | 原生歌词调用点及调用方 |
| `lyrics.PlayerLyrics`、`lyrics.TimedLyricLine` | 播放歌词及行起止时间 |
| `lyrics.HostPlaybackClock`、`lyrics.SpwPlaybackLyricsReloader` | 播放时钟与歌词重载 |
| `lyrics.ObjectGraphProbe` | 宿主对象结构探测 |
| `AudioHooks`、`audio.DecoderBindings`、`audio.CurrentSource` | BASS 文件流、解码器与当前音源 |
| `audio.MixTargets`、`audio.AudioImportTargets` | 混音生命周期、导入与标签 |
| `audio.ReplayGainBindings` | 从 applyReplayGain 主线程回调唯一定位播放器增益方法，校验音量平衡开关和当前音源，按 dB 提交或恢复宿主增益 |
| `audio.NebulaAccess`、`audio.PlayerVolume` | 宿主音频元数据接口与音量 |

原生歌词入口、播放器入口与混音扫描依赖 OW2 ASM。

### 导航与菜单

| 入口 | 主要用途 |
| --- | --- |
| `DesktopHooks`、`navigation.HostBytecodeIndex` | 桌面入口与宿主字节码索引 |
| `navigation.HostUiDiscovery`、`navigation.HostPlayerMenuDiscovery`、`navigation.DesktopDiscovery` | 桌面结构与播放器菜单发现 |
| `navigation.EntryBindings`、`navigation.PageTargets`、`navigation.StateTargets` | 页面入口、导航状态及结构 |
| `navigation.NativeNavigation`、`navigation.PageNavigation`、`navigation.Screen` | 宿主导航与页面路由 |
| `navigation.WindowSettings`、`navigation.MenuBindings`、`navigation.TrackFields`、`navigation.ModeTargets`、`navigation.PlaybackModes` | 窗口动作、菜单、曲目字段及模式控件 |

### Compose 界面

| 入口（`compose` 包） | 主要用途 |
| --- | --- |
| `DesktopUi`、`Site` | 界面字节码、方法和调用方 |
| `NativePlayerTarget`、`HostPlayerTarget` | 播放器层与展开状态 |
| `SidebarSymbols`、`SidebarRoute`、`SidebarBindings`、`LayoutNodes` | 侧栏入口、路由、样式与布局节点 |
| `PlayerBarTargets`、`ProgressTargets`、`SeekTargets`、`VolumeTargets` | 播放栏、进度及音量控件 |
| `QueuePopup`、`PopupGlass`、`lyricsSubmenu()`、`playerSheetSite()` | 队列及播放器弹窗、歌词子菜单 |

上述为能力入口索引，具体签名与参数以对应标签中的源码为准。

## 使用约定

- 优先使用 Workshop API 提供的正式接口；仅在缺少正式入口时使用 Helper 解析宿主内部结构。
- 注册 Hook 前检查权限（例如 `PluginPermission.CLASS_TRANSFORM`）。Helper 不负责申请权限、调用业务回调或维护注册句柄。
- 对照签名和调用方确认目标，无法可靠定位时拒绝 Hook，不选取不明确的候选。
- 在插件初始化或后台线程完成解析，停用时释放注册句柄和插件持有的解析对象。
- CI 和发行构建锁定已验证的 Helper 版本。本地联合开发可使用相邻源码检出。

## 宿主变化与扫描失败边界

版本号用于标识验证基准、诊断和缓存失效。解析器使用可验证的结构契约，保留有明确语义的宿主入口、框架类型及必要的 JVM 参数约定。下列规则依赖宿主仍保留相应的元数据、调用关系或字段标签。编译器移除这些证据后，受影响的解析器可能拒绝绑定。

桌面、侧栏、曲库事件和音源等归档查询共享按宿主类隔离的内存索引。第一次查询扫描可读的宿主 JAR，仅保留候选路径，按需解析候选字节码。已缓存的桌面调用方、菜单和解码器会复查对应方法体。缓存格式变化后首次使用会重新定位。

| 点位类别 | 支持的变化 | 明确拒绝的情形 |
| --- | --- | --- |
| `HostEvent`、队列命令 | Kotlin 模块后缀变化、仓库重命名、搜索和选曲回调重排 | 同签名方法无法通过仓库元数据、搜索效果注册、状态写入或播放调用链唯一确认 |
| `QueueLayout`、媒体、进度、输出设备、`NebulaAccess` | 从数据类生成的字符串拼接字节码读取语义标签，再核对字段类型与直接 getter，允许字段和方法重排 | 标签重复、字段类型不符、多个直接 getter 或无法确认字段来源 |
| `AudioHooks.SOURCE`、`ReplayGainBindings` | 通过音频流类型关系、协程构造及播放器调用定位，允许混淆符号和协程编号变化 | 活跃流、文件流、句柄、增益回调或播放器增益方法不唯一 |
| `SidebarSymbols`、`SidebarBindings`、曲库索引 | Compose 跟踪标记、列表调用方、转发方法、泛型状态和构造参数关系，允许嵌套类及成员重排 | 侧栏行转发链、布局签名、状态来源或分组键无法确认 |
| `lyrics.NativeLyricsTarget` | 宿主类与方法名混淆、成员重排、无关重载与干扰类 | 缺少或存在多个 `PlayerLyrics → LyricsContainer` 调用点、调用方式非 `INVOKESTATIC`、默认参数掩码非 `0`、`@Metadata` 时钟参数顺序变化 |
| `audio.MixTargets` | `AutomixController` / `AutomixExecutionEngine` / `PreparedAutomix` / `ActiveAutomix` 内部名混淆、构造字段重排、干扰类 | 任一核心类缺失或重复、曲目/时长/音频流字段数量不唯一、目标类加载器缺失宿主类 |
| `compose.HostPlayerTarget` / `compose.NativePlayerTarget` | Composable 类/方法名混淆、干扰类、`PlayerSheetContent` 或 `PlayerBottomSheet` lambda 调用位置 | `MainSurface` / `PlayerScreen` 或调用点缺失/重复、签名变化、默认参数掩码非 `0` |
| `navigation.HostUiDiscovery` / `DesktopHooks` / `AudioHooks` | 导航与桌面类重定位/混淆、成员顺序变化、`BASS` 额外重载、干扰类 | 导航根/栈/菜单或解码器匹配数为 `0` 或多于 `1` |

`HostArchiveScan` 批处理异常与缓存语义：

- **单目标隔离**：单个目标在 `readCached`、`openCollector`、`accept`、`finish` 中抛出的非致命异常（含缺失可选依赖导致的 `LinkageError`）仅记录到该目标结果，不影响同批次其他目标的解析和缓存持久化；若 `Collector` 实现 `AutoCloseable`，批次结束时统一关闭。
- **归档与致命错误不吞没**：宿主 JAR 无法打开或读取失败（`IOException`）、扫描或完成阶段检测到归档被修改（`IllegalStateException`）、线程中断（`InterruptedException`）以及 `VirtualMachineError` 会立即向上传播，且归档级 `IOException` 不会误清有效缓存。
- **同实例缓存身份边界**：同一 `HookPointCache` 实例在宿主路径、大小和修改时间均未变化时复用内存中的 `HostIdentity` 以避免重复计算 SHA-256；新实例或大小/修改时间变化时会重新计算 SHA-256。

## 验证与排查

- `gradle verifyPoints --no-daemon` / `gradle build --no-daemon`：无需本机 SPW JAR，运行内置队列、缓存、扫描隔离及基于 ASM 合成宿主 JAR 的点位变化与单次遍历基准校验；合成验证不替代真实 SPW 宿主上的实机兼容验证。
- `gradle build --no-daemon "-PspwArchive=C:\path\to\spw-host.jar"`：额外验证指定宿主归档中的事件、媒体、队列、侧栏、音源、设备、标签、混音、歌词与播放器点位。实际 Hook 注册和运行效果仍需在宿主内验证。
- 构建时找不到 Helper：确认源码检出位置或本地 Maven 版本、`hookVersion` 与检出标签一致。
- Hook 定位失败：核对实际宿主构建、权限及异常中的点位标识。可按上文清理相关缓存并重试。
- 插件包内找不到类：检查 `.spmod` 的 `classes/io/github/gaboron/spwhooks/` 与 `classes/META-INF/spw-hook-helper.kotlin_module` 是否存在。
