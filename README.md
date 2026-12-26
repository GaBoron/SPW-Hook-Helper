# SPW Hook Helper

[![最新版本](docs/badges/release.svg)](https://github.com/GaBoron/SPW-Hook-Helper/releases/latest) [![接口文档](docs/badges/api.svg)](HOOKS.md) [![接入指南](docs/badges/integration.svg)](#接入方式) [![第三方声明](docs/badges/notices.svg)](THIRD_PARTY_NOTICES.md) [![问题反馈](docs/badges/issues.svg)](https://github.com/GaBoron/SPW-Hook-Helper/issues) [![开源许可](docs/badges/license.svg)](LICENSE)

面向 Salt Player for Windows（SPW）插件开发的通用 JVM Hook 点位解析辅助库。集中提供宿主内部类/方法定位、结构唯一性校验与按插件隔离的字节码点位缓存，避免在业务插件中重复编写混淆适配与扫描代码。

本库在插件构建阶段以内嵌方式打包进 `.spmod`，不包含独立插件入口、常驻进程或联网功能；用户无需单独安装本库。

## 能力分类

所有 Java 与 Kotlin 源码位于 `io.github.gaboron.spwhooks` 包下，按宿主能力划分。完整 API、参数与缓存说明见 [HOOKS.md](HOOKS.md)。

| 能力 | 主要入口 | 说明 |
| --- | --- | --- |
| 核心与缓存 | `SpwHooks`、`HookPointCache`、`Members` | 点位注册、内存缓存、按插件隔离的持久化字节码点位缓存 |
| 播放与状态 | `playback.*`、`SpwHooks` | 播放控制、进度与状态流、音量、设备、封面及系统媒体会话 |
| 命令与事件 | `HostEvent` | 播放、队列、设备、设置、导航、搜索与曲库变更的完整 JVM 签名 |
| 队列 | `QueueLayout`、`queue.*` | 原始与随机顺序、索引、槽位、播放模式与队列操作 |
| 歌词 | `lyrics.*` | 原生歌词调用点、歌词文档、播放时钟与重载入口 |
| 曲库与音频 | `library.*`、`AudioHooks`、`audio.*` | 曲库刷新与索引、曲目/歌单行、BASS 解码与混音入口 |
| 导航与菜单 | `DesktopHooks`、`navigation.*` | 页面栈、路由、窗口动作与播放器菜单构造入口 |
| Compose UI | `compose.*` | 桌面主界面、播放页、播放栏、侧栏与弹窗的调用点及调用方 |

## 最小调用示例

### 解析反射点位与宿主事件

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HostEvent
import io.github.gaboron.spwhooks.SpwHooks

private val hooks = SpwHooks(WorkshopApi::class.java.classLoader)

fun titleOrNull(mediaItem: Any): String? = try {
    hooks.resolve(SpwHooks.TITLE).invoke(mediaItem) as? String
} catch (_: ReflectiveOperationException) {
    null
}

fun pauseMethod() = HostEvent.pause.resolve(hooks.loader())
```

### 使用持久化点位缓存

对需要扫描宿主字节码的点位，可为当前插件创建独立的 `HookPointCache`。缓存自动绑定宿主归档哈希、Helper 版本与点位标识；宿主或 Helper 升级、缓存损坏或点位失效时自动重新扫描。

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.compose.HostPlayerTarget

private val cache = HookPointCache.forPlugin("your-plugin-id")

fun discoverPlayerTarget(): HostPlayerTarget =
    HostPlayerTarget.discover(WorkshopApi.instance.javaClass, cache)
```

更多入口（含 `HostUiDiscovery`、`NativeLyricsTarget`、`NativePlayerTarget`、`DesktopUi` 与缓存失效回退模式）见 [HOOKS.md](HOOKS.md)。

## 接入方式

本库通过 Gradle 复合构建或本地 Maven 仓库接入。当前坐标为 `io.github.gaboron:spw-hook-helper:1.21.0-dev25-r2`。

1. 在插件 `settings.gradle.kts` 中优先引用本地检出的仓库，否则回退到 `mavenLocal`：

```kotlin
val hooks = listOf(file(".spw-helper"), file("../SPW Hook Helper"))
    .firstOrNull { it.resolve("settings.gradle.kts").isFile }
if (hooks != null) {
    includeBuild(hooks)
} else {
    dependencyResolutionManagement.repositories.mavenLocal {
        content { includeModule("io.github.gaboron", "spw-hook-helper") }
    }
}
```

2. 在插件 `build.gradle.kts` 中声明依赖并在打包 `.spmod` 时内嵌本库字节码与许可声明（运行环境由宿主提供 Kotlin、Workshop API、Compose 与 Salt UI；使用 `NativeLyricsTarget`、`NativePlayerTarget` 或 `MixTargets` 时需由插件提供 OW2 ASM）：

```kotlin
val hookVersion = "1.21.0-dev25-r2"
val embeddedHooks = configurations.create("embeddedHooks") {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies.add(embeddedHooks.name, "io.github.gaboron:spw-hook-helper:$hookVersion")
configurations.compileOnly { extendsFrom(embeddedHooks) }
configurations.testImplementation { extendsFrom(embeddedHooks) }

tasks.named<Zip>("plugin") {
    into("classes") {
        from(embeddedHooks.elements.map { files ->
            val jar = files.single().asFile
            check(jar.name == "spw-hook-helper-$hookVersion.jar") { "Unexpected SPW Hook Helper: $jar" }
            zipTree(jar)
        })
        include("io/github/gaboron/spwhooks/**", "META-INF/spw-hook-helper.kotlin_module")
    }
}
```

## 本地构建

环境要求：JDK 25、Gradle 9+。

```powershell
# 编译并运行内置点位与缓存校验
gradle build --no-daemon

# 可选：指定本机 SPW 宿主归档执行实机签名与结构校验
gradle build --no-daemon "-PspwArchive=C:\path\to\spw-host.jar"

# 可选：发布到本地 Maven 仓库供无复合构建的项目引用
gradle publishToMavenLocal --no-daemon
```

## 版本规则与宿主兼容性

- **版本格式**：`<宿主版本>-<Workshop API>-r<修订号>`，例如 `1.21.0-dev25-r1` 对应 SPW `1.21.0`、Workshop API `dev25`、第 1 次适配修订。运行时可通过 `SpwHooks.VERSION` 与 `SpwHooks.HOST_VERSION` 读取。
- **兼容性策略**：所有点位解析均校验签名、结构或调用方唯一性；发现缺失、歧义或签名不符时直接抛出异常并拒绝绑定，由调用方按功能边界降级并保留宿主原行为。
- **发布形式**：GitHub Release 仅发布版本标签（如 `v1.21.0-dev25-r1`）与更新说明，不上传预编译 JAR 资产。

## 许可证与声明

本库采用 [GNU GPL v3.0 only](LICENSE) 许可，Copyright © 2026 GaBoron。构建产物在 `io/github/gaboron/spwhooks/` 下附带 `LICENSE` 与 `NOTICE`，内嵌打包时请一并保留。编译期第三方依赖说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
