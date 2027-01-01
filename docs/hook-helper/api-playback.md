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

根包的 `SpwHooks` 还提供播放控制器、服务字段、媒体 ID、路径、标题、歌手及歌词时钟等常用反射点位。命令及事件方法统一见 [HostEvent.java](https://github.com/GaBoron/SPW-ModKit/blob/main/spw-hook-helper/src/main/java/io/github/gaboron/spwhooks/HostEvent.java)。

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

全部命令的接收者、参数和行为边界见[宿主命令与事件](api-events.md)。

`QueueInsertion(loader)` 提供受保护的媒体构造器、插入方法和插入位置枚举，以及播放器实例；使用时应保留已有媒体身份和队列语义。

`PlayerControls(loader)` 是用于继承的绑定基类，控制器、配置、队列、音量、倍速与模式成员主要为 `protected`，并不提供一套现成的播放器控制页面。

## PlaybackState：导航栈与播放角色

`PlaybackState.controller(loader)` 返回播放器控制器单例；`stateValue(loader)` 返回 StateFlow 的 getValue 反射方法。它们用来读取已存在的宿主状态，不是启动另一套播放器。

`stack(loader)` 返回 Navigator 的导航栈 getter，传入实际导航器实例；`routeName(route)` 返回路由简单类名。 `ownership(loader)` 返回播放所有权的 ScalarBindings，对应角色键为 role。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.playback.PlaybackState

val ownership = PlaybackState.ownership(
    WorkshopApi::class.java.classLoader
)
val role = ownership.bindings["role"]
    ?.invoke(ownership.target) as? Enum<*>
println(role?.name)
```

角色与音频源、当前设备是三个不同的状态。远程监听者不一定拥有本地播放控制权。

## 继承基础绑定

`PlayerControls`、`ArtworkBindings`、`SessionBindings` 等基础类型把已解析的成员声明为 protected。它们提供构造块，不提供完成业务的公开方法。子类只暴露实际需要的能力。

```kotlin
import io.github.gaboron.spwhooks.playback.PlayerControls

class VolumeReader(loader: ClassLoader) : PlayerControls(loader) {
    fun readVolume(): Float =
        getVolume.invoke(config) as Float
}
```

这段示例仅说明 protected 的使用。PlayerControls 初始化还会解析队列及播放模式等依赖；仅需读音量时，优先选公开封装 PlayerVolume，避免让不相关点位影响简单功能。

## 封面、系统媒体会话与一起听

### ArtworkBindings

`ArtworkBindings(loader)` 的公开成员 update 是宿主封面更新方法。实际方法支持 3 或 4 个参数：播放监视器、引用计数位图、曲目 ID，以及可选布尔缩放标记。

受保护的 `constructor` 构造引用计数位图，`acquire` 获取引用；`getBitmap` 从封面内容读取位图，`flow` 是宿主已有的封面内容 SharedFlow。

`cover(id, bitmap)` 创建新的宿主封面内容对象，`localUpdate(previous, args)` 根据原调用参数生成新的封面内容；若缩放标记为 true 且 previous 非空，使用已有封面内容的 resized 方法，而不是强制生成新身份。这个操作创建对象，不会自动代替宿主发布状态。

不要释放宿主仍在使用的位图。只管理插件自己拥有的引用与资源；插件停用时不要关闭宿主的封面流。

### MediaSession 与 MediaDisplay

`MediaSession.manager(loader): Class<*>` 找到系统媒体管理器类型，`metadata(manager): Method` 定位元数据更新方法。

`MediaDisplay(manager)` 的受保护成员：

- instance、submit：管理器单例及任务提交方法。
- adapter(session)：读取真实媒体会话中的 Windows SMTC 适配器。
- title、artist、albumArtist：字符串读取方法。
- setTitle、setArtist、setAlbumArtist：修改 Windows JNA WString 字段。
- update：提交适配器刷新。

系统媒体 API 依赖实际平台支持。应采用宿主任务提交机制，并在异步执行前确认当前媒体身份，防止旧歌曲覆盖新歌曲的系统媒体信息。

### SessionBindings 与 SessionAction

`SessionBindings(loader)` 提供受保护的宿主媒体任务 executor、活动会话 reference、媒体属性发布方法、时间线及媒体属性构造器、状态枚举。

`SessionAction` 的枚举成员对应访问或更新操作：

- 读取：getMediaProperties、getPlayingState、getParameters。
- 写入：setMediaProperties、setPlayingState、setTimelineProperties、setPosition、setParameters。
- 刷新：updateDisplay、updateParameters、updateMediaProperties。

`methods` 映射包含用于发布播放状态、时间线、位置、参数和媒体属性的五类方法，不等于所有枚举都有直接同名映射。

`invoke(receiver, action, vararg arguments)` 根据实际接收者与操作名、参数数量绑定方法，并缓存解析结果。动作必须与实际会话对象支持的接口一致。不要关闭或重建宿主 executor、AtomicReference 或会话，否则可能打断其他插件与系统媒体操作。

### TogetherBindings

`TogetherBindings(loader)` 的公开 `listening(): Boolean` 判断当前角色是否为 SteamListener。受保护的 session 和 companion 读取当前 DesktopLivePlayback 会话；trackFor 根据曲目 ID 读取远程曲目对象，title、artist、album、albumArtist、duration、lyrics、cover 是对应元数据 getter。

playback、media、progress、playing、buffering、speed 描述远程播放状态；`mediaId(state)` 从该远程状态读取曲目 ID，`currentId()` 读取当前远程曲目 ID，可为空。在做远程歌词和封面处理时，应让请求结果带上该 ID，切歌后丢弃旧结果。不要在远程监听状态下误修改本地播放设备。

`PlaybackWindow` 提供 `stop()`、`show(visible)`、`desktopLyrics()`、`setLyrics(enabled)` 等操作。 `LyricsPanel.visible` 是播放页歌词显隐属性；这些都是宿主全局状态，不能仅为自己插件的界面效果随意覆盖。
