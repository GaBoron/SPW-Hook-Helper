# SPW 1.21.0 点位清单

按功能区分注册到 Workshop 的拦截点和调用时需要的反射读取点。表中的 API 是各插件自己的编译版本。源码文件名可用于在相应项目中定位安装和释放逻辑。

## 已由 Helper 定位

| 入口 | 返回值与辨认依据 | 使用项目 |
| --- | --- | --- |
| `SpwHooks.PLAYBACK`、`CONTROLLER`、`SERVICE` | 控制器 Class 或注册所需的类名 | AMLL、增强、Echo、词岛、歌词 |
| `SERVICE_FIELD` | 控制器中唯一静态 PlaybackService 字段，不依赖字段名 | AMLL、歌词、混音 |
| `SPEED`、`CHANGE_SPEED`、`CHANGE_VOLUME` | 分别匹配无参 float、单 float 参数的 void 实例方法 | AMLL、增强、Echo、歌词、词岛按需使用 |
| `QUEUE_FLOW`、`CHANGE_MODE` | 队列 StateFlow 与单枚举参数的切换方法，排除无参重载 | AMLL、增强、Echo、词岛 |
| `QUEUE` | 从泛型推导快照类，沿构造参数槽、字段写入和简单 getter 识别两套顺序、索引、模式、就绪状态及条目 | AMLL、增强、Echo、词岛 |
| `ENTRY_KEY` | MoveBefore 的静态条目键算法，返回字符串。与 `QueueLayout.slot()` 的整数槽位区别使用 | AMLL、词岛 |
| `MEDIA_ID`、`MEDIA_PATH` | 六字符串构造器的首尾参数 | Echo、AMLL、混音 |
| `TITLE`、`ARTIST` | 沿 PiscesUtilKt 的 UI 格式化方法找出原始字符串读取方法 | AMLL、词岛 |
| `LYRICS_CLOCK` | PlaybackService 中宿主歌词时钟的静态 lambda 和 long 返回签名 | 歌词 |
| `DesktopHooks.NAVIGATION` | AppNavigation 与调用它的 Compose 类 | 增强、混音 |
| `DesktopHooks.PLAYER_MENU` | 同时调用桌面歌词设置和菜单 item 的静态构建方法，末参数为 PopupMenuScope | 歌词、混音 |
| `AudioHooks.FILE_STREAM` | BASS 的静态文件流工厂，参数 String、long、long、int，返回 int | AMLL、增强、混音 |
| `AudioHooks.FILE_DECODER`、`SOURCE` | 调用工厂的 Pisces 实现类名，以及正在播放的源、解码通道、曲目与媒体读取链 | 混音 |

UI 两个入口先验证当前版本的候选类。候选失效后仅扫描宿主归档中重定位到 Compose UI 的顶层类。文件解码器仅扫描 Pisces 的 BASS 实现目录。涉及同类型音频通道的 `SOURCE` 保留显式版本映射，升级后需检查通道语义。只有对应插件请求点位时才会解析。

## 插件注册位置及保留的专用逻辑

### [AMLL into SPW](https://github.com/GaBoron/AMLL-into-SPW) · dev24

- `AmllPlugin`、`NativeLyricsTarget` 定位 PlayerLyrics 调用 LyricsContainer 的位置，替换歌词内容。
- `NativePlayerContent`、`NativePlayerTarget` 处理 PlayerScreen、底部面板与支架、图层、图标、玻璃开关和鼠标指针设置。更多菜单还要复用宿主曲库、导航与状态参数。
- `NativeMixHooks` 观察交叉混音开始、交接、完成和取消，读取两路曲目与进度。
- `NativePlayerQueue`、`NativePlayerActions`、`NativePlayerSpectrum` 使用公共读取点。挂起命令、音量策略、频谱解码和同步留在插件。

### [Salt Enhancement](https://github.com/GaBoron/Salt-Enhancement) · dev25

