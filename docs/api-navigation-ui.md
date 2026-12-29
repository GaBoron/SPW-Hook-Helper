# 导航与 Compose 界面

导航与页面入口通过实际调用关系、Compose 源码跟踪标记、参数签名及状态类型定位。界面内容与交互由调用插件定义。

## 导航与菜单

| 入口 | 主要用途 |
| --- | --- |
| `DesktopHooks`、`navigation.HostBytecodeIndex` | 桌面入口与宿主字节码索引 |
| `navigation.HostUiDiscovery`、<br>`navigation.HostPlayerMenuDiscovery`、<br>`navigation.DesktopDiscovery` | 桌面结构与播放器菜单发现 |
| `navigation.EntryBindings`、<br>`navigation.PageTargets`、<br>`navigation.StateTargets` | 页面入口、导航状态及结构 |
| `navigation.NativeNavigation`、<br>`navigation.PageNavigation`、<br>`navigation.Screen` | 宿主导航与页面路由 |
| `navigation.WindowSettings`、<br>`navigation.MenuBindings`、<br>`navigation.TrackFields`、<br>`navigation.ModeTargets`、<br>`navigation.PlaybackModes` | 窗口动作、菜单、曲目字段及模式控件 |

## Compose 界面

| 入口（`compose` 包） | 主要用途 |
| --- | --- |
| `DesktopUi`、`Site` | 界面字节码、方法和调用方 |
| `NativePlayerTarget`、`HostPlayerTarget` | 播放器层与展开状态 |
| `SidebarSymbols`、<br>`SidebarRoute`、<br>`SidebarBindings`、<br>`LayoutNodes` | 侧栏入口、路由、样式与布局节点 |
| `PlayerBarTargets`、<br>`ProgressTargets`、<br>`SeekTargets`、<br>`VolumeTargets` | 播放栏、进度及音量控件 |
| `QueuePopup`、<br>`PopupGlass`、<br>`lyricsSubmenu()`、<br>`playerSheetSite()` | 队列及播放器弹窗、歌词子菜单 |

上述为能力入口索引，具体签名与参数以对应标签中的源码为准。

## 发现播放页结构

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.compose.HostPlayerTarget

private val cache = HookPointCache.forPlugin("your-plugin-id")

fun discoverPlayer() =
    HostPlayerTarget.discover(WorkshopApi.instance.javaClass, cache)
```

`HostPlayerTarget` 与 `NativePlayerTarget` 用于不同的播放器层与调用点，按所需替换或观察的宿主组件选择。需要同时定位歌词与播放页时可使用[批量扫描](cache.md#合并扫描多个点位)。

## 侧栏与导航

`SidebarSymbols` 按实际 Compose 行组件、转发调用及签名识别侧栏结构；`SidebarRoute` 提供行方法、调用方和导航 CompositionLocal。插件通过这些绑定注册界面 Hook，自己管理页面状态和导航入口。

替换 Composable 前应核对调用方和业务参数，生命周期结束时移除注册。定位阶段宜在初始化或后台执行，界面回调内复用已解析对象。

## Compose Hook 与普通方法 Hook 的区别

Composable 在编译后除了业务参数，还会携带 Composer 和编译器生成的变化/默认参数。Workshop 的 Compose Hook 注册需要目标、调用方和业务参数列表。

`Site(method: Method, caller: String)` 正是这种定位结果，它的 `parameters` 已截取 Composer 之前的业务参数类型。在注册时优先使用 `site.parameters`，不要自己编号末尾参数。

下面以播放器底部菜单调用点为例，只打印定位结果：

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.compose.playerBarMenu

val site = playerBarMenu(WorkshopApi::class.java)
println(site.method.declaringClass.name)
println(site.method.name)
println(site.caller)
println(site.parameters)
```

对于需要在宿主组件后添加内容的插件，可以在实际目标和业务参数适用时使用 Workshop 的 `afterComposable`。空内容只用于演示注册签名：

```kotlin
@file:OptIn(com.xuncorp.spw.workshop.api.UnstableSpwWorkshopApi::class)

import com.xuncorp.spw.workshop.api.PluginPermission
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.compose.Site

fun installAfter(site: Site): AutoCloseable? {
    if (!WorkshopApi.manager.isPermissionGranted(
            PluginPermission.CLASS_TRANSFORM
        )
    ) return null

    return WorkshopApi.hookRegistrar.afterComposable(
        site.method.declaringClass.name,
        site.method.name,
        site.caller.replace('/', '.'),
        parameterTypes = site.parameters,
    ) {
        // 在此处编写自己的 Composable 内容。
    }
}
```

实际 UI 逻辑由调用插件实现。使用 `replaceComposable` 会替换原有内容，需明确目标与回退行为；如果只添加内容，不应把整个宿主界面替换掉。句柄需由插件保存并在停用时关闭。

