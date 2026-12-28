# 缓存与批量扫描

[项目首页](../README.md) · [接口索引](../HOOKS.md)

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

## 缓存有效性与恢复

1. 首次解析时扫描宿主，成功后保存点位；以后优先读取缓存。
2. 缓存绑定宿主归档的 SHA-256、文件大小、修改时间、Helper 版本及点位标识。宿主或 Helper 变化、文件校验失败、描述符无法解码时，重新解析。
3. 缓存使用固定文件，在支持原子移动的文件系统上通过临时文件原子替换。
4. 非归档形式的类路径不使用持久化缓存；要求宿主 JAR 的扫描器仍需要可读取的 JAR。

缓存命中不代表 Hook 已成功安装。若点位在实际绑定或注册阶段失效，应关闭本次已注册的句柄、使对应缓存失效，再重新定位并尝试一次；仍不成功则仅禁用受影响功能。不应将权限不足当作点位失效重复扫描。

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
