# Hook Helper

面向 Salt Player for Windows 插件开发的 JVM 库，通过结构化定位、签名校验与缓存，将宿主内部能力接入插件。

**验证基准：SPW 1.21.0 · Workshop API dev25**

[接入指南](getting-started.md) · [接口索引](HOOKS.md) · [第一次 Hook](first-hook.md)

## 能力

| 能力 | 提供内容 |
| --- | --- |
| [播放与媒体状态](api-playback.md) | 播放进度、媒体信息、倍速、音量、输出设备及系统媒体会话 |
| [宿主命令与事件](api-events.md) | 播放、选曲、搜索、导航及曲库操作的签名与参数 |
| [队列与曲库](api-library.md) | 原始与随机队列、歌单成员、回放增益和曲库索引 |
| [歌词与音频](api-lyrics-audio.md) | 歌词渲染时钟、原生歌词、音源、解码、混音与标签 |
| [导航与 Compose](api-navigation-ui.md) | 页面路由、播放页、侧栏、菜单、进度及音量浮层 |
| [缓存与结构定位](cache.md) | 验证宿主结构，合并归档扫描并隔离单项失败 |

## 从一个点位开始

Helper 返回已经校验的宿主方法，Workshop API 负责实际 Hook 注册。即使宿主符号发生变化，插件也可以继续使用同一个语义入口。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HostEvent

val loader = WorkshopApi::class.java.classLoader
val method = HostEvent.pause.resolve(loader)

println(method.name)
```

[从定位到注册的完整教程](first-hook.md)
