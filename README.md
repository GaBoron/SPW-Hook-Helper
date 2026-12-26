# SPW Hook Helper

Copyright © 2026 GaBoron。本库及从作者其他插件迁入的宿主适配代码统一采用 [GNU GPL 第 3 版（GPL-3.0-only）](LICENSE)。构建产物在 `io/github/gaboron/spwhooks/` 下附带 `LICENSE` 和 `NOTICE`，打包插件时请一并保留。

集中维护 Salt Player for Windows 内部接口的 JVM 库。当前坐标为 `io.github.gaboron:spw-hook-helper:1.21.0-dev25-r1`，依次对应宿主 1.21.0、创意工坊 API dev25、适配修订 r1。[能力与使用方](HOOKS.md) 列出了各功能的维护入口。

插件在构建时把 Helper 字节码嵌入自己的 `.spmod`。用户只安装需要的插件。Helper 没有插件入口、常驻进程或联网更新器。已安装的插件需要重新打包才能获得适配更新。

## 在插件仓库开发

使用 JDK 25，将 Helper 和插件放在同一父目录。首次检出可在插件根目录执行以下命令。

```powershell
git clone https://github.com/GaBoron/SPW-Hook-Helper.git "../SPW Hook Helper"
.\gradlew.bat plugin --no-daemon
```

日常维护直接修改相邻的 Helper 仓库，再运行插件的 `plugin` 任务，Gradle 会自动重编依赖并打包。无需复制源码、单独发布或手动替换 JAR。复现旧构建时在 Helper 仓库检出插件工作流锁定的提交或对应的版本标签。

CI 在编译前将本仓库的固定提交检出到插件子目录 `.spw-helper`，该路径优先于相邻仓库。开发机不要保留过期的 CI 检出。也可以在 Helper 根目录执行 `gradle publishToMavenLocal`，供没有相邻检出的插件使用。

## 新插件接入

在 `settings.gradle.kts` 末尾选择 Gradle 复合构建。

```kotlin
val hooks = listOf(file(".spw-helper"), file("../SPW Hook Helper"))
    .firstOrNull { it.resolve("settings.gradle.kts").isFile }
if (hooks != null) includeBuild(hooks)
else dependencyResolutionManagement.repositories.mavenLocal {
    content { includeModule("io.github.gaboron", "spw-hook-helper") }
}
```

在插件 `build.gradle.kts` 配置编译、测试和打包。示例假定已有名为 `plugin` 的 Zip 任务，宿主提供 Kotlin、Workshop API、Compose、Salt UI 等运行环境。使用 ASM 的功能还需要插件提供对应的 ASM 类。

```kotlin
val hookVersion = "1.21.0-dev25-r1"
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

## 最小调用

```kotlin
import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HostEvent
import io.github.gaboron.spwhooks.SpwHooks

private val host = SpwHooks(WorkshopApi::class.java.classLoader)

fun titleOrNull(item: Any): String? = try {
    host.resolve(SpwHooks.TITLE).invoke(item) as? String
} catch (_: ReflectiveOperationException) {
    null
}

fun pauseTarget() = HostEvent.pause.resolve(host.loader())
```

每个插件按宿主类加载器创建一个 `SpwHooks` 实例。它只缓存成功解析的 Point。初始化功能时解析一次事件或 UI 点位，将 Method 的声明类、名称、参数类型以及需要的调用方交给 Workshop HookRegistrar。注册前检查权限，停用时释放句柄。在功能边界处理解析异常和链接错误，撤销部分注册并保留宿主原行为。避免在动画帧或音频回调中扫描字节码。

## 维护与发版

1. 自有插件增加任何内部点位，先为 Helper 的对应能力补充解析器和测试，再由插件提供回调。仅一个插件使用的接口也遵守此规则。第三方可自行选择接入范围，也可以通过 `SpwHooks.Point<T>` 扩展。
2. 兼容宿主混淆时在这里更新映射、字段探针或调用链。校验签名、调用方和唯一性。多个候选无法区分时拒绝绑定。宿主语义变化时重新核对调用方。
3. 在 Helper 根目录执行 `gradle build`。额外传入 `"-PspwArchive=$archive"` 可对本机 SPW 的 JVM 归档执行签名和队列验证。真实宿主及二进制文件不入库。
4. 切换正式适配版本时同步 Gradle 版本、SpwHooks.VERSION 和测试的预期版本。各插件更新 hookVersion 与 CI 固定提交，重跑测试和打包。复合构建若产物名与请求版本不符会拒绝打包。
5. Helper 发版使用形如 `v1.21.0-dev25-r1` 的 Git 标签和 GitHub Release 说明，不上传任何资产。各插件独立构建、分发自己的安装包。

## 跨仓库验证

```powershell
python test/audit.py --jar build/libs/spw-hook-helper-1.21.0-dev25-r1.jar
java -cp "$archive" test/Installed.java "$archive" dev.gaboron.echo "../SPW Echo/build/libs/spw-echo-0.2.1.spmod"
```

审计默认检查六个相邻公开项目，也可传入明确的项目目录列表。它检查生产源码里的宿主类名、反射和字节码访问，并逐文件比较最近一次打包嵌入的库。已复核的外部库反射单独计数，静态扫描仍需配合代码审查。

Installed 可追加多组「插件包名、安装包路径」。以真实宿主为父加载器，从每个安装包独立加载 Helper，检查变名队列、重复 getter 拒绝、内存中的控制器类名与方法名替换以及具体入口。不要把 Helper 自己放入测试父类路径。兼容测试不启动完整播放器，动画、交互和连续播放还需在 SPW 中验收。
