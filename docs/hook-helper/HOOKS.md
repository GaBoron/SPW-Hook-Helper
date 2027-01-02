# API 参考

本库根包为 `io.github.gaboron.spwhooks`，下列入口按宿主能力组织。每个专题包含入口、参数、返回值、调用示例和生命周期约束。

## 初次使用

[第一次 Hook](/hook-helper/first-hook) 从获取宿主类加载器、解析方法到注册回调和停用释放，提供完整示例。

## 核心接口

[定位原理与兼容性](/hook-helper/resolution)介绍解析流程、核心 API（`SpwHooks`、`HostEvent`、`Members`）与使用约定。

## 点位缓存

[缓存与批量扫描](/hook-helper/cache)介绍 `HookPointCache`、`HostArchiveScan`、缓存有效性、批次结果和失败恢复。

## 能力索引

| 能力 | 代表入口 |
| --- | --- |
| [播放与媒体状态](/hook-helper/api-playback) | `PlaybackProgress`、`PlaybackSpeed` |
| [宿主命令与事件](/hook-helper/api-events) | `HostEvent`、`Transport` |
| [插件生命周期](/hot-reload/) | `WorkshopLifecycle.resolve(WorkshopApi.Companion.getInstance().getClass())` 根据同步方法签名和 PF4J 调用关系唯一解析插件列表、更新和启动入口，无法确认时抛出异常 |
| [队列与曲库](/hook-helper/api-library) | `QueueLayout`、`TrackRows`、`PlaylistRows` |
| [歌词与音频](/hook-helper/api-lyrics-audio) | `NativeLyricsTarget`、`HostPlaybackClock`、`MixTargets` |
| [导航与 Compose 界面](/hook-helper/api-navigation-ui) | `HostPlayerTarget`、`NativePlayerTarget`、`MiniPlayerLocator`、`SidebarRoute` |

## 底层定位工具

[底层定位工具](/hook-helper/api-discovery) 包含 `HostSymbols`、`ModelFields`、`HostBytecodeIndex` 与桌面结构发现器的具体参数及返回值。

## 使用约定

见[定位原理与使用约定](/hook-helper/resolution#使用约定)。

## 宿主变化与扫描失败边界

见[宿主变化与扫描失败边界](/hook-helper/resolution#宿主变化与扫描失败边界)。

## 验证与排查

见[开发与验证](/hook-helper/development#验证与排查)及[常见问题](/hook-helper/troubleshooting)。
