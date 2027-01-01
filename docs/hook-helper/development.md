# Hook Helper 开发与验证

## 构建与发布

单独构建或打包 Hook Helper 模块：

```powershell
gradle :spw-hook-helper:jar --no-daemon
```

发布到本地 Maven 仓库（按模块独立发布）：

```powershell
gradle :spw-hook-helper:publishToMavenLocal --no-daemon
```

Hook Helper 发行构件位于 `spw-hook-helper/build/libs/spw-hook-helper-<版本>.jar`。正式发行遵循 [ModKit 统一发行约定](/development#发行版本)。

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
