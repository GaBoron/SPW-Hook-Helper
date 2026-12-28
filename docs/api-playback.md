# 播放与媒体状态

[项目首页](../README.md) · [接口索引](../HOOKS.md)

这些入口提供宿主播放状态、进度、倍速、音量、音源、输出设备及相关控制。通常先使用 Workshop API，只有缺少所需能力时才解析内部点位。

## 入口

| 入口（`playback` 包） | 主要用途 |
| --- | --- |
| `PlayerControls`、`Transport`、`PlaybackWindow`、`LyricsPanel` | 播放控制、窗口和桌面歌词 |
| `PlaybackProgress`、`PlaybackSpeed`、`VolumeBindings` | 播放进度、倍速与音量 |
| `PlaybackState`、`PlaybackSettings`、`OutputState`、`AudioSource` | 播放状态、配置、音源与输出设备 |
| `ArtworkBindings` | 封面状态、引用计数位图和尺寸更新 |
| `MediaSession`、`MediaDisplay`、`SessionBindings` | 系统媒体会话、元数据及时间线 |
| `QueueInsertion`、`TogetherBindings` | 队列插入与一起听会话 |

根包的 `SpwHooks` 还提供播放控制器、服务字段、媒体 ID、路径、标题、歌手及歌词时钟等常用反射点位。命令及事件方法统一见 [HostEvent.java](../src/main/java/io/github/gaboron/spwhooks/HostEvent.java)。


## 读取播放进度

`PlaybackProgress` 提供 `updates` 状态流及 `read()`，返回当前位置和总时长（毫秒）。插件可在自身生命周期中持有绑定对象：

```kotlin
import io.github.gaboron.spwhooks.playback.PlaybackProgress

private val progress by lazy { PlaybackProgress() }

fun readProgress(): Pair<Long, Long> = progress.read()
```

其中 `media`、`state`、`playing`、`remote` 分别提供相应状态流。订阅的协程由调用插件负责取消。

## 播放命令与媒体元数据

使用 `HostEvent.*.resolve(loader)` 定位命令入口，或者使用 `SpwHooks.resolve` 获得播放控制器、媒体 ID、路径、标题和歌手等反射成员。解析动作本身只定位目标，插件需按 [定位原理](resolution.md#使用约定) 处理权限和调用。

读取事件与直接控制播放具有不同语义，记录用户操作时应以实际回调结果和播放状态为准。