## 使用 DesktopUi 查找 Compose 源码标记

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.compose.DesktopUi

val ui = DesktopUi(
    WorkshopApi::class.java,
    "player.mini",
    HookPointCache.forPlugin("my-plugin"),
)
val method = with(ui) {
    marked("MiniTimeText").target()
}
```

`section` 决定源码跟踪前缀，`marked(name)` 要求其中的标记唯一匹配。返回的是 JDK Class-File API 的 MethodModel，可通过 DesktopUi 的扩展函数 `target()` 转为 Method、`owner()` 读取内部类名、`calls()` 取得方法体中的 InvokeInstruction。

该入口读取宿主归档；应在初始化或后台完成，不在 Compose 重组中构造。

## 播放器层的选择

`HostPlayerTarget.discover(hostClass, cache)` 返回：

- `composition`：宿主播放器 Composable 描述符。
- `caller`：注册应针对的调用方。
- `sheetLocal`：播放器 Sheet CompositionLocal 的访问描述符。
- `expanded`：展开状态的访问描述符。

`NativePlayerTarget.discover(hostFile, cache)` 提供更完整的原生播放页结构：

- `page`、`caller`、`parameters`：主页面及调用方、业务参数。
- `theme`、`chrome`、`glassEnabled`、`glassCaller`：主题、外围组件和玻璃背景相关调用点。
- `sheetLocal`、`sheetExpanded`、`sheetBottom`、`sheetProgress`：Sheet 状态与进度。
- `moreMenu`、`pointerSetting`、`fullscreenCaption`：可选更多菜单、鼠标设置及全屏标题栏。其中 `moreMenu` 除 `builder`、`artistNames`、`library`、`trackFlow`、`mediaId`、`playerState` 外，在新版歌词操作菜单结构下还提供可选的 `lyricsActionFactory` 与 `lyricsActionEnabled`。
- `windowPlayerMount`、`captionThemeCallers`：窗口播放器挂载及相关调用方。

成员描述符包含 `owner`、`name`、`descriptor`，必要时使用 `Members.method(loader, owner, name, descriptor)` 获取反射方法。可选结构为空表示该能力未成功识别；调用插件仍应保证主功能可用。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.compose.NativePlayerTarget
import io.github.gaboron.spwhooks.lyrics.NativeLyricsTarget

val host = NativeLyricsTarget.hostArchive(WorkshopApi::class.java)
val target = NativePlayerTarget.discover(
    host, HookPointCache.forPlugin("my-plugin")
)
println(target.page)
println(target.moreMenu)
```

不能只依据方法名相似选择播放器层。根据你要改变的是播放页主体、Sheet 状态、外围组件还是菜单，选择最小且具体的调用点。

## 侧栏结构和导航

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.compose.SidebarRoute

val routes = SidebarRoute(WorkshopApi::class.java.classLoader)
println(routes.routeRow)
println(routes.rowCaller.name)
```

`routeRow` 是侧栏行方法，`rowCaller` 是调用它的类；`navigator` 是宿主 Navigation CompositionLocal。 `isSettings(item)` 判断是否为实际设置路由，不是判断标题文本等于“设置”。

`SidebarSymbols.resolve(loader)` 返回路由项、行 owner、调用方、布局、度量和页面类型。 `SidebarBindings.resolve(ui, minWidth)` 则进一步提供侧栏 surface/content/background/provider、导航和布局 CompositionLocal、标题高度、展开宽度、样式及展开状态。 `minWidth` 是校验宿主宽度的下限（实际宽度必须有限且大于该值），而不是修改侧栏宽度的设置；调用 `isExpanded(state)` 需传实际宿主状态对象。

`SidebarStyle(factory)` 的 type、fields、constructor 构成实际样式模型的结构；Helper 核对字段顺序与构造参数类型，并要求模型含两个 TextStyle 字段。子类如果要复制样式，应保留未修改字段，不直接依赖旧版本的字段位置。

### 侧栏配置生命周期

`SidebarBindings.isEnablingPlugin()` 是 Composable 方法，从当前 Navigator 的路由栈判断宿主是否正在呈现启用插件的页面。若插件修改侧栏或导航，应保留这个宿主页面的原有行为。

`DesktopUi.iconSpacer()` 根据 SidebarItemLayout 中唯一的 Spacer 调用获取 Site，适合定位图标与文字之间的间距；需要 `DesktopUi(host, "main")` 中的侧栏标记。

`LayoutNodes` 的受保护成员包括：

- node、children：LayoutNode 类型及节点子项 getter。
- attached、deactivated：节点是否附着、是否停用状态。
- read、write：Modifier 读取与修改。
- semantics：语义配置 getter。

操作布局前先确认节点仍属于当前组合且未停用，保留宿主原有 Modifier 语义；不能将 LayoutNode 对象保留到下次窗口重建。

## 原生迷你播放条节点

在 `playerBarMenu(host)` 的组合回调中取得播放条 Row 的 `LayoutInfo`，等本次组合应用完成后，在 UI 线程调用 `MiniPlayerLocator.locate(row)`。

```kotlin
import androidx.compose.ui.layout.LayoutInfo
import io.github.gaboron.spwhooks.compose.MiniPlayerLocator

