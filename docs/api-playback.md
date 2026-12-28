# 播放与媒体状态

这些入口提供宿主播放状态、进度、倍速、音量、音源、输出设备及相关控制。通常先使用 Workshop API，只有缺少所需能力时才解析内部点位。

## 入口

| 入口（`playback` 包） | 主要用途 |
| --- | --- |
| `PlayerControls`、<br>`Transport`、<br>`PlaybackWindow`、<br>`LyricsPanel` | 播放控制、窗口和桌面歌词 |
| `PlaybackProgress`、<br>`PlaybackSpeed`、<br>`VolumeBindings` | 播放进度、倍速与音量 |
| `PlaybackState`、<br>`PlaybackSettings`、<br>`OutputState`、<br>`AudioSource` | 播放状态、配置、音源与输出设备 |
| `ArtworkBindings` | 封面状态、引用计数位图和尺寸更新 |
| `MediaSession`、<br>`MediaDisplay`、<br>`SessionBindings` | 系统媒体会话、元数据及时间线 |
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

## 观察播放状态

`PlaybackProgress()` 使用 SPW 自己的类加载器。构造时解析进度模型，后续直接使用解析到的成员。

- `updates: StateFlow<*>`：当前位置与时长的宿主对象。用 `read(value)` 解码，不需要了解内部类型。
- `media`：当前媒体对象，可能为空。
- `state`：播放器状态。
- `playing`：播放与暂停状态。
- `remote`：远程播放状态；不能把远程状态当成本地音频流处理。

以下例子将状态转换成简单数据传给插件；调用者传入**插件自己的** CoroutineScope。

```kotlin
import io.github.gaboron.spwhooks.playback.PlaybackProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

fun observeProgress(
    scope: CoroutineScope,
    onUpdate: (positionMs: Long, durationMs: Long) -> Unit,
): Job {
    val progress = PlaybackProgress()
    return scope.launch {
        progress.updates.collect { value ->
            val (position, duration) = progress.read(value)
            onUpdate(position, duration)
        }
    }
}
```

首次订阅会收到当前值。不要在回调中执行磁盘扫描、网络查询或其他耗时任务；如果要更新 UI，使用插件对应的 UI 上下文。停止观察时调用返回的 `Job.cancel()`。播放进度可能因为跳转或切歌回退，并不保证一直递增。

## 读取媒体元数据

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.SpwHooks

data class MediaInfo(
    val id: String?,
    val path: String?,
    val title: String?,
    val artist: String?,
)

class MediaReader {
    private val hooks = SpwHooks(WorkshopApi::class.java.classLoader)
    private val id = hooks.resolve(SpwHooks.MEDIA_ID)
    private val path = hooks.resolve(SpwHooks.MEDIA_PATH)
    private val title = hooks.resolve(SpwHooks.TITLE)
    private val artist = hooks.resolve(SpwHooks.ARTIST)

    fun read(media: Any?): MediaInfo? {
        if (media == null || !id.declaringClass.isInstance(media)) {
            return null
        }
        return MediaInfo(
            id.invoke(media) as? String,
            path.invoke(media) as? String,
            title.invoke(media) as? String,
            artist.invoke(media) as? String,
        )
    }
}
```

四个 getter 都接收宿主实际的媒体对象；不要传给它普通字符串、曲库 Track 或插件自定义实体。媒体 ID 是关联播放事件的标识，路径不是所有在线或远程媒体都具备的本地文件路径。

## 倍速与音量

`PlaybackSpeed.get(): Float` 读取倍速；`set(speed: Float)` 设置宿主首选倍速。1.0 表示原速。由调用方限制可接受范围，拒绝 NaN、无穷与非正值。

```kotlin
import io.github.gaboron.spwhooks.playback.PlaybackSpeed

val speed = PlaybackSpeed()
val currentSpeed = speed.get()
// 只有在用户明确操作时调用：
// speed.set(1.25f)
```

`VolumeBindings.resolve(loader)` 返回 3 组目标：

- `config/read/update`：配置对象、读取当前音量和更新配置的方法。
- `controller/change`：音频控制器与修改实际音量的方法。
- `storage/save`：持久化存储对象与保存方法。

一般使用 `audio.PlayerVolume` 更方便。它封装设备状态及配置同步，详见[音频章节](api-lyrics-audio.md#音量和输出设备)。单独修改滑块、实际音频输出或持久化值中的一个会造成状态不一致。

## 读取配置与设备属性

`PlaybackSettings(loader)` 返回 `config`、`controls` 以及 `scalar: ScalarBindings`。`scalar.bindings` 是语义键到反射 getter 的映射；宿主缺少某个可选 getter 时，该键可能不存在。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.playback.PlaybackSettings

val settings = PlaybackSettings(WorkshopApi::class.java.classLoader)
val scalar = settings.scalar
val replayGainEnabled =
    scalar.bindings["replayGainEnabled"]?.invoke(scalar.target) as? Boolean
```

