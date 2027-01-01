# 底层定位工具

::: info 进阶接口
这些工具适合扩展 Helper 尚未提供的能力。底层定位需要了解 JVM 描述符、字节码和 Kotlin 元数据；优先使用现有的专题 API。
:::

## HostSymbols

`io.github.gaboron.spwhooks.HostSymbols` 维护基于宿主归档的候选索引。首次访问时扫描类文件，依据字节码中的文本标记筛出候选路径；后续按需解析候选。索引绑定类加载器中的宿主 Class 生命周期，不将每个 JAR 的完整字节码长期保留。

### Role：候选领域

- `TRACK`、`PLAYLIST`：曲目、歌单 repository 的原始 Kotlin 类型。
- `DECODER`、`BASS`：BASS 解码器及播放器。
- `SEARCH`、`SELECTION`：搜索栏和多选菜单回调。
- `ROW`、`LAYOUT`、`SCREEN`、`ITEMS`：侧栏行、布局、页面及列表。
- `NAV`、`MENU`：导航与菜单。
- `UI`、`MAIN`、`MINI`、`POPUP`、`QUEUE`、`SCREENS`：对应界面区段的字节码筛选范围。

Role 用于缩小搜索范围，不能因为一个 class 文件含某个字符串就认为已经唯一定位。

### 解析混淆后的原始类型

`original(loader, role): Class<*>` 查找 Kotlin Metadata d2 原始类型描述符唯一对应的类，再使用指定 loader 验证实际类型。适用于确实拥有原始类型元数据的角色，例如 TRACK、PLAYLIST、BASS；普通 UI 源码标记角色不应直接当成类型描述符解析。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HostSymbols

val loader = WorkshopApi::class.java.classLoader
val trackRepo = HostSymbols.original(
    loader,
    HostSymbols.Role.TRACK,
)
println(trackRepo.name)
```

`hasType(type, descriptor): Boolean` 检查原始元数据身份；primitive、array、bootstrap loader 或空描述符不匹配。这里的 descriptor 是原始 Kotlin 类型描述符，而非实际 JVM 混淆后的类名。读取元数据本身也可能失败。

### 检查方法体

`uiEntries(host, prefix): List<String>` 返回匹配该 UI 区段的候选 class 路径。prefix 应使用真实的源码命名空间，例如：

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HostSymbols

val entries = HostSymbols.uiEntries(
    WorkshopApi::class.java,
    "com.xuncorp.voxzen.ui.player.mini.",
)
println(entries.size)
```

- `code(methodModel): List<Instruction>`：方法体的实际指令，去除 NOP；要求存在方法体。
- `marked(methodModel, role): Boolean`：检查 Compose UI 源码跟踪标记。
- `uniqueBody(loader, role, predicate): MethodModel`：在指定角色的候选类中寻找唯一满足条件的有方法体成员。
- `resolve(loader, body): Method`：根据真实声明类、方法名和描述符转为反射 Method，并再次比较静态属性。

`uniqueBody` 的 predicate 应共同约束参数、返回值、访问标志、调用方或必要的状态写入，不能只根据标记文本或单个模糊名称返回 true。

## ModelFields

`ModelFields` 从数据类的字段投影与构造函数中字节码读取含义。不依赖 declaredFields 的排列顺序，也不调用目标对象的 toString。

### 通过语义标签查找字段

`field(type, label, expected): Field` 将数据类生成字符串中的标签与实际直接字段对应，校验字段类型完全一致，并排除静态成员。

`getter(type, label, expected): Method` 在此基础上查找直接读取该字段的唯一公开实例 getter。也可调用 `getter(field)` 从已有受检 Field 查找方法。

这里的 expected 是 JVM 类型，例如 `Long::class.java`（原生 long）、`String::class.java` 或真实宿主 Class。不要混淆 Long 的包装类型与原生类型。getter 需要真正的直接字段读取；派生计算、带额外调用的方法不会被当作等价 getter。

下面是独立的结构示例：

```kotlin
import io.github.gaboron.spwhooks.ModelFields

data class ExampleProgress(
    val position: Long,
    val duration: Long,
)

val readPosition = ModelFields.getter(
    ExampleProgress::class.java,
    "position",
    Long::class.java,
)
val value = readPosition.invoke(
    ExampleProgress(1200L, 180000L)
) as Long
```

该例须使用 Helper 可识别的数据类生成字节码；不同编译器的字符串拼接形态可能不受支持。真实宿主中应直接传入该模型对应的 Class。

### 获取构造参数到字段的关系

`constructorFields(type, descriptor): List<Field>` 核对构造函数的参数局部变量槽位及直接 PUTFIELD 写入，按构造参数槽位顺序返回字段。descriptor 是可选的**字段类型描述符**；传 null 读取全部可确认的直接赋值字段，传 `"J"` 仅选择 long 字段。

它不会为复杂计算、继承字段或转换后的写入猜测来源。宽类型 long/double 占 JVM 两个槽位。若存在多个不同构造布局、重复直接赋值或不一致的参数类型，解析将失败。

## HostBytecodeIndex

`navigation.HostBytecodeIndex` 是供导航、桌面 UI 和播放状态发现器复用的结构索引。

- `source(host): Path`：优先读取 CodeSource，必要时从 class 资源的 JAR URL 识别实际归档。
- `read(host)` 或 `read(path): HostBytecodeIndex`：解析宿主归档。此入口也支持展开的 class 目录，但只有实际 JAR 才满足其他要求归档的扫描器。
- `methods(): Collection<Body>`：所有已纳入索引且具备方法体的候选方法。
- `body(method): Body?`：按 Method 描述符查询。
- `type(name): Type?`：按 JVM 内部类名查询类型字段。

