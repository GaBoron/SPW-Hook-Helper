# 定位原理与兼容性

Helper 的输出是供插件使用的反射成员、调用点描述符或结构化绑定对象。定位职责在 Helper，权限、Hook 注册、业务回调与释放由插件负责。

## 解析流程

1. 以宿主类加载器中的类型、方法签名、源码跟踪标记或元数据筛出候选。
2. 核对 JVM 描述符、静态/实例属性、数据类字段标签及直接 getter，必要时检查字节码调用链和默认参数掩码。
3. 按单个点位的语义约束唯一确认候选，返回实际宿主的成员和调用方。
4. 成功的结果进入实例内缓存；可持久化的扫描点位通过 `HookPointCache` 按宿主归档身份保存。

不同点位采用与其宿主能力匹配的证据。普通反射方法可以直接通过稳定的语义入口及签名确认；Compose 调用方、混音和其他内部点位可能需要检查 JAR 字节码。

```mermaid
flowchart TD
    A["插件请求点位"] --> B["筛选候选"]
    B --> C{"结构与语义唯一匹配？"}
    C -->|是| D["返回已验证的绑定"]
    C -->|否| E["受影响功能不可用"]
    D --> F["插件注册 Hook 或读取状态"]
```

## 核心接口

在插件启用时获取宿主类加载器，为该插件创建一份解析器。简单反射点位只在当前 `SpwHooks` 实例中缓存，重新创建实例即可重新解析。

| 接口 | 用途 |
| --- | --- |
| `SpwHooks(loader)` | 创建不使用磁盘缓存的解析器 |
| `SpwHooks(loader, cache)` | 为支持持久化的解析器启用点位缓存 |
| `resolve(point)` | 解析 `SpwHooks.Point<T>`，返回对应类型的结果 |
| `SpwHooks.Point<T>` | 定义自有解析点位；使用对象身份作为内存缓存键 |
| `HostEvent` | 按事件语义定位方法，校验 JVM 签名、声明类型及相关调用关系 |
| `Members.method(...)`、`Members.field(...)` | 按类名、成员名及 JVM 描述符精确解析方法或字段 |
| `SpwHooks.VERSION`、`SpwHooks.HOST_VERSION` | 获取 Helper 版本和宿主验证基准 |

`SpwHooks.resolve` 仅缓存成功的解析结果，失败时抛出 `ReflectiveOperationException`，异常包含版本和点位名称。独立的字节码扫描接口还可能抛出结构校验异常或 I/O 异常。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HostEvent
import io.github.gaboron.spwhooks.SpwHooks

private val hooks = SpwHooks(WorkshopApi::class.java.classLoader)

