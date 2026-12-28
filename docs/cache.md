# 缓存与批量扫描

`HookPointCache` 针对需要扫描宿主字节码的点位。它只保存方法、字段等描述符或扫描索引，不保存宿主实例、类加载器及 Hook 句柄。

## 创建与使用

| 接口 | 用途 |
| --- | --- |
| `HookPointCache.forPlugin(pluginId)` | 按插件 ID 使用独立缓存文件 |
| `HookPointCache.at(file)` | 使用插件自行指定的缓存文件路径 |
| `HookPointCache.disabled()` | 禁用持久化缓存 |
| `identityOf(host)` / `identityOf(archive)` | 从宿主类或归档路径获取缓存身份 |
| `read(identity, pointId, codec)`、`write(...)` | 读取或写入指定点位 |
| `resolve(host, pointId, codec, loader)` | 优先读取缓存，未命中则运行传入的解析函数 |
| `invalidate(pointId)`、`clear()` | 使单个点位或整个缓存失效 |

建议每个插件按实际宿主归档持有一个缓存实例，并复用该归档的扫描入口。同一缓存文件不应由多个独立实例或进程同时写入。如果两项能力位于不同归档，分别使用独立缓存文件，避免不同宿主身份交替覆盖单一快照。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.compose.HostPlayerTarget

private val cache = HookPointCache.forPlugin("your-plugin-id")

fun discoverPlayerTarget(): HostPlayerTarget =
    HostPlayerTarget.discover(WorkshopApi.instance.javaClass, cache)
```

默认文件为：

- Windows：`%LOCALAPPDATA%/spw-hook-helper/<pluginId>/hook-points.properties`，环境变量缺失时使用用户主目录的 AppData/Local。
- 其他系统：`$XDG_CACHE_HOME/spw-hook-helper/<pluginId>/hook-points.properties`，未设置时使用 `~/.cache`

插件也可通过 `at(Path)` 将缓存放入自己的数据目录。

### 文件内容与容量边界

缓存为 UTF-8 Properties 格式。文件包含内部格式号（当前为 2）、Helper 版本、宿主归档 SHA-256、大小、修改时间、点位编码字段，以及对内容的 SHA-256 校验值。这不是歌词、音频或用户配置的备份文件。

- 当前读取上限为 256 KiB，超出时按缓存未命中处理。点位应保存短描述符或有限索引，不保存原始 Class 字节。
- 同一宿主身份的 write 会保留已有其他点位，覆盖同一 pointId；切换到另一宿主身份后建立新快照。
- clear 重置内存身份并写入空快照。它不承诺删除整个文件，也不影响已经由 SpwHooks 实例解析并持有的对象。
- 文件创建或替换失败时记录 DEBUG 日志，仍可用本次成功解析到的结果。临时文件在正常异常清理路径中删除。

不设置按时间过期的 TTL；命中与否由宿主身份、Helper 版本、格式与点位校验决定。缓存目录不可用时持久化可禁用，可通过 isEnabled() 查询。解析功能仍然按照其本身的宿主结构要求运行。

## 缓存有效性与恢复

1. 首次解析时扫描宿主，成功后保存点位；以后优先读取缓存。
2. 缓存绑定宿主归档的 SHA-256、文件大小、修改时间、Helper 版本及点位标识。宿主或 Helper 变化、文件校验失败、描述符无法解码时，重新解析。
3. 缓存使用固定文件，在支持原子移动的文件系统上通过临时文件原子替换。
4. 非归档形式的类路径不使用持久化缓存；要求宿主 JAR 的扫描器仍需要可读取的 JAR。

::: warning 缓存命中不代表 Hook 已安装
若点位在实际绑定或注册阶段失效，应关闭本次已注册的句柄、使对应缓存失效，再重新定位并尝试一次；仍不成功则仅禁用受影响功能。不应将权限不足当作点位失效重复扫描。
:::

```kotlin
cache.invalidate(HostPlayerTarget.POINT_ID)
val fresh = HostPlayerTarget.discover(WorkshopApi.instance.javaClass, cache)
```

若通过 `SpwHooks.resolve` 取得的点位已进入内存缓存，重试前还应创建新的 `SpwHooks` 实例，避免继续使用旧的内存结果。

## 支持持久化缓存的入口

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

## 合并扫描多个点位

对同一宿主归档，需要解析原生歌词与播放页时可以在同一个扫描会话中声明两个目标：

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.HostArchiveScan
import io.github.gaboron.spwhooks.lyrics.NativeLyricsTarget
import io.github.gaboron.spwhooks.compose.NativePlayerTarget

private val cache = HookPointCache.forPlugin("your-plugin-id")

fun discoverTargets() {
    val archive = NativeLyricsTarget.hostArchive(WorkshopApi::class.java)
    val scan = HostArchiveScan.create(archive, cache)
    val lyrics = scan.add(NativeLyricsTarget.scanTarget())
    val player = scan.add(NativePlayerTarget.scanTarget())
    val results = scan.execute()

    val lyricTarget = results.getOrNull(lyrics)
    val playerTarget = results.getOrNull(player)
    // 分别使用解析成功的点位，失败原因可通过 results.failure(key) 获取。
}
```

缓存命中时复用对应索引或描述符；未命中目标共享一次归档遍历。不同宿主归档使用各自的扫描会话。需要强制取得某个目标时使用 `getOrThrow(key)`；`wasCached(key)`、`scannedArchive()` 和 `scannedEntries()` 可用于诊断。