- `AudioImport` 拦截扩展名列表、scanAudioTag 和文件流创建，导入格式与标签构造由插件决定。
- `AlphabetIndex` 对歌曲、歌手、专辑界面及列表、快速跳转项追加索引。
- `SidebarBindings`、`CompactSidebar`、`SidebarEnhancements` 处理 MainSurface、NavigationContent、侧栏、覆盖层、间距与启动状态。弹窗由 `AppDialog` 使用公共导航入口。
- `PlayerBarGap`、`PlayerBarText`、`SmoothProgress`、`SeekPreviewLyrics` 处理迷你播放器封面、尾部控件、时间文字、进度条和悬停弹窗。另有 `VolumeDevicePicker` 音量弹窗和 `PlayerKeepAwake` 播放面板观察。
- `ShuffleQueue` 替换 PlaybackQueuePopup 并复用原生行及清空动作。`LyricsCopyMenu` 使用 PlayerMoreMenuFlyout 内部歌词子菜单，签名与公共外层菜单不同。
- `SmtcLyrics` 观察 JmtcManager.updateMediaProperties。设备音量持久化、歌词读取、快捷键、CLI 和曲库控制保留业务参数及权限处理。

### [SPW Echo](https://github.com/GaBoron/SPW-Echo) · dev24

- `EchoSidebar`、`SidebarSymbols`、`ReportNavigation` 注册导航条目和侧栏行，复用宿主布局、宽度和报告页面容器。
- `NativePlaybackCapture` 观察播放、暂停、上下曲、准备、按索引选曲、清空、移动、替换、添加、移除、下一首、按条目标识选择与移动；另有停止、释放音频引擎、模式、音量、倍速、增益、自动混音、跟唱和输出设备命令。
- 还观察曲目上下文菜单、歌词面板、桌面歌词、主窗可见性、导航与回退、播放页展开收起、搜索开关。队列已接入公共布局。侧栏、搜索、设备、曲库仓库和 Nebula 标签等专用混淆映射仍由 Echo 维护。

### [SPW island](https://github.com/GaBoron/SPW-island) · dev23

- `HostPlayerTarget`、`HostPlayerObservation` 在 MainSurface 的内容调用后读取播放面板展开状态。可见性观察不负责替换播放器。
- `HostPlaybackQueue`、`HostQueueEntries`、`HostQueueSelection`、`HostVolumeControl` 使用公共队列和音量入口。模式降级、选曲协程桥、AppConfig 与 Spkv 写入继续独立。

### [SPW Lyrics](https://github.com/GaBoron/SPW-Lyrics) · dev25

- `HostUiHooks` 拦截导航、返回和关闭窗口，替换工作页并在标题栏入口后追加内容。保留未保存编辑的离开确认、操作重放与宿主点位缓存。
- `HostPlayerMenuDiscovery` 在缓存未命中时解析公共播放器菜单，`HostPlayerMenu` 追加歌词工具。
- `HostPlaybackClock` 读取歌词时钟和倍速并允许调速。`SpwPlaybackLyricsReloader` 通过公共服务字段查找加载器，保留对象图回退和重载代次检查。

### [SPW Track Mix](https://github.com/GaBoron/SPW-Track-Mix) · dev24

- `TrackMixPlugin` 在文件流创建后检查路径、偏移、长度、调用栈及返回句柄。只接受宿主文件解码器打开的完整文件，避免把分析流当作播放流。
- `HostPlaybackSource` 处理启用前已打开的文件，重复核对读取期间源与曲目是否切换。
- `TrackMixHostUi` 在主导航之后显示对话框，在播放器菜单构建后追加混音入口。与 AMLL 共存、平台和宿主版本限制仍由插件决定。

## 升级时如何判断修改范围

四个队列消费者共用一个构造参数映射。遇到字段和 getter 改名，先跑 Helper 检查；若快照结构变动，集中修改 `QueueLayout`。菜单类迁移时分别检查外层菜单和歌词子菜单。BASS 工厂变化时同时验证导入、原曲分析和混音场景。专用 Compose 内容、混音回调、命令语义或 Workshop 注册协议改变时，仍需核对插件代码。