fun pauseMethod() = HostEvent.pause.resolve(hooks.loader())
```

这段代码仅返回宿主暂停方法的反射对象，不会控制播放，也不会注册 Hook。

## 使用约定

- 优先使用 Workshop API 提供的正式接口；仅在缺少正式入口时使用 Helper 解析宿主内部结构。
- 注册 Hook 前检查权限（例如 `PluginPermission.CLASS_TRANSFORM`）。Helper 不负责申请权限、调用业务回调或维护注册句柄。
- 对照签名和调用方确认目标，无法可靠定位时拒绝 Hook，不选取不明确的候选。
- 在插件初始化或后台线程完成解析，停用时释放注册句柄和插件持有的解析对象。
- CI 和发行构建锁定已验证的 Helper 版本。本地联合开发可使用相邻源码检出。

## 宿主变化与扫描失败边界

解析器根据宿主的实际结构定位点位，使用有明确语义的宿主入口、框架类型及必要的 JVM 参数约定。下列规则依赖可验证的元数据、调用关系或字段标签；证据缺失或不唯一时拒绝绑定。

桌面、侧栏、曲库事件和音源等归档查询共享按宿主类隔离的内存索引。第一次查询扫描可读的宿主 JAR，仅保留候选路径，按需解析候选字节码。已缓存的桌面调用方、菜单和解码器会复查对应方法体。缓存格式变化后首次使用会重新定位。

### `HostEvent`、队列命令

**可适应变化：** Kotlin 模块后缀变化、仓库重命名、搜索和选曲回调重排。

**拒绝绑定：** 同签名方法无法通过仓库元数据、搜索效果注册、状态写入或播放调用链唯一确认。

### `QueueLayout`、媒体、进度、输出设备、`NebulaAccess`

**可适应变化：** 从数据类生成的字符串拼接字节码读取语义标签，再核对字段类型与直接 getter，允许字段和方法重排。

**拒绝绑定：** 标签重复、字段类型不符、多个直接 getter 或无法确认字段来源。

### `AudioHooks.SOURCE`、`ReplayGainBindings`

**可适应变化：** 通过音频流类型关系、协程构造及播放器调用定位，允许混淆符号和协程编号变化。

**拒绝绑定：** 活跃流、文件流、句柄、增益回调或播放器增益方法不唯一。

### `SidebarSymbols`、`SidebarBindings`、曲库索引

**可适应变化：** Compose 跟踪标记、列表调用方、转发方法、泛型状态和构造参数关系，允许嵌套类及成员重排。

**拒绝绑定：** 侧栏行转发链、布局签名、状态来源或分组键无法确认。

### `lyrics.NativeLyricsTarget`

**可适应变化：** 宿主类与方法名混淆、成员重排、无关重载与干扰类。

**拒绝绑定：** 缺少或存在多个 `PlayerLyrics → LyricsContainer` 调用点、调用方式非 `INVOKESTATIC`、默认参数掩码非 `0`、`@Metadata` 时钟参数顺序变化。

### `audio.MixTargets`

**可适应变化：** `AutomixController` / `AutomixExecutionEngine` / `PreparedAutomix` / `ActiveAutomix` 内部名混淆、构造字段重排、干扰类。

**拒绝绑定：** 任一核心类缺失或重复、曲目/时长/音频流字段数量不唯一、目标类加载器缺失宿主类。

### `compose.HostPlayerTarget` / `compose.NativePlayerTarget`

**可适应变化：** Composable 类/方法名混淆、干扰类、`PlayerSheetContent` 或 `PlayerBottomSheet` lambda 调用位置。

**拒绝绑定：** `MainSurface` / `PlayerScreen` 或调用点缺失/重复、签名变化、默认参数掩码非 `0`。

### `navigation.HostUiDiscovery` / `DesktopHooks` / `AudioHooks`

**可适应变化：** 导航与桌面类重定位/混淆、成员顺序变化、`BASS` 额外重载、干扰类。

**拒绝绑定：** 导航根/栈/菜单或解码器匹配数为 `0` 或多于 `1`。

当前正式验证基准为 SPW 1.21.0 / Workshop API dev25；`SpwHooks.HOST_VERSION` 用于标识基准，而不是运行时的版本限制。

## 反射方法与字段

`SpwHooks.resolve(point)` 返回的是点位声明的实际泛型类型。例如：

- `PLAYBACK`：播放器控制器的 `Class<*>`。
- `SERVICE_FIELD`：静态播放服务的 `Field`。
- `QUEUE`：`QueueLayout`。
- `QUEUE_FLOW`、`MEDIA_ID`、`MEDIA_PATH`、`TITLE`、`ARTIST`、`ENTRY_KEY`：反射 `Method`。
- `SPEED`、`CHANGE_SPEED`、`CHANGE_VOLUME`、`CHANGE_MODE`、`LYRICS_CLOCK`：相关控制和时钟方法。

一个反射的实例方法必须在正确对象上调用。 `method.invoke(receiver, *args)` 中的 receiver 不是业务参数列表的一部分。静态方法的 receiver 传 null。 `Field.get(null)` 读取静态字段；实例字段必须传入正确类型的对象。

`Members` 可以根据字节码获得的描述符精确定位成员，防止误选同名重载：

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HostEvent
import io.github.gaboron.spwhooks.Members

val loader = WorkshopApi::class.java.classLoader
val method = HostEvent.pause.resolve(loader)
val descriptor = Members.descriptor(method)
val verified = Members.method(
    loader,
    method.declaringClass.name,
    method.name,
    descriptor,
)
```

JVM 描述符同时包含参数和返回类型。例如 `()V` 表示无参数、返回 void；`(J)V` 表示接收 long、返回 void；`(F)V` 表示接收 float、返回 void。对象类型写作 `L包/类名;`，数组以 `[` 开头。这与 Kotlin 源代码里的函数声明不是同一种表示。

`Members.field(loader, owner, name, descriptor)` 匹配字段名和字段类型；`Members.internal(type, name, result, *params)` 匹配 Kotlin 内部方法的实际命名后缀与完整签名。均要求唯一符合条件的成员。

## 创建自有解析点位

Helper 已封装多个常用能力。插件确实需要尚未提供的语义入口时，可以声明一个自己的 Point。

```kotlin
import io.github.gaboron.spwhooks.SpwHooks
import java.lang.reflect.Method

// 定义一次，后续复用这个 Point 实例。
val controllerStop = SpwHooks.Point<Method>("example.controllerStop") { host ->
    val type = host.resolve(SpwHooks.PLAYBACK)
    val method = type.getMethod("stop")
    check(method.returnType == Void.TYPE)
    method
}
```

这里只演示 Point 机制，实际项目已有 `HostEvent.stop` 可用。

name 是诊断名称，不是缓存的唯一键。即使两个 Point 使用相同名称，每个 Point 对象仍然有独立缓存；因此不要每次读取时临时创建 Point。resolve 同步进行定位，成功结果缓存在当前 SpwHooks 实例内，返回 null 或解析异常均不会成为成功缓存。昂贵的扫描应在合适的后台线程执行。

`ModelFields` 为类型结构提供字段标签、字段与直接 getter 的解析能力。它用于按数据模型的真实字段关系验证候选，并非任意类型的通用字段模糊搜索。没有足够证据时应拒绝绑定，尤其不能把反射成员数组的排列顺序当作稳定契约。
