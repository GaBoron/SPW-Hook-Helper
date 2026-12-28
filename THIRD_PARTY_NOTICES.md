# 第三方声明

SPW Hook Helper 的源码及宿主适配实现采用 [GNU GPL v3.0 only](https://github.com/GaBoron/SPW-Hook-Helper/blob/main/LICENSE) 许可，Copyright © 2026 GaBoron，署名信息见 [NOTICE](https://github.com/GaBoron/SPW-Hook-Helper/blob/main/NOTICE)。本仓库不包含来自第三方项目的复制源码。

## 编译期依赖

以下组件仅在编译期声明（`compileOnly`），**不随 `spw-hook-helper` JAR 打包分发**，运行时由宿主环境或调用方插件按需提供：

| 组件 | 坐标 / 来源 | 许可证 |
| --- | --- | --- |
| Kotlin Standard Library | `org.jetbrains.kotlin:kotlin-stdlib` | Apache-2.0 |
| Compose Multiplatform Desktop | `org.jetbrains.compose.desktop:desktop` | Apache-2.0 |
| Salt UI | `io.github.moriafly:salt-ui` | Apache-2.0 |
| OW2 ASM | `org.ow2.asm:asm` | BSD-3-Clause |
| SPW Workshop API | `com.github.Moriafly.spw-workshop-api:spw-workshop-api` | 见上游仓库许可说明 |

## 打包与再分发说明

调用方插件在构建时内嵌 `io/github/gaboron/spwhooks/**` 字节码时，应保留随包附带的 `io/github/gaboron/spwhooks/LICENSE` 与 `io/github/gaboron/spwhooks/NOTICE`，并确保整体分发符合 [GNU GPL v3.0 only](https://github.com/GaBoron/SPW-Hook-Helper/blob/main/LICENSE) 及自身依赖的许可要求。
