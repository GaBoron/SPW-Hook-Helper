---
layout: home

hero:
  name: SPW Hook Helper
  text: 可靠的 SPW 宿主点位解析
  tagline: 面向 Salt Player for Windows 的 JVM Hook 辅助库。通过结构化定位、签名校验与缓存，将宿主内部能力接入自己的插件。
  actions:
    - theme: brand
      text: 开始接入
      link: /docs/getting-started
    - theme: alt
      text: API 参考
      link: /HOOKS
    - theme: alt
      text: GitHub
      link: https://github.com/GaBoron/SPW-Hook-Helper

features:
  - title: 播放与媒体状态
    details: 播放进度、媒体信息、倍速、音量、输出设备及系统媒体会话。
    link: /docs/api-playback
    linkText: 播放接口
  - title: 宿主命令与事件
    details: 播放、选曲、搜索、导航及曲库操作的真实签名与参数。
    link: /docs/api-events
    linkText: 事件参考
  - title: 队列与曲库
    details: 原始与随机队列、歌单成员、回放增益和曲库索引。
    link: /docs/api-library
    linkText: 曲库接口
  - title: 歌词与音频
    details: 歌词渲染时钟、原生歌词、音源、解码、混音与标签。
    link: /docs/api-lyrics-audio
    linkText: 歌词与音频接口
  - title: 导航与 Compose
    details: 页面路由、播放页、侧栏、菜单、进度及音量浮层。
    link: /docs/api-navigation-ui
    linkText: 界面接口
  - title: 缓存与结构定位
    details: 验证实际宿主结构，合并归档扫描并隔离单项失败。
    link: /docs/cache
    linkText: 缓存与扫描
---

<div class="helper-home-example">

<div class="helper-home-copy">

### 从一个点位开始

Helper 返回已经校验的宿主方法，Workshop API 负责实际 Hook 注册。即使宿主符号发生变化，插件也可以继续使用同一个语义入口。

[第一次 Hook：从定位到注册](/docs/first-hook)

[纯文本完整文档](/llms-full.txt) · [文档索引](/llms.txt)

</div>

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HostEvent

val loader = WorkshopApi::class.java.classLoader
val method = HostEvent.pause.resolve(loader)

println(method.name)
```

</div>
