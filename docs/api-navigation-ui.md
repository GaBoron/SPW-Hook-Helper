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
- `moreMenu`、`pointerSetting`、`fullscreenCaption`：可选更多菜单、鼠标设置及全屏标题栏。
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

`SidebarSymbols.resolve(loader)` 返回路由项、行 owner、调用方、布局、度量和页面类型。 `SidebarBindings.resolve(ui, minWidth)` 则进一步提供侧栏 surface/content/background/provider、导航和布局 CompositionLocal、标题高度、展开宽度、样式及展开状态。 `minWidth` 为最小宽度参数（浮点数）；调用 `isExpanded(state)` 需传实际宿主状态对象。

`SidebarStyle(factory)` 解析实际样式构造参数和字段；`LayoutNodes` 提供 Compose 布局基础绑定。不要随意复用另一版本的位置编号或改写宿主全局 CompositionLocal。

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

`PlayerBarTargets` 含 `site`、导航 CompositionLocal、Sheet 及 toggle 方法；`capsule`、`expandedTime`、`uiArtist` 是可选绑定。 `playerBarExpandedTime(host)` 定位展开播放器时间文本，`playerBarMenu(host)` 定位菜单。

`SeekTargets` 含进度表面、悬停状态构造、毫秒 getter 和可选时间格式化方法。 `VolumeTargets` 含音量表面调用点及输出设备方法。 `ProgressTargets`、`QueuePopup`、`PopupGlass` 供子类访问相关弹层和状态成员。`lyricsSubmenu()` 解析播放器歌词子菜单方法，`playerSheetSite()` 定位播放器底部 Sheet 调用点。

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

`DesktopDiscovery`、`EntryBindings`、`PageTargets`、`StateTargets`、`ModeTargets`、`MenuBindings` 和 `TrackFields` 提供更低层的 UI 定位、页面状态、播放模式与菜单字段。部分为基类的受保护成员，需要通过继承实现具体业务，不能从外部直接读取。用这些入口实现特殊 UI 时，先确认需求是否已经可以用上面的公开入口满足。
