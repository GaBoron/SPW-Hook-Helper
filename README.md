# SPW Hook Helper

[![v0.1.4](docs/badges/release.svg)](https://github.com/GaBoron/SPW-Hook-Helper/releases/tag/v0.1.4) ![SPW 1.21.0 / dev25](docs/badges/spw-compat.svg) [![接入指南](docs/badges/integration.svg)](#接入方式) [![接口文档](docs/badges/api.svg)](HOOKS.md) [![问题反馈](docs/badges/issues.svg)](https://github.com/GaBoron/SPW-Hook-Helper/issues) [![GPL-3.0-only](docs/badges/gpl.svg)](LICENSE)

面向 Salt Player for Windows（SPW）插件开发的 JVM Hook 辅助库，集中维护宿主内部接口的定位、校验与缓存。

Helper 根据签名、类型关系、元数据和字节码调用关系定位宿主方法、字段与调用点，在构建阶段嵌入插件包。

**验证基准：SPW 1.21.0 · Workshop API dev25**

点位按宿主的实际结构解析，可靠匹配的点位可以跨宿主版本使用；无法唯一确认的点位拒绝绑定。具体边界见 [定位原理与兼容性](docs/resolution.md)。

## 主要能力

| 能力 | 提供内容 |
| --- | --- |
| 播放与状态 | 播放控制、进度、音量、音源、设备与媒体会话 |
| 队列与曲库 | 播放队列、随机顺序、曲库索引、曲目和歌单 |
| 歌词 | 原生歌词入口、播放时钟、歌词行与重新加载 |
| 音频 | 解码、混音、标签读取与音频导入 |
| 导航与界面 | 页面栈、路由、窗口、菜单与 Compose UI 调用点 |
| 点位解析 | 反射签名校验、字节码扫描与持久化缓存 |

Helper 不负责注册业务 Hook、管理插件生命周期或申请宿主权限，也不包含独立插件入口和联网功能。

## 接入方式

在 SPW 插件工程中声明 Helper 版本：

```properties
spwHookHelperVersion=0.1.4
```

通过 Gradle 从 [GitHub Releases](https://github.com/GaBoron/SPW-Hook-Helper/releases/latest) 获取对应 JAR，并内嵌至插件包。完整配置及调用示例见[接入指南](docs/getting-started.md)。

## 文档

[在线开发者文档](https://gaboron.github.io/SPW-Hook-Helper/)

| 文档 | 内容 |
| --- | --- |
| [接入指南](docs/getting-started.md) | 环境、Gradle 依赖、打包与本地联调 |
| [接口索引](HOOKS.md) | 核心入口、按宿主能力分类的 API |
| [定位原理与兼容性](docs/resolution.md) | 解析证据、结构校验与安全失败 |
| [缓存与批量扫描](docs/cache.md) | 缓存生命周期、批次解析与重试 |
| [开发与验证](docs/development.md) | 源码构建、点位验证、预览构件与问题排查 |

## 许可证

[GNU GPL v3.0 only](LICENSE)。使用或再分发时请保留 Helper 随附的许可与署名文件。依赖和打包说明见[第三方声明](THIRD_PARTY_NOTICES.md)。
