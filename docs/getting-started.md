# 接入指南

需要 JDK 25、Gradle 9+ 和已配置 Workshop API 的 SPW 插件工程。

先在原插件工程执行 `gradlew.bat --version`（Windows）或 `./gradlew --version`（Linux/macOS）确认实际 Gradle JVM。文档里的配置片段是加入现有插件工程的增量配置，不是用于覆盖整个 build.gradle.kts 的完整构建文件。

## 1. 声明版本

在插件的根目录 `gradle.properties` 中锁定所需的 Helper 版本：

```properties
spwHookHelperVersion=0.1.4
```

## 2. 配置 Gradle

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

Gradle 将从对应 GitHub Release 获取 `spw-hook-helper-<版本>.jar`，并使用标准依赖缓存。联合开发可使用下文的[本地源码联调](#本地源码联调)。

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

## 3. 调用接口

以下代码在插件运行期间使用宿主类加载器定位曲目标题的读取方法：

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.SpwHooks

private val hooks = SpwHooks(WorkshopApi::class.java.classLoader)

fun readTitle(mediaItem: Any): String? =
    hooks.resolve(SpwHooks.TITLE).invoke(mediaItem) as? String
```

解析失败时应在插件的功能边界处理异常，而不是让整个插件停止工作。点位缓存、进阶调用方式及能力索引见 [接口索引](../HOOKS.md)。

第一次注册 Hook 可以参考[从定位到注册的完整教程](first-hook.md)。

通过插件原有构建流程生成 `.spmod`，确认其中包含 Helper 的类文件、Kotlin 模块元数据及许可声明。

## 本地源码联调

在同一插件工程的 `settings.gradle.kts` 末尾，可选用 Gradle composite build。以下配置允许通过本机 Gradle 属性指定源码目录，并使正式构建使用相应发布资产：

```kotlin
val localHelper = providers.gradleProperty("spwHookHelperLocalDir").orNull
    ?: System.getenv("SPW_HOOK_HELPER_LOCAL_DIR")
val isRelease = System.getenv("CI").equals("true", ignoreCase = true) ||
    providers.gradleProperty("release").orNull.equals("true", ignoreCase = true) ||
    providers.gradleProperty("spwHookHelperDisableLocalOverride").orNull
        .equals("true", ignoreCase = true)

if (!isRelease && !localHelper.isNullOrBlank()) {
    val helperDir = java.io.File(localHelper).let {
        if (it.isAbsolute) it else settingsDir.resolve(it)
    }
    require(helperDir.resolve("settings.gradle.kts").isFile)
    includeBuild(helperDir)
}
```

在用户级 `~/.gradle/gradle.properties` 写入 `spwHookHelperLocalDir`（绝对路径或插件工程相对路径），也可在构建时传入：

```powershell
.\gradlew.bat plugin "-PspwHookHelperLocalDir=C:/projects/SPW-Hook-Helper"
```

本地 Helper 工程的版本应与 `spwHookHelperVersion` 一致，以满足包名检查。正式构建可设置 `-Prelease=true`。

## 检查插件包

将生成的 `.spmod` 作为 ZIP 检查，应包含：

- `classes/io/github/gaboron/spwhooks/`：Helper 类文件、LICENSE 和 NOTICE。
- `classes/META-INF/spw-hook-helper.kotlin_module`：Kotlin 模块元数据。

再在 SPW 中启用插件，检查插件所使用的宿主能力与业务功能。宿主版本是验证基准，实际可用能力取决于解析结果。
