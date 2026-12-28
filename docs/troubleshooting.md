# 常见问题

遇到问题时，先区分构建、解析、注册和运行四个阶段。能打包不代表点位可解析；解析成功也不代表 Hook 已注册。

## 构建阶段

### Gradle 找不到 Helper

先检查 `gradle.properties` 声明的版本与 GitHub Release 上的 JAR 名是否一致；检查仓库配置是否放在 `dependencyResolutionManagement.repositories` 中。若出现 404，直接打开对应 Release 检查资产。

检查 `embeddedHooks`：

```powershell
.\gradlew.bat dependencies --configuration embeddedHooks
```

CI 应使用发布 JAR，本地覆盖仅在显式配置时生效。若改了本地版本，注意工程产物名与依赖声明一致。

### 打包成功但 ClassNotFoundException

将 `.spmod` 作为 ZIP 打开，确认 `classes/io/github/gaboron/spwhooks/` 存在。

若异常中的类属于 `org.objectweb.asm`，应检查插件所需 ASM 依赖是否由运行环境有效提供，并与插件打包配置一致。仅将 Helper 放在编译类路径上不能保证运行时找到它。

### UnsupportedClassVersionError

确认 JDK、Gradle JVM 及 SPW 运行时符合工程要求。Helper 使用 JDK 25 的 Class-File API；不能通过降低编译参数把依赖这个 API 的实现变成旧 JVM 可运行代码。

## 解析阶段

### 点位解析抛出异常

记录 Helper 版本、宿主版本、调用的入口、完整异常和 cause。检查是否用了宿主的 ClassLoader，是否遇到宿主尚未初始化的状态。

`SpwHooks.resolve` 抛出的 `ReflectiveOperationException` 包含点位上下文。字节码扫描也可能出现 I/O 或结构校验异常。先判断是未找到、找到多个，还是宿主依赖缺失。

当宿主变化造成结构不再唯一时，应该停用相关功能并反馈，不应靠猜测混淆类名或直接取 `declaredMethods.first()`。

### 同一宿主版本仍然不能命中缓存

缓存身份以实际宿主归档为准；相同显示版本可能是不同开发版构建。检查 JAR 路径、大小、修改时间、SHA-256、Helper 版本、点位 ID 与缓存文件。注意内存中的绑定与磁盘缓存是两层状态。

在确有绑定失效证据时按[缓存恢复方法](cache.md#缓存有效性与恢复)重新解析。不要每次启动无条件删除缓存，也不要手动编辑缓存中的类名和方法名。

## 注册阶段

### 定位成功却没有触发回调

确认注册所需权限、目标方法、参数类型与运行的代码路径。普通方法 Hook 必须使用完整的 JVM 形参类型；Compose Hook 还需要正确的调用方和业务参数列表。

检查句柄是否仍有效、插件是否已停用、是否注册到了没有被执行的候选方法。多个监听器可能在不同调用点观察到同一用户操作，应按业务语义去重。

### 界面替换没有出现

确认当前使用的是被定位的播放器层或页面，且传入正确的调用方。Compose 编译会添加 Composer 以及变化和默认参数标记；不能将这些编译器参数混入 Workshop 的业务参数列表。

NativePlayerTarget 与 HostPlayerTarget 是不同用途的入口，按希望观察或替换的界面层选择。不要在每帧重新扫描 JAR 或每次重组重新注册。

## 运行阶段

### 歌词时间与实际播放进度不同

播放器进度和歌词渲染时钟语义不同。逐字歌词或动画优先使用 `HostPlaybackClock.readOrNull()` 的歌词时钟；失败时由业务选择公共进度。时间统一为毫秒，倍速为浮点数。

换曲、暂停、跳转、倍速变化时重新建立状态，不把旧曲目的缓存直接套给新曲目。

### 插件停用后仍有回调

检查所有 Hook 句柄、Flow 收集协程、线程和异步任务是否在同一生命周期释放。对于扫描后再切换到 UI 线程注册的情况，注册前再次确认启用状态与当前启动代次，避免晚到的结果使已关闭插件复活。

### 点击调用后界面没有更新

区分「方法命令已提交」与「状态已生效」。异步刷新、协程挂起和宿主 UI 重组都可能在以后发生。观察真正的状态流，而不是在命令返回时立即宣称操作成功。

## 提交问题时提供什么

- SPW 宿主版本及实际构建信息、Helper 版本、插件版本。
- 所使用的入口，如 `HostEvent.pause` 或 `NativeLyricsTarget`。
- 触发步骤、预期效果、实际效果。
- 完整异常链和相关日志，说明是否首次启动、是否命中缓存。
- 最小代码示例（删除私人路径、账号信息和完整曲库数据）。

将可复现的问题提交到 [GitHub Issues](https://github.com/GaBoron/SPW-Hook-Helper/issues)。
