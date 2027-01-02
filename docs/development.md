# 项目开发

## 工程结构

SPW ModKit 采用多模块 Gradle 工程：

- `settings.gradle.kts`：统一声明仓库配置与子模块列表。
- `gradle/libs.versions.toml`：集中管理各模块共享的插件与依赖版本。
- `build.gradle.kts`：统一管理发行版本号，为所有子模块提供公共 `group`、Java 25 工具链、源码包与 GPL-3.0-only POM 元数据约定。
- `spw-hook-helper/`：Hook Helper 独立模块，继承根工程版本号，独立维护依赖、打包、发布配置与点位验证任务。
- `spw-hot-reload/`：本地插件热更新模块，独立生成 `.spmod`，包含构建请求脚本。
- `docs/`：面向所有模块的统一文档站。

后续扩展新的插件开发工具模块时，在仓库根目录新增独立子模块目录并在 `settings.gradle.kts` 中 `include` 即可；各模块继承根工程的 `version`，独立维护构件名称、打包及所需发布配置；模块文档按目录组织在 `docs/` 下，并在 `docs/.vitepress/pages.mjs` 中登记。

## 开发环境

- JDK 25
- Gradle 9+（CI 使用 9.8.0）

在仓库根目录构建全部模块：

```powershell
gradle build --no-daemon
```

## 发行版本

每次发行使用一个 `v<版本>` Git 标签和一个 GitHub Release。各模块独立打包，并作为不同名称、相同版本号的资产分别上传；使用方只下载或嵌入所需构件。现有 Helper 依赖坐标、JAR 命名和下载路径保持不变。

## 验证与排查

- [Hook Helper 开发与验证](hook-helper/development.md)
- [Hot Reload 使用验证](hot-reload/usage.md#验证同版本更新)

Hot Reload 的构件和独立验证任务：

~~~powershell
gradle :spw-hot-reload:plugin :spw-hot-reload:verifyReload --no-daemon
~~~

`verifyReload` 检查插件包、同版本更新、候选摘要变化、权限声明变更的拒绝及启动失败时的恢复；使用模拟宿主，不能代替实际 SPW 中的热更新验证。

## 许可证

见[第三方声明](/THIRD_PARTY_NOTICES)。

## 文档站

文档站直接使用仓库中的 VitePress Markdown；侧栏顺序和纯文本文档索引统一定义在 `docs/.vitepress/pages.mjs`。新增模块或页面时将其加入对应模块目录和分组。使用 Node.js 24 在仓库根目录执行：

```powershell
npm --prefix docs ci
npm --prefix docs run dev
```

构建静态站点使用 `npm --prefix docs run build`，预览使用 `npm --prefix docs run preview`。修改模块文档或站点配置后，GitHub Actions 会自动构建并发布 GitHub Pages。同一轮构建也生成 `llms.txt` 和 `llms-full.txt`，无需单独维护其内容。
