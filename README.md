# SPW Hook Helper

[![v0.1.4](docs/badges/release.svg)](https://github.com/GaBoron/SPW-Hook-Helper/releases/tag/v0.1.4) ![SPW 1.21.0 / dev25](docs/badges/spw-compat.svg) [![接入指南](docs/badges/integration.svg)](#接入方式) [![接口文档](docs/badges/api.svg)](HOOKS.md) [![问题反馈](docs/badges/issues.svg)](https://github.com/GaBoron/SPW-Hook-Helper/issues) [![GPL-3.0-only](docs/badges/gpl.svg)](LICENSE)

面向 Salt Player for Windows（SPW）插件开发的 JVM Hook 辅助库，集中维护宿主内部接口的定位、校验与缓存。

插件通过 Helper 获取方法、字段和调用点，不必分别维护宿主混淆后的类名与扫描规则。Helper 在构建阶段嵌入插件包，无需用户额外安装。

**当前适配：SPW 1.21.0 · Workshop API dev25**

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

需要 JDK 25、Gradle 9+ 和已配置 Workshop API 的 SPW 插件工程。

### 1. 声明版本

在插件的根目录 `gradle.properties` 中锁定所需的 Helper 版本：

```properties
spwHookHelperVersion=0.1.4
```

### 2. 配置 Gradle

在插件 `settings.gradle.kts` 的 `dependencyResolutionManagement.repositories` 中加入：

```kotlin
exclusiveContent {
    forRepository {
        ivy("https://github.com/GaBoron/SPW-Hook-Helper/releases/download") {
            patternLayout { artifact("v[revision]/[artifact]-[revision].[ext]") }
            metadataSources { artifact() }
        }
    }
    filter { includeModule("io.github.gaboron", "spw-hook-helper") }
}
```

Gradle 将从对应 GitHub Release 获取 `spw-hook-helper-<版本>.jar`，并使用标准依赖缓存。联合开发时可用 `includeBuild` 显式替换为本地 Helper 源码；正式构建与 CI 使用已发布的 JAR。

在 `build.gradle.kts` 中声明依赖，并将 Helper 嵌入现有 `plugin` 打包任务：

```kotlin
val hookVersion = providers.gradleProperty("spwHookHelperVersion").get()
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
        }) {
            include("io/github/gaboron/spwhooks/**", "META-INF/spw-hook-helper.kotlin_module")
        }
    }
}
```

Kotlin、Workshop API、Compose 与 Salt UI 由运行环境提供。使用 `NativeLyricsTarget`、`NativePlayerTarget` 或 `MixTargets` 时，还需要由调用方提供 OW2 ASM。

### 3. 调用接口

以下代码在插件运行期间使用宿主类加载器定位曲目标题的读取方法：

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.SpwHooks

private val hooks = SpwHooks(WorkshopApi::class.java.classLoader)

fun readTitle(mediaItem: Any): String? =
    hooks.resolve(SpwHooks.TITLE).invoke(mediaItem) as? String
```

解析失败时应在插件的功能边界处理异常，而不是让整个插件停止工作。点位缓存、进阶调用方式及能力索引见 [API 参考](HOOKS.md)。

通过插件原有构建流程生成 `.spmod`，确认其中包含 Helper 的类文件、Kotlin 模块元数据及许可声明。

## 构建与版本

在 Helper 仓库根目录执行：

```powershell
gradle build --no-daemon
```

GitHub Release 随对应 Git 标签分发预编译二进制 `spw-hook-helper-<版本>.jar`。发行时使用该标签的源码执行 `gradle jar --no-daemon`，核验类、Kotlin 模块元数据和许可声明后上传 `build/libs/` 中的二进制 JAR。

版本采用独立的语义化版本（SemVer，格式为 `MAJOR.MINOR.PATCH`，例如 `0.1.4`，对应 Git 标签 `v0.1.4`）。构建及 CI 应锁定相同标签与依赖版本。

宿主兼容性独立于库版本说明：当前验证基准为 **SPW 1.21.0 / Workshop API dev25**（运行时可通过 `SpwHooks.HOST_VERSION` 读取验证基准宿主版本）。运行时按宿主实际提供的签名、元数据和调用关系定位点位，不按版本号切换绑定表。若宿主发生变化，仍满足结构契约的点位可继续使用，缺失或存在歧义的点位会拒绝绑定。具体边界见 [宿主变化与扫描失败边界](HOOKS.md#宿主变化与扫描失败边界)。

## 许可证

[GNU GPL v3.0 only](LICENSE)。使用或再分发时请保留 Helper 随附的许可与署名文件。编译期依赖及打包说明见 [第三方声明](THIRD_PARTY_NOTICES.md)。
