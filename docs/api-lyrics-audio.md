# 歌词与音频

这些接口用于从宿主获取原生歌词入口、播放器时间、音频流、解码、导入与混音等点位。

## 入口

| 入口 | 主要用途 |
| --- | --- |
| `lyrics.NativeLyricsTarget` | 原生歌词调用点及调用方 |
| `lyrics.PlayerLyrics`、`lyrics.TimedLyricLine` | 播放歌词及行起止时间 |
| `lyrics.HostPlaybackClock`、`lyrics.SpwPlaybackLyricsReloader` | 播放时钟与歌词重载 |
| `lyrics.ObjectGraphProbe` | 宿主对象结构探测 |
| `AudioHooks`、<br>`audio.DecoderBindings`、<br>`audio.CurrentSource` | BASS 文件流、解码器与当前音源 |
| `audio.MixTargets`、`audio.AudioImportTargets` | 混音生命周期、导入与标签 |
| `audio.ReplayGainBindings` | 回放增益定位、提交与恢复 |
| `audio.NebulaAccess`、`audio.PlayerVolume` | 宿主音频元数据接口与音量 |

原生歌词入口、播放器入口与混音扫描依赖 OW2 ASM。

## 定位歌词入口

```kotlin
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.lyrics.NativeLyricsTarget

private val cache = HookPointCache.forPlugin("your-plugin-id")

fun resolveLyricsTarget() = NativeLyricsTarget.discover(cache = cache)
```

结果包含实际组件的类名、方法名、调用方与业务参数列表。注册替换前检查 `CLASS_TRANSFORM` 权限，并在停用时关闭注册句柄。

## 播放时钟

```kotlin
import io.github.gaboron.spwhooks.lyrics.HostPlaybackClock

private val clock = HostPlaybackClock()

fun readLyricTime() = clock.readOrNull()
```

返回 `Reading(positionMs, playbackSpeed)` 或空值。组件可根据宿主时钟更新歌词显示；时钟不可用时由调用方决定是否使用公共播放进度。

## 音频操作

