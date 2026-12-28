# 导航与 Compose 界面

[项目首页](../README.md) · [接口索引](../HOOKS.md)

导航与页面入口通过实际调用关系、Compose 源码跟踪标记、参数签名及状态类型定位。界面内容与交互由调用插件定义。

## 导航与菜单

| 入口 | 主要用途 |
| --- | --- |
| `DesktopHooks`、`navigation.HostBytecodeIndex` | 桌面入口与宿主字节码索引 |
| `navigation.HostUiDiscovery`、`navigation.HostPlayerMenuDiscovery`、`navigation.DesktopDiscovery` | 桌面结构与播放器菜单发现 |
| `navigation.EntryBindings`、`navigation.PageTargets`、`navigation.StateTargets` | 页面入口、导航状态及结构 |
| `navigation.NativeNavigation`、`navigation.PageNavigation`、`navigation.Screen` | 宿主导航与页面路由 |
| `navigation.WindowSettings`、`navigation.MenuBindings`、`navigation.TrackFields`、`navigation.ModeTargets`、`navigation.PlaybackModes` | 窗口动作、菜单、曲目字段及模式控件 |

## Compose 界面

| 入口（`compose` 包） | 主要用途 |
| --- | --- |
| `DesktopUi`、`Site` | 界面字节码、方法和调用方 |
| `NativePlayerTarget`、`HostPlayerTarget` | 播放器层与展开状态 |
| `SidebarSymbols`、`SidebarRoute`、`SidebarBindings`、`LayoutNodes` | 侧栏入口、路由、样式与布局节点 |
| `PlayerBarTargets`、`ProgressTargets`、`SeekTargets`、`VolumeTargets` | 播放栏、进度及音量控件 |
| `QueuePopup`、`PopupGlass`、`lyricsSubmenu()`、`playerSheetSite()` | 队列及播放器弹窗、歌词子菜单 |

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
