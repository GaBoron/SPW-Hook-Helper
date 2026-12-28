# 队列与曲库

[项目首页](../README.md) · [接口索引](../HOOKS.md)

队列入口用于解析原始队列、随机队列、索引和槽位关系；曲库入口用于读取内部曲目、回放增益及歌单成员等字段。

## 入口

| 入口 | 主要用途 |
| --- | --- |
| `QueueLayout` | 原始与随机队列、索引及槽位结构 |
| `queue.QueueCommands`、`queue.HostQueueSelection`、`queue.PlaybackModes` | 队列命令、选曲与播放模式 |
| `library.LibraryRefresh`、`library.LibraryIndexTargets` | 曲库刷新、分类索引、列表及网格状态 |
| `library.TrackRows`、`library.PlaylistRows` | 曲目、回放增益、歌单及成员 |


## 解析队列布局

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.SpwHooks
import io.github.gaboron.spwhooks.QueueLayout

fun resolveQueueLayout(): QueueLayout {
    val hooks = SpwHooks(WorkshopApi::class.java.classLoader)
    return hooks.resolve(SpwHooks.QUEUE)
}
```

`QueueLayout` 提供队列状态与条目类型，以及 `mode()`、`original()`、`index()`、`shuffled()`、`shuffledIndex()`、`ready()`、`slot()` 和 `media()` 等反射方法。应在同一已读取的队列快照上调用这些成员，保持索引与顺序一致。

## 曲库数据来源

- `library.TrackRows` 提供曲目仓库、挂起查询方法、ID、音频字段、回放增益与已有音频哈希的访问成员。
- `library.PlaylistRows` 提供歌单仓库、歌单流、指定歌单的成员流及相关访问成员。
- `library.LibraryRefresh` 和 `library.LibraryIndexTargets` 用于刷新与界面索引定位。

访问曲库时检查 `LIBRARY_READ` 及所需 Hook 权限。挂起方法和 Flow 应由插件在合适的协程上下文处理，避免将数据库查询放到 UI 渲染热路径。