`AudioHooks` 与解码绑定用于定位宿主文件流等入口；`MixTargets` 通过实际核心类、媒体对象及调用关系确认混音生命周期。相关扫描可与其他同归档扫描目标合并，见[批量扫描](cache.md#合并扫描多个点位)。

`ReplayGainBindings` 的增益操作应在宿主回调所在的主线程执行，并在提交前确认当前音源仍与原音源一致；数值为 dB。音频流、解码器与 JNI/原生资源的使用和释放由调用方负责。

## 观察宿主歌词

`PlayerLyrics` 提供当前媒体、歌词时钟、当前行和整个歌词内容的状态流。

- `media()`：当前媒体对象。
- `lyricsTime()`：宿主歌词时间状态。
- `currentLine()`：当前歌词行对象。
- `content()`：PlaybackLyricsContent 状态。
- `trackId(item)`、`title(item)`、`artist(item)`：读取真实媒体对象的字段。

换曲后歌词内容可能暂时保留上一首歌的结果。不能只读取当前歌词内容就认为属于新歌；通过 `trackId` 校验来源。

```kotlin
import io.github.gaboron.spwhooks.lyrics.PlayerLyrics
import io.github.gaboron.spwhooks.lyrics.TimedLyricLine

fun readCurrentLines(): List<TimedLyricLine> {
    val item = PlayerLyrics.media().value ?: return emptyList()
    val id = PlayerLyrics.trackId(item)
    return PlayerLyrics.timedLines(id, PlayerLyrics.content().value)
}
```

`TimedLyricLine` 包含 `startTime: Long`、`endTime: Long`（毫秒）及 `text: String`。按开始时间排序；没有匹配当前媒体的文档时返回空列表。需要完整声部时，使用同样的曲目标识和内容调用 `PlayerLyrics.structuredLines(id, result)`。

`StructuredLyricLine` 按文档顺序保留起止毫秒、演唱者标识 `agent`、语言、原始副文本和嵌套的 `secondaryLines`。每行的 `role` 区分主唱、翻译、音译、和声及未知角色。按顺序拼接 `cells` 的文本即可得到正文，每个单元还可携带独立计时的 `syllables`。已获取结构化副行时，避免重复显示合并的 `pureSubText`。

解析依赖宿主提供的 Kotlin 元数据读取库。曲目标识不匹配时返回空列表。若结构校验失败或缺失依赖，调用方应单独降级为公开歌词接口。

`isEmpty(id, result): Boolean?` 的 `null` 表示没有可判定的匹配文档；不要当成已确认无歌词。 `currentText(item, result, line): String?` 在检查当前曲目和内容之后返回当前主文本。

## 时钟的读取与更新

`HostPlaybackClock.readRequired()` 在定位或读取失败时抛出异常；`readOrNull()` 会过滤不可用位置、无效倍速和读取异常，使用者可以选择不渲染或使用其他进度来源。

```kotlin
import io.github.gaboron.spwhooks.lyrics.HostPlaybackClock

private val lyricClock = HostPlaybackClock()

fun displayPositionMs(): Long? =
    lyricClock.readOrNull()?.positionMs
```

`setRate(value)` 会调用宿主倍速接口，不是仅改变插件内部动画速度。仅在有明确用户操作且合法值时调用。

## 请求重新加载歌词

```kotlin
import io.github.gaboron.spwhooks.lyrics.SpwPlaybackLyricsReloader

private val reloader = SpwPlaybackLyricsReloader()

fun refreshCurrentLyrics(): Boolean = reloader.reload()
```

适合用户修改当前歌曲的歌词后，请求宿主重新读取。没有当前媒体、宿主未准备好或相关定位失效时可能返回 `false`；`true` 表示在宿主锁内确认刷新代次已经变化，不意味着歌词已下载或已渲染完成。以之后的内容状态为准。

`ObjectGraphProbe.find(roots, maxDepth, matches, mayTraverse)` 用于在有限的对象图中识别唯一目标。按对象身份防止循环引用；找不到或多个结果时返回空值。传入明确的起点、最大深度和允许遍历的类型，避免探索整个宿主对象图。

## 原生歌词调用点的结构

`NativeLyricsTarget.discover(cache = cache)` 返回的数据包括：

- `owner`：包含目标方法的宿主类名。
- `method`：实际方法名。
- `caller`：明确的调用方类名。
- `parameters`：Workshop Compose 注册所需的业务参数类型名称。

```kotlin
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.lyrics.NativeLyricsTarget

val target = NativeLyricsTarget.discover(
    cache = HookPointCache.forPlugin("my-plugin")
)
println(target.owner)
println(target.method)
println(target.caller)
println(target.parameters)
```

目标类型名称用于注册，不应将 `owner` 当作插件源码类名硬编码。扫描基于原生 PlayerLyrics 到 LyricsContainer 的实际调用关系和默认参数约束。注册前核对参数与调用方，参考[第一次 Hook](first-hook.md)。

## 音频点位与解码

`AudioHooks` 是根包中的 Java 点位集合，使用 `SpwHooks.resolve`：

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.AudioHooks
import io.github.gaboron.spwhooks.SpwHooks
import io.github.gaboron.spwhooks.HookPointCache

val hooks = SpwHooks(
    WorkshopApi::class.java.classLoader,
    HookPointCache.forPlugin("my-plugin"),
)
val streamMethod = hooks.resolve(AudioHooks.FILE_STREAM)
val decoderName = hooks.resolve(AudioHooks.FILE_DECODER)
val source = hooks.resolve(AudioHooks.SOURCE)
```

`FILE_STREAM` 返回 BASS 文件流创建方法；`FILE_DECODER` 返回解码器类名；`SOURCE` 返回播放器、活跃/已解码流字段、句柄、曲目和媒体 getter 等绑定。

`audio.DecoderBindings(loader)` 是继承式基础绑定，提供受保护的 BASS 创建、释放、定位、读取和 ChannelInfo 成员，以及 JNA 内存分配与释放。读取长度、采样率、声道数、字节位置与时间位置各有不同语义，必须按实际返回值检查。插件自己创建的原生句柄和内存应在异常及取消路径释放；绝不能释放宿主当前持有的音频流。

`CurrentSource(loader)` 是当前播放器与媒体对象的基础类，供子类共享绑定。构造绑定不会自动开始一个新的解码任务。

`AudioImportTargets(loader)` 提供 `extensions`、`stream`、`tag` 方法，分别定位文件筛选、音频流与标签读取入口。其受保护成员还包含路径、扫描结果构造、标签模型及字段。修改导入能力时要同时满足扫描、解码和元数据链路，不能只扩充后缀列表。

### NebulaAccess：宿主音频元数据

`audio.NebulaAccess(loader)` 是 Java 抽象绑定类，需要继承。构造时初始化宿主 DesktopNebula，再根据真实 Kotlin 元数据定位读取接口。

- readLibraryEntry：接收 String 路径的静态库条目读取方法。
- entryFields：读取条目的标签字段 Map。
- entryAudio：读取音频信息对象。
- sampleRate、bitsPerSample、bitrate：音频信息上的 getter。
- channels、codec：音频信息上的 Field。
- legacyEncoding、legacyDecode：可选旧编码解码对象和方法；可能为空。

```kotlin
import io.github.gaboron.spwhooks.audio.NebulaAccess

data class AudioInfo(
    val sampleRate: Int,
    val bitsPerSample: Int,
    val bitrate: Long,
    val channels: Int,
    val codec: String?,
)

class AudioInfoReader(loader: ClassLoader) : NebulaAccess(loader) {
    fun read(path: String): AudioInfo? {
        val entry = readLibraryEntry.invoke(null, path) ?: return null
        val audio = entryAudio.invoke(entry) ?: return null
        return AudioInfo(
            sampleRate.invoke(audio) as Int,
            bitsPerSample.invoke(audio) as Int,
            bitrate.invoke(audio) as Long,
            channels.getInt(audio),
            codec.get(audio) as? String,
        )
    }
}
```

读取对象由宿主返回，码率等字段按宿主 API 的原始值处理；遇到零、未知编码等值不要擅自推导。读取文件元数据可能涉及磁盘 I/O，应在后台进行，并处理文件不可用等异常。该例不写入标签、不修改音乐文件。

### AudioImportTargets 的标签结构

AudioImportTargets 的 `extensions`、`stream`、`tag` 都是反射 Method。受保护的 vri、path 和 scanTag 定位文件引用、路径和扫描结果中的 tag getter；tagType 是实际标签模型，createScan 用于构造包含该模型和布尔标记的扫描结果，duration 读取时长，replayGain 与 createTag 用于构造宿主标签。参数顺序与语义应以实际宿主构造器为准，Helper 不提供可任意传值的通用标签写入器。

## 音量和输出设备

```kotlin
import io.github.gaboron.spwhooks.audio.PlayerVolume

val playerVolume = PlayerVolume()
val current = playerVolume.volume
val outputId = playerVolume.deviceId()
```

- `volume`：当前配置音量（浮点数）。
- `changes`：设备、远程状态和音量配置变化的合并 Flow。
- `deviceId(): String?`：当前可用的实际输出设备；远程播放、设备未就绪或找不到目标时可为空。
- `isCurrent(deviceId): Boolean`：确认指定设备与当前实际选择一致。
- `restore(volume)`：同步配置、实际播放引擎和存储的音量。

调用 `restore` 前检查当前设备与原设备是否一致，避免跨设备恢复旧音量；不要把 dB 增益的数值传给音量接口。

## 回放增益

`ReplayGainBindings(loader)` 提供 `applied`（宿主增益回调的定位方法）及 `gain`（实际播放器增益方法）。`current()` 返回 `Source(player, media, filename)`，在回放增益关闭或没有可用本地源时返回空。

下面仅展示已经计算好增益后的提交步骤；必须在宿主增益回调所在主线程调用：

```kotlin
import io.github.gaboron.spwhooks.audio.ReplayGainBindings

fun submitGain(bindings: ReplayGainBindings, db: Float): Boolean {
    val source = bindings.current() ?: return false
    if (!db.isFinite()) return false
    return bindings.submit(source, db)
}
```

`db` 是有限的浮点 dB 数值。耗时的响度分析可在后台完成，但必须把**原先记录的 Source**与分析结果关联，提交前重新核对；不要等分析完才取得新的 Source，以免将上一首歌的结果应用给当前歌曲。提交返回 `false` 时不继续写入。调用 `restore()` 会让宿主重新应用其原有增益策略。确保插件自己的修改不会覆盖其他输出设备、远程播放或宿主关闭音量平衡后的状态。

## 混音生命周期

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.audio.MixTargets

val loader = WorkshopApi::class.java.classLoader
val mix = MixTargets.resolve(
    MixTargets.archive(loader),
    loader,
    HookPointCache.forPlugin("my-plugin"),
)
```

`archive(loader)` 查找 PiscesPlayer 所在宿主归档。 `resolve` 返回 `ResolvedMix`，不是正在运行的混音实例：

- `controller`、`playerField`、`preparedField`、`activeField`：主要内部对象与状态字段。
- `preparedOutgoing`、`preparedIncoming`、`incomingStream`、`duration`、`id`、`position`、`playing`：待混音曲目和状态访问方法。
- `start`、`handoff`、`finish`、`cancel`：混音生命周期方法。

优先把这些点位用于观察生命周期；混音取消和曲目切换可能改变底层音源有效性。不得将短寿命音频流保留至下一次播放。需要与歌词或播放器扫描合并时，只有 `archive` 实际相同才能共享扫描会话。
