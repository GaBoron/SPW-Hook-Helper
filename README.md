# SPW Hook Helper

为 Salt Player for Windows 插件定位宿主内部方法、字段和 Compose 调用方。当前适配 **1.21.0-dev25-r1**。插件把 Helper 编译进自己的 `.spmod`，用户只需安装原插件。没有后台服务、网络更新或额外的 Workshop 权限。

[六个项目的点位清单](HOOKS.md) · [Java 接口](src/main/java/io/github/gaboron/spwhooks/SpwHooks.java) · [宿主验证示例](test/Verify.java)

## 接入

需要 JDK 25。使用 Python 3.10+ 从本仓库根目录执行一次以下命令，把第二个参数换成你的插件包名。

```powershell
python embed.py "../My Plugin" dev.example.player
python embed.py --check "../My Plugin" dev.example.player
```

需要 BASS 文件流点位的自定义项目请在同步和检查时都加上 `--audio`。内置项目按清单自动选择。

把生成的 `src/main/java/dev/example/player/spwhooks/` 随插件源码提交。标准 Kotlin/JVM 或 Java 插件可直接编译，后续构建无需 Python、Helper 仓库或外部依赖。生成文件会在同步时覆盖，请在本仓库维护共同实现。包名前缀隔离不同修订，插件不共享静态缓存。

也可以运行 `gradle build` 获取 `build/libs/spw-hook-helper-1.21.0-dev25-r1.jar`，原始包名为 `io.github.gaboron.spwhooks`。选择 JAR 时要保证插件打包任务将其带入运行时。两种方式选一种。

## Kotlin 调用

在插件生命周期内复用同一个解析器。仅成功的点位按对象身份缓存，失败可以重试。类加载器取自宿主。下面的方法在原有播放队列功能初始化时调用一次，后续刷新只读取当前状态。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import dev.example.player.spwhooks.SpwHooks

class QueueReader {
    private val host = SpwHooks(WorkshopApi::class.java.classLoader)
    private val controller = host.resolve(SpwHooks.PLAYBACK).getField("INSTANCE").get(null)
    private val flow = host.resolve(SpwHooks.QUEUE_FLOW).invoke(controller)
    private val value = host.loader().loadClass("kotlinx.coroutines.flow.StateFlow").getMethod("getValue")
    private val queue = host.resolve(SpwHooks.QUEUE)

    fun currentIndex(): Int {
        val state = checkNotNull(value.invoke(flow))
        val random = (queue.mode().invoke(state) as Enum<*>).name == "Random"
        return (if (random) queue.shuffledIndex() else queue.index()).invoke(state) as Int
    }
}
```

原队列和随机队列的索引分别对应各自列表。切歌前重新检查快照，重复曲目用条目标识区分。不要把媒体 ID 当作队列条目 ID。

### 注册并释放 Hook

下面演示在主导航之后绘制插件内容。调用前按对应 Workshop API 声明并检查 `CLASS_TRANSFORM`，按需启用实验 API。宿主类移动时可能需要扫描归档，在后台解析，在插件原有的注册线程安装。

```kotlin
import dev.example.player.spwhooks.DesktopHooks

val site = host.resolve(DesktopHooks.NAVIGATION)
val handle = WorkshopApi.hookRegistrar.afterComposable(
    site.target().declaringClass.name, site.target().name,
    site.caller().name, parameterTypes = emptyList()
) { MyDialog() }

// 权限撤销或插件卸载时
handle.close()
```

播放器菜单使用 `DesktopHooks.PLAYER_MENU`。把返回方法的类名、方法名和 `parameterTypes.map { it.name }` 传给 `hookMethod`，在原调用成功后的回调里从最后一个参数读取 `PopupMenuScope`。插件负责优先级、重复注册保护、回滚和关闭句柄。

## Java 自定义点位

```java
private static final SpwHooks.Point<Method> PAUSE = new SpwHooks.Point<>("myPlugin.pause", host -> {
    var type = host.resolve(SpwHooks.SERVICE_FIELD).getType();
    return SpwHooks.unique(type.getMethods(), m -> m.getName().equals("pause")
            && m.getParameterCount() == 0 && m.getReturnType() == void.class, "pause()");
});
```

使用 `host.resolve(PAUSE)` 获取方法。解析函数可以组合其他点位，避免循环依赖。缓存方法和字段即可，每次操作时再读可能被替换的服务实例。解析失败会抛出带版本、点位名和原因链的 `ReflectiveOperationException`。在功能边界捕获，关闭受影响入口，保留其他功能和公开 API 回退。解析器不会替插件调用控制命令或读取用户数据。

## 适配新宿主

1. 用新宿主运行下方检查。优先验证调用关系、参数和返回类型。若语义无法从签名区分，检查实际调用方，再更新对应版本的映射。
2. 修改本仓库的点位和测试。同宿主、同 API 的修订递增 `rN`。宿主版本或 API 基线改变后从 `r1` 开始。同步修改 Gradle 版本、`SpwHooks.VERSION` 和文档。版本中的 `dev25` 表示 Workshop API `0.1.0-dev25` 基线，Helper 本身只依赖 JDK。各插件可保留原编译 API。
3. 若六个项目与本仓库同级，执行 `python embed.py --all`，再用 `python embed.py --all --check` 检查差异。单独开发可用上面的单项目命令。脚本只写生成源码，不提交或发布。
4. 重新构建、测试和分发受影响的插件。已安装的旧包不会自动更新。实际播放时检查随机顺序与重复条目、歌词时钟、导航和菜单共存、音频流切换、撤销权限及卸载后是否仍有回调。

```powershell
gradle build
$archive = "C:\Program Files (x86)\Steam\steamapps\common\Salt Player for Windows\app\ffmpeg-x64.dll"
gradle build "-PspwArchive=$archive"
```

使用 Gradle 9 和 JDK 25。默认检查缓存、歧义拒绝、改名及乱序赋值的合成队列。指定本地 SPW 类归档后，`verifyPoints` 还会用真实宿主类构造媒体与队列，验证播放服务、时钟、BASS 和 UI 点位，并屏蔽已知 UI 类名重测扫描路径。测试不启动播放器，也不证明渲染和实时播放效果。
