# 宿主适配清单

按宿主能力定位维护文件。Java 和 Kotlin 源码根包均为 `io.github.gaboron.spwhooks`。表中列出解析入口，具体参数、返回值和调用方约束以源文件为准。业务回调、权限、UI、动画和存储由各插件持有。

| 能力 | Helper 入口 | 适配内容 |
| --- | --- | --- |
| 播放服务 | SpwHooks、playback.PlayerControls、Transport、PlaybackWindow | Controller、Service 单例与字段、播放暂停、切歌、定位、模式、倍速、音量、窗口和桌面歌词 |
| 命令与事件 | HostEvent、Members | JVM 完整签名、重载和可访问性，覆盖播放、队列、设备、设置、导航、搜索及曲库变更 |
| 播放状态 | playback.PlaybackProgress、PlaybackSpeed、VolumeBindings、PlaybackState、PlaybackSettings、OutputState、AudioSource | 播放进度和状态流、配置、音源、设备与输出格式、实时会话角色 |
| 媒体与封面 | SpwHooks、playback.ArtworkBindings、navigation.StateTargets | 媒体字段、进度和封面状态流、引用计数位图、封面更新与尺寸变更 |
| 系统媒体 | playback.MediaSession、MediaDisplay、SessionBindings | JMTC 同步任务、元数据、播放状态、时间线、执行器和 SMTC 适配器 |
| 队列 | QueueLayout、queue.QueueCommands、HostQueueSelection、PlaybackModes、playback.QueueInsertion、TogetherBindings | 原始与随机顺序、双索引、槽位和重复曲目、插入与选择、会话命令 |
| 歌词 | lyrics.NativeLyricsTarget、NativeLyricsIndexCache、PlayerLyrics、HostPlaybackClock、ObjectGraphProbe、SpwPlaybackLyricsReloader | 原生歌词调用方、歌词文档、行起止时间、媒体对应关系、时钟、重新加载及代次校验 |
| 曲库 | library.LibraryRefresh、LibraryIndexTargets、TrackRows、PlaylistRows | 扫描状态、分组索引、列表和网格状态、曲目、回放增益、播放列表及成员 |
| 音频 | AudioHooks、audio.DecoderBindings、CurrentSource、MixTargets、AudioImportTargets、NebulaAccess、PlayerVolume | BASS 文件入口、当前解码器、混音生命周期、导入和标签、设备及音量 |
| 导航 | DesktopHooks、navigation.HostBytecodeIndex、HostUiDiscovery、DesktopDiscovery、EntryBindings、PageTargets、NativeNavigation、PageNavigation、WindowSettings | 页面栈、路由、导航提供器、窗口、播放器展开收起、快捷入口 |
| 菜单 | navigation.HostPlayerMenuDiscovery、MenuBindings、TrackFields、ModeTargets、DesktopHooks.PLAYER_MENU | 播放菜单构造、文件操作、曲目字段、模式及队列控件 |
| Compose 页面 | compose.DesktopUi、Site、NativePlayerTarget、HostPlayerTarget、SidebarSymbols、SidebarRoute、SidebarBindings、LayoutNodes | 方法与调用方、播放器层、展开状态、侧栏行、样式和节点 |
| Compose 控件 | compose.PlayerBarTargets、QueuePopup、ProgressTargets、SeekTargets、VolumeTargets、PopupGlass | 播放栏、队列弹窗、进度拖动、歌词预览、音量和设备弹窗。PlayerPopups.kt 还提供歌词子菜单与底部面板入口 |

## 公开插件接入与回归

| 仓库 | 使用的能力 | 主要验证 |
| --- | --- | --- |
| AMLL into SPW | 原生歌词和播放页、混音、文件解码、媒体、播放控制、队列、一起听、导航与菜单 | regressionTest、原生回归、安装包内解析 |
| Salt Enhancement | 快捷键与命令、曲库刷新和索引、导入、设备、播放模式和队列、进度、歌词、播放器和侧栏控件、弹窗、系统媒体 | check、checkAudio、宿主类路径下的界面与 CLI 测试 |
| SPW Echo | 播放和曲库事件、设备和音源快照、队列、Nebula、侧栏与页面入口 | test、HostEvent 全签名、侧栏解析 |
| SPW island | 播放页可见性、媒体、队列与选曲、控制器、音量 | regressionTest、播放页解析 |
| SPW Lyrics | 导航与菜单、播放时钟、服务对象图、歌词重载 | test、regressionTest、导航及菜单解析 |
| SPW Track Mix | 文件流和当前解码器、曲目和播放菜单、主题与对话框 | hostBindingCheck、pcmCheck、bassCheck |

## 维护边界

- 宿主普通方法使用完整签名或唯一结构。混淆字段可用构造入参、直接字段写入和有区分度的样本交叉验证。Compose 还要核对调用方，防止在别的界面替换同名控件。
- 发现签名不符、缺失、歧义或访问被拒绝时停止该项解析。消费方按功能隔离异常并释放已安装的句柄。不得扫描失败后取第一个同型候选。
- 自有插件的新增映射和兼容分支只进 Helper。插件可以用已解析的句柄读取值、注册回调、决定何时执行或恢复。第三方库和插件自己的桥接代码单独审查。
- 模拟改名检查覆盖队列字段与方法、单个控制器事件以及有歧义的 getter。真实宿主验证覆盖当前版本。宿主增加新语义、调整线程模型或改变参数含义时，需要复核消费方行为。