val locator = MiniPlayerLocator()
fun readBar(row: LayoutInfo) = locator.locate(row)
```

返回的 `MiniPlayerNodes<LayoutInfo>` 只描述本次布局。播放条已经脱离、停用或无法唯一识别信息区时返回 `null`。各字段独立可空，只有 `column` 始终指向信息区外层。

| 字段 | 含义 |
| --- | --- |
| `title` | 折叠或展开时的歌名文本 |
| `artist` | 折叠时的独立歌手文本，不含歌词内部的回退文字 |
| `lyricsContainer` | 包住原生歌词渲染器的动画槽，换行时无需操作内部文字 |
| `hints` | 悬停时带图标和文字的提示区域 |
| `timeRow` | 展开时的播放时间行 |
| `expanded` | 展开为 `true`，折叠为 `false`，证据不足时为 `null` |

悬停切换时提示与歌手可能短暂共存。展开和折叠的两套内容同时存在时，只返回信息区。插件可监听信息区布局变化和目标节点脱离，在下一帧重新读取，释放失效节点上的自有修饰。定位器不缓存节点，不注册监听，也不修改布局或交互。

若已经通过 `playerBarExpandedTime(host)` 拿到时间组件的直接父节点，可用 `locator.expandedTimeRow(parent)` 单独定位时间行。没有唯一匹配时返回 `null`。

## 播放栏相关入口

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.compose.PlayerBarTargets
import io.github.gaboron.spwhooks.compose.SeekTargets
import io.github.gaboron.spwhooks.compose.VolumeTargets

val host = WorkshopApi::class.java
val bar = PlayerBarTargets.resolve(host)
val seek = SeekTargets.resolve(host)
val volume = VolumeTargets.resolve(host)
```

按需选择入口。只需要菜单或时间文本时，直接调用 `playerBarMenu(host)` 或 `playerBarExpandedTime(host)`。两者返回 `Site`，无法唯一定位时抛出异常。

同时需要多个点位时，调用 `PlayerBarTargets.resolve(host)`。菜单和导航相关的 `site`、`navigator`、`sheet`、`toggle` 是必需项。以下字段独立解析，失败时仅对应字段为 `null`，由插件决定如何显示。

| 可选字段 | 宿主提供的内容 |
| --- | --- |
| `capsule` | 迷你播放栏的布局上下文与胶囊状态读取方法 |
| `expandedTime` | 展开播放器的时间文本方法及调用方 |
| `uiArtist` | 读取界面显示艺人名的 Compose 方法 |

### 进度和悬停预览

`SeekTargets.surfaceSite` 对应悬停浮层内容中的 Surface 调用；hoverStateFactory 是非 Composable 的悬停状态构造方法。timeMsGetter 从实际悬停状态读取毫秒位置，formatTime 是可选的宿主时间格式化方法。

`ProgressTargets.site` 对应 MiniTimeSeekbar，公开 setter 的实际参数为 MutableFloatState 和 Float，返回 Kotlin Unit。它更新父级绘制比例，不等同于实际跳转命令。需要实现拖动预览时，不要每一帧把预览的位置写入播放引擎作为已确认的 seek。

### 音量浮层

`VolumeTargets.site` 特意将 VolumeItem 的目标限定在播放器音量浮层的内容 lambda。相同的 VolumeItem 也被音频设置页调用，因此全局替换可能导致设置页重复出现设备控件。devices 是 DevicesItem 的方法，供实际 UI 渲染使用。

### 队列浮层

`QueuePopup.site` 是队列弹窗的实际目标与调用方；受保护的 position 是可选定位提供器方法，nativeContent、row、clear 分别为原生内容、队列行和清除队列的回调点。player、queue 及 layout 提供实际播放器和队列状态；play 是按位置播放方法。

只有在用户明确点击相应操作时才提交队列变更。渲染浮层不应触发实际播放、清空或顺序调整。

### 菜单与材质

`lyricsSubmenu(host): Method` 识别播放器更多菜单中的歌词子菜单构建方法，签名为 `(Boolean, Boolean, Boolean, Navigator, Function1, PopupMenuScope) -> Unit`（第 3 个布尔参数为 SPL 复制启用状态，末参为 `PopupMenuScope`）。该点位适合在宿主已经加入原菜单项之后追加自己的菜单项；它不是完整菜单页面。

