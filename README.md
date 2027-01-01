<p align="center">
  <img src="docs/public/assets/spw-hook-helper-logo.svg" width="160" height="160" alt="SPW ModKit 图标">
</p>

<h1 align="center">SPW ModKit</h1>

<p align="center"><a href="https://github.com/GaBoron/SPW-ModKit/releases/tag/v0.1.9"><img src="docs/badges/release.svg" alt="v0.1.9"></a> <img src="docs/badges/spw-compat.svg" alt="SPW 1.21.0 / dev25"> <a href="https://gaboron.github.io/SPW-ModKit/getting-started"><img src="docs/badges/integration.svg" alt="接入指南"></a> <a href="https://gaboron.github.io/SPW-ModKit/HOOKS"><img src="docs/badges/api.svg" alt="接口文档"></a> <a href="https://github.com/GaBoron/SPW-ModKit/issues"><img src="docs/badges/issues.svg" alt="问题反馈"></a> <a href="LICENSE"><img src="docs/badges/gpl.svg" alt="GPL-3.0-only"></a></p>

面向 Salt Player for Windows（SPW）插件开发的工具集。现有 Hook Helper 模块提供 JVM Hook 辅助能力，集中维护宿主内部接口的定位、校验与缓存。

Helper 根据签名、类型关系、元数据和字节码调用关系定位宿主方法、字段与调用点，在构建阶段嵌入插件包。

**验证基准：SPW 1.21.0 · Workshop API dev25**

点位按宿主的实际结构解析，可靠匹配的点位可以跨宿主版本使用；无法唯一确认的点位拒绝绑定。具体边界见 [定位原理与兼容性](https://gaboron.github.io/SPW-ModKit/resolution)。

## 模块结构

本仓库采用多模块 Gradle 工程组织。根工程统一管理版本号，各模块独立构建和打包，通过同一个 GitHub Release 分发各自的构件；文档统一维护在 `docs/`：

| 模块 | 坐标 | 职责 |
| --- | --- | --- |
| [`spw-hook-helper`](spw-hook-helper/) | `io.github.gaboron:spw-hook-helper` | JVM Hook 辅助库，提供宿主内部接口的定位、校验与缓存 |

后续新增插件开发工具模块可直接作为独立子工程接入 `settings.gradle.kts` 并共享版本目录 `gradle/libs.versions.toml`。各模块使用同一发行版本，依赖方按需获取相应资产，无需引入其他模块。

## Hook Helper 主要能力

| 能力 | 提供内容 |
| --- | --- |
| [播放与状态](https://gaboron.github.io/SPW-ModKit/api-playback) | 播放控制、进度、音量、音源、设备与媒体会话 |
| [队列与曲库](https://gaboron.github.io/SPW-ModKit/api-library) | 播放队列、随机顺序、曲库索引、曲目和歌单 |
| [歌词](https://gaboron.github.io/SPW-ModKit/api-lyrics-audio) | 原生歌词入口、播放时钟、歌词行与重新加载 |
| [音频](https://gaboron.github.io/SPW-ModKit/api-lyrics-audio) | 解码、混音、标签读取与音频导入 |
| [导航与界面](https://gaboron.github.io/SPW-ModKit/api-navigation-ui) | 页面栈、路由、窗口、菜单与 Compose UI 调用点 |
| [点位解析](https://gaboron.github.io/SPW-ModKit/resolution) | 反射签名校验、字节码扫描与持久化缓存 |

Helper 不负责注册业务 Hook、管理插件生命周期或申请宿主权限，也不包含独立插件入口和联网功能。

## 接入方式

在 SPW 插件工程中声明 Helper 版本：

```properties
spwHookHelperVersion=0.1.9
```

通过 Gradle 从 [GitHub Releases](https://github.com/GaBoron/SPW-ModKit/releases/latest) 获取对应 JAR，并内嵌至插件包。完整配置及调用示例见[接入指南](https://gaboron.github.io/SPW-ModKit/getting-started)。

## 文档

[在线开发者文档](https://gaboron.github.io/SPW-ModKit/) · [纯文本文档](https://gaboron.github.io/SPW-ModKit/llms-full.txt)

| 文档 | 内容 |
| --- | --- |
| [接入指南](https://gaboron.github.io/SPW-ModKit/getting-started) | 环境、Gradle 依赖、打包与本地联调 |
| [第一次 Hook](https://gaboron.github.io/SPW-ModKit/first-hook) | 从定位到注册、回调与释放 |
| [接口索引](https://gaboron.github.io/SPW-ModKit/HOOKS) | 按宿主能力分类的 API |
| [宿主命令与事件](https://gaboron.github.io/SPW-ModKit/api-events) | 命令签名、参数与接收者 |
| [底层定位工具](https://gaboron.github.io/SPW-ModKit/api-discovery) | 解析结构与扩展发现器 |
| [缓存与批量扫描](https://gaboron.github.io/SPW-ModKit/cache) | 缓存生命周期、批次解析与重试 |
| [常见问题](https://gaboron.github.io/SPW-ModKit/troubleshooting) | 按接入阶段排查 |
| [开发与验证](https://gaboron.github.io/SPW-ModKit/development) | 源码构建与点位验证 |

## 许可证

[GNU GPL v3.0 only](LICENSE)。使用或再分发时请保留 Helper 随附的许可与署名文件。依赖和打包说明见[第三方声明](https://gaboron.github.io/SPW-ModKit/THIRD_PARTY_NOTICES)。
