# Hot Reload

在正在运行的 SPW 内更新本地开发插件，支持同版本重复构建。仅在开发机启用，普通插件无需依赖此模块。

## 首次配置

1. 在 ModKit 根目录用 JDK 25 和 Gradle 9 执行 `gradle :spw-hot-reload:plugin`。将 `spw-hot-reload/build/libs/spw-hot-reload-<版本>.spmod` 手动导入 SPW 并启用。宿主基准为 SPW 1.21.0 / dev25。
2. 将待调试插件按常规方式导入、授权并启用。只配置自己信任的本地工程和产物，确保其他用户无法写入这些文件。
3. 创建 `%USERPROFILE%\.spw-modkit\projects.txt`，保存为 UTF-8 无 BOM。每行填写唯一的插件 ID、等号和绝对路径，不加引号。ID 取自包中 `classes/META-INF/MANIFEST.MF` 的 `Plugin-Id`。

```text
demo-player=D:\Projects\Player\build\libs\player-1.0.0.spmod
demo-lyrics=D:\Projects\Lyrics\build\libs\lyrics-2.0.0.spmod
```

## 构建并更新

在对应插件的工程根目录运行 PowerShell 7，按实际位置修改脚本路径。

```powershell
$reload = 'D:\Projects\SPW ModKit\spw-hot-reload\reload.ps1'
& $reload demo-player
& $reload demo-player -Task ':desktop:plugin' -GradleArgs @('-PdebugUi=true', '--offline')
```

脚本优先使用当前目录的 Gradle Wrapper，否则使用 PATH 上的 Gradle。默认执行 `plugin --rerun`，强制重新打包。可将上述命令配置为 IDE 构建动作。普通 Gradle 构建和手动复制文件不会触发更新。产物改名后请同步修改配置。

构建退出码为零且目标文件已刷新时，脚本才提交本地请求。开发插件每秒读取请求，按配置复制产物并核对构建摘要。请求超过 30 秒未被接收即失效。脚本等待最多 90 秒，超时后先检查 SPW 状态，已开始的更新可能仍在运行。只运行一个 SPW 实例。

## 生命周期与恢复

- 仅更新已启动且保留原始同名包的本地插件。拒绝自更新、被其他插件依赖的目标，以及提供者、权限或依赖声明变化的包。Steam 管理的插件遵循宿主限制。需要新授权时请手动导入。
- 调用宿主的更新事务，由宿主执行旧插件的 `update()`、停止、卸载及新包加载。必要时调用宿主启动流程，并核对新类加载器、版本和 `STARTED` 状态。工具不修改配置、授权文件或授予权限。插件仍需在停止时释放 Hook、线程和原生资源。无法卸载的原生库、已写入的数据迁移等可能需要手动恢复或重启。
- 安装阶段失败由宿主事务恢复。安装已提交但启动失败时，工具尝试重新安装并启动备份。更新成功、确认原实例未变或回滚成功后自动清理备份。
- 恢复结果不明或进程中断时，`%USERPROFILE%\.spw-modkit\reload-<插件 ID>\` 为该插件保留唯一的恢复目录，后续请求不会覆盖它或继续增加备份。确认 SPW 已停止更新后，检查当前版本和运行状态，必要时手动导入目录根部的原包并重启。确认可用后移走或删除该目录再重试。`new` 子目录为候选包。
- 停用 Hot Reload 即可停止处理新请求。验收时可连续两次修改可见文案并构建，确认进程未重启、配置和权限不变、每次操作只触发一次回调。
