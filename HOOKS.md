# API 参考

本库根包为 `io.github.gaboron.spwhooks`，下列入口按宿主能力组织。每个专题包含入口、参数、返回值、调用示例和生命周期约束。

## 初次使用

[第一次 Hook](docs/first-hook.md) 从获取宿主类加载器、解析方法到注册回调和停用释放，提供完整示例。

## 核心接口

[定位原理与兼容性](docs/resolution.md)介绍解析流程、核心 API（`SpwHooks`、`HostEvent`、`Members`）与使用约定。

## 点位缓存

[缓存与批量扫描](docs/cache.md)介绍 `HookPointCache`、`HostArchiveScan`、缓存有效性、批次结果和失败恢复。

## 能力索引

| 能力 | 接口文档 | 代表入口 |
| --- | --- | --- |
| 播放与媒体状态 | [播放与媒体状态](docs/api-playback.md) | `PlaybackProgress`、`PlaybackSpeed` |
| 宿主命令与事件 | [宿主命令与事件](docs/api-events.md) | `HostEvent`、`Transport` |
| 队列与曲库 | [队列与曲库](docs/api-library.md) | `QueueLayout`、`TrackRows`、`PlaylistRows` |
| 歌词与音频 | [歌词与音频](docs/api-lyrics-audio.md) | `NativeLyricsTarget`、`HostPlaybackClock`、`MixTargets` |
| 导航与 Compose 界面 | [导航与 Compose 界面](docs/api-navigation-ui.md) | `HostPlayerTarget`、`NativePlayerTarget`、`SidebarRoute` |

## 底层定位工具

[底层定位工具](docs/api-discovery.md) 包含 HostSymbols、ModelFields、HostBytecodeIndex 与桌面结构发现器的具体参数及返回值。

## 使用约定

见[定位原理与使用约定](docs/resolution.md#使用约定)。

## 宿主变化与扫描失败边界

见[宿主变化与扫描失败边界](docs/resolution.md#宿主变化与扫描失败边界)。

## 验证与排查

见[开发与验证](docs/development.md#验证与排查)及[常见问题](docs/troubleshooting.md)。
