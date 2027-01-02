# 日常开发

## 第一次更新

完成[安装与配置](getting-started.md)后，保持 SPW 和待调试插件处于运行状态。在待调试插件工程根目录打开 PowerShell 7：

~~~powershell
$reload = 'D:\Projects\SPW ModKit\spw-hot-reload\reload.ps1'
& $reload demo-player
~~~

将脚本路径和 `demo-player` 替换为实际值。脚本优先调用当前工程的 `gradlew.bat`，没有 Wrapper 才调用 PATH 中的 Gradle。默认运行 `plugin --rerun`，确保重新执行打包任务。

出现 `Reloaded demo-player` 表示宿主已经找到与本次产物一致、处于 `STARTED` 状态的新插件实例。回到正在运行的播放器查看改动。

## 指定构建任务

| 参数 | 用途 |
| --- | --- |
| `Id`（第一个参数） | projects.txt 中登记的插件 ID，必填 |
| `-Task` | 实际打包任务，默认为 plugin |
| `-GradleArgs` | 传给 Gradle 的额外命令行参数，默认无 |

例如，插件包由 desktop 子模块生成：

~~~powershell
& $reload demo-lyrics -Task ':desktop:plugin'
~~~

构建需要额外属性或离线模式时：

~~~powershell
& $reload demo-lyrics -Task ':desktop:plugin' -GradleArgs @('-PdebugUi=true', '--offline')
~~~

脚本始终附加 `--rerun`。执行目录必须是目标插件工程根目录，而不是 ModKit 目录。

## 接入 IDE

将完整脚本命令配置为 IDE 的外部工具或项目任务，工作目录设为待调试插件工程根目录，不要同时再运行一遍普通 Gradle 打包任务。

例如 VS Code 可在目标工程本地的 `.vscode/tasks.json` 的 `tasks` 数组中添加以下任务对象（替换脚本路径与 ID）：

~~~json
{
  "label": "Build and reload",
  "type": "process",
  "command": "pwsh",
  "args": [
    "-NoProfile",
    "-File",
    "D:\\Projects\\SPW ModKit\\spw-hot-reload\\reload.ps1",
    "demo-player"
  ],
  "options": {
    "cwd": "${workspaceFolder}"
  },
  "problemMatcher": []
}
~~~

通过“运行任务 → Build and reload”打包并更新。本机绝对路径属于个人配置，不应提交到公共仓库。

Hot Reload 不监视所有构建文件，也不会拦截普通 Gradle 构建。直接运行 `gradle plugin`、IDE 的原始打包按钮或手动复制包，都不会自动发出更新请求。

## 构建请求的状态

| 阶段 | 行为 |
| --- | --- |
| 构建 | Gradle 成功后只从本次新增或刷新的包中选择唯一匹配 ID 的文件，终端显示 Selected 和文件名 |
| 接收 | 开发插件每秒轮询本地请求；超过 30 秒未被处理的请求失效 |
| 更新 | 复制产物并核对摘要，再调用宿主更新事务 |
| 返回 | 脚本每 250 毫秒检查结果，最多等待 90 秒；成功输出 Reloaded ID，否则显示错误 |

同一插件应等待上一次更新结束再开始下一次构建。多个工程可以各自登记，在同一个 Hot Reload 实例中串行处理。超时不等于更新失败，已经被接收的事务可能仍在执行。

## 验证同版本更新

1. 修改目标插件一处易辨认的界面文案，例如设置页标题；运行脚本、确认 Reloaded ID 后打开页面检查新文案。
2. 不修改 `Plugin-Version`，再修改一次文案并执行同一条命令，确认第二次也生效。
3. 检查 SPW 进程未重启、原设置与授权不变，重复操作只调用一次事件回调。

这可以验证实际宿主更新和目标插件的生命周期清理，而不仅是构建文件发生变化。