`HostArchiveScan` 批处理异常与缓存语义：

- **单目标隔离**：单个目标在 `readCached`、`openCollector`、`accept`、`finish` 中抛出的非致命异常（含缺失可选依赖导致的 `LinkageError`）仅记录到该目标结果，不影响同批次其他目标的解析和缓存持久化；若 `Collector` 实现 `AutoCloseable`，批次结束时统一关闭。
- **归档与致命错误不吞没**：宿主 JAR 无法打开或读取失败（`IOException`）、扫描或完成阶段检测到归档被修改（`IllegalStateException`）、线程中断（`InterruptedException`）以及 `VirtualMachineError` 会立即向上传播，且归档级 `IOException` 不会误清有效缓存。
- **同实例缓存身份边界**：同一 `HookPointCache` 实例在宿主路径、大小和修改时间均未变化时复用内存中的 `HostIdentity` 以避免重复计算 SHA-256；新实例或大小/修改时间变化时会重新计算 SHA-256。

## 选择缓存方式

日常接入使用 `HookPointCache.forPlugin("你的插件ID")`，各插件各自持有独立缓存。不要复制其他插件的 ID。想将缓存置于自己插件已有的缓存目录时，使用 `HookPointCache.at(path)`；临时验证和测试可使用 `HookPointCache.disabled()`。

`file()` 返回实际缓存文件路径，禁用模式可能返回 null。 `identityOf(host)` 返回宿主归档身份（路径、大小、修改时间与 SHA-256），非归档或无法获取身份时可为空。

## 自定义缓存编码器

内置点位通常无需实现 Codec。对插件自己编写的解析器，选择能够在下一次启动重新验证的简单描述符作为缓存值。以下只展示自定义字符串点位的 Codec：

```kotlin
import io.github.gaboron.spwhooks.HookPointCache

val descriptorCodec = object : HookPointCache.Codec<String> {
    override fun encode(
        value: String,
        out: MutableMap<String, String>,
    ) {
        out["descriptor"] = value
    }

    override fun decode(input: Map<String, String>): String =
        HookPointCache.requireValue(input, "descriptor")
}
```

`encode` 写入相对键值，`decode` 验证格式并返回结果；出现旧格式或非法字段时应拒绝解码。内部缓存不会替你验证自定义描述符是否符合实际目标方法。

```kotlin
import io.github.gaboron.spwhooks.HookPointCache

fun resolveDescriptor(
    cache: HookPointCache,
    host: Class<*>,
    discover: () -> String,
): String = cache.resolve(
    host,
    "example.point.v1",
    descriptorCodec,
) { discover() }
```

这一片段复用上面的 descriptorCodec，discover 由调用方实现，返回实际定位后的描述符。拿到缓存结果后还应使用当前宿主类加载器重新验证相关类和方法。建议在点位语义或自定义编码格式改变时更新自己的点位 ID，不与旧格式混用。

pointId 必须非空、不含冒号且长度不超过 128；pluginId 会清理为字母、数字、点、短横线和下划线的目录名，其他字符替换为下划线。用实际 Workshop 插件 ID，避免不同 ID 清理后发生冲突。

Codec 提供了 `putStringList(out, key, values)` 与 `readStringList(input, key, min, max)` 用于有限长度列表的编码和解码；`requireValue` 拒绝缺失、空白及超过 4096 字符的字段。解码后仍需要验证描述符内容。

不应把 `Method`、`Field`、`ClassLoader`、播放器实例或 Hook 句柄序列化保存。持有这些内存对象的生命周期与一次宿主运行绑定。插件停止后，缓存可以保留，但注册句柄必须释放。

## 批次目标和结果

默认直接使用各模块提供的 `scanTarget()`。实现自有目标时使用 `HostArchiveScan.Target<T>`：

- `pointId()`：点位的唯一语义标识。
- `markers()`：该目标关注的非空源码或字节码标记。
- `prefilters()`：可选公共前缀，用于排除无关 class；每个 marker 应包含至少一个预筛标记。
- `readCached(jar, cache, identity)`：读取并验证缓存，未命中返回 null，需要复查归档时使用 jar.open()。
- `openCollector()`：为当前批次创建独立的 Collector 实例。

Collector 的 `accept(entryName, classBytes, latin1Pool)` 只在命中目标标记的 class 上被调用，进一步执行真实字节码验证。 `finish(jar, cache, identity)` 负责最终唯一性验证、生成结果并保存有效缓存。标记匹配只是预筛条件，不是完整的成功条件。

`scan.add(target)` 返回本次扫描独有的 Key；不要将另一会话的 Key 传入 Results。 `execute()` 返回同批次所有独立结果：

- `getOrNull(key)`：失败返回 null。
- `getOrThrow(key)`：失败重新抛出异常。
- `isSuccess(key)`：目标是否成功。
- `failure(key)`：目标失败原因；成功时为空。
- `wasCached(key)`：该目标是否使用有效缓存。
- `scannedArchive()`、`scannedEntries()`：此次是否遍历、扫描 class 条目数量。

若启用混音、原生歌词和原生播放页三项能力，先用 `HostArchiveScan.sameArchive(first, second)` 确认不同入口实际来自同一个文件，再合并进一个批次。不要因为显示版本一样就假设归档相同。