常用键为 `volume`、`replayGainEnabled`、`autoMixEnabled`、`powerSaving`、`engineMode`、`mainWindowVisible`、`desktopLyrics`、`playerLyrics`、`playerLyricsSubText`、`desktopLyricsSubText`、`romanizationMode`。缺少键时保留未知状态，而不是假定功能已关闭。

`OutputState(loader)` 提供 `selected`、`list`、`outputInfo` 方法及其接收者 `controls`。设备模型的 `deviceId`、`available`、`flags` 从实际设备对象读取；`rate`、`channels` 与 `depth` 从实际输出信息对象读取。这里的采样率为 Hz，声道是数量，位深字段是宿主枚举，不应按枚举序号猜测数值。

`AudioSource(loader)` 的 `flow` 是宿主音源状态流，`kind(current)` 返回实际类的简单名称，`trackId(current)` 尝试读取音源曲目 ID。不同音源类型不一定拥有同一方法，因此只在目标对象支持时读取。

## 命令事件与控制绑定

`HostEvent.resolve(loader): Method` 支持下列事件组：

- 播放服务：`play`、`pause`、`previous`、`next`、`prepare`。
- 队列：`clearPlaybackQueue`、`playMusicAt`、`moveMediaItem`、`setPlaybackQueue`、`addToPlay`、`addToPlayNext`、`removeMediaItems`、`selectQueueEntry`、`moveQueueEntryBefore`。
- 控制器：`changePlaybackMode`、`releaseAudioEngine`、`stop`、`changeVolume`、`changeSpeed`、`changeGain`、`changeAutoMixEnabled`、`changeSingingEnabled`、`changeDevice`。
- 界面与配置：`updatePlaybackScreenLyricsVisible`、`setDesktopLyrics`、`updateMainWindowVisible`、`navigate`、`replace`、`back`、`forward`、`expandPlayer`、`collapsePlayer`、`playSelection`、`openSearch`、`closeSearch`。
- 曲库：`upsertTracks`、`removeTracks`、`searchTracks`、`upsertPlaylist`、`updatePlaylist`、`addPlaylistTracks`。

静态调用传 `null` 接收者，实例方法需要匹配声明类型的宿主实例。特别是暂停和播放的 HostEvent 属于 PlaybackService，不能拿 PlaybackController 当作接收者。挂起函数需要真实的 Continuation，不能按普通同步函数调用。

`Transport.resolve(type)` 将符合签名的控制方法映射到 `Transport` 枚举，`localPlaybackMethods(type)` 返回设置队列、指定位置播放等本地播放入口。它们适合批量监听，而不是直接执行所有得到的方法。

`QueueInsertion(loader)` 提供受保护的媒体构造器、插入方法和插入位置枚举，以及播放器实例；使用时应保留已有媒体身份和队列语义。

`PlayerControls(loader)` 是用于继承的绑定基类，控制器、配置、队列、音量、倍速与模式成员主要为 `protected`，并不提供一套现成的播放器控制页面。

## 封面、系统媒体会话与一起听

`ArtworkBindings(loader)` 提供 `update` 封面更新方法，以及受保护的 Bitmap 引用计数、构造、流和局部更新成员。子类需要严格管理借用与持有的引用，不能释放宿主仍在使用的位图。

`MediaSession.manager(loader)` 找到系统媒体管理器类型，`metadata(manager)` 找到元数据更新入口。继承 `MediaDisplay(manager)` 可访问其提交任务接口、媒体标题和艺术家更新成员；`SessionBindings(loader)` 封装系统媒体会话的状态、元数据和时间线。系统媒体 API 依赖实际平台支持，避免在不支持的平台启用这一能力。

`TogetherBindings(loader)` 的公开 `listening()` 用于判断一起听的监听者角色；远程曲目、进度、速度和 ID 等绑定由子类按需要使用。不要在远程监听状态下误修改本地播放设备。

`PlaybackWindow` 提供 `stop()`、`show(visible)`、`desktopLyrics()`、`setLyrics(enabled)` 等操作。 `LyricsPanel.visible` 是播放页歌词显隐属性；这些都是宿主全局状态，不能仅为自己插件的界面效果随意覆盖。
