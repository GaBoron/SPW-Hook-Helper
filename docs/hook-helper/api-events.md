# 宿主命令与事件

`io.github.gaboron.spwhooks.HostEvent` 是宿主命令的语义索引。它的每个枚举值可以解析出实际 JVM 方法，适合安装观察型 Hook 或取得调用目标。

它不是事件总线，不会自动订阅回调，也不会因为解析某个事件就执行对应命令。

## 查看一个事件的真实签名

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HostEvent
import io.github.gaboron.spwhooks.Members

val loader = WorkshopApi::class.java.classLoader
val method = HostEvent.changeVolume.resolve(loader)

println(method.declaringClass.name)
println(method.name)
println(Members.descriptor(method)) // (F)V
println(method.parameterTypes.map { it.name })
println(HostEvent.changeVolume.label())
```

`label()` 是人类可读的诊断标签，不是实际混淆后的方法名。向 Workshop API 注册时使用解析结果的 `declaringClass.name`、`name` 和实际 JVM 参数类型名称。

以下签名按照当前 Helper 验证规则记载；其中 `Unit` 对应 Kotlin 对象返回，`void` 对应 JVM 的 V。对于挂起方法，Continuation 是编译器添加的最后一个参数。

## PlaybackService：播放服务

### 播放生命周期

- `play(): void`：开始或恢复播放。
- `pause(): void`：暂停。
- `previous(): void`：上一曲。
- `next(): void`：下一曲。
- `prepare(): void`：播放器的准备入口。

这些入口反映命令的执行路径，并不保证立即产生对应播放状态。有些命令可能被宿主忽略、转换为另外的动作或异步完成。不要通过统计命令次数代替统计播放时长、曲目切换或播放是否成功。

### 播放队列

- `clearPlaybackQueue(): void`：清除当前播放队列。
- `playMusicAt(Int, Boolean): void`：按队列位置发起播放。第二个参数按当前宿主调用路径的语义处理，不假定默认值。
- `moveMediaItem(Int, Int): void`：移动队列中的条目，两个整数为位置参数。
- `setPlaybackQueue(List, Int): void`：设置播放队列及指定位置。
- `addToPlay(PiscesMediaItem): void`：向播放队列加入媒体。
- `removeMediaItems(PiscesMediaItem[]): void`：从队列移除指定媒体数组。
- `addToPlayNext(AddPosition, PiscesMediaItem[]): void`：向指定插入位置加入媒体数组。第一个参数是宿主实际枚举类型，由结构定位取得。

这里的 PiscesMediaItem 是播放器媒体对象，不是曲库 Track。队列位置和媒体 ID 也不等同。构造数组时必须使用实际参数的组件类型，不能用 `Array<Any>` 替代宿主数组。

### 挂起式队列操作

- `selectQueueEntry(String, Continuation): Object`：按队列条目 ID 选择条目。
- `moveQueueEntryBefore(String, String, Continuation): Object`：将指定条目移动到另一条目之前。

后两个入口可能带有 Kotlin internal 后缀。它们的 Java 返回类型是 Object，可能是协程挂起标记，不等于调用完成后得到的业务结果。

跨类加载器选曲优先采用 [HostQueueSelection](api-library.md#根据条目身份选曲) 的封装。直接调用其他挂起方法时，必须遵循宿主协程 ABI。

## PlaybackController：控制器

- `stop(): void`：停止播放。
- `releaseAudioEngine(): void`：释放宿主音频引擎。
- `changePlaybackMode(): void`：循环切换播放模式。
- `changeVolume(Float): void`：修改音量。
- `changeSpeed(Float): void`：修改播放倍速。
- `changeGain(Float): void`：修改播放增益。
- `changeAutoMixEnabled(Boolean): void`：修改 AutoMix 启用状态。
- `changeSingingEnabled(Boolean): void`：修改演唱相关启用状态。
- `changeDevice(String): void`：切换输出设备，参数为设备 ID。

播放速度为倍率；音量、增益不是同一类数值，不能互相代用。释放音频引擎属于宿主全局操作，不适合将它作为插件自己的资源清理方法。

`HostEvent.changePlaybackMode` 是**无参数**的循环切换入口，而 `SpwHooks.CHANGE_MODE` 定位接收实际枚举参数的重载。例如要指定随机播放，应通过后者或 `navigation.PlaybackModes.select`，而不是反复执行循环切换来猜当前位置。

## AppConfig：播放界面和窗口配置

- `updatePlaybackScreenLyricsVisible(Boolean): void`：修改播放页歌词显隐。
- `setDesktopLyrics(Boolean): void`：修改桌面歌词启用状态。
- `updateMainWindowVisible(Boolean): void`：修改主窗口可见状态。

操作目标为宿主的配置对象，并非插件配置对象。注意实际配置状态可能影响其他正在使用宿主界面的插件。

## Navigator：页面导航

- `navigate(ScreenRoute): void`：导航到目标页面。
- `replace(ScreenRoute): void`：替换当前路由。
- `back(): void`：返回。
- `forward(): void`：前进。
- `expandPlayer(): void`：展开播放器。
- `collapsePlayer(): void`：收起播放器。

接收者必须是当前界面中的 Navigator 实例；路由参数必须是宿主的 ScreenRoute。构造一个自己的同名类、传入路径字符串或将其他窗口的导航实例当作当前 Navigator，均不符合签名。

## Compose 界面回调与搜索状态

以下事件不是某个单例对象的普通成员方法，而是 Helper 从实际 UI 调用关系中解析的回调或状态方法：

- `playSelection(Set): Unit`：播放多选曲目（静态回调）。
- `openSearch`：展开搜索。在早期宿主结构下解析为静态回调 `(MutableState): Unit`，在状态持有者结构下解析为搜索栏状态对象的实例方法 `(): Unit/void`。
- `closeSearch`：关闭搜索。在早期宿主结构下解析为静态回调 `(TextFieldState, MutableState): Unit`，在状态持有者结构下解析为搜索栏状态对象的实例方法 `(TextFieldState): Unit/void`。

解析时，选择项回调须包含设置队列并播放的调用关系；搜索事件须由实际 `DisposableEffect` 注册链路定位，并验证相应的布尔展开状态写入行为。这样同签名的动画回调不会被误认为搜索命令。

挂钩时应直接使用 `resolve(loader)` 返回的 `Method` 声明类与参数类型，不假设固定接收者或固定形参列表；不要凭空构造界面状态对象调用宿主搜索操作。

## 曲库 repository：数据查询与变更

曲目仓库通过原始 Kotlin 元数据定位，而不是固定混淆类名。

- `upsertTracks(Track[], Continuation): Object`：写入或更新曲目实体。
- `removeTracks(List, AppDatabase, Continuation): Object`：移除曲库记录。
- `searchTracks(String, Int, Continuation): Object`：搜索曲目，参数包括检索文本及整数参数。

歌单仓库通过同样的语义定位机制取得：

- `upsertPlaylist(Playlist, Continuation): Object`：写入或更新歌单。
- `updatePlaylist(PlaylistUpdate, Continuation): Object`：应用歌单更新模型。
- `addPlaylistTracks(List, String, Continuation): Object`：向指定歌单加入曲目列表。

同一形参可能存在其他数据库写入方法；`upsertPlaylist` 还核对调用 Playlist 的 ID 和 Sync ID 的证据。曲库写操作应经过用户授权，并遵守 Workshop 的相应权限要求和宿主数据约束。不要把这些操作误当作直接音频文件删除、标签修改或下载命令。

## 观察前后状态

方法 Hook 的 `before` 适合记录命令输入；`after` 适合观察方法返回。但对挂起方法，立即返回并不意味着业务已经完成。若插件要在选曲后刷新界面，宜监听真实播放媒体状态，而不是把 after 回调当作选曲成功信号。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HostEvent
import java.lang.reflect.Modifier

// 只解析并列出不同事件的真实签名。
val loader = WorkshopApi::class.java.classLoader
for (event in listOf(HostEvent.play, HostEvent.openSearch)) {
    val method = event.resolve(loader)
    println(event.label())
    println("static = ${Modifier.isStatic(method.modifiers)}")
}
```