`playerSheetSite(): Site` 定位 Salt UI BottomSheetScaffold 对应调用，能够观察宿主 Sheet，即使内容由其他插件提供。

`PopupGlass(loader)` 是受保护的弹窗材质绑定基类，backdrop、children 为宿主材质和菜单子项裁切相关 CompositionLocal，source、surfaces、properties、density 访问对应玻璃源及表面信息。材质对象关联当前组合；不拥有宿主全局材质资源。

这些是宿主特定结构，获取反射对象不代表设置更改已经执行。若要主动调整音量或播放进度，请使用对应的播放控制能力。

## 打开宿主页面

```kotlin
import io.github.gaboron.spwhooks.navigation.PageNavigation
import io.github.gaboron.spwhooks.navigation.Screen

val navigation = PageNavigation()
val openSettings: () -> Unit = navigation.open(Screen.Settings)

// 只在用户点击相关按钮后执行。
// openSettings()
```

`open(screen)` 返回待执行动作，创建时不会导航。支持 Track、Album、Artist、Folder、SoundEffects、Settings、Workshop、KeyboardShortcut。执行时同时收起覆盖页面的播放页。

`NativeNavigation(loader)` 适用于已有真实 navigator 的界面场景。 `pluginSettings` 接收插件 ID、`album` 接收两个 String 参数、`artist` 接收一个 String 参数的实际路由构造器；`open(navigator, destination)` 执行导航并收起播放器。构造路由时参照宿主路由参数语义，不要交换字符串的含义。 `togetherSheet(navigator)` 返回一起听覆盖层的导航动作，保留底部播放页。

`navigation.PlaybackModes.select(name)` 返回切换指定播放模式的动作；`cycle()` 直接循环切换。 `WindowSettings.toggle(property)` 返回切换指定布尔型宿主属性的动作，属性名需与真实 getter/setter 对应，不是任意配置键。

## 低层导航与菜单绑定

`DesktopHooks.NAVIGATION`、`DesktopHooks.PLAYER_MENU` 是可通过 SpwHooks 缓存解析的桌面界面点位；前者返回目标 Method 和调用方 Class，后者返回菜单方法。

`HostBytecodeIndex.read(host)` 建立宿主字节码索引，`HostUiDiscovery.discover(index)` 查找页面、导航、窗口、返回及入口调用；`HostPlayerMenuDiscovery.discover(loader)` 查找菜单目标。目标描述符可缓存，绑定运行时仍需核对实际签名。

### 页面注册与导航上下文

`EntryBindings(loader, routeType, navigatorType)` 的 entryBuilder 是页面入口构建方法。子类还可访问 configPage(id)、navigate、back、backStack，以及 Nav3 的入口提供器、内容键、metadata、getContent、copyProvider 等绑定。

它们对应的是实际的 Navigation3 页面注册内容，修改时应保留原路由及来源上下文。`basicScreen(screenOwner): Method` 按明确的 Modifier、页面内容回调、字符串标题、BasicScreenStyle、Composer 和编译器尾部参数签名定位基础页面组件。

`PageTargets(targets, loader)` 接收 DesktopDiscovery.discoverUi 返回的 UiTargets；其受保护成员已将 entryBuilder、sidebarLayout、导航、窗口状态、导航栈与 locals 描述符转换为实际的 Java 反射对象。configPage(id) 创建插件配置路由值，不会自动打开它。

### 状态与模式

`StateTargets(targets, loader)` 接收 DesktopDiscovery.discoverState 的结果。受保护成员包括 methods（实际 setter）、flows（对应 MutableStateFlow）、mediaConstructor、progressConstructor 和 states 枚举映射；times(progress) 从进度对象按语义读取 position、duration。修改本地展示时不应随意写入宿主全局状态流。

`ModeTargets(index, loader)` 包含公开 mode 与 queuePopup 调用点；受保护成员 renderBody、renderMode、stateClass、state、popup、modes 提供模式渲染、图标状态与弹窗绑定。它描述 UI 控件结构，不是切换播放模式的公开命令；主动切换使用 PlaybackModes。

### 菜单使用的播放数据

`MenuBindings(loader, playerState)` 接收一个返回播放状态 StateFlow 的真实静态方法。子类可通过受保护的 media、playbackState、lyrics 延迟读取当前媒体、播放器状态和歌词内容流。歌词服务的实例访问只在读取 lyrics 时发生，可能触发宿主初始化。无需歌词的菜单不要提前读取它。

`TrackFields(builder)` 从实际菜单构建方法的第一个形参定位 Track 类型，提供 album、albumArtist getter。输入必须是这个实际 Track 实例，不是媒体队列条目。
