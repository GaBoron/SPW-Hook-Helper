# 第一次 Hook

本教程假定你已经有一个可以运行的 Kotlin SPW 插件，并完成[依赖接入](getting-started.md)。从一个只观察播放暂停命令的功能开始：不替换播放器，不修改宿主返回值。

## 先分清三个概念

**定位**是找到宿主里面的某个类、字段或方法。Helper 负责定位并检查结果。

**调用**是主动执行已定位的方法。例如用一个反射方法读取曲目标题；调用暂停方法则真的会暂停播放。

**Hook** 是在宿主原有方法被调用时执行自己的代码。Workshop API 负责注册 Hook；Helper 提供准确的目标。

```mermaid
flowchart LR
    A[插件] --> B[Helper 定位]
    B --> C[已验证的方法或调用点]
    C --> D[Workshop API 注册]
    D --> E[宿主调用触发回调]
    E --> F[原有方法继续执行]
```

## 1. 确认权限与宿主类加载器

宿主和插件可能拥有不同的类加载器。不要用插件自身的类加载器查找宿主的内部类。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi

val hostLoader = WorkshopApi::class.java.classLoader
```

类的身份是「类名 + 定义该类的类加载器」。两个同名类如果由不同加载器定义，不能直接互相转换。反射时应以解析到的 `Class<*>`、`Method` 和参数类型为准。

注册变换时需要实际获得 `CLASS_TRANSFORM` 权限。根据 SPW Workshop API 的插件配置规则声明所需权限，并由用户授予。只读取状态与真正替换宿主方法是不同操作。

## 2. 解析要观察的事件

```kotlin
import io.github.gaboron.spwhooks.HostEvent

val target = HostEvent.pause.resolve(hostLoader)
println(target.declaringClass.name)
println(target.name)
println(target.parameterTypes.toList())
```

`target` 是 Java 的 `Method`，其中包含宿主当前版本的实际类名、方法名与参数类型。这个步骤没有安装 Hook，也没有暂停音乐。

## 3. 注册观察型 Hook

下面是一个可以放入插件代码中的独立组件。将 `start()` 放到插件实际启用流程，将 `close()` 放到插件停用流程；不要在每次界面重组时调用。

```kotlin
@file:OptIn(com.xuncorp.spw.workshop.api.UnstableSpwWorkshopApi::class)

import com.xuncorp.spw.workshop.api.PluginPermission
import com.xuncorp.spw.workshop.api.WorkshopApi
import com.xuncorp.spw.workshop.api.hook.MethodHook
import com.xuncorp.spw.workshop.api.hook.MethodHookParam
import io.github.gaboron.spwhooks.HostEvent

class PauseObserver(
    private val onPauseCommand: () -> Unit,
) : AutoCloseable {
    private var handle: AutoCloseable? = null

    fun start(): Boolean {
        // 已安装时不重复注册。
        if (handle != null) return true

        if (!WorkshopApi.manager.isPermissionGranted(
                PluginPermission.CLASS_TRANSFORM
            )
        ) return false

        val loader = WorkshopApi::class.java.classLoader
        val method = HostEvent.pause.resolve(loader)

        handle = WorkshopApi.hookRegistrar.hookMethod(
            method.declaringClass.name,
            method.name,
            method.parameterTypes.map { it.name },
            object : MethodHook(80) {
                override fun before(call: MethodHookParam) {
                    // 同步回调：只发送轻量的业务信号。
                    onPauseCommand()
                }
            }
        )
        return true
    }

    override fun close() {
        val current = handle ?: return
        current.close()
        handle = null
    }
}
```

构造参数 `onPauseCommand` 是插件自己的回调，必须短小、不阻塞且不抛出业务异常。`80` 是本例显式传给 Workshop 的优先级；并非 Helper 的固定优先级。与其他插件同时 Hook 时，应遵守宿主的排序和回调约定。

`before` 表示原方法执行之前。这里观察的是「收到暂停命令」，不能据此证明播放已暂停。若需要真实播放状态，请订阅 [PlaybackProgress.playing](api-playback.md#观察播放状态) 并区分当前曲目。

::: warning 回调的作用域
`MethodHookParam` 只在这次同步调用中有效。不要缓存整个 `call`、把它传入后台协程或延迟修改。若需后台处理，应先复制必要的简单数据。

不要在自己的回调中无条件再次调用同一宿主方法，否则可能重新触发 Hook。没有明确的替换需求时，不调用 `setResult`，保留其他插件和宿主的原有行为。
:::

## 4. 生命周期与失败处理

启动前先确认权限和宿主是否就绪。初始化多个 Hook 时，逐一保存返回的 `AutoCloseable`；中途失败时逆序关闭已成功注册的句柄。停用时取消订阅、关闭句柄和释放线程，禁止迟到的异步扫描结果再次安装 Hook。

- 定位失败：记录具体点位和异常，保留插件其他功能。
- 权限拒绝：提示用户授予权限，不执行扫描重试风暴。
- 已缓存目标在安装时失效：关闭已注册句柄，失效该点位缓存，重新定位一次。
- 插件关闭：停止新的任务，丢弃已不属于当前启用周期的结果。

## 5. 在宿主里检查

1. 构建插件包并安装，启用插件，授予所需权限。
2. 播放歌曲，点击暂停。确认回调发生，音乐依旧正常暂停。
3. 再次播放并暂停；每次操作只应对应一个安装实例。
4. 停用插件，再操作播放暂停。宿主应照常工作，观察者不应再接收回调。
5. 检查不授予权限时插件仍能启动，且受影响功能有可理解的说明。
