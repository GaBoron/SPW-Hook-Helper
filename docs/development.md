# 开发与验证

## 开发环境

- JDK 25
- Gradle 9+（CI 使用 9.8.0）

在 Helper 仓库根目录执行：

```powershell
gradle build --no-daemon
```

生成发行 JAR：

```powershell
gradle jar --no-daemon
```

构件位于 `build/libs/spw-hook-helper-<版本>.jar`。GitHub Release 随对应 Git 标签分发由该标签源码构建的 JAR。

## 维护点位

1. 根据需要扩展的宿主能力确定现有解析入口，或新增同一能力下的解析器。
2. 使用类型、签名、元数据或实际调用关系确认目标。
3. 补充结构校验和相应的回归样本。
4. 在宿主内确认受影响的插件注册与业务行为，更新对应的 API 文档。

## 验证与排查

- `gradle verifyPoints --no-daemon` / `gradle build --no-daemon`：无需本机 SPW JAR，运行内置队列、缓存、扫描隔离及基于 ASM 合成宿主 JAR 的点位变化与单次遍历基准校验；合成验证不替代真实 SPW 宿主上的实机兼容验证。
- `gradle build --no-daemon "-PspwArchive=C:\path\to\spw-host.jar"`：额外验证指定宿主归档中的事件、媒体、队列、侧栏、音源、设备、标签、混音、歌词与播放器点位。实际 Hook 注册和运行效果仍需在宿主内验证。
- 构建时找不到 Helper：确认 `spwHookHelperVersion` 对应的 Release JAR 存在，并检查 Gradle 仓库配置。本地联合开发时检查 Helper 源码路径。
- Hook 定位失败：核对实际宿主构建、权限及异常中的点位标识。可按上文清理相关缓存并重试。
- 插件包内找不到类：检查 `.spmod` 的 `classes/io/github/gaboron/spwhooks/` 与 `classes/META-INF/spw-hook-helper.kotlin_module` 是否存在。

## 持续集成

GitHub Actions 在提交或适用的 PR 上编译、运行 `verifyPoints` 并生成预览 JAR。构建检查 Helper 类文件、Kotlin 模块、许可和署名；预览构件以提交号命名，下载入口在 [Actions](https://github.com/GaBoron/SPW-Hook-Helper/actions) 构建摘要中，保留 14 天。

正式接入选择已发布的版本 JAR。许可与再分发要求见[第三方声明](../THIRD_PARTY_NOTICES.md)。

## 文档站

文档站直接使用仓库中的 VitePress Markdown；侧栏顺序和纯文本文档索引统一定义在 `docs/.vitepress/pages.mjs`。新增页面时将其加入对应分组。使用 Node.js 24 在仓库根目录执行：

```powershell
npm --prefix docs ci
npm --prefix docs run dev
```

构建静态站点使用 `npm --prefix docs run build`，预览使用 `npm --prefix docs run preview`。修改专题文档、`HOOKS.md` 或站点配置后，GitHub Actions 会自动构建并发布 GitHub Pages。同一轮构建也生成 `llms.txt` 和 `llms-full.txt`，无需单独维护其内容。
