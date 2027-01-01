# 开发与验证

## 工程结构

SPW ModKit 采用多模块 Gradle 工程：

- `settings.gradle.kts`：统一声明仓库配置与子模块列表。
- `gradle/libs.versions.toml`：集中管理各模块共享的插件与依赖版本。
- `build.gradle.kts`：统一管理发行版本号，为所有子模块提供公共 `group`、Java 25 工具链、源码包与 GPL-3.0-only POM 元数据约定。
- `spw-hook-helper/`：Hook Helper 独立模块，继承根工程版本号，独立维护依赖、打包、发布配置与点位验证任务。
- `docs/`：面向所有模块的统一文档站。

后续扩展新的插件开发工具模块时，在仓库根目录新增独立子模块目录并在 `settings.gradle.kts` 中 `include` 即可；各模块继承根工程的 `version`，独立维护构件名称、打包及所需发布配置，文档统一合入 `docs/` 与 `docs/.vitepress/pages.mjs`。

## 开发环境

- JDK 25
- Gradle 9+（CI 使用 9.8.0）

在仓库根目录构建全部模块：

```powershell
gradle build --no-daemon
```

单独构建或打包 Hook Helper 模块：

```powershell
gradle :spw-hook-helper:jar --no-daemon
```

发布到本地 Maven 仓库（按模块独立发布）：

```powershell
gradle :spw-hook-helper:publishToMavenLocal --no-daemon
```

Hook Helper 发行构件位于 `spw-hook-helper/build/libs/spw-hook-helper-<版本>.jar`。每次发行使用一个 `v<版本>` Git 标签和一个 GitHub Release，所有独立模块的发行构件均由该标签源码构建，并作为不同名称、相同版本号的资产分别上传。使用方只下载或嵌入所需构件；现有 Helper 依赖坐标、JAR 命名和下载路径保持不变。

## 维护点位

1. 根据需要扩展的宿主能力确定现有解析入口，或新增同一能力下的解析器。
2. 使用类型、签名、元数据或实际调用关系确认目标。
3. 补充结构校验和相应的回归样本。
4. 在宿主内确认受影响的插件注册与业务行为，更新对应的 API 文档。

## 验证与排查

- `gradle :spw-hook-helper:verifyPoints --no-daemon` / `gradle build --no-daemon`：无需本机 SPW JAR，运行内置队列、缓存、扫描隔离及基于 ASM 合成宿主 JAR 的点位变化与单次遍历基准校验；合成验证不替代真实 SPW 宿主上的实机兼容验证。
- `gradle :spw-hook-helper:verifyPoints --no-daemon "-PspwArchive=C:\path\to\spw-host.jar"`：额外验证指定宿主归档中的事件、媒体、队列、侧栏、音源、设备、标签、混音、歌词与播放器点位。实际 Hook 注册和运行效果仍需在宿主内验证。

接入或打包失败时，参见[常见问题](troubleshooting.md)。点位失效时，按[缓存有效性与恢复](cache.md#缓存有效性与恢复)排查。

## 持续集成

GitHub Actions 在提交或适用的 PR 上编译各模块、运行 `:spw-hook-helper:verifyPoints` 并生成预览 JAR。构建检查 Helper 类文件、Kotlin 模块、许可和署名；预览构件以提交号命名，下载入口在 [Actions](https://github.com/GaBoron/SPW-ModKit/actions) 构建摘要中，保留 14 天。

正式接入选择已发布的版本 JAR。许可与再分发要求见[第三方声明](/THIRD_PARTY_NOTICES)。

## 文档站

文档站直接使用仓库中的 VitePress Markdown；侧栏顺序和纯文本文档索引统一定义在 `docs/.vitepress/pages.mjs`。新增页面时将其加入对应分组。使用 Node.js 24 在仓库根目录执行：

```powershell
npm --prefix docs ci
npm --prefix docs run dev
```

构建静态站点使用 `npm --prefix docs run build`，预览使用 `npm --prefix docs run preview`。修改专题文档、`HOOKS.md` 或站点配置后，GitHub Actions 会自动构建并发布 GitHub Pages。同一轮构建也生成 `llms.txt` 和 `llms-full.txt`，无需单独维护其内容。