失败应以单项能力为单位处理。不能因某个事件定位失败，回退成按类或方法名模糊匹配整个宿主。

## Transport：批量观察播放控制入口

`playback.Transport.resolve(type)` 只接受指定类的实际声明方法、非合成方法、void 返回与符合约束的参数。

- `Play`、`Pause`、`Toggle`、`Previous`、`Next`：无参数。
- `Seek`、`QueuedSeek`、`PlayerSeek`：单个 Long。
- `Volume`：单个 Float。
- `Mode`：无参数或单个枚举。

`localPlaybackMethods(type)` 进一步筛选 `setPlaybackQueue`、`playMusicAt`、`initFromDisk`、`addToPlay` 的非合成 void 方法，不代表它们的全部重载都具有相同业务含义。

如果同时监听 PlaybackService 和 PlaybackController，先根据实际调用链判断一个用户操作是否经过两个层级，避免重复记账或重复触发界面更新。Transport 用于按控制器成员组织监听，HostEvent 用于明确的语义事件；两者不必同时使用。

[源码：HostEvent.java](https://github.com/GaBoron/SPW-ModKit/blob/main/spw-hook-helper/src/main/java/io/github/gaboron/spwhooks/HostEvent.java) · [Transport.kt](https://github.com/GaBoron/SPW-ModKit/blob/main/spw-hook-helper/src/main/kotlin/io/github/gaboron/spwhooks/playback/Transport.kt)
