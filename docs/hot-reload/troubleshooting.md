# 故障排查

先查看脚本终端的错误及 SPW 中插件的实际状态。开发插件返回的 ERROR 会显示原因，SPW 日志也可能包含相关异常。

## 按错误定位

| 错误片段 | 排查方法 |
| --- | --- |
| Expected one target for … / Expected one configured path | 检查 projects.txt、ID 拼写和重复行；禁止登记 Hot Reload 自身 |
| Expected an absolute build directory | 填写打包目录的绝对路径，去掉文件名和引号 |
| Invalid request | 确认开发插件和脚本来自同一版本，旧版接收端需要手动更新一次 |
| Gradle failed | 修复构建错误再执行脚本；本次未提交更新 |
| Expected one new or refreshed .spmod … found 0 | 检查 -Task 是否生成了新包或刷新了旧包，确认登记目录和 Manifest 中的 Plugin-Id 完全匹配 |
| Expected one new or refreshed .spmod … found 2 或更多 | 根据列出的候选文件调整打包任务或输出目录，让本次构建只输出一个同 ID 包。未变化的历史包可以保留 |
| Expired build request | 确认 Hot Reload 已启动，检查是否有前一个事务阻塞 |
| Build output changed after submission | 停止同时构建同一产物，等待事务完成后重新执行 |
| Missing plugin manifest / Invalid plugin identity or entry class / Corrupt archive entry / Unsafe archive entry | 检查产物是否完整、ID 是否一致、包结构是否符合 Workshop 规范 |
| Expected a running local plugin | 首次手动安装并启动目标插件 |
| Dependent plugin / Another installed package owns | 检查插件间依赖与安装包文件名冲突 |
| Installed package mismatch or provider, permissions or dependencies changed | 检查安装包与候选 Manifest；声明变更时使用正常安装流程 |
| Workshop plugin list / Workshop update / Workshop start 定位异常 | 记录 SPW 版本及异常，检查 Hook Helper 对宿主生命周期入口的适配 |

## 无回复或等待超时

脚本最长等待 90 秒。若请求尚未被接收，会尝试删除该请求文件；已经接收的更新不会因此取消。

1. 确认仅运行一个 SPW 实例，Hot Reload 处于启用状态。
2. 检查目标插件是否已经显示新界面或新版本，查看 SPW 日志中事务是否结束。
3. 等待更新或恢复结束再决定是否重试，不要立即连续构建或手动覆盖安装文件。

## 新插件启动失败

- `Startup failed. Previous package restarted`：更新失败，但旧包已经由宿主重新安装并启动。确认原功能正常后修复新代码。
- `Host rejected update. Original instance still running`：原实例及安装包未变化。按异常原因修复候选包或宿主兼容问题。

## 手动恢复保留的备份

出现 `Recovery unconfirmed`、`Host rejected update. Verify plugin status` 或提示恢复目录已存在时，先停止进一步更新，确保播放器没有继续处理该插件的事务；无法确认时完全退出 SPW。

查看该插件的本地恢复目录（将 demo-player 改为真实 ID）：

~~~powershell
$work = Join-Path $HOME '.spw-modkit\reload-demo-player'
Get-ChildItem -LiteralPath $work
~~~

目录根部的 `.spmod` 是更新前的备份；若中途崩溃，`new` 子目录可能仍保留候选包，不要将其误认为旧版备份。每个插件只有一个未确认的恢复目录，后续请求遇到它就会停止，防止覆盖恢复来源。

1. 保留备份，检查当前 SPW 中插件的版本、运行状态及实际功能。
2. 必要时通过 SPW 正常导入流程恢复根部的旧包，重启播放器并确认插件可用。
3. 确认不再需要恢复后，将整个恢复目录移到其他位置保存或清理，再进行下一次更新。

不要在更新事务中删除恢复目录。旧包恢复不能撤销已经发生的数据迁移。

## 停止热更新

在 SPW 中停用 Hot Reload 可阻止新事务；已执行的事务可能继续结束。正式打包直接调用原有 Gradle 任务，无需修改目标插件代码。