构造器也接受人工提供的 Body、Type 集合，可用于搭建不依赖真实宿主的结构测试。

索引不是整包反编译器。它预筛包含 Compose、Navigation、状态类型或 PiscesMediaItem 等特征的 class，只记录所需的信息。

### 索引数据模型

- Method：`owner`、`name`、`descriptor`；`type()` 将描述符转换成 MethodTypeDesc。
- Field：`owner`、`name`、`descriptor`。
- Type：`name`、`fields`。
- Body：`method`、`flags`、`calls`、`fields`、`strings`。

owner 和 Type.name 使用 JVM 内部格式（例如 `com/example/Class`）。反射类名使用点号格式。Kotlin 扩展函数 `HostBytecodeIndex.Method.resolve(loader)` 与 `HostBytecodeIndex.Field.resolve(loader)` 封装对应的 Members 校验。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.navigation.HostBytecodeIndex
import io.github.gaboron.spwhooks.navigation.resolve

val host = WorkshopApi.instance.javaClass
val index = HostBytecodeIndex.read(host)
println(index.methods().size)
```

在获取此索引后交给对应的发现器，再将已验证的具体 Method/Field 描述符解析为反射对象。不要随意取索引中第一个同名方法执行。

## DesktopDiscovery：桌面与播放状态结构

`discoverQueueControl(index): Site` 和 `discoverModeControl(index): Site` 分别定位播放器队列和播放模式控件，要求唯一调用点及指定 Compose 签名。

`discoverPlayerMenu(index): List<Site>` 返回更多菜单的实际调用点列表；可能存在多个调用方，因此它不是单个可全局替换的入口。

`discoverUi(index): UiTargets` 返回完整导航和侧栏结构。字段含：

- `entryBuilder`：页面入口构建。
- `sidebar`：SidebarTargets（列表调用点及布局方法）。
- `navigate`、`collapse`、`back`：导航动作。
- `playerState`、`playerExpanded`：播放器状态字段和展开 getter。
- `stack`、`locals`：页面栈与 CompositionLocal 字段。

`discoverState(index, loader): NativeStateTargets` 返回对应的 setter 描述符与 MutableStateFlow 字段。根据 PlaybackMonitor 的实际泛型返回值核对状态和进度类型，不用假定混淆类名。

五组 setter 和 states 一一对应，固定语义顺序为：媒体、播放器状态、进度、布尔状态、字节数组状态。后三者的具体业务解释应与实际宿主数据流核对；不能因为参数是 Boolean 或 ByteArray 就给它赋予未验证的含义。

## HostUiDiscovery 与 HostPlayerMenuDiscovery

这两个入口提供自己的 POINT_ID 及 CACHE_CODEC，可使用 [HookPointCache](cache.md) 保存描述符，而不用每次重新扫描整个宿主。

`HostUiDiscovery.discover(index): Targets` 的字段：

- `page`：导航根页面的目标及调用方。
- `captionEntry`、`captionControl`：标题栏入口及控件。
- `back`、`closeWindow`、`navigate`、`collapsePlayer`：返回、关闭、导航与收起播放页。
- `playerState`、`playerExpanded`：播放器状态与展开 getter。
- `navigation`：需要处理的导航变更方法集合。
- `backStack`、`locals`：导航栈和 Compose 上下文的字段。

`HostPlayerMenuDiscovery.discover(loader): Targets` 返回 `builder` 菜单构建方法及 `scopeParameter: Int`，后者为 PopupMenuScope 参数的实际零基位置。获取回调参数时，应使用该位置，不猜测参数顺序。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.navigation.HostBytecodeIndex
import io.github.gaboron.spwhooks.navigation.HostUiDiscovery
import io.github.gaboron.spwhooks.navigation.resolve

val host = WorkshopApi.instance.javaClass
val cache = HookPointCache.forPlugin("your-plugin-id")

val targets = cache.resolve(
    host,
    HostUiDiscovery.POINT_ID,
    HostUiDiscovery.CACHE_CODEC,
) {
    HostUiDiscovery.discover(HostBytecodeIndex.read(host))
}
val navigation = targets.navigate().resolve(host.classLoader)
```

这些发现器返回的是描述符，不会直接执行导航或修改页面。缓存命中后仍需用实际 loader 解析和验证整个所需目标集合。

## 何时编写新发现器

1. 用真实宿主调用关系确认目标用途。
2. 提取能长期存在的语义标记、类型、签名和结构约束。
3. 明确目标唯一时才返回，缺失和歧义应有不同诊断信息。
4. 在合成样本中覆盖改名、成员重排、无关重载、干扰类和重复目标。
5. 对运行期绑定失败保留局部回退，不在生产代码中追加未经验证的旧版本名字表。

相关源码：[HostSymbols.java](https://github.com/GaBoron/SPW-ModKit/blob/main/spw-hook-helper/src/main/java/io/github/gaboron/spwhooks/HostSymbols.java)、[ModelFields.java](https://github.com/GaBoron/SPW-ModKit/blob/main/spw-hook-helper/src/main/java/io/github/gaboron/spwhooks/ModelFields.java)、[HostBytecodeIndex.java](https://github.com/GaBoron/SPW-ModKit/blob/main/spw-hook-helper/src/main/java/io/github/gaboron/spwhooks/navigation/HostBytecodeIndex.java)。
